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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.ui.theme.finColors
import com.openapps.fintrack.data.SmsTransactionDraft

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmsInboxScreen(
    viewModel: ExpenseViewModel, 
    onBack: () -> Unit,
    onNavigate: (String) -> Unit
) {
    val allDrafts by viewModel.smsDrafts.collectAsState(initial = emptyList())
    val accounts by viewModel.getEnabledAccounts().collectAsState(initial = emptyList())
    val categories by viewModel.getEnabledCategories().collectAsState(initial = emptyList())
    val pendingDismiss = remember { mutableStateListOf<Int>() }
    val drafts = allDrafts.filter { it.id !in pendingDismiss }
    var reviewMode by rememberSaveable { mutableStateOf(viewModel.prefs.getBoolean("sms_review_cards", false)) }
    val snack = LocalFinSnackbar.current
    val dismissedMsg = stringResource(R.string.sms_review_dismissed)
    val undoLabel = stringResource(R.string.btn_undo)
    val dismiss: (SmsTransactionDraft) -> Unit = { d ->
        if (snack == null) viewModel.deleteSmsDraft(d) else {
            pendingDismiss.add(d.id)
            snack.showUndoable(dismissedMsg, undoLabel, onUndo = { pendingDismiss.remove(d.id) },
                onCommit = { viewModel.deleteSmsDraft(d); pendingDismiss.remove(d.id) })
        }
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    fun hasSmsPermissions() = listOf(android.Manifest.permission.RECEIVE_SMS, android.Manifest.permission.READ_SMS).all {
        androidx.core.content.ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    var permissionsOk by remember { mutableStateOf(hasSmsPermissions()) }
    val readingOn = viewModel.autoReadEnabled && permissionsOk
    var scanning by remember { mutableStateOf(false) }
    var scanResult by remember { mutableStateOf<String?>(null) }
    fun scanNow() {
        if (scanning) return
        scanning = true; scanResult = null
        scope.launch {
            val r = viewModel.processPendingSmsManually()
            scanning = false
            scanResult = r.fold(
                onSuccess = { (_, n) -> context.getString(R.string.sms_scan_result, n) },
                onFailure = { context.getString(R.string.sms_scan_failed, it.message ?: "—") }
            )
        }
    }
    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        permissionsOk = hasSmsPermissions()
        if (granted.values.all { it } && permissionsOk) {
            viewModel.updateAutoReadEnabled(true)
            scanNow()
        } else {
            scanResult = context.getString(R.string.sms_setup_denied)
        }
    }
    var showDisclosure by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_sms_inbox) + if (drafts.isNotEmpty()) " (${drafts.size})" else "") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, stringResource(R.string.btn_back))
                    }
                },
                actions = {
                    if (readingOn) {
                        IconButton(onClick = { scanNow() }, enabled = !scanning) {
                            Icon(Icons.Default.Refresh, stringResource(R.string.sms_scan_now))
                        }
                    }
                    if (drafts.isNotEmpty()) {
                        IconButton(onClick = {
                            reviewMode = !reviewMode
                            viewModel.prefs.edit().putBoolean("sms_review_cards", reviewMode).apply()
                        }) {
                            Icon(
                                if (reviewMode) Icons.Default.ViewList else Icons.Default.Style,
                                stringResource(if (reviewMode) R.string.sms_review_show_list else R.string.sms_review_show_cards)
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (!readingOn || drafts.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!readingOn) {
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Sms, null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.sms_setup_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            Text(stringResource(R.string.sms_setup_body), style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = { showDisclosure = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.sms_setup_button))
                            }
                        }
                    }
                }
                if (scanning) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.sms_scanning))
                }
                scanResult?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (readingOn) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Sms, null, modifier = Modifier.size(64.dp), tint = Color.Gray)
                        Spacer(Modifier.height(16.dp))
                        Text(stringResource(R.string.msg_sms_inbox_empty), color = Color.Gray)
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.sms_reading_on_hint), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { scanNow() }, enabled = !scanning) {
                            Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.sms_scan_now))
                        }
                    }
                }
            }
        } else if (reviewMode) {
            SmsSwipeReview(drafts, accounts, categories, viewModel, onNavigate, onDismiss = dismiss, modifier = Modifier.padding(padding))
        } else {
            LazyColumn(modifier = Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
                items(drafts, key = { it.id }) { draft ->
                    SmsDraftRow(draft, accounts, categories, viewModel, onNavigate, onDismiss = dismiss)
                }
            }
        }
    }

    if (showDisclosure) {
        AlertDialog(
            onDismissRequest = { showDisclosure = false },
            title = { Text(stringResource(R.string.sms_disclosure_title)) },
            text = { Text(stringResource(R.string.sms_disclosure_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showDisclosure = false
                    if (hasSmsPermissions()) { permissionsOk = true; viewModel.updateAutoReadEnabled(true); scanNow() }
                    else permissionLauncher.launch(arrayOf(android.Manifest.permission.RECEIVE_SMS, android.Manifest.permission.READ_SMS))
                }) { Text(stringResource(R.string.sms_disclosure_continue)) }
            },
            dismissButton = { TextButton(onClick = { showDisclosure = false }) { Text(stringResource(R.string.btn_not_now)) } }
        )
    }
}

