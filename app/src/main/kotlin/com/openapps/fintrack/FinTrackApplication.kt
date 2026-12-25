/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later

 This program is free software: you can redistribute it and/or modify
 it under the terms of the GNU General Public License as published by
 the Free Software Foundation, either version 3 of the License, or
 (at your option) any later version.

 This program is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.
 */

package com.openapps.fintrack

import android.app.Activity
import android.app.Application
import android.os.Build
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.*
import com.openapps.fintrack.data.DatabaseKeys
import com.openapps.fintrack.data.DbProfileManager
import com.openapps.fintrack.data.EncryptedPrefsHelper
import com.openapps.fintrack.data.EncryptionService
import com.openapps.fintrack.data.RateUpdateWorker
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltAndroidApp
class FinTrackApplication : Application(), Configuration.Provider, Application.ActivityLifecycleCallbacks {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    private var startedActivities = 0
    private val handler = Handler(Looper.getMainLooper())
    private var lockRunnable: Runnable? = null
    private val INACTIVITY_TIMEOUT_MS = 30_000L

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        if (isIsolatedProcess()) return
        registerActivityLifecycleCallbacks(this)
        EncryptedPrefsHelper.init(this)
        
        DatabaseKeys.init(this)
        com.openapps.fintrack.data.EncryptedDb.ensureLoaded()
        DbProfileManager.init(this)
        
        Thread({ EncryptedPrefsHelper.migrateLegacyMasterPasswords() }, "master-pw-migration").start()
        
        Thread({ sweepCacheDir() }, "cache-sweep").start()
        
        val prefs = getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        com.openapps.fintrack.data.DohNetworkClient.resolver = prefs.getString("dns_resolver", "system") ?: "system"
        val lang = prefs.getString("app_language", "en") ?: "en"
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang))
        
        scheduleExchangeRateUpdates()
    }

    private fun isIsolatedProcess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) android.os.Process.isIsolated()
        else (android.os.Process.myUid() % 100_000) in 99_000..99_999

    override fun onActivityStarted(activity: Activity) {
        startedActivities++
        lockRunnable?.let {
            handler.removeCallbacks(it)
            lockRunnable = null
        }
    }

    override fun onActivityStopped(activity: Activity) {
        startedActivities = maxOf(0, startedActivities - 1)
        if (startedActivities == 0) {
            val runnable = Runnable {
                com.openapps.fintrack.ai.AiSessionEvents.notifyLocked()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val profiles = DbProfileManager.profiles.value
                        profiles.forEach { profile ->
                            DbProfileManager.encryptProfileIfSecure(applicationContext, profile)
                        }
                        DatabaseKeys.lockAll()
                        DbProfileManager.clearAllSessionPasswords()
                        Log.d("FinTrackApplication", "Inactivity timeout (30s): All Ultra Secure Mode profiles locked.")
                    } catch (e: Exception) {
                        Log.e("FinTrackApplication", "Error locking database profiles on timeout", e)
                    }
                }
            }
            lockRunnable = runnable
            handler.postDelayed(runnable, INACTIVITY_TIMEOUT_MS)
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}

    private fun scheduleExchangeRateUpdates() {
        val workRequest = PeriodicWorkRequestBuilder<RateUpdateWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(1, TimeUnit.HOURS)
            .addTag("exchange_rate_update")
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "exchange_rate_update",
            ExistingPeriodicWorkPolicy.KEEP,
            workRequest
        )
    }

    private fun sweepCacheDir() {
        try {
            val dayAgo = System.currentTimeMillis() - 24L * 60 * 60 * 1000
            val tempNames = Regex(
                "^(sync_ts\\.db|sync_tf\\.db|remote_dl\\.db|picked_import\\.db|import_decrypted\\.db|decrypted_remote_import\\.db|" +
                    "temp_export\\.xpt|temp_logs\\.txt|backup_snap\\.db|backup_final\\.db|webdav_sync_(snap|final)_.*\\.db|" +
                    "webdav_download_temp_.*\\.tmp|temp_import_.*\\.db|temp_import_dec_.*\\.db|" +
                    "safe_backup_\\d+\\.db|safe_enc_backup_\\d+\\.db|(import_decrypted|decrypted_remote_import|picked_import)\\.db\\.tmp)$"
            )
            cacheDir.listFiles()?.forEach { f ->
                if (f.isFile && tempNames.matches(f.name)) {
                    EncryptionService.wipeAndDelete(f)
                } else if (f.isDirectory && (f.name == "updates" || f.name == "attachments")) {
                    
                    f.listFiles()?.forEach { c -> if (c.isFile && (f.name == "updates" || c.lastModified() < dayAgo)) EncryptionService.wipeAndDelete(c) }
                }
            }
        } catch (e: Exception) {
        }
        sweepDatabaseDir()
    }

    private fun sweepDatabaseDir() {
        try {
            val dbDir = getDatabasePath("expenses_database").parentFile ?: return
            val cutoff = System.currentTimeMillis() - 15L * 60 * 1000
            dbDir.listFiles()?.forEach { f ->
                if (!f.isFile || f.lastModified() > cutoff) return@forEach
                val name = f.name
                when {
                    name == "rotate_temp_dec.db" -> EncryptionService.wipeAndDelete(f)
                    name.endsWith(".legacy_plain") -> {
                        val base = java.io.File(dbDir, name.removeSuffix(".legacy_plain"))
                        val xpt = java.io.File(base.path + ".xpt")
                        if (xpt.exists() || com.openapps.fintrack.data.EncryptedDb.looksEncrypted(base)) EncryptionService.wipeAndDelete(f)
                    }
                    name.endsWith(".import.tmp") -> {
                        val base = java.io.File(dbDir, name.removeSuffix(".import.tmp"))
                        if (base.exists()) EncryptionService.wipeAndDelete(f)
                    }
                }
            }
        } catch (e: Exception) {
        }
    }
}
