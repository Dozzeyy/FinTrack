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
            CipherDb.NO_LOCALIZED_COLLATORS or
                (if (readOnly) CipherDb.OPEN_READONLY else if (create) (CipherDb.OPEN_READWRITE or CipherDb.CREATE_IF_NECESSARY) else CipherDb.OPEN_READWRITE),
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

    private fun checkSameRowCounts(db: CipherDb, schema: String) {
        val tables = ArrayList<String>()
        db.rawQuery("SELECT name FROM $schema.sqlite_master WHERE type='table' AND rootpage>0 AND name NOT LIKE 'sqlite_%'", null).use { c ->
            while (c.moveToNext()) tables.add(c.getString(0))
        }
        for (t in tables) {
            val q = "\"" + t.replace("\"", "\"\"") + "\""
            db.rawQuery("SELECT (SELECT count(*) FROM main.$q), (SELECT count(*) FROM $schema.$q)", null).use { c ->
                check(c.moveToFirst() && c.getLong(0) == c.getLong(1)) { "Copy of table $t is incomplete" }
            }
        }
    }

    private fun replaceLive(tmp: File, live: File) {
        val old = if (live.exists()) java.io.RandomAccessFile(live, "rw") else null
        old.use { handle ->
            listOf("-wal", "-shm", "-journal").forEach { EncryptionService.wipeAndDelete(File(live.path + it)) }
            if (!tmp.renameTo(live)) throw java.io.IOException("Could not replace ${live.name}")
            try {
                if (handle != null) {
                    val zeros = ByteArray(64 * 1024)
                    var left = handle.length()
                    handle.seek(0)
                    while (left > 0) { val n = minOf(left, zeros.size.toLong()).toInt(); handle.write(zeros, 0, n); left -= n }
                    handle.fd.sync()
                }
            } catch (e: java.io.IOException) {
                Log.w("EncryptedDb", "Old database content could not be overwritten", e)
            }
        }
        deleteDbFiles(tmp)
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
                checkSameRowCounts(out, schema)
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
        replaceLive(tmp, live)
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
        replaceLive(tmp, file)
        Log.d("EncryptedDb", "Re-encrypted ${file.name}")
    }
}
