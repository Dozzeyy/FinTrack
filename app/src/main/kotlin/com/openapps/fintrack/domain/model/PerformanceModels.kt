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

package com.openapps.fintrack.domain.model

data class PerformanceDashboardData(
    val metrics: List<PerformanceMetricData>,
    val budgetSummaries: List<BudgetPerformanceData>,
    val budgetTrends: List<BudgetTrendData>,
    val categoryTrends: List<CategoryPerformanceData>
)

enum class MetricAggregation { SUM, AVERAGE, LAST, RATIO, GROWTH }

data class PerformanceMetricData(
    val name: String,
    val periodValues: Map<String, Double>,
    val unit: String = "",
    val aggregation: MetricAggregation = MetricAggregation.SUM,
    val numerator: Map<String, Double> = emptyMap(),
    val denominator: Map<String, Double> = emptyMap(),
    val baseline: Double = 0.0
) {
    fun valueFor(days: List<String>): Double? {
        if (days.isEmpty()) return null
        return when (aggregation) {
            MetricAggregation.SUM -> days.sumOf { periodValues[it] ?: 0.0 }
            MetricAggregation.AVERAGE -> days.sumOf { periodValues[it] ?: 0.0 } / days.size
            MetricAggregation.LAST -> periodValues[days.last()]
            MetricAggregation.RATIO -> {
                val den = days.sumOf { denominator[it] ?: 0.0 }
                if (den > 0) days.sumOf { numerator[it] ?: 0.0 } / den * 100 else null
            }
            MetricAggregation.GROWTH -> {
                val sorted = periodValues.keys.sorted()
                val idx = sorted.indexOf(days.first())
                val from = if (idx > 0) periodValues[sorted[idx - 1]] else baseline
                val to = periodValues[days.last()]
                if (from == null || to == null || from == 0.0) null else (to - from) / kotlin.math.abs(from) * 100
            }
        }
    }
}

data class BudgetPerformanceData(
    val name: String,
    val duration: String,
    val budget: Double,
    val actual: Double,
    val variance: Double,
    val variancePercent: Double,
    val budgetId: Int = 0
)

data class BudgetTrendData(
    val budgetId: Int,
    val budgetName: String,
    val monthData: Map<String, BudgetPerformanceData>
)

data class CategoryPerformanceData(
    val categoryId: Int,
    val categoryName: String,
    val monthData: Map<String, CategoryMetricData>,
    val categoryType: String = "expense"
)

data class CategoryMetricData(
    val amount: Double,
    val momChange: Double,
    val momChangePct: Double,
    val yoyAmount: Double,
    val yoyChange: Double
)
