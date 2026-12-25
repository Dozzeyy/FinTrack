/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.Account
import com.openapps.fintrack.data.Category
import com.openapps.fintrack.data.TransactionWithDetails
import com.openapps.fintrack.ui.theme.finColors
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.abs

data class EntityLine(val line: TransactionWithDetails, val date: LocalDate, val amount: Double, val incoming: Boolean) {
    val signed: Double get() = if (incoming) amount else -amount
}

private fun parsedDate(t: TransactionWithDetails): LocalDate? = runCatching { LocalDate.parse(t.transaction.date.take(10)) }.getOrNull()

fun categoryLines(all: List<TransactionWithDetails>, c: Category): List<EntityLine> = all.mapNotNull { t ->
    val x = t.transaction
    if (x.categoryId != c.id || x.reconciliationStatus.equals("VOID", true)) return@mapNotNull null
    EntityLine(t, parsedDate(t) ?: return@mapNotNull null, x.amount, c.type.equals("income", true))
}

fun accountLines(all: List<TransactionWithDetails>, a: Account): List<EntityLine> = all.mapNotNull { t ->
    val x = t.transaction
    if (x.reconciliationStatus.equals("VOID", true)) return@mapNotNull null
    val incoming = x.toAccountId == a.id || (x.accountId == a.id && t.categoryType == "income")
    val outgoing = !incoming && x.accountId == a.id
    if (!incoming && !outgoing) return@mapNotNull null
    EntityLine(t, parsedDate(t) ?: return@mapNotNull null, x.amount, incoming)
}

