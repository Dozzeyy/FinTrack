/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later

 This program is free software; you can redistribute it and/or modify
 it under the terms of the GNU General Public License as published by
 the Free Software Foundation; either version 2 of the License, or
 (at your option) any later version.

 This program is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.
 */

package com.openapps.fintrack.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.openapps.fintrack.domain.repository.FinanceRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.sync.withLock
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit


object WebDavSyncSchedule {
    const val ON_NEW_RECORD = "On new record"

    fun minutes(frequency: String): Long? = when (frequency) {
        ON_NEW_RECORD -> null
        "5 minutes" -> 15L
        "10 minutes" -> 15L
        "30 minutes" -> 30L
        "2 hours" -> 120L
        "8 hours" -> 480L
        "1 day" -> 1440L
        "1 week" -> 10080L
        else -> 1440L
    }


    fun shortestPeriodMinutes(context: Context): Long? {
        val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        return DbProfileManager.profiles.value
            .filter { prefs.getBoolean(EncryptedPrefsHelper.profileKeyFor(it.id, "remote_sync_enabled"), false) }
            .mapNotNull { minutes(prefs.getString(EncryptedPrefsHelper.profileKeyFor(it.id, "sync_frequency"), "1 day") ?: "1 day") }
            .minOrNull()
    }
}

