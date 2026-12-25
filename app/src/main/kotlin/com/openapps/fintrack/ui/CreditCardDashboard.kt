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

import com.openapps.fintrack.ui.theme.finColors
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.openapps.fintrack.R
import com.openapps.fintrack.data.Account
import com.openapps.fintrack.data.TransactionWithDetails
import com.openapps.fintrack.domain.model.calculateCcCycle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.*

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun CreditCardDashboard(viewModel: ExpenseViewModel, onBack: () -> Unit, isEmbedded: Boolean = false, onNavigate: ((String) -> Unit)? = null) {
    val accounts by viewModel.getEnabledAccounts().collectAsState(initial = emptyList())
    val minorHeads by viewModel.getAllMinorHeads().collectAsState(initial = emptyList())
    val allMajorHeads by viewModel.getAllMajorHeads().collectAsState(initial = emptyList())
    val allTransactions by viewModel.allTransactions.collectAsState(initial = emptyList())

    val ccMajorId = remember(allMajorHeads) { allMajorHeads.find { it.name.contains("Credit Card", ignoreCase = true) }?.id ?: 8 }
    val ccAccounts = remember(accounts, minorHeads, ccMajorId) {
        accounts.filter { acc ->
            val minor = minorHeads.find { it.id == acc.minorHeadId }
            minor?.majorHeadId == ccMajorId
        }
    }

    var selectedDetailTransactions by remember { mutableStateOf<List<TransactionWithDetails>?>(null) }
    var detailTitle by remember { mutableStateOf("") }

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

    if (selectedDetailTransactions != null) {
        BackHandler { selectedDetailTransactions = null }
        TransactionListOverlay(
            title = detailTitle,
            transactions = selectedDetailTransactions!!,
            viewModel = viewModel,
            onBack = { selectedDetailTransactions = null }
        )
        return
    }

    val pagerState = rememberPagerState(pageCount = { ccAccounts.size })

    Scaffold(
        topBar = {
            if (!isEmbedded) {
                TopAppBar(
                    title = { Text(stringResource(R.string.menu_credit_cards)) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.btn_back)) } }
                )
            }
        }
    ) { padding ->
        val contentPadding = if (isEmbedded) PaddingValues(0.dp) else padding
        if (ccAccounts.isEmpty()) {
            Box(Modifier.padding(contentPadding).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.msg_no_cc_accounts))
            }
        } else {
            Column(modifier = Modifier.padding(contentPadding).fillMaxSize().verticalScroll(rememberScrollState())) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    pageSpacing = 16.dp
                ) { page ->
                    val account = ccAccounts[page]
                    CCSummaryCard(
                        account = account,
                        viewModel = viewModel,
                        allTransactions = allTransactions,
                        onShowBilled = { txns, title -> selectedDetailTransactions = txns; detailTitle = title },
                        onShowUnbilled = { txns, title -> selectedDetailTransactions = txns; detailTitle = title },
                        onPayBill = onNavigate?.let { nav -> { amount: Double ->
                            viewModel.prepareCardPayment(account, amount, allTransactions)
                            nav("add_transaction")
                        } }
                    )
                }

                Spacer(Modifier.height(24.dp))

                val currentAccount = ccAccounts[pagerState.currentPage]
                CCExpenseAnalysis(
                    account = currentAccount,
                    viewModel = viewModel,
                    allTransactions = allTransactions,
                    onCategoryClick = { txns, title -> selectedDetailTransactions = txns; detailTitle = title }
                )
                
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
fun CCSummaryCard(
    account: Account,
    viewModel: ExpenseViewModel,
    allTransactions: List<TransactionWithDetails>,
    onShowBilled: (List<TransactionWithDetails>, String) -> Unit,
    onShowUnbilled: (List<TransactionWithDetails>, String) -> Unit,
    onPayBill: ((Double) -> Unit)? = null
) {
    val today = LocalDate.now()
    val transactionsLabel = stringResource(R.string.menu_transactions)
    val billedLabel = stringResource(R.string.title_billed_transactions)
    val unbilledLabel = stringResource(R.string.title_unbilled_transactions)
    
    val todayStr = today.format(DateTimeFormatter.ISO_DATE)
    val opening = account.openingBalanceMinorUnits?.let { it / 100.0 } ?: account.openingBalance
    fun signedOnCard(t: TransactionWithDetails): Double = when {
        t.transaction.reconciliationStatus.equals("VOID", true) -> 0.0
        t.transaction.toAccountId == account.id -> t.transaction.amount
        t.transaction.accountId == account.id && t.categoryType == "income" -> t.transaction.amount
        t.transaction.accountId == account.id -> -t.transaction.amount
        else -> 0.0
    }
    val cardTxns = allTransactions.filter { (it.transaction.accountId == account.id || it.transaction.toAccountId == account.id) && it.transaction.date <= todayStr }
    val currentBalance = opening + cardTxns.sumOf { signedOnCard(it) }

    val startDay = account.billingCycleStart?.toIntOrNull()
    val endDay = account.billingCycleEnd?.toIntOrNull()
    val daysPost = account.paymentDueDate?.toIntOrNull() ?: 20

    val dateKey = today.format(DateTimeFormatter.ofPattern("yyyy-MM"))
    val isPaid = viewModel.dismissedCcAlertIds.contains("${account.id}_$dateKey")

    val cycleInfo = calculateCcCycle(today, startDay, endDay, daysPost, isPaid)
    val currentCycleStart = cycleInfo.currentCycleStart
    val currentCycleEnd = cycleInfo.currentCycleEnd
    val lastCycleStart = cycleInfo.lastCycleStart
    val lastCycleEnd = cycleInfo.lastCycleEnd
    val nextDueDate = cycleInfo.nextDueDate

    val lastEndStr = lastCycleEnd.format(DateTimeFormatter.ISO_DATE)
    val lastStartStr = lastCycleStart.format(DateTimeFormatter.ISO_DATE)

    val billedTransactions = cardTxns.filter { it.transaction.date in lastStartStr..lastEndStr }
    val billedAmount = opening + cardTxns.filter { it.transaction.date <= lastEndStr }.sumOf { signedOnCard(it) }

    val isPayment: (TransactionWithDetails) -> Boolean = { t -> t.transaction.toAccountId == account.id && t.transaction.categoryId == null }
    val paymentsAfterCycle = cardTxns.filter { it.transaction.date > lastEndStr && isPayment(it) }
    val lastPaidAmount = paymentsAfterCycle.sumOf { it.transaction.amount }
    val lastPaidDate = paymentsAfterCycle.maxByOrNull { it.transaction.date }?.transaction?.date

    val unbilledTransactions = cardTxns.filter { it.transaction.date > lastEndStr && !isPayment(it) }
    val unbilledAmount = unbilledTransactions.sumOf { signedOnCard(it) }

    val billLeftToPay = (-billedAmount - lastPaidAmount).coerceAtLeast(0.0)

    val totalLimit = account.creditLimit ?: 0.0
    val availableLimit = totalLimit - Math.abs(currentBalance)

    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp).clickable { onShowBilled(billedTransactions + unbilledTransactions, account.name + " " + transactionsLabel) }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(account.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("${currentCycleStart.format(DateTimeFormatter.ofPattern("dd MMM"))} - ${currentCycleEnd.format(DateTimeFormatter.ofPattern("dd MMM"))}", 
                     style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            }
            Spacer(Modifier.height(12.dp))
            
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(stringResource(R.string.label_total_due), style = MaterialTheme.typography.labelSmall)
                    Text(viewModel.formatAmount(currentBalance), style = MaterialTheme.typography.titleMedium, color = if (currentBalance < 0) Color.Red else Color.Unspecified)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.label_next_due), style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (isPaid) Icons.Default.CheckCircle else Icons.Outlined.CheckCircle, 
                            contentDescription = stringResource(R.string.label_mark_as_paid),
                            tint = if (isPaid) Color(0xFF4CAF50) else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp).clickable {
                                if (isPaid) {
                                    viewModel.toggleCcPaid(account.id, false)
                                } else {
                                    viewModel.dismissCcAlert(account.id)
                                }
                            }
                        )
                    }
                    Text(nextDueDate.toString(), style = MaterialTheme.typography.titleMedium)
                    val daysToDue = java.time.temporal.ChronoUnit.DAYS.between(today, nextDueDate)
                    if (!isPaid && daysToDue >= 0) {
                        Text(
                            if (daysToDue == 0L) stringResource(R.string.cc_due_today) else stringResource(R.string.cc_due_in_days, daysToDue.toInt()),
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                            color = if (daysToDue <= 3) MaterialTheme.finColors.over else MaterialTheme.finColors.muted
                        )
                    }
                }
            }

            val toPay = when {
                !isPaid && billLeftToPay > 0.005 -> billLeftToPay
                currentBalance < 0 -> -currentBalance
                else -> 0.0
            }
            if (onPayBill != null && toPay > 0.005) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = { onPayBill(toPay) }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
                    Text(stringResource(R.string.cc_pay_bill, viewModel.formatAmount(toPay)))
                }
            }

            if (lastPaidAmount > 0) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.label_last_paid_colon, viewModel.formatAmount(lastPaidAmount)) + " (${lastPaidDate ?: ""})", 
                     style = MaterialTheme.typography.labelSmall, color = Color(0xFF4CAF50))
                if (billedAmount < -0.005) Text(
                    if (billLeftToPay > 0.005) stringResource(R.string.cc_bill_left_to_pay, viewModel.formatAmount(billLeftToPay)) else stringResource(R.string.cc_bill_fully_paid),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (billLeftToPay > 0.005) MaterialTheme.finColors.warning else Color(0xFF4CAF50)
                )
            }
            
            Spacer(Modifier.height(12.dp))
            Divider(color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.2f))
            Spacer(Modifier.height(12.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.clickable { onShowBilled(billedTransactions, billedLabel) }) {
                    Text(stringResource(R.string.label_billed), style = MaterialTheme.typography.labelSmall)
                    Text(viewModel.formatAmount(billedAmount), style = MaterialTheme.typography.bodyLarge, color = if (billedAmount < 0) Color.Red else Color.Unspecified)
                }
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.clickable { onShowUnbilled(unbilledTransactions, unbilledLabel) }) {
                    Text(stringResource(R.string.label_unbilled), style = MaterialTheme.typography.labelSmall)
                    Text(viewModel.formatAmount(unbilledAmount), style = MaterialTheme.typography.bodyLarge, color = if (unbilledAmount < 0) Color.Red else Color.Unspecified)
                }
            }
            if (lastPaidAmount > 0.005) {
                Text(
                    stringResource(R.string.cc_due_breakdown, viewModel.formatAmount(billedAmount), viewModel.formatAmount(lastPaidAmount), viewModel.formatAmount(unbilledAmount), viewModel.formatAmount(currentBalance)),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)
                )
            }

            Spacer(Modifier.height(12.dp))
            
            Text(stringResource(R.string.label_credit_limit), style = MaterialTheme.typography.labelSmall)
            LinearProgressIndicator(
                progress = if (totalLimit > 0) (availableLimit / totalLimit).toFloat().coerceIn(0f, 1f) else 0f,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                color = if (availableLimit < totalLimit * 0.2) Color.Red else MaterialTheme.colorScheme.primary
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.label_available_colon, viewModel.formatAmount(availableLimit)), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.label_total_colon, viewModel.formatAmount(totalLimit)), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun CCExpenseAnalysis(
    account: Account,
    viewModel: ExpenseViewModel,
    allTransactions: List<TransactionWithDetails>,
    onCategoryClick: (List<TransactionWithDetails>, String) -> Unit
) {
    val lastBilledLabel = stringResource(R.string.label_last_billed)
    val unbilledLabel = stringResource(R.string.label_unbilled)
    val bothLabel = stringResource(R.string.label_both)
    val expenseLabel = stringResource(R.string.label_expense)
    val uncategorizedLabel = stringResource(R.string.label_uncategorized)
    var analysisMode by remember(account.id) { mutableStateOf(lastBilledLabel) }
    var menuExpanded by remember { mutableStateOf(false) }

    val today = LocalDate.now()
    val endDay = account.billingCycleEnd?.toIntOrNull()
    val startDay = account.billingCycleStart?.toIntOrNull()

    val cycleInfo = calculateCcCycle(today, startDay, endDay, 20)
    val lastCycleStart = cycleInfo.lastCycleStart
    val lastCycleEnd = cycleInfo.lastCycleEnd
    val currentCycleStart = cycleInfo.currentCycleStart

    val filteredTransactions = remember(analysisMode, account.id, allTransactions, lastCycleStart, lastCycleEnd, currentCycleStart) {
        allTransactions.filter { t ->
            val isAccMatch = (t.transaction.accountId == account.id || t.transaction.toAccountId == account.id)
            val isExpense = t.categoryType == "expense"
            if (!isAccMatch || !isExpense) return@filter false

            val date = t.transaction.date
            val lastStartStr = lastCycleStart.format(DateTimeFormatter.ISO_DATE)
            val lastEndStr = lastCycleEnd.format(DateTimeFormatter.ISO_DATE)
            val currentStartStr = currentCycleStart.format(DateTimeFormatter.ISO_DATE)
            val todayStr = today.format(DateTimeFormatter.ISO_DATE)

            when (analysisMode) {
                lastBilledLabel -> date >= lastStartStr && date <= lastEndStr
                unbilledLabel -> date >= currentStartStr && date <= todayStr
                bothLabel -> date >= lastStartStr && date <= todayStr
                else -> false
            }
        }
    }

    val categorySummary = filteredTransactions
        .groupBy { it.categoryName ?: uncategorizedLabel }
        .mapValues { it.value.sumOf { t -> t.transaction.amount } }
        .toList()
        .sortedByDescending { it.second }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.title_expense_analysis), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            
            Box {
                TextButton(onClick = { menuExpanded = true }) {
                    Text(analysisMode)
                    Icon(Icons.Default.ArrowDropDown, null)
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    listOf(lastBilledLabel, unbilledLabel, bothLabel).forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode) },
                            onClick = {
                                analysisMode = mode
                                menuExpanded = false
                            }
                        )
                    }
                }
            }
        }
        
        Spacer(Modifier.height(16.dp))

        if (categorySummary.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                PieChart(data = categorySummary, colors = emptyList()) 
            }
            
            Spacer(Modifier.height(16.dp))
            
            val chartColors = listOf(
                Color(0xFFf44336), Color(0xFFE91E63), Color(0xFF9C27B0), Color(0xFF673AB7),
                Color(0xFF3F51B5), Color(0xFF2196F3), Color(0xFF03A9F4), Color(0xFF00BCD4),
                Color(0xFF009688), Color(0xFF4CAF50), Color(0xFF8BC34A), Color(0xFFCDDC39),
                Color(0xFFFFEB3B), Color(0xFFFFC107), Color(0xFFFF9800), Color(0xFFFF5722)
            )

            categorySummary.forEachIndexed { i, pair ->
                val (cat, amount) = pair
                val total = categorySummary.sumOf { it.second }
                val percent = if (total > 0) (amount / total * 100).toInt() else 0
                
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { 
                        val filtered = filteredTransactions.filter { it.categoryName == cat }
                        onCategoryClick(filtered, "$cat $expenseLabel ($analysisMode)")
                    }.padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(chartColors[i % chartColors.size], shape = MaterialTheme.shapes.extraSmall))
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(cat, style = MaterialTheme.typography.bodyLarge)
                            Text("$percent%", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        }
                    }
                    Text(viewModel.formatAmount(amount), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                }
                Divider(modifier = Modifier.alpha(0.5f))
            }
        } else {
            Text(stringResource(R.string.msg_no_expenses_recorded, analysisMode), modifier = Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
        }
    }
}

internal fun ExpenseViewModel.prepareCardPayment(card: Account, amount: Double, txns: List<TransactionWithDetails>) {
    val payer = txns.filter { it.transaction.toAccountId == card.id && it.transaction.accountId != card.id }
        .maxByOrNull { it.transaction.date + " " + it.transaction.time }?.transaction?.accountId
    val now = java.time.LocalDateTime.now()
    selectedTransactionDetail = null
    draftTransaction = DraftTransaction(
        type = "transfer",
        amount = plainNumber(amount),
        note = card.name,
        date = now.toLocalDate().toString(),
        time = String.format(java.util.Locale.US, "%02d:%02d", now.hour, now.minute),
        accountId = payer,
        toAccountId = card.id,
        categoryId = null,
        selectedTagIds = emptyList()
    )
}
