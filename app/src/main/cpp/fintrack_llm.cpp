/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include <cstdio>
#include <unistd.h>
#if defined(__ANDROID__) || defined(__linux__)
#include <dlfcn.h>
#endif

#include "llama.h"
#include "ggml-backend.h"
#include "chat.h"

#if defined(__ANDROID__)
#include <android/log.h>
#define LOG_TAG "FinTrackLLM"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#else
#include <cstdio>
#define LOGI(...) do { fprintf(stderr, "[I] " __VA_ARGS__); fputc('\n', stderr); } while (0)
#define LOGE(...) do { fprintf(stderr, "[E] " __VA_ARGS__); fputc('\n', stderr); } while (0)
#endif

namespace {

struct Engine {
    llama_model *              model = nullptr;
    llama_context *            ctx   = nullptr;
    const llama_vocab *        vocab = nullptr;
    common_chat_templates_ptr  tmpls;
    std::vector<llama_token>   cached;
    std::atomic<bool>          cancel{false};
    int32_t                    n_ctx   = 0;
    int32_t                    n_batch = 0;
};

std::mutex  g_err_mutex;
std::string g_last_error;

void set_error(const std::string & e) {
    std::lock_guard<std::mutex> lk(g_err_mutex);
    g_last_error = e;
    LOGE("%s", e.c_str());
}

void log_callback(ggml_log_level level, const char * text, void *) {
    if (level < GGML_LOG_LEVEL_WARN || text == nullptr) return;
#if defined(__ANDROID__)
    __android_log_print(level == GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, LOG_TAG, "%s", text);
#else
    fputs(text, stderr);
#endif
}

bool abort_callback(void * data) {
    auto * e = static_cast<Engine *>(data);
    return e != nullptr && e->cancel.load(std::memory_order_relaxed);
}

inline Engine * as_engine(jlong h) { return reinterpret_cast<Engine *>(h); }

std::string jstr(JNIEnv * env, jstring s) {
    if (s == nullptr) return {};
    const char * c = env->GetStringUTFChars(s, nullptr);
    std::string out = c ? c : "";
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

std::string jbytes(JNIEnv * env, jbyteArray a) {
    if (a == nullptr) return {};
    const jsize n = env->GetArrayLength(a);
    std::string out(static_cast<size_t>(n), '\0');
    if (n > 0) env->GetByteArrayRegion(a, 0, n, reinterpret_cast<jbyte *>(&out[0]));
    return out;
}

jbyteArray to_jbytes(JNIEnv * env, const std::string & s) {
    jbyteArray a = env->NewByteArray(static_cast<jsize>(s.size()));
    if (a && !s.empty()) env->SetByteArrayRegion(a, 0, static_cast<jsize>(s.size()), reinterpret_cast<const jbyte *>(s.data()));
    return a;
}

size_t utf8_complete_prefix(const std::string & s) {
    const size_t n = s.size();
    if (n == 0) return 0;
    size_t i = n;
    int back = 0;
    while (i > 0 && back < 4) {
        --i; ++back;
        const unsigned char c = static_cast<unsigned char>(s[i]);
        if ((c & 0xC0) != 0x80) {
            size_t need = 1;
            if      ((c & 0x80) == 0x00) need = 1;
            else if ((c & 0xE0) == 0xC0) need = 2;
            else if ((c & 0xF0) == 0xE0) need = 3;
            else if ((c & 0xF8) == 0xF0) need = 4;
            return (n - i >= need) ? n : i;
        }
    }
    return n;
}

bool read_messages(JNIEnv * env, jobjectArray roles, jobjectArray contents, std::vector<common_chat_msg> & out) {
    const jsize n = roles ? env->GetArrayLength(roles) : 0;
    if (!contents || env->GetArrayLength(contents) != n) {
        set_error("roles/contents length mismatch");
        return false;
    }
    out.clear();
    out.reserve(static_cast<size_t>(n));
    for (jsize i = 0; i < n; ++i) {
        auto * r = static_cast<jstring>(env->GetObjectArrayElement(roles, i));
        auto * c = static_cast<jbyteArray>(env->GetObjectArrayElement(contents, i));
        common_chat_msg m;
        m.role    = jstr(env, r);
        m.content = jbytes(env, c);
        out.push_back(std::move(m));
        env->DeleteLocalRef(r);
        env->DeleteLocalRef(c);
    }
    return true;
}

bool render(Engine * e, const std::vector<common_chat_msg> & msgs, bool enable_thinking, common_chat_params & out) {
    try {
        common_chat_templates_inputs in;
        in.messages              = msgs;
        in.add_generation_prompt = true;
        in.use_jinja             = true;
        in.enable_thinking       = enable_thinking;
        out = common_chat_templates_apply(e->tmpls.get(), in);
        return true;
    } catch (const std::exception & ex) {
        set_error(std::string("chat template failed: ") + ex.what());
        return false;
    }
}

std::vector<llama_token> tokenize(const llama_vocab * vocab, const std::string & text, bool add_special, bool parse_special) {
    if (text.empty()) return {};
    int32_t n = -llama_tokenize(vocab, text.data(), static_cast<int32_t>(text.size()), nullptr, 0, add_special, parse_special);
    if (n <= 0) return {};
    std::vector<llama_token> toks(static_cast<size_t>(n));
    const int32_t got = llama_tokenize(vocab, text.data(), static_cast<int32_t>(text.size()), toks.data(), n, add_special, parse_special);
    if (got < 0) return {};
    toks.resize(static_cast<size_t>(got));
    return toks;
}

std::vector<llama_token> tokenize_prompt(const Engine * e, const common_chat_prompt & prompt) {
    std::vector<llama_token> all;
    bool first = true;
    for (const auto & part : prompt.parts) {
        if (part.text.empty()) continue;
        const bool add_bos = first && llama_vocab_get_add_bos(e->vocab);
        auto t = tokenize(e->vocab, part.text, add_bos, !part.is_input());
        all.insert(all.end(), t.begin(), t.end());
        first = false;
    }
    return all;
}

std::string piece(const llama_vocab * vocab, llama_token t) {
    char buf[256];
    int n = llama_token_to_piece(vocab, t, buf, sizeof(buf), 0, false);
    if (n < 0) {
        std::string big(static_cast<size_t>(-n), '\0');
        n = llama_token_to_piece(vocab, t, &big[0], static_cast<int32_t>(big.size()), 0, false);
        return n > 0 ? big.substr(0, static_cast<size_t>(n)) : std::string();
    }
    return std::string(buf, static_cast<size_t>(n));
}

int32_t eval_range(Engine * e, llama_batch_ext * batch, const std::vector<llama_token> & toks, size_t from, size_t to) {
    for (size_t start = from; start < to; start += static_cast<size_t>(e->n_batch)) {
        const size_t end = std::min(to, start + static_cast<size_t>(e->n_batch));
        llama_batch_ext_clear(batch);
        for (size_t i = start; i < end; ++i) {
            const int32_t idx = llama_batch_ext_add_token(batch, 0, toks[i]);
            if (idx < 0) return -100 + idx;
            const llama_pos pos = static_cast<llama_pos>(i);
            llama_batch_ext_set_pos(batch, idx, &pos);
        }
        if (end == to) llama_batch_ext_set_output_logits(batch, static_cast<int32_t>(end - start - 1), true);
        const int32_t rc = llama_process(e->ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (rc != 0) return rc;
        if (e->cancel.load()) return 2;
    }
    return 0;
}

int32_t sync_prompt(Engine * e, llama_batch_ext * batch, const std::vector<llama_token> & toks) {
    size_t common = 0;
    const size_t lim = std::min(e->cached.size(), toks.size());
    while (common < lim && e->cached[common] == toks[common]) ++common;
    if (common == toks.size() && common > 0) --common;

    llama_memory_t mem = llama_get_memory(e->ctx);
    if (!llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(common), -1)) {
        llama_memory_clear(mem, true);
        common = 0;
    }
    e->cached.resize(common);

    const int32_t rc = eval_range(e, batch, toks, common, toks.size());
    if (rc != 0) {
        llama_memory_clear(mem, true);
        e->cached.clear();
        return rc;
    }
    e->cached = toks;
    return 0;
}

llama_sampler * make_chain(float temp, float top_p, int32_t top_k, uint32_t seed) {
    auto * chain = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (temp <= 0.0f) {
        llama_sampler_chain_add(chain, llama_sampler_init_greedy());
        return chain;
    }
    if (top_k > 0) llama_sampler_chain_add(chain, llama_sampler_init_top_k(top_k));
    if (top_p > 0.0f && top_p < 1.0f) llama_sampler_chain_add(chain, llama_sampler_init_top_p(top_p, 1));
    llama_sampler_chain_add(chain, llama_sampler_init_temp(temp));
    llama_sampler_chain_add(chain, llama_sampler_init_dist(seed));
    return chain;
}

llama_token sample(Engine * e, llama_sampler * chain, llama_sampler * grammar, std::vector<llama_token_data> & cur) {
    const int32_t n_vocab = llama_vocab_n_tokens(e->vocab);
    const float * logits = llama_get_logits_ith(e->ctx, -1);
    if (logits == nullptr) return LLAMA_TOKEN_NULL;

    auto fill = [&]() {
        cur.resize(static_cast<size_t>(n_vocab));
        for (llama_token t = 0; t < n_vocab; ++t) cur[t] = llama_token_data{t, logits[t], 0.0f};
    };

    fill();
    llama_token_data_array arr{cur.data(), cur.size(), -1, false};
    llama_sampler_apply(chain, &arr);
    llama_token id = arr.selected >= 0 ? arr.data[arr.selected].id : LLAMA_TOKEN_NULL;

    if (grammar != nullptr && id != LLAMA_TOKEN_NULL) {
        llama_token_data single{id, 1.0f, 0.0f};
        llama_token_data_array one{&single, 1, -1, false};
        llama_sampler_apply(grammar, &one);
        if (std::isinf(single.logit) && single.logit < 0) {
            fill();
            llama_token_data_array full{cur.data(), cur.size(), -1, false};
            llama_sampler_apply(grammar, &full);
            llama_sampler_apply(chain, &full);
            id = full.selected >= 0 ? full.data[full.selected].id : LLAMA_TOKEN_NULL;
        }
    }
    if (id == LLAMA_TOKEN_NULL) return id;
    if (grammar != nullptr) llama_sampler_accept(grammar, id);
    llama_sampler_accept(chain, id);
    return id;
}

int default_threads() {
    const unsigned hc = std::thread::hardware_concurrency();
    const int n = hc == 0 ? 4 : static_cast<int>(hc);
    return std::max(1, std::min(4, n - 2 > 0 ? n - 2 : n));
}

}

#define JNI_FN(name) Java_com_openapps_fintrack_ai_llm_LlamaNative_##name

extern "C" {

JNIEXPORT void JNICALL JNI_FN(nativeBackendInit)(JNIEnv * env, jclass, jobjectArray jlibs) {
    static std::once_flag once;
    std::vector<std::string> libs;
    const jsize n = jlibs ? env->GetArrayLength(jlibs) : 0;
    for (jsize i = 0; i < n; ++i) {
        auto * js = static_cast<jstring>(env->GetObjectArrayElement(jlibs, i));
        libs.push_back(jstr(env, js));
        env->DeleteLocalRef(js);
    }
    std::call_once(once, [&]() {
        llama_log_set(log_callback, nullptr);
        std::string best;
#if defined(__ANDROID__) || defined(__linux__)
        int best_score = 0;
        for (const auto & path : libs) {
            void * h = dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL);
            if (h == nullptr) { LOGE("dlopen failed: %s", dlerror()); continue; }
            using score_fn_t = int (*)();
            auto score = reinterpret_cast<score_fn_t>(dlsym(h, "ggml_backend_score"));
            const int sc = score ? score() : 0;
            dlclose(h);
            if (sc > best_score) { best_score = sc; best = path; }
        }
#endif
        if (!best.empty()) {
            if (ggml_backend_load(best.c_str()) == nullptr) LOGE("could not load %s", best.c_str());
            else LOGI("CPU backend: %s", best.c_str());
        } else if (libs.empty()) {
            ggml_backend_load_all();
        } else {
            LOGE("no usable CPU backend among %d candidates", static_cast<int>(libs.size()));
        }
        llama_backend_init();
        LOGI("llama backend ready: %s", llama_print_system_info());
    });
}

}

