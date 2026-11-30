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
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.openapps.fintrack.MainActivity
import com.openapps.fintrack.domain.repository.FinanceRepository
import com.openapps.fintrack.ui.GitHubReleaseInfo
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

@HiltWorker
class AppUpdateWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: FinanceRepository
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val prefs = applicationContext.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        val isAutoCheckEnabled = prefs.getBoolean("pref_auto_check_updates", false)
        val isNotifyEnabled = prefs.getBoolean("pref_notify_update_available", false)

        if (!isAutoCheckEnabled) {
            Log.d("AppUpdateWorker", "Auto update check is disabled. Skipping worker.")
            return@withContext Result.success()
        }

        val lastCheckTime = prefs.getLong("pref_last_update_check_timestamp", 0L)
        val now = System.currentTimeMillis()
        val twoDaysInMillis = 2 * 24 * 60 * 60 * 1000L

        if (now - lastCheckTime < twoDaysInMillis) {
            Log.d("AppUpdateWorker", "Update check ran recently (${(now - lastCheckTime) / 3600000}h ago). Skipping.")
            return@withContext Result.success()
        }

        try {
            val urlList = listOf(
                "https://api.github.com/repos/Dozzeyy/fintrack/releases/latest"
            )

            var releaseInfo: GitHubReleaseInfo? = null

            for (urlStr in urlList) {
                try {
                    val url = URL(urlStr)
                    val conn = url.openConnection() as HttpURLConnection
                    conn.requestMethod = "GET"
                    conn.setRequestProperty("Accept", "application/vnd.github.v3+json")
                    conn.setRequestProperty("User-Agent", "FinTrack-AndroidApp")
                    conn.connectTimeout = 8000
                    conn.readTimeout = 8000

                    if (conn.responseCode == 200) {
                        val response = conn.inputStream.bufferedReader().use { it.readText() }
                        val json = JSONObject(response)
                        val tagName = json.optString("tag_name", "")
                        val body = json.optString("body", "A new version of FinTrack is available on GitHub.")

                        var apkUrl = ""
                        val assets = json.optJSONArray("assets")
                        if (assets != null) {
                            for (i in 0 until assets.length()) {
                                val asset = assets.getJSONObject(i)
                                val name = asset.optString("name", "")
                                if (name.endsWith(".apk", ignoreCase = true)) {
                                    apkUrl = asset.optString("browser_download_url", "")
                                    break
                                }
                            }
                        }
                        if (apkUrl.isEmpty() && json.has("html_url")) {
                            apkUrl = json.optString("html_url", "")
                        }

                        if (tagName.isNotEmpty()) {
                            releaseInfo = GitHubReleaseInfo(tagName, apkUrl, body)
                            break
                        }
                    }
                } catch (e: Exception) {
                    Log.w("AppUpdateWorker", "Failed to fetch $urlStr", e)
                }
            }

            prefs.edit().putLong("pref_last_update_check_timestamp", now).apply()

            if (releaseInfo != null) {
                val currentVersion = try {
                    applicationContext.packageManager.getPackageInfo(applicationContext.packageName, 0).versionName ?: "1.0.0"
                } catch (e: Exception) {
                    "1.0.0"
                }

                if (isNewerVersion(releaseInfo.tagName, currentVersion) && isNotifyEnabled) {
                    postUpdateNotification(applicationContext, releaseInfo)
                }
            }

            Result.success()
        } catch (e: Exception) {
            Log.e("AppUpdateWorker", "Error executing update worker", e)
            Result.retry()
        }
    }

    private fun isNewerVersion(latestTag: String, currentVersion: String): Boolean {
        val cleanLatest = latestTag.trimStart('v', 'V').split("-").first()
        val cleanCurrent = currentVersion.trimStart('v', 'V').split("-").first()

        val latestParts = cleanLatest.split(".").mapNotNull { it.toIntOrNull() }
        val currentParts = cleanCurrent.split(".").mapNotNull { it.toIntOrNull() }

        val maxLen = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    private fun postUpdateNotification(context: Context, info: GitHubReleaseInfo) {
        try {
            val channelId = "fintrack_app_updates"
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    channelId,
                    "App Updates",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Notifications for new FinTrack app version releases"
                }
                notificationManager.createNotificationChannel(channel)
            }

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_to", "settings")
            }
            val pendingIntent = PendingIntent.getActivity(
                context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("FinTrack Update Available (${info.tagName})")
                .setContentText("A new version is ready on GitHub. Tap to view.")
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)

            notificationManager.notify(88812, builder.build())
        } catch (e: Exception) {
            Log.e("AppUpdateWorker", "Error posting notification", e)
        }
    }
}
