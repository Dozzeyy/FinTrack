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
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec


object DatabaseKeys {
    private const val PREFS = "db_key_store"
    private const val KS_ALIAS_V1 = "fintrack_db_wrap_v1"

    private const val KS_ALIAS_V2 = "fintrack_db_wrap_v2"
    private const val PREF_WRAP_ALIAS = "wrap_alias"
    private const val PREF_WRAP_AUTH_BOUND = "wrap_auth_bound"
    private const val KDF_ITERATIONS = 600_000
    const val MODE_DEVICE = "device"
    const val MODE_PASSWORD = "password"
    const val MODE_DUAL_FACTOR = "dual_factor"

    private val random = SecureRandom()
    private val sessionKeys = ConcurrentHashMap<String, ByteArray>()

    private val deviceKeyCache = ConcurrentHashMap<String, ByteArray>()
    private val lock = Any()
    @Volatile private var appContext: Context? = null

    fun init(context: Context) { appContext = context.applicationContext }

    private fun prefs() = (appContext ?: throw IllegalStateException("DatabaseKeys not initialised"))
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    
    class WrappingKeyLostException(cause: Throwable?) :
        IllegalStateException("The device Keystore key was invalidated (screen lock removed or reset). " +
            "Restore your data from an encrypted backup.", cause)

    private fun activeAlias(): String = prefs().getString(PREF_WRAP_ALIAS, KS_ALIAS_V1) ?: KS_ALIAS_V1

    private fun secureLockAvailable(): Boolean {
        val ctx = appContext ?: return false
        return try {
            val auths = androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG or
                androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
            androidx.biometric.BiometricManager.from(ctx).canAuthenticate(auths) ==
                androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS
        } catch (e: Exception) { false }
    }

    private fun keyFromStore(alias: String): SecretKey? {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }

    private fun generateWrappingKey(alias: String, requireAuth: Boolean): SecretKey {
        fun build(strongBox: Boolean): KeyGenParameterSpec {
            val builder = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
            if (requireAuth) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    builder.setUserAuthenticationRequired(true)
                    builder.setUserAuthenticationParameters(30, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
                } else {
                    @Suppress("DEPRECATION")
                    builder.setUserAuthenticationRequired(true)
                    @Suppress("DEPRECATION")
                    builder.setUserAuthenticationValidityDurationSeconds(30)
                }
                
                builder.setInvalidatedByBiometricEnrollment(false)
            }
            if (strongBox && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                builder.setIsStrongBoxBacked(true)
            }
            return builder.build()
        }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        return try {
            gen.init(build(strongBox = true))
            gen.generateKey()
        } catch (e: Exception) {
            
            val g2 = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            g2.init(build(strongBox = false))
            g2.generateKey()
        }
    }

    private fun wrappingKey(): SecretKey {
        val alias = activeAlias()
        keyFromStore(alias)?.let { return it }
        
        
        val p = prefs()
        if (p.all.keys.any { it.startsWith("wrapped_") || it.startsWith("df_wrapped_") }) {
            throw WrappingKeyLostException(null)
        }
        val requireAuth = secureLockAvailable()
        val key = generateWrappingKey(KS_ALIAS_V2, requireAuth)
        p.edit().putString(PREF_WRAP_ALIAS, KS_ALIAS_V2).putBoolean(PREF_WRAP_AUTH_BOUND, requireAuth).commit()
        return key
    }

    private fun wrapWith(key: SecretKey, plain: ByteArray): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key)
        val ct = c.doFinal(plain)
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun unwrapWith(key: SecretKey, stored: String): ByteArray {
        val parts = stored.split(":")
        require(parts.size == 2) { "Malformed wrapped key" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        try {
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
            return c.doFinal(Base64.decode(parts[1], Base64.NO_WRAP))
        } catch (e: android.security.keystore.UserNotAuthenticatedException) {
            throw IllegalStateException("User authentication required to unwrap database key", e)
        } catch (e: android.security.keystore.KeyPermanentlyInvalidatedException) {
            throw WrappingKeyLostException(e)
        }
    }

    private fun wrap(plain: ByteArray): String = wrapWith(wrappingKey(), plain)

    private fun unwrap(stored: String): ByteArray = unwrapWith(wrappingKey(), stored)

    
    fun migrateWrappingKeyIfNeeded() {
        try {
            synchronized(lock) {
                val p = prefs()
                val alias = activeAlias()
                val authBoundNow = p.getBoolean(PREF_WRAP_AUTH_BOUND, false)
                val lockNow = secureLockAvailable()
                val needMove = alias == KS_ALIAS_V1 || (!authBoundNow && lockNow)
                if (!needMove) return
                val old = keyFromStore(alias) ?: return
                val names = p.all.keys.filter { it.startsWith("wrapped_") || it.startsWith("df_wrapped_") }
                if (names.isEmpty()) return
                val plains = HashMap<String, ByteArray>()
                try {
                    for (n in names) plains[n] = unwrapWith(old, p.getString(n, null) ?: throw IllegalStateException("missing"))
                } catch (e: Exception) {
                    plains.values.forEach { it.fill(0) }
                    return 
                }
                val newAlias = KS_ALIAS_V2.let { if (alias == it) "fintrack_db_wrap_v3" else it }
                val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                if (ks.containsAlias(newAlias)) ks.deleteEntry(newAlias)
                val newKey = generateWrappingKey(newAlias, lockNow)
                val ed = p.edit()
                try {
                    for ((n, v) in plains) ed.putString(n, wrapWith(newKey, v))
                } catch (e: Exception) {
                    ks.deleteEntry(newAlias)
                    return
                } finally {
                    plains.values.forEach { it.fill(0) }
                }
                ed.putString(PREF_WRAP_ALIAS, newAlias).putBoolean(PREF_WRAP_AUTH_BOUND, lockNow)
                if (ed.commit()) {
                    try { ks.deleteEntry(alias) } catch (_: Exception) {}
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("DatabaseKeys", "Keystore key migration deferred")
        }
    }

    fun keyAccessReady(): Boolean {
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, wrappingKey())
            true
        } catch (e: android.security.keystore.UserNotAuthenticatedException) {
            false
        } catch (e: Exception) {
            true 
        }
    }

    fun deviceKey(profileId: String): ByteArray {
        synchronized(lock) {
            deviceKeyCache[profileId]?.let { return it.copyOf() }
            val name = "wrapped_$profileId"
            val stored = prefs().getString(name, null)
            if (stored != null) {
                val key = unwrap(stored)
                deviceKeyCache.put(profileId, key.copyOf())?.fill(0)
                
                migrateWrappingKeyIfNeeded()
                return key
            }
            val fresh = ByteArray(32).also { random.nextBytes(it) }
            if (!prefs().edit().putString(name, wrap(fresh)).commit()) {
                fresh.fill(0)
                throw IllegalStateException("Could not persist database key")
            }
            deviceKeyCache.put(profileId, fresh.copyOf())?.fill(0)
            return fresh
        }
    }

    

    fun mode(profileId: String): String = prefs().getString("mode_$profileId", MODE_DEVICE) ?: MODE_DEVICE

    fun isPasswordMode(profileId: String) = mode(profileId) == MODE_PASSWORD
    fun isDualFactorMode(profileId: String) = mode(profileId) == MODE_DUAL_FACTOR

    
    fun isLocked(profileId: String): Boolean {
        return when (mode(profileId)) {
            MODE_PASSWORD -> !sessionKeys.containsKey(profileId)
            MODE_DUAL_FACTOR -> {
                val hasSession = sessionKeys.containsKey(profileId)
                val hasBackupKey = EncryptedPrefsHelper.getBackupKeyFor(profileId)?.also { it.wipe() } != null
                !hasSession && !hasBackupKey
            }
            else -> false
        }
    }

    
    fun keyFor(profileId: String): ByteArray? =
        when (mode(profileId)) {
            MODE_PASSWORD -> sessionKeys[profileId]?.copyOf()
            MODE_DUAL_FACTOR -> sessionKeys[profileId]?.copyOf() ?: tryUnwrapDualFactor(profileId)
            else -> deviceKey(profileId)
        }

    private fun tryUnwrapDualFactor(profileId: String): ByteArray? {
        val dk = EncryptedPrefsHelper.getBackupKeyFor(profileId) ?: return null
        return try {
            val key = unwrapDualFactorKey(profileId, dk)
            if (key != null) {
                setSessionKey(profileId, key)
            }
            key
        } catch (e: Exception) {
            android.util.Log.e("DatabaseKeys", "Could not unwrap Dual Factor key for $profileId", e)
            null
        } finally {
            dk.wipe()
        }
    }

    fun setSessionKey(profileId: String, key: ByteArray) {
        sessionKeys.put(profileId, key.copyOf())?.fill(0)
    }

    
    fun lock(profileId: String) {
        sessionKeys.remove(profileId)?.fill(0)
        deviceKeyCache.remove(profileId)?.fill(0)
    }

    fun lockAll() { (sessionKeys.keys + deviceKeyCache.keys).toList().forEach { lock(it) } }

    

    private fun derivePasswordKey(profileId: String, password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, KDF_ITERATIONS, 256)
        val stretched = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
        val dev = deviceKey(profileId)
        return try {
            Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(dev, "HmacSHA256"))
                doFinal(stretched)
            }
        } finally {
            stretched.fill(0)
            dev.fill(0)
        }
    }

    
    fun passwordKey(profileId: String, password: CharArray): ByteArray {
        val saltB64 = prefs().getString("salt_$profileId", null) ?: throw IllegalStateException("No password salt for profile")
        return derivePasswordKey(profileId, password, Base64.decode(saltB64, Base64.NO_WRAP))
    }

    fun enrollPassword(profileId: String, password: CharArray): ByteArray {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val key = derivePasswordKey(profileId, password, salt)
        if (!prefs().edit().putString("salt_$profileId", Base64.encodeToString(salt, Base64.NO_WRAP)).commit()) {
            key.fill(0)
            throw IllegalStateException("Could not persist password salt")
        }
        return key
    }

    fun commitPasswordMode(profileId: String) {
        prefs().edit().putString("mode_$profileId", MODE_PASSWORD).commit()
    }



    fun enrollDualFactor(profileId: String, derivedKey: EncryptionService.DerivedKey): ByteArray {
        val dbKey = ByteArray(32).also { random.nextBytes(it) }
        val passCipher = Cipher.getInstance("AES/GCM/NoPadding")
        val passIv = ByteArray(12).also { random.nextBytes(it) }
        passCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(derivedKey.key, "AES"), GCMParameterSpec(128, passIv))
        val passEncrypted = passCipher.doFinal(dbKey)

        val payload = passIv + passEncrypted
        val keystoreWrapped = wrap(payload)

        if (!prefs().edit()
                .putString("df_wrapped_$profileId", keystoreWrapped)
                .putString("df_salt_$profileId", Base64.encodeToString(derivedKey.salt, Base64.NO_WRAP))
                .putInt("df_iter_$profileId", derivedKey.iterations)
                .commit()) {
            dbKey.fill(0)
            throw IllegalStateException("Could not persist dual factor key")
        }
        return dbKey
    }

    fun dualFactorDerivedKey(profileId: String, password: CharArray): EncryptionService.DerivedKey? {
        val p = prefs()
        val saltB64 = p.getString("df_salt_$profileId", null) ?: return null
        val iterations = p.getInt("df_iter_$profileId", 0)
        return EncryptionService.deriveKeyWithSalt(password, Base64.decode(saltB64, Base64.NO_WRAP), iterations)
    }

    fun unwrapDualFactorKey(profileId: String, derivedKey: EncryptionService.DerivedKey): ByteArray? {
        val keystoreWrapped = prefs().getString("df_wrapped_$profileId", null) ?: return null
        val payload = unwrap(keystoreWrapped)
        if (payload.size <= 12) return null

        val passIv = payload.copyOfRange(0, 12)
        val passEncrypted = payload.copyOfRange(12, payload.size)

        val passCipher = Cipher.getInstance("AES/GCM/NoPadding")
        passCipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(derivedKey.key, "AES"), GCMParameterSpec(128, passIv))
        return passCipher.doFinal(passEncrypted)
    }

    fun commitDualFactorMode(profileId: String) {
        prefs().edit().putString("mode_$profileId", MODE_DUAL_FACTOR).commit()
    }

    
    fun commitDeviceMode(profileId: String) {
        prefs().edit()
            .putString("mode_$profileId", MODE_DEVICE)
            .remove("salt_$profileId")
            .remove("df_wrapped_$profileId")
            .remove("df_salt_$profileId")
            .remove("df_iter_$profileId")
            .commit()
        lock(profileId)
    }

    
    fun forget(profileId: String) {
        lock(profileId)
        prefs().edit()
            .remove("wrapped_$profileId")
            .remove("mode_$profileId")
            .remove("salt_$profileId")
            .remove("df_wrapped_$profileId")
            .remove("df_salt_$profileId")
            .remove("df_iter_$profileId")
            .commit()
    }

    

    
    fun passphraseString(key: ByteArray): String {
        val sb = StringBuilder(key.size * 2 + 3).append("x'")
        for (b in key) sb.append("%02x".format(b))
        return sb.append("'").toString()
    }

    fun passphrase(key: ByteArray): ByteArray = passphraseString(key).toByteArray(Charsets.US_ASCII)
}
