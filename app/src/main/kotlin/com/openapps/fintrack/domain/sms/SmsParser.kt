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

package com.openapps.fintrack.domain.sms

import java.time.LocalDate
import java.time.LocalTime

data class ParsedSmsTransaction(
    val amount: Double,
    val date: LocalDate,
    val time: LocalTime,
    val merchantName: String? = null,
    val accountLastFour: String? = null,
    val type: String = "expense"
)

interface SmsParser {
    fun parse(body: String, sender: String, currencies: List<String>): ParsedSmsTransaction?
}

class GenericRegexParser : SmsParser {
    override fun parse(body: String, sender: String, currencies: List<String>): ParsedSmsTransaction? {
        val amount = extractAmount(body, currencies) ?: return null
        val type = detectType(body)

        val merchant = extractMerchant(body)
        val acc = extractAccount(body)

        return ParsedSmsTransaction(
            amount = amount,
            date = LocalDate.now(),
            time = LocalTime.now(),
            merchantName = merchant,
            accountLastFour = acc,
            type = type
        )
    }

    private val debitWords = Regex("""(?i)\b(?:debited|spent|paid|sent|withdrawn|withdrawal|purchased?|deducted|charged|transferred|debit(?!\s*card))\b""")
    private val creditWords = Regex("""(?i)\b(?:credited|received|refunds?|refunded|deposited|cashback|reversed|reversal)\b""")

    private fun detectType(body: String): String {
        val debitAt = debitWords.find(body)?.range?.first ?: -1
        val creditAt = creditWords.find(body)?.range?.first ?: -1
        return when {
            debitAt >= 0 && (creditAt < 0 || debitAt < creditAt) -> "expense"
            creditAt >= 0 -> "income"
            else -> "expense"
        }
    }

    private fun extractAmount(body: String, currencies: List<String>): Double? {
        for (curr in currencies) {
            if (curr.isBlank()) continue
            val pattern = """(?i)${Regex.escape(curr)}\.?\s*([\d,]+\.?\d*)""".toRegex()
            for (match in pattern.findAll(body)) {
                match.groupValues[1].replace(",", "").toDoubleOrNull()?.let { return it }
            }
        }
        val genericPattern = """(?i)(?:spent|debited|credited|paid|amt|amount|rs\.?|inr|usd|eur|gbp|[$₹€£])\s*([\d,]+\.?\d*)""".toRegex()
        for (match in genericPattern.findAll(body)) {
            match.groupValues[1].replace(",", "").toDoubleOrNull()?.let { return it }
        }
        return null
    }

    private val merchantEnd = """(?=\s+(?i:on|at|using|via|ref|upi|for|from|avl|with|has|is|was|and|by)\b|\s*\(|[.,;](?:\s|$)|\s*$)"""
    private val merchantPatterns = listOf(
        Regex("""(?i:\b(?:at|to|towards|from)\s+)([A-Z0-9][A-Za-z0-9&*@._' -]{1,29}?)$merchantEnd"""),
        Regex("""(?i:info[*:])\s*([A-Z0-9][A-Za-z0-9&*@._' -]{1,29}?)$merchantEnd""")
    )

    private fun extractMerchant(body: String): String? {
        for (p in merchantPatterns) {
            for (m in p.findAll(body)) {
                val name = m.groupValues[1].trim().removePrefix("VPA ").removePrefix("vpa ").trim()
                if (name.length in 3..30) return name
            }
        }
        return null
    }

    private val accountPatterns = listOf(
        Regex("""(?i)(?<![A-Za-z])(?:acct?|a/c|account|card|vpa)\b\.?\s*(?:no\.?|number|ending(?:\s+(?:in|with))?)?\s*[:#]?\s*[X*x.]*\s*(\d{3,})"""),
        Regex("""(?i)ending\s+(?:in|with)\s*[X*x.]*\s*(\d{3,})""")
    )

    private fun extractAccount(body: String): String? {
        for (p in accountPatterns) {
            val m = p.find(body)
            if (m != null) return m.groupValues[1]
        }
        return null
    }
}
