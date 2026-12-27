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

package com.openapps.fintrack.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.Account
import com.openapps.fintrack.data.AccountBalance
import com.openapps.fintrack.data.Loan
import com.openapps.fintrack.data.MajorHead
import com.openapps.fintrack.data.MinorHead
import com.openapps.fintrack.data.Subscription
import com.openapps.fintrack.data.SubscriptionStatus
import com.openapps.fintrack.data.TransactionWithDetails
import com.openapps.fintrack.data.subscriptionAnchor
import com.openapps.fintrack.domain.forecast.*
import com.openapps.fintrack.domain.model.calculateCcCycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.sqrt

class BalanceForecastLabels(
    val cardBill: String,
    val matures: String
)

private const val DAYS_PER_MONTH = 365.0 / 12.0
private const val SHARE_LOOKBACK_DAYS = 183L

internal fun moneyKindOf(majorHeadName: String?): MoneyAccountKind? {
    val n = majorHeadName?.lowercase() ?: return null
    return when {
        "credit card" in n -> MoneyAccountKind.CARD
        "wallet" in n -> MoneyAccountKind.WALLET
        "cash" in n -> MoneyAccountKind.CASH
        "bank" in n && "loan" !in n -> MoneyAccountKind.BANK
        else -> null
    }
}

