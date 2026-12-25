/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class KeystoreSharedPreferences(context: Context, fileName: String) : SharedPreferences {
    private val backing: SharedPreferences = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
    private val aesKey: SecretKey = aesKey()
    private val nameKey: SecretKey = nameKey()
    private val listeners = java.util.Collections.synchronizedSet(HashSet<SharedPreferences.OnSharedPreferenceChangeListener>())

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun aesKey(): SecretKey {
        (keyStore().getKey(AES_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(AES_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return gen.generateKey()
    }

    private fun nameKey(): SecretKey {
        (keyStore().getKey(HMAC_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, ANDROID_KEYSTORE)
        gen.init(KeyGenParameterSpec.Builder(HMAC_ALIAS, KeyProperties.PURPOSE_SIGN).build())
        return gen.generateKey()
    }

    private fun storedName(name: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(nameKey)
        return Base64.encodeToString(mac.doFinal(name.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP or Base64.URL_SAFE)
    }

    private fun encode(name: String, value: Any): String {
        val (type, text) = when (value) {
            is String -> "s" to value
            is Boolean -> "b" to value.toString()
            is Int -> "i" to value.toString()
            is Long -> "l" to value.toString()
            is Float -> "f" to value.toString()
            is Set<*> -> "S" to value.joinToString("\u0001") { it.toString() }
            else -> throw IllegalArgumentException("Unsupported type")
        }
        val plain = "$name\u0000$type\u0000$text".toByteArray(Charsets.UTF_8)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, aesKey)
        val out = c.iv + c.doFinal(plain)
        plain.fill(0)
        return "v1:" + Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decode(stored: String): Pair<String, Any>? = try {
        require(stored.startsWith("v1:"))
        val all = Base64.decode(stored.substring(3), Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(128, all, 0, 12))
        val plain = String(c.doFinal(all, 12, all.size - 12), Charsets.UTF_8)
        val parts = plain.split('\u0000', limit = 3)
        val value: Any = when (parts[1]) {
            "s" -> parts[2]
            "b" -> parts[2].toBoolean()
            "i" -> parts[2].toInt()
            "l" -> parts[2].toLong()
            "f" -> parts[2].toFloat()
            "S" -> if (parts[2].isEmpty()) emptySet<String>() else parts[2].split('\u0001').toSet()
            else -> throw IllegalStateException("Unknown type")
        }
        parts[0] to value
    } catch (e: Exception) {
        null
    }

    private fun read(key: String): Any? {
        val stored = backing.getString(storedName(key), null) ?: return null
        val (name, value) = decode(stored) ?: return null
        return if (name == key) value else null
    }

    override fun getAll(): MutableMap<String, *> {
        val out = HashMap<String, Any>()
        for ((_, stored) in backing.all) {
            val s = stored as? String ?: continue
            decode(s)?.let { (name, value) -> out[name] = value }
        }
        return out
    }
    override fun getString(key: String, defValue: String?): String? = read(key) as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        (read(key) as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String, defValue: Int): Int = read(key) as? Int ?: defValue
    override fun getLong(key: String, defValue: Long): Long = read(key) as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = read(key) as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = read(key) as? Boolean ?: defValue
    override fun contains(key: String): Boolean = backing.contains(storedName(key))

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) { listeners.add(listener) }
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) { listeners.remove(listener) }

    private inner class Editor : SharedPreferences.Editor {
        private val puts = LinkedHashMap<String, Any?>()
        private var clear = false

        private fun put(key: String, value: Any?): SharedPreferences.Editor { puts[key] = value; return this }
        override fun putString(key: String, value: String?): SharedPreferences.Editor = put(key, value)
        override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = put(key, values?.toSet())
        override fun putInt(key: String, value: Int): SharedPreferences.Editor = put(key, value)
        override fun putLong(key: String, value: Long): SharedPreferences.Editor = put(key, value)
        override fun putFloat(key: String, value: Float): SharedPreferences.Editor = put(key, value)
        override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = put(key, value)
        override fun remove(key: String): SharedPreferences.Editor = put(key, null)
        override fun clear(): SharedPreferences.Editor { clear = true; return this }

        private fun write(): SharedPreferences.Editor {
            val e = backing.edit()
            if (clear) e.clear()
            for ((k, v) in puts) {
                if (v == null) e.remove(storedName(k)) else e.putString(storedName(k), encode(k, v))
            }
            return e
        }

        private fun notifyChanged() {
            val ls = synchronized(listeners) { listeners.toList() }
            for (k in puts.keys) ls.forEach { it.onSharedPreferenceChanged(this@KeystoreSharedPreferences, k) }
        }

        override fun commit(): Boolean = write().commit().also { notifyChanged() }
        override fun apply() { write().apply(); notifyChanged() }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_ALIAS = "fintrack_secret_store_aes_v1"
        private const val HMAC_ALIAS = "fintrack_secret_store_name_v1"
    }
}
