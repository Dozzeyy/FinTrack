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

package com.openapps.fintrack.domain.ai

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToLong

data class SmartFillSample(
    val merchant: String?,
    val note: String?,
    val categoryId: Int?,
    val accountId: Int,
    val baseAmount: Double,
    val orderKey: String
)

enum class SuggestionKind { MERCHANT_HISTORY, NOTE_HISTORY, TEXT_MATCH, AMOUNT_HISTORY }

data class SuggestionReason(
    val kind: SuggestionKind,
    val matched: Int,
    val total: Int,
    val token: String? = null
)

data class Suggestion<T>(val value: T, val reason: SuggestionReason)

class SmartFillModel private constructor(
    private val categoryNb: NaiveBayes<Int>,
    private val accountNb: NaiveBayes<Int>,
    private val buckets: AmountBuckets,
    private val merchantStats: Map<String, KeyStats>,
    private val noteStats: Map<String, KeyStats>,
    private val exactAmountStats: Map<Double, KeyStats>
) {

    fun suggestCategory(
        merchant: String,
        note: String,
        baseAmount: Double?,
        isValid: (Int) -> Boolean
    ): Suggestion<Int>? {
        val exact = merchantStats[merchantKey(merchant)]
        if (exact != null) {
            pickTop(exact.categories, isValid, MERCHANT_MIN_SHARE)?.let {
                return Suggestion(it.key, SuggestionReason(SuggestionKind.MERCHANT_HISTORY, it.count, it.total))
            }
        }
        return nbSuggest(categoryNb, merchant, note, baseAmount, isValid)
            ?: if (textIsBlank(merchant, note)) amountSuggest(baseAmount, { it.categories }, isValid) else null
    }

    fun suggestAccount(
        merchant: String,
        note: String,
        baseAmount: Double?,
        isValid: (Int) -> Boolean
    ): Suggestion<Int>? {
        val exact = merchantStats[merchantKey(merchant)]
        if (exact != null) {
            pickTop(exact.accounts, isValid, MERCHANT_MIN_SHARE)?.let {
                return Suggestion(it.key, SuggestionReason(SuggestionKind.MERCHANT_HISTORY, it.count, it.total))
            }
        }
        return nbSuggest(accountNb, merchant, note, baseAmount, isValid)
            ?: if (textIsBlank(merchant, note)) amountSuggest(baseAmount, { it.accounts }, isValid) else null
    }

    fun suggestAmount(merchant: String, note: String): Suggestion<Double>? {
        val byMerchant = merchantStats[merchantKey(merchant)]
        val kind = if (byMerchant != null) SuggestionKind.MERCHANT_HISTORY else SuggestionKind.NOTE_HISTORY
        val stats = byMerchant
            ?: SmartFillText.normalizedKey(note).takeIf { it.isNotEmpty() }?.let { noteStats[it] }
            ?: return null
        if (stats.amountCount < AMOUNT_MIN_SAMPLES) return null
        val top = stats.amounts.maxByOrNull { it.value } ?: return null
        if (top.value < AMOUNT_MIN_SAMPLES) return null
        if (top.value.toDouble() / stats.amountCount < AMOUNT_MIN_SHARE) return null
        return Suggestion(top.key, SuggestionReason(kind, top.value, stats.amountCount))
    }

    private fun textIsBlank(merchant: String, note: String): Boolean =
        merchant.isBlank() && SmartFillText.tokenize(note).isEmpty()

    private fun amountSuggest(
        baseAmount: Double?,
        pick: (KeyStats) -> Map<Int, Tally>,
        isValid: (Int) -> Boolean
    ): Suggestion<Int>? {
        if (baseAmount == null || baseAmount <= 0.0) return null
        val stats = exactAmountStats[roundMoney(baseAmount)] ?: return null
        val top = pickTop(pick(stats), isValid, AMOUNT_ONLY_MIN_SHARE) ?: return null
        if (top.total < AMOUNT_ONLY_MIN_SAMPLES) return null
        return Suggestion(top.key, SuggestionReason(SuggestionKind.AMOUNT_HISTORY, top.count, top.total))
    }

    private fun nbSuggest(
        nb: NaiveBayes<Int>,
        merchant: String,
        note: String,
        baseAmount: Double?,
        isValid: (Int) -> Boolean
    ): Suggestion<Int>? {
        val textTokens = SmartFillText.tokenize("$merchant $note").distinct()
        if (textTokens.isEmpty()) return null
        val ranked = nb.rank(textTokens, buckets.tokenFor(baseAmount), isValid)
        val top = ranked.firstOrNull() ?: return null
        if (top.probability < NB_MIN_CONFIDENCE) return null
        if (nb.docCount(top.label) < NB_MIN_CLASS_DOCS) return null
        return Suggestion(top.label, SuggestionReason(SuggestionKind.TEXT_MATCH, 0, 0, top.evidenceToken))
    }

    companion object {
        const val MERCHANT_MIN_SHARE = 0.5
        const val NB_MIN_CONFIDENCE = 0.65
        const val NB_MIN_CLASS_DOCS = 2
        const val AMOUNT_MIN_SAMPLES = 2
        const val AMOUNT_MIN_SHARE = 0.5
        const val AMOUNT_ONLY_MIN_SAMPLES = 3
        const val AMOUNT_ONLY_MIN_SHARE = 0.7

        val EMPTY: SmartFillModel = build(emptyList())

        fun build(samples: List<SmartFillSample>): SmartFillModel {
            val buckets = AmountBuckets.fromAmounts(samples.map { it.baseAmount })
            val catNb = NaiveBayes<Int>()
            val accNb = NaiveBayes<Int>()
            val merchants = HashMap<String, KeyStats>()
            val notes = HashMap<String, KeyStats>()
            val exactAmounts = HashMap<Double, KeyStats>()

            for (s in samples) {
                val amountKey = if (s.baseAmount > 0.0) roundMoney(s.baseAmount) else null

                if (amountKey != null) {
                    exactAmounts.getOrPut(amountKey) { KeyStats() }.add(s.categoryId, s.accountId, null, s.orderKey)
                }

                val mKey = merchantKey(s.merchant.orEmpty())
                if (mKey.isNotEmpty()) {
                    merchants.getOrPut(mKey) { KeyStats() }.add(s.categoryId, s.accountId, amountKey, s.orderKey)
                }
                val nKey = SmartFillText.normalizedKey(s.note.orEmpty())
                if (nKey.isNotEmpty()) {
                    notes.getOrPut(nKey) { KeyStats() }.add(null, s.accountId, amountKey, s.orderKey)
                }

                val tokens = SmartFillText.tokenize("${s.note.orEmpty()} ${s.merchant.orEmpty()}")
                if (tokens.isEmpty()) continue
                val withAmount = buckets.tokenFor(s.baseAmount)?.let { tokens + it } ?: tokens
                s.categoryId?.let { catNb.train(withAmount, it) }
                accNb.train(withAmount, s.accountId)
            }
            return SmartFillModel(catNb, accNb, buckets, merchants, notes, exactAmounts)
        }

        internal fun merchantKey(name: String): String =
            name.trim().lowercase().replace(Regex("\\s+"), " ")

        internal fun roundMoney(a: Double): Double = (a * 100.0).roundToLong() / 100.0

        private class Pick<K>(val key: K, val count: Int, val total: Int)

        private fun <K : Any> pickTop(
            tallies: Map<K, Tally>,
            isValid: (K) -> Boolean,
            minShare: Double
        ): Pick<K>? {
            var total = 0
            var best: Map.Entry<K, Tally>? = null
            for (e in tallies) {
                if (!isValid(e.key)) continue
                total += e.value.count
                val b = best
                if (b == null ||
                    e.value.count > b.value.count ||
                    (e.value.count == b.value.count && e.value.last > b.value.last)
                ) best = e
            }
            val b = best ?: return null
            return if (b.value.count.toDouble() / total >= minShare) Pick(b.key, b.value.count, total) else null
        }
    }
}

