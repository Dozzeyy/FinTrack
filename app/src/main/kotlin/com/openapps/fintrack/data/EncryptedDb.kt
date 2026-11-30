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

import android.util.Log
import java.io.File
import net.zetetic.database.sqlcipher.SQLiteDatabase as CipherDb

object EncryptedDb {
    @Volatile private var loaded = false

    fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (!loaded) {
                System.loadLibrary("sqlcipher")
                loaded = true
            }
        }
    }

    
    fun looksEncrypted(file: File): Boolean =
        file.exists() && file.length() >= 512L && !EncryptionService.isValidSQLite(file)

    private fun open(file: File, key: ByteArray?, readOnly: Boolean, create: Boolean = false): CipherDb {
        ensureLoaded()
        val pass = if (key == null) "" else DatabaseKeys.passphraseString(key)
        val db = CipherDb.openDatabase(
            file.path, pass, null,
            if (readOnly) CipherDb.OPEN_READONLY else if (create) (CipherDb.OPEN_READWRITE or CipherDb.CREATE_IF_NECESSARY) else CipherDb.OPEN_READWRITE,
            null
        )
        try {
            db.rawExecSQL("PRAGMA cipher_memory_security = ON")
        } catch (e: Exception) {
            Log.w("EncryptedDb", "Could not set cipher_memory_security", e)
        }
        return db
    }

    
    fun verifyKey(file: File, key: ByteArray): Boolean {
        var db: CipherDb? = null
        return try {
            db = open(file, key, true)
            db.rawQuery("SELECT count(*) FROM sqlite_master", null).use { it.moveToFirst() }
        } catch (e: Exception) {
            false
        } finally {
            try { db?.close() } catch (_: Exception) {}
        }
    }

    fun deleteDbFiles(file: File, wipePlaintext: Boolean = true) {
        listOf(file, File(file.path + "-wal"), File(file.path + "-shm"), File(file.path + "-journal")).forEach {
            EncryptionService.wipeAndDelete(it)
        }
    }


    private fun exportFile(src: File, srcKey: ByteArray?, dest: File, destKey: ByteArray?) {
        
        val version = run {
            val s = open(src, srcKey, false)
            try { s.version } finally { try { s.close() } catch (_: Exception) {} }
        }
        val schema = "src"
        val quotedPath = src.path.replace("'", "''")
        val keyClause = if (srcKey == null) "KEY ''" else "KEY \"${DatabaseKeys.passphraseString(srcKey)}\""
        val out = open(dest, destKey, false, create = true)
        try {
            out.rawExecSQL("ATTACH DATABASE '$quotedPath' AS $schema $keyClause")
            try {
                out.rawExecSQL("SELECT sqlcipher_export('main', '$schema')")
            } finally {
                try { out.rawExecSQL("DETACH DATABASE $schema") } catch (_: Exception) {}
            }
            out.rawExecSQL("PRAGMA user_version = $version")
        } finally {
            try { out.close() } catch (_: Exception) {}
        }
    }

    fun encryptedToPlain(enc: File, key: ByteArray, dest: File) {
        deleteDbFiles(dest, wipePlaintext = true)
        try {
            exportFile(enc, key, dest, null)
        } catch (e: Exception) {
            deleteDbFiles(dest, wipePlaintext = true)
            throw e
        }
    }

    fun installPlainAsEncrypted(plain: File, live: File, key: ByteArray) {
        val tmp = File(live.path + ".enc.tmp")
        deleteDbFiles(tmp)
        try {
            exportFile(plain, null, tmp, key)
        } catch (e: Exception) {
            deleteDbFiles(tmp)
            throw e
        }
        if (!verifyKey(tmp, key)) {
            deleteDbFiles(tmp)
            throw IllegalStateException("Encrypted copy failed verification")
        }
        val samePath = plain.canonicalPath == live.canonicalPath
        deleteDbFiles(live, wipePlaintext = samePath)
        if (!tmp.renameTo(live)) {
            tmp.copyTo(live, overwrite = true)
            deleteDbFiles(tmp)
        }
        deleteDbFiles(tmp)
    }

    
    fun reencrypt(file: File, oldKey: ByteArray, newKey: ByteArray) {
        val tmp = File(file.path + ".rekey.tmp")
        deleteDbFiles(tmp)
        try {
            exportFile(file, oldKey, tmp, newKey)
        } catch (e: Exception) {
            deleteDbFiles(tmp)
            throw e
        }
        if (!verifyKey(tmp, newKey)) {
            deleteDbFiles(tmp)
            throw IllegalStateException("Re-encrypted copy failed verification")
        }
        deleteDbFiles(file)
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
        }
        deleteDbFiles(tmp)
        Log.d("EncryptedDb", "Re-encrypted ${file.name}")
    }
}
