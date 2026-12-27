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

package com.openapps.fintrack.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.data.EncryptionService
import java.io.File
import java.io.RandomAccessFile


const val FINTRACK_DB_SCHEMA_VERSION = 65

data class ImportFailure(val title: String, val details: String)

object ImportDiagnostics {

    @Volatile
    var lastError: String? = null

    var pending by mutableStateOf<ImportFailure?>(null)
        private set

    fun dismiss() { pending = null }


    fun report(
        context: Context,
        title: String,
        file: File?,
        reason: String?,
        sourceName: String? = null,
        encryptedSource: Boolean = false
    ) {
        val details = runCatching { describe(context, file, reason, sourceName, encryptedSource) }
            .getOrElse { "Reason: ${reason ?: "unknown"}\n(Could not read the file details: ${it.javaClass.simpleName})" }
        android.util.Log.w("DatabaseImport", "$title\n$details")
        pending = ImportFailure(title, details)
    }

    fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    fun describe(context: Context, file: File?, reason: String?, sourceName: String?, encryptedSource: Boolean): String {
        val lines = mutableListOf<String>()
        lines += "Reason: ${reason?.takeIf { it.isNotBlank() } ?: "not reported"}"
        lines += ""
        sourceName?.let { lines += "File: $it" }
        if (file == null || !file.exists()) {
            lines += "File contents: not available (the file could not be read or was removed)"
        } else {
            lines += "Size: ${humanSize(file.length())} (${file.length()} bytes)"
            val header = readHeader(file)
            val isSqlite = header.size >= 16 && String(header, 0, 16, Charsets.ISO_8859_1) == "SQLite format 3\u0000"
            when {
                isSqlite -> {
                    lines += if (encryptedSource) "Format: encrypted FinTrack backup, decrypted to a SQLite database" else "Format: SQLite database"
                    lines += sqliteDetails(file, header)
                }
                runCatching { EncryptionService.isEncrypted(file) }.getOrDefault(false) -> {
                    lines += "Format: encrypted FinTrack backup"
                    lines += "Database version: unknown until the file is decrypted"
                }
                else -> {
                    val hex = header.take(16).joinToString(" ") { "%02X".format(it) }
                    lines += "Format: not a SQLite database or FinTrack backup"
                    lines += "First bytes: ${hex.ifBlank { "(empty file)" }}"
                    lines += "Database version: unknown"
                }
            }
        }
        lines += ""
        lines += "This app supports database versions up to $FINTRACK_DB_SCHEMA_VERSION"
        lines += "App version: ${appVersion(context)} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        return lines.joinToString("\n")
    }

    private fun sqliteDetails(file: File, header: ByteArray): List<String> {
        val out = mutableListOf<String>()
        fun u32(off: Int) = if (header.size >= off + 4)
            ((header[off].toInt() and 0xFF) shl 24) or ((header[off + 1].toInt() and 0xFF) shl 16) or
                ((header[off + 2].toInt() and 0xFF) shl 8) or (header[off + 3].toInt() and 0xFF) else 0
        
        val userVersion = u32(60)
        out += when {
            userVersion == 0 -> "Database version: 0 (an old backup, or not made by FinTrack)"
            userVersion > FINTRACK_DB_SCHEMA_VERSION -> "Database version: $userVersion (newer than this app; update FinTrack to open it)"
            else -> "Database version: $userVersion"
        }
        val pageSize = if (header.size >= 18) (((header[16].toInt() and 0xFF) shl 8) or (header[17].toInt() and 0xFF)).let { if (it == 1) 65536 else it } else 0
        val journal = if (header.size >= 19) when (header[18].toInt()) { 1 -> "rollback journal"; 2 -> "WAL"; else -> "unknown (${header[18]})" } else "unknown"
        val writtenBy = u32(96).takeIf { it > 0 }?.let { v -> "SQLite ${v / 1_000_000}.${(v / 1000) % 1000}.${v % 1000}" }
        out += "Page size: $pageSize · journal: $journal" + (writtenBy?.let { " · last written by $it" } ?: "")

        var db: android.database.sqlite.SQLiteDatabase? = null
        try {
            db = android.database.sqlite.SQLiteDatabase.openDatabase(file.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
            val tables = mutableListOf<String>()
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c -> while (c.moveToNext()) tables += c.getString(0) }
            out += "Tables: ${tables.size}"
            val hash = runCatching {
                db.rawQuery("SELECT identity_hash FROM room_master_table WHERE id = 42", null).use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()
            out += "Schema hash: ${hash ?: "none"}"
            fun count(t: String) = if (t in tables) runCatching {
                db.rawQuery("SELECT COUNT(*) FROM `$t`", null).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
            }.getOrNull() else null
            val parts = listOf("accounts", "transaction_headers", "transactions").mapNotNull { t -> count(t)?.let { "$t $it" } }
            if (parts.isNotEmpty()) out += "Rows: ${parts.joinToString(" · ")}"
            val missing = listOf("accounts", "categories", "transaction_headers").filter { it !in tables }
            if (missing.isNotEmpty()) out += "Missing tables: ${missing.joinToString()}"
        } catch (e: Exception) {
            out += "Opening the file read-only failed: ${e.javaClass.simpleName}: ${e.message.orEmpty().take(160)}"
        } finally {
            runCatching { db?.close() }
        }
        return out
    }

    private fun readHeader(file: File): ByteArray = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val buf = ByteArray(minOf(100L, raf.length()).toInt())
            raf.readFully(buf)
            buf
        }
    }.getOrDefault(ByteArray(0))

    private fun humanSize(b: Long): String = when {
        b >= 1L shl 20 -> "%.1f MB".format(b / 1048576.0)
        b >= 1L shl 10 -> "%.1f KB".format(b / 1024.0)
        else -> "$b B"
    }

    private fun appVersion(context: Context): String = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        "${info.versionName} ($code)"
    }.getOrDefault("unknown")
}


@Composable
fun ImportFailureDialogHost() {
    val failure = ImportDiagnostics.pending ?: return
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { ImportDiagnostics.dismiss() },
        title = { Text(failure.title) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                SelectionContainer {
                    Text(failure.details, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        },
        confirmButton = { TextButton(onClick = { ImportDiagnostics.dismiss() }) { Text("OK") } },
        dismissButton = {
            TextButton(onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("FinTrack import details", "${failure.title}\n\n${failure.details}"))
                showMessage(context, "Details copied")
            }) { Text("Copy details") }
        }
    )
}