namespace {

jlong load_engine(llama_model * model, const llama_model_params & mp, jint n_ctx, jint n_threads, const std::string & tmpl);

llama_model_params model_params(bool vocab_only) {
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    mp.load_mode    = LLAMA_LOAD_MODE_MMAP;
    mp.vocab_only   = vocab_only;
    return mp;
}

}

extern "C" {

JNIEXPORT jlong JNICALL JNI_FN(nativeLoad)(JNIEnv * env, jclass, jstring jpath, jint n_ctx, jint n_threads,
                                           jboolean vocab_only, jstring jtemplate_override) {
    const std::string path = jstr(env, jpath);
    const llama_model_params mp = model_params(vocab_only == JNI_TRUE);
    return load_engine(llama_model_load_from_file(path.c_str(), mp), mp, n_ctx, n_threads, jstr(env, jtemplate_override));
}

JNIEXPORT jlong JNICALL JNI_FN(nativeLoadFd)(JNIEnv * env, jclass, jint fd, jint n_ctx, jint n_threads) {
    const int own = dup(fd);
    if (own < 0) { set_error("could not duplicate model descriptor"); return 0; }
    FILE * f = fdopen(own, "rb");
    if (f == nullptr) { close(own); set_error("could not open model descriptor"); return 0; }
    const llama_model_params mp = model_params(false);
    llama_model * model = llama_model_load_from_file_ptr(f, mp);
    fclose(f);
    return load_engine(model, mp, n_ctx, n_threads, std::string());
}

}

