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
            Log.e("EncryptedPrefsHelper", "Failed to initialize encrypted shared preferences, retrying once", e)
            try {
                
                encryptedPrefs = createEncryptedPrefs(context)
            } catch (e2: Exception) {
                
                Log.e("EncryptedPrefsHelper", "Encrypted prefs unavailable; secrets will not be stored", e2)
                encryptedPrefs = null
            }
        }
        migrateLegacyFallback(context)
    }

    val isAvailable: Boolean
        get() = encryptedPrefs != null

    private fun migrateLegacyFallback(context: Context) {
        try {
            val legacy = context.getSharedPreferences("secret_prefs_fallback", Context.MODE_PRIVATE)
            val target = encryptedPrefs
            if (target != null && legacy.all.isNotEmpty()) {
                val editor = target.edit()
                for ((k, v) in legacy.all) {
                    when (v) {
                        is String -> editor.putString(k, v)
                        is Boolean -> editor.putBoolean(k, v)
                        is Int -> editor.putInt(k, v)
                        is Long -> editor.putLong(k, v)
                        is Float -> editor.putFloat(k, v)
                    }
                }
                editor.apply()
            }
            legacy.edit().clear().commit()
            context.deleteSharedPreferences("secret_prefs_fallback")
        } catch (e: Exception) {
            Log.e("EncryptedPrefsHelper", "Failed to clean up legacy fallback prefs", e)
        }
    }

    private fun createEncryptedPrefs(context: Context): android.content.SharedPreferences {
        val legacyFile = context.getSharedPreferences("secret_prefs", Context.MODE_PRIVATE)
        val store: android.content.SharedPreferences? = try {
            KeystoreSharedPreferences(context, "secret_store_v2")
        } catch (e: Exception) {
            Log.e("EncryptedPrefsHelper", "New secret store unavailable (${e.javaClass.simpleName}); using the old one", e)
            null
        }
        if (legacyFile.all.isEmpty()) {
            return store ?: openLegacyStore(context)
        }
        val legacy = openLegacyStore(context)
        if (store == null) return legacy
        return try {
            val old = legacy.all.filterValues { it != null }
            val merged = mergeForMove(old, store.all)
            val editor = store.edit().clear()
            @Suppress("UNCHECKED_CAST")
            for ((k, v) in merged) {
                when (v) {
                    is String -> editor.putString(k, v)
                    is Boolean -> editor.putBoolean(k, v)
                    is Int -> editor.putInt(k, v)
                    is Long -> editor.putLong(k, v)
                    is Float -> editor.putFloat(k, v)
                    is Set<*> -> editor.putStringSet(k, (v as Set<String>).toMutableSet())
                }
            }
            val readBack = if (editor.commit()) store.all else emptyMap<String, Any?>()
            if (movedIntact(merged, readBack)) {
                legacyFile.edit().clear().commit()
                context.deleteSharedPreferences("secret_prefs")
                Log.i("EncryptedPrefsHelper", "Moved ${merged.size} secrets to the new store")
                store
            } else {
                Log.e("EncryptedPrefsHelper", "Secrets didn't read back correctly from the new store; keeping the old one")
                legacy
            }
        } catch (e: Exception) {
            Log.e("EncryptedPrefsHelper", "Moving secrets failed (${e.javaClass.simpleName}); keeping the old store", e)
            legacy
        }
    }

    private fun openLegacyStore(context: Context): android.content.SharedPreferences {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        return EncryptedSharedPreferences.create(
            context, "secret_prefs", masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    internal fun mergeForMove(old: Map<String, Any?>, current: Map<String, Any?>): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for ((k, v) in current) if (v != null && k !in old) out[k] = v
        for ((k, v) in old) if (v != null) out[k] = v
        return out
    }

    internal fun movedIntact(written: Map<String, Any>, readBack: Map<String, Any?>): Boolean =
        written.size == readBack.size && written.all { (k, v) -> readBack[k] == v }

    fun getString(key: String, default: String?): String? {
        return encryptedPrefs?.getString(key, default) ?: default
    }

    fun putString(key: String, value: String) {
        val prefs = encryptedPrefs
        if (prefs == null) {
            Log.w("EncryptedPrefsHelper", "Secure storage unavailable; value for '$key' was not saved")
            return
        }
        prefs.edit().putString(key, value).apply()
    }
    
    fun getBoolean(key: String, default: Boolean): Boolean {
         return encryptedPrefs?.getBoolean(key, default) ?: default
    }
    
    fun putBoolean(key: String, value: Boolean) {
        encryptedPrefs?.edit()?.putBoolean(key, value)?.apply()
    }

    fun profileKeyFor(profileId: String, key: String): String {
        return if (profileId == "default") key else "${profileId}_$key"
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

    fun removeKey(key: String) {
        encryptedPrefs?.edit()?.remove(key)?.apply()
    }

    private const val BACKUP_KEY_NAME = "remote_backup_key"
    private const val LEGACY_PASSWORD_NAME = "remote_master_password"
    private val backupKeyLock = Any()

    fun getBackupKeyFor(profileId: String): EncryptionService.DerivedKey? {
        synchronized(backupKeyLock) {
            val keyName = profileKeyFor(profileId, BACKUP_KEY_NAME)
            EncryptionService.parseKey(getString(keyName, null))?.let { return it }

            val legacyName = profileKeyFor(profileId, LEGACY_PASSWORD_NAME)
            val legacy = getString(legacyName, null)
            if (legacy.isNullOrEmpty()) return null
            val chars = legacy.toCharArray()
            return try {
                val derived = EncryptionService.deriveBackupKey(chars)
                putString(keyName, EncryptionService.serializeKey(derived))
                removeKey(legacyName)
                derived
            } catch (e: Exception) {
                Log.e("EncryptedPrefsHelper", "Could not convert legacy master password", e)
                null
            } finally {
                chars.fill('\u0000')
            }
        }
    }

    fun getProfileBackupKey(): EncryptionService.DerivedKey? =
        getBackupKeyFor(DbProfileManager.activeProfileId.value)

    fun putBackupKeyFor(profileId: String, derived: EncryptionService.DerivedKey) {
        synchronized(backupKeyLock) {
            putString(profileKeyFor(profileId, BACKUP_KEY_NAME), EncryptionService.serializeKey(derived))
            removeKey(profileKeyFor(profileId, LEGACY_PASSWORD_NAME))
        }
    }

    fun removeBackupKeyFor(profileId: String) {
        synchronized(backupKeyLock) {
            removeKey(profileKeyFor(profileId, BACKUP_KEY_NAME))
            removeKey(profileKeyFor(profileId, LEGACY_PASSWORD_NAME))
        }
    }

    fun migrateLegacyMasterPasswords() {
        val prefs = encryptedPrefs ?: return
        val ids = try {
            prefs.all.keys.filter { it == LEGACY_PASSWORD_NAME || it.endsWith("_$LEGACY_PASSWORD_NAME") }
                .map { if (it == LEGACY_PASSWORD_NAME) "default" else it.removeSuffix("_$LEGACY_PASSWORD_NAME") }
        } catch (e: Exception) {
            return
        }
        for (id in ids) getBackupKeyFor(id)?.wipe()
    }

    fun purgeMasterPasswordTraces(durable: Boolean = false): Boolean {
        val prefs = encryptedPrefs ?: return false
        try {
            val editor = prefs.edit()
            val keysToRemove = prefs.all.keys.filter { key ->
                key == LEGACY_PASSWORD_NAME || key.endsWith("_$LEGACY_PASSWORD_NAME") ||
                    key == BACKUP_KEY_NAME || key.endsWith("_$BACKUP_KEY_NAME")
            }
            for (key in keysToRemove) {
                editor.remove(key)
            }
            val ok = if (durable) editor.commit() else { editor.apply(); true }
            Log.d("EncryptedPrefsHelper", "Master password traces purged from encrypted shared preferences.")
            return ok
        } catch (e: Exception) {
            Log.e("EncryptedPrefsHelper", "Failed to purge master password traces", e)
            return false
        }
    }
}
