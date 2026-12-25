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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.Account
import com.openapps.fintrack.data.AccountBalance
import com.openapps.fintrack.data.Category
import com.openapps.fintrack.data.TransactionWithDetails
import com.openapps.fintrack.ui.theme.HeroAmountStyle
import com.openapps.fintrack.ui.theme.Spacing
import com.openapps.fintrack.ui.theme.finColors
import java.util.Locale

private fun amountOf(state: AddTransactionState, viewModel: ExpenseViewModel): String =
    if (viewModel.enableMultiCurrency && state.type != "transfer") state.amountForeign else state.amount

private fun setAmount(state: AddTransactionState, viewModel: ExpenseViewModel, value: String) {
    if (viewModel.enableMultiCurrency && state.type != "transfer") {
        state.amountForeign = value
        state.amount = value
        state.isManualLocalAmount = false
    } else state.amount = value
    state.amountTouched = true
    state.amountError = null
}

private fun hasOperator(expr: String) = expr.drop(1).any { it in "+-*/" }

internal fun plainNumber(v: Double): String {
    val s = String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
    return if (s == "-0") "0" else s
}

internal fun applyKey(expr: String, key: String): String = when (key) {
    "C" -> ""
    "⌫" -> expr.dropLast(1)
    "+", "-", "*", "/" -> when {
        expr.isEmpty() -> if (key == "-") "-" else ""
        expr.last() in "+-*/." -> expr.dropLast(1) + key
        else -> expr + key
    }
    "." -> {
        val current = expr.takeLastWhile { it !in "+-*/" }
        when {
            "." in current -> expr
            current.isEmpty() -> expr + "0."
            else -> "$expr."
        }
    }
    else -> {
        val current = expr.takeLastWhile { it !in "+-*/" }
        val dot = current.indexOf('.')
        when {
            dot >= 0 && current.length - dot > 2 -> expr
            current == "0" -> expr.dropLast(1) + key
            current.length >= 12 -> expr
            else -> expr + key
        }
    }
}

@Composable
fun AmountHero(
    state: AddTransactionState,
    viewModel: ExpenseViewModel,
    readOnly: Boolean,
    keypadOpen: Boolean,
    onKeypadOpenChange: (Boolean) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val expr = amountOf(state, viewModel)
    val tone = when (state.type) { "income" -> MaterialTheme.finColors.income; "transfer" -> MaterialTheme.finColors.transfer; else -> MaterialTheme.colorScheme.onSurface }
    val multiCurrency = viewModel.enableMultiCurrency && state.type != "transfer"
    var showCurrencyDialog by remember { mutableStateOf(false) }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.s)
    ) {
        Column(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (multiCurrency) {
                    AssistChip(
                        onClick = { if (!readOnly) showCurrencyDialog = true },
                        label = { Text(state.foreignCurrency) },
                        modifier = Modifier.padding(end = Spacing.s)
                    )
                }
                Text(
                    text = if (expr.isBlank()) "0" else expr.replace("*", "×").replace("/", "÷"),
                    style = HeroAmountStyle,
                    color = if (expr.isBlank()) MaterialTheme.finColors.muted else tone,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    modifier = Modifier.clickable(enabled = !readOnly) { onKeypadOpenChange(!keypadOpen) }
                )
            }
            if (hasOperator(expr)) {
                Text("= " + viewModel.formatAmount(evaluateExpression(expr)), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.finColors.muted)
            }
            state.amountError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium) }
            SmartFillWhy(state.amountWhy, SmartFillField.AMOUNT)

            if (multiCurrency && state.foreignCurrency != viewModel.baseCurrency) {
                Spacer(Modifier.height(Spacing.s))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = state.amountLocal,
                        onValueChange = { state.amountLocal = it; state.isManualLocalAmount = true },
                        label = { Text(stringResource(R.string.quick_add_in_base, viewModel.baseCurrency)) },
                        readOnly = readOnly,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = state.manualRateInput,
                        onValueChange = { input ->
                            state.manualRateInput = input
                            input.toDoubleOrNull()?.let { rate ->
                                state.currentRate = rate
                                val foreignVal = evaluateExpression(state.amountForeign)
                                if (foreignVal > 0) state.amountLocal = String.format(Locale.US, "%.2f", foreignVal * rate)
                            }
                        },
                        label = { Text(stringResource(R.string.quick_add_rate)) },
                        readOnly = readOnly,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(0.8f)
                    )
                }
            }

            AnimatedVisibility(visible = keypadOpen && !readOnly, enter = expandVertically(), exit = shrinkVertically()) {
                AmountKeypad(
                    onKey = { key ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        setAmount(state, viewModel, applyKey(amountOf(state, viewModel), key))
                    },
                    onDone = {
                        val e = amountOf(state, viewModel)
                        if (hasOperator(e)) setAmount(state, viewModel, plainNumber(evaluateExpression(e)))
                        onKeypadOpenChange(false)
                    }
                )
            }
        }
    }
    if (showCurrencyDialog) {
        CurrencySelectionDialog(onDismiss = { showCurrencyDialog = false }, onSelected = { state.foreignCurrency = it; showCurrencyDialog = false })
    }
}