internal fun buildBalanceForecast(
    today: LocalDate,
    horizonMonths: Int,
    txns: List<TransactionWithDetails>,
    statuses: List<SubscriptionStatus>,
    masters: List<Subscription>,
    loans: List<Loan>,
    accounts: List<Account>,
    balances: List<AccountBalance>,
    majorHeads: List<MajorHead>,
    minorHeads: List<MinorHead>,
    dismissed: Set<String>,
    spending: ForecastResult?,
    labels: BalanceForecastLabels,
    scheduledOcc: List<com.openapps.fintrack.domain.recurring.ScheduledOccurrence> = emptyList(),
    recurringHeaderIds: Set<Int> = emptySet()
): BalanceForecastResult {
    val end = today.plusMonths(horizonMonths.toLong())
    val todayStr = today.toString()
    val dateKey = today.format(DateTimeFormatter.ofPattern("yyyy-MM"))
    fun parse(s: String?): LocalDate? = try { s?.take(10)?.let { LocalDate.parse(it) } } catch (e: Exception) { null }
    fun base(t: TransactionWithDetails) = t.transaction.amountBase ?: t.transaction.amount
    val live = txns.filter { it.transaction.reconciliationStatus != "VOID" }
    val nonRecurring = live.filter { it.transaction.id !in recurringHeaderIds }

    val majorById = majorHeads.associateBy { it.id }
    val minorById = minorHeads.associateBy { it.id }
    val balanceById = balances.associateBy { it.id }
    val enabled = accounts.filter { it.isEnabled && !it.isDeleted && it.name != "Suspense" }
    val money = enabled.mapNotNull { a ->
        val kind = moneyKindOf(a.minorHeadId?.let { minorById[it] }?.let { majorById[it.majorHeadId] }?.name) ?: return@mapNotNull null
        val bal = balanceById[a.id]?.balance?.let { it / 100.0 } ?: return@mapNotNull null
        MoneyAccount(a.id, a.name, kind, bal, a.creditLimit?.takeIf { it > 0.0 }, a.minimumBalance?.takeIf { it > 0.0 })
    }
    val ids = money.map { it.id }.toSet()
    if (money.isEmpty()) return BalanceForecastResult(today, end, emptyList(), emptyList())

    val events = ArrayList<BalanceEvent>()
    fun add(date: LocalDate, accountId: Int?, amount: Double, label: String, kind: BalanceEventKind, overdue: Boolean = false) {
        if (accountId != null && accountId in ids && amount != 0.0) events.add(BalanceEvent(date, accountId, amount, label, kind, overdue))
    }

    val coveredExpenseSubs = HashSet<String>()
    live.filter { !it.transaction.subName.isNullOrBlank() }
        .groupBy { it.transaction.subName!! }
        .forEach { (name, list) ->
            val master = masters.find { it.name.equals(name, ignoreCase = true) }
            val status = statuses.find { it.subName == name }
            val last = list.maxByOrNull { it.subscriptionAnchor + " " + it.transaction.time } ?: return@forEach
            val unit = master?.frequencyUnit ?: last.transaction.subFrequencyUnit ?: "MONTHS"
            val inactive = status?.isStopped == true || status?.isDeleted == true || master?.isDeleted == true || master?.isEnabled == false
            val isTransfer = last.transaction.toAccountId != null && last.transaction.categoryId == null
            val isIncome = !isTransfer && last.categoryType == "income"
            if (!isTransfer && !isIncome && (inactive || !unit.equals("WHEN_NEEDED", ignoreCase = true))) coveredExpenseSubs.add(name.lowercase())
            if (inactive || unit.equals("WHEN_NEEDED", ignoreCase = true)) return@forEach
            val lastDate = parse(last.subscriptionAnchor) ?: return@forEach
            val bill = RecurringBill(
                name = name, categoryId = last.transaction.categoryId ?: 0, categoryName = last.categoryName ?: "",
                amount = base(last), lastDate = lastDate,
                frequency = master?.frequency ?: last.transaction.subFrequency ?: 1, unit = unit,
                paidThisCycle = dismissed.contains("SUB_${name}_$dateKey")
            )
            for ((date, overdue) in ForecastEngine.billOccurrences(bill, today, end)) {
                when {
                    isTransfer -> {
                        add(date, last.transaction.accountId, -bill.amount, name, BalanceEventKind.TRANSFER, overdue)
                        add(date, last.transaction.toAccountId, bill.amount, name, BalanceEventKind.TRANSFER, overdue)
                    }
                    isIncome -> add(date, last.transaction.accountId, bill.amount, name, BalanceEventKind.INCOME, overdue)
                    else -> add(date, last.transaction.accountId, -bill.amount, name, BalanceEventKind.SUBSCRIPTION, overdue)
                }
            }
        }

    loans.filter { !it.isClosed && !it.isDeleted }.forEach { l ->
        val acc = l.sourceAccountId ?: return@forEach
        val inst = LoanInstallment(
            name = l.name,
            amount = if (l.isActualEmiDifferent && l.actualRepaymentAmount > 0.0) l.actualRepaymentAmount else l.installmentAmount,
            nextDue = Instant.ofEpochMilli(l.nextDueDate).atZone(ZoneId.of("UTC")).toLocalDate(),
            intervalMonths = when (l.frequency) { "QUARTERLY" -> 3; "HALF_YEARLY" -> 6; "YEARLY" -> 12; else -> 1 },
            remainingPeriods = if (l.periodsTotal > 0) (l.periodsTotal - l.periodsPassed).coerceAtLeast(0) else null
        )
        val sign = if (l.loanType == "LENDING") 1.0 else -1.0
        for ((date, overdue) in ForecastEngine.loanOccurrences(inst, today, end)) add(date, acc, sign * inst.amount, l.name, BalanceEventKind.LOAN, overdue)
    }

    scheduledOcc.filter { !it.date.isBefore(today) && it.date.isBefore(end) }.forEach { o ->
        o.lines.forEach { l ->
            when (l.kind) {
                "income" -> add(o.date, l.accountId, l.amount, o.name, BalanceEventKind.SCHEDULED, o.overdue)
                "transfer" -> {
                    add(o.date, l.accountId, -l.amount, o.name, BalanceEventKind.SCHEDULED, o.overdue)
                    add(o.date, l.toAccountId, l.amount, o.name, BalanceEventKind.SCHEDULED, o.overdue)
                }
                else -> add(o.date, l.accountId, -l.amount, o.name, BalanceEventKind.SCHEDULED, o.overdue)
            }
        }
    }

    val incomeRecords = nonRecurring.filter {
        it.categoryType == "income" && it.transaction.toAccountId == null && it.transaction.subName.isNullOrBlank() && it.transaction.accountId in ids
    }.mapNotNull { t ->
        val d = parse(t.transaction.date) ?: return@mapNotNull null
        IncomeRecord(d, t.transaction.accountId, t.transaction.categoryId, t.categoryName ?: t.transaction.note ?: "", base(t))
    }
    IncomeDetector.detect(today, incomeRecords, end).forEach { inc ->
        inc.dates.forEach { add(it, inc.accountId, inc.amount, inc.name, BalanceEventKind.INCOME) }
    }

    enabled.filter { a ->
        a.id !in ids && (a.minorHeadId?.let { minorById[it] }?.name?.contains("deposit", ignoreCase = true) == true)
    }.forEach { fd ->
        val maturity = parse(fd.maturityDate) ?: return@forEach
        if (maturity.isBefore(today) || !maturity.isBefore(end)) return@forEach
        val amount = balanceById[fd.id]?.balance?.let { it / 100.0 }?.takeIf { it > 0.0 } ?: return@forEach
        val funder = live.filter { it.transaction.toAccountId == fd.id && it.transaction.accountId in ids }
            .minByOrNull { it.transaction.date }?.transaction?.accountId ?: return@forEach
        add(maturity, funder, amount, String.format(labels.matures, fd.name), BalanceEventKind.DEPOSIT_MATURITY)
    }

    live.filter { it.transaction.date.take(10) > todayStr }.forEach { t ->
        val d = parse(t.transaction.date) ?: return@forEach
        val label = t.transaction.note?.takeIf { it.isNotBlank() } ?: t.categoryName ?: ""
        flowsOf(t, ::base).forEach { (acc, amt) -> add(d, acc, amt, label, BalanceEventKind.SCHEDULED) }
    }

    fun balanceAt(accountId: Int, date: LocalDate): Double {
        val todayBal = money.first { it.id == accountId }.balance
        val after = live.filter { val d = it.transaction.date.take(10); d > date.toString() && d <= todayStr }
        return todayBal - after.sumOf { t -> flowsOf(t, ::base).filter { it.first == accountId }.sumOf { it.second } }
    }
    val cards = money.filter { it.kind == MoneyAccountKind.CARD }.mapNotNull { card ->
        val a = enabled.firstOrNull { it.id == card.id } ?: return@mapNotNull null
        val daysPost = a.paymentDueDate?.toIntOrNull()?.coerceAtLeast(0) ?: 20
        val endDay = a.billingCycleEnd?.toIntOrNull()
        val cyc = calculateCcCycle(today, a.billingCycleStart?.toIntOrNull(), endDay, daysPost,
            dismissed.contains(com.openapps.fintrack.domain.model.ccPaidKey(card.id, a.billingCycleStart?.toIntOrNull(), endDay, daysPost, today)))
        val cycles = ArrayList<CardCycle>()
        val lastDue = cyc.lastCycleEnd.plusDays(daysPost.toLong())
        if (cyc.nextDueDate == lastDue && !lastDue.isBefore(today)) {
            val paidSince = live.filter {
                it.transaction.toAccountId == card.id && it.transaction.date.take(10) > cyc.lastCycleEnd.toString() && it.transaction.date.take(10) <= todayStr
            }.sumOf(::base)
            val owed = (-balanceAt(card.id, cyc.lastCycleEnd) - paidSince).coerceAtLeast(0.0)
            cycles.add(CardCycle(cyc.lastCycleEnd, lastDue, owed))
        }
        val dayOfEnd = cyc.currentCycleEnd.dayOfMonth
        var statement = cyc.currentCycleEnd
        var i = 0
        while (statement.isBefore(end) && i < 24) {
            cycles.add(CardCycle(statement, statement.plusDays(daysPost.toLong())))
            i++
            val next = cyc.currentCycleEnd.plusMonths(i.toLong())
            statement = next.withDayOfMonth(max(dayOfEnd, endDay ?: dayOfEnd).coerceAtMost(next.lengthOfMonth()))
        }
        val payer = live.filter { it.transaction.toAccountId == card.id && it.transaction.accountId in ids && it.transaction.accountId != card.id }
            .filter { t -> money.first { it.id == t.transaction.accountId }.kind != MoneyAccountKind.CARD }
            .maxByOrNull { it.transaction.date }?.transaction?.accountId
        CardBillPlan(card.id, payer, cycles, String.format(labels.cardBill, card.name))
    }

    val days = ChronoUnit.DAYS.between(today, end).toDouble().coerceAtLeast(1.0)
    val since = today.minusDays(SHARE_LOOKBACK_DAYS).toString()
    val expenses = nonRecurring.filter {
        it.categoryType == "expense" && it.transaction.categoryId != null && it.transaction.date.take(10) <= todayStr &&
            (it.transaction.subName.isNullOrBlank() || it.transaction.subName!!.lowercase() !in coveredExpenseSubs)
    }
    val topUpSource: Map<Int, Int> = money.filter { it.kind == MoneyAccountKind.CASH || it.kind == MoneyAccountKind.WALLET }.mapNotNull { acc ->
        val src = live.filter {
            it.transaction.toAccountId == acc.id && it.transaction.date.take(10) >= since && it.transaction.date.take(10) <= todayStr &&
                money.firstOrNull { m -> m.id == it.transaction.accountId }?.kind == MoneyAccountKind.BANK
        }.groupingBy { it.transaction.accountId }.eachCount().maxByOrNull { it.value }?.key
        src?.let { acc.id to it }
    }.toMap()
    val rates = ArrayList<AccountSpendRate>()
    spending?.categories?.filter { it.categoryId != ForecastEngine.LOAN_CATEGORY_ID && it.variable > 0.0 }?.forEach { c ->
        val inCat = expenses.filter { it.transaction.categoryId == c.categoryId }
        val recent = inCat.filter { it.transaction.date.take(10) >= since }.ifEmpty { inCat }
        val total = recent.sumOf(::base)
        if (total <= 0.0) return@forEach
        val perDay = c.variable / days
        val sdMonthly = (c.variableHigh - c.variable).coerceAtLeast(0.0) / sqrt(days / DAYS_PER_MONTH)
        recent.groupBy { it.transaction.accountId }.forEach { (acc, list) ->
            if (acc !in ids) return@forEach
            val share = list.sumOf(::base) / total
            rates.add(AccountSpendRate(topUpSource[acc] ?: acc, perDay * share, sdMonthly * share))
        }
    }

    return BalanceForecastEngine.forecast(today, horizonMonths, money, events, rates, cards)
}