internal fun openSmsDraftInEditor(
    draft: SmsTransactionDraft,
    accounts: List<com.openapps.fintrack.data.Account>,
    categories: List<com.openapps.fintrack.data.Category>,
    viewModel: ExpenseViewModel,
    onNavigate: (String) -> Unit
) {
    viewModel.draftTransaction = DraftTransaction(
        type = draft.type,
        amount = draft.amount.toString(),
        note = draft.body,
        date = draft.date,
        time = draft.time,
        accountId = draft.accountId ?: accounts.firstOrNull()?.id,
        toAccountId = null,
        categoryId = categories.find { it.type == draft.type }?.id,
        selectedTagIds = emptyList(),
        merchantName = draft.merchantName ?: ""
    )
    viewModel.deleteSmsDraft(draft)
    onNavigate("add_transaction")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmsSwipeReview(
    drafts: List<SmsTransactionDraft>,
    accounts: List<com.openapps.fintrack.data.Account>,
    categories: List<com.openapps.fintrack.data.Category>,
    viewModel: ExpenseViewModel,
    onNavigate: (String) -> Unit,
    onDismiss: (SmsTransactionDraft) -> Unit,
    modifier: Modifier = Modifier
) {
    val top = drafts.first()
    var recording by remember { mutableStateOf<SmsTransactionDraft?>(null) }
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val offsetX = remember(top.id) { androidx.compose.animation.core.Animatable(0f) }
    val thresholdPx = with(density) { 120.dp.toPx() }
    val recordLabel = stringResource(R.string.btn_record)
    val dismissLabel = stringResource(R.string.btn_dismiss)
    val editLabel = stringResource(R.string.btn_modify)

    fun fling(right: Boolean) {
        scope.launch {
            offsetX.animateTo(if (right) thresholdPx * 4 else -thresholdPx * 4, androidx.compose.animation.core.tween(220))
            if (right) { recording = top; offsetX.snapTo(0f) } else onDismiss(top)
        }
    }

    Column(modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.sms_review_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            if (drafts.size > 1) {
                SmsReviewCard(drafts[1], viewModel, Modifier.fillMaxWidth(0.92f).offset(y = 12.dp).graphicsLayer { alpha = 0.6f })
            }
            val fraction = (offsetX.value / thresholdPx).coerceIn(-1f, 1f)
            Box(Modifier.fillMaxWidth()) {
                SmsReviewCard(
                    top, viewModel,
                    Modifier.fillMaxWidth()
                        .graphicsLayer { translationX = offsetX.value; rotationZ = fraction * 8f }
                        .pointerInput(top.id) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    when {
                                        offsetX.value > thresholdPx -> fling(true)
                                        offsetX.value < -thresholdPx -> fling(false)
                                        else -> scope.launch { offsetX.animateTo(0f) }
                                    }
                                },
                                onHorizontalDrag = { change, amount -> change.consume(); scope.launch { offsetX.snapTo(offsetX.value + amount) } }
                            )
                        }
                        .semantics {
                            customActions = listOf(
                                CustomAccessibilityAction(recordLabel) { recording = top; true },
                                CustomAccessibilityAction(editLabel) { openSmsDraftInEditor(top, accounts, categories, viewModel, onNavigate); true },
                                CustomAccessibilityAction(dismissLabel) { onDismiss(top); true }
                            )
                        },
                    stamp = when {
                        fraction > 0.3f -> recordLabel to MaterialTheme.finColors.income
                        fraction < -0.3f -> dismissLabel to MaterialTheme.colorScheme.outline
                        else -> null
                    },
                    stampAlpha = kotlin.math.abs(fraction)
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.sms_review_left, drafts.size), style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(8.dp))
        val ctx = LocalContext.current
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedIconButton(onClick = { copySmsText(ctx, top.body) }) {
                Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.btn_copy_sms))
            }
            OutlinedButton(onClick = { fling(false) }) { Icon(Icons.Default.Close, null); Spacer(Modifier.width(6.dp)); Text(dismissLabel) }
            OutlinedButton(onClick = { openSmsDraftInEditor(top, accounts, categories, viewModel, onNavigate) }) {
                Icon(Icons.Default.Edit, null); Spacer(Modifier.width(6.dp)); Text(editLabel)
            }
            Button(onClick = { recording = top }) { Icon(Icons.Default.Check, null); Spacer(Modifier.width(6.dp)); Text(recordLabel) }
        }
    }

    recording?.let { d ->
        SmsRecordDialog(d, accounts, categories, viewModel, onDismiss = { recording = null })
    }
}