namespace {

jlong load_engine(llama_model * model, const llama_model_params & mp, jint n_ctx, jint n_threads, const std::string & tmpl) {
    if (model == nullptr) {
        set_error("could not load model file (corrupt, unsupported architecture or out of memory)");
        return 0;
    }

    auto * e  = new Engine();
    e->model  = model;
    e->vocab  = llama_model_get_vocab(model);

    try {
        e->tmpls = common_chat_templates_init(model, tmpl);
    } catch (const std::exception & ex) {
        set_error(std::string("chat template init failed: ") + ex.what());
        llama_model_free(model);
        delete e;
        return 0;
    }

    if (!mp.vocab_only) {
        const int threads = n_threads > 0 ? n_threads : default_threads();
        llama_context_params cp = llama_context_default_params();
        const int32_t train = llama_model_n_ctx_train(model);
        cp.n_ctx           = static_cast<uint32_t>(std::max(512, std::min<int32_t>(n_ctx > 0 ? n_ctx : 4096, train > 0 ? train : 4096)));
        cp.n_batch         = 256;
        cp.n_ubatch        = 256;
        cp.n_seq_max       = 1;
        cp.n_threads       = threads;
        cp.n_threads_batch = threads;
        cp.no_perf         = true;
        cp.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
        cp.type_k          = GGML_TYPE_Q8_0;
        cp.type_v          = GGML_TYPE_Q8_0;
        e->ctx = llama_init_from_model(model, cp);
        if (e->ctx == nullptr) {
            LOGI("context with q8 KV cache failed, retrying with f16");
            cp.type_k = GGML_TYPE_F16;
            cp.type_v = GGML_TYPE_F16;
            e->ctx = llama_init_from_model(model, cp);
        }
        if (e->ctx == nullptr) {
            set_error("could not create inference context (not enough memory?)");
            llama_model_free(model);
            delete e;
            return 0;
        }
        llama_set_abort_callback(e->ctx, abort_callback, e);
        e->n_ctx   = static_cast<int32_t>(llama_n_ctx(e->ctx));
        e->n_batch = static_cast<int32_t>(llama_n_batch(e->ctx));
        LOGI("model loaded: ctx=%d batch=%d threads=%d", e->n_ctx, e->n_batch, threads);
    }
    return reinterpret_cast<jlong>(e);
}

}

