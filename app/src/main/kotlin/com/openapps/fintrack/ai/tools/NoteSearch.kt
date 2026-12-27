/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.tools

import kotlin.math.ln
import kotlin.math.sqrt

interface TextEmbedder {
    val modelId: String
    suspend fun embedDocuments(texts: List<String>): List<FloatArray>?
    suspend fun embedQuery(text: String): FloatArray?
}

data class NoteDoc(
    val id: Int,
    val title: String,
    val notebook: String?,
    val type: String,
    val text: String,
    val editedAt: Long,
    val pinned: Boolean = false
)

data class NoteHit(val note: NoteDoc, val snippet: String, val score: Double)

data class TodoItem(val note: NoteDoc, val text: String, val quantity: Int = 1)

object NoteRenderer {

    fun render(type: String, content: String): String = when (type) {
        "checklist" -> checklist(content).joinToString("\n") { (text, checked, qty) ->
            (if (checked) "[x] " else "[ ] ") + text + if (qty > 1) " (x$qty)" else ""
        }
        "drawing" -> ""
        else -> content
    }

    fun checklist(content: String): List<Triple<String, Boolean, Int>> = try {
        (MiniJson.parse(content) as? List<*>).orEmpty().mapNotNull { e ->
            val m = e as? Map<*, *> ?: return@mapNotNull null
            val text = (m["text"] as? String)?.trim().orEmpty()
            if (text.isEmpty()) null
            else Triple(text, m["checked"] == true, (m["quantity"] as? Number)?.toInt()?.coerceAtLeast(1) ?: 1)
        }
    } catch (_: Exception) { emptyList() }

    private val OPEN_LINE = Regex("""^\s*(?:[-*•]\s*)?\[\s?]\s*(.+)$""")

    fun openTodos(notes: List<NoteDoc>, rawContent: Map<Int, String>): List<TodoItem> =
        notes.flatMap { n ->
            val raw = rawContent[n.id].orEmpty()
            if (n.type == "checklist") checklist(raw).filter { !it.second }.map { TodoItem(n, it.first, it.third) }
            else raw.lines().mapNotNull { l -> OPEN_LINE.find(l)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { TodoItem(n, it) } }
        }
}

class NoteIndex {

    private val cache = HashMap<String, FloatArray>()

    @Synchronized fun clear() = cache.clear()

    private data class Chunk(val note: NoteDoc, val index: Int, val text: String)

    companion object {
        private const val CHUNK_CHARS = 700
        const val MAX_CHUNKS = 800
        private val STOP = setOf(
            "the", "a", "an", "and", "or", "of", "to", "in", "on", "for", "my", "me", "i", "is", "are", "was",
            "what", "which", "when", "where", "how", "do", "did", "does", "about", "with", "from", "that", "this",
            "it", "be", "at", "by", "any", "all", "show", "find", "tell", "list", "notes", "note", "have", "has"
        )

        fun terms(s: String): List<String> =
            s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 && it !in STOP }

        fun chunks(text: String): List<String> {
            if (text.length <= CHUNK_CHARS) return listOf(text)
            val out = ArrayList<String>()
            val sb = StringBuilder()
            for (para in text.split(Regex("\n+"))) {
                if (sb.isNotEmpty() && sb.length + para.length > CHUNK_CHARS) { out += sb.toString(); sb.clear() }
                if (para.length > CHUNK_CHARS) {
                    para.chunked(CHUNK_CHARS).forEach { out += it }
                } else {
                    if (sb.isNotEmpty()) sb.append('\n')
                    sb.append(para)
                }
            }
            if (sb.isNotEmpty()) out += sb.toString()
            return out
        }

        fun cosine(a: FloatArray, b: FloatArray): Double {
            if (a.size != b.size) return 0.0
            var dot = 0.0; var na = 0.0; var nb = 0.0
            for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
            return if (na == 0.0 || nb == 0.0) 0.0 else dot / (sqrt(na) * sqrt(nb))
        }
    }

    suspend fun search(notes: List<NoteDoc>, query: String, embedder: TextEmbedder?, k: Int = 5): Pair<List<NoteHit>, Boolean> {
        val all = notes.sortedWith(compareByDescending<NoteDoc> { it.pinned }.thenByDescending { it.editedAt })
            .flatMap { n -> chunks(n.text.ifBlank { n.title }).mapIndexed { i, c -> Chunk(n, i, c) } }
            .take(MAX_CHUNKS)
        if (all.isEmpty()) return emptyList<NoteHit>() to false

        val q = terms(query).distinct()
        val df = HashMap<String, Int>()
        val chunkTerms = all.map { c -> terms(c.note.title + " " + c.text) }
        chunkTerms.forEach { ts -> ts.toSet().forEach { df[it] = (df[it] ?: 0) + 1 } }
        val kw = all.mapIndexed { i, c ->
            val ts = chunkTerms[i]
            val titleTs = terms(c.note.title).toSet()
            q.sumOf { t ->
                val tf = ts.count { it == t || (t.length >= 4 && it.startsWith(t)) }
                if (tf == 0) 0.0 else {
                    val idf = ln(1.0 + all.size.toDouble() / (df[t] ?: 1))
                    (1.0 + ln(tf.toDouble())) * idf * (if (t in titleTs) 2.0 else 1.0)
                }
            }
        }
        val kwMax = kw.maxOrNull()?.takeIf { it > 0 } ?: 1.0

        var semantic: List<Double>? = null
        if (embedder != null) {
            val qv = embedder.embedQuery(query)
            if (qv != null) {
                val vecs = vectors(all, embedder)
                if (vecs != null) semantic = vecs.map { cosine(qv, it) }
            }
        }

        val scored = all.indices.map { i ->
            val k1 = kw[i] / kwMax
            val s = semantic?.get(i)
            val score = if (s != null) 0.7 * s + 0.3 * k1 else k1
            i to score
        }.filter { (i, score) ->
            if (semantic == null) kw[i] > 0 else score >= 0.30 || kw[i] > 0
        }.sortedByDescending { it.second }

        val seen = HashSet<Int>()
        val hits = ArrayList<NoteHit>()
        for ((i, score) in scored) {
            val c = all[i]
            if (!seen.add(c.note.id)) continue
            hits += NoteHit(c.note, c.text.trim().take(500), score)
            if (hits.size >= k) break
        }
        return hits to (semantic != null)
    }

    private suspend fun vectors(chunks: List<Chunk>, embedder: TextEmbedder): List<FloatArray>? {
        val keys = chunks.map { "${embedder.modelId}|${it.note.id}|${it.note.editedAt}|${it.index}" }
        val missing = synchronized(this) { keys.indices.filter { cache[keys[it]] == null } }
        for (batch in missing.chunked(16)) {
            val texts = batch.map { i -> chunks[i].note.title + "\n" + chunks[i].text }
            val vs = embedder.embedDocuments(texts) ?: return null
            synchronized(this) { batch.forEachIndexed { j, i -> cache[keys[i]] = vs[j] } }
        }
        return synchronized(this) { keys.map { cache[it] ?: return null } }
    }
}
