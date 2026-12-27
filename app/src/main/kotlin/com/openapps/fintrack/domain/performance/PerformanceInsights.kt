/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.domain.performance

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

enum class PerfKind { INCOME, EXPENSE, EMI, INVEST }

data class PerfLine(
    val date: LocalDate,
    val kind: PerfKind,
    val amount: Double,
    val category: String? = null,
    val committed: Boolean = false,
    val discretionary: Boolean = false,
    val scheduled: Boolean = false
)

data class PeriodStats(
    val start: LocalDate,
    val end: LocalDate,
    val income: Double,
    val expense: Double,
    val emi: Double,
    val invest: Double,
    val committed: Double,
    val discretionary: Double,
    val byCategory: Map<String, Double>
) {
    val days: Long get() = ChronoUnit.DAYS.between(start, end) + 1
    val outflow: Double get() = expense + emi
    val savings: Double get() = income - expense - emi
    val savingsRate: Double? get() = if (income > 0) savings / income * 100 else null
    val investRate: Double? get() = if (income > 0) invest / income * 100 else null
    val debtToIncome: Double? get() = if (income > 0) emi / income * 100 else null
    val committedShare: Double? get() = if (outflow > 0) committed / outflow * 100 else null
    val flexible: Double get() = (outflow - committed).coerceAtLeast(0.0)
    val hasData: Boolean get() = income > 0 || outflow > 0
}

enum class PerfUnit { PERCENT, MONTHS }

enum class PerfMetric(val key: String, val higherIsBetter: Boolean, val defaultTarget: Double, val unit: PerfUnit) {
    SAVINGS_RATE("savings_rate", true, 20.0, PerfUnit.PERCENT),
    EMERGENCY_MONTHS("emergency_months", true, 6.0, PerfUnit.MONTHS),
    DEBT_TO_INCOME("debt_to_income", false, 30.0, PerfUnit.PERCENT),
    COMMITTED_SHARE("committed_share", false, 50.0, PerfUnit.PERCENT),
    INVESTMENT_RATE("investment_rate", true, 15.0, PerfUnit.PERCENT)
}

enum class TargetStatus { MET, NEAR, MISSED, NO_DATA }

fun statusOf(metric: PerfMetric, value: Double?, target: Double): TargetStatus {
    if (value == null) return TargetStatus.NO_DATA
    return if (metric.higherIsBetter) when {
        value >= target -> TargetStatus.MET
        value >= target * 0.75 -> TargetStatus.NEAR
        else -> TargetStatus.MISSED
    } else when {
        value <= target -> TargetStatus.MET
        value <= target * 1.25 -> TargetStatus.NEAR
        else -> TargetStatus.MISSED
    }
}

data class ScoreItem(val metric: PerfMetric, val value: Double?, val previous: Double?, val target: Double) {
    val status: TargetStatus get() = statusOf(metric, value, target)
    val change: Double? get() = if (value != null && previous != null) value - previous else null
    val improved: Boolean? get() = change?.let { if (abs(it) < 0.05) null else (it > 0) == metric.higherIsBetter }
}

data class HealthPart(val key: String, val points: Double, val max: Double) { val ratio: Double get() = if (max > 0) points / max else 0.0 }
data class HealthScore(val score: Int, val parts: List<HealthPart>) {
    val weakest: HealthPart? get() = parts.filter { it.ratio < 0.999 }.minByOrNull { it.ratio }
}

data class CompareRow(val key: String, val current: Double?, val other: Double?, val isPercent: Boolean, val higherIsBetter: Boolean) {
    val change: Double? get() = if (current != null && other != null) current - other else null
    val changePct: Double? get() = if (!isPercent && current != null && other != null && other != 0.0) (current - other) / abs(other) * 100 else null
}

data class MonthResult(val month: YearMonth, val stats: PeriodStats, val topCategory: String?, val topCategoryAmount: Double)

sealed class SummaryDriver {
    data class Category(val name: String, val change: Double) : SummaryDriver()
    data class Income(val change: Double) : SummaryDriver()
}
data class PerfSummary(val savingsNow: Double, val savingsBefore: Double, val rateNow: Double?, val rateBefore: Double?, val driver: SummaryDriver?) {
    val better: Boolean get() = savingsNow >= savingsBefore
}

data class YearProjection(
    val year: Int,
    val ytdIncome: Double, val ytdExpense: Double, val ytdSavings: Double, val ytdInvest: Double,
    val income: Double, val expense: Double, val savings: Double, val invest: Double,
    val netWorthNow: Double?, val netWorthEnd: Double?
) { val savingsRate: Double? get() = if (income > 0) savings / income * 100 else null }

object PerformanceInsights {

    fun stats(lines: List<PerfLine>, start: LocalDate, end: LocalDate): PeriodStats {
        var inc = 0.0; var exp = 0.0; var emi = 0.0; var inv = 0.0; var com = 0.0; var dis = 0.0
        val cats = HashMap<String, Double>()
        for (l in lines) {
            if (l.date.isBefore(start) || l.date.isAfter(end)) continue
            when (l.kind) {
                PerfKind.INCOME -> inc += l.amount
                PerfKind.EXPENSE -> {
                    exp += l.amount
                    if (l.committed) com += l.amount
                    if (l.discretionary) dis += l.amount
                    l.category?.let { cats[it] = (cats[it] ?: 0.0) + l.amount }
                }
                PerfKind.EMI -> { emi += l.amount; com += l.amount }
                PerfKind.INVEST -> inv += l.amount
            }
        }
        return PeriodStats(start, end, inc, exp, emi, inv, com, dis, cats)
    }

