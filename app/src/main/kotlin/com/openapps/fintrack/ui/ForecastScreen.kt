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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.isFutureSubscription
import com.openapps.fintrack.data.subscriptionAnchor
import com.openapps.fintrack.data.Loan
import com.openapps.fintrack.data.Subscription
import com.openapps.fintrack.data.SubscriptionStatus
import com.openapps.fintrack.data.TransactionWithDetails
import com.openapps.fintrack.domain.forecast.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForecastScreen(viewModel: ExpenseViewModel, onBack: () -> Unit) {
    val allTransactions by viewModel.allTransactions.collectAsState(initial = emptyList())
    val statuses by viewModel.getAllSubscriptionStatuses().collectAsState(initial = emptyList())
    val masters by viewModel.getAllSubscriptionsMaster().collectAsState(initial = emptyList())
    val loans by viewModel.activeLoans.collectAsState(initial = emptyList())
    val dismissed = viewModel.dismissedCcAlertIds
    val loanLabel = stringResource(R.string.forecast_loan_emis)
    val today = remember { LocalDate.now() }
    val accounts by viewModel.getEnabledAccounts().collectAsState(initial = emptyList())
    val balances by remember(today) { viewModel.getAccountBalances(today.toString()) }.collectAsState(initial = null)
    val majorHeads by viewModel.getAllMajorHeads().collectAsState(initial = emptyList())
    val minorHeads by viewModel.getAllMinorHeads().collectAsState(initial = emptyList())
    val balanceLabels = BalanceForecastLabels(
        cardBill = stringResource(R.string.balance_forecast_card_bill),
        matures = stringResource(R.string.balance_forecast_matures)
    )

    var horizon by rememberSaveable { mutableStateOf(3) }
    var mode by rememberSaveable { mutableStateOf("spending") }

    val recurringEntries by viewModel.recurringEntries.collectAsState()
    val recurringOcc by viewModel.recurringOccurrences.collectAsState()
    val recurringPayloads by viewModel.templatePayloads.collectAsState()
    val categories by viewModel.getEnabledCategories().collectAsState(initial = emptyList())
    val scheduled = remember(recurringEntries, recurringOcc, recurringPayloads, horizon) {
        viewModel.scheduledOccurrences(today, today.plusMonths(horizon.toLong()))
    }
    val recurringHeaders = remember(recurringOcc) { viewModel.recurringHeaderIds() }

    val result by produceState<ForecastResult?>(null, allTransactions, statuses, masters, loans, dismissed, horizon, loanLabel, scheduled, categories) {
        value = withContext(Dispatchers.Default) {
            buildForecast(today, horizon, allTransactions, statuses, masters, loans, dismissed, loanLabel, scheduled, recurringHeaders, categories.associate { it.id to it.name })
        }
    }

    val balanceResult by produceState<BalanceForecastResult?>(null, mode, result, balances, accounts, majorHeads, minorHeads, horizon, scheduled) {
        value = null
        val spending = result
        val bals = balances
        if (mode != "balances" || spending == null || bals == null) return@produceState
        value = withContext(Dispatchers.Default) {
            buildBalanceForecast(
                today, horizon, allTransactions, statuses, masters, loans, accounts, bals,
                majorHeads, minorHeads, dismissed, spending, balanceLabels, scheduled, recurringHeaders
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.forecast_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.btn_back))
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = mode == "spending",
                        onClick = { mode = "spending" },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                    ) { Text(stringResource(R.string.forecast_mode_spending)) }
                    SegmentedButton(
                        selected = mode == "balances",
                        onClick = { mode = "balances" },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                    ) { Text(stringResource(R.string.forecast_mode_balances)) }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 3, 6).forEach { m ->
                        FilterChip(
                            selected = horizon == m,
                            onClick = { horizon = m },
                            label = {
                                Text(
                                    if (m == 1) stringResource(R.string.forecast_next_month)
                                    else stringResource(R.string.forecast_next_n_months, m)
                                )
                            }
                        )
                    }
                }
            }

            val r = result
            if (mode == "balances") {
                if (r == null) item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                else balanceForecastItems(balanceResult, viewModel)
            } else if (r == null) {
                item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            } else if (r.categories.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.forecast_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(vertical = 32.dp)
                    )
                }
            } else {
                item { SummaryCard(r, viewModel) }
                if (r.months.size > 1) item { MonthChart(r, viewModel) }
                item {
                    Text(
                        stringResource(R.string.forecast_by_category),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(r.categories, key = { it.categoryId }) { c -> CategoryCard(c, viewModel) }
                item { MethodCard() }
            }
        }
    }
}

