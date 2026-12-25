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

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.isFutureSubscription
import com.openapps.fintrack.data.subscriptionAnchor
import com.openapps.fintrack.data.AmortizationRow
import com.openapps.fintrack.data.Loan
import com.openapps.fintrack.data.LoanCalculator
import com.openapps.fintrack.data.TransactionWithDetails
import com.openapps.fintrack.domain.model.SubscriptionSuggestion
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SubscriptionDashboard(viewModel: ExpenseViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit, isEmbedded: Boolean = false) {
    val localContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        val workRequest = androidx.work.OneTimeWorkRequestBuilder<com.openapps.fintrack.data.CcAlertWorker>().build()
        androidx.work.WorkManager.getInstance(localContext).enqueue(workRequest)
        viewModel.triggerRefresh()
    }

    val allTransactions by viewModel.allTransactions.collectAsState(initial = emptyList())
    val subscriptionStatuses by viewModel.getAllSubscriptionStatuses().collectAsState(initial = emptyList())
    val activeLoans by viewModel.activeLoans.collectAsState(initial = emptyList())
    val masterSubscriptions by viewModel.getAllSubscriptionsMaster().collectAsState(initial = emptyList())
    
    val subscriptions = remember(allTransactions, viewModel.dismissedCcAlertIds, subscriptionStatuses, masterSubscriptions) {
        val today = LocalDate.now()
        val dateKey = today.format(DateTimeFormatter.ofPattern("yyyy-MM"))
        
        val statuses = runBlocking { viewModel.getAllSubscriptionStatuses().first() }

        fun addFreqUnit(date: LocalDate, freq: Int, unit: String): LocalDate {
            return when (unit.uppercase()) {
                "DAYS", "DAY" -> date.plusDays(freq.toLong())
                "WEEKS", "WEEK" -> date.plusWeeks(freq.toLong())
                "YEARS", "YEAR" -> date.plusYears(freq.toLong())
                "WHEN_NEEDED" -> date
                else -> date.plusMonths(freq.toLong())
            }
        }

        val fromTxns = allTransactions.filter { !it.transaction.subName.isNullOrBlank() }
            .groupBy { (it.transaction.subName ?: "") to (it.transaction.categoryId == null && it.transaction.toAccountId != null) }
            .map { (key, txns) ->
                val (name, isTransfer) = key
                val sortedTxns = txns.sortedByDescending { it.transaction.date }
                val lastTxn = txns.maxBy { it.subscriptionAnchor }
                val master = masterSubscriptions.find { it.name.equals(name, ignoreCase = true) }
                val freq = master?.frequency ?: lastTxn.transaction.subFrequency ?: 1
                val freqUnit = master?.frequencyUnit ?: lastTxn.transaction.subFrequencyUnit ?: "MONTHS"
                
                val lastDate = try { LocalDate.parse(lastTxn.subscriptionAnchor) } catch (e: Exception) { today }
                var nextDue = addFreqUnit(lastDate, freq, freqUnit)
                
                val isPaid = viewModel.dismissedCcAlertIds.contains("SUB_${name}_$dateKey")
                if (isPaid && freqUnit.uppercase() != "WHEN_NEEDED") {
                    nextDue = addFreqUnit(nextDue, freq, freqUnit)
                }
                
                val totalPaid = txns.sumOf { it.transaction.amount }
                val status = statuses.find { it.subName == name }
                val isStopped = status?.isStopped ?: false
                val isDeleted = status?.isDeleted ?: master?.isDeleted ?: false
                val isAutoRecord = status?.isAutoRecordEnabled ?: true
                
                SubscriptionInfo(
                    name = name,
                    amount = lastTxn.transaction.amount,
                    frequency = freq,
                    frequencyUnit = freqUnit,
                    nextDueDate = nextDue,
                    totalPaid = totalPaid,
                    transactions = sortedTxns,
                    isPaidCurrentMonth = isPaid,
                    isStopped = isStopped,
                    isDeleted = isDeleted,
                    isTransfer = isTransfer,
                    isAutoRecordEnabled = isAutoRecord,
                    startsOn = if (lastTxn.isFutureSubscription(today)) lastDate else null
                )
            }

        val fromMaster = masterSubscriptions.filter { master -> fromTxns.none { it.name.equals(master.name, ignoreCase = true) } }
            .map { master ->
                val status = statuses.find { it.subName == master.name }
                SubscriptionInfo(
                    name = master.name,
                    amount = 0.0,
                    frequency = master.frequency,
                    frequencyUnit = master.frequencyUnit ?: "MONTHS",
                    nextDueDate = today,
                    totalPaid = 0.0,
                    transactions = emptyList(),
                    isPaidCurrentMonth = false,
                    isStopped = status?.isStopped ?: false,
                    isDeleted = status?.isDeleted ?: master.isDeleted,
                    isTransfer = master.isTransfer,
                    isAutoRecordEnabled = status?.isAutoRecordEnabled ?: false
                )
            }
        
        (fromTxns + fromMaster)
            .filter { !it.isDeleted }
            .sortedWith(compareBy<SubscriptionInfo> { it.isStopped }.thenBy { it.nextDueDate })
    }

    var selectedTabIndex by remember { mutableIntStateOf(0) }
    val tabTitles = listOf(stringResource(R.string.menu_subscriptions), stringResource(R.string.label_recurring_transfers), stringResource(R.string.label_loans))

    var selectedSubscriptionTxns by remember { mutableStateOf<List<TransactionWithDetails>?>(null) }
    var selectedLoanRepayments by remember { mutableStateOf<Long?>(null) }
    var detailTitle by remember { mutableStateOf("") }
    val context = LocalContext.current

    var showLoanTypeDialog by remember { mutableStateOf(false) }
    var loanCreateMode by remember { mutableStateOf<Boolean?>(null) } 

    var showAddSubscriptionDialog by remember { mutableStateOf(false) }
    var newSubName by remember { mutableStateOf("") }
    var newSubFreq by remember { mutableStateOf("1") }
    var newSubNotes by remember { mutableStateOf("") }
    var newSubFreqUnit by remember { mutableStateOf("MONTHS") }
    var newSubCustomFreqChecked by remember { mutableStateOf(false) }
    var addUnitDropdownExpanded by remember { mutableStateOf(false) }

    var showDeleteConfirmSub by remember { mutableStateOf<SubscriptionInfo?>(null) }
    var showModifySub by remember { mutableStateOf<SubscriptionInfo?>(null) }

    var selectedLoanForSchedule by remember { mutableStateOf<Loan?>(null) }
    var calcSchedule by remember { mutableStateOf<List<AmortizationRow>?>(null) }
    var showLoanContextMenu by remember { mutableStateOf<Loan?>(null) }
    var showCatchupDialog by remember { mutableStateOf<Loan?>(null) }
    var showLoanDeleteConfirm by remember { mutableStateOf<Loan?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
        onResult = { uri ->
            uri?.let { uriVal ->
                selectedSubscriptionTxns?.let { data ->
                    exportToUri(context, data, "CSV", uriVal)
                }
            }
        }
    )

    if (selectedLoanForSchedule != null) {
        val loan = selectedLoanForSchedule!!
        val schedule = remember(loan) {
            val multiplier = when(loan.frequency) {
                "MONTHLY" -> 12.0
                "QUARTERLY" -> 4.0
                "HALF_YEARLY" -> 2.0
                "YEARLY" -> 1.0
                else -> 12.0
            }
            val periodicRate = loan.interestRateAnnual / multiplier
            
            LoanCalculator.generateSchedule(
                principal = loan.principalAmount,
                periodicRatePercent = periodicRate,
                totalPeriods = loan.periodsTotal,
                installment = loan.installmentAmount,
                gapInterest = loan.gapInterest,
                firstRepaymentDate = Instant.ofEpochMilli(loan.firstRepaymentDate).atZone(ZoneId.systemDefault()).toLocalDate(),
                frequency = loan.frequency
            )
        }
        
        BackHandler { selectedLoanForSchedule = null }
        AmortizationScheduleOverlay(
            title = "Schedule: ${loan.name}",
            schedule = schedule,
            viewModel = viewModel,
            onBack = { selectedLoanForSchedule = null }
        )
        return
    }

    if (calcSchedule != null) {
        BackHandler { calcSchedule = null }
        AmortizationScheduleOverlay(
            title = stringResource(R.string.title_loan_calculator),
            schedule = calcSchedule!!,
            viewModel = viewModel,
            onBack = { calcSchedule = null }
        )
        return
    }

    if (showLoanContextMenu != null) {
        val loan = showLoanContextMenu!!
        AlertDialog(
            onDismissRequest = { showLoanContextMenu = null },
            title = { Text(loan.name) },
            text = { Text(stringResource(R.string.msg_select_option_loan)) },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { selectedLoanForSchedule = loan; showLoanContextMenu = null }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.btn_see_schedule))
                    }
                    Button(onClick = { showCatchupDialog = loan; showLoanContextMenu = null }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.btn_catchup_entries))
                    }
                    Button(
                        onClick = { showLoanDeleteConfirm = loan; showLoanContextMenu = null },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(stringResource(R.string.btn_delete) + " " + stringResource(R.string.label_loan))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showLoanContextMenu = null }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    if (showLoanDeleteConfirm != null) {
        val loan = showLoanDeleteConfirm!!
        AlertDialog(
            onDismissRequest = { showLoanDeleteConfirm = null },
            title = { Text(stringResource(R.string.title_delete_notebook)) },
            text = { Text(stringResource(R.string.msg_delete_loan_desc)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteLoan(loan)
                        showLoanDeleteConfirm = null
                        showMessage(context, context.getString(R.string.msg_loan_deleted))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.btn_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLoanDeleteConfirm = null }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    if (showCatchupDialog != null) {
        val loan = showCatchupDialog!!
        val pendingDates = remember(loan) { viewModel.getPendingLoanDates(loan) }
        
        AlertDialog(
            onDismissRequest = { showCatchupDialog = null },
            title = { Text(stringResource(R.string.title_catchup_loan_entries)) },
            text = {
                Column {
                    if (pendingDates.isEmpty()) {
                        Text(stringResource(R.string.msg_no_pending_loan_entries))
                    } else {
                        Text(stringResource(R.string.msg_pending_loan_periods, pendingDates.size))
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.height(150.dp).fillMaxWidth()) {
                            LazyColumn {
                                items(pendingDates) { date ->
                                    Text("• ${date.format(DateTimeFormatter.ofPattern("dd MMM yyyy"))}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.msg_record_entries_now), style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                if (pendingDates.isNotEmpty()) {
                    Button(onClick = {
                        viewModel.catchupLoanEntries(loan.id)
                        showCatchupDialog = null
                        showMessage(context, context.getString(R.string.msg_recorded_n_entries, pendingDates.size))
                    }) {
                        Text(stringResource(R.string.btn_record))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showCatchupDialog = null }) {
                    Text(if (pendingDates.isEmpty()) stringResource(R.string.btn_ok) else stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    if (loanCreateMode != null) {
        AddLoanScreen(viewModel = viewModel, onBack = { loanCreateMode = null }, onNavigate = onNavigate, isNewMode = loanCreateMode!!)
        return
    }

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

    if (selectedLoanRepayments != null) {
        val loanId = selectedLoanRepayments!!
        val repayments by viewModel.getRepaymentsForLoan(loanId).collectAsState(initial = emptyList())
        BackHandler { selectedLoanRepayments = null }
        
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.title_loan_payments, detailTitle)) },
                    navigationIcon = { IconButton(onClick = { selectedLoanRepayments = null }) { Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.btn_back)) } }
                )
            }
        ) { padding ->
            if (repayments.isEmpty()) {
                Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.msg_no_payments_recorded))
                }
            } else {
                LazyColumn(modifier = Modifier.padding(padding).fillMaxSize()) {
                    items(repayments) { item ->
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.label_payment_of, viewModel.formatAmount(item.amountPaid))) },
                            supportingContent = { 
                                Text(stringResource(R.string.label_principal) + ": ${viewModel.formatAmount(item.principalPortion)} | " + stringResource(R.string.label_interest_colon_val, viewModel.formatAmount(item.interestPortion)) + "\n" + stringResource(R.string.label_date_colon) + "${Instant.ofEpochMilli(item.paymentDate).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd MMM yyyy"))}")
                            },
                            trailingContent = { if (item.isScheduled) Icon(Icons.Default.PauseCircle, stringResource(R.string.label_scheduled)) }
                        )
                        Divider()
                    }
                }
            }
        }
        return
    }

    if (selectedSubscriptionTxns != null) {
        val currentTxns = selectedSubscriptionTxns!!
        BackHandler { selectedSubscriptionTxns = null }
        
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(detailTitle) },
                    navigationIcon = { IconButton(onClick = { selectedSubscriptionTxns = null }) { Icon(Icons.Default.ArrowBack, stringResource(R.string.btn_back)) } },
                    actions = {
                        IconButton(onClick = { 
                            exportLauncher.launch("subscription_${detailTitle.replace(" ", "_")}.csv")
                        }) {
                            Icon(Icons.Default.FileDownload, "Export")
                        }
                    }
                )
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { padding ->
            LazyColumn(modifier = Modifier.padding(padding).fillMaxSize()) {
                items(currentTxns) { item ->
                    Box(modifier = Modifier.clickable { viewModel.selectedTransactionDetail = item }.padding(16.dp)) {
                        TransactionRow(detail = item, viewModel = viewModel, showTxnNumber = false)
                    }
                    Divider(modifier = Modifier.alpha(0.5f))
                }
            }
        }
        return
    }

    if (showLoanTypeDialog) {
        AlertDialog(
            onDismissRequest = { showLoanTypeDialog = false },
            title = { Text(stringResource(R.string.label_loan)) },
            text = { Text(stringResource(R.string.msg_add_loan_ask)) },
            confirmButton = {
                Button(onClick = { loanCreateMode = true; showLoanTypeDialog = false }) { Text(stringResource(R.string.title_new_loan)) }
            },
            dismissButton = {
                OutlinedButton(onClick = { loanCreateMode = false; showLoanTypeDialog = false }) { Text(stringResource(R.string.title_add_existing_loan)) }
            }
        )
    }

    if (showAddSubscriptionDialog) {
        val subLabel = stringResource(R.string.label_subscription)
        val recTransLabel = stringResource(R.string.label_recurring_transfers)
        val unitOptions = listOf(
            "MONTHS" to stringResource(R.string.label_unit_months),
            "DAYS" to stringResource(R.string.label_unit_days),
            "WEEKS" to stringResource(R.string.label_unit_weeks),
            "YEARS" to stringResource(R.string.label_unit_years),
            "WHEN_NEEDED" to stringResource(R.string.label_when_needed)
        )

        AlertDialog(
            onDismissRequest = { showAddSubscriptionDialog = false },
            title = { Text(stringResource(R.string.btn_add) + " ${if (selectedTabIndex == 0) subLabel else recTransLabel}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newSubName,
                        onValueChange = { newSubName = it },
                        label = { Text(stringResource(R.string.label_name)) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = newSubCustomFreqChecked,
                            onCheckedChange = { 
                                newSubCustomFreqChecked = it
                                if (!it) newSubFreqUnit = "MONTHS"
                            }
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.label_custom_frequency), style = MaterialTheme.typography.bodyMedium)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = newSubFreq,
                            onValueChange = { newSubFreq = it },
                            label = { Text(stringResource(R.string.label_frequency)) },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                            enabled = newSubFreqUnit != "WHEN_NEEDED",
                            modifier = Modifier.weight(1f)
                        )

                        if (newSubCustomFreqChecked) {
                            Box(modifier = Modifier.weight(1f)) {
                                OutlinedButton(
                                    onClick = { addUnitDropdownExpanded = true },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(unitOptions.find { it.first == newSubFreqUnit }?.second ?: newSubFreqUnit)
                                }
                                DropdownMenu(
                                    expanded = addUnitDropdownExpanded,
                                    onDismissRequest = { addUnitDropdownExpanded = false }
                                ) {
                                    unitOptions.forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(option.second) },
                                            onClick = {
                                                newSubFreqUnit = option.first
                                                if (option.first == "WHEN_NEEDED") {
                                                    newSubFreq = ""
                                                }
                                                addUnitDropdownExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = newSubNotes,
                        onValueChange = { newSubNotes = it },
                        label = { Text(stringResource(R.string.label_notes)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (newSubName.isNotBlank()) {
                        viewModel.saveSubscriptionMaster(
                            name = newSubName,
                            frequency = if (newSubFreqUnit == "WHEN_NEEDED") 0 else (newSubFreq.toIntOrNull() ?: 1),
                            frequencyUnit = newSubFreqUnit,
                            note = newSubNotes,
                            isTransfer = selectedTabIndex == 1
                        )
                        showAddSubscriptionDialog = false
                        newSubName = ""
                        newSubFreq = "1"
                        newSubFreqUnit = "MONTHS"
                        newSubCustomFreqChecked = false
                        newSubNotes = ""
                    }
                }) { Text(stringResource(R.string.btn_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showAddSubscriptionDialog = false }) { Text(stringResource(R.string.btn_cancel)) }
            }
        )
    }

    if (showDeleteConfirmSub != null) {
        val subToDelete = showDeleteConfirmSub!!
        AlertDialog(
            onDismissRequest = { showDeleteConfirmSub = null },
            title = { Text(stringResource(R.string.title_delete_subscription)) },
            text = { Text(stringResource(R.string.msg_confirm_delete_subscription, subToDelete.name)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteSubscriptionTracker(subToDelete.name)
                        showDeleteConfirmSub = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.btn_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmSub = null }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    if (showModifySub != null) {
        val subToModify = showModifySub!!
        var modName by remember(subToModify) { mutableStateOf(subToModify.name) }
        var modFreqNum by remember(subToModify) { mutableStateOf(if (subToModify.frequencyUnit == "WHEN_NEEDED") "" else subToModify.frequency.toString()) }
        var modFreqUnit by remember(subToModify) { mutableStateOf(subToModify.frequencyUnit) }
        var modCustomFreqChecked by remember(subToModify) { mutableStateOf(subToModify.frequencyUnit != "MONTHS") }
        var unitDropdownExpanded by remember { mutableStateOf(false) }

        val unitOptions = listOf(
            "MONTHS" to stringResource(R.string.label_unit_months),
            "DAYS" to stringResource(R.string.label_unit_days),
            "WEEKS" to stringResource(R.string.label_unit_weeks),
            "YEARS" to stringResource(R.string.label_unit_years),
            "WHEN_NEEDED" to stringResource(R.string.label_when_needed)
        )

        AlertDialog(
            onDismissRequest = { showModifySub = null },
            title = { Text(if (subToModify.isTransfer) stringResource(R.string.title_modify_recurring_transfer) else stringResource(R.string.title_modify_subscription)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = modName,
                        onValueChange = { modName = it },
                        label = { Text(stringResource(R.string.label_name)) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = modCustomFreqChecked,
                            onCheckedChange = { 
                                modCustomFreqChecked = it
                                if (!it) modFreqUnit = "MONTHS"
                            }
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.label_custom_frequency), style = MaterialTheme.typography.bodyMedium)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = modFreqNum,
                            onValueChange = { modFreqNum = it },
                            label = { Text(stringResource(R.string.label_frequency)) },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                            enabled = modFreqUnit != "WHEN_NEEDED",
                            modifier = Modifier.weight(1f)
                        )

                        if (modCustomFreqChecked) {
                            Box(modifier = Modifier.weight(1f)) {
                                OutlinedButton(
                                    onClick = { unitDropdownExpanded = true },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(unitOptions.find { it.first == modFreqUnit }?.second ?: modFreqUnit)
                                }
                                DropdownMenu(
                                    expanded = unitDropdownExpanded,
                                    onDismissRequest = { unitDropdownExpanded = false }
                                ) {
                                    unitOptions.forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(option.second) },
                                            onClick = {
                                                modFreqUnit = option.first
                                                if (option.first == "WHEN_NEEDED") {
                                                    modFreqNum = ""
                                                }
                                                unitDropdownExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (modName.isNotBlank()) {
                            val freqVal = modFreqNum.toIntOrNull() ?: 1
                            viewModel.updateSubscriptionMasterAndTxns(
                                oldName = subToModify.name,
                                newName = modName,
                                frequency = if (modFreqUnit == "WHEN_NEEDED") 0 else freqVal,
                                frequencyUnit = modFreqUnit,
                                note = null,
                                isTransfer = subToModify.isTransfer
                            )
                            showModifySub = null
                        }
                    }
                ) {
                    Text(stringResource(R.string.btn_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showModifySub = null }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    Scaffold(
        topBar = {
            if (!isEmbedded) {
                TopAppBar(
                    title = { Text(stringResource(R.string.title_recurring_payments)) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.btn_back)) } }
                )
            }
        },
        floatingActionButton = {
            if (!isEmbedded) {
                if (selectedTabIndex in 0..1) {
                    FloatingActionButton(onClick = { showAddSubscriptionDialog = true }) {
                        Icon(Icons.Default.Add, stringResource(R.string.btn_add_subscription))
                    }
                } else if (selectedTabIndex == 2) {
                    FloatingActionButton(onClick = { showLoanTypeDialog = true }) {
                        Icon(Icons.Default.Add, stringResource(R.string.title_add_loan))
                    }
                }
            }
        }
    ) { padding ->
        val contentPadding = if (isEmbedded) PaddingValues(0.dp) else padding
        val bottomPadding = if (isEmbedded) 88.dp else 16.dp
        Column(modifier = Modifier.padding(contentPadding)) {
            TabRow(selectedTabIndex = selectedTabIndex) {
                tabTitles.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        text = { Text(title) }
                    )
                }
            }

            when (selectedTabIndex) {
                0, 1 -> {
                    val filteredSubs = remember(subscriptions, selectedTabIndex) {
                        val showTransfers = selectedTabIndex == 1
                        subscriptions.filter { it.isTransfer == showTransfers }
                    }

                    if (filteredSubs.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.msg_no_active_loans))
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = bottomPadding)
                        ) {
                            item { SubscriptionCalendarCard(filteredSubs, viewModel) }
                            if (selectedTabIndex == 0) {
                                item { SubscriptionSuggestionsSection(viewModel) }
                            }
                            items(filteredSubs) { sub ->
                                SubscriptionCard(
                                    sub = sub,
                                    viewModel = viewModel,
                                    onClick = { selectedSubscriptionTxns = sub.transactions; detailTitle = sub.name },
                                    onModify = { showModifySub = sub },
                                    onDelete = { showDeleteConfirmSub = sub }
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }
                }
                2 -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = bottomPadding)
                    ) {
                        if (activeLoans.isEmpty()) {
                            item {
                                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                    Text(stringResource(R.string.msg_no_active_loans))
                                }
                            }
                        } else {
                            items(activeLoans) { loan ->
                                LoanCard(
                                    loan = loan,
                                    viewModel = viewModel,
                                    onClick = { selectedLoanRepayments = loan.id; detailTitle = loan.name },
                                    onLongClick = { showLoanContextMenu = loan }
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LoanCard(loan: Loan, viewModel: ExpenseViewModel, onClick: () -> Unit, onLongClick: () -> Unit) {
    val textColor = if (viewModel.currentTheme == "Light") Color.Black else Color.White

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        border = BorderStroke(2.dp, if (loan.loanType == "LENDING") Color.Green else Color.Red),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    loan.name, 
                    style = MaterialTheme.typography.titleLarge, 
                    fontWeight = FontWeight.Bold,
                    color = textColor
                )
                Text(
                    if (loan.loanType == "LENDING") stringResource(R.string.label_lending) else stringResource(R.string.label_borrowing),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (loan.loanType == "LENDING") Color.Green else Color.Red
                )
            }
            
            Spacer(Modifier.height(16.dp))
            
            Text(stringResource(R.string.label_outstanding_balance), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
            Text(
                viewModel.formatAmount(loan.outstandingBalance), 
                style = MaterialTheme.typography.headlineMedium, 
                fontWeight = FontWeight.ExtraBold, 
                color = textColor
            )
            
            Spacer(Modifier.height(12.dp))
            
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(stringResource(R.string.label_next_due_date), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                    Text(
                        Instant.ofEpochMilli(loan.nextDueDate).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd MMM yyyy")), 
                        style = MaterialTheme.typography.titleMedium,
                        color = textColor
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.label_installment), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                    Text(
                        viewModel.formatAmount(loan.installmentAmount), 
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = textColor
                    )
                }
            }
            
            Spacer(Modifier.height(8.dp))
            
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(stringResource(R.string.label_total_interest_paid), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                    Text(viewModel.formatAmount(loan.totalInterestPaid), style = MaterialTheme.typography.bodySmall, color = textColor)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.label_auto_record), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                    Switch(
                        checked = loan.isAutoRecordEnabled,
                        onCheckedChange = { viewModel.toggleLoanAutoRecord(loan, it) },
                        modifier = Modifier.scale(0.7f)
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.label_progress), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                    Text(stringResource(R.string.label_n_of_n_paid, loan.periodsPassed, loan.periodsTotal), style = MaterialTheme.typography.bodySmall, color = textColor)
                }
            }
            
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.msg_click_view_history), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
fun SubscriptionCard(
    sub: SubscriptionInfo,
    viewModel: ExpenseViewModel,
    onClick: () -> Unit,
    onModify: () -> Unit,
    onDelete: () -> Unit
) {
    val textColor = if (viewModel.currentTheme == "Light") Color.Black else Color.White

    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = if (sub.isStopped) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f) 
                            else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        sub.name + (if (sub.isStopped) stringResource(R.string.label_stopped_suffix) else ""), 
                        style = MaterialTheme.typography.headlineSmall, 
                        fontWeight = FontWeight.Bold,
                        color = if (sub.isStopped) textColor.copy(alpha = 0.6f) else textColor
                    )
                    sub.startsOn?.let { starts ->
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Schedule, null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    stringResource(
                                        R.string.label_future_subscription_starts,
                                        starts.format(DateTimeFormatter.ofPattern("dd MMM yyyy"))
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onModify) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(R.string.title_modify_subscription),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.title_delete_subscription),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    IconButton(onClick = { viewModel.toggleSubscriptionStopped(sub.name, !sub.isStopped) }) {
                        Icon(
                            imageVector = if (sub.isStopped) Icons.Default.PlayCircle else Icons.Default.PauseCircle,
                            contentDescription = if (sub.isStopped) stringResource(R.string.btn_resume) else stringResource(R.string.btn_stop),
                            tint = if (sub.isStopped) Color(0xFF4CAF50) else Color.Red
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(stringResource(R.string.label_last_amount), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                    Text(viewModel.formatAmount(sub.amount), style = MaterialTheme.typography.titleMedium, color = textColor)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.label_frequency), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                    val freqText = when (sub.frequencyUnit.uppercase()) {
                        "DAYS", "DAY" -> "${sub.frequency} " + stringResource(if (sub.frequency == 1) R.string.label_unit_day else R.string.label_unit_days)
                        "WEEKS", "WEEK" -> "${sub.frequency} " + stringResource(if (sub.frequency == 1) R.string.label_unit_week else R.string.label_unit_weeks)
                        "YEARS", "YEAR" -> "${sub.frequency} " + stringResource(if (sub.frequency == 1) R.string.label_unit_year else R.string.label_unit_years)
                        "WHEN_NEEDED" -> stringResource(R.string.label_when_needed)
                        else -> "${sub.frequency} " + stringResource(if (sub.frequency == 1) R.string.label_unit_month else R.string.label_unit_months)
                    }
                    Text(freqText, style = MaterialTheme.typography.titleMedium, color = textColor)
                }
            }
            
            Spacer(Modifier.height(16.dp))
            
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.label_next_due_date), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                        if (!sub.isStopped && sub.frequencyUnit.uppercase() != "WHEN_NEEDED") {
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = if (sub.isPaidCurrentMonth) Icons.Default.CheckCircle else Icons.Outlined.CheckCircle, 
                                contentDescription = stringResource(R.string.label_mark_as_paid),
                                tint = if (sub.isPaidCurrentMonth) Color(0xFF4CAF50) else textColor.copy(alpha = 0.6f),
                                modifier = Modifier.size(20.dp).clickable {
                                    if (sub.isPaidCurrentMonth) {
                                        viewModel.toggleCcPaidCustom("SUB_${sub.name}", false)
                                    } else {
                                        viewModel.toggleCcPaidCustom("SUB_${sub.name}", true)
                                    }
                                }
                            )
                        }
                    }
                    val nextDueDisplay = if (sub.isStopped) stringResource(R.string.label_not_applicable)
                        else if (sub.frequencyUnit.uppercase() == "WHEN_NEEDED") stringResource(R.string.label_when_needed)
                        else sub.nextDueDate.format(DateTimeFormatter.ofPattern("dd MMM yyyy"))
                    Text(
                        nextDueDisplay, 
                        style = MaterialTheme.typography.titleMedium,
                        color = textColor
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.label_auto_record), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                        Switch(
                            checked = sub.isAutoRecordEnabled,
                            onCheckedChange = { viewModel.toggleSubscriptionAutoRecord(sub.name, it) },
                            modifier = Modifier.scale(0.7f)
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.label_total_paid), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.8f))
                    Text(viewModel.formatAmount(sub.totalPaid), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = textColor)
                }
            }
            
            Spacer(Modifier.height(8.dp))

            val pendingMissingDates = remember(sub) { viewModel.getMissingSubscriptionDates(sub.name) }
            var showCatchupDialog by remember { mutableStateOf(false) }

            if (pendingMissingDates.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { showCatchupDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Update, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.btn_catchup_missing_entries, pendingMissingDates.size))
                }
            }

            if (showCatchupDialog) {
                AlertDialog(
                    onDismissRequest = { showCatchupDialog = false },
                    title = { Text(stringResource(R.string.title_catchup_missing_entries)) },
                    text = { Text(stringResource(R.string.msg_catchup_missing_entries, pendingMissingDates.size, sub.name)) },
                    confirmButton = {
                        Button(
                            onClick = {
                                viewModel.catchupSubscriptionEntries(sub.name)
                                showCatchupDialog = false
                            }
                        ) { Text(stringResource(R.string.btn_catch_up)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showCatchupDialog = false }) { Text(stringResource(R.string.btn_cancel)) }
                    }
                )
            }

            Text(stringResource(R.string.msg_click_view_history), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

data class SubscriptionInfo(
    val name: String,
    val amount: Double,
    val frequency: Int,
    val frequencyUnit: String = "MONTHS",
    val nextDueDate: LocalDate,
    val totalPaid: Double,
    val transactions: List<TransactionWithDetails>,
    val isPaidCurrentMonth: Boolean = false,
    val isStopped: Boolean = false,
    val isDeleted: Boolean = false,
    val isTransfer: Boolean = false,
    val isAutoRecordEnabled: Boolean = false,
    val startsOn: LocalDate? = null
)

@Composable
fun SubscriptionSuggestionsSection(viewModel: ExpenseViewModel) {
    val suggestions by viewModel.subscriptionSuggestions.collectAsState(initial = emptyList())
    
    if (suggestions.isNotEmpty()) {
        Column(modifier = Modifier.padding(bottom = 16.dp)) {
            Text(stringResource(R.string.title_suggested_subscriptions), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            suggestions.forEach { suggestion ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                ) {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(suggestion.merchantName, fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.msg_detected_monthly_expense, viewModel.formatAmount(suggestion.amount)), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