internal class Tally(var count: Int = 0, var last: String = "")

internal class KeyStats {
    val categories = HashMap<Int, Tally>()
    val accounts = HashMap<Int, Tally>()
    val amounts = HashMap<Double, Int>()
    var amountCount = 0

    fun add(categoryId: Int?, accountId: Int, amountKey: Double?, orderKey: String) {
        categoryId?.let { bump(categories, it, orderKey) }
        bump(accounts, accountId, orderKey)
        if (amountKey != null) {
            amounts[amountKey] = (amounts[amountKey] ?: 0) + 1
            amountCount++
        }
    }

    private fun bump(map: HashMap<Int, Tally>, id: Int, orderKey: String) {
        val t = map.getOrPut(id) { Tally() }
        t.count++
        if (orderKey > t.last) t.last = orderKey
    }
}

internal class AmountBuckets(private val cuts: DoubleArray) {
    fun tokenFor(amount: Double?): String? {
        if (amount == null || amount <= 0.0 || cuts.isEmpty()) return null
        var i = 0
        while (i < cuts.size && amount >= cuts[i]) i++
        return "amt_$i"
    }

    companion object {
        private const val MIN_SAMPLES = 20

        fun fromAmounts(amounts: List<Double>): AmountBuckets {
            val sorted = amounts.filter { it > 0.0 }.sorted()
            if (sorted.size < MIN_SAMPLES) return AmountBuckets(DoubleArray(0))
            val cuts = DoubleArray(4) { i -> sorted[(sorted.size * (i + 1)) / 5] }
            return AmountBuckets(cuts)
        }
    }
}

