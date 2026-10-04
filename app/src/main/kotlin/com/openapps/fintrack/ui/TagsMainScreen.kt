/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later

 This program is free software; you can redistribute it and/or modify
 it under the terms of the GNU General Public License as published by
 the Free Software Foundation; either version 2 of the License, or
 (at your option) any later version.

 This program is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.
 */

package com.openapps.fintrack.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.Tag
import com.openapps.fintrack.data.TransactionWithDetails
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagsMainScreen(
    viewModel: ExpenseViewModel,
    onNavigate: (String) -> Unit,
    onBack: () -> Unit
) {
    var selectedTagForTxns by remember { mutableStateOf<Tag?>(null) }
    var selectedTagTxnsList by remember { mutableStateOf<List<TransactionWithDetails>>(emptyList()) }

    if (viewModel.selectedTransactionDetail != null) {
        BackHandler { viewModel.selectedTransactionDetail = null }
        AddTransactionScreen(
            viewModel = viewModel,
            onBack = { viewModel.selectedTransactionDetail = null },
            onNavigate = {},
            readOnly = true
        )
        return
    }

    if (selectedTagForTxns != null) {
        BackHandler { selectedTagForTxns = null }
        TransactionListOverlay(
            title = "${selectedTagForTxns?.name}",
            transactions = selectedTagTxnsList,
            viewModel = viewModel,
            onBack = { selectedTagForTxns = null }
        )
        return
    }

    val allTags by viewModel.getAllTags().collectAsState(initial = emptyList())
    val allTransactions by viewModel.allTransactions.collectAsState(initial = emptyList())

    var selectedPeriod by remember { mutableStateOf("MTD") }
    var startDate by remember { mutableStateOf(LocalDate.now().withDayOfMonth(1).format(DateTimeFormatter.ISO_DATE)) }
    var endDate by remember { mutableStateOf(LocalDate.now().format(DateTimeFormatter.ISO_DATE)) }
    var showCustomDateDialog by remember { mutableStateOf(false) }

    fun updatePeriod(period: String) {
        selectedPeriod = period
        val today = LocalDate.now()
        when (period) {
            "MTD" -> {
                startDate = today.withDayOfMonth(1).format(DateTimeFormatter.ISO_DATE)
                endDate = today.format(DateTimeFormatter.ISO_DATE)
            }
            "Last Month" -> {
                val lm = today.minusMonths(1)
                startDate = lm.withDayOfMonth(1).format(DateTimeFormatter.ISO_DATE)
                endDate = lm.with(TemporalAdjusters.lastDayOfMonth()).format(DateTimeFormatter.ISO_DATE)
            }
            "YTD" -> {
                startDate = today.with(TemporalAdjusters.firstDayOfYear()).format(DateTimeFormatter.ISO_DATE)
                endDate = today.format(DateTimeFormatter.ISO_DATE)
            }
            "Last Year" -> {
                val ly = today.minusYears(1)
                startDate = ly.with(TemporalAdjusters.firstDayOfYear()).format(DateTimeFormatter.ISO_DATE)
                endDate = ly.with(TemporalAdjusters.lastDayOfYear()).format(DateTimeFormatter.ISO_DATE)
            }
            "All Time" -> {
                startDate = "2000-01-01"
                endDate = today.format(DateTimeFormatter.ISO_DATE)
            }
            "Custom" -> {
                showCustomDateDialog = true
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.menu_tags)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.btn_back))
                    }
                },
                actions = {
                    TextButton(onClick = { onNavigate("manage_tags") }) {
                        Text(
                            stringResource(R.string.title_manage_tags),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
    
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("MTD", "Last Month", "YTD", "Last Year", "All Time", "Custom").forEach { period ->
                        FilterChip(
                            selected = selectedPeriod == period,
                            onClick = { updatePeriod(period) },
                            label = { Text(period) }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "$startDate  to  $endDate",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray
                )
            }

            Divider()

            val enabledTags = allTags.filter { it.isEnabled }
            if (enabledTags.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.msg_no_tags_found))
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    items(enabledTags) { tag ->
                        val tagTxns = remember(allTransactions, tag.id, startDate, endDate) {
                            allTransactions.filter { t ->
                                val date = t.transaction.date
                                if (date < startDate || date > endDate) return@filter false
                                val tagIds = t.transaction.tags?.split(",")?.mapNotNull { it.trim().toIntOrNull() } ?: emptyList()
                                tagIds.contains(tag.id)
                            }
                        }

                        val expenseAmount = tagTxns.filter { it.categoryType == "expense" || (it.transaction.categoryId != null && it.categoryType != "income") }.sumOf { it.transaction.amount }
                        val incomeAmount = tagTxns.filter { it.categoryType == "income" }.sumOf { it.transaction.amount }
                        val transferOutAmount = tagTxns.filter { it.transaction.categoryId == null && it.transaction.toAccountId != null && it.categoryType != "income" }.sumOf { it.transaction.amount }
                        val transferInAmount = tagTxns.filter { it.transaction.categoryId == null && it.transaction.toAccountId != null && it.categoryType == "income" }.sumOf { it.transaction.amount }

                        TagSummaryCard(
                            tag = tag,
                            expenseAmount = expenseAmount,
                            incomeAmount = incomeAmount,
                            transferInAmount = transferInAmount,
                            transferOutAmount = transferOutAmount,
                            txnsCount = tagTxns.size,
                            viewModel = viewModel,
                            onClick = {
                                selectedTagForTxns = tag
                                selectedTagTxnsList = tagTxns
                            }
                        )
                    }
                }
            }
        }
    }

    if (showCustomDateDialog) {
        DateRangeFilterDialog(
            onDismiss = { showCustomDateDialog = false },
            onApply = { start, end ->
                startDate = start
                endDate = end
                selectedPeriod = "Custom"
                showCustomDateDialog = false
            }
        )
    }
}

@Composable
fun TagSummaryCard(
    tag: Tag,
    expenseAmount: Double,
    incomeAmount: Double,
    transferInAmount: Double,
    transferOutAmount: Double,
    txnsCount: Int,
    viewModel: ExpenseViewModel,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clickable { onClick() },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    tag.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "$txnsCount transaction${if (txnsCount != 1) "s" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(stringResource(R.string.label_expense), style = MaterialTheme.typography.labelSmall)
                    Text(
                        viewModel.formatAmount(expenseAmount),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (expenseAmount > 0) Color.Red else Color.Unspecified
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.label_income), style = MaterialTheme.typography.labelSmall)
                    Text(
                        viewModel.formatAmount(incomeAmount),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (incomeAmount > 0) Color(0xFF4CAF50) else Color.Unspecified
                    )
                }
            }

            if (transferInAmount > 0 || transferOutAmount > 0) {
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text(stringResource(R.string.label_transfer_out), style = MaterialTheme.typography.labelSmall)
                        Text(
                            viewModel.formatAmount(transferOutAmount),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(stringResource(R.string.label_transfer_in), style = MaterialTheme.typography.labelSmall)
                        Text(
                            viewModel.formatAmount(transferInAmount),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            val target = tag.targetNumber
            if (target != null && target > 0) {
                Spacer(Modifier.height(12.dp))
                Divider(color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.2f))
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.goal_target_amount), style = MaterialTheme.typography.labelSmall)
                    Text(viewModel.formatAmount(target), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                }
                val spent = expenseAmount
                val progress = (spent / target).toFloat().coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = progress,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    color = if (progress >= 1f) Color.Red else MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