@HiltWorker
class WebDavWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: FinanceRepository
) : CoroutineWorker(context, params) {

    companion object {
        
        const val KEY_FORCE_PROFILE_ID = "force_profile_id"
    }

    private enum class Outcome { SYNCED, SKIPPED, FAILED }

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        val forceId = inputData.getString(KEY_FORCE_PROFILE_ID)
        val activeId = DbProfileManager.activeProfileId.value
        var anyFailed = false

        for (profile in DbProfileManager.profiles.value) {
            val pfx = if (profile.id == "default") "" else "${profile.id}_"
            if (!prefs.getBoolean("${pfx}remote_sync_enabled", false)) continue

            val frequency = prefs.getString("${pfx}sync_frequency", "1 day") ?: "1 day"
            val periodMinutes = WebDavSyncSchedule.minutes(frequency) ?: continue
            val forced = forceId == profile.id
            if (!forced) {
                val lastOk = prefs.getLong("${pfx}last_sync_success_epoch", 0L)
                
                if (System.currentTimeMillis() - lastOk < periodMinutes * 60_000L - 60_000L) continue
            }

            val outcome = try {
                syncProfile(profile, pfx, isActive = profile.id == activeId)
            } catch (e: Exception) {
                
                SafeLogger.e("Sync Critical Error (${profile.name})", e)
                Outcome.FAILED
            }
            if (outcome == Outcome.FAILED) anyFailed = true
        }
        return if (anyFailed) Result.retry() else Result.success()
    }

    private suspend fun syncProfile(profile: DbProfile, pfx: String, isActive: Boolean): Outcome {
        val prefs = applicationContext.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        val dbFile = DbProfileManager.getProfileFile(applicationContext, profile)
        val ef = File(dbFile.path + ".xpt")

        val rawUrl = EncryptedPrefsHelper.getString("${pfx}webdav_url", "") ?: ""
        val url = if (rawUrl.startsWith("http://", ignoreCase = true)) "https://" + rawUrl.substring(7) else rawUrl
        val username = EncryptedPrefsHelper.getString("${pfx}webdav_user", "") ?: ""
        val password = EncryptedPrefsHelper.getString("${pfx}webdav_pass", "") ?: ""

        val encryptRemote = prefs.getBoolean("${pfx}encrypt_remote_enabled", false)
        val backupKey = EncryptedPrefsHelper.getBackupKeyFor(profile.id)
        val secureMode = prefs.getBoolean("${pfx}secure_mode_enabled", false)

        if (url.isBlank()) {
            prefs.edit().putString("${pfx}last_sync_status", "Failed")
                .putString("${pfx}last_sync_attempt_error", "WebDAV URL not set").apply()
            return Outcome.FAILED
        }

        val safeId = profile.id.replace(Regex("[^A-Za-z0-9_]"), "_")
        val tempSnapshot = File(applicationContext.cacheDir, "webdav_sync_snap_$safeId.db")
        val finalFile = File(applicationContext.cacheDir, "webdav_sync_final_$safeId.db")
        val nowStr = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

        prefs.edit()
            .putString("${pfx}last_sync_attempt_time", nowStr)
            .putString("${pfx}last_sync_attempt_error", "")
            .putString("${pfx}last_sync_status", "Syncing...")
            .apply()

        return try {
            AppDatabase.databaseMutex.withLock {
                if (secureMode && ef.exists()) {
                    ef.copyTo(finalFile, overwrite = true)
                } else if (DbProfileManager.isLockedAtRest(applicationContext, profile)) {
                    
                    prefs.edit().putString("${pfx}last_sync_status", "Pending (Password required)").apply()
                    return Outcome.SKIPPED
                } else {
                    if (dbFile.exists()) {
                        if (isActive) repository.checkpoint()

                    
                        if (!DbProfileManager.exportProfilePlain(applicationContext, profile, tempSnapshot)) {
                            throw Exception("Could not read the database")
                        }

                        if ((encryptRemote || secureMode) && backupKey != null) {
                            val encResult = EncryptionService.encryptFileWithKey(tempSnapshot, finalFile, backupKey)
                            if (encResult.isFailure) {
                                throw Exception("Encryption failed: ${encResult.exceptionOrNull()?.message}")
                            }
                        } else if (encryptRemote || secureMode) {
                            Log.i("WebDavWorker", "E2EE sync for '${profile.name}' pending active session password.")
                            prefs.edit().putString("${pfx}last_sync_status", "Pending (Password required)").apply()
                            return Outcome.SKIPPED
                        } else {
                            tempSnapshot.copyTo(finalFile, overwrite = true)
                        }
                    } else {
                        throw Exception("Database file not found")
                    }
                }
            }

            if (!finalFile.exists()) {
                throw Exception("Failed to prepare synchronization file.")
            }

            val client = DohNetworkClient.createClientBuilder()
                .connectTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(300, TimeUnit.SECONDS)
                .readTimeout(300, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()

            val baseUrl = url.toHttpUrlOrNull() ?: throw Exception("Invalid URL")
            val isEncryptedFile = (secureMode && ef.exists()) || encryptRemote || (secureMode && backupKey != null)
            val fileName = DbProfileManager.remoteSyncFileName(profile.id, isEncryptedFile)
            val fullUrl = baseUrl.newBuilder().addPathSegment(fileName).build().toString()
            val tmpUrl = "$fullUrl.tmp"

            for (attempt in 1..3) {
                try {
                    if (attempt > 1) kotlinx.coroutines.delay(5000)

                    val request = Request.Builder()
                        .url(tmpUrl)
                        .header("Authorization", Credentials.basic(username, password))
                        .header("User-Agent", "FinTrack-Android")
                        .put(finalFile.asRequestBody("application/octet-stream".toMediaTypeOrNull()))
                        .build()

                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful && response.code != 201 && response.code != 204) {
                            if (response.code == 429) throw Exception("429 Too Many Requests")
                            throw Exception("PUT failed: ${response.code}")
                        }
                    }

                    val moveRequest = Request.Builder()
                        .url(tmpUrl)
                        .header("Authorization", Credentials.basic(username, password))
                        .header("User-Agent", "FinTrack-Android")
                        .header("Destination", fullUrl)
                        .header("Overwrite", "T")
                        .method("MOVE", null)
                        .build()

                    client.newCall(moveRequest).execute().use { response ->
                        if (response.isSuccessful || response.code == 201 || response.code == 204) {
                            val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                            val size = String.format("%.2f KB", finalFile.length() / 1024.0)

                            prefs.edit()
                                .putString("${pfx}last_sync_time", time)
                                .putString("${pfx}last_sync_success_time", time)
                                .putLong("${pfx}last_sync_success_epoch", System.currentTimeMillis())
                                .putString("${pfx}last_sync_size", size)
                                .putString("${pfx}last_sync_status", "Success ($time)")
                                .putString("${pfx}last_sync_attempt_error", "")
                                .apply()
                        } else {
                            throw Exception("MOVE failed: ${response.code}")
                        }
                    }
                    return Outcome.SYNCED
                } catch (e: Exception) {
                    if (attempt == 3) throw e
                }
            }
            Outcome.FAILED
        } catch (e: Exception) {
            SafeLogger.e("Sync Critical Error (${profile.name})", e)
            val errorMsg = e.localizedMessage ?: "Unknown error"
            sendFailureNotification(profile, "Auto Sync Failed: ${profile.name}", errorMsg)
            prefs.edit()
                .putString("${pfx}last_sync_status", "Failed")
                .putString("${pfx}last_sync_attempt_error", errorMsg)
                .apply()
            Outcome.FAILED
        } finally {
            backupKey?.wipe()
            EncryptionService.wipeAndDelete(tempSnapshot)
            EncryptionService.wipeAndDelete(finalFile)
        }
    }

    private fun sendFailureNotification(profile: DbProfile, title: String, message: String) {
        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "sync_channel"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Remote Sync", NotificationManager.IMPORTANCE_HIGH)
            notificationManager.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(applicationContext, channelId)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("FinTrack")
                .setContentText("Backup or sync status. Unlock to view.")
                .build())
            .build()

        
        notificationManager.notify(1100 + Math.abs(profile.id.hashCode() % 800), notification)
    }
}