@Composable
private fun SummaryCard(r: ForecastResult, viewModel: ExpenseViewModel) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.forecast_expected_spending), style = MaterialTheme.typography.labelLarge)
            Text(
                viewModel.formatAmount(r.total),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(stringResource(R.string.forecast_committed), style = MaterialTheme.typography.labelMedium)
                    Text(viewModel.formatAmount(r.committed), fontWeight = FontWeight.SemiBold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.forecast_variable), style = MaterialTheme.typography.labelMedium)
                    Text(viewModel.formatAmount(r.variable), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun MonthChart(r: ForecastResult, viewModel: ExpenseViewModel) {
    val maxTotal = (r.months.maxOfOrNull { it.total } ?: 0.0).coerceAtLeast(1.0)
    val fmt = remember { DateTimeFormatter.ofPattern("MMM") }
    Card {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.forecast_month_by_month), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().height(120.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                r.months.forEach { m ->
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                        val h = (m.total / maxTotal).toFloat()
                        val cFrac = if (m.total > 0) (m.committed / m.total).toFloat() else 0f
                        Column(Modifier.fillMaxWidth().fillMaxHeight(h.coerceIn(0.02f, 1f))) {
                            if (m.variable > 0) Box(Modifier.fillMaxWidth().weight((1f - cFrac).coerceAtLeast(0.001f)).background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f), RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
                            if (m.committed > 0) Box(Modifier.fillMaxWidth().weight(cFrac.coerceAtLeast(0.001f)).background(MaterialTheme.colorScheme.primary))
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                r.months.forEach { m ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(m.month.atDay(1).format(fmt), style = MaterialTheme.typography.labelSmall)
                        Text(viewModel.formatAmountWhole(m.total), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Legend(MaterialTheme.colorScheme.primary, stringResource(R.string.forecast_committed))
                Legend(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f), stringResource(R.string.forecast_variable))
            }
        }
    }
}

@Composable
private fun Legend(color: androidx.compose.ui.graphics.Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun CategoryCard(c: CategoryForecast, viewModel: ExpenseViewModel) {
    var expanded by rememberSaveable(c.categoryId) { mutableStateOf(false) }
    val dateFmt = remember { DateTimeFormatter.ofPattern("dd MMM") }
    Card(Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(viewModel.formatAmount(c.total), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            Spacer(Modifier.height(8.dp))
            if (c.total > 0) {
                Row(Modifier.fillMaxWidth().height(8.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp))) {
                    if (c.committed > 0) Box(Modifier.weight(c.committed.toFloat()).fillMaxHeight().background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)))
                    if (c.variable > 0) Box(Modifier.weight(c.variable.toFloat()).fillMaxHeight().background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f), RoundedCornerShape(4.dp)))
                }
            }
            if (expanded) {
                Spacer(Modifier.height(12.dp))
                if (c.lines.isNotEmpty()) {
                    Text(stringResource(R.string.forecast_committed), style = MaterialTheme.typography.labelLarge)
                    c.lines.forEach { l ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(l.name, style = MaterialTheme.typography.bodyMedium)
                                val src = when (l.source) {
                                    ForecastSource.LOAN -> stringResource(R.string.forecast_source_loan)
                                    ForecastSource.SCHEDULED -> stringResource(R.string.forecast_source_scheduled)
                                    else -> stringResource(R.string.forecast_source_subscription)
                                }
                                Text(
                                    l.date.format(dateFmt) + " · " + src + if (l.overdue) " · " + stringResource(R.string.forecast_overdue) else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (l.overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(viewModel.formatAmount(l.amount), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (c.variable > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.forecast_variable), style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            if (c.monthsOfHistory > 0)
                                stringResource(R.string.forecast_typical_monthly, viewModel.formatAmount(c.typicalMonthly), c.monthsOfHistory)
                            else stringResource(R.string.forecast_typical_run_rate, viewModel.formatAmount(c.typicalMonthly)),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Text(viewModel.formatAmount(c.variable), style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        stringResource(R.string.forecast_range, viewModel.formatAmount(c.variableLow), viewModel.formatAmount(c.variableHigh)) +
                            " · " + when (c.confidence) {
                                ForecastConfidence.HIGH -> stringResource(R.string.forecast_conf_high)
                                ForecastConfidence.MEDIUM -> stringResource(R.string.forecast_conf_medium)
                                ForecastConfidence.LOW -> stringResource(R.string.forecast_conf_low)
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun MethodCard() {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.forecast_how_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.forecast_how_body), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun buildForecast(
    today: LocalDate,
    horizonMonths: Int,
    txns: List<TransactionWithDetails>,
    statuses: List<SubscriptionStatus>,
    masters: List<Subscription>,
    loans: List<Loan>,
    dismissed: Set<String>,
    loanLabel: String,
    scheduledOcc: List<com.openapps.fintrack.domain.recurring.ScheduledOccurrence> = emptyList(),
    recurringHeaderIds: Set<Int> = emptySet(),
    categoryNames: Map<Int, String> = emptyMap()
): ForecastResult {
    val dateKey = today.format(DateTimeFormatter.ofPattern("yyyy-MM"))
    fun parse(s: String): LocalDate? = try { LocalDate.parse(s) } catch (e: Exception) { null }
    fun base(t: com.openapps.fintrack.data.TransactionLegacy) = t.amountBase ?: t.amount

    val expenses = txns.filter { it.categoryType == "expense" && it.transaction.categoryId != null }

    val bills = ArrayList<RecurringBill>()
    val coveredNames = HashSet<String>()
    expenses.filter { !it.transaction.subName.isNullOrBlank() }
        .groupBy { it.transaction.subName!! }
        .forEach { (name, list) ->
            val master = masters.find { it.name.equals(name, ignoreCase = true) }
            val status = statuses.find { it.subName == name }
            val inactive = status?.isStopped == true || status?.isDeleted == true ||
                master?.isDeleted == true || master?.isEnabled == false
            val last = list.maxByOrNull { it.subscriptionAnchor + " " + it.transaction.time } ?: return@forEach
            val unit = master?.frequencyUnit ?: last.transaction.subFrequencyUnit ?: "MONTHS"

            if (inactive) { coveredNames.add(name.lowercase()); return@forEach }
            if (unit.equals("WHEN_NEEDED", ignoreCase = true)) return@forEach
            coveredNames.add(name.lowercase())

            val lastDate = parse(last.subscriptionAnchor) ?: return@forEach
            bills.add(
                RecurringBill(
                    name = name,
                    categoryId = last.transaction.categoryId!!,
                    categoryName = last.categoryName ?: "",
                    amount = base(last.transaction),
                    lastDate = lastDate,
                    frequency = master?.frequency ?: last.transaction.subFrequency ?: 1,
                    unit = unit,
                    paidThisCycle = dismissed.contains("SUB_${name}_$dateKey")
                )
            )
        }

    val history = expenses.mapNotNull { t ->
        if (t.transaction.id in recurringHeaderIds) return@mapNotNull null
        val sub = t.transaction.subName
        if (!sub.isNullOrBlank() && sub.lowercase() in coveredNames) return@mapNotNull null
        val d = parse(t.transaction.date) ?: return@mapNotNull null
        HistoryExpense(d, t.transaction.categoryId!!, t.categoryName ?: "", base(t.transaction), sub)
    }

    val emis = loans.filter { !it.isClosed && it.loanType == "BORROWING" }.map { l ->
        LoanInstallment(
            name = l.name,
            amount = if (l.isActualEmiDifferent && l.actualRepaymentAmount > 0.0) l.actualRepaymentAmount else l.installmentAmount,
            nextDue = Instant.ofEpochMilli(l.nextDueDate).atZone(ZoneId.of("UTC")).toLocalDate(),
            intervalMonths = when (l.frequency) { "QUARTERLY" -> 3; "HALF_YEARLY" -> 6; "YEARLY" -> 12; else -> 1 },
            remainingPeriods = if (l.periodsTotal > 0) (l.periodsTotal - l.periodsPassed).coerceAtLeast(0) else null
        )
    }

    val scheduled = scheduledOcc.flatMap { o ->
        o.lines.filter { it.kind == "expense" && it.categoryId != null }.map { l ->
            ScheduledExpense(o.date, o.name, l.categoryId!!, categoryNames[l.categoryId] ?: "", l.amount, o.overdue)
        }
    }

    return ForecastEngine.forecast(today, horizonMonths, history, bills, emis, loanLabel, scheduled)
}
