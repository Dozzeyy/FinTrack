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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.BudgetWithRelations
import com.openapps.fintrack.data.Loan
import com.openapps.fintrack.data.Subscription
import com.openapps.fintrack.data.SubscriptionStatus
import com.openapps.fintrack.data.TransactionWithDetails
import com.openapps.fintrack.domain.budget.*
import com.openapps.fintrack.domain.recurring.lines
import com.openapps.fintrack.domain.forecast.IncomeDetector
import com.openapps.fintrack.domain.forecast.IncomeRecord
import com.openapps.fintrack.domain.model.BudgetVsActual
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.abs

internal fun TransactionWithDetails.entryKey(): String = transaction.transactionNumber ?: "id:${transaction.id}"

internal fun TransactionWithDetails.toBudgetLine(): BudgetLine? {
    val d = try { LocalDate.parse(transaction.date.take(10)) } catch (e: Exception) { return null }
    return BudgetLine(
        date = d,
        categoryId = transaction.categoryId,
        accountId = transaction.accountId,
        categoryType = categoryType,
        amount = transaction.amount,
        entryKey = entryKey(),
        isScheduled = !transaction.subName.isNullOrBlank() || transaction.id in com.openapps.fintrack.domain.recurring.RecurringMarks.recordedHeaderIds,
        categoryName = categoryName
    )
}

internal fun BudgetWithRelations.toSpec(): BudgetSpec = BudgetSpec(
    id = budget.id,
    name = budget.name ?: (categories.map { it.name } + accounts.map { it.name }).joinToString(", "),
    amount = budget.amount,
    duration = budget.duration,
    categoryIds = categories.map { it.id }.toSet(),
    accountIds = accounts.map { it.id }.toSet(),
    higherIsBetter = budget.higherIsBetter,
    rolloverEnabled = budget.rolloverEnabled
)

private val shortDate: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM")
private val monthFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy")
private val good = Color(0xFF2E7D32)
private val warn = Color(0xFFE65100)

