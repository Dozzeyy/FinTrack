/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.model

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.openapps.fintrack.data.DohNetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

class ModelDownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    companion object {
        const val UNIQUE_NAME = "ai_model_download"
        const val UNIQUE_NAME_EMBEDDER = "ai_model_download_embedder"

        fun uniqueNameFor(model: CatalogModel) =
            if (model.kind == CatalogModel.Kind.EMBEDDING) UNIQUE_NAME_EMBEDDER else UNIQUE_NAME
        const val KEY_MODEL_ID = "model_id"
        const val KEY_PROGRESS = "progress"
        const val KEY_PHASE = "phase"
        const val KEY_DONE_BYTES = "done"
        const val KEY_TOTAL_BYTES = "total"
        const val KEY_ERROR = "error"
        private const val CHANNEL = "ai_model_download"
        private const val NOTIFICATION_ID = 0x41D0

        fun enqueue(context: Context, model: CatalogModel, allowMetered: Boolean, restart: Boolean = true) {
            val req = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setInputData(workDataOf(KEY_MODEL_ID to model.id))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (allowMetered) NetworkType.CONNECTED else NetworkType.UNMETERED)
                        .setRequiresStorageNotLow(true)
                        .build()
                )
                .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(uniqueNameFor(model))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueNameFor(model), if (restart) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, req
            )
        }

        fun cancel(context: Context, embedder: Boolean = false) {
            WorkManager.getInstance(context).cancelUniqueWork(if (embedder) UNIQUE_NAME_EMBEDDER else UNIQUE_NAME)
        }
    }

    private val store = ModelStore(applicationContext)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val model = ModelCatalog.byId(inputData.getString(KEY_MODEL_ID))
            ?: return@withContext Result.failure(workDataOf(KEY_ERROR to "Unknown model"))

        val target = java.io.File(store.dir, model.fileName)
        if (target.exists() && ModelStore.isGguf(target)) return@withContext Result.success()

        val part = store.partFile(model)
        if (model.sizeBytes - part.length() + ModelStore.SAFETY_MARGIN > store.freeBytes()) {
            return@withContext Result.failure(workDataOf(KEY_ERROR to "Not enough free storage (needs about ${model.sizeBytes / 1_000_000} MB)"))
        }

        try { setForeground(foregroundInfo(model, 0f, "Starting download")) } catch (_: Exception) { }

        try {
            download(model, part)
        } catch (e: IOException) {
            return@withContext if (runAttemptCount < 8) Result.retry()
            else Result.failure(workDataOf(KEY_ERROR to "Download failed: ${e.message}"))
        }

        setProgress(workDataOf(KEY_PHASE to "verify", KEY_PROGRESS to 0f))
        if (!ModelStore.isGguf(part)) {
            part.delete()
            return@withContext Result.failure(workDataOf(KEY_ERROR to "The downloaded file is not a valid model"))
        }
        model.sha256?.let { expected ->
            var last = 0L
            val actual = ModelStore.sha256(part) { p ->
                val now = System.currentTimeMillis()
                if (now - last > 500) {
                    last = now
                    setProgressAsync(workDataOf(KEY_PHASE to "verify", KEY_PROGRESS to p))
                    notifyProgress(model, p, "Verifying")
                }
            }
            if (!actual.equals(expected, ignoreCase = true)) {
                part.delete()
                return@withContext Result.failure(workDataOf(KEY_ERROR to "Checksum mismatch - the file was corrupted or changed. Please try again."))
            }
        }
        if (!part.renameTo(target)) return@withContext Result.failure(workDataOf(KEY_ERROR to "Could not save the model file"))
        if (model.kind == CatalogModel.Kind.CHAT && store.selectedFileName == null) store.selectedFileName = target.name
        Result.success()
    }

    private suspend fun download(model: CatalogModel, part: java.io.File) {
        val client = DohNetworkClient.createClientBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .build()

        var offset = if (part.exists()) part.length() else 0L
        val req = Request.Builder().url(model.url)
            .header("User-Agent", "FinTrack-Android")
            .apply { if (offset > 0) header("Range", "bytes=$offset-") }
            .build()

        client.newCall(req).execute().use { resp ->
            if (resp.code == 416) return
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            if (offset > 0 && resp.code != 206) offset = 0L
            val body = resp.body ?: throw IOException("Empty response")
            val total = if (resp.code == 206) offset + body.contentLength() else body.contentLength().takeIf { it > 0 } ?: model.sizeBytes

            FileOutputStream(part, offset > 0).use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(256 * 1024)
                    var done = offset
                    var lastReport = 0L
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 700) {
                            lastReport = now
                            val p = (done.toDouble() / total).toFloat().coerceIn(0f, 1f)
                            setProgress(Data.Builder()
                                .putString(KEY_PHASE, "download").putFloat(KEY_PROGRESS, p)
                                .putLong(KEY_DONE_BYTES, done).putLong(KEY_TOTAL_BYTES, total).build())
                            notifyProgress(model, p, "${done / 1_000_000} / ${total / 1_000_000} MB")
                        }
                    }
                }
            }
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = applicationContext.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "AI model download", NotificationManager.IMPORTANCE_LOW))
            }
        }
    }

    private fun foregroundInfo(model: CatalogModel, progress: Float, text: String): ForegroundInfo {
        ensureChannel()
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading ${model.displayName}")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(1000, (progress * 1000).toInt(), progress <= 0f)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel",
                WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
            .build()
        val nid = NOTIFICATION_ID + if (model.kind == CatalogModel.Kind.EMBEDDING) 1 else 0
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(nid, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(nid, n)
        }
    }

    private fun notifyProgress(model: CatalogModel, p: Float, text: String) {
        try { setForegroundAsync(foregroundInfo(model, p, text)) } catch (_: Exception) { }
    }
}