    fun previousPeriod(start: LocalDate, end: LocalDate): Pair<LocalDate, LocalDate> {
        val wholeMonthsStart = start.dayOfMonth == 1
        if (wholeMonthsStart) {
            val months = ChronoUnit.MONTHS.between(YearMonth.from(start), YearMonth.from(end)) + 1
            val ps = start.minusMonths(months)
            return ps to start.minusDays(1)
        }
        val len = ChronoUnit.DAYS.between(start, end) + 1
        return start.minusDays(len) to start.minusDays(1)
    }

    fun samePeriodLastYear(start: LocalDate, end: LocalDate): Pair<LocalDate, LocalDate> = start.minusYears(1) to end.minusYears(1)

    fun essentialMonthly(lines: List<PerfLine>, today: LocalDate, months: Int = 6): Double {
        val end = YearMonth.from(today).minusMonths(1)
        val start = end.minusMonths((months - 1).toLong())
        val firstData = lines.minOfOrNull { it.date } ?: return 0.0
        val from = maxOf(start, YearMonth.from(firstData))
        if (from.isAfter(end)) return 0.0
        val n = ChronoUnit.MONTHS.between(from, end) + 1
        val total = lines.filter {
            val ym = YearMonth.from(it.date)
            !ym.isBefore(from) && !ym.isAfter(end) && ((it.kind == PerfKind.EXPENSE && !it.discretionary) || it.kind == PerfKind.EMI)
        }.sumOf { it.amount }
        return total / n
    }

    fun monthlyOutflow(lines: List<PerfLine>, today: LocalDate, months: Int = 6): Double {
        val end = YearMonth.from(today).minusMonths(1)
        val firstData = lines.minOfOrNull { it.date } ?: return 0.0
        val from = maxOf(end.minusMonths((months - 1).toLong()), YearMonth.from(firstData))
        if (from.isAfter(end)) return 0.0
        val n = ChronoUnit.MONTHS.between(from, end) + 1
        return lines.filter {
            val ym = YearMonth.from(it.date)
            !ym.isBefore(from) && !ym.isAfter(end) && (it.kind == PerfKind.EXPENSE || it.kind == PerfKind.EMI)
        }.sumOf { it.amount } / n
    }

    fun emergencyMonths(liquid: Double?, essentialMonthly: Double): Double? =
        if (liquid == null || essentialMonthly <= 0) null else (liquid / essentialMonthly).coerceAtLeast(0.0)

    fun scorecard(now: PeriodStats, before: PeriodStats, efNow: Double?, efBefore: Double?, targets: Map<PerfMetric, Double>): List<ScoreItem> =
        PerfMetric.entries.map { m ->
            val t = targets[m] ?: m.defaultTarget
            when (m) {
                PerfMetric.SAVINGS_RATE -> ScoreItem(m, now.savingsRate, before.savingsRate, t)
                PerfMetric.EMERGENCY_MONTHS -> ScoreItem(m, efNow, efBefore, t)
                PerfMetric.DEBT_TO_INCOME -> ScoreItem(m, now.debtToIncome, before.debtToIncome, t)
                PerfMetric.COMMITTED_SHARE -> ScoreItem(m, now.committedShare, before.committedShare, t)
                PerfMetric.INVESTMENT_RATE -> ScoreItem(m, now.investRate, before.investRate, t)
            }
        }

    fun healthScore(now: PeriodStats, efMonths: Double?, budgetMetShare: Double?, targets: Map<PerfMetric, Double>): HealthScore? {
        fun t(m: PerfMetric) = targets[m] ?: m.defaultTarget
        fun lin(v: Double, zeroAt: Double, fullAt: Double): Double {
            if (fullAt == zeroAt) return if (v >= fullAt) 1.0 else 0.0
            return ((v - zeroAt) / (fullAt - zeroAt)).coerceIn(0.0, 1.0)
        }
        val parts = ArrayList<HealthPart>()
        now.savingsRate?.let { parts.add(HealthPart("savings", 20 * lin(it, 0.0, t(PerfMetric.SAVINGS_RATE)), 20.0)) }
        efMonths?.let { parts.add(HealthPart("emergency", 20 * lin(it, 0.0, t(PerfMetric.EMERGENCY_MONTHS)), 20.0)) }
        now.debtToIncome?.let { val tg = t(PerfMetric.DEBT_TO_INCOME); parts.add(HealthPart("debt", 20 * lin(it, tg * 2, tg / 2), 20.0)) }
        now.committedShare?.let { val tg = t(PerfMetric.COMMITTED_SHARE); parts.add(HealthPart("committed", 20 * lin(it, maxOf(90.0, tg + 10), tg), 20.0)) }
        budgetMetShare?.let { parts.add(HealthPart("budgets", 20 * it.coerceIn(0.0, 1.0), 20.0)) }
        if (parts.size < 2) return null
        val score = (parts.sumOf { it.points } / parts.sumOf { it.max } * 100).toInt().coerceIn(0, 100)
        return HealthScore(score, parts)
    }

