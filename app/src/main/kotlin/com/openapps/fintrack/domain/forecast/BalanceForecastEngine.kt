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
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class MoneyAccountKind { BANK, CASH, WALLET, CARD }

data class MoneyAccount(
    val id: Int,
    val name: String,
    val kind: MoneyAccountKind,
    val balance: Double,
    val creditLimit: Double? = null,
    val minimumBalance: Double? = null
)

enum class BalanceEventKind { INCOME, SUBSCRIPTION, TRANSFER, LOAN, CARD_BILL, DEPOSIT_MATURITY, SCHEDULED }

data class BalanceEvent(
    val date: LocalDate,
    val accountId: Int,
    val amount: Double,
    val label: String,
    val kind: BalanceEventKind,
    val overdue: Boolean = false
)

data class AccountSpendRate(val accountId: Int, val perDay: Double, val monthlySd: Double)

data class CardCycle(val statementDate: LocalDate, val dueDate: LocalDate, val knownOwed: Double? = null)

data class CardBillPlan(
    val cardId: Int,
    val payerId: Int?,
    val cycles: List<CardCycle>,
    val label: String
)

data class BalancePoint(val date: LocalDate, val expected: Double, val low: Double, val high: Double)

enum class BalanceWarningKind { BELOW_ZERO, BELOW_MINIMUM, NEAR_LIMIT, OVER_LIMIT }

data class BalanceWarning(val kind: BalanceWarningKind, val date: LocalDate, val expected: Double)

data class AccountForecast(
    val account: MoneyAccount,
    val points: List<BalancePoint>,
    val events: List<BalanceEvent>,
    val monthlySpend: Double,
    val billsUnplaced: Boolean = false,
    val warning: BalanceWarning?
) {
    val start: Double get() = account.balance
    val end: BalancePoint get() = points.last()
    val lowest: BalancePoint get() = points.minByOrNull { it.expected }!!
}

data class BalanceForecastResult(
    val from: LocalDate,
    val to: LocalDate,
    val accounts: List<AccountForecast>,
    val total: List<BalancePoint>
) {
    val warnings: List<Pair<AccountForecast, BalanceWarning>>
        get() = accounts.mapNotNull { a -> a.warning?.let { a to it } }.sortedBy { it.second.date }
}

object BalanceForecastEngine {

    private const val DAYS_PER_MONTH = 365.0 / 12.0
    private const val NEAR_LIMIT_SHARE = 0.9

    fun forecast(
        today: LocalDate,
        horizonMonths: Int,
        accounts: List<MoneyAccount>,
        events: List<BalanceEvent>,
        rates: List<AccountSpendRate>,
        cards: List<CardBillPlan>
    ): BalanceForecastResult {
        val end = today.plusMonths(horizonMonths.toLong())
        val ids = accounts.map { it.id }.toSet()
        val balance = HashMap<Int, Double>().apply { accounts.forEach { put(it.id, it.balance) } }
        val rateOf = rates.filter { it.accountId in ids }.groupBy { it.accountId }
            .mapValues { (_, l) -> AccountSpendRate(l.first().accountId, l.sumOf { it.perDay }, sqrt(l.sumOf { it.monthlySd * it.monthlySd })) }

        val pending = events.filter { it.accountId in ids && !it.date.isBefore(today) && it.date.isBefore(end) && it.amount != 0.0 }
            .groupBy { it.date }
        val applied = HashMap<Int, MutableList<BalanceEvent>>()
        val points = HashMap<Int, MutableList<BalancePoint>>()
        val totals = ArrayList<BalancePoint>()

        val plans = cards.filter { it.cardId in ids }
        val owed = HashMap<Pair<Int, LocalDate>, Double>()
        plans.forEach { p -> p.cycles.forEach { c -> c.knownOwed?.let { owed[p.cardId to c.statementDate] = it.coerceAtLeast(0.0) } } }

        var day = today
        var k = 0
        while (day.isBefore(end)) {
            pending[day]?.forEach { e ->
                balance[e.accountId] = balance.getValue(e.accountId) + e.amount
                applied.getOrPut(e.accountId) { ArrayList() }.add(e)
            }
            for (p in plans) for (c in p.cycles) {
                if (c.dueDate != day) continue
                val amount = owed[p.cardId to c.statementDate] ?: continue
                val payer = p.payerId?.takeIf { it in ids && it != p.cardId } ?: continue
                if (amount < 0.005) continue
                balance[payer] = balance.getValue(payer) - amount
                balance[p.cardId] = balance.getValue(p.cardId) + amount
                applied.getOrPut(payer) { ArrayList() }.add(BalanceEvent(day, payer, -amount, p.label, BalanceEventKind.CARD_BILL))
                applied.getOrPut(p.cardId) { ArrayList() }.add(BalanceEvent(day, p.cardId, amount, p.label, BalanceEventKind.CARD_BILL))
            }
            if (k > 0) rateOf.values.forEach { r -> balance[r.accountId] = balance.getValue(r.accountId) - r.perDay }
            for (p in plans) for (c in p.cycles) {
                if (c.statementDate == day && c.knownOwed == null) owed[p.cardId to c.statementDate] = (-balance.getValue(p.cardId)).coerceAtLeast(0.0)
            }
            var totalExpected = 0.0
            var totalVar = 0.0
            for (a in accounts) {
                val sd = (rateOf[a.id]?.monthlySd ?: 0.0) * sqrt(k / DAYS_PER_MONTH)
                val v = balance.getValue(a.id)
                points.getOrPut(a.id) { ArrayList() }.add(BalancePoint(day, v, v - sd, v + sd))
                totalExpected += v
                totalVar += sd * sd
            }
            val tsd = sqrt(totalVar)
            totals.add(BalancePoint(day, totalExpected, totalExpected - tsd, totalExpected + tsd))
            day = day.plusDays(1)
            k++
        }

        val result = accounts.map { a ->
            val pts = points[a.id] ?: listOf(BalancePoint(today, a.balance, a.balance, a.balance))
            val plan = plans.firstOrNull { it.cardId == a.id }
            AccountForecast(
                account = a,
                points = pts,
                events = (applied[a.id] ?: emptyList<BalanceEvent>()).sortedBy { it.date },
                monthlySpend = (rateOf[a.id]?.perDay ?: 0.0) * DAYS_PER_MONTH,
                billsUnplaced = plan != null && (plan.payerId == null || plan.payerId !in ids || plan.payerId == a.id),
                warning = warningFor(a, pts)
            )
        }
        return BalanceForecastResult(today, end, result, totals)
    }

