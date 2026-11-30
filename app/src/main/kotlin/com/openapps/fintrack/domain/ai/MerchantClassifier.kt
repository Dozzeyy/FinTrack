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

class MerchantClassifier {

    private val merchantCounts = mutableMapOf<String, Int>()
    private val wordCountsPerMerchant = mutableMapOf<String, MutableMap<String, Int>>()
    private val documentFrequency = mutableMapOf<String, Int>()
    private var totalTransactions = 0

    fun clear() {
        merchantCounts.clear()
        wordCountsPerMerchant.clear()
        documentFrequency.clear()
        totalTransactions = 0
    }

    fun train(text: String, amount: Double?, merchantName: String) {
        if (merchantName.isBlank()) return
        val words = tokenize(text).toMutableList()
        if (amount != null && amount > 0.0) {
            words.add(formatAmountToken(amount))
        }
        if (words.isEmpty()) return

        totalTransactions++
        val mName = merchantName.trim()
        merchantCounts[mName] = merchantCounts.getOrDefault(mName, 0) + 1

        val merchantWords = wordCountsPerMerchant.getOrPut(mName) { mutableMapOf() }
        
        val uniqueWordsInDoc = words.toSet()
        for (word in uniqueWordsInDoc) {
            documentFrequency[word] = documentFrequency.getOrDefault(word, 0) + 1
        }

        for (word in words) {
            merchantWords[word] = merchantWords.getOrDefault(word, 0) + 1
        }
    }

    fun predict(text: String, amount: Double? = null): String? {
        if (totalTransactions == 0) return null
        
        val textWords = tokenize(text)
        val words = textWords.toMutableList()
        if (amount != null && amount > 0.0) {
            words.add(formatAmountToken(amount))
        }

        val knownWords = words.filter { documentFrequency.containsKey(it) }
        if (knownWords.isEmpty()) return null

        val wordsToScore = if (textWords.any { documentFrequency.containsKey(it) }) {
            textWords.filter { documentFrequency.containsKey(it) }
        } else {
            knownWords
        }

        var bestMerchant: String? = null
        var highestScore = Double.NEGATIVE_INFINITY

        val vocabularySize = documentFrequency.size.toDouble()

        for ((mName, mCount) in merchantCounts) {
            val priorProb = ln(mCount.toDouble() / totalTransactions)
            val merchantWords = wordCountsPerMerchant[mName] ?: emptyMap()
            val totalWordsInMerchant = merchantWords.values.sum().toDouble()

            var logLikelihood = 0.0

            for (word in wordsToScore) {
                val tf = merchantWords.getOrDefault(word, 0).toDouble()
                val df = documentFrequency.getOrDefault(word, 1).toDouble()
                val idf = ln(totalTransactions.toDouble() / df)
                
                val smoothedProb = (tf + 1.0) / (totalWordsInMerchant + vocabularySize)
                logLikelihood += ln(smoothedProb) * idf
            }

            val totalScore = priorProb + logLikelihood
            
            if (totalScore > highestScore) {
                highestScore = totalScore
                bestMerchant = mName
            }
        }

        return bestMerchant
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