internal object SmartFillText {
    private val splitter = Regex("[^a-z0-9]+")
    private val stopwords = setOf(
        "the", "an", "and", "or", "of", "to", "for", "from", "in", "on", "at", "by", "with", "via",
        "upi", "txn", "ref", "neft", "imps", "rtgs", "pos", "no"
    )

    fun tokenize(text: String): List<String> =
        text.lowercase().split(splitter).filter { isUseful(it) }

    fun normalizedKey(text: String): String = tokenize(text).joinToString(" ")

    private fun isUseful(t: String): Boolean {
        if (t.length < 2) return false
        if (t in stopwords) return false
        if (t.all { it.isDigit() }) return false
        if (t.length > 5 && t.count { it.isDigit() } >= 3) return false
        return true
    }
}

internal class Ranked<K>(val label: K, val probability: Double, val evidenceToken: String?)

internal class NaiveBayes<K : Any> {
    private companion object { const val ALPHA = 0.1 }

    private val classDocs = HashMap<K, Int>()
    private val classWords = HashMap<K, HashMap<String, Int>>()
    private val classTotal = HashMap<K, Int>()
    private val vocab = HashSet<String>()
    private var docs = 0

    fun train(tokens: List<String>, label: K) {
        if (tokens.isEmpty()) return
        docs++
        classDocs[label] = (classDocs[label] ?: 0) + 1
        val words = classWords.getOrPut(label) { HashMap() }
        for (t in tokens) {
            words[t] = (words[t] ?: 0) + 1
            vocab.add(t)
        }
        classTotal[label] = (classTotal[label] ?: 0) + tokens.size
    }

    fun docCount(label: K): Int = classDocs[label] ?: 0

    fun rank(textTokens: List<String>, extraToken: String?, isCandidate: (K) -> Boolean): List<Ranked<K>> {
        val known = textTokens.filter { it in vocab }
        if (known.isEmpty() || docs == 0) return emptyList()
        val query = known.toMutableList()
        if (extraToken != null && extraToken in vocab) query.add(extraToken)

        val v = vocab.size.toDouble()
        val scored = ArrayList<Pair<K, Double>>()
        for ((label, n) in classDocs) {
            if (!isCandidate(label)) continue
            val words = classWords[label] ?: continue
            val total = (classTotal[label] ?: 0).toDouble()
            var logP = ln(n.toDouble() / docs)
            for (t in query) logP += ln(((words[t] ?: 0) + ALPHA) / (total + ALPHA * v))
            scored.add(label to logP)
        }
        if (scored.isEmpty()) return emptyList()
        val max = scored.maxOf { it.second }
        val exps = scored.map { it.first to exp(it.second - max) }
        val sum = exps.sumOf { it.second }
        return exps.map { (label, e) ->
            val words = classWords[label]
            val evidence = known.maxByOrNull { words?.get(it) ?: 0 }
            Ranked(label, e / sum, evidence)
        }.sortedByDescending { it.probability }
    }
}
