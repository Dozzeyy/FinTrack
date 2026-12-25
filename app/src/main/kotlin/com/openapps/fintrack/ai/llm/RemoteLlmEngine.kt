/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.llm

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.DeadObjectException
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import com.openapps.fintrack.ai.chat.LlmBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

class RemoteLlmEngine(private val context: Context) : LlmBackend {

    private val mutex = Mutex()
    @Volatile private var service: ILlmService? = null
    @Volatile private var connection: ServiceConnection? = null

    @Volatile var loadedPath: String? = null
        private set
    @Volatile var info: ModelInfo? = null
        private set

    val isLoaded: Boolean get() = service != null && loadedPath != null

    override val contextSize: Int get() = info?.context ?: 0

    private fun cpuLibraries(): Array<String> =
        File(context.applicationInfo.nativeLibraryDir)
            .listFiles { f -> f.name.startsWith("libggml-cpu") && f.name.endsWith(".so") }
            .orEmpty()
            .map { it.absolutePath }
            .toTypedArray()

    @Volatile var embedderPath: String? = null
        private set

    private fun markDead() {
        service = null
        loadedPath = null
        info = null
        embedderPath = null
    }

    private suspend fun bind(): ILlmService = withTimeout(20_000) {
        suspendCancellableCoroutine { cont ->
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    val svc = ILlmService.Stub.asInterface(binder)
                    service = svc
                    if (cont.isActive) cont.resume(svc)
                }
                override fun onServiceDisconnected(name: ComponentName?) = markDead()
                override fun onBindingDied(name: ComponentName?) {
                    markDead()
                    runCatching { context.unbindService(this) }
                    if (connection === this) connection = null
                }
                override fun onNullBinding(name: ComponentName?) {
                    if (cont.isActive) cont.cancel(IllegalStateException("AI service unavailable"))
                }
            }
            connection = conn
            val ok = context.bindService(Intent(context, LlmIsolatedService::class.java), conn, Context.BIND_AUTO_CREATE)
            if (!ok) {
                connection = null
                cont.cancel(IllegalStateException("Could not start the AI process"))
            }
            cont.invokeOnCancellation { if (service == null) unbindQuietly() }
        }
    }

    private fun unbindQuietly() {
        val c = connection ?: return
        connection = null
        runCatching { context.unbindService(c) }
    }

    suspend fun load(file: File, contextSize: Int, threads: Int = 0) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val svc = service ?: bind()
            val err = try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    svc.load(pfd, contextSize, threads, cpuLibraries())
                }
            } catch (e: RemoteException) {
                markDead(); unbindQuietly()
                throw LlmUnavailableException("The AI process stopped while loading the model (not enough memory, or the file is damaged).")
            }
            if (err.isNotEmpty()) throw LlmUnavailableException(err)
            loadedPath = file.absolutePath
            info = LlamaEngine.parseInfo(svc.modelInfo())
        }
    }

    suspend fun loadEmbedder(file: File) = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (embedderPath == file.absolutePath && service != null) return@withContext
            val svc = service ?: bind()
            val err = try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd -> svc.loadEmbedder(pfd, cpuLibraries()) }
            } catch (e: RemoteException) {
                markDead(); unbindQuietly()
                throw LlmUnavailableException("The AI process stopped while loading the notes search model.")
            }
            if (err.isNotEmpty()) throw LlmUnavailableException(err)
            embedderPath = file.absolutePath
        }
    }

    suspend fun embed(texts: List<String>): List<FloatArray>? = mutex.withLock {
        val svc = service ?: return@withLock null
        if (embedderPath == null) return@withLock null
        if (texts.isEmpty()) return@withLock emptyList()
        withContext(Dispatchers.IO) {
            try {
                val flat = svc.embed(texts.toTypedArray()) ?: return@withContext null
                val d = svc.embeddingSize()
                if (d <= 0 || flat.size != d * texts.size) null
                else List(texts.size) { i -> flat.copyOfRange(i * d, (i + 1) * d) }
            } catch (e: RemoteException) {
                markDead(); null
            }
        }
    }

    suspend fun unload() = mutex.withLock {
        withContext(Dispatchers.IO) {
            markDead()
            unbindQuietly()
        }
    }

    fun cancel() {
        runCatching { service?.cancel() }
    }

    suspend fun resetCache() = mutex.withLock {
        withContext(Dispatchers.IO) { runCatching { service?.resetCache() } }
        Unit
    }

    override suspend fun countTokens(turns: List<ChatTurn>): Int = mutex.withLock {
        val svc = service ?: throw LlmUnavailableException("No model is loaded")
        withContext(Dispatchers.IO) {
            try {
                svc.countTokens(roles(turns), contents(turns), false)
            } catch (e: RemoteException) {
                markDead(); -1
            }
        }
    }

    override suspend fun generate(
        turns: List<ChatTurn>,
        params: GenerationParams,
        onText: (String) -> Unit
    ): GenerationResult = mutex.withLock {
        val svc = service ?: return@withLock GenerationResult.Failed("The AI model is not loaded.")
        val finished = AtomicBoolean(false)
        val callback = object : ILlmTextCallback.Stub() {
            override fun onText(chunk: String?) {
                if (!finished.get() && chunk != null) onText(chunk)
            }
        }
        val textOut = arrayOfNulls<String>(1)

        coroutineScope {
            val watcher = launch {
                try { awaitCancellation() } finally { if (!finished.get()) this@RemoteLlmEngine.cancel() }
            }
            val rc = try {
                withContext(Dispatchers.IO) {
                    svc.generate(
                        roles(turns), contents(turns), params.enableThinking, params.grammar ?: "",
                        params.maxTokens, params.temperature, params.topP, params.topK, params.seed,
                        callback, textOut
                    )
                }
            } catch (e: DeadObjectException) {
                markDead(); unbindQuietly()
                -100
            } catch (e: RemoteException) {
                -101
            } finally {
                finished.set(true)
                watcher.cancel()
            }
            val text = textOut[0] ?: ""
            when (rc) {
                0 -> GenerationResult.Done(text)
                1 -> GenerationResult.Cancelled(text)
                3 -> GenerationResult.PromptTooLong(lastError())
                -100 -> GenerationResult.Failed("The AI process stopped unexpectedly (possibly out of memory). It will restart with your next question.")
                else -> GenerationResult.Failed(lastError().ifBlank { "Generation failed ($rc)" })
            }
        }
    }

    private fun lastError(): String = runCatching { service?.lastError() }.getOrNull() ?: ""

    private fun roles(turns: List<ChatTurn>) = Array(turns.size) { turns[it].role.wire }
    private fun contents(turns: List<ChatTurn>) = Array(turns.size) { turns[it].content }
}