@Composable
fun BudgetImpactNotice(
    state: AddTransactionState,
    viewModel: ExpenseViewModel,
    allTransactions: List<TransactionWithDetails>,
    editingKey: String?
) {
    val budgets by viewModel.getAllBudgetsDetailed().collectAsState(initial = emptyList())
    if (budgets.isEmpty() || state.type != "expense") return
    val date = try { LocalDate.parse(state.date.take(10)) } catch (e: Exception) { LocalDate.now() }
    val newLines = if (state.isMultiEntry) {
        state.multiEntryRows.mapNotNull { r ->
            val amt = r.amount.toDoubleOrNull() ?: return@mapNotNull null
            if (amt <= 0.0) return@mapNotNull null
            BudgetLine(date, r.categoryId, r.accountId ?: state.selectedAccountId ?: return@mapNotNull null, "expense", amt, editingKey)
        }
    } else {
        val amt = state.amount.toDoubleOrNull()
        val acc = state.selectedAccountId
        if (amt == null || amt <= 0.0 || acc == null) emptyList() else listOf(BudgetLine(date, state.selectedCategoryId, acc, "expense", amt, editingKey))
    }
    val lines = remember(allTransactions) { allTransactions.mapNotNull { it.toBudgetLine() } }
    val specs = remember(budgets) { budgets.map { it.toSpec() }.filter { !it.higherIsBetter } }
    val impacts = remember(specs, lines, newLines) { BudgetInsights.impactOf(specs, lines, newLines, editingKey) }
    if (impacts.isEmpty()) return

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        impacts.take(3).forEach { i ->
            val over = i.goesOver
            val color = if (over) MaterialTheme.colorScheme.error else if (i.leftAfter < i.limit * 0.2) warn else good
            Surface(color = color.copy(alpha = 0.08f), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (over) Icons.Default.Warning else Icons.Default.CheckCircle, null, tint = color, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            if (over) stringResource(R.string.budget_impact_over, i.budget.name, viewModel.formatAmount(i.spentAfter - i.limit))
                            else stringResource(R.string.budget_impact_left, i.budget.name, viewModel.formatAmount(i.leftAfter)),
                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = color
                        )
                        Text(
                            stringResource(R.string.budget_impact_detail, viewModel.formatAmount(i.spentBefore), viewModel.formatAmount(i.limit),
                                i.period.start.format(shortDate), i.period.end.format(shortDate)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BudgetPaceLine(item: BudgetVsActual, viewModel: ExpenseViewModel, asOf: LocalDate) {
    val p = budgetPace(item, asOf) ?: return
    if (asOf.isAfter(p.period.end)) return
    val text = when {
        item.higherIsBetter -> if (p.left > 0) stringResource(R.string.budget_pace_needed, viewModel.formatAmount(p.left / p.daysLeft), p.daysLeft.toInt()) else stringResource(R.string.budget_pace_target_met)
        p.left <= 0 -> stringResource(R.string.budget_pace_none_left, p.daysLeft.toInt())
        else -> stringResource(R.string.budget_pace_safe, viewModel.formatAmount(p.safePerDay), p.daysLeft.toInt())
    }
    val color = when {
        item.higherIsBetter -> MaterialTheme.colorScheme.onSurfaceVariant
        p.left <= 0 -> MaterialTheme.colorScheme.error
        p.aheadBy > 0 -> warn
        else -> good
    }
    Text(text, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.SemiBold)
    if (!item.higherIsBetter && p.aheadBy > 0 && p.left > 0) {
        Text(stringResource(R.string.budget_pace_ahead, viewModel.formatAmount(p.aheadBy)), style = MaterialTheme.typography.labelSmall, color = warn)
    }
}

internal fun budgetPace(item: BudgetVsActual, asOf: LocalDate): BudgetPace? = try {
    val period = Period(LocalDate.parse(item.startDate), LocalDate.parse(item.endDate))
    BudgetInsights.paceOf(item.budgetAmount + item.rolloverAmount, item.actualAmount, period, asOf)
} catch (e: Exception) { null }

@Composable
fun BudgetProgressWithPace(item: BudgetVsActual, color: Color, asOf: LocalDate) {
    val p = budgetPace(item, asOf)
    val limit = item.budgetAmount + item.rolloverAmount
    val progress = if (limit > 0) (item.actualAmount / limit).toFloat().coerceIn(0f, 1f) else 0f
    BoxWithConstraints(Modifier.fillMaxWidth().height(12.dp)) {
        Box(Modifier.align(Alignment.Center).fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(color.copy(alpha = 0.2f)))
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(progress).height(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
        if (p != null && !asOf.isAfter(p.period.end) && p.elapsedShare < 1.0) {
            val x = maxWidth * p.elapsedShare.toFloat()
            Box(Modifier.offset(x = x - 1.dp).width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.onSurface))
        }
    }
}

@Composable
fun BudgetAmountSuggestion(
    viewModel: ExpenseViewModel,
    categoryIds: Set<Int>,
    accountIds: Set<Int>,
    duration: String,
    onPick: (Double) -> Unit
) {
    val allTransactions by viewModel.allTransactions.collectAsState(initial = emptyList())
    val suggestion by produceState<AmountSuggestion?>(null, allTransactions, categoryIds, accountIds, duration) {
        value = withContext(Dispatchers.Default) {
            BudgetInsights.suggestAmount(categoryIds, accountIds, duration, allTransactions.mapNotNull { it.toBudgetLine() }, LocalDate.now())
        }
    }
    val s = suggestion ?: return
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(stringResource(R.string.budget_suggest_from_history, s.periodsUsed), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(onClick = { onPick(s.typical) }, label = { Text(stringResource(R.string.budget_suggest_typical, viewModel.formatAmount(s.typical))) })
            AssistChip(onClick = { onPick(s.stretch) }, label = { Text(stringResource(R.string.budget_suggest_stretch, viewModel.formatAmount(s.stretch))) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetSuggestScreen(viewModel: ExpenseViewModel, onBack: () -> Unit) {
    val allTransactions by viewModel.allTransactions.collectAsState(initial = emptyList())
    val budgets by viewModel.getAllBudgetsDetailed().collectAsState(initial = emptyList())
    val suggestions by produceState<List<CategorySuggestion>?>(null, allTransactions, budgets) {
        value = withContext(Dispatchers.Default) {
            BudgetInsights.suggestTopCategories(allTransactions.mapNotNull { it.toBudgetLine() }, budgets.map { it.toSpec() }, LocalDate.now())
        }
    }
    val picked = remember { mutableStateMapOf<Int, Boolean>() }
    val amounts = remember { mutableStateMapOf<Int, String>() }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.budget_suggest_title)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, stringResource(R.string.btn_back)) } }
        )
    }) { padding ->
        val list = suggestions
        Column(Modifier.padding(padding).fillMaxSize().padding(16.dp)) {
            Text(stringResource(R.string.budget_suggest_intro), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            when {
                list == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                list.isEmpty() -> Text(stringResource(R.string.budget_suggest_none), style = MaterialTheme.typography.bodyLarge)
                else -> {
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(list, key = { it.categoryId }) { s ->
                            val checked = picked[s.categoryId] ?: true
                            val text = amounts[s.categoryId] ?: s.suggestion.typical.toLong().toString()
                            Card {
                                Column(Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = checked, onCheckedChange = { picked[s.categoryId] = it })
                                        Column(Modifier.weight(1f)) {
                                            Text(s.categoryName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                            Text(stringResource(R.string.budget_suggest_stats, viewModel.formatAmount(s.suggestion.typical), viewModel.formatAmount(s.suggestion.lowest)),
                                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    OutlinedTextField(
                                        value = text,
                                        onValueChange = { amounts[s.categoryId] = it },
                                        label = { Text(stringResource(R.string.budget_suggest_monthly_amount)) },
                                        enabled = checked,
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AssistChip(enabled = checked, onClick = { amounts[s.categoryId] = s.suggestion.typical.toLong().toString() },
                                            label = { Text(stringResource(R.string.budget_suggest_typical, viewModel.formatAmount(s.suggestion.typical))) })
                                        AssistChip(enabled = checked, onClick = { amounts[s.categoryId] = s.suggestion.stretch.toLong().toString() },
                                            label = { Text(stringResource(R.string.budget_suggest_stretch, viewModel.formatAmount(s.suggestion.stretch))) })
                                    }
                                }
                            }
                        }
                    }
                    val chosen = list.filter { (picked[it.categoryId] ?: true) && ((amounts[it.categoryId] ?: it.suggestion.typical.toString()).toDoubleOrNull() ?: 0.0) > 0.0 }
                    Button(
                        onClick = {
                            chosen.forEach { s ->
                                val amt = (amounts[s.categoryId] ?: s.suggestion.typical.toString()).toDoubleOrNull() ?: return@forEach
                                viewModel.editingBudgetRaw = null
                                viewModel.saveBudgetRaw(null, s.categoryId.toString(), amt, "Monthly", null, false, "", false)
                            }
                            onBack()
                        },
                        enabled = chosen.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                    ) { Text(stringResource(R.string.budget_suggest_create, chosen.size)) }
                }
            }
        }
    }
}

@Composable
fun BudgetHistoryView(budget: BudgetWithRelations, viewModel: ExpenseViewModel, onBack: () -> Unit) {
    val allTransactions by viewModel.allTransactions.collectAsState(initial = emptyList())
    val spec = remember(budget) { budget.toSpec() }
    val history by produceState<BudgetHistory?>(null, allTransactions, spec) {
        value = withContext(Dispatchers.Default) { BudgetInsights.history(spec, allTransactions.mapNotNull { it.toBudgetLine() }, LocalDate.now(), 12) }
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, stringResource(R.string.btn_back)) }
            Column {
                Text(spec.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.budget_history_title), style = MaterialTheme.typography.labelMedium)
            }
        }
        val h = history
        if (h == null) { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return@Column }
        Spacer(Modifier.height(8.dp))
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    if (h.streak > 0) stringResource(R.string.budget_history_streak, h.streak) else stringResource(R.string.budget_history_no_streak),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
                )
                if (h.completedCount > 0) Text(stringResource(R.string.budget_history_met_of, h.metCount, h.completedCount), style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(12.dp))
        val maxValue = h.periods.maxOfOrNull { maxOf(it.spent, it.limit) }?.takeIf { it > 0 } ?: 1.0
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(h.periods) { r ->
                val color = when (r.met) { true -> good; false -> MaterialTheme.colorScheme.error; null -> MaterialTheme.colorScheme.primary }
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(periodLabel(r.period, spec.duration), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(viewModel.formatAmount(r.spent) + " / " + viewModel.formatAmount(r.limit), style = MaterialTheme.typography.bodyMedium, color = color)
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth().height(10.dp)) {
                        Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                        Box(Modifier.fillMaxWidth((r.spent / maxValue).toFloat().coerceIn(0f, 1f)).height(10.dp).clip(RoundedCornerShape(5.dp)).background(color))
                        Box(Modifier.offset(x = maxWidth * (r.limit / maxValue).toFloat().coerceIn(0f, 1f) - 1.dp).width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.onSurface))
                    }
                    val notes = buildList {
                        if (r.met == null) add(stringResource(R.string.budget_history_in_progress))
                        if (r.carriedIn > 0) add(stringResource(R.string.budget_history_carried, viewModel.formatAmount(r.carriedIn)))
                    }
                    if (notes.isNotEmpty()) Text(notes.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun periodLabel(p: Period, duration: String): String = when {
    duration == "Monthly" -> p.start.format(monthFmt)
    duration == "Yearly" -> p.start.year.toString()
    duration == "Daily" -> p.start.format(shortDate)
    else -> p.start.format(shortDate) + " – " + p.end.format(shortDate)
}

internal fun monthlyOf(amount: Double, frequency: Int, unit: String?): Double {
    val f = frequency.coerceAtLeast(1).toDouble()
    return when (unit?.uppercase()) {
        "DAYS", "DAY" -> amount * (365.0 / 12.0) / f
        "WEEKS", "WEEK" -> amount * (52.0 / 12.0) / f
        "YEARS", "YEAR" -> amount / (12.0 * f)
        "QUARTERLY" -> amount / 3.0
        "HALF_YEARLY" -> amount / 6.0
        "YEARLY" -> amount / 12.0
        else -> amount / f
    }
}

internal fun buildIncomePlan(
    today: LocalDate,
    txns: List<TransactionWithDetails>,
    budgets: List<BudgetWithRelations>,
    statuses: List<SubscriptionStatus>,
    masters: List<Subscription>,
    loans: List<Loan>,
    recurring: List<com.openapps.fintrack.domain.recurring.RecurringEntry> = emptyList(),
    payloads: Map<Int, com.openapps.fintrack.domain.recurring.TemplatePayload> = emptyMap(),
    recurringHeaderIds: Set<Int> = emptySet()
): IncomePlan {
    val month = YearMonth.from(today)
    val records = txns.filter { it.categoryType == "income" && it.transaction.toAccountId == null && it.transaction.subName.isNullOrBlank() && it.transaction.id !in recurringHeaderIds }
        .mapNotNull { t ->
            val d = try { LocalDate.parse(t.transaction.date.take(10)) } catch (e: Exception) { return@mapNotNull null }
            IncomeRecord(d, t.transaction.accountId, t.transaction.categoryId, t.categoryName ?: "", t.transaction.amountBase ?: t.transaction.amount)
        }
    val income = IncomeDetector.detect(today, records, month.atEndOfMonth().plusDays(1)).map { PlanItem(it.name, it.amount) }.toMutableList()
    val fixed = ArrayList<Pair<PlanItem, Int?>>()
    txns.filter { !it.transaction.subName.isNullOrBlank() }.groupBy { it.transaction.subName!! }.forEach { (name, list) ->
        val status = statuses.find { it.subName == name }
        val master = masters.find { it.name.equals(name, ignoreCase = true) }
        if (status?.isStopped == true || status?.isDeleted == true || master?.isDeleted == true || master?.isEnabled == false) return@forEach
        val last = list.maxBy { it.transaction.date }
        val unit = master?.frequencyUnit ?: last.transaction.subFrequencyUnit ?: "MONTHS"
        if (unit.equals("WHEN_NEEDED", ignoreCase = true)) return@forEach
        if (last.transaction.toAccountId != null && last.transaction.categoryId == null) return@forEach
        val monthly = monthlyOf(last.transaction.amountBase ?: last.transaction.amount, master?.frequency ?: last.transaction.subFrequency ?: 1, unit)
        if (last.categoryType == "income") income.add(PlanItem(name, monthly)) else fixed.add(PlanItem(name, monthly) to last.transaction.categoryId)
    }
    loans.filter { !it.isClosed && !it.isDeleted && it.loanType != "LENDING" }.forEach { l ->
        val emi = if (l.isActualEmiDifferent && l.actualRepaymentAmount > 0.0) l.actualRepaymentAmount else l.installmentAmount
        if (emi > 0.0) fixed.add(PlanItem(l.name, monthlyOf(emi, 1, l.frequency)) to null)
    }
    recurring.filter { !it.stopped }.forEach { e ->
        val p = payloads[e.templateId] ?: return@forEach
        val perMonth = com.openapps.fintrack.domain.recurring.RecurringSchedule.perMonth(e)
        if (e.endDate != null && e.endDate.isBefore(month.atDay(1))) return@forEach
        when (p.type.lowercase()) {
            "income" -> income.add(PlanItem(e.name, p.baseTotal * perMonth))
            "expense" -> p.lines().forEach { l -> fixed.add(PlanItem(e.name, l.amount * perMonth) to l.categoryId) }
        }
    }
    return BudgetInsights.incomePlan(month, income, fixed, budgets.map { it.toSpec() })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetPlanScreen(viewModel: ExpenseViewModel, onBack: () -> Unit, onSuggest: () -> Unit) {
    val allTransactions by viewModel.allTransactions.collectAsState(initial = emptyList())
    val budgets by viewModel.getAllBudgetsDetailed().collectAsState(initial = emptyList())
    val statuses by viewModel.getAllSubscriptionStatuses().collectAsState(initial = emptyList())
    val masters by viewModel.getAllSubscriptionsMaster().collectAsState(initial = emptyList())
    val loans by viewModel.activeLoans.collectAsState(initial = emptyList())
    val recurring by viewModel.recurringEntries.collectAsState()
    val payloads by viewModel.templatePayloads.collectAsState()
    val recurringOcc by viewModel.recurringOccurrences.collectAsState()
    val plan by produceState<IncomePlan?>(null, allTransactions, budgets, statuses, masters, loans, recurring, payloads, recurringOcc) {
        value = withContext(Dispatchers.Default) {
            buildIncomePlan(LocalDate.now(), allTransactions, budgets, statuses, masters, loans, recurring, payloads, viewModel.recurringHeaderIds())
        }
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.budget_plan_title)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, stringResource(R.string.btn_back)) } }
        )
    }) { padding ->
        val p = plan
        if (p == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                val over = p.unassigned < -0.005
                Card(colors = CardDefaults.cardColors(containerColor = if (over) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(16.dp).fillMaxWidth()) {
                        Text(p.month.format(monthFmt), style = MaterialTheme.typography.labelLarge)
                        Text(
                            if (over) stringResource(R.string.budget_plan_over, viewModel.formatAmount(-p.unassigned))
                            else stringResource(R.string.budget_plan_unassigned, viewModel.formatAmount(p.unassigned)),
                            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        PlanTotalRow(stringResource(R.string.budget_plan_income), p.totalIncome, viewModel)
                        PlanTotalRow(stringResource(R.string.budget_plan_fixed), -p.totalFixed, viewModel)
                        PlanTotalRow(stringResource(R.string.budget_plan_budgets), -p.totalBudgets, viewModel)
                        Spacer(Modifier.height(8.dp))
                        PlanBar(p)
                    }
                }
            }
            if (p.income.isEmpty()) item { Text(stringResource(R.string.budget_plan_no_income), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            planSection(R.string.budget_plan_income, p.income, viewModel)
            planSection(R.string.budget_plan_fixed, p.fixed, viewModel)
            planSection(R.string.budget_plan_budgets, p.budgets, viewModel)
            item {
                OutlinedButton(onClick = onSuggest, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.budget_suggest_title)) }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.budget_plan_how), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PlanTotalRow(label: String, signed: Double, viewModel: ExpenseViewModel) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text((if (signed < 0) "− " else "") + viewModel.formatAmount(abs(signed)), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PlanBar(p: IncomePlan) {
    val total = maxOf(p.totalIncome, p.totalFixed + p.totalBudgets).takeIf { it > 0 } ?: return
    val fixedC = MaterialTheme.colorScheme.tertiary
    val budgetC = MaterialTheme.colorScheme.primary
    val freeC = good
    Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        val f = (p.totalFixed / total).toFloat()
        val b = (p.totalBudgets / total).toFloat()
        val u = (p.unassigned.coerceAtLeast(0.0) / total).toFloat()
        if (f > 0f) Box(Modifier.weight(f).fillMaxHeight().background(fixedC))
        if (b > 0f) Box(Modifier.weight(b).fillMaxHeight().background(budgetC))
        if (u > 0f) Box(Modifier.weight(u).fillMaxHeight().background(freeC))
    }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Swatch(fixedC, stringResource(R.string.budget_plan_fixed))
        Swatch(budgetC, stringResource(R.string.budget_plan_budgets))
        Swatch(freeC, stringResource(R.string.budget_plan_left))
    }
}

@Composable
private fun Swatch(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(c))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.planSection(titleRes: Int, list: List<PlanItem>, viewModel: ExpenseViewModel) {
    if (list.isEmpty()) return
    item { Text(stringResource(titleRes), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
    items(list) { i ->
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(i.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(viewModel.formatAmount(i.monthly), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
