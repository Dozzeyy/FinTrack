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

import android.content.Context
import android.util.Log
import android.widget.Toast
import android.os.Handler
import android.os.Looper
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

object EncryptedPrefsHelper {
    private var encryptedPrefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        try {
            encryptedPrefs = createEncryptedPrefs(context)
        } catch (e: Exception) {
            Log.e("EncryptedPrefsHelper", "Failed to initialize encrypted shared preferences, attempting recovery", e)
            try {
                context.getSharedPreferences("secret_prefs", Context.MODE_PRIVATE).edit().clear().apply()
                encryptedPrefs = createEncryptedPrefs(context)
            } catch (e2: Exception) {
                Log.e("EncryptedPrefsHelper", "Encrypted prefs recovery failed, falling back to standard prefs", e2)
                encryptedPrefs = context.getSharedPreferences("secret_prefs_fallback", Context.MODE_PRIVATE)
            }
        }
    }

    private fun createEncryptedPrefs(context: Context): android.content.SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        return EncryptedSharedPreferences.create(
            context,
            "secret_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun getString(key: String, default: String?): String? {
        return encryptedPrefs?.getString(key, default) ?: default
    }

    fun putString(key: String, value: String) {
        encryptedPrefs?.edit()?.putString(key, value)?.apply()
    }
    
    fun getBoolean(key: String, default: Boolean): Boolean {
         return encryptedPrefs?.getBoolean(key, default) ?: default
    }
    
    fun putBoolean(key: String, value: Boolean) {
        encryptedPrefs?.edit()?.putBoolean(key, value)?.apply()
    }

    fun getProfileKey(key: String): String {
        val activeId = DbProfileManager.activeProfileId.value
        return if (activeId == "default") key else "${activeId}_$key"
    }

    fun getProfileString(key: String, default: String?): String? {
        return getString(getProfileKey(key), default)
    }

    fun putProfileString(key: String, value: String) {
        putString(getProfileKey(key), value)
    }

    fun getProfileBoolean(key: String, default: Boolean): Boolean {
        return getBoolean(getProfileKey(key), default)
    }

    fun putProfileBoolean(key: String, value: Boolean) {
        putBoolean(getProfileKey(key), value)
    }
}
