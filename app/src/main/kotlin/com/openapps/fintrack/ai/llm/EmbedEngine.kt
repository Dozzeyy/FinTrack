/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.llm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class EmbedEngine(private val cpuLibPaths: Array<String> = emptyArray()) {

    private val mutex = Mutex()
    @Volatile private var handle = 0L
    @Volatile var dimension = 0
        private set

    val isLoaded: Boolean get() = handle != 0L

    suspend fun loadFd(fd: Int, contextSize: Int = 512, threads: Int = 0) = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!LlamaNative.ensureLoaded()) throw LlmUnavailableException("On-device AI is not available for this processor")
            LlamaNative.nativeBackendInit(cpuLibPaths)
            freeLocked()
            val h = LlamaNative.nativeLoadEmbedderFd(fd, contextSize, threads)
            if (h == 0L) throw LlmUnavailableException(LlamaNative.nativeLastError().ifBlank { "Embedding model failed to load" })
            handle = h
            dimension = LlamaNative.nativeEmbeddingSize(h)
        }
    }

    suspend fun embed(texts: List<String>): List<FloatArray>? = mutex.withLock {
        val h = handle
        if (h == 0L || texts.isEmpty()) return@withLock if (texts.isEmpty()) emptyList() else null
        withContext(Dispatchers.IO) {
            val flat = LlamaNative.nativeEmbed(h, Array(texts.size) { texts[it].toByteArray(Charsets.UTF_8) }) ?: return@withContext null
            val d = dimension
            if (d <= 0 || flat.size != d * texts.size) return@withContext null
            List(texts.size) { i -> flat.copyOfRange(i * d, (i + 1) * d) }
        }
    }

    fun cancel() { val h = handle; if (h != 0L) LlamaNative.nativeCancel(h) }

    suspend fun unload() = mutex.withLock { withContext(Dispatchers.IO) { freeLocked() } }

    private fun freeLocked() {
        val h = handle
        handle = 0L
        dimension = 0
        if (h != 0L) LlamaNative.nativeFree(h)
    }
}
