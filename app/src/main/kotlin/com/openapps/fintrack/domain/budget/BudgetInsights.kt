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

package com.openapps.fintrack.domain.budget

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

data class BudgetSpec(
    val id: Int,
    val name: String,
    val amount: Double,
    val duration: String,
    val categoryIds: Set<Int>,
    val accountIds: Set<Int>,
    val higherIsBetter: Boolean = false,
    val rolloverEnabled: Boolean = false
)

data class BudgetLine(
    val date: LocalDate,
    val categoryId: Int?,
    val accountId: Int,
    val categoryType: String?,
    val amount: Double,
    val entryKey: String? = null,
    val isScheduled: Boolean = false,
    val categoryName: String? = null
)

data class Period(val start: LocalDate, val end: LocalDate) {
    val days: Long get() = ChronoUnit.DAYS.between(start, end) + 1
}

data class BudgetPace(
    val period: Period,
    val limit: Double,
    val spent: Double,
    val left: Double,
    val daysLeft: Long,
    val safePerDay: Double,
    val expectedByNow: Double,
    val elapsedShare: Double,
    val aheadBy: Double
)

data class BudgetImpact(
    val budget: BudgetSpec,
    val period: Period,
    val limit: Double,
    val spentBefore: Double,
    val spentAfter: Double
) {
    val leftAfter: Double get() = limit - spentAfter
    val goesOver: Boolean get() = !budget.higherIsBetter && spentAfter > limit + 0.005
    val alreadyOver: Boolean get() = !budget.higherIsBetter && spentBefore > limit + 0.005
}

data class PeriodResult(
    val period: Period,
    val limit: Double,
    val carriedIn: Double,
    val spent: Double,
    val met: Boolean?
)

data class BudgetHistory(val budget: BudgetSpec, val periods: List<PeriodResult>) {
    val streak: Int get() = periods.filter { it.met != null }.sortedByDescending { it.period.start }.takeWhile { it.met == true }.size
    val metCount: Int get() = periods.count { it.met == true }
    val completedCount: Int get() = periods.count { it.met != null }
}

data class AmountSuggestion(
    val typical: Double,
    val stretch: Double,
    val lowest: Double,
    val periodsUsed: Int
)

data class CategorySuggestion(
    val categoryId: Int,
    val categoryName: String,
    val suggestion: AmountSuggestion
)

data class PlanItem(val name: String, val monthly: Double)

data class IncomePlan(
    val month: YearMonth,
    val income: List<PlanItem>,
    val fixed: List<PlanItem>,
    val budgets: List<PlanItem>
) {
    val totalIncome: Double get() = income.sumOf { it.monthly }
    val totalFixed: Double get() = fixed.sumOf { it.monthly }
    val totalBudgets: Double get() = budgets.sumOf { it.monthly }
    val unassigned: Double get() = totalIncome - totalFixed - totalBudgets
}

object BudgetInsights {

    fun periodOf(date: LocalDate, duration: String): Period {
        if (duration.startsWith("CUSTOM:")) {
            val parts = duration.split(":")
            val n = parts.getOrNull(1)?.toLongOrNull()?.coerceAtLeast(1) ?: 1L
            return when (parts.getOrNull(2) ?: "month/s") {
                "day/s" -> Period(date.minusDays(n - 1), date)
                "week/s" -> { val end = date.with(DayOfWeek.SUNDAY); Period(end.minusWeeks(n - 1).with(DayOfWeek.MONDAY), end) }
                "month/s" -> Period(date.minusMonths(n - 1).with(TemporalAdjusters.firstDayOfMonth()), date.with(TemporalAdjusters.lastDayOfMonth()))
                "year/s" -> Period(date.minusYears(n - 1).with(TemporalAdjusters.firstDayOfYear()), date.with(TemporalAdjusters.lastDayOfYear()))
                else -> Period(date, date)
            }
        }
        return when (duration.uppercase()) {
            "DAILY" -> Period(date, date)
            "WEEKLY" -> Period(date.with(DayOfWeek.MONDAY), date.with(DayOfWeek.SUNDAY))
            "MONTHLY" -> Period(date.with(TemporalAdjusters.firstDayOfMonth()), date.with(TemporalAdjusters.lastDayOfMonth()))
            "YEARLY" -> Period(date.with(TemporalAdjusters.firstDayOfYear()), date.with(TemporalAdjusters.lastDayOfYear()))
            "HALF YEARLY" -> {
                val start = if (date.monthValue <= 6) date.withMonth(1).withDayOfMonth(1) else date.withMonth(7).withDayOfMonth(1)
                Period(start, start.plusMonths(5).with(TemporalAdjusters.lastDayOfMonth()))
            }
            else -> Period(date, date)
        }
    }

