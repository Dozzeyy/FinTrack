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
import com.openapps.fintrack.MainActivity

object SecureLockNotifier {
    private const val CHANNEL_ID = "secure_lock_alerts"
    private const val NOTIFICATION_ID = 1010
    const val PREF_PENDING_MESSAGE = "secure_lock_failure_msg"

    fun notifyFailure(context: Context, message: String) {
        val appContext = context.applicationContext
        try {
            val prefs = appContext.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            val existing = prefs.getString(PREF_PENDING_MESSAGE, "") ?: ""
            if (!existing.contains(message)) {
                prefs.edit().putString(PREF_PENDING_MESSAGE, if (existing.isBlank()) message else "$existing\n$message").apply()
            }
        } catch (e: Exception) {
            Log.e("SecureLockNotifier", "Could not persist failure message", e)
        }

        try {
            val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Ultra Secure Mode alerts", NotificationManager.IMPORTANCE_HIGH)
                )
            }
            val openApp = PendingIntent.getActivity(
                appContext, 0,
                Intent(appContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("Database NOT encrypted")
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(openApp)
                .setAutoCancel(true)
                .build()
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            
            Log.e("SecureLockNotifier", "Could not post failure notification", e)
        }
    }

    
    fun consumePendingMessage(context: Context): String? {
        val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        val msg = prefs.getString(PREF_PENDING_MESSAGE, "") ?: ""
        if (msg.isBlank()) return null
        prefs.edit().remove(PREF_PENDING_MESSAGE).apply()
        return msg
    }

    fun clearNotification(context: Context) {
        try {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
        } catch (_: Exception) {}
    }
}
