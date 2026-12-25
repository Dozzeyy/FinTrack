/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.tools

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

data class DateRange(val from: LocalDate, val to: LocalDate, val label: String) {
    val fromSql: String get() = from.toString()
    val toSql: String get() = to.toString()
    val days: Long get() = ChronoUnit.DAYS.between(from, to) + 1
    val isAllTime: Boolean get() = from.year <= 1900
}

object PeriodResolver {

    private val MIN = LocalDate.of(1900, 1, 1)
    private val DAY_FMT = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val MONTH_FMT = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

    fun resolve(call: ToolCall, today: LocalDate, suffix: String = "", defaultPeriod: String = "this_month"): DateRange {
        val periodKey = if (suffix.isEmpty()) "period" else "period$suffix"
        val month = call.str("month$suffix")
        val year = call.int("year$suffix")
        val from = call.str("from")?.let(::parseDate)
        val to = call.str("to")?.let(::parseDate)

        val period = call.str(periodKey) ?: when {
            month != null -> "month"
            year != null -> "year"
            suffix.isEmpty() && (from != null || to != null) -> "custom"
            else -> defaultPeriod
        }
        return resolve(period, today, month, year, if (suffix.isEmpty()) from else null, if (suffix.isEmpty()) to else null)
    }

    fun resolve(period: String, today: LocalDate, month: String? = null, year: Int? = null,
                from: LocalDate? = null, to: LocalDate? = null): DateRange {
        return when (period) {
            "today" -> DateRange(today, today, "today (${fmt(today)})")
            "yesterday" -> today.minusDays(1).let { DateRange(it, it, "yesterday (${fmt(it)})") }
            "this_week" -> {
                val start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                DateRange(start, today, "this week (${span(start, today)})")
            }
            "last_week" -> {
                val start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1)
                val end = start.plusDays(6)
                DateRange(start, end, "last week (${span(start, end)})")
            }
            "this_month" -> {
                val start = today.withDayOfMonth(1)
                DateRange(start, today, "this month (${span(start, today)})")
            }
            "last_month" -> {
                val ym = YearMonth.from(today).minusMonths(1)
                DateRange(ym.atDay(1), ym.atEndOfMonth(), "last month (${ym.format(MONTH_FMT)})")
            }
            "last_3_months" -> rolling(today, 3)
            "last_6_months" -> rolling(today, 6)
            "last_12_months" -> rolling(today, 12)
            "this_year" -> {
                val start = today.withDayOfYear(1)
                DateRange(start, today, "this year (${span(start, today)})")
            }
            "last_year" -> {
                val y = today.year - 1
                DateRange(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31), "last year ($y)")
            }
            "all_time" -> DateRange(MIN, today, "all time")
            "month" -> {
                val ym = month?.let(::parseMonth) ?: YearMonth.from(today)
                val end = if (ym == YearMonth.from(today)) today else ym.atEndOfMonth()
                DateRange(ym.atDay(1), end, ym.format(MONTH_FMT))
            }
            "year" -> {
                val y = (year ?: today.year).coerceIn(1900, 2999)
                val end = if (y == today.year) today else LocalDate.of(y, 12, 31)
                DateRange(LocalDate.of(y, 1, 1), end, "year $y")
            }
            "custom" -> {
                val f = from ?: MIN
                val t = to ?: today
                val (a, b) = if (f.isAfter(t)) t to f else f to t
                DateRange(a, b, if (a == MIN) "up to ${fmt(b)}" else span(a, b))
            }
            else -> resolve("this_month", today)
        }
    }

    private fun rolling(today: LocalDate, months: Long): DateRange {
        val start = today.minusMonths(months).plusDays(1)
        return DateRange(start, today, "last $months months (${span(start, today)})")
    }

    fun fmt(d: LocalDate): String = d.format(DAY_FMT)

    fun span(a: LocalDate, b: LocalDate): String = if (a == b) fmt(a) else "${fmt(a)} – ${fmt(b)}"

    fun parseDate(s: String): LocalDate? = try { LocalDate.parse(s.trim().take(10)) } catch (_: Exception) { null }

    fun parseMonth(s: String): YearMonth? = try { YearMonth.parse(s.trim().take(7)) } catch (_: Exception) { null }
}