    fun previousPeriods(date: LocalDate, duration: String, count: Int): List<Period> {
        val out = ArrayList<Period>()
        var p = periodOf(date, duration)
        repeat(count) {
            val prev = if (duration.startsWith("CUSTOM:") && duration.endsWith(":day/s")) {
                Period(p.start.minusDays(p.days), p.start.minusDays(1))
            } else periodOf(p.start.minusDays(1), duration)
            out.add(prev)
            p = prev
        }
        return out
    }

    fun monthlyFactor(duration: String, month: YearMonth): Double {
        val days = month.lengthOfMonth().toDouble()
        if (duration.startsWith("CUSTOM:")) {
            val parts = duration.split(":")
            val n = parts.getOrNull(1)?.toDoubleOrNull()?.coerceAtLeast(1.0) ?: 1.0
            return when (parts.getOrNull(2)) {
                "day/s" -> days / n
                "week/s" -> days / (7.0 * n)
                "month/s" -> 1.0 / n
                "year/s" -> 1.0 / (12.0 * n)
                else -> 1.0
            }
        }
        return when (duration.uppercase()) {
            "DAILY" -> days
            "WEEKLY" -> days / 7.0
            "MONTHLY" -> 1.0
            "HALF YEARLY" -> 1.0 / 6.0
            "YEARLY" -> 1.0 / 12.0
            else -> 1.0
        }
    }

    fun counts(b: BudgetSpec, l: BudgetLine): Boolean =
        (l.categoryId != null && l.categoryId in b.categoryIds) || (l.accountId in b.accountIds && l.categoryId != null)

    fun contribution(b: BudgetSpec, l: BudgetLine): Double =
        if (l.categoryType == "expense" || (l.accountId in b.accountIds && l.categoryId != null)) l.amount else -l.amount

    fun spent(b: BudgetSpec, lines: List<BudgetLine>, p: Period, excludeEntry: String? = null): Double =
        lines.filter { !it.date.isBefore(p.start) && !it.date.isAfter(p.end) && counts(b, it) && (excludeEntry == null || it.entryKey != excludeEntry) }
            .sumOf { contribution(b, it) }

    fun carriedIn(b: BudgetSpec, lines: List<BudgetLine>, p: Period, excludeEntry: String? = null): Double {
        if (!b.rolloverEnabled || b.duration != "Monthly") return 0.0
        val prev = periodOf(p.start.minusDays(1), b.duration)
        return (b.amount - spent(b, lines, prev, excludeEntry)).coerceAtLeast(0.0)
    }

    fun impactOf(budgets: List<BudgetSpec>, lines: List<BudgetLine>, newLines: List<BudgetLine>, editingEntry: String? = null): List<BudgetImpact> {
        if (newLines.isEmpty()) return emptyList()
        return budgets.mapNotNull { b ->
            val mine = newLines.filter { counts(b, it) }
            if (mine.isEmpty()) return@mapNotNull null
            val p = periodOf(mine.first().date, b.duration)
            val inPeriod = mine.filter { !it.date.isBefore(p.start) && !it.date.isAfter(p.end) }
            if (inPeriod.isEmpty()) return@mapNotNull null
            val before = spent(b, lines, p, editingEntry)
            val after = before + inPeriod.sumOf { contribution(b, it) }
            BudgetImpact(b, p, b.amount + carriedIn(b, lines, p, editingEntry), before, after)
        }.sortedWith(compareByDescending<BudgetImpact> { it.goesOver }.thenBy { it.leftAfter })
    }

    fun pace(b: BudgetSpec, lines: List<BudgetLine>, today: LocalDate): BudgetPace {
        val p = periodOf(today, b.duration)
        val limit = b.amount + carriedIn(b, lines, p)
        val spentNow = spent(b, lines, p)
        return paceOf(limit, spentNow, p, today)
    }

    fun paceOf(limit: Double, spent: Double, p: Period, today: LocalDate): BudgetPace {
        val day = if (today.isBefore(p.start)) p.start else if (today.isAfter(p.end)) p.end else today
        val daysLeft = (ChronoUnit.DAYS.between(day, p.end) + 1).coerceAtLeast(1)
        val elapsedDays = ChronoUnit.DAYS.between(p.start, day) + 1
        val share = (elapsedDays.toDouble() / p.days).coerceIn(0.0, 1.0)
        val left = limit - spent
        val expected = limit * share
        return BudgetPace(p, limit, spent, left, daysLeft, (left / daysLeft).coerceAtLeast(0.0), expected, share, spent - expected)
    }

