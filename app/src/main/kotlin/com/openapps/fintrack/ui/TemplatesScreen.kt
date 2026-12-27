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

import androidx.compose.ui.res.stringResource
import com.openapps.fintrack.R
import com.openapps.fintrack.data.TemplateLegacy
import android.os.Bundle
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplatesScreen(
    viewModel: ExpenseViewModel,
    onNavigate: (String, Bundle?) -> Unit,
    onBack: () -> Unit
) {
    var activeTab by remember { mutableStateOf(0) } 

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.menu_templates)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, stringResource(R.string.btn_back))
                    }
                },
                actions = {
                    TextButton(onClick = { onNavigate("recurring", null) }) {
                        Icon(Icons.Default.EventRepeat, null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.rec_title))
                    }
                }
            )
        },
        floatingActionButton = {
            if (activeTab == 0) {
                FloatingActionButton(onClick = { 
                    viewModel.editingTemplate = null
                    onNavigate("add_transaction_template", null)
                }) {
                    Icon(Icons.Default.Add, stringResource(R.string.btn_add_template))
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            TabRow(selectedTabIndex = activeTab) {
                Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text(stringResource(R.string.label_manage)) })
                Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text(stringResource(R.string.label_customize)) })
            }

            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    fadeIn().togetherWith(fadeOut())
                },
                label = "TemplatesTabTransition"
            ) { tab ->
                if (tab == 0) {
                    ManageTemplatesView(viewModel, onNavigate)
                } else {
                    CustomizeTemplatesView(viewModel)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageTemplatesView(viewModel: ExpenseViewModel, onNavigate: (String, Bundle?) -> Unit) {
    val templates by viewModel.getAllTemplates().collectAsState(initial = emptyList())
    val payloads by viewModel.templatePayloads.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val singleLabel = stringResource(R.string.label_single)
    val multiLabel = stringResource(R.string.label_multi)
    val typeFilters = remember { mutableStateListOf(singleLabel, multiLabel) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(singleLabel, multiLabel).forEach { type ->
                val isSelected = typeFilters.contains(type)
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        if (isSelected) typeFilters.remove(type) else typeFilters.add(type)
                        if (typeFilters.isEmpty()) typeFilters.add(type)
                    },
                    label = { Text(type) }
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.title_existing_templates), style = MaterialTheme.typography.titleMedium)
        Divider(Modifier.padding(vertical = 8.dp))

        val filteredTemplates = remember(templates, typeFilters.toList()) {
            templates.filter { t ->
                (typeFilters.contains(singleLabel) && t.multiEntries == null) ||
                (typeFilters.contains(multiLabel) && t.multiEntries != null)
            }
        }

        LazyColumn {
            items(filteredTemplates) { template ->
                ListItem(
                    headlineContent = { Text(template.name) },
                    supportingContent = {
                        val p = payloads[template.id]
                        val amount = (p?.amountBase ?: p?.amount ?: template.amount)?.let { " · " + viewModel.formatAmount(it) } ?: ""
                        Text(template.type.replaceFirstChar { it.uppercase() } + stringResource(R.string.label_template_suffix) + amount +
                            (p?.note?.let { " · $it" } ?: ""), maxLines = 2)
                    },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { 
                                viewModel.editingTemplate = template
                                onNavigate("add_transaction_template", null)
                            }) {
                                Icon(Icons.Default.Edit, stringResource(R.string.btn_edit))
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    val users = viewModel.deleteTemplateChecked(template)
                                    if (users.isNotEmpty()) showMessage(context, context.getString(R.string.rec_template_in_use, users.joinToString(", ")), long = true)
                                }
                            }) {
                                Icon(Icons.Default.Delete, stringResource(R.string.btn_delete), tint = Color.Red)
                            }
                        }
                    }
                )
                Divider()
            }
        }
    }
}

@Composable
fun CustomizeTemplatesView(viewModel: ExpenseViewModel) {
    val labels = mapOf(
        "type" to R.string.label_txn_type, "account" to R.string.label_account, "category" to R.string.label_category,
        "amount" to R.string.label_amount, "note" to R.string.label_notes, "tags" to R.string.label_tags,
        "merchant" to R.string.settings_merchant, "party" to R.string.tpl_field_party, "flags" to R.string.tpl_field_flags,
        "invoice" to R.string.tpl_field_invoice, "goal" to R.string.tpl_field_goal, "fuel" to R.string.tpl_field_fuel,
        "subscription" to R.string.label_subscription, "multi" to R.string.tpl_field_multi
    )
    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        item {
            Text(stringResource(R.string.tpl_customize_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.tpl_customize_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
        }
        items(TEMPLATE_FIELD_GROUPS) { key ->
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(labels[key] ?: R.string.label_notes), modifier = Modifier.weight(1f))
                Switch(
                    checked = key !in viewModel.templateSkipFields,
                    onCheckedChange = { viewModel.setTemplateFieldApplied(key, it) }
                )
            }
            Divider()
        }
    }
}
