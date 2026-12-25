/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.llm

fun interface NativeTextListener {
    fun onText(utf8: ByteArray): Boolean
}

object LlamaNative {

    @Volatile private var loaded = false

    @Synchronized
    fun ensureLoaded(): Boolean {
        if (loaded) return true
        return try {
            System.loadLibrary("fintrack_llm")
            loaded = true
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    @JvmStatic external fun nativeBackendInit(cpuLibPaths: Array<String>)

    @JvmStatic external fun nativeLoad(
        path: String,
        nCtx: Int,
        nThreads: Int,
        vocabOnly: Boolean,
        templateOverride: String?
    ): Long

    @JvmStatic external fun nativeLoadFd(fd: Int, nCtx: Int, nThreads: Int): Long

    @JvmStatic external fun nativeLoadEmbedderFd(fd: Int, nCtx: Int, nThreads: Int): Long
    @JvmStatic external fun nativeEmbeddingSize(handle: Long): Int
    @JvmStatic external fun nativeEmbed(handle: Long, texts: Array<ByteArray>): FloatArray?

    @JvmStatic external fun nativeFree(handle: Long)
    @JvmStatic external fun nativeCancel(handle: Long)
    @JvmStatic external fun nativeResetCache(handle: Long)
    @JvmStatic external fun nativeLastError(): String
    @JvmStatic external fun nativeModelInfo(handle: Long): String

    @JvmStatic external fun nativeFormatChat(
        handle: Long, roles: Array<String>, contents: Array<ByteArray>, enableThinking: Boolean
    ): ByteArray?

    @JvmStatic external fun nativeCountChatTokens(
        handle: Long, roles: Array<String>, contents: Array<ByteArray>, enableThinking: Boolean
    ): Int

    @JvmStatic external fun nativeCheckGrammar(handle: Long, grammar: ByteArray): Boolean

    @JvmStatic external fun nativeGenerate(
        handle: Long,
        roles: Array<String>,
        contents: Array<ByteArray>,
        enableThinking: Boolean,
        grammar: ByteArray?,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        seed: Int,
        listener: NativeTextListener
    ): Int
}
