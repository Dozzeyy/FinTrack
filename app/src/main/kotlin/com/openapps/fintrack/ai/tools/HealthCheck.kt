/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.tools

import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

internal class HealthCheck(
    private val data: FinanceDataSource,
    private val catalog: FinanceCatalog,
    private val money: MoneyFormat
) {
    private val today = catalog.today

    enum class Status(val label: String, val points: Int) { GOOD("GOOD", 2), WATCH("WATCH", 1), CONCERN("CONCERN", 0), NA("N/A", -1) }

    data class Check(val name: String, val status: Status, val value: String, val detail: String, val suggestion: String? = null)

    private companion object {
        const val AMT = "COALESCE(l.amountBaseMinorUnits, l.amountMinorUnits, CAST(ROUND(COALESCE(l.amountBase, l.amount, 0.0) * 100) AS INTEGER))"
        const val KIND = "CASE WHEN l.toAccountId IS NOT NULL THEN 'transfer' " +
            "WHEN LOWER(COALESCE(c.type, '')) = 'income' THEN 'income' " +
            "WHEN c.id IS NULL AND (h.transactionNumber LIKE 'INC%' OR h.transactionNumber LIKE 'MINC%') THEN 'income' " +
            "ELSE 'expense' END"
        const val FROM = "FROM transaction_lines l JOIN transaction_headers h ON h.id = l.headerId LEFT JOIN categories c ON c.id = l.categoryId"
        const val LIVE = "COALESCE(h.isDeleted, 0) = 0 AND COALESCE(l.reconciliationStatus, 'PENDING') != 'VOID'"
        const val WINDOW = 6
    }

    private fun pct(v: Double) = String.format(Locale.US, "%.0f%%", v * 100)
    private fun Map<String, Any?>.l(k: String): Long = (this[k] as? Number)?.toLong() ?: 0L
    private fun Map<String, Any?>.s(k: String): String? = this[k]?.toString()
    private fun monthName(ym: YearMonth) = "${ym.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} ${ym.year}"

    suspend fun run(call: ToolCall): ToolResult {
        val end = YearMonth.from(today).minusMonths(1)
        val start = end.minusMonths((WINDOW - 1).toLong())
        val from = start.atDay(1).toString()
        val to = end.atEndOfMonth().toString()

        val monthly = data.query(
            "SELECT SUBSTR(h.date, 1, 7) AS m, $KIND AS kind, SUM($AMT) AS s $FROM " +
                "WHERE $LIVE AND SUBSTR(h.date, 1, 10) BETWEEN ? AND ? GROUP BY m, kind", listOf(from, to)
        )
        val months = monthly.mapNotNull { it.s("m") }.distinct().sorted()
        val incomeBy = monthly.filter { it.s("kind") == "income" }.associate { it.s("m")!! to it.l("s") }
        val expenseBy = monthly.filter { it.s("kind") == "expense" }.associate { it.s("m")!! to it.l("s") }
        val n = months.size
        if (n == 0) {
            return ToolResult(call, "Financial health",
                "Not enough data for a health check: no income or expenses were recorded in the last $WINDOW complete months (${monthName(start)} – ${monthName(end)}).")
        }
        val totalInc = incomeBy.values.sum()
        val totalExp = expenseBy.values.sum()
        val avgInc = totalInc / n
        val avgExp = totalExp / n
        val checks = ArrayList<Check>()

        if (totalInc > 0) {
            val sr = (totalInc - totalExp).toDouble() / totalInc
            val recent = months.takeLast(3); val earlier = months.dropLast(3)
            fun rate(ms: List<String>): Double? {
                val i = ms.sumOf { incomeBy[it] ?: 0 }; val e = ms.sumOf { expenseBy[it] ?: 0 }
                return if (i > 0) (i - e).toDouble() / i else null
            }
            val r1 = rate(recent); val r0 = if (earlier.isNotEmpty()) rate(earlier) else null
            val trend = if (r1 != null && r0 != null) " Last 3 months ${pct(r1)} vs ${pct(r0)} in the 3 before (${if (r1 >= r0) "improving" else "falling"})." else ""
            val st = when { sr >= 0.20 -> Status.GOOD; sr >= 0.10 -> Status.WATCH; else -> Status.CONCERN }
            checks += Check("Savings rate", st, pct(sr),
                "${pct(sr)} of income saved over $n month${if (n > 1) "s" else ""} (average income ${money.minor(avgInc)}, average expenses ${money.minor(avgExp)} per month).$trend Common guideline: save at least 20% of income.",
                if (st != Status.GOOD) "Raising savings to 20% means about ${money.minor(((0.20 * avgInc) - (avgInc - avgExp)).roundToLong().coerceAtLeast(0))} more saved per month." else null)
        } else {
            checks += Check("Savings rate", Status.NA, "-", "No income was recorded in the window, so the savings rate can't be computed.")
        }

        val balances = data.accountBalances(today)
        val flags = data.query(
            "SELECT id, type, isEmergencyFund, maturityDate, creditLimitMinorUnits, creditLimit FROM accounts WHERE COALESCE(isDeleted, 0) = 0", emptyList()
        ).associateBy { (it["id"] as Number).toInt() }
        val efIds = flags.filter { (it.value["isEmergencyFund"] as? Number)?.toInt() == 1 }.keys
        val (liquid, liquidLabel) = if (efIds.isNotEmpty()) {
            balances.filter { it.id in efIds }.sumOf { it.balanceMinor.coerceAtLeast(0) } to "accounts marked as emergency fund"
        } else {
            balances.filter { b ->
                val f = flags[b.id]
                b.balanceMinor > 0 && f?.s("type")?.lowercase() != "liability" && f?.get("maturityDate") == null &&
                    ((f?.get("creditLimitMinorUnits") as? Number)?.toLong() ?: 0L) == 0L && ((f?.get("creditLimit") as? Number)?.toDouble() ?: 0.0) == 0.0
            }.sumOf { it.balanceMinor } to "all positive non-deposit asset accounts (approximate; mark your emergency-fund accounts in Accounts for accuracy)"
        }
        if (avgExp > 0) {
            val m = liquid.toDouble() / avgExp
            val st = when { m >= 6 -> Status.GOOD; m >= 3 -> Status.WATCH; else -> Status.CONCERN }
            checks += Check("Emergency fund", st, String.format(Locale.US, "%.1f months", m),
                "${money.minor(liquid)} in $liquidLabel covers ${String.format(Locale.US, "%.1f", m)} months of average expenses. Common guideline: 3–6 months.",
                if (m < 3) "Reaching 3 months needs about ${money.minor((3 * avgExp - liquid).coerceAtLeast(0))} more." else null)
        }

        val loans = data.loans(false).filter { !it.isLending && !it.closed }
        val emi = loans.sumOf { it.installment }
        val owedLoans = loans.sumOf { it.outstanding }
        if (loans.isEmpty()) {
            checks += Check("Loan repayments", Status.GOOD, "none", "No active borrowed loans.")
        } else if (avgInc > 0) {
            val dti = emi * 100.0 * 100.0 / avgInc
            val st = when { dti < 20 -> Status.GOOD; dti <= 40 -> Status.WATCH; else -> Status.CONCERN }
            checks += Check("Loan repayments", st, String.format(Locale.US, "%.0f%% of income", dti),
                "Loan instalments total ${money.major(emi)} against average monthly income of ${money.minor(avgInc)} (${String.format(Locale.US, "%.0f", dti)}%); ${loans.size} active loans with ${money.major(owedLoans)} outstanding. Common guideline: keep repayments under 30–40% of income.",
                if (st == Status.CONCERN) "Prioritise prepaying the highest-interest loan: " + loans.maxBy { it.ratePct }.let { "${it.name} at ${String.format(Locale.US, "%.1f", it.ratePct)}%." } else null)
        }

        val cards = balances.filter { (it.creditLimitMinor ?: 0) > 0 }
        if (cards.isNotEmpty()) {
            val owed = cards.sumOf { (-it.balanceMinor).coerceAtLeast(0) }
            val limit = cards.sumOf { it.creditLimitMinor ?: 0 }
            val u = owed.toDouble() / limit
            val st = when { u < 0.30 -> Status.GOOD; u <= 0.50 -> Status.WATCH; else -> Status.CONCERN }
            val worst = cards.maxByOrNull { (-it.balanceMinor).toDouble() / (it.creditLimitMinor ?: 1) }
            checks += Check("Credit card use", st, pct(u),
                "${money.minor(owed)} owed on cards with ${money.minor(limit)} total limit (${pct(u)} used). Common guideline: stay under 30%." +
                    (worst?.let { " Highest: ${it.name} at ${pct((-it.balanceMinor).coerceAtLeast(0).toDouble() / (it.creditLimitMinor ?: 1))}." } ?: ""))
        }

        val budgets = data.budgets(today).filter { !it.higherIsBetter }
        if (budgets.isNotEmpty()) {
            val over = budgets.filter { it.actual > it.budget + it.rollover }
            val st = when { over.isEmpty() -> Status.GOOD; over.size * 4 <= budgets.size -> Status.WATCH; else -> Status.CONCERN }
            checks += Check("Budgets", st, "${over.size} of ${budgets.size} over",
                if (over.isEmpty()) "All ${budgets.size} budgets are within limits this period."
                else "Over budget this period: " + over.joinToString("; ") { "${it.name} by ${money.major(it.actual - it.budget - it.rollover)}" } + ".")
        }

        val recurring = data.recurring()
        if (recurring.isNotEmpty()) {
            val monthlyCost = recurring.sumOf { r -> (r.amount ?: 0.0) / monthsPer(r.frequency) }
            if (monthlyCost > 0 && avgInc > 0) {
                val share = monthlyCost * 100.0 * 100.0 / avgInc
                val st = when { share < 10 -> Status.GOOD; share <= 20 -> Status.WATCH; else -> Status.CONCERN }
                val top = recurring.filter { it.amount != null }.sortedByDescending { it.amount!! / monthsPer(it.frequency) }.take(3)
                checks += Check("Subscriptions", st, String.format(Locale.US, "%.0f%% of income", share),
                    "${recurring.size} recurring payments cost about ${money.major(monthlyCost)} per month (${String.format(Locale.US, "%.0f", share)}% of income). Largest: " +
                        top.joinToString("; ") { "${it.name} ${money.major(it.amount!!)} ${it.frequency}" } + ".",
                    if (st != Status.GOOD) "Review the recurring list for services you no longer use." else null)
            }
        }

        val before = data.accountBalances(start.atDay(1).minusDays(1))
        val nowNw = balances.sumOf { it.balanceMinor }
        val thenNw = before.sumOf { it.balanceMinor }
        val change = nowNw - thenNw
        val rel = if (thenNw != 0L) change.toDouble() / abs(thenNw) else null
        val nwSt = when { change > 0 -> Status.GOOD; rel != null && rel > -0.02 -> Status.WATCH; else -> Status.CONCERN }
        checks += Check("Net worth trend", nwSt, (if (change >= 0) "+" else "-") + money.minor(abs(change)),
            "Net worth ${money.minor(nowNw)} today vs ${money.minor(thenNw)} on ${PeriodResolver.fmt(start.atDay(1).minusDays(1))} (${if (change >= 0) "up" else "down"} ${money.minor(abs(change))}${rel?.let { ", ${pct(abs(it))}" }.orEmpty()}).")

        val cats = data.query(
            "SELECT COALESCE(c.name, '(uncategorised)') AS k, SUBSTR(h.date, 1, 7) AS m, SUM($AMT) AS s $FROM " +
                "WHERE $LIVE AND ($KIND) = 'expense' AND SUBSTR(h.date, 1, 10) BETWEEN ? AND ? GROUP BY k, m", listOf(from, to)
        )
        val lastM = end.toString()
        val prevMonths = months.filter { it != lastM }
        val byCat = cats.groupBy { it.s("k") ?: "?" }
        val spikes = byCat.mapNotNull { (k, rows) ->
            val last = rows.firstOrNull { it.s("m") == lastM }?.l("s") ?: 0L
            if (prevMonths.isEmpty()) return@mapNotNull null
            val avgPrev = rows.filter { it.s("m") != lastM }.sumOf { it.l("s") } / prevMonths.size
            if (last > avgPrev * 1.3 && last - avgPrev > avgExp * 0.02 && last - avgPrev > 0) Triple(k, last, avgPrev) else null
        }.sortedByDescending { it.second - it.third }.take(3)
        val topCats = byCat.map { (k, rows) -> k to rows.sumOf { it.l("s") } }.sortedByDescending { it.second }.take(4)

        val scored = checks.filter { it.status != Status.NA }
        val score = if (scored.isEmpty()) null else (scored.sumOf { it.status.points } * 100.0 / (scored.size * 2)).roundToLong()

        val facts = buildString {
            appendLine("FINANCIAL HEALTH CHECK, based on ${monthName(YearMonth.parse(months.first()))} – ${monthName(end)} ($n complete months with data) and balances today.")
            score?.let { appendLine("Overall score: $it/100 (from ${scored.size} checks; GOOD = 2, WATCH = 1, CONCERN = 0 points).") }
            checks.forEach { c ->
                appendLine("- ${c.name}: ${c.status.label}. ${c.detail}")
            }
            if (topCats.isNotEmpty() && totalExp > 0) {
                appendLine("Where money goes ($n months): " + topCats.joinToString("; ") { "${it.first} ${money.minor(it.second / n)}/month (${pct(it.second.toDouble() / totalExp)})" } + ".")
            }
            if (spikes.isNotEmpty()) {
                appendLine("Spending spikes in ${monthName(end)} vs the months before: " +
                    spikes.joinToString("; ") { "${it.first} ${money.minor(it.second)} vs usual ${money.minor(it.third)}" } + ".")
            }
            val suggestions = checks.mapNotNull { it.suggestion }
            if (suggestions.isNotEmpty()) {
                appendLine("Computed pointers (rule-of-thumb, not personal advice):")
                suggestions.forEach { appendLine("- $it") }
            }
            appendLine("When answering: start with the overall picture, then the CONCERN items, then WATCH items, with one practical step each. Mention that the thresholds are general guidelines.")
        }.trim()

        val table = ResultTable(listOf("Check", "Status", "Value"),
            listOfNotNull(score?.let { listOf("Overall", "$it/100", "") }) + checks.map { listOf(it.name, it.status.label, it.value) })
        return ToolResult(call, "Financial health", facts, table)
    }

    private fun monthsPer(freq: String): Double {
        val f = freq.lowercase()
        val num = Regex("(\\d+)").find(f)?.value?.toDoubleOrNull() ?: 1.0
        return when {
            "day" in f -> num / 30.4375
            "week" in f -> num * 7 / 30.4375
            "year" in f || "annual" in f -> num * 12
            else -> num.coerceAtLeast(1.0)
        }
    }
}