internal fun copySmsText(context: android.content.Context, text: String) {
    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager ?: return
    val clip = android.content.ClipData.newPlainText("SMS", text)
    clip.description.extras = android.os.PersistableBundle().apply {
        putBoolean(if (android.os.Build.VERSION.SDK_INT >= 33) android.content.ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
    }
    cm.setPrimaryClip(clip)
    if (android.os.Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(context, context.getString(R.string.msg_copied), android.widget.Toast.LENGTH_SHORT).show()
}

@Composable
private fun SmsReviewCard(
    draft: SmsTransactionDraft,
    viewModel: ExpenseViewModel,
    modifier: Modifier,
    stamp: Pair<String, Color>? = null,
    stampAlpha: Float = 0f
) {
    ElevatedCard(modifier = modifier, shape = MaterialTheme.shapes.large) {
        Box {
            Column(Modifier.padding(20.dp)) {
                Text(draft.merchantName ?: draft.sender, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(draft.date + " " + draft.time + " · " + draft.sender, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                AmountText(
                    viewModel.formatAmount(draft.amount),
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    tone = if (draft.type == "income") AmountTone.INCOME else AmountTone.EXPENSE
                )
                Spacer(Modifier.height(12.dp))
                Text(draft.body, style = MaterialTheme.typography.bodyMedium, maxLines = 8, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (stamp != null) {
                Surface(
                    color = stamp.second.copy(alpha = 0.15f * stampAlpha + 0.05f),
                    shape = MaterialTheme.shapes.small,
                    border = androidx.compose.foundation.BorderStroke(2.dp, stamp.second),
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).graphicsLayer { alpha = stampAlpha }
                ) {
                    Text(stamp.first.uppercase(), color = stamp.second, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmsDraftRow(
    draft: SmsTransactionDraft,
    accounts: List<com.openapps.fintrack.data.Account>,
    categories: List<com.openapps.fintrack.data.Category>,
    viewModel: ExpenseViewModel,
    onNavigate: (String) -> Unit,
    onDismiss: (SmsTransactionDraft) -> Unit = { viewModel.deleteSmsDraft(it) }
) {
    var showRecordDialog by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).clickable { showRecordDialog = true }
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(draft.merchantName ?: draft.sender, fontWeight = FontWeight.Bold)
                Text(viewModel.formatAmount(draft.amount), color = if (draft.type == "income") Color(0xFF4CAF50) else Color.Red, fontWeight = FontWeight.Bold)
            }
            Text(draft.date + " " + draft.time, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            Spacer(Modifier.height(8.dp))
            Text(draft.body, style = MaterialTheme.typography.bodySmall)
            
            val ctx = LocalContext.current
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { copySmsText(ctx, draft.body) }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.btn_copy_sms), tint = Color.Gray)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { onDismiss(draft) }) {
                    Text(stringResource(R.string.btn_dismiss), color = Color.Gray)
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = { openSmsDraftInEditor(draft, accounts, categories, viewModel, onNavigate) }
                ) {
                    Text(stringResource(R.string.btn_modify))
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { showRecordDialog = true }) {
                    Text(stringResource(R.string.btn_record))
                }
            }
        }
    }

    if (showRecordDialog) {
        SmsRecordDialog(draft, accounts, categories, viewModel, onDismiss = { showRecordDialog = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmsRecordDialog(
    draft: SmsTransactionDraft,
    accounts: List<com.openapps.fintrack.data.Account>,
    categories: List<com.openapps.fintrack.data.Category>,
    viewModel: ExpenseViewModel,
    onDismiss: () -> Unit
) {
    var selectedAccountId by remember { mutableIntStateOf(draft.accountId ?: accounts.firstOrNull()?.id ?: 0) }
    var selectedCategoryId by remember { mutableStateOf(categories.find { it.type == draft.type }) }

    AlertDialog(
        onDismissRequest = { onDismiss() },
        title = { Text(stringResource(R.string.btn_record_transaction)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.msg_confirm_sms_record, viewModel.formatAmount(draft.amount)))

                var accountExpanded by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(onClick = { accountExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(accounts.find { it.id == selectedAccountId }?.name ?: stringResource(R.string.label_select_account_analysis))
                    }
                    DropdownMenu(expanded = accountExpanded, onDismissRequest = { accountExpanded = false }) {
                        accounts.forEach { acc ->
                            DropdownMenuItem(text = { Text(acc.name) }, onClick = { selectedAccountId = acc.id; accountExpanded = false })
                        }
                    }
                }

                var categoryExpanded by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(onClick = { categoryExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(selectedCategoryId?.name ?: stringResource(R.string.sms_select_category))
                    }
                    DropdownMenu(expanded = categoryExpanded, onDismissRequest = { categoryExpanded = false }) {
                        categories.filter { it.type == draft.type }.forEach { cat ->
                            DropdownMenuItem(text = { Text(cat.name) }, onClick = { selectedCategoryId = cat; categoryExpanded = false })
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                viewModel.recordFromSmsDraft(draft, selectedAccountId, selectedCategoryId?.id, null)
                onDismiss()
            }, enabled = selectedAccountId != 0 && selectedCategoryId != null) {
                Text(stringResource(R.string.btn_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = { onDismiss() }) {
                Text(stringResource(R.string.btn_cancel))
            }
        }
    )
}
