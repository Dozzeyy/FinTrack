/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.chat

import com.openapps.fintrack.ai.tools.FinanceTools
import com.openapps.fintrack.ai.tools.MiniJson
import com.openapps.fintrack.ai.tools.NoteIndex

interface MemorySql {
    suspend fun query(sql: String, args: List<Any>): List<Map<String, Any?>>
    suspend fun execute(sql: String, args: List<Any>)
}

data class MemoryFact(val id: Long, val text: String, val createdAt: Long)

data class SavedExample(val id: Long, val question: String, val toolCall: String, val createdAt: Long)

class AssistantMemory(private val db: MemorySql, private val clock: () -> Long = System::currentTimeMillis) {

    companion object {
        const val FACTS_TABLE = "ai_memory_facts"
        const val EXAMPLES_TABLE = "ai_examples"
        const val MAX_FACTS = 60
        const val MAX_FACT_CHARS = 200
        const val MAX_EXAMPLES = 40
        const val MAX_QUESTION_CHARS = 300

        val TABLES = setOf(FACTS_TABLE, EXAMPLES_TABLE)

        fun cleanFact(s: String) = s.trim().replace(Regex("\\s+"), " ").trimEnd('.').take(MAX_FACT_CHARS).trim()
    }

    private suspend fun ensureTables() {
        db.execute("CREATE TABLE IF NOT EXISTS $FACTS_TABLE (id INTEGER PRIMARY KEY AUTOINCREMENT, fact TEXT NOT NULL, createdAt INTEGER NOT NULL)", emptyList())
        db.execute("CREATE TABLE IF NOT EXISTS $EXAMPLES_TABLE (id INTEGER PRIMARY KEY AUTOINCREMENT, question TEXT NOT NULL, questionKey TEXT NOT NULL UNIQUE, toolCall TEXT NOT NULL, createdAt INTEGER NOT NULL)", emptyList())
    }

    private fun Map<String, Any?>.long(k: String) = (this[k] as? Number)?.toLong() ?: 0L

    suspend fun facts(): List<MemoryFact> {
        ensureTables()
        return db.query("SELECT id, fact, createdAt FROM $FACTS_TABLE ORDER BY createdAt, id", emptyList())
            .mapNotNull { r -> (r["fact"] as? String)?.let { MemoryFact(r.long("id"), it, r.long("createdAt")) } }
    }

    suspend fun addFact(text: String): MemoryFact? {
        val f = cleanFact(text)
        if (f.isEmpty()) return null
        val existing = facts()
        existing.firstOrNull { it.text.equals(f, ignoreCase = true) }?.let { return it }
        if (existing.size >= MAX_FACTS) return null
        val now = clock()
        db.execute("INSERT INTO $FACTS_TABLE (fact, createdAt) VALUES (?, ?)", listOf(f, now))
        return facts().lastOrNull { it.text == f }
    }

    suspend fun updateFact(id: Long, text: String) {
        val f = cleanFact(text)
        ensureTables()
        if (f.isEmpty()) db.execute("DELETE FROM $FACTS_TABLE WHERE id = ?", listOf(id))
        else db.execute("UPDATE $FACTS_TABLE SET fact = ? WHERE id = ?", listOf(f, id))
    }

    suspend fun deleteFact(id: Long) {
        ensureTables()
        db.execute("DELETE FROM $FACTS_TABLE WHERE id = ?", listOf(id))
    }

    suspend fun findFacts(query: String, max: Int = 3): List<MemoryFact> {
        val q = NoteIndex.terms(query).toSet()
        if (q.isEmpty()) return emptyList()
        return facts().map { f ->
            val ft = NoteIndex.terms(f.text)
            f to q.count { t -> ft.any { it == t || (t.length >= 4 && (it.startsWith(t) || t.startsWith(it))) } }
        }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<MemoryFact, Int>> { it.second }.thenByDescending { it.first.createdAt })
            .take(max)
            .map { it.first }
    }

    private fun key(q: String) = q.trim().lowercase().replace(Regex("\\s+"), " ")

    suspend fun examples(): List<SavedExample> {
        ensureTables()
        return db.query("SELECT id, question, toolCall, createdAt FROM $EXAMPLES_TABLE ORDER BY createdAt DESC, id DESC", emptyList())
            .mapNotNull { r ->
                val q = r["question"] as? String ?: return@mapNotNull null
                val c = r["toolCall"] as? String ?: return@mapNotNull null
                SavedExample(r.long("id"), q, c, r.long("createdAt"))
            }
    }

    suspend fun saveExample(question: String, toolCall: String): Boolean {
        val q = question.trim().replace(Regex("\\s+"), " ").take(MAX_QUESTION_CHARS)
        if (q.isEmpty()) return false
        val calls = try { FinanceTools.parseCalls(toolCall) } catch (_: Exception) { emptyList() }
            .filter { it.name != "none" && it.name !in FinanceTools.MEMORY_TOOLS }
        if (calls.isEmpty()) return false
        val canonical = if (calls.size == 1) calls[0].toJson()
                        else MiniJson.stringify(calls.map { mapOf("tool" to it.name, "args" to it.args) })
        ensureTables()
        db.execute("DELETE FROM $EXAMPLES_TABLE WHERE questionKey = ?", listOf(key(q)))
        db.execute("INSERT INTO $EXAMPLES_TABLE (question, questionKey, toolCall, createdAt) VALUES (?, ?, ?, ?)", listOf(q, key(q), canonical, clock()))
        db.execute(
            "DELETE FROM $EXAMPLES_TABLE WHERE id NOT IN (SELECT id FROM $EXAMPLES_TABLE ORDER BY createdAt DESC, id DESC LIMIT $MAX_EXAMPLES)",
            emptyList()
        )
        return true
    }

    suspend fun deleteExample(id: Long) {
        ensureTables()
        db.execute("DELETE FROM $EXAMPLES_TABLE WHERE id = ?", listOf(id))
    }

    suspend fun deleteExampleForQuestion(question: String) {
        ensureTables()
        db.execute("DELETE FROM $EXAMPLES_TABLE WHERE questionKey = ?", listOf(key(question)))
    }

    suspend fun clearAll() {
        ensureTables()
        db.execute("DELETE FROM $FACTS_TABLE", emptyList())
        db.execute("DELETE FROM $EXAMPLES_TABLE", emptyList())
    }

    suspend fun forPrompt(maxExamples: Int = 10): Pair<List<String>, List<Pair<String, String>>> {
        val facts = facts().map { it.text }
        val examples = examples().mapNotNull { e ->
            val calls = try { FinanceTools.parseCalls(e.toolCall) } catch (_: Exception) { emptyList() }
            if (calls.isEmpty()) null
            else e.question to (if (calls.size == 1) calls[0].toJson() else MiniJson.stringify(calls.map { mapOf("tool" to it.name, "args" to it.args) }))
        }.take(maxExamples)
        return facts to examples
    }
}
