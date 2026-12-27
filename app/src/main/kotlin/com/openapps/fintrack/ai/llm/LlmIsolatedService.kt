/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.llm

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import android.util.Log
import kotlinx.coroutines.runBlocking

class LlmIsolatedService : Service() {

    @Volatile private var engine: LlamaEngine? = null

    @Volatile private var embedder: EmbedEngine? = null

    private fun embedderFor(cpuLibs: Array<String>): EmbedEngine =
        embedder ?: synchronized(this) { embedder ?: EmbedEngine(cpuLibs).also { embedder = it } }

    private fun engineFor(cpuLibs: Array<String>): LlamaEngine =
        engine ?: synchronized(this) { engine ?: LlamaEngine(cpuLibs).also { engine = it } }

    private val binder = object : ILlmService.Stub() {

        override fun load(model: ParcelFileDescriptor?, contextSize: Int, threads: Int, cpuLibPaths: Array<String>?): String {
            if (model == null) return "No model file"
            return try {
                if (!LlamaNative.ensureLoaded()) return "On-device AI is not available for this processor"
                model.use { pfd ->
                    runBlocking { engineFor(cpuLibPaths ?: emptyArray()).loadFd(pfd.fd, "model", contextSize, threads) }
                }
                ""
            } catch (t: Throwable) {
                Log.e(TAG, "load failed", t)
                t.message ?: "The model could not be loaded"
            }
        }

        override fun unload() {
            runCatching { runBlocking { engine?.unload() } }
        }

        override fun modelInfo(): String = engine?.rawInfo() ?: ""

        override fun countTokens(roles: Array<String>?, contents: Array<String>?, enableThinking: Boolean): Int = try {
            val e = engine ?: return -1
            runBlocking { e.countTokens(turns(roles, contents), enableThinking) }
        } catch (t: Throwable) { -1 }

        override fun checkGrammar(grammar: String?): Boolean = try {
            val e = engine ?: return false
            runBlocking { e.isGrammarValid(grammar ?: "") }
        } catch (t: Throwable) { false }

        override fun generate(
            roles: Array<String>?, contents: Array<String>?, enableThinking: Boolean, grammar: String?,
            maxTokens: Int, temperature: Float, topP: Float, topK: Int, seed: Int,
            callback: ILlmTextCallback?, textOut: Array<String>?
        ): Int {
            val e = engine ?: return -1
            return try {
                val params = GenerationParams(maxTokens, temperature, topP, topK, seed, grammar?.takeIf { it.isNotEmpty() }, enableThinking)
                val result = runBlocking {
                    e.generate(turns(roles, contents), params) { chunk ->
                        try { callback?.onText(chunk) } catch (_: RemoteException) { e.cancel() }
                    }
                }
                val (code, text) = when (result) {
                    is GenerationResult.Done -> 0 to result.text
                    is GenerationResult.Cancelled -> 1 to result.partialText
                    is GenerationResult.PromptTooLong -> 3 to ""
                    is GenerationResult.Failed -> -1 to ""
                }
                if (textOut != null && textOut.isNotEmpty()) textOut[0] = text
                code
            } catch (t: Throwable) {
                Log.e(TAG, "generate failed", t)
                -1
            }
        }

        override fun cancel() { engine?.cancel() }

        override fun resetCache() { runCatching { runBlocking { engine?.resetCache() } } }

        override fun lastError(): String = runCatching { engine?.lastError() }.getOrNull() ?: ""

        override fun loadEmbedder(model: ParcelFileDescriptor?, cpuLibPaths: Array<String>?): String {
            if (model == null) return "No model file"
            return try {
                if (!LlamaNative.ensureLoaded()) return "On-device AI is not available for this processor"
                model.use { pfd -> runBlocking { embedderFor(cpuLibPaths ?: emptyArray()).loadFd(pfd.fd) } }
                ""
            } catch (t: Throwable) {
                Log.e(TAG, "embedder load failed", t)
                t.message ?: "The notes search model could not be loaded"
            }
        }

        override fun unloadEmbedder() { runCatching { runBlocking { embedder?.unload() } } }

        override fun embed(texts: Array<String>?): FloatArray? = try {
            val e = embedder
            if (e == null || texts == null) null
            else runBlocking { e.embed(texts.toList()) }?.let { vs ->
                val d = e.dimension
                FloatArray(vs.size * d).also { out -> vs.forEachIndexed { i, v -> v.copyInto(out, i * d) } }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "embed failed", t)
            null
        }

        override fun embeddingSize(): Int = embedder?.dimension ?: 0
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onUnbind(intent: Intent?): Boolean {
        runCatching { runBlocking { engine?.unload() } }
        runCatching { runBlocking { embedder?.unload() } }
        stopSelf()
        Process.killProcess(Process.myPid())
        return false
    }

    private fun turns(roles: Array<String>?, contents: Array<String>?): List<ChatTurn> {
        val r = roles ?: emptyArray()
        val c = contents ?: emptyArray()
        require(r.size == c.size) { "roles/contents mismatch" }
        return r.indices.map { ChatTurn(ChatRole.fromWire(r[it]), c[it]) }
    }

    private companion object { const val TAG = "LlmIsolatedService" }
}