    fun history(b: BudgetSpec, lines: List<BudgetLine>, today: LocalDate, count: Int = 12): BudgetHistory {
        val current = periodOf(today, b.duration)
        val periods = listOf(current) + previousPeriods(today, b.duration, count - 1)
        val firstDate = lines.filter { counts(b, it) }.minOfOrNull { it.date }
        val results = periods
            .filter { firstDate == null || !it.end.isBefore(firstDate) }
            .map { p ->
                val carry = carriedIn(b, lines, p)
                val limit = b.amount + carry
                val s = spent(b, lines, p)
                val met = if (p == current && !today.isAfter(p.end)) null
                    else if (b.higherIsBetter) s >= limit - 0.005 else s <= limit + 0.005
                PeriodResult(p, limit, carry, s, met)
            }
        return BudgetHistory(b, results)
    }

    private fun lookback(duration: String): Int = when {
        duration.equals("Daily", true) || duration.endsWith(":day/s") -> 30
        duration.equals("Weekly", true) || duration.endsWith(":week/s") -> 12
        duration.equals("Yearly", true) || duration.endsWith(":year/s") -> 3
        duration.equals("Half Yearly", true) -> 4
        else -> 6
    }

    fun suggestAmount(categoryIds: Set<Int>, accountIds: Set<Int>, duration: String, lines: List<BudgetLine>, today: LocalDate): AmountSuggestion? {
        if (categoryIds.isEmpty() && accountIds.isEmpty()) return null
        val spec = BudgetSpec(0, "", 0.0, duration, categoryIds, accountIds)
        val relevant = lines.filter { counts(spec, it) }
        val first = relevant.minOfOrNull { it.date } ?: return null
        val periods = previousPeriods(today, duration, lookback(duration)).filter { !it.end.isBefore(first) }
        if (periods.size < 2) return null
        val totals = periods.map { p -> spent(spec, relevant, p).coerceAtLeast(0.0) }
        if (totals.count { it > 0.0 } < 2) return null
        val typical = median(totals)
        if (typical <= 0.0) return null
        return AmountSuggestion(niceRound(typical), niceRound(typical * 0.9), niceRound(totals.min()), totals.size)
    }

    fun suggestTopCategories(lines: List<BudgetLine>, budgets: List<BudgetSpec>, today: LocalDate, limit: Int = 6): List<CategorySuggestion> {
        val covered = budgets.flatMap { it.categoryIds }.toSet()
        val months = previousPeriods(today, "Monthly", 6)
        val from = months.last().start
        val to = months.first().end
        val expenses = lines.filter { it.categoryType == "expense" && it.categoryId != null && it.categoryId !in covered && !it.date.isBefore(from) && !it.date.isAfter(to) }
        return expenses.groupBy { it.categoryId!! }.mapNotNull { (cat, list) ->
            val total = list.sumOf { it.amount }
            if (total <= 0.0) return@mapNotNull null
            if (list.filter { it.isScheduled }.sumOf { it.amount } >= 0.8 * total) return@mapNotNull null
            val perMonth = months.map { m -> list.filter { !it.date.isBefore(m.start) && !it.date.isAfter(m.end) }.sumOf { it.amount } }
            if (perMonth.count { it > 0.0 } < 3) return@mapNotNull null
            val typical = median(perMonth)
            if (typical <= 0.0) return@mapNotNull null
            CategorySuggestion(cat, list.firstNotNullOfOrNull { it.categoryName } ?: "", AmountSuggestion(niceRound(typical), niceRound(typical * 0.9), niceRound(perMonth.min()), perMonth.size))
        }.sortedByDescending { it.suggestion.typical }.take(limit)
    }

    fun incomePlan(
        month: YearMonth,
        income: List<PlanItem>,
        fixedCosts: List<Pair<PlanItem, Int?>>,
        budgets: List<BudgetSpec>
    ): IncomePlan {
        val spendBudgets = budgets.filter { !it.higherIsBetter && it.amount > 0.0 }
        val covered = spendBudgets.flatMap { it.categoryIds }.toSet()
        val fixed = fixedCosts.filter { (_, cat) -> cat == null || cat !in covered }.map { it.first }
        val planned = spendBudgets.map { PlanItem(it.name, it.amount * monthlyFactor(it.duration, month)) }
        return IncomePlan(month, income.sortedByDescending { it.monthly }, fixed.sortedByDescending { it.monthly }, planned.sortedByDescending { it.monthly })
    }

    internal fun median(v: List<Double>): Double {
        if (v.isEmpty()) return 0.0
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }

    internal fun niceRound(v: Double): Double {
        if (v <= 0.0) return 0.0
        if (v < 10.0) return ceil(v)
        val mag = 10.0.pow(floor(log10(v)))
        val step = max(1.0, if (v < 1000.0) mag / 10.0 else if (v < 10000.0) 100.0 else if (v < 100000.0) 500.0 else 1000.0)
        return Math.round(v / step) * step
    }
}
