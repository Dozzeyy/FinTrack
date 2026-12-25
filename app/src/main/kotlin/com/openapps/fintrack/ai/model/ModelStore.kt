/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.model

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

data class CatalogModel(
    val id: String,
    val displayName: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String?,
    val minRamGb: Int,
    val contextSize: Int,
    val description: String,
    val license: String = "Apache-2.0",
    val kind: Kind = Kind.CHAT,
    val queryPrefix: String = "",
    val documentPrefix: String = ""
) {
    enum class Kind { CHAT, EMBEDDING }
}

object ModelCatalog {

    val QWEN3_4B = CatalogModel(
        id = "qwen3-4b-q4km",
        displayName = "Qwen3 4B (recommended)",
        fileName = "Qwen3-4B-Q4_K_M.gguf",
        url = "https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf",
        sizeBytes = 2_500_000_000L,
        sha256 = "7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5",
        minRamGb = 6,
        contextSize = 4096,
        description = "Best answers. Needs a phone with 6 GB RAM or more."
    )

    val QWEN3_1_7B = CatalogModel(
        id = "qwen3-1.7b-q4km",
        displayName = "Qwen3 1.7B (light)",
        fileName = "Qwen3-1.7B-Q4_K_M.gguf",
        url = "https://huggingface.co/ggml-org/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q4_K_M.gguf",
        sizeBytes = 1_280_000_000L,
        sha256 = "d2387ca2dbfee2ffabce7120d3770dadca0b293052bc2f0e138fdc940d9bc7b5",
        minRamGb = 4,
        contextSize = 4096,
        description = "Faster and smaller; occasionally picks the wrong query. For 4 GB phones."
    )

    val NOMIC_EMBED = CatalogModel(
        id = "nomic-embed-v1.5-q4km",
        displayName = "Notes search (nomic-embed-text v1.5)",
        fileName = "nomic-embed-text-v1.5.Q4_K_M.gguf",
        url = "https://huggingface.co/nomic-ai/nomic-embed-text-v1.5-GGUF/resolve/main/nomic-embed-text-v1.5.Q4_K_M.gguf",
        sizeBytes = 84_100_000L,
        sha256 = "d4e388894e09cf3816e8b0896d81d265b55e7a9fff9ab03fe8bf4ef5e11295ac",
        minRamGb = 3,
        contextSize = 512,
        description = "Finds notes by meaning (\"home repairs\" finds \"kitchen tiles\"). English works best.",
        kind = CatalogModel.Kind.EMBEDDING,
        queryPrefix = "search_query: ",
        documentPrefix = "search_document: "
    )

    val ALL = listOf(QWEN3_4B, QWEN3_1_7B)

    val EMBEDDERS = listOf(NOMIC_EMBED)

    private val everything get() = ALL + EMBEDDERS

    fun byFile(name: String): CatalogModel? = everything.firstOrNull { it.fileName == name }

    fun byId(id: String?): CatalogModel? = everything.firstOrNull { it.id == id }
}

data class InstalledModel(val file: File, val catalog: CatalogModel?) {
    val name: String get() = catalog?.displayName ?: file.nameWithoutExtension
    val sizeBytes: Long get() = file.length()
    val contextSize: Int get() = catalog?.contextSize ?: 4096
}

class ModelStore(private val context: Context) {

    val dir: File = File(context.filesDir, "ai_models").apply { mkdirs() }

    private val prefs get() = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    private fun allFiles(): List<InstalledModel> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".gguf", ignoreCase = true) }
            .orEmpty()
            .sortedBy { it.name }
            .map { InstalledModel(it, ModelCatalog.byFile(it.name)) }

    fun installed(): List<InstalledModel> = allFiles().filter { it.catalog?.kind != CatalogModel.Kind.EMBEDDING }

    fun installedEmbedder(): InstalledModel? = allFiles().firstOrNull { it.catalog?.kind == CatalogModel.Kind.EMBEDDING }

    var selectedFileName: String?
        get() = prefs.getString(PREF_SELECTED, null)
        set(v) { prefs.edit().putString(PREF_SELECTED, v).apply() }

    fun selected(): InstalledModel? {
        val all = installed()
        return all.firstOrNull { it.file.name == selectedFileName } ?: all.firstOrNull()
    }

    fun delete(model: InstalledModel) {
        model.file.delete()
        if (selectedFileName == model.file.name) selectedFileName = null
    }

    fun partFile(m: CatalogModel) = File(dir, m.fileName + ".part")

    fun totalRamGb(): Double {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return mi.totalMem / 1_073_741_824.0
    }

    fun recommended(): CatalogModel {
        val ram = totalRamGb() + 0.5
        return ModelCatalog.ALL.firstOrNull { ram >= it.minRamGb } ?: ModelCatalog.ALL.last()
    }

    fun freeBytes(): Long = dir.usableSpace

    suspend fun import(uri: Uri, onProgress: (Float) -> Unit): InstalledModel = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var name = "imported-model.gguf"
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
        name = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (!name.endsWith(".gguf", true)) name += ".gguf"
        if (size > 0 && size + SAFETY_MARGIN > freeBytes()) throw IllegalStateException("Not enough free storage for this model")

        val target = File(dir, name)
        val tmp = File(dir, "$name.import")
        try {
            resolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Could not open the file" }
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20)
                    var done = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (size > 0) onProgress((done.toDouble() / size).toFloat().coerceIn(0f, 1f))
                    }
                }
            }
            if (!isGguf(tmp)) throw IllegalArgumentException("This is not a GGUF model file")
            if (!tmp.renameTo(target)) throw IllegalStateException("Could not save the model")
        } finally {
            tmp.delete()
        }
        InstalledModel(target, ModelCatalog.byFile(target.name))
    }

    companion object {
        const val PREF_SELECTED = "ai_model_file"
        const val SAFETY_MARGIN = 300L * 1024 * 1024

        fun isGguf(f: File): Boolean = try {
            FileInputStream(f).use { s ->
                val b = ByteArray(4)
                s.read(b) == 4 && String(b, Charsets.US_ASCII) == "GGUF"
            }
        } catch (_: Exception) { false }

        suspend fun sha256(f: File, onProgress: (Float) -> Unit = {}): String = withContext(Dispatchers.IO) {
            val md = MessageDigest.getInstance("SHA-256")
            val total = f.length().coerceAtLeast(1)
            var done = 0L
            FileInputStream(f).use { s ->
                val buf = ByteArray(1 shl 20)
                while (true) {
                    coroutineContext.ensureActive()
                    val n = s.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                    done += n
                    onProgress((done.toDouble() / total).toFloat())
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