    fun compare(now: PeriodStats, other: PeriodStats): List<CompareRow> = listOf(
        CompareRow("income", now.income, other.income, false, true),
        CompareRow("expense", now.expense, other.expense, false, false),
        CompareRow("emi", now.emi, other.emi, false, false),
        CompareRow("savings", now.savings, other.savings, false, true),
        CompareRow("savings_rate", now.savingsRate, other.savingsRate, true, true),
        CompareRow("invest", now.invest, other.invest, false, true),
        CompareRow("committed_share", now.committedShare, other.committedShare, true, false)
    )

    fun months(lines: List<PerfLine>, today: LocalDate, months: Int = 12): List<MonthResult> {
        val last = YearMonth.from(today).minusMonths(1)
        return (0 until months).map { last.minusMonths(it.toLong()) }.mapNotNull { ym ->
            val s = stats(lines, ym.atDay(1), ym.atEndOfMonth())
            if (!s.hasData) return@mapNotNull null
            val top = s.byCategory.maxByOrNull { it.value }
            MonthResult(ym, s, top?.key, top?.value ?: 0.0)
        }
    }

    fun bestAndWorst(results: List<MonthResult>, n: Int = 3): Pair<List<MonthResult>, List<MonthResult>> {
        if (results.isEmpty()) return emptyList<MonthResult>() to emptyList()
        val ranked = results.sortedWith(compareByDescending<MonthResult> { it.stats.savingsRate ?: Double.NEGATIVE_INFINITY }.thenByDescending { it.stats.savings })
        val bestCount = minOf(n, (ranked.size + 1) / 2)
        val best = ranked.take(bestCount)
        val worst = ranked.drop(bestCount).takeLast(n).reversed()
        return best to worst
    }

    fun summary(now: PeriodStats, before: PeriodStats): PerfSummary? {
        if (!now.hasData || !before.hasData) return null
        val fNow = 30.0 / now.days; val fBefore = 30.0 / before.days
        val sNow = now.savings * fNow; val sBefore = before.savings * fBefore
        val better = sNow >= sBefore
        val incomeChange = now.income * fNow - before.income * fBefore
        val catChanges = (now.byCategory.keys + before.byCategory.keys).associateWith { (now.byCategory[it] ?: 0.0) * fNow - (before.byCategory[it] ?: 0.0) * fBefore }
        val helpful = if (better) catChanges.filter { it.value < 0 }.minByOrNull { it.value } else catChanges.filter { it.value > 0 }.maxByOrNull { it.value }
        val incomeHelps = if (better) incomeChange > 0 else incomeChange < 0
        val driver: SummaryDriver? = when {
            helpful != null && (!incomeHelps || abs(helpful.value) >= abs(incomeChange)) -> SummaryDriver.Category(helpful.key, helpful.value)
            incomeHelps && abs(incomeChange) > 0.0 -> SummaryDriver.Income(incomeChange)
            else -> null
        }
        return PerfSummary(sNow, sBefore, now.savingsRate, before.savingsRate, driver)
    }

    fun yearProjection(lines: List<PerfLine>, today: LocalDate, netWorthNow: Double?, futureScheduled: List<PerfLine> = emptyList()): YearProjection {
        val y = today.year
        val jan1 = LocalDate.of(y, 1, 1)
        val ytd = stats(lines, jan1, today)
        val regular = lines.filter { !it.scheduled }
        val ahead = stats(futureScheduled, today.plusDays(1), LocalDate.of(y, 12, 31))
        val completeMonths = today.monthValue - 1
        val daysInYear = today.lengthOfYear().toDouble()
        fun project(ytdValue: Double, kind: (PeriodStats) -> Double): Double {
            return if (completeMonths >= 1) {
                val done = stats(regular, jan1, YearMonth.of(y, completeMonths).atEndOfMonth())
                val monthly = kind(done) / completeMonths
                val thisMonthSoFar = kind(stats(regular, today.withDayOfMonth(1), today))
                val restOfThisMonth = (monthly - thisMonthSoFar).coerceAtLeast(0.0)
                ytdValue + restOfThisMonth + monthly * (12 - today.monthValue) + kind(ahead)
            } else ytdValue + kind(stats(regular, jan1, today)) / today.dayOfYear * (daysInYear - today.dayOfYear) + kind(ahead)
        }
        val inc = project(ytd.income) { it.income }
        val exp = project(ytd.expense) { it.expense }
        val emi = project(ytd.emi) { it.emi }
        val inv = project(ytd.invest) { it.invest }
        val nwEnd = netWorthNow?.let { it + (inc - ytd.income) - (exp - ytd.expense) }
        return YearProjection(y, ytd.income, ytd.expense, ytd.savings, ytd.invest, inc, exp, inc - exp - emi, inv, netWorthNow, nwEnd)
    }
}