private fun flowsOf(t: TransactionWithDetails, base: (TransactionWithDetails) -> Double): List<Pair<Int, Double>> {
    val amt = base(t)
    val tr = t.transaction
    return if (tr.toAccountId != null) listOf(tr.accountId to -amt, tr.toAccountId to amt)
    else listOf(tr.accountId to if (t.categoryType == "income") amt else -amt)
}

internal fun LazyListScope.balanceForecastItems(r: BalanceForecastResult?, viewModel: ExpenseViewModel) {
    if (r == null) {
        item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        return
    }
    if (r.accounts.isEmpty()) {
        item { Text(stringResource(R.string.balance_forecast_empty), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 32.dp)) }
        return
    }
    item { BalanceSummaryCard(r, viewModel) }
    if (r.warnings.isNotEmpty()) item { BalanceWarningsCard(r, viewModel) }
    item { BalanceChartCard(r, viewModel) }
    item { Text(stringResource(R.string.balance_forecast_by_account), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
    items(r.accounts, key = { it.account.id }) { a -> AccountForecastCard(a, viewModel) }
    item {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.forecast_how_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.balance_forecast_how_body), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private val dayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM")

@Composable
private fun BalanceSummaryCard(r: BalanceForecastResult, viewModel: ExpenseViewModel) {
    val start = r.total.first()
    val end = r.total.last()
    val lowest = r.total.minBy { it.expected }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.balance_forecast_total), style = MaterialTheme.typography.labelLarge)
            Text(viewModel.formatAmount(end.expected), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                stringResource(R.string.balance_forecast_by_date, end.date.format(dayFmt)) + " · " +
                    stringResource(R.string.forecast_range, viewModel.formatAmount(end.low), viewModel.formatAmount(end.high)),
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(stringResource(R.string.balance_forecast_today), style = MaterialTheme.typography.labelMedium)
                    Text(viewModel.formatAmount(start.expected), fontWeight = FontWeight.SemiBold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.balance_forecast_lowest), style = MaterialTheme.typography.labelMedium)
                    Text(viewModel.formatAmount(lowest.expected) + " · " + lowest.date.format(dayFmt), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun warningText(a: AccountForecast, w: BalanceWarning): String {
    val date = w.date.format(dayFmt)
    return when (w.kind) {
        BalanceWarningKind.BELOW_ZERO -> stringResource(R.string.balance_forecast_warn_below_zero, a.account.name, date)
        BalanceWarningKind.BELOW_MINIMUM -> stringResource(R.string.balance_forecast_warn_below_minimum, a.account.name, date)
        BalanceWarningKind.NEAR_LIMIT -> stringResource(R.string.balance_forecast_warn_near_limit, a.account.name, date)
        BalanceWarningKind.OVER_LIMIT -> stringResource(R.string.balance_forecast_warn_over_limit, a.account.name, date)
    }
}

@Composable
private fun BalanceWarningsCard(r: BalanceForecastResult, @Suppress("UNUSED_PARAMETER") viewModel: ExpenseViewModel) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            r.warnings.forEach { (a, w) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(warningText(a, w), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }
    }
}

@Composable
private fun BalanceChartCard(r: BalanceForecastResult, viewModel: ExpenseViewModel) {
    Card {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.balance_forecast_chart_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            val hi = r.total.maxOf { it.high }
            val lo = r.total.minOf { it.low }
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.height(160.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Text(viewModel.formatAmountWhole(hi), style = MaterialTheme.typography.labelSmall)
                    Text(viewModel.formatAmountWhole(lo), style = MaterialTheme.typography.labelSmall)
                }
                Spacer(Modifier.width(8.dp))
                BalanceLine(r.total, Modifier.weight(1f).height(160.dp), showBand = true)
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(r.total.first().date.format(dayFmt), style = MaterialTheme.typography.labelSmall)
                Text(r.total[r.total.size / 2].date.format(dayFmt), style = MaterialTheme.typography.labelSmall)
                Text(r.total.last().date.format(dayFmt), style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LegendSwatch(MaterialTheme.colorScheme.primary, stringResource(R.string.balance_forecast_expected))
                LegendSwatch(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), stringResource(R.string.balance_forecast_likely_range))
            }
        }
    }
}

