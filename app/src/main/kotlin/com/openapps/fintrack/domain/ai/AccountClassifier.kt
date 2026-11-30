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

class AccountClassifier {

    private val accountCounts = mutableMapOf<Int, Int>()
    private val wordCountsPerAccount = mutableMapOf<Int, MutableMap<String, Int>>()
    private val documentFrequency = mutableMapOf<String, Int>()
    private var totalTransactions = 0

    fun clear() {
        accountCounts.clear()
        wordCountsPerAccount.clear()
        documentFrequency.clear()
        totalTransactions = 0
    }

    fun train(text: String, amount: Double?, accountId: Int) {
        val words = tokenize(text).toMutableList()
        if (amount != null && amount > 0.0) {
            words.add(formatAmountToken(amount))
        }
        if (words.isEmpty()) return

        totalTransactions++
        accountCounts[accountId] = accountCounts.getOrDefault(accountId, 0) + 1

        val accountWords = wordCountsPerAccount.getOrPut(accountId) { mutableMapOf() }
        
        val uniqueWordsInDoc = words.toSet()
        for (word in uniqueWordsInDoc) {
            documentFrequency[word] = documentFrequency.getOrDefault(word, 0) + 1
        }

        for (word in words) {
            accountWords[word] = accountWords.getOrDefault(word, 0) + 1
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

        var bestAccount: Int? = null
        var highestScore = Double.NEGATIVE_INFINITY

        val vocabularySize = documentFrequency.size.toDouble()

        for ((accountId, accCount) in accountCounts) {
            val priorProb = ln(accCount.toDouble() / totalTransactions)
            val accountWords = wordCountsPerAccount[accountId] ?: emptyMap()
            val totalWordsInAccount = accountWords.values.sum().toDouble()

            var logLikelihood = 0.0

            for (word in wordsToScore) {
                val tf = accountWords.getOrDefault(word, 0).toDouble()
                val df = documentFrequency.getOrDefault(word, 1).toDouble()
                val idf = ln(totalTransactions.toDouble() / df)
                
                val smoothedProb = (tf + 1.0) / (totalWordsInAccount + vocabularySize)
                logLikelihood += ln(smoothedProb) * idf
            }

            val totalScore = priorProb + logLikelihood
            
            if (totalScore > highestScore) {
                highestScore = totalScore
                bestAccount = accountId
            }
        }

        return bestAccount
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
