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

import kotlin.math.ln

class CategoryClassifier {

    private val categoryCounts = mutableMapOf<Int, Int>()
    private val wordCountsPerCategory = mutableMapOf<Int, MutableMap<String, Int>>()
    private val documentFrequency = mutableMapOf<String, Int>()
    private var totalTransactions = 0

    fun clear() {
        categoryCounts.clear()
        wordCountsPerCategory.clear()
        documentFrequency.clear()
        totalTransactions = 0
    }

    fun train(text: String, amount: Double?, categoryId: Int) {
        val words = tokenize(text).toMutableList()
        if (amount != null && amount > 0.0) {
            words.add(formatAmountToken(amount))
        }
        if (words.isEmpty()) return

        totalTransactions++
        categoryCounts[categoryId] = categoryCounts.getOrDefault(categoryId, 0) + 1

        val categoryWords = wordCountsPerCategory.getOrPut(categoryId) { mutableMapOf() }
        
        val uniqueWordsInDoc = words.toSet()
        for (word in uniqueWordsInDoc) {
            documentFrequency[word] = documentFrequency.getOrDefault(word, 0) + 1
        }

        for (word in words) {
            categoryWords[word] = categoryWords.getOrDefault(word, 0) + 1
        }
    }

    fun predict(text: String, amount: Double? = null): Int? {
        if (totalTransactions == 0) return null
        
        val textWords = tokenize(text)
        val knownTextWords = textWords.filter { documentFrequency.containsKey(it) }

        if (textWords.isNotEmpty() && knownTextWords.isEmpty()) {
            return null
        }

        val wordsToScore = if (knownTextWords.isNotEmpty()) {
            knownTextWords.toMutableList().apply {
                if (amount != null && amount > 0.0) add(formatAmountToken(amount))
            }
        } else if (amount != null && amount > 0.0 && documentFrequency.containsKey(formatAmountToken(amount))) {
            listOf(formatAmountToken(amount))
        } else {
            return null
        }

        var bestCategory: Int? = null
        var highestScore = Double.NEGATIVE_INFINITY

        val vocabularySize = documentFrequency.size.toDouble()

        for ((categoryId, catCount) in categoryCounts) {
            val priorProb = ln(catCount.toDouble() / totalTransactions)
            val categoryWords = wordCountsPerCategory[categoryId] ?: emptyMap()
            val totalWordsInCategory = categoryWords.values.sum().toDouble()

            var logLikelihood = 0.0

            for (word in wordsToScore) {
                val tf = categoryWords.getOrDefault(word, 0).toDouble()
                val df = documentFrequency.getOrDefault(word, 1).toDouble()
                val idf = ln(totalTransactions.toDouble() / df)
                
                val smoothedProb = (tf + 1.0) / (totalWordsInCategory + vocabularySize)
                logLikelihood += ln(smoothedProb) * idf
            }

            val totalScore = priorProb + logLikelihood
            
            if (totalScore > highestScore) {
                highestScore = totalScore
                bestCategory = categoryId
            }
        }

        return bestCategory
    }

    private fun tokenize(text: String): List<String> {
        val cleanText = text.lowercase().replace(Regex("[^a-z0-9\\s]"), " ")
        return cleanText.split(Regex("\\s+")).filter { it.isNotBlank() }
    }

    private fun formatAmountToken(amount: Double): String {
        return when {
            amount < 10.0 -> "amt_micro"
            amount < 50.0 -> "amt_small"
            amount < 200.0 -> "amt_medium"
            amount < 1000.0 -> "amt_large"
            else -> "amt_huge"
        }
    }
}
