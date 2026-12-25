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

package com.openapps.fintrack.domain.forecast

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.sqrt

enum class ForecastSource { SUBSCRIPTION, LOAN, SCHEDULED }

enum class ForecastConfidence { HIGH, MEDIUM, LOW }

data class HistoryExpense(
    val date: LocalDate,
    val categoryId: Int,
    val categoryName: String,
    val amount: Double,
    val subName: String? = null
)

data class RecurringBill(
    val name: String,
    val categoryId: Int,
    val categoryName: String,
    val amount: Double,
    val lastDate: LocalDate,
    val frequency: Int,
    val unit: String,
    val paidThisCycle: Boolean = false
)

data class ScheduledExpense(
    val date: LocalDate,
    val name: String,
    val categoryId: Int,
    val categoryName: String,
    val amount: Double,
    val overdue: Boolean
)

data class LoanInstallment(
    val name: String,
    val amount: Double,
    val nextDue: LocalDate,
    val intervalMonths: Int,
    val remainingPeriods: Int?
)

data class ForecastLine(
    val date: LocalDate,
    val name: String,
    val amount: Double,
    val source: ForecastSource,
    val overdue: Boolean
)

data class CategoryForecast(
    val categoryId: Int,
    val name: String,
    val committed: Double,
    val variable: Double,
    val variableLow: Double,
    val variableHigh: Double,
    val typicalMonthly: Double,
    val monthsOfHistory: Int,
    val confidence: ForecastConfidence,
    val lines: List<ForecastLine>
) {
    val total: Double get() = committed + variable
}

data class MonthBucket(val month: YearMonth, val committed: Double, val variable: Double) {
    val total: Double get() = committed + variable
}

data class ForecastResult(
    val from: LocalDate,
    val to: LocalDate,
    val categories: List<CategoryForecast>,
    val months: List<MonthBucket>
) {
    val committed: Double get() = categories.sumOf { it.committed }
    val variable: Double get() = categories.sumOf { it.variable }
    val total: Double get() = committed + variable
}

object ForecastEngine {

    const val LOAN_CATEGORY_ID = -1

    private const val HISTORY_MONTHS = 6
    private const val DAYS_PER_MONTH = 365.0 / 12.0
    private const val MIN_DAY_FOR_RUN_RATE = 10
    private const val OUTLIER_FACTOR = 2.5

    fun forecast(
        today: LocalDate,
        horizonMonths: Int,
        history: List<HistoryExpense>,
        bills: List<RecurringBill>,
        loans: List<LoanInstallment>,
        loanCategoryName: String,
        scheduled: List<ScheduledExpense> = emptyList()
    ): ForecastResult {
        val end = today.plusMonths(horizonMonths.toLong())
        val days = ChronoUnit.DAYS.between(today, end).toDouble()

        val linesByCategory = HashMap<Int, MutableList<ForecastLine>>()
        val names = HashMap<Int, String>()

        for (b in bills) {
            names[b.categoryId] = b.categoryName
            for ((date, overdue) in billOccurrences(b, today, end)) {
                linesByCategory.getOrPut(b.categoryId) { ArrayList() }
                    .add(ForecastLine(date, b.name, b.amount, ForecastSource.SUBSCRIPTION, overdue))
            }
        }
        for (s in scheduled) {
            if (s.amount <= 0.0 || s.date.isBefore(today) || !s.date.isBefore(end)) continue
            names.putIfAbsent(s.categoryId, s.categoryName)
            linesByCategory.getOrPut(s.categoryId) { ArrayList() }
                .add(ForecastLine(s.date, s.name, s.amount, ForecastSource.SCHEDULED, s.overdue))
        }
        for (l in loans) {
            names[LOAN_CATEGORY_ID] = loanCategoryName
            for ((date, overdue) in loanOccurrences(l, today, end)) {
                linesByCategory.getOrPut(LOAN_CATEGORY_ID) { ArrayList() }
                    .add(ForecastLine(date, l.name, l.amount, ForecastSource.LOAN, overdue))
            }
        }

        val estimates = estimateVariable(today, history)
        for (e in estimates) names.putIfAbsent(e.categoryId, e.name)

        val categoryIds = linesByCategory.keys + estimates.map { it.categoryId }
        val categories = categoryIds.distinct().map { id ->
            val lines = (linesByCategory[id] ?: emptyList<ForecastLine>()).sortedBy { it.date }
            val est = estimates.firstOrNull { it.categoryId == id }
            val perDay = (est?.monthlyMean ?: 0.0) / DAYS_PER_MONTH
            val sdWindow = (est?.monthlySd ?: 0.0) * sqrt(days / DAYS_PER_MONTH)
            val variable = perDay * days
            CategoryForecast(
                categoryId = id,
                name = names[id] ?: "",
                committed = lines.sumOf { it.amount },
                variable = variable,
                variableLow = max(0.0, variable - sdWindow),
                variableHigh = variable + sdWindow,
                typicalMonthly = est?.monthlyMean ?: 0.0,
                monthsOfHistory = est?.months ?: 0,
                confidence = est?.confidence ?: ForecastConfidence.HIGH,
                lines = lines
            )
        }.filter { it.total > 0.0 }
            .sortedByDescending { it.total }

        return ForecastResult(today, end, categories, monthBuckets(today, end, categories))
    }

    private fun addUnit(date: LocalDate, count: Long, unit: String): LocalDate = when (unit.uppercase()) {
        "DAYS", "DAY" -> date.plusDays(count)
        "WEEKS", "WEEK" -> date.plusWeeks(count)
        "YEARS", "YEAR" -> date.plusYears(count)
        else -> date.plusMonths(count)
    }

