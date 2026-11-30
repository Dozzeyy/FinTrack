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
import androidx.compose.animation.*
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.TransactionWithDetails

data class MerchantSummary(
    val name: String,
    val count: Int,
    val totalAmount: Double,
    val transactions: List<TransactionWithDetails>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageMerchantsScreen(
    viewModel: ExpenseViewModel,
    onBack: () -> Unit
) {
    var selectedMerchantForTxns by remember { mutableStateOf<MerchantSummary?>(null) }
    var showEditDialog by remember { mutableStateOf<String?>(null) }
    var editMerchantInput by remember { mutableStateOf("") }
    var showDeleteConfirm by remember { mutableStateOf<String?>(null) }
    var isSearchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val allTransactions by viewModel.allTransactions.collectAsState(initial = emptyList())

    val merchantsList = remember(allTransactions, searchQuery) {
        allTransactions
            .filter { !it.transaction.merchantName.isNullOrBlank() }
            .groupBy { it.transaction.merchantName!!.trim() }
            .map { (name, txns) ->
                MerchantSummary(
                    name = name,
                    count = txns.size,
                    totalAmount = txns.sumOf { it.transaction.amount },
                    transactions = txns
                )
            }
            .filter { it.name.contains(searchQuery, ignoreCase = true) }
            .sortedByDescending { it.totalAmount }
    }

    if (viewModel.selectedTransactionDetail != null) {
        BackHandler { viewModel.selectedTransactionDetail = null }
        AddTransactionScreen(
            viewModel = viewModel,
            onBack = { viewModel.selectedTransactionDetail = null },
            onNavigate = {},
            readOnly = true
        )
    } else if (selectedMerchantForTxns != null) {
        BackHandler { selectedMerchantForTxns = null }
        TransactionListOverlay(
            title = "Merchant: ${selectedMerchantForTxns!!.name}",
            transactions = selectedMerchantForTxns!!.transactions,
            viewModel = viewModel,
            onBack = { selectedMerchantForTxns = null }
        )
    } else {
        if (showEditDialog != null) {
            AlertDialog(
                onDismissRequest = { showEditDialog = null },
                title = { Text("Rename Merchant") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Enter new name for merchant '${showEditDialog}':")
                        OutlinedTextField(
                            value = editMerchantInput,
                            onValueChange = { editMerchantInput = it },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val oldName = showEditDialog!!
                            val newName = editMerchantInput.trim()
                            if (newName.isNotBlank() && newName != oldName) {
                                viewModel.renameMerchant(oldName, newName)
                            }
                            showEditDialog = null
                        },
                        enabled = editMerchantInput.isNotBlank()
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showEditDialog = null }) { Text("Cancel") }
                }
            )
        }

        if (showDeleteConfirm != null) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = null },
                title = { Text("Remove Merchant Name") },
                text = { Text("Are you sure you want to remove merchant name '${showDeleteConfirm}' from all associated transactions?") },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.deleteMerchant(showDeleteConfirm!!)
                            showDeleteConfirm = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Red)
                    ) { Text(stringResource(R.string.btn_delete), color = Color.White) }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirm = null }) { Text(stringResource(R.string.btn_cancel)) }
                }
            )
        }

        Scaffold(
            topBar = {
                if (isSearchActive) {
                    TopAppBar(
                        title = {
                            TextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search merchants...") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent
                                )
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = { isSearchActive = false; searchQuery = "" }) {
                                Icon(Icons.Default.ArrowBack, stringResource(R.string.btn_back))
                            }
                        }
                    )
                } else {
                    TopAppBar(
                        title = { Text("Merchants") },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.btn_back))
                            }
                        },
                        actions = {
                            IconButton(onClick = { isSearchActive = true }) {
                                Icon(Icons.Default.Search, stringResource(R.string.btn_search))
                            }
                        }
                    )
                }
            }
        ) { padding ->
            Column(modifier = Modifier.padding(padding).fillMaxSize()) {
                if (merchantsList.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No merchants found.", style = MaterialTheme.typography.bodyLarge)
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(merchantsList, key = { it.name }) { item ->
                            MerchantRowItem(
                                item = item,
                                viewModel = viewModel,
                                onClick = { selectedMerchantForTxns = item },
                                onEdit = {
                                    showEditDialog = item.name
                                    editMerchantInput = item.name
                                },
                                onDelete = { showDeleteConfirm = item.name }
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MerchantRowItem(
    item: MerchantSummary,
    viewModel: ExpenseViewModel,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.padding(end = 12.dp)
            ) {
                Icon(
                    Icons.Default.Store,
                    contentDescription = null,
                    modifier = Modifier.padding(8.dp).size(24.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Column {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${item.count} transaction${if (item.count > 1) "s" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = viewModel.formatAmount(item.totalAmount),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 8.dp)
            )
            IconButton(onClick = onEdit) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.btn_edit))
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.btn_delete))
            }
        }
    }
}
