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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SummaryScreen(viewModel: ExpenseViewModel, onBack: () -> Unit, isEmbedded: Boolean = false) {
    var currentSubView by remember { mutableStateOf(viewModel.summaryInitialTab) }
    var menuExpanded by remember { mutableStateOf(false) }
    var summarySelectedMonth by remember { mutableStateOf(LocalDate.now().withDayOfMonth(1)) }

    val transactionsLabel = stringResource(R.string.menu_transactions)
    val assetsLabel = stringResource(R.string.menu_assets)
    val cashFlowLabel = "Cash Flow"
    val allocationLabel = "Allocation"

    val options = listOf(
        "Transactions" to transactionsLabel,
        "Assets" to assetsLabel,
        "CashFlow" to cashFlowLabel,
        "Allocation" to allocationLabel
    )

    val currentLabel = when (currentSubView) {
        "Transactions", transactionsLabel -> transactionsLabel
        "Assets", assetsLabel -> assetsLabel
        "CashFlow" -> cashFlowLabel
        "Allocation" -> allocationLabel
        else -> transactionsLabel
    }
    
    if (viewModel.selectedTransactionDetail != null) {
        BackHandler {
            viewModel.selectedTransactionDetail = null
        }
        AddTransactionScreen(
            viewModel = viewModel,
            onBack = { viewModel.selectedTransactionDetail = null },
            initialData = null,
            readOnly = true
        )
    } else {
        Scaffold(
            topBar = {
                if (!isEmbedded) {
                    TopAppBar(
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(stringResource(R.string.menu_summary))
                                Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Box {
                                    Surface(
                                        onClick = { menuExpanded = true },
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = currentLabel,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Spacer(Modifier.width(2.dp))
                                            Icon(
                                                imageVector = Icons.Default.ArrowDropDown,
                                                contentDescription = "Select Summary View",
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = menuExpanded,
                                        onDismissRequest = { menuExpanded = false }
                                    ) {
                                        options.forEach { (key, label) ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = label,
                                                        fontWeight = if (currentSubView == key || (key == "Transactions" && currentSubView == transactionsLabel) || (key == "Assets" && currentSubView == assetsLabel)) FontWeight.Bold else FontWeight.Normal
                                                    )
                                                },
                                                onClick = {
                                                    currentSubView = key
                                                    menuExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.btn_back))
                            }
                        }
                    )
                }
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { padding ->
            val contentPadding = if (isEmbedded) PaddingValues(0.dp) else padding
            Column(modifier = Modifier.padding(contentPadding).fillMaxSize()) {
                if (isEmbedded) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.menu_summary),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text("—", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Box {
                            Surface(
                                onClick = { menuExpanded = true },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = currentLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(Modifier.width(2.dp))
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = "Select Summary View",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                options.forEach { (key, label) ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = label,
                                                fontWeight = if (currentSubView == key || (key == "Transactions" && currentSubView == transactionsLabel) || (key == "Assets" && currentSubView == assetsLabel)) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            currentSubView = key
                                            menuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                AnimatedContent(
                    targetState = currentSubView,
                    transitionSpec = {
                        fadeIn().togetherWith(fadeOut())
                    },
                    label = "SummaryTabTransition"
                ) { subView ->
                    when (subView) {
                        "Transactions" -> TransactionHistoryView(viewModel, isEmbedded = isEmbedded)
                        "Assets" -> AssetsLiabilitiesView(viewModel, isEmbedded = isEmbedded)
                        "CashFlow" -> CashFlowSankeyView(
                            viewModel = viewModel,
                            selectedMonth = summarySelectedMonth,
                            onMonthSelected = { summarySelectedMonth = it }
                        )
                        "Allocation" -> AssetAllocationView(
                            viewModel = viewModel,
                            selectedMonth = summarySelectedMonth
                        )
                    }
                }
            }
        }
    }
}
