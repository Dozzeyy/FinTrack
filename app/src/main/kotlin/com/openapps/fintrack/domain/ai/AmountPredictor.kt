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

package com.openapps.fintrack.domain.ai

import java.util.Locale

class AmountPredictor {


    private val tokenAmountCounts = mutableMapOf<String, MutableMap<Double, Int>>()

    fun clear() {
        tokenAmountCounts.clear()
    }

    fun train(text: String, amount: Double) {
        if (text.isBlank() || amount <= 0.0) return
        val tokens = tokenize(text)
        for (token in tokens) {
            val amtMap = tokenAmountCounts.getOrPut(token) { mutableMapOf() }
            amtMap[amount] = amtMap.getOrDefault(amount, 0) + 1
        }
    }

    fun predict(text: String): Double? {
        val tokens = tokenize(text)
        if (tokens.isEmpty() || tokens.none { tokenAmountCounts.containsKey(it) }) return null

        val aggregatedCounts = mutableMapOf<Double, Int>()
        for (token in tokens) {
            val amtMap = tokenAmountCounts[token] ?: continue
            for ((amt, count) in amtMap) {
                aggregatedCounts[amt] = aggregatedCounts.getOrDefault(amt, 0) + count
            }
        }

        return aggregatedCounts.maxByOrNull { it.value }?.key
    }

    private fun tokenize(text: String): List<String> {
        val cleanText = text.lowercase().replace(Regex("[^a-z0-9\\s]"), " ")
        return cleanText.split(Regex("\\s+")).filter { it.isNotBlank() }
    }
}