private val dayFmt = DateTimeFormatter.ofPattern("dd MMM yyyy")
private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntitySummaryScreen(
    viewModel: ExpenseViewModel,
    category: Category?,
    account: Account?,
    onEdit: () -> Unit,
    onBack: () -> Unit
) {
    val today = remember { LocalDate.now() }
    val all by viewModel.allTransactions.collectAsState(initial = emptyList())
    val isAccount = account != null
    val lines = remember(all, category, account) {
        (if (account != null) accountLines(all, account) else categoryLines(all, category!!)).sortedByDescending { it.date }
    }
    val opening = account?.let { it.openingBalanceMinorUnits?.let { m -> m / 100.0 } ?: it.openingBalance } ?: 0.0
    val isIncomeCategory = category?.type.equals("income", true)

    var period by rememberSaveable { mutableStateOf(PayeePeriod.TWELVE_MONTHS) }
    var custom by remember { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }
    var periodMenu by remember { mutableStateOf(false) }
    var showCustom by remember { mutableStateOf(false) }
    var openMonth by remember { mutableStateOf<YearMonth?>(null) }

    if (viewModel.selectedTransactionDetail != null) {
        BackHandler { viewModel.selectedTransactionDetail = null }
        AddTransactionScreen(viewModel = viewModel, onBack = { viewModel.selectedTransactionDetail = null }, onNavigate = {}, readOnly = true)
        return
    }

    openMonth?.let { m ->
        BackHandler { openMonth = null }
        Surface(Modifier.fillMaxSize()) {
            TransactionHistoryView(
                viewModel = viewModel,
                initialCategoryId = category?.id,
                initialAccountId = account?.id,
                initialMonth = m.atDay(1),
                onBack = { openMonth = null }
            )
        }
        return
    }

    val firstDate = lines.lastOrNull()?.date
    val (start, end) = if (period == PayeePeriod.CUSTOM && custom != null) custom!! else period.range(today, firstDate)
    val inPeriod = lines.filter { !it.date.isBefore(start) && !it.date.isAfter(end) }
    val moneyIn = inPeriod.filter { it.incoming }.sumOf { it.amount }
    val moneyOut = inPeriod.filter { !it.incoming }.sumOf { it.amount }
    val months = generateSequence(YearMonth.from(start)) { it.plusMonths(1) }.takeWhile { !it.isAfter(YearMonth.from(end)) }.toList()
    val openingAt = opening + lines.filter { it.date.isBefore(start) }.sumOf { it.signed }
    val total = if (isAccount) 0.0 else inPeriod.sumOf { it.amount }
    val headerCount = inPeriod.map { it.line.transaction.id }.distinct().size

    data class MonthRow(val month: YearMonth, val inAmt: Double, val outAmt: Double, val count: Int, val balance: Double)
    val monthRows = remember(inPeriod, months, openingAt) {
        months.runningFold(MonthRow(months.first().minusMonths(1), 0.0, 0.0, 0, openingAt)) { prev, m ->
            val ml = inPeriod.filter { YearMonth.from(it.date) == m }
            val i = ml.filter { it.incoming }.sumOf { it.amount }
            val o = ml.filter { !it.incoming }.sumOf { it.amount }
            MonthRow(m, i, o, ml.map { it.line.transaction.id }.distinct().size, prev.balance + i - o)
        }.drop(1).reversed()
    }
    val maxMonth = monthRows.maxOfOrNull { if (isAccount) maxOf(it.inAmt, it.outAmt) else it.inAmt + it.outAmt }?.takeIf { it > 0 } ?: 1.0

    val fin = MaterialTheme.finColors
    val title = account?.let { (it.icon ?: "🏦") + " " + it.name } ?: category!!.let { (it.icon ?: "📁") + " " + it.name }
    val tone = if (isAccount) AmountTone.NEUTRAL else if (isIncomeCategory) AmountTone.INCOME else AmountTone.OVER

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, stringResource(R.string.btn_back)) } },
            actions = { IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, stringResource(R.string.btn_edit)) } }
        )
    }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isAccount) item {
                val now = opening + lines.filter { !it.date.isAfter(today) }.sumOf { it.signed }
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.summary_balance_today), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        AmountText(viewModel.formatAmount(now), tone = if (now < 0) AmountTone.OVER else AmountTone.NEUTRAL, style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }
            item {
                Box {
                    OutlinedButton(onClick = { periodMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.DateRange, null); Spacer(Modifier.width(8.dp))
                        Text(stringResource(period.labelRes) + " · " + start.format(dayFmt) + " – " + end.format(dayFmt), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = periodMenu, onDismissRequest = { periodMenu = false }) {
                        PayeePeriod.values().forEach { p ->
                            DropdownMenuItem(text = { Text(stringResource(p.labelRes)) }, onClick = {
                                periodMenu = false
                                if (p == PayeePeriod.CUSTOM) showCustom = true else period = p
                            })
                        }
                    }
                }
            }
            item {
                if (isAccount) {
                    val closing = openingAt + moneyIn - moneyOut
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatTile(stringResource(R.string.payee_opening), viewModel.formatAmount(openingAt), Modifier.weight(1f))
                            StatTile(stringResource(R.string.payee_closing), viewModel.formatAmount(closing), Modifier.weight(1f), if (closing < 0) AmountTone.OVER else AmountTone.NEUTRAL)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatTile(stringResource(R.string.summary_money_in), viewModel.formatAmount(moneyIn), Modifier.weight(1f), AmountTone.INCOME)
                            StatTile(stringResource(R.string.summary_money_out), viewModel.formatAmount(moneyOut), Modifier.weight(1f), AmountTone.OVER)
                        }
                    }
                } else {
                    val activeMonths = monthRows.count { it.count > 0 }
                    val largest = inPeriod.maxByOrNull { it.amount }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatTile(stringResource(R.string.summary_total), viewModel.formatAmount(total), Modifier.weight(1f), tone,
                                sub = pluralStringOf(R.plurals.payee_entries, headerCount))
                            StatTile(stringResource(R.string.summary_monthly_avg), viewModel.formatAmount(if (months.isEmpty()) 0.0 else total / months.size), Modifier.weight(1f),
                                sub = stringResource(R.string.summary_over_months, months.size))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatTile(stringResource(R.string.summary_largest), viewModel.formatAmount(largest?.amount ?: 0.0), Modifier.weight(1f),
                                sub = largest?.date?.format(dayFmt))
                            StatTile(stringResource(R.string.summary_active_months), "$activeMonths / ${months.size}", Modifier.weight(1f))
                        }
                    }
                }
            }

            item { SectionHeader(stringResource(R.string.summary_by_month)) }
            item {
                Text(stringResource(R.string.summary_tap_month), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(monthRows, key = { it.month.toString() }) { r ->
                Card(Modifier.fillMaxWidth().clickable { openMonth = r.month }) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.month.format(monthFmt), fontWeight = FontWeight.SemiBold)
                                Text(pluralStringOf(R.plurals.payee_entries, r.count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (isAccount) Column(horizontalAlignment = Alignment.End) {
                                if (r.inAmt > 0) AmountText(viewModel.formatAmount(r.inAmt), tone = AmountTone.INCOME, sign = "+", style = MaterialTheme.typography.bodyMedium)
                                if (r.outAmt > 0) AmountText(viewModel.formatAmount(r.outAmt), tone = AmountTone.OVER, sign = "−", style = MaterialTheme.typography.bodyMedium)
                                Text(stringResource(R.string.summary_closing_balance, viewModel.formatAmount(r.balance)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else AmountText(viewModel.formatAmount(r.inAmt + r.outAmt), tone = tone, style = MaterialTheme.typography.titleSmall)
                            Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (isAccount) {
                            MonthBar(r.inAmt / maxMonth, fin.income)
                            MonthBar(r.outAmt / maxMonth, fin.over)
                        } else MonthBar((r.inAmt + r.outAmt) / maxMonth, if (isIncomeCategory) fin.income else fin.over)
                    }
                }
            }

            val breakdown: List<Pair<String, Double>> = if (isAccount) {
                inPeriod.groupBy { it.line.categoryName ?: if (it.incoming) "↘ " + (it.line.accountName) else "↗ " + (it.line.toAccountName ?: "—") }
                    .map { (k, l) -> k to l.sumOf { it.amount } }
            } else {
                val byMerchant = inPeriod.filter { !it.line.transaction.merchantName.isNullOrBlank() }
                if (byMerchant.size >= inPeriod.size / 2 && byMerchant.isNotEmpty())
                    byMerchant.groupBy { it.line.transaction.merchantName!!.trim() }.map { (k, l) -> k to l.sumOf { it.amount } }
                else inPeriod.groupBy { it.line.accountName }.map { (k, l) -> k to l.sumOf { it.amount } }
            }.sortedByDescending { it.second }.take(10)
            if (breakdown.isNotEmpty()) {
                item { SectionHeader(stringResource(if (isAccount) R.string.summary_top_categories else R.string.summary_top_where)) }
                items(breakdown, key = { "b:" + it.first }) { (name, amt) ->
                    AmountLine(name, viewModel.formatAmount(amt))
                }
            }
            if (inPeriod.isEmpty()) item {
                Text(stringResource(R.string.summary_no_entries), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (showCustom) {
        DateRangeFilterDialog(onDismiss = { showCustom = false }, onApply = { s, e ->
            val a = runCatching { LocalDate.parse(s) }.getOrNull(); val b = runCatching { LocalDate.parse(e) }.getOrNull()
            if (a != null && b != null) { custom = minOf(a, b) to maxOf(a, b); period = PayeePeriod.CUSTOM }
            showCustom = false
        })
    }
}

@Composable
private fun MonthBar(fraction: Double, color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(fraction.toFloat().coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(color))
    }
}

@Composable
private fun pluralStringOf(id: Int, count: Int): String =
    androidx.compose.ui.platform.LocalContext.current.resources.getQuantityString(id, count, count)