@Composable
private fun AmountKeypad(onKey: (String) -> Unit, onDone: () -> Unit) {
    val rows = listOf(
        listOf("7", "8", "9", "/"),
        listOf("4", "5", "6", "*"),
        listOf("1", "2", "3", "-"),
        listOf(".", "0", "⌫", "+")
    )
    Column(Modifier.fillMaxWidth().padding(top = Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                row.forEach { k ->
                    val isOp = k in listOf("/", "*", "-", "+")
                    FilledTonalButton(
                        onClick = { onKey(k) },
                        modifier = Modifier.weight(1f).height(52.dp),
                        shape = MaterialTheme.shapes.medium,
                        colors = if (isOp) ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                                 else ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surface),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        when (k) {
                            "⌫" -> Icon(Icons.AutoMirrored.Filled.Backspace, stringResource(R.string.quick_add_backspace))
                            else -> Text(
                                when (k) { "*" -> "×"; "/" -> "÷"; "-" -> "−"; else -> k },
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            OutlinedButton(onClick = { onKey("C") }, modifier = Modifier.weight(1f).height(48.dp), shape = MaterialTheme.shapes.medium) {
                Text(stringResource(R.string.quick_add_clear))
            }
            Button(onClick = onDone, modifier = Modifier.weight(3f).height(48.dp), shape = MaterialTheme.shapes.medium) {
                Icon(Icons.Default.Check, null)
                Spacer(Modifier.width(Spacing.xs))
                Text(stringResource(R.string.quick_add_done))
            }
        }
    }
}

@Composable
fun RecentCategoryChips(
    state: AddTransactionState,
    categories: List<Category>,
    accounts: List<Account>,
    allTransactions: List<TransactionWithDetails>,
    onTemplates: (() -> Unit)?,
    onPicked: () -> Unit = {}
) {
    val valid = remember(categories) { categories.associateBy { it.id } }
    val validAccounts = remember(accounts) { accounts.map { it.id }.toSet() }
    val recent = remember(allTransactions, state.type, valid) {
        allTransactions.asSequence()
            .filter { it.categoryType == state.type && it.transaction.categoryId != null && it.transaction.categoryId in valid }
            .sortedByDescending { it.transaction.date + " " + it.transaction.time }
            .map { it.transaction.categoryId!! }
            .distinct().take(8).toList()
    }
    val lastAccount = remember(allTransactions, state.type) {
        allTransactions.filter { it.categoryType == state.type && it.transaction.categoryId != null }
            .sortedByDescending { it.transaction.date + " " + it.transaction.time }
            .distinctBy { it.transaction.categoryId }
            .associate { it.transaction.categoryId!! to it.transaction.accountId }
    }
    if (recent.isEmpty() && onTemplates == null) return
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), contentPadding = PaddingValues(vertical = Spacing.xs)) {
        if (onTemplates != null) {
            item {
                AssistChip(onClick = onTemplates, label = { Text(stringResource(R.string.btn_use_template)) },
                    leadingIcon = { Icon(Icons.Default.Dashboard, null, Modifier.size(18.dp)) })
            }
        }
        items(recent) { id ->
            val c = valid[id] ?: return@items
            FilterChip(
                selected = state.selectedCategoryId == id,
                onClick = {
                    state.selectedCategoryId = id
                    state.categoryError = null
                    if (state.selectedAccountId == null) lastAccount[id]?.takeIf { it in validAccounts }?.let { state.selectedAccountId = it; state.accountError = null }
                    onPicked()
                },
                label = { Text((c.icon?.takeIf { it.length <= 2 }?.let { "$it " } ?: "") + c.name) }
            )
        }
    }
}

@Composable
fun LiveEffectsCard(
    state: AddTransactionState,
    viewModel: ExpenseViewModel,
    accounts: List<Account>,
    balances: List<AccountBalance>,
    allTransactions: List<TransactionWithDetails>,
    isNewEntry: Boolean,
    editingKey: String?
) {
    val multiCurrency = viewModel.enableMultiCurrency && state.type != "transfer" && state.foreignCurrency != viewModel.baseCurrency
    val amount = when {
        state.isMultiEntry -> state.multiEntryRows.sumOf { evaluateExpression(it.amount) }
        multiCurrency -> evaluateExpression(state.amountLocal)
        else -> evaluateExpression(state.amount)
    }
    val lines = ArrayList<Triple<String, String, AmountTone>>()
    if (amount > 0.0 && isNewEntry && !(state.isMultiEntry && state.multiEntryType == "Account")) {
        fun bal(id: Int?) = id?.let { a -> balances.find { it.id == a }?.balance?.let { it / 100.0 } }
        val from = accounts.find { it.id == state.selectedAccountId }
        val fromBal = bal(from?.id)
        if (from != null && fromBal != null) {
            val after = if (state.type == "income") fromBal + amount else fromBal - amount
            val limit = from.creditLimit?.takeIf { it > 0.0 }
            if (limit != null) {
                val left = limit + after
                lines += Triple(
                    stringResource(R.string.quick_add_limit_left, from.name),
                    viewModel.formatAmount(left) + " / " + viewModel.formatAmount(limit),
                    if (left < 0) AmountTone.OVER else if (left < limit * 0.1) AmountTone.WARNING else AmountTone.NEUTRAL
                )
            } else {
                lines += Triple(stringResource(R.string.quick_add_balance_after, from.name), viewModel.formatAmount(after),
                    if (after < 0) AmountTone.OVER else AmountTone.NEUTRAL)
            }
        }
        if (state.type == "transfer") {
            val to = accounts.find { it.id == state.selectedToAccountId }
            val toBal = bal(to?.id)
            if (to != null && toBal != null) lines += Triple(stringResource(R.string.quick_add_balance_after, to.name), viewModel.formatAmount(toBal + amount), AmountTone.NEUTRAL)
        }
    }
    if (lines.isEmpty() && state.type != "expense") return
    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.xs)) {
        lines.forEach { (label, value, tone) -> AmountLine(label, value, tone = tone) }
        BudgetImpactNotice(state, viewModel, allTransactions, editingKey)
    }
}

@Composable
fun MoreDetailsHeader(open: Boolean, summary: String, onToggle: () -> Unit) {
    Surface(
        onClick = onToggle,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.s)
    ) {
        Row(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.quick_add_more_details), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
        }
    }
}

@Composable
fun moreDetailsFieldLabels(): Map<String, String> = linkedMapOf(
    "subscription" to stringResource(R.string.quick_add_subscription),
    "note" to stringResource(R.string.label_note),
    "tags" to stringResource(R.string.quick_add_tags),
    "merchant" to stringResource(R.string.field_merchant),
    "attachments" to stringResource(R.string.quick_add_attachments),
    "fuel" to stringResource(R.string.field_fuel),
    "negotiation" to stringResource(R.string.field_negotiation),
    "discretionary" to stringResource(R.string.field_discretionary),
    "goal" to stringResource(R.string.field_goal)
)