    internal fun warningFor(a: MoneyAccount, pts: List<BalancePoint>): BalanceWarning? {
        if (a.kind == MoneyAccountKind.CARD) {
            val limit = a.creditLimit?.takeIf { it > 0.0 } ?: return null
            pts.firstOrNull { -it.expected > limit + 0.005 }?.let { return BalanceWarning(BalanceWarningKind.OVER_LIMIT, it.date, it.expected) }
            pts.firstOrNull { -it.expected >= limit * NEAR_LIMIT_SHARE }?.let { return BalanceWarning(BalanceWarningKind.NEAR_LIMIT, it.date, it.expected) }
            return null
        }
        pts.firstOrNull { it.expected < -0.005 }?.let { return BalanceWarning(BalanceWarningKind.BELOW_ZERO, it.date, it.expected) }
        val min = a.minimumBalance?.takeIf { it > 0.0 } ?: return null
        pts.firstOrNull { it.expected < min - 0.005 }?.let { return BalanceWarning(BalanceWarningKind.BELOW_MINIMUM, it.date, it.expected) }
        return null
    }
}

data class IncomeRecord(
    val date: LocalDate,
    val accountId: Int,
    val categoryId: Int?,
    val name: String,
    val amount: Double
)

data class RegularIncome(
    val name: String,
    val accountId: Int,
    val amount: Double,
    val dayOfMonth: Int,
    val monthsSeen: Int,
    val dates: List<LocalDate>
)

object IncomeDetector {

    private const val LOOKBACK_MONTHS = 6L
    private const val RECENT_DAYS = 45L
    private const val LATE_GRACE_DAYS = 10L

    fun detect(today: LocalDate, records: List<IncomeRecord>, horizonEnd: LocalDate): List<RegularIncome> {
        val thisMonth = YearMonth.from(today)
        val from = thisMonth.minusMonths(LOOKBACK_MONTHS).atDay(1)
        val recent = records.filter { it.amount > 0.0 && !it.date.isBefore(from) && !it.date.isAfter(today) }

        return recent.groupBy { Triple(it.accountId, it.categoryId, if (it.categoryId == null) it.name.lowercase() else "") }
            .mapNotNull { (_, list) ->
                val byMonth = list.groupBy { YearMonth.from(it.date) }
                val complete = (1..LOOKBACK_MONTHS).map { thisMonth.minusMonths(it) }
                val inLast4 = complete.take(4).count { it in byMonth }
                val inLast6 = complete.count { it in byMonth }
                if (inLast4 < 3 && inLast6 < 4) return@mapNotNull null
                val latest = list.maxOf { it.date }
                if (ChronoUnit.DAYS.between(latest, today) > RECENT_DAYS) return@mapNotNull null

                val months = byMonth.keys.sorted()
                val totals = months.map { m -> byMonth.getValue(m).sumOf { it.amount } }
                val amount = median(totals.takeLast(3))
                val day = median(months.map { m -> byMonth.getValue(m).maxBy { it.amount }.date.dayOfMonth.toDouble() }).roundToInt().coerceIn(1, 31)

                val dates = ArrayList<LocalDate>()
                var m = thisMonth
                if (thisMonth in byMonth) m = m.plusMonths(1)
                else {
                    val due = atDay(thisMonth, day)
                    when {
                        !due.isBefore(today) -> {}
                        ChronoUnit.DAYS.between(due, today) <= LATE_GRACE_DAYS -> { dates.add(today); m = m.plusMonths(1) }
                        else -> m = m.plusMonths(1)
                    }
                }
                var guard = 0
                while (guard++ < 400) {
                    val d = atDay(m, day)
                    if (!d.isBefore(horizonEnd)) break
                    if (!d.isBefore(today)) dates.add(d)
                    m = m.plusMonths(1)
                }
                val name = list.maxBy { it.date }.name
                RegularIncome(name, list.first().accountId, amount, day, byMonth.size, dates)
            }
            .filter { it.amount > 0.0 }
            .sortedByDescending { it.amount }
    }

    private fun atDay(m: YearMonth, day: Int): LocalDate = m.atDay(day.coerceAtMost(m.lengthOfMonth()))

    private fun median(v: List<Double>): Double {
        if (v.isEmpty()) return 0.0
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }
}
