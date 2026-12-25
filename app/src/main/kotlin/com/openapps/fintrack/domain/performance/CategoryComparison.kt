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

object FiscalYear {
    @Volatile var startMonth: Int = 1

    fun index(month: Int, start: Int = startMonth): Int = (month - start + 12) % 12

    fun yearStart(d: LocalDate, start: Int = startMonth): LocalDate {
        val y = if (d.monthValue >= start) d.year else d.year - 1
        return LocalDate.of(y, start, 1)
    }
}

enum class CompareFrequency(val months: Int) { MONTHLY(1), QUARTERLY(3), HALF_YEARLY(6), YEARLY(12), CUSTOM(0) }

data class ComparePeriod(val start: LocalDate, val end: LocalDate) {
    val days: Int get() = (ChronoUnit.DAYS.between(start, end) + 1).toInt()
    operator fun contains(d: LocalDate) = !d.isBefore(start) && !d.isAfter(end)
}

data class CmpEntry(
    val id: Long,
    val date: LocalDate,
    val amount: Double,
    val note: String = "",
    val merchant: String? = null,
    val account: String? = null,
    val group: String? = null
) {
    val label: String get() = group ?: merchant?.takeIf { it.isNotBlank() } ?: note.lineSequence().firstOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: ""
}

enum class ChangeKind { NEW, GONE, HIGHER, LOWER, SAME }

data class DriverGroup(
    val key: String,
    val label: String,
    val a: List<CmpEntry>,
    val b: List<CmpEntry>
) {
    val totalA: Double get() = a.sumOf { it.amount }
    val totalB: Double get() = b.sumOf { it.amount }
    val change: Double get() = totalB - totalA
    val kind: ChangeKind get() = when {
        a.isEmpty() -> ChangeKind.NEW
        b.isEmpty() -> ChangeKind.GONE
        abs(change) < 0.005 -> ChangeKind.SAME
        change > 0 -> ChangeKind.HIGHER
        else -> ChangeKind.LOWER
    }
}

data class DayRow(val dayNo: Int, val dateA: LocalDate?, val dateB: LocalDate?, val a: List<CmpEntry>, val b: List<CmpEntry>) {
    val totalA: Double get() = a.sumOf { it.amount }
    val totalB: Double get() = b.sumOf { it.amount }
    val change: Double get() = totalB - totalA
}

data class CategoryComparisonResult(
    val periodA: ComparePeriod,
    val periodB: ComparePeriod,
    val totalA: Double,
    val totalB: Double,
    val countA: Int,
    val countB: Int,
    val drivers: List<DriverGroup>,
    val mainDrivers: List<DriverGroup>,
    val days: List<DayRow>,
    val biggestDays: List<DayRow>,
    val countEffect: Double,
    val sizeEffect: Double
) {
    val change: Double get() = totalB - totalA
    val changePct: Double? get() = if (totalA != 0.0) change / abs(totalA) * 100 else null
    val avgA: Double get() = if (countA > 0) totalA / countA else 0.0
    val avgB: Double get() = if (countB > 0) totalB / countB else 0.0
    val explainedShare: Double get() = if (change == 0.0) 0.0 else (mainDrivers.sumOf { it.change } / change).coerceIn(0.0, 1.0)
    val highlightIds: Set<Long> get() = mainDrivers.flatMap { it.a + it.b }.map { it.id }.toSet()
}

object CategoryComparison {

    fun periods(freq: CompareFrequency, today: LocalDate, count: Int, fiscalStart: Int = FiscalYear.startMonth): List<ComparePeriod> {
        if (freq == CompareFrequency.CUSTOM) return emptyList()
        val n = freq.months
        val fyStart = YearMonth.from(FiscalYear.yearStart(today, fiscalStart))
        val monthsIn = ChronoUnit.MONTHS.between(fyStart, YearMonth.from(today)).toInt()
        var blockStart = fyStart.plusMonths(((monthsIn / n) * n).toLong())
        val out = ArrayList<ComparePeriod>()
        repeat(count) {
            out.add(ComparePeriod(blockStart.atDay(1), blockStart.plusMonths((n - 1).toLong()).atEndOfMonth()))
            blockStart = blockStart.minusMonths(n.toLong())
        }
        return out
    }

    fun keyOf(e: CmpEntry): String {
        e.group?.let { return "g:" + it.lowercase() }
        val base = e.merchant?.takeIf { it.isNotBlank() } ?: e.note.lineSequence().firstOrNull() ?: ""
        return base.lowercase()
            .replace(Regex("[0-9]+([/.:-][0-9]+)*"), " ")
            .replace(Regex("[^\\p{L} ]"), " ")
            .split(' ').filter { it.length > 1 }.take(4).joinToString(" ")
    }

    fun compare(entries: List<CmpEntry>, a: ComparePeriod, b: ComparePeriod): CategoryComparisonResult {
        val inA = entries.filter { it.date in a }.sortedBy { it.date }
        val inB = entries.filter { it.date in b }.sortedBy { it.date }
        val totalA = inA.sumOf { it.amount }
        val totalB = inB.sumOf { it.amount }
        val change = totalB - totalA

        val keys = (inA.map(::keyOf) + inB.map(::keyOf)).distinct()
        val groups = keys.map { k ->
            val ga = inA.filter { keyOf(it) == k }
            val gb = inB.filter { keyOf(it) == k }
            DriverGroup(k, (gb + ga).firstOrNull { it.label.isNotBlank() }?.label ?: "", ga, gb)
        }
        val dir = if (change >= 0) 1.0 else -1.0
        val drivers = groups.filter { it.kind != ChangeKind.SAME }.sortedByDescending { if (change == 0.0) abs(it.change) else it.change * dir }
        val main = ArrayList<DriverGroup>()
        if (change != 0.0) {
            var acc = 0.0
            for (g in drivers) {
                if (g.change * dir <= 0) break
                main.add(g); acc += g.change
                if (acc / change >= 0.8) break
            }
        }

        val len = maxOf(a.days, b.days)
        val days = (0 until len).map { i ->
            val da = a.start.plusDays(i.toLong()).takeIf { it in a }
            val db = b.start.plusDays(i.toLong()).takeIf { it in b }
            DayRow(i + 1, da, db, inA.filter { it.date == da }, inB.filter { it.date == db })
        }
        val nonEmpty = days.filter { it.a.isNotEmpty() || it.b.isNotEmpty() }
        val biggest = nonEmpty.filter { abs(it.change) > 0.005 }.sortedByDescending { abs(it.change) }.take(3)

        val avgA = if (inA.isNotEmpty()) totalA / inA.size else 0.0
        val countEffect = (inB.size - inA.size) * avgA
        val sizeEffect = change - countEffect

        return CategoryComparisonResult(a, b, totalA, totalB, inA.size, inB.size, drivers, main, nonEmpty, biggest, countEffect, sizeEffect)
    }
}