@Composable
private fun LegendSwatch(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun BalanceLine(points: List<BalancePoint>, modifier: Modifier, showBand: Boolean) {
    val lineColor = MaterialTheme.colorScheme.primary
    val bandColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
    val zeroColor = MaterialTheme.colorScheme.outline
    val lowColor = MaterialTheme.colorScheme.error
    Canvas(modifier) {
        if (points.size < 2) return@Canvas
        val top = if (showBand) points.maxOf { it.high } else points.maxOf { it.expected }
        val bottom = if (showBand) points.minOf { it.low } else points.minOf { it.expected }
        val hi = top
        val span = (hi - bottom).takeIf { it > 0.0 } ?: 1.0
        fun x(i: Int) = size.width * i / (points.size - 1).toFloat()
        fun y(v: Double) = (size.height * (1.0 - (v - bottom) / span)).toFloat()
        if (showBand) {
            val band = Path().apply {
                moveTo(x(0), y(points[0].high))
                for (i in 1 until points.size) lineTo(x(i), y(points[i].high))
                for (i in points.indices.reversed()) lineTo(x(i), y(points[i].low))
                close()
            }
            drawPath(band, bandColor)
        }
        if (bottom < 0.0 && hi > 0.0) {
            drawLine(zeroColor, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        }
        val line = Path().apply {
            moveTo(x(0), y(points[0].expected))
            for (i in 1 until points.size) lineTo(x(i), y(points[i].expected))
        }
        drawPath(line, lineColor, style = Stroke(width = 2.dp.toPx()))
        val li = points.indices.minBy { points[it].expected }
        drawCircle(if (points[li].expected < 0.0) lowColor else lineColor, radius = 3.5.dp.toPx(), center = Offset(x(li), y(points[li].expected)))
    }
}

@Composable
private fun eventKindText(k: BalanceEventKind): String = when (k) {
    BalanceEventKind.INCOME -> stringResource(R.string.balance_event_income)
    BalanceEventKind.SUBSCRIPTION -> stringResource(R.string.forecast_source_subscription)
    BalanceEventKind.TRANSFER -> stringResource(R.string.balance_event_transfer)
    BalanceEventKind.LOAN -> stringResource(R.string.forecast_source_loan)
    BalanceEventKind.CARD_BILL -> stringResource(R.string.balance_event_card_bill)
    BalanceEventKind.DEPOSIT_MATURITY -> stringResource(R.string.balance_event_maturity)
    BalanceEventKind.SCHEDULED -> stringResource(R.string.balance_event_scheduled)
}

@Composable
private fun AccountForecastCard(a: AccountForecast, viewModel: ExpenseViewModel) {
    var expanded by rememberSaveable(a.account.id) { mutableStateOf(false) }
    val isCard = a.account.kind == MoneyAccountKind.CARD
    Card(Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.account.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(R.string.balance_forecast_today) + " " + viewModel.formatAmount(a.start),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(viewModel.formatAmount(a.end.expected), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        color = if (a.end.expected < 0.0 && !isCard) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    Text(stringResource(R.string.balance_forecast_by_date, a.end.date.format(dayFmt)), style = MaterialTheme.typography.labelSmall)
                }
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            Spacer(Modifier.height(8.dp))
            BalanceLine(a.points, Modifier.fillMaxWidth().height(40.dp), showBand = false)
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.balance_forecast_lowest) + " " + viewModel.formatAmount(a.lowest.expected) + " · " + a.lowest.date.format(dayFmt),
                style = MaterialTheme.typography.bodySmall
            )
            a.warning?.let { Text(warningText(a, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (isCard && a.billsUnplaced) {
                Text(stringResource(R.string.balance_forecast_no_payer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (expanded) {
                Spacer(Modifier.height(12.dp))
                if (a.monthlySpend > 0.0) {
                    Text(stringResource(R.string.balance_forecast_everyday, viewModel.formatAmount(a.monthlySpend)), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                }
                if (a.events.isNotEmpty()) {
                    Text(stringResource(R.string.balance_forecast_coming_up), style = MaterialTheme.typography.labelLarge)
                    a.events.take(30).forEach { e ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(e.label, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    e.date.format(dayFmt) + " · " + eventKindText(e.kind) + if (e.overdue) " · " + stringResource(R.string.forecast_overdue) else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (e.overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                (if (e.amount > 0) "+" else "−") + viewModel.formatAmount(kotlin.math.abs(e.amount)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (e.amount > 0) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    if (a.events.size > 30) Text("…", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
