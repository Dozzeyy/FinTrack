/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.chat

import com.openapps.fintrack.ai.tools.MiniJson

object QuickPrompts {

    const val MAX_COUNT = 15
    const val MAX_LENGTH = 300

    val DEFAULTS = listOf(
        "How is my financial health? Where can I improve?",
        "How much did I spend this month?",
        "Top 5 expense categories this year",
        "Am I spending more on food than last month?",
        "What's on my to-do list?",
        "Is any vehicle service due?",
        "When is my next trip and what's left to pack?",
        "How close am I to my savings goals?",
        "When are my credit card bills due?"
    )

    fun normalise(prompts: List<String>): List<String> {
        val seen = HashSet<String>()
        return prompts.asSequence()
            .map { it.trim().replace(Regex("\\s+"), " ").take(MAX_LENGTH) }
            .filter { it.isNotEmpty() && seen.add(it.lowercase()) }
            .take(MAX_COUNT)
            .toList()
    }

    fun encode(prompts: List<String>): String = MiniJson.stringify(normalise(prompts))

    fun decode(json: String?): List<String> {
        if (json.isNullOrBlank()) return DEFAULTS
        return try {
            normalise((MiniJson.parse(json) as? List<*>)?.mapNotNull { it as? String } ?: return DEFAULTS)
        } catch (_: Exception) {
            DEFAULTS
        }
    }

    fun add(list: List<String>, prompt: String): List<String> = normalise(list + prompt)

    fun replace(list: List<String>, index: Int, prompt: String): List<String> =
        if (index !in list.indices) list
        else if (prompt.isBlank()) remove(list, index)
        else normalise(list.toMutableList().also { it[index] = prompt })

    fun remove(list: List<String>, index: Int): List<String> =
        if (index !in list.indices) list else list.filterIndexed { i, _ -> i != index }

    fun move(list: List<String>, index: Int, delta: Int): List<String> {
        if (index !in list.indices) return list
        val target = (index + delta).coerceIn(0, list.lastIndex)
        if (target == index) return list
        val m = list.toMutableList()
        val item = m.removeAt(index)
        m.add(target, item)
        return m
    }
}