extern "C" {

JNIEXPORT jlong JNICALL JNI_FN(nativeLoadEmbedderFd)(JNIEnv *, jclass, jint fd, jint n_ctx, jint n_threads) {
    const int own = dup(fd);
    if (own < 0) { set_error("could not duplicate model descriptor"); return 0; }
    FILE * f = fdopen(own, "rb");
    if (f == nullptr) { close(own); set_error("could not open model descriptor"); return 0; }
    llama_model_params mp = model_params(false);
    llama_model * model = llama_model_load_from_file_ptr(f, mp);
    fclose(f);
    if (model == nullptr) { set_error("could not load embedding model"); return 0; }

    auto * e  = new Engine();
    e->model  = model;
    e->vocab  = llama_model_get_vocab(model);

    const int threads = n_threads > 0 ? n_threads : default_threads();
    const int32_t train = llama_model_n_ctx_train(model);
    const uint32_t ctx = static_cast<uint32_t>(std::max(64, std::min<int32_t>(n_ctx > 0 ? n_ctx : 512, train > 0 ? train : 512)));
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx           = ctx;
    cp.n_batch         = ctx;
    cp.n_ubatch        = ctx;
    cp.n_seq_max       = 1;
    cp.n_threads       = threads;
    cp.n_threads_batch = threads;
    cp.embeddings      = true;
    cp.no_perf         = true;
    e->ctx = llama_init_from_model(model, cp);
    if (e->ctx != nullptr && llama_pooling_type(e->ctx) == LLAMA_POOLING_TYPE_NONE) {
        llama_free(e->ctx);
        cp.pooling_type = LLAMA_POOLING_TYPE_MEAN;
        e->ctx = llama_init_from_model(model, cp);
    }
    if (e->ctx == nullptr) {
        set_error("could not create embedding context");
        llama_model_free(model);
        delete e;
        return 0;
    }
    llama_set_abort_callback(e->ctx, abort_callback, e);
    e->n_ctx   = static_cast<int32_t>(llama_n_ctx(e->ctx));
    e->n_batch = static_cast<int32_t>(llama_n_batch(e->ctx));
    return reinterpret_cast<jlong>(e);
}

JNIEXPORT jint JNICALL JNI_FN(nativeEmbeddingSize)(JNIEnv *, jclass, jlong h) {
    Engine * e = as_engine(h);
    return e ? llama_model_n_embd(e->model) : 0;
}

JNIEXPORT jfloatArray JNICALL JNI_FN(nativeEmbed)(JNIEnv * env, jclass, jlong h, jobjectArray jtexts) {
    Engine * e = as_engine(h);
    if (e == nullptr || e->ctx == nullptr) { set_error("embedding model not loaded"); return nullptr; }
    e->cancel.store(false);
    const jsize n = jtexts ? env->GetArrayLength(jtexts) : 0;
    const int dim = llama_model_n_embd(e->model);
    std::vector<float> out(static_cast<size_t>(n) * static_cast<size_t>(dim), 0.0f);
    llama_batch_ext * batch = llama_batch_ext_init(e->ctx);
    llama_memory_t mem = llama_get_memory(e->ctx);
    bool ok = true;

    for (jsize t = 0; t < n && ok; ++t) {
        auto * jb = static_cast<jbyteArray>(env->GetObjectArrayElement(jtexts, t));
        const std::string text = jbytes(env, jb);
        env->DeleteLocalRef(jb);

        std::vector<llama_token> toks = tokenize(e->vocab, text, true, false);
        if (toks.empty()) continue;
        if (static_cast<int32_t>(toks.size()) > e->n_batch) {
            const llama_token last = toks.back();
            toks.resize(static_cast<size_t>(e->n_batch));
            if (llama_vocab_get_add_eos(e->vocab) || llama_vocab_get_add_sep(e->vocab)) toks.back() = last;
        }

        if (mem) llama_memory_clear(mem, true);
        llama_batch_ext_clear(batch);
        for (size_t i = 0; i < toks.size(); ++i) {
            const int32_t idx = llama_batch_ext_add_token(batch, 0, toks[i]);
            const llama_pos pos = static_cast<llama_pos>(i);
            llama_batch_ext_set_pos(batch, idx, &pos);
            llama_batch_ext_set_output_logits(batch, idx, true);
        }
        const int32_t rc = llama_process(e->ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (rc != 0) { set_error("embedding failed: " + std::to_string(rc)); ok = false; break; }

        const float * v = llama_get_embeddings_seq(e->ctx, 0);
        if (v == nullptr) { set_error("model returned no sentence embedding"); ok = false; break; }
        double norm = 0.0;
        for (int i = 0; i < dim; ++i) norm += static_cast<double>(v[i]) * v[i];
        const float inv = norm > 0.0 ? static_cast<float>(1.0 / std::sqrt(norm)) : 0.0f;
        float * dst = out.data() + static_cast<size_t>(t) * static_cast<size_t>(dim);
        for (int i = 0; i < dim; ++i) dst[i] = v[i] * inv;
    }
    llama_batch_ext_free(batch);
    if (!ok) return nullptr;
    jfloatArray arr = env->NewFloatArray(static_cast<jsize>(out.size()));
    if (arr && !out.empty()) env->SetFloatArrayRegion(arr, 0, static_cast<jsize>(out.size()), out.data());
    return arr;
}

JNIEXPORT void JNICALL JNI_FN(nativeFree)(JNIEnv *, jclass, jlong h) {
    Engine * e = as_engine(h);
    if (e == nullptr) return;
    if (e->ctx)   llama_free(e->ctx);
    e->tmpls.reset();
    if (e->model) llama_model_free(e->model);
    delete e;
}

JNIEXPORT void JNICALL JNI_FN(nativeCancel)(JNIEnv *, jclass, jlong h) {
    Engine * e = as_engine(h);
    if (e) e->cancel.store(true);
}

JNIEXPORT void JNICALL JNI_FN(nativeResetCache)(JNIEnv *, jclass, jlong h) {
    Engine * e = as_engine(h);
    if (e == nullptr || e->ctx == nullptr) return;
    llama_memory_clear(llama_get_memory(e->ctx), true);
    e->cached.clear();
}

JNIEXPORT jstring JNICALL JNI_FN(nativeLastError)(JNIEnv * env, jclass) {
    std::lock_guard<std::mutex> lk(g_err_mutex);
    return env->NewStringUTF(g_last_error.c_str());
}

JNIEXPORT jstring JNICALL JNI_FN(nativeModelInfo)(JNIEnv * env, jclass, jlong h) {
    Engine * e = as_engine(h);
    if (e == nullptr) return env->NewStringUTF("");
    char desc[256] = {0};
    llama_model_desc(e->model, desc, sizeof(desc));
    for (char & c : desc) if (c == '|') c = '/';
    std::string s = std::string(desc) + "|" + std::to_string(llama_model_n_params(e->model)) + "|" +
                    std::to_string(llama_model_size(e->model)) + "|" + std::to_string(llama_model_n_ctx_train(e->model)) + "|" +
                    std::to_string(e->n_ctx);
    return env->NewStringUTF(s.c_str());
}

JNIEXPORT jbyteArray JNICALL JNI_FN(nativeFormatChat)(JNIEnv * env, jclass, jlong h, jobjectArray roles,
                                                      jobjectArray contents, jboolean enable_thinking) {
    Engine * e = as_engine(h);
    if (e == nullptr) return nullptr;
    std::vector<common_chat_msg> msgs;
    if (!read_messages(env, roles, contents, msgs)) return nullptr;
    common_chat_params p;
    if (!render(e, msgs, enable_thinking == JNI_TRUE, p)) return nullptr;
    return to_jbytes(env, p.prompt.str());
}

JNIEXPORT jint JNICALL JNI_FN(nativeCountChatTokens)(JNIEnv * env, jclass, jlong h, jobjectArray roles,
                                                     jobjectArray contents, jboolean enable_thinking) {
    Engine * e = as_engine(h);
    if (e == nullptr) return -1;
    std::vector<common_chat_msg> msgs;
    if (!read_messages(env, roles, contents, msgs)) return -1;
    common_chat_params p;
    if (!render(e, msgs, enable_thinking == JNI_TRUE, p)) return -1;
    return static_cast<jint>(tokenize_prompt(e, p.prompt).size());
}

JNIEXPORT jboolean JNICALL JNI_FN(nativeCheckGrammar)(JNIEnv * env, jclass, jlong h, jbyteArray jgrammar) {
    Engine * e = as_engine(h);
    if (e == nullptr) return JNI_FALSE;
    const std::string g = jbytes(env, jgrammar);
    llama_sampler * s = llama_sampler_init_grammar(e->vocab, g.c_str(), "root");
    if (s == nullptr) return JNI_FALSE;
    llama_sampler_free(s);
    return JNI_TRUE;
}

JNIEXPORT jint JNICALL JNI_FN(nativeGenerate)(JNIEnv * env, jclass, jlong h, jobjectArray roles, jobjectArray contents,
                                              jboolean enable_thinking, jbyteArray jgrammar, jint max_tokens,
                                              jfloat temp, jfloat top_p, jint top_k, jint seed, jobject listener) {
    Engine * e = as_engine(h);
    if (e == nullptr || e->ctx == nullptr) { set_error("model not loaded"); return -1; }
    e->cancel.store(false);

    jclass    lcls   = env->GetObjectClass(listener);
    jmethodID on_txt = env->GetMethodID(lcls, "onText", "([B)Z");
    env->DeleteLocalRef(lcls);
    if (on_txt == nullptr) { set_error("listener has no onText([B)Z"); return -1; }

    std::vector<common_chat_msg> msgs;
    if (!read_messages(env, roles, contents, msgs)) return -1;
    common_chat_params params;
    if (!render(e, msgs, enable_thinking == JNI_TRUE, params)) return -1;

    const std::vector<llama_token> prompt = tokenize_prompt(e, params.prompt);
    if (prompt.empty()) { set_error("empty prompt"); return -1; }
    const int32_t room = e->n_ctx - static_cast<int32_t>(prompt.size()) - 1;
    if (room < 32) {
        set_error("prompt too long: " + std::to_string(prompt.size()) + " tokens, context " + std::to_string(e->n_ctx));
        return 3;
    }
    const int32_t budget = std::min(std::max<int32_t>(1, max_tokens), room);

    llama_sampler * grammar = nullptr;
    const std::string gstr = jbytes(env, jgrammar);
    if (!gstr.empty()) {
        grammar = llama_sampler_init_grammar(e->vocab, gstr.c_str(), "root");
        if (grammar == nullptr) { set_error("invalid grammar"); return -2; }
    }
    llama_sampler * chain = make_chain(temp, top_p, top_k, seed < 0 ? LLAMA_DEFAULT_SEED : static_cast<uint32_t>(seed));

    llama_batch_ext * batch = llama_batch_ext_init(e->ctx);
    int32_t status = sync_prompt(e, batch, prompt);
    if (status == 2) status = 1;
    else if (status != 0) set_error("prompt evaluation failed: " + std::to_string(status));

    std::vector<llama_token_data> cur;
    std::string pending;

    for (int32_t i = 0; status == 0 && i < budget; ++i) {
        if (e->cancel.load()) { status = 1; break; }
        const llama_token id = sample(e, chain, grammar, cur);
        if (id == LLAMA_TOKEN_NULL) { set_error("sampling failed"); status = -3; break; }
        if (llama_vocab_is_eog(e->vocab, id)) break;

        pending += piece(e->vocab, id);
        const size_t ok = utf8_complete_prefix(pending);
        if (ok > 0) {
            jbyteArray chunk = to_jbytes(env, pending.substr(0, ok));
            const jboolean go = env->CallBooleanMethod(listener, on_txt, chunk);
            env->DeleteLocalRef(chunk);
            pending.erase(0, ok);
            if (env->ExceptionCheck()) { status = -4; break; }
            if (go == JNI_FALSE) { status = 1; break; }
        }

        llama_batch_ext_clear(batch);
        const int32_t idx = llama_batch_ext_add_token(batch, 0, id);
        const llama_pos pos = static_cast<llama_pos>(e->cached.size());
        llama_batch_ext_set_pos(batch, idx, &pos);
        llama_batch_ext_set_output_logits(batch, idx, true);
        e->cached.push_back(id);
        const int32_t rc = llama_process(e->ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (rc == 2) { status = 1; break; }
        if (rc != 0) { set_error("decode failed: " + std::to_string(rc)); status = rc < 0 ? rc : -5; break; }
        if (static_cast<int32_t>(e->cached.size()) >= e->n_ctx - 1) break;
    }

    if (!pending.empty() && status == 0) {
        jbyteArray chunk = to_jbytes(env, pending);
        env->CallBooleanMethod(listener, on_txt, chunk);
        env->DeleteLocalRef(chunk);
        if (env->ExceptionCheck()) status = -4;
    }

    if (status != 0) {
        llama_memory_t mem = llama_get_memory(e->ctx);
        const llama_pos last = llama_memory_seq_pos_max(mem, 0);
        const size_t keep = last < 0 ? 0 : std::min(e->cached.size(), static_cast<size_t>(last) + 1);
        if (status == 1 && keep > 0) {
            e->cached.resize(keep);
            llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(keep), -1);
        } else {
            llama_memory_clear(mem, true);
            e->cached.clear();
        }
    }

    llama_batch_ext_free(batch);
    llama_sampler_free(chain);
    if (grammar) llama_sampler_free(grammar);
    return status;
}

}
