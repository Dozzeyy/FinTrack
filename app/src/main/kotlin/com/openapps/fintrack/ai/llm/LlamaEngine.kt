/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.llm

import com.openapps.fintrack.ai.chat.LlmBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

enum class ChatRole(val wire: String) {
    SYSTEM("system"), USER("user"), ASSISTANT("assistant");

    companion object {
        fun fromWire(w: String): ChatRole = entries.firstOrNull { it.wire == w } ?: USER
    }
}

data class ChatTurn(val role: ChatRole, val content: String)

data class GenerationParams(
    val maxTokens: Int = 512,
    val temperature: Float = 0.3f,
    val topP: Float = 0.9f,
    val topK: Int = 40,
    val seed: Int = -1,
    val grammar: String? = null,
    val enableThinking: Boolean = false
)

sealed class GenerationResult {
    data class Done(val text: String) : GenerationResult()
    data class Cancelled(val partialText: String) : GenerationResult()
    data class PromptTooLong(val message: String) : GenerationResult()
    data class Failed(val message: String) : GenerationResult()
}

data class ModelInfo(
    val description: String,
    val parameterCount: Long,
    val sizeBytes: Long,
    val trainedContext: Int,
    val context: Int
)

class LlmUnavailableException(message: String) : Exception(message)

class LlamaEngine(private val cpuLibPaths: Array<String> = emptyArray()) : LlmBackend {

    private val mutex = Mutex()
    @Volatile private var handle: Long = 0L
    @Volatile var loadedPath: String? = null
        private set
    @Volatile var info: ModelInfo? = null
        private set

    val isLoaded: Boolean get() = handle != 0L

    override val contextSize: Int get() = info?.context ?: 0

    private fun ensureBackend() {
        if (!LlamaNative.ensureLoaded()) {
            throw LlmUnavailableException("On-device AI is not available for this CPU architecture.")
        }
        LlamaNative.nativeBackendInit(cpuLibPaths)
    }

    suspend fun load(path: String, contextSize: Int, threads: Int = 0) = mutex.withLock {
        withContext(Dispatchers.IO) {
            ensureBackend()
            freeLocked()
            val h = LlamaNative.nativeLoad(path, contextSize, threads, false, null)
            if (h == 0L) throw LlmUnavailableException(LlamaNative.nativeLastError().ifBlank { "Model failed to load" })
            handle = h
            loadedPath = path
            info = parseInfo(LlamaNative.nativeModelInfo(h))
        }
    }

    suspend fun loadFd(fd: Int, label: String, contextSize: Int, threads: Int = 0) = mutex.withLock {
        withContext(Dispatchers.IO) {
            ensureBackend()
            freeLocked()
            val h = LlamaNative.nativeLoadFd(fd, contextSize, threads)
            if (h == 0L) throw LlmUnavailableException(LlamaNative.nativeLastError().ifBlank { "Model failed to load" })
            handle = h
            loadedPath = label
            info = parseInfo(LlamaNative.nativeModelInfo(h))
        }
    }

    suspend fun unload() = mutex.withLock { withContext(Dispatchers.IO) { freeLocked() } }

    suspend fun resetCache() = mutex.withLock {
        val h = handle
        if (h != 0L) withContext(Dispatchers.IO) { LlamaNative.nativeResetCache(h) }
    }

    fun cancel() {
        val h = handle
        if (h != 0L) LlamaNative.nativeCancel(h)
    }

    override suspend fun countTokens(turns: List<ChatTurn>): Int = countTokens(turns, false)

    suspend fun countTokens(turns: List<ChatTurn>, enableThinking: Boolean): Int = mutex.withLock {
        val h = requireHandle()
        withContext(Dispatchers.IO) {
            val (roles, contents) = turns.toArrays()
            LlamaNative.nativeCountChatTokens(h, roles, contents, enableThinking)
        }
    }

    suspend fun formatChat(turns: List<ChatTurn>, enableThinking: Boolean = false): String = mutex.withLock {
        val h = requireHandle()
        withContext(Dispatchers.IO) {
            val (roles, contents) = turns.toArrays()
            LlamaNative.nativeFormatChat(h, roles, contents, enableThinking)?.toString(Charsets.UTF_8) ?: ""
        }
    }

    suspend fun isGrammarValid(grammar: String): Boolean = mutex.withLock {
        val h = requireHandle()
        withContext(Dispatchers.IO) { LlamaNative.nativeCheckGrammar(h, grammar.toByteArray(Charsets.UTF_8)) }
    }

    override suspend fun generate(
        turns: List<ChatTurn>,
        params: GenerationParams,
        onText: (String) -> Unit
    ): GenerationResult = mutex.withLock {
        val h = requireHandle()
        val (roles, contents) = turns.toArrays()
        val out = StringBuilder()
        val finished = AtomicBoolean(false)

        coroutineScope {
            val watcher = launch {
                try { awaitCancellation() } finally { if (!finished.get()) LlamaNative.nativeCancel(h) }
            }
            val rc = try {
                withContext(Dispatchers.IO) {
                    LlamaNative.nativeGenerate(
                        h, roles, contents, params.enableThinking,
                        params.grammar?.toByteArray(Charsets.UTF_8),
                        params.maxTokens, params.temperature, params.topP, params.topK, params.seed
                    ) { bytes ->
                        val chunk = String(bytes, Charsets.UTF_8)
                        out.append(chunk)
                        onText(chunk)
                        true
                    }
                }
            } finally {
                finished.set(true)
                watcher.cancel()
            }
            when (rc) {
                0 -> GenerationResult.Done(out.toString())
                1 -> GenerationResult.Cancelled(out.toString())
                3 -> GenerationResult.PromptTooLong(LlamaNative.nativeLastError())
                else -> GenerationResult.Failed(LlamaNative.nativeLastError().ifBlank { "Generation failed ($rc)" })
            }
        }
    }

    private fun requireHandle(): Long {
        val h = handle
        if (h == 0L) throw LlmUnavailableException("No model is loaded")
        return h
    }

    private fun freeLocked() {
        val h = handle
        handle = 0L
        loadedPath = null
        info = null
        if (h != 0L) LlamaNative.nativeFree(h)
    }

    private fun List<ChatTurn>.toArrays(): Pair<Array<String>, Array<ByteArray>> =
        Pair(Array(size) { this[it].role.wire }, Array(size) { this[it].content.toByteArray(Charsets.UTF_8) })

    companion object {
        fun parseInfo(raw: String): ModelInfo? {
            val p = raw.split('|')
            if (p.size < 5) return null
            return ModelInfo(p[0], p[1].toLongOrNull() ?: 0, p[2].toLongOrNull() ?: 0, p[3].toIntOrNull() ?: 0, p[4].toIntOrNull() ?: 0)
        }
    }

    fun rawInfo(): String = handle.takeIf { it != 0L }?.let { LlamaNative.nativeModelInfo(it) } ?: ""

    fun lastError(): String = LlamaNative.nativeLastError()
}