    internal fun billOccurrences(b: RecurringBill, today: LocalDate, end: LocalDate): List<Pair<LocalDate, Boolean>> {
        if (b.amount <= 0.0 || b.frequency < 1) return emptyList()
        val out = ArrayList<Pair<LocalDate, Boolean>>()
        var k = if (b.paidThisCycle) 2L else 1L
        var date = addUnit(b.lastDate, b.frequency * k, b.unit)
        if (date.isBefore(today)) {
            if (!b.paidThisCycle) out.add(today to true)
            var guard = 0
            while (date.isBefore(today) && guard++ < 5000) {
                k++
                date = addUnit(b.lastDate, b.frequency * k, b.unit)
            }
        }
        var guard = 0
        while (date.isBefore(end) && guard++ < 5000) {
            if (!date.isBefore(today)) out.add(date to false)
            k++
            date = addUnit(b.lastDate, b.frequency * k, b.unit)
        }
        return out
    }

    internal fun loanOccurrences(l: LoanInstallment, today: LocalDate, end: LocalDate): List<Pair<LocalDate, Boolean>> {
        if (l.amount <= 0.0 || l.intervalMonths < 1) return emptyList()
        val out = ArrayList<Pair<LocalDate, Boolean>>()
        var i = 0
        var date = l.nextDue
        var remaining = l.remainingPeriods
        while (remaining == null || remaining > 0) {
            if (i > 600) break
            if (date.isBefore(today)) {
                if (i == 0) out.add(today to true)
            } else if (date.isBefore(end)) {
                out.add(date to false)
            } else break
            i++
            if (remaining != null) remaining--
            date = l.nextDue.plusMonths((l.intervalMonths * i).toLong())
        }
        return out
    }

    private class Estimate(
        val categoryId: Int,
        val name: String,
        val monthlyMean: Double,
        val monthlySd: Double,
        val months: Int,
        val confidence: ForecastConfidence
    )

    private fun estimateVariable(today: LocalDate, history: List<HistoryExpense>): List<Estimate> {
        val thisMonth = YearMonth.from(today)
        val windowStart = thisMonth.minusMonths(HISTORY_MONTHS.toLong())
        val result = ArrayList<Estimate>()

        for ((id, rows) in history.groupBy { it.categoryId }) {
            val name = rows.maxByOrNull { it.date }?.categoryName ?: ""
            val byMonth = rows.groupBy { YearMonth.from(it.date) }.mapValues { e -> e.value.sumOf { it.amount } }

            val firstMonth = byMonth.keys.filter { it >= windowStart && it < thisMonth }.minOrNull()
            if (firstMonth == null) {
                val mtd = byMonth[thisMonth] ?: 0.0
                if (mtd > 0.0 && today.dayOfMonth >= MIN_DAY_FOR_RUN_RATE) {
                    val full = mtd / today.dayOfMonth * today.lengthOfMonth()
                    result.add(Estimate(id, name, full, full * 0.5, 0, ForecastConfidence.LOW))
                }
                continue
            }

            val values = ArrayList<Double>()
            var m: YearMonth = firstMonth
            while (m < thisMonth) {
                values.add(byMonth[m] ?: 0.0)
                m = m.plusMonths(1)
            }
            val capped = capOutliers(values)

            var wSum = 0.0
            var wTotal = 0.0
            capped.forEachIndexed { i, v -> wSum += v * (i + 1); wTotal += (i + 1) }
            val mean = wSum / wTotal
            var varSum = 0.0
            capped.forEachIndexed { i, v -> varSum += (i + 1) * (v - mean) * (v - mean) }
            val sd = sqrt(varSum / wTotal)

            val cv = if (mean > 0.0) sd / mean else 1.0
            val conf = when {
                values.size >= 4 && cv < 0.5 -> ForecastConfidence.HIGH
                values.size >= 3 -> ForecastConfidence.MEDIUM
                else -> ForecastConfidence.LOW
            }
            if (mean > 0.0) result.add(Estimate(id, name, mean, sd, values.size, conf))
        }
        return result
    }

    private fun capOutliers(values: List<Double>): List<Double> {
        if (values.size < 4) return values
        val sorted = values.sorted()
        val median = if (sorted.size % 2 == 1) sorted[sorted.size / 2]
        else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        if (median <= 0.0) return values
        val cap = median * OUTLIER_FACTOR
        return values.map { if (it > cap) cap else it }
    }

    private fun monthBuckets(from: LocalDate, end: LocalDate, cats: List<CategoryForecast>): List<MonthBucket> {
        val perDayVariable = cats.sumOf { it.typicalMonthly } / DAYS_PER_MONTH
        val allLines = cats.flatMap { it.lines }
        val out = ArrayList<MonthBucket>()
        var m = YearMonth.from(from)
        val last = YearMonth.from(end.minusDays(1))
        while (m <= last) {
            val start = maxOf(from, m.atDay(1))
            val stop = minOf(end, m.plusMonths(1).atDay(1))
            val overlapDays = ChronoUnit.DAYS.between(start, stop).toDouble()
            val committed = allLines.filter { !it.date.isBefore(start) && it.date.isBefore(stop) }.sumOf { it.amount }
            out.add(MonthBucket(m, committed, perDayVariable * overlapDays))
            m = m.plusMonths(1)
        }
        return out
    }
}
