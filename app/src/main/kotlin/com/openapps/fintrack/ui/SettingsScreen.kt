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
import android.content.Intent

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.res.stringResource
import com.openapps.fintrack.R
import com.openapps.fintrack.data.PairingRequest
import com.openapps.fintrack.data.ServerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: ExpenseViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit, onRequireAuth: (() -> Unit) -> Unit) {
    val accounts by viewModel.getEnabledAccounts().collectAsState(initial = emptyList())
    val context = LocalContext.current

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            viewModel.updateAttachmentFolderUri(uri.toString())
        }
    }
    
    var showAttachmentWarning by remember { mutableStateOf(false) }

    val headerColor = if (viewModel.currentTheme == "Light") Color.Black else Color.White

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.menu_settings), fontWeight = FontWeight.Bold, color = headerColor) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.btn_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.settings_appearance), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = headerColor)
            
            val themes = listOf("System", "Light", "Dark", "OLED")
            var themeExpanded by remember { mutableStateOf(false) }
            var showColorPicker by remember { mutableStateOf(false) }
            var showSurfaceColorPicker by remember { mutableStateOf(false) }
            
            val languages = mapOf("en" to "English", "es" to "Español", "de" to "Deutsch", "zh" to "中文", "ru" to "Русский")
            var langExpanded by remember { mutableStateOf(false) }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { themeExpanded = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.settings_theme) + ": " + themeLabel(viewModel.currentTheme))
                    }
                    DropdownMenu(expanded = themeExpanded, onDismissRequest = { themeExpanded = false }) {
                        themes.forEach { theme ->
                            DropdownMenuItem(
                                text = { Text(themeLabel(theme)) },
                                onClick = {
                                    viewModel.updateTheme(theme)
                                    themeExpanded = false
                                }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { showColorPicker = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Palette, null, tint = Color(viewModel.currentPrimaryColor))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.settings_color))
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { langExpanded = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.settings_language) + ": ${languages[viewModel.appLanguage] ?: viewModel.appLanguage}")
                    }
                    DropdownMenu(expanded = langExpanded, onDismissRequest = { langExpanded = false }) {
                        languages.forEach { (code, name) ->
                            DropdownMenuItem(
                                text = { Text(name) },
                                onClick = {
                                    viewModel.updateLanguage(code)
                                    langExpanded = false
                                }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { showSurfaceColorPicker = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val currentSurf = if (viewModel.currentSurfaceColor != 0) Color(viewModel.currentSurfaceColor) else MaterialTheme.colorScheme.surface
                        Icon(Icons.Default.FormatPaint, null, tint = currentSurf)
                        Spacer(Modifier.width(8.dp))
                        Text("UI Background")
                    }
                }
            }

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_dynamic_color))
                        Text(stringResource(R.string.settings_dynamic_color_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = viewModel.useDynamicColor, onCheckedChange = { viewModel.updateUseDynamicColor(it) })
                }
            }

            if (showColorPicker) {
                var red by remember { mutableFloatStateOf(Color(viewModel.currentPrimaryColor).red * 255f) }
                var green by remember { mutableFloatStateOf(Color(viewModel.currentPrimaryColor).green * 255f) }
                var blue by remember { mutableFloatStateOf(Color(viewModel.currentPrimaryColor).blue * 255f) }
                val currentColor = Color(red.toInt(), green.toInt(), blue.toInt())

                AlertDialog(
                    onDismissRequest = { showColorPicker = false },
                    containerColor = MaterialTheme.colorScheme.surface,
                    title = { Text(stringResource(R.string.settings_color_picker_title), color = MaterialTheme.colorScheme.primary) },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(modifier = Modifier.size(100.dp, 40.dp).background(currentColor, MaterialTheme.shapes.small).border(1.dp, Color.Gray, MaterialTheme.shapes.small))
                            
                            Column {
                                Text(stringResource(R.string.settings_red, red.toInt()), style = MaterialTheme.typography.labelSmall)
                                Slider(value = red, onValueChange = { red = it }, valueRange = 0f..255f)
                            }
                            Column {
                                Text(stringResource(R.string.settings_green, green.toInt()), style = MaterialTheme.typography.labelSmall)
                                Slider(value = green, onValueChange = { green = it }, valueRange = 0f..255f)
                            }
                            Column {
                                Text(stringResource(R.string.settings_blue, blue.toInt()), style = MaterialTheme.typography.labelSmall)
                                Slider(value = blue, onValueChange = { blue = it }, valueRange = 0f..255f)
                            }
                        }
                    },
                    confirmButton = {
                        Button(onClick = {
                            viewModel.updatePrimaryColor(currentColor.toArgb())
                            showColorPicker = false
                        }) { Text(stringResource(R.string.btn_apply)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showColorPicker = false }) { Text(stringResource(R.string.btn_cancel)) }
                    }
                )
            }

            if (showSurfaceColorPicker) {
                val initialColor = if (viewModel.currentSurfaceColor != 0) Color(viewModel.currentSurfaceColor) else MaterialTheme.colorScheme.surface
                var red by remember { mutableFloatStateOf(initialColor.red * 255f) }
                var green by remember { mutableFloatStateOf(initialColor.green * 255f) }
                var blue by remember { mutableFloatStateOf(initialColor.blue * 255f) }
                val currentColor = Color(red.toInt(), green.toInt(), blue.toInt())

                AlertDialog(
                    onDismissRequest = { showSurfaceColorPicker = false },
                    containerColor = MaterialTheme.colorScheme.surface,
                    title = { Text("UI Background Color", color = MaterialTheme.colorScheme.primary) },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(modifier = Modifier.size(100.dp, 40.dp).background(currentColor, MaterialTheme.shapes.small).border(1.dp, Color.Gray, MaterialTheme.shapes.small))
                            
                            Column {
                                Text("Red: ${red.toInt()}", style = MaterialTheme.typography.labelSmall)
                                Slider(value = red, onValueChange = { red = it }, valueRange = 0f..255f)
                            }
                            Column {
                                Text("Green: ${green.toInt()}", style = MaterialTheme.typography.labelSmall)
                                Slider(value = green, onValueChange = { green = it }, valueRange = 0f..255f)
                            }
                            Column {
                                Text("Blue: ${blue.toInt()}", style = MaterialTheme.typography.labelSmall)
                                Slider(value = blue, onValueChange = { blue = it }, valueRange = 0f..255f)
                            }
                            TextButton(onClick = {
                                viewModel.updateSurfaceColor(0)
                                showSurfaceColorPicker = false
                            }) {
                                Text("Reset to Default", color = Color.Gray)
                            }
                        }
                    },
                    confirmButton = {
                        Button(onClick = {
                            viewModel.updateSurfaceColor(currentColor.toArgb())
                            showSurfaceColorPicker = false
                        }) { Text(stringResource(R.string.btn_apply)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showSurfaceColorPicker = false }) { Text(stringResource(R.string.btn_cancel)) }
                    }
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.settings_dashboard_accounts), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = headerColor)
            
            var accountExpanded by remember { mutableStateOf(false) }
            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                OutlinedButton(
                    onClick = { accountExpanded = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val selectedNames = accounts.filter { it.id in viewModel.dashboardAccountIds }.joinToString { it.name }
                    Text(if (selectedNames.isEmpty()) stringResource(R.string.settings_select_accounts) else selectedNames)
                }
                DropdownMenu(expanded = accountExpanded, onDismissRequest = { accountExpanded = false }) {
                    accounts.forEach { account ->
                        val isSelected = account.id in viewModel.dashboardAccountIds
                        DropdownMenuItem(
                            text = { 
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = isSelected, onCheckedChange = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(account.name)
                                }
                            },
                            onClick = {
                                val current = viewModel.dashboardAccountIds.toMutableList()
                                if (isSelected) {
                                    current.remove(account.id)
                                } else if (current.size < 15) {
                                    current.add(account.id)
                                }
                                viewModel.updateDashboardAccounts(current)
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.settings_dashboard_budgets), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = headerColor)
            
            val budgets by viewModel.getAllBudgetsDetailed().collectAsState(initial = emptyList())
            var budgetExpanded by remember { mutableStateOf(false) }
            val budgetLabel = stringResource(R.string.label_budget)
            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                OutlinedButton(
                    onClick = { budgetExpanded = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val selectedNames = budgets.filter { it.budget.id in viewModel.dashboardBudgetIds }.joinToString { it.budget.name ?: "$budgetLabel ${it.budget.id}" }
                    Text(if (selectedNames.isEmpty()) stringResource(R.string.settings_select_budgets) else selectedNames)
                }
                DropdownMenu(expanded = budgetExpanded, onDismissRequest = { budgetExpanded = false }) {
                    budgets.forEach { budgetWithRelations ->
                        val budget = budgetWithRelations.budget
                        val isSelected = budget.id in viewModel.dashboardBudgetIds
                        DropdownMenuItem(
                            text = { 
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = isSelected, onCheckedChange = null)
                                    Spacer(Modifier.width(8.dp))
                                    val catNames = budgetWithRelations.categories.joinToString(", ") { it.name }
                                    Text(budget.name ?: catNames)
                                }
                            },
                            onClick = {
                                val current = viewModel.dashboardBudgetIds.toMutableList()
                                if (isSelected) {
                                    current.remove(budget.id)
                                } else if (current.size < 10) {
                                    current.add(budget.id)
                                }
                                viewModel.updateDashboardBudgets(current)
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.settings_tab_order), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = headerColor)
            
            val availableTabOptions = listOf(
                "transactions" to stringResource(R.string.menu_entries),
                "analysis" to stringResource(R.string.menu_analysis),
                "budgets" to stringResource(R.string.menu_budgets),
                "credit_cards" to stringResource(R.string.menu_credit_cards),
                "goals" to stringResource(R.string.menu_goals),
                "notes" to stringResource(R.string.menu_notes),
                "performance" to stringResource(R.string.menu_performance),
                "subscriptions" to stringResource(R.string.menu_subscriptions),
                "fd" to stringResource(R.string.menu_fixed_deposits),
                "summary" to stringResource(R.string.menu_summary)
            )

            val currentTabOrder = viewModel.bottomTabOrder.take(4)
            val fullTabList = if (currentTabOrder.size < 4) {
                val defaults = listOf("home", "transactions", "analysis", "budgets")
                (currentTabOrder + defaults).distinct().take(4)
            } else currentTabOrder

            fullTabList.forEachIndexed { index, currentKey ->
                if (index == 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            OutlinedButton(
                                onClick = { },
                                enabled = false,
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_tab_home_fixed, stringResource(R.string.menu_home)),
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Row {
                            IconButton(onClick = {}, enabled = false) {
                                Icon(Icons.Default.ArrowUpward, stringResource(R.string.settings_move_up))
                            }
                            IconButton(onClick = {}, enabled = false) {
                                Icon(Icons.Default.ArrowDownward, stringResource(R.string.settings_move_down))
                            }
                        }
                    }
                    Divider()
                } else {
                    var expanded by remember { mutableStateOf(false) }
                    val currentLabel = availableTabOptions.find { it.first == currentKey }?.second ?: currentKey

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            OutlinedButton(
                                onClick = { expanded = true },
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_tab_format, index + 1, currentLabel),
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1
                                    )
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = null
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = expanded,
                                onDismissRequest = { expanded = false }
                            ) {
                                availableTabOptions.forEach { (key, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label) },
                                        onClick = {
                                            expanded = false
                                            val newOrder = viewModel.bottomTabOrder.toMutableList()
                                            while (newOrder.size < 4) newOrder.add("transactions")
                                            if (index < newOrder.size) {
                                                newOrder[index] = key
                                            }
                                            viewModel.updateTabOrder(newOrder)
                                        }
                                    )
                                }
                            }
                        }

                        Row {
                            IconButton(
                                onClick = {
                                    if (index > 1) {
                                        val newOrder = viewModel.bottomTabOrder.toMutableList()
                                        val tmp = newOrder[index]
                                        newOrder[index] = newOrder[index - 1]
                                        newOrder[index - 1] = tmp
                                        viewModel.updateTabOrder(newOrder)
                                    }
                                },
                                enabled = index > 1
                            ) {
                                Icon(Icons.Default.ArrowUpward, stringResource(R.string.settings_move_up))
                            }

                            IconButton(
                                onClick = {
                                    if (index < fullTabList.size - 1) {
                                        val newOrder = viewModel.bottomTabOrder.toMutableList()
                                        val tmp = newOrder[index]
                                        newOrder[index] = newOrder[index + 1]
                                        newOrder[index + 1] = tmp
                                        viewModel.updateTabOrder(newOrder)
                                    }
                                },
                                enabled = index < fullTabList.size - 1
                            ) {
                                Icon(Icons.Default.ArrowDownward, stringResource(R.string.settings_move_down))
                            }
                        }
                    }
                    Divider()
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.settings_advanced_trackers), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = headerColor)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_negotiation))
                    Text(stringResource(R.string.settings_negotiation_desc), style = MaterialTheme.typography.labelSmall)
                }
                Switch(checked = viewModel.negotiationTrackerEnabled, onCheckedChange = { viewModel.updateNegotiationTrackerEnabled(it) })
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_merchant))
                    Text(stringResource(R.string.settings_merchant_desc), style = MaterialTheme.typography.labelSmall)
                }
                Switch(checked = viewModel.merchantTrackerEnabled, onCheckedChange = { viewModel.updateMerchantTrackerEnabled(it) })
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_discretionary))
                    Text(stringResource(R.string.settings_discretionary_desc), style = MaterialTheme.typography.labelSmall)
                }
                Switch(checked = viewModel.discretionarySpendingTrackerEnabled, onCheckedChange = { viewModel.updateDiscretionarySpendingTrackerEnabled(it) })
            }

            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.settings_more_details_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.settings_more_details_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            moreDetailsFieldLabels().forEach { (field, label) ->
                Row(Modifier.fillMaxWidth().clickable { viewModel.setMoreDetailsField(field, field !in viewModel.moreDetailsFields) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = field in viewModel.moreDetailsFields, onCheckedChange = { viewModel.setMoreDetailsField(field, it) })
                    Text(label, modifier = Modifier.weight(1f))
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.settings_financial_behavior), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = headerColor)
            
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_income_end_month))
                    Text(stringResource(R.string.settings_income_end_month_desc), style = MaterialTheme.typography.labelSmall)
                }
                Switch(checked = viewModel.incomeAtMonthEnd, onCheckedChange = { viewModel.updateIncomeAtMonthEnd(it) })
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_invoice_ageing))
                    Text(stringResource(R.string.settings_invoice_ageing_desc), style = MaterialTheme.typography.labelSmall)
                }
                Switch(checked = viewModel.invoiceAgeTrackingEnabled, onCheckedChange = { viewModel.updateInvoiceAgeTrackingEnabled(it) })
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_delete_protection))
                    Text(stringResource(R.string.settings_delete_protection_desc), style = MaterialTheme.typography.labelSmall)
                }
                Switch(checked = viewModel.disableTransactionDeletion, onCheckedChange = { viewModel.updateDisableTransactionDeletion(it) })
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.settings_security), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = headerColor)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_app_lock))
                Switch(
                    checked = viewModel.appLockEnabled, 
                    onCheckedChange = { newValue ->
                        onRequireAuth {
                            viewModel.updateAppLockEnabled(newValue)
                        }
                    }
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_disable_screenshot))
                Switch(
                    checked = viewModel.disableScreenshots, 
                    onCheckedChange = { viewModel.updateDisableScreenshots(it) }
                )
            }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    
                    onRequireAuth {
                        val ok = com.openapps.fintrack.QuickEntryShortcut.requestPin(context)
                        if (!ok) showMessage(context, context.getString(R.string.settings_quick_entry_shortcut_unsupported), long = true)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.settings_add_quick_entry_shortcut)) }
            Text(stringResource(R.string.settings_quick_entry_shortcut_desc), style = MaterialTheme.typography.labelSmall)

            Spacer(Modifier.height(8.dp))
            Text("DNS resolver for sync and exchange rates", style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("system" to "System", "cloudflare" to "Cloudflare DoH", "google" to "Google DoH").forEach { (key, label) ->
                    FilterChip(
                        selected = viewModel.dnsResolver == key,
                        onClick = { viewModel.updateDnsResolver(key) },
                        label = { Text(label) }
                    )
                }
            }
            Text(
                "System uses your network's DNS. The DoH options send hostnames (such as your WebDAV server) to that provider.",
                style = MaterialTheme.typography.labelSmall
            )

            if (viewModel.appLockEnabled) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.settings_auto_lock_timeout), style = MaterialTheme.typography.labelSmall)
                var timeoutExpanded by remember { mutableStateOf(false) }
                val timeouts = listOf("5 seconds", "15 seconds", "30 seconds", "1 minute", "2 minute", "5 minute", "10 minute", "30 minutes", "keep unlocked until app closure")
                
                Box {
                    OutlinedButton(
                        onClick = { timeoutExpanded = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(viewModel.inactivityTimeout)
                    }
                    DropdownMenu(expanded = timeoutExpanded, onDismissRequest = { timeoutExpanded = false }) {
                        timeouts.forEach { timeout ->
                            DropdownMenuItem(text = { Text(timeout) }, onClick = {
                                viewModel.updateInactivityTimeout(timeout)
                                timeoutExpanded = false
                            })
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.settings_server_mode), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = headerColor)
            
            val isServerRunning by viewModel.isServerRunning.collectAsState()
            val isServerStopping by viewModel.isStopping.collectAsState()
            val serverError by viewModel.serverError.collectAsState()
            val httpUrl by viewModel.httpUrl.collectAsState()
            val httpsUrl by viewModel.httpsUrl.collectAsState()
            val certFingerprint by viewModel.certFingerprint.collectAsState()
            val context = LocalContext.current
            val clipboardManager = LocalClipboardManager.current

            var showErrorDialog by remember { mutableStateOf(false) }
            var showWebWarning by remember { mutableStateOf(false) }
            var showPortDialog by remember { mutableStateOf(false) }

            if (showPortDialog) {
                var portInput by remember { mutableStateOf(viewModel.serverPort.toString()) }
                var portError by remember { mutableStateOf<String?>(null) }

                AlertDialog(
                    onDismissRequest = { showPortDialog = false },
                    title = { Text(stringResource(R.string.settings_custom_port_title)) },
                    text = {
                        Column {
                            OutlinedTextField(
                                value = portInput,
                                onValueChange = { input ->
                                    portInput = input
                                    val parsed = input.toIntOrNull()
                                    portError = if (parsed == null || parsed !in 1024..65535) {
                                        "Enter a valid port (1024-65535)"
                                    } else null
                                },
                                label = { Text(stringResource(R.string.label_port)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                isError = portError != null,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (portError != null) {
                                Text(
                                    portError!!,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                val parsed = portInput.toIntOrNull()
                                if (parsed != null && parsed in 1024..65535) {
                                    viewModel.updateServerPort(parsed)
                                    showPortDialog = false
                                } else {
                                    portError = "Enter a valid port (1024-65535)"
                                }
                            },
                            enabled = portError == null && portInput.isNotBlank()
                        ) {
                            Text(stringResource(R.string.btn_confirm))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showPortDialog = false }) {
                            Text(stringResource(R.string.btn_cancel))
                        }
                    }
                )
            }

            val localNetworkLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) {
                    viewModel.toggleServer(true)
                } else {
                    showMessage(context, "Local network permission is required so other devices can reach the web server.", long = true)
                }
            }

            if (showWebWarning) {
                AlertDialog(
                    onDismissRequest = { showWebWarning = false },
                    title = { Text(stringResource(R.string.settings_web_warning_title)) },
                    text = { Text(stringResource(R.string.settings_web_warning_desc)) },
                    confirmButton = {
                        TextButton(onClick = {
                            if (ServerManager.hasLocalNetworkPermission(context)) {
                                viewModel.toggleServer(true)
                            } else {
                                localNetworkLauncher.launch(ServerManager.LOCAL_NETWORK_PERMISSION)
                            }
                            showWebWarning = false
                        }) { Text(stringResource(R.string.btn_enable)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showWebWarning = false }) { Text(stringResource(R.string.btn_cancel)) }
                    }
                )
            }

            LaunchedEffect(serverError) {
                if (serverError != null) {
                    showErrorDialog = true
                }
            }

            if (showErrorDialog && serverError != null) {
                AlertDialog(
                    onDismissRequest = { showErrorDialog = false },
                    title = { Text(stringResource(R.string.settings_server_error)) },
                    text = { Text(serverError.orEmpty()) },
                    confirmButton = {
                        TextButton(onClick = { showErrorDialog = false }) {
                            Text(stringResource(R.string.btn_ok))
                        }
                    }
                )
            }

            var pendingPairing by remember { mutableStateOf<PairingRequest?>(null) }
            val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
                if (result.contents != null) {
                    val request = viewModel.lookupPairing(result.contents)
                    if (request != null) {
                        pendingPairing = request
                    } else {
                        showMessage(context, context.getString(R.string.settings_invalid_qr))
                    }
                }
            }

            pendingPairing?.let { req ->
                var fingerprintChecked by remember(req.id) { mutableStateOf(false) }
                var allowChanges by remember(req.id) { mutableStateOf(false) }
                AlertDialog(
                    onDismissRequest = { pendingPairing = null },
                    title = { Text("Approve this browser?") },
                    text = {
                        Column {
                            Text("Verification code", style = MaterialTheme.typography.labelSmall)
                            Text(
                                req.code.chunked(3).joinToString(" "),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(12.dp))
                            Text("Device address: ${req.ip}", style = MaterialTheme.typography.bodyMedium)
                            Text(req.userAgent, style = MaterialTheme.typography.labelSmall, maxLines = 3)
                            req.certFingerprint?.let { fp ->
                                Spacer(Modifier.height(8.dp))
                                Text("Server certificate (SHA-256)", style = MaterialTheme.typography.labelSmall)
                                Text(fp, style = MaterialTheme.typography.labelSmall, maxLines = 4)
                                Text(
                                    "In the browser's certificate warning, check that this fingerprint matches before continuing.",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = fingerprintChecked, onCheckedChange = { fingerprintChecked = it })
                                Text("I compared the certificate fingerprint and the device address with my browser", style = MaterialTheme.typography.bodySmall)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(checked = allowChanges, onCheckedChange = { allowChanges = it })
                                Spacer(Modifier.width(8.dp))
                                Text("Allow this browser to add or change data (otherwise read-only)", style = MaterialTheme.typography.bodySmall)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Approve only if this code matches the one shown in your browser and you started this connection yourself. " +
                                    "Approving gives that browser access to your FinTrack data for up to 4 hours.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = fingerprintChecked || req.certFingerprint == null, onClick = {
                            val success = viewModel.authorizePairing(req.id, allowChanges)
                            pendingPairing = null
                            showMessage(context, context.getString(if (success) R.string.settings_device_authorized else R.string.settings_invalid_qr))
                        }) { Text("Approve") }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingPairing = null }) { Text(stringResource(R.string.btn_cancel)) }
                    }
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_enable_web))
                    Text(stringResource(R.string.settings_web_desc), style = MaterialTheme.typography.labelSmall)
                }
                Switch(
                    checked = isServerRunning,
                    enabled = !isServerStopping,
                    onCheckedChange = { running ->
                        if (running) {
                            showWebWarning = true
                        } else {
                            viewModel.toggleServer(false)
                        }
                    }
                )
            }
            
            if (isServerRunning) {
                Text(
                    stringResource(R.string.settings_server_perf_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showPortDialog = true }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_custom_port), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.settings_custom_port_desc, viewModel.serverPort),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = { showPortDialog = true }) {
                        Text("${viewModel.serverPort}")
                    }
                }
                Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    Text(stringResource(R.string.settings_conn_url), style = MaterialTheme.typography.labelSmall)
                    
                    httpUrl?.let { url ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(url, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            IconButton(onClick = { 
                                clipboardManager.setText(AnnotatedString(url))
                                showMessage(context, context.getString(R.string.msg_copied))
                            }) { Icon(Icons.Default.ContentCopy, stringResource(R.string.label_copy)) }
                        }
                    }
                    
                    httpsUrl?.let { url ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(url, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                            IconButton(onClick = { 
                                clipboardManager.setText(AnnotatedString(url))
                                showMessage(context, context.getString(R.string.msg_copied))
                            }) { Icon(Icons.Default.ContentCopy, stringResource(R.string.label_copy)) }
                        }
                        Text(stringResource(R.string.settings_https_note), style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        certFingerprint?.let { fp ->
                            Spacer(Modifier.height(4.dp))
                            Text("Certificate SHA-256 (compare with the browser's certificate details):", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                            Text(fp, style = MaterialTheme.typography.labelSmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    
                    Button(
                        onClick = { 
                            val options = ScanOptions()
                            options.setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            options.setPrompt(context.getString(R.string.settings_scan_qr))
                            options.setBeepEnabled(false)
                            options.setOrientationLocked(false)
                            scanLauncher.launch(options)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.QrCodeScanner, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.settings_scan_qr))
                    }

                    val activeClients by viewModel.activeClients.collectAsState()
                    val terminationLogs by viewModel.terminationLogs.collectAsState()

                    if (activeClients.isNotEmpty()) {
                        Spacer(Modifier.height(16.dp))
                        Text(stringResource(R.string.settings_active_clients), style = MaterialTheme.typography.titleSmall)
                        activeClients.forEach { (sessionId, connection) ->
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(connection.ip, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                        Text(connection.userAgent, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                    }
                                    IconButton(onClick = { viewModel.disconnectClient(sessionId) }) {
                                        Icon(Icons.Default.Close, stringResource(R.string.settings_disconnect), tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Connection & Activity Logs", style = MaterialTheme.typography.titleSmall)
                        if (terminationLogs.isNotEmpty()) {
                            TextButton(onClick = { viewModel.clearServerLogs() }) {
                                Text("Clear")
                            }
                        }
                    }

                    if (terminationLogs.isEmpty()) {
                        Text("No logs recorded yet. Connect a web client to view activity.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    } else {
                        terminationLogs.forEach { log ->
                            val isError = log.client.equals("Error", true) || log.reason.lowercase().contains("error") || log.reason.lowercase().contains("failed")
                            val badgeColor = when (log.client.uppercase()) {
                                "SERVER" -> MaterialTheme.colorScheme.primary
                                "WEB" -> MaterialTheme.colorScheme.secondary
                                "PAIRING", "AUTH" -> MaterialTheme.colorScheme.tertiary
                                "API", "GET", "POST", "DELETE" -> MaterialTheme.colorScheme.outline
                                "ERROR" -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.primary
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            color = badgeColor.copy(alpha = 0.2f),
                                            shape = MaterialTheme.shapes.small
                                        ) {
                                            Text(
                                                log.client,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = badgeColor,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Text(
                                            java.time.Instant.ofEpochMilli(log.timestamp).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.Gray
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        log.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.settings_notifications), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = headerColor)
            
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_expense_reminders))
                Switch(
                    checked = viewModel.remindersEnabled,
                    onCheckedChange = { viewModel.updateReminderEnabled(it) }
                )
            }

            if (viewModel.remindersEnabled) {
                Column(modifier = Modifier.padding(start = 16.dp, top = 8.dp)) {
                    Text(stringResource(R.string.settings_frequency), style = MaterialTheme.typography.labelSmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        var freqText by remember { mutableStateOf(viewModel.reminderFrequency.toString()) }
                        OutlinedTextField(
                            value = freqText,
                            onValueChange = { 
                                freqText = it
                                it.toIntOrNull()?.let { freq -> viewModel.updateReminderFrequency(freq) }
                            },
                            modifier = Modifier.width(80.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            placeholder = { Text("1") }
                        )
                        Spacer(Modifier.width(8.dp))
                        var unitExpanded by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(onClick = { unitExpanded = true }) {
                                Text(viewModel.reminderUnit)
                            }
                            DropdownMenu(expanded = unitExpanded, onDismissRequest = { unitExpanded = false }) {
                                listOf("day/s", "week/s", "month/s", "year/s").forEach { unit ->
                                    DropdownMenuItem(text = { Text(unit) }, onClick = {
                                        viewModel.updateReminderUnit(unit)
                                        unitExpanded = false
                                    })
                                }
                            }
                        }
                    }
                    
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.label_time), style = MaterialTheme.typography.labelSmall)
                    val context = androidx.compose.ui.platform.LocalContext.current
                    OutlinedButton(
                        onClick = {
                            val parts = viewModel.reminderTime.split(":")
                            FinTimePickerDialog(context, { _, h, m ->
                                viewModel.updateReminderTime(String.format("%02d:%02d", h, m))
                            }, parts[0].toInt(), parts[1].toInt(), true).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(viewModel.reminderTime)
                    }

                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = viewModel.reminderMessage,
                        onValueChange = { viewModel.updateReminderMessage(it) },
                        label = { Text(stringResource(R.string.settings_notification_msg)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_cc_alert))
                    Text(stringResource(R.string.settings_cc_alert_desc), style = MaterialTheme.typography.labelSmall)
                }
                Switch(
                    checked = viewModel.ccAlertEnabled,
                    onCheckedChange = { viewModel.updateCcAlertEnabled(it) }
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.settings_attachments), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = headerColor)
            
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_enable_attachments))
                Switch(
                    checked = viewModel.attachmentsEnabled,
                    onCheckedChange = { 
                        if (it) {
                            showAttachmentWarning = true
                        } else {
                            viewModel.updateAttachmentsEnabled(false)
                        }
                    }
                )
            }
            if (viewModel.attachmentsEnabled) {
                Button(onClick = { folderPicker.launch(null) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (viewModel.attachmentFolderUri != null) stringResource(R.string.settings_change_attachment_folder) else stringResource(R.string.settings_select_attachment_folder))
                }
                if (viewModel.attachmentFolderUri != null) {
                    Text(viewModel.attachmentFolderUri!!, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
            }

            if (showAttachmentWarning) {
                AlertDialog(
                    onDismissRequest = { showAttachmentWarning = false },
                    title = { Text(stringResource(R.string.title_warning)) },
                    text = { Text(stringResource(R.string.msg_attachment_backup_warning)) },
                    confirmButton = {
                        Button(onClick = {
                            viewModel.updateAttachmentsEnabled(true)
                            showAttachmentWarning = false
                        }) { Text(stringResource(R.string.btn_confirm)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showAttachmentWarning = false }) { Text(stringResource(R.string.btn_cancel)) }
                    }
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.settings_regional), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = headerColor)
            
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_millions_system))
                Switch(checked = viewModel.useMillionsSystem, onCheckedChange = { viewModel.updateNumberSystem(it) })
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_decimal_places))
                var decimalExpanded by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { decimalExpanded = true }) {
                        Text("${viewModel.decimalPlaces} " + stringResource(R.string.settings_decimal_suffix))
                    }
                    DropdownMenu(expanded = decimalExpanded, onDismissRequest = { decimalExpanded = false }) {
                        (0..5).forEach { opt ->
                            DropdownMenuItem(
                                text = { Text(opt.toString()) },
                                onClick = {
                                    viewModel.updateDecimalPlaces(opt)
                                    decimalExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_fiscal_start))
                    Text(stringResource(R.string.settings_fiscal_start_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                var fiscalExpanded by remember { mutableStateOf(false) }
                var fiscalMonth by remember { mutableStateOf(viewModel.prefs.getInt("fiscal_year_start_month", 1).coerceIn(1, 12)) }
                fun monthName(m: Int) = java.time.Month.of(m).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())
                Box {
                    TextButton(onClick = { fiscalExpanded = true }) { Text(monthName(fiscalMonth)) }
                    DropdownMenu(expanded = fiscalExpanded, onDismissRequest = { fiscalExpanded = false }) {
                        (1..12).forEach { m ->
                            DropdownMenuItem(
                                text = { Text(monthName(m)) },
                                onClick = {
                                    fiscalMonth = m
                                    viewModel.prefs.edit().putInt("fiscal_year_start_month", m).apply()
                                    com.openapps.fintrack.domain.performance.FiscalYear.startMonth = m
                                    fiscalExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_tap_net_position))
                Switch(checked = viewModel.tapToShowNetPosition, onCheckedChange = { viewModel.updateTapToShowNetPosition(it) })
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.settings_data_entry), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = headerColor)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_multi_tag))
                Switch(checked = viewModel.multiTagEnabled, onCheckedChange = { viewModel.updateMultiTagEnabled(it) })
            }

            Spacer(Modifier.height(16.dp))
            MultiCurrencySettings(viewModel)

            Spacer(Modifier.height(8.dp))
            
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_auto_read))
                Switch(checked = viewModel.autoReadEnabled, onCheckedChange = { on ->
                    val ctx = context
                    val granted = listOf(android.Manifest.permission.RECEIVE_SMS, android.Manifest.permission.READ_SMS).all {
                        androidx.core.content.ContextCompat.checkSelfPermission(ctx, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    }
                    if (on && !granted) onNavigate("sms_inbox") else viewModel.updateAutoReadEnabled(on)
                })
            }
            
            if (viewModel.autoReadEnabled) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_sms_skip_personal))
                        Text(stringResource(R.string.settings_sms_skip_personal_desc), style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    }
                    Switch(checked = viewModel.smsSkipPersonal, onCheckedChange = { viewModel.updateSmsSkipPersonal(it) })
                }
                AutoReadCriteria(viewModel, onNavigate)
            }
            
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.settings_auto_read_note),
                style = MaterialTheme.typography.labelSmall,
                color = Color.Gray
            )

            Spacer(Modifier.height(16.dp))
            Text("App Updates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = headerColor)

            val autoCheckUpdates by viewModel.autoCheckUpdatesEnabled.collectAsState()
            val notifyUpdates by viewModel.notifyUpdateAvailable.collectAsState()
            val updateInfo by viewModel.updateAvailableState.collectAsState()
            val isCheckingUpdates by viewModel.isCheckingUpdate.collectAsState()
            val downloadProgress by viewModel.updateDownloadProgress.collectAsState()
            val updateApkReady by viewModel.updateApkReady.collectAsState()
            LaunchedEffect(updateInfo) { if (updateInfo != null) viewModel.refreshUpdateApkReady(context) }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Check for updates automatically")
                    Text("Checks GitHub Releases for new versions at most once every 2 days", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                }
                Switch(
                    checked = autoCheckUpdates,
                    onCheckedChange = { viewModel.updateAutoCheckUpdatesEnabled(it) }
                )
            }

            if (autoCheckUpdates) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Notify me when update is available")
                        Text("Receive a system notification when a new version is released", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    }
                    Switch(
                        checked = notifyUpdates,
                        onCheckedChange = { viewModel.updateNotifyUpdateAvailable(it) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            val updateResultMsg by viewModel.updateCheckResultMsg.collectAsState()

            if (updateResultMsg != null && updateInfo == null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = updateResultMsg!!,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { viewModel.clearUpdateCheckResultMsg() }) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            if (updateInfo != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Update Available (${updateInfo?.tagName})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(4.dp))
                        Text(updateInfo?.releaseNotes ?: "A new version of FinTrack is available on GitHub.", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(12.dp))
                        if (downloadProgress != null) {
                            LinearProgressIndicator(
                                progress = downloadProgress!!,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(4.dp))
                            Text("Downloading update... ${(downloadProgress!! * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                        } else {
                            Button(
                                onClick = { viewModel.downloadAndInstallUpdate(context) },
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Icon(if (updateApkReady) Icons.Default.SystemUpdate else Icons.Default.Download, null)
                                Spacer(Modifier.width(6.dp))
                                Text(if (updateApkReady) "Install" else "Update")
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { viewModel.checkForAppUpdates(context, force = true) },
                        enabled = !isCheckingUpdates
                    ) {
                        if (isCheckingUpdates) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("Checking...")
                        } else {
                            Icon(Icons.Default.SystemUpdate, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Check for Updates Now")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MultiCurrencySettings(viewModel: ExpenseViewModel) {
    var showBaseCurrencyDialog by remember { mutableStateOf(false) }
    
    val currencies = remember { 
        java.util.Currency.getAvailableCurrencies()
            .map { it.currencyCode }
            .sorted()
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_multi_currency))
            Text(stringResource(R.string.settings_multi_currency_desc), style = MaterialTheme.typography.labelSmall)
        }
        Switch(
            checked = viewModel.enableMultiCurrency,
            onCheckedChange = { 
                if (it) showBaseCurrencyDialog = true
                else viewModel.updateMultiCurrencyEnabled(false)
            }
        )
    }

    if (viewModel.enableMultiCurrency) {
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.settings_base_currency, viewModel.baseCurrency), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { showBaseCurrencyDialog = true },
                modifier = Modifier.weight(1f),
                enabled = !viewModel.isRefreshingRates
            ) {
                Text(stringResource(R.string.settings_change_base_currency))
            }
            Button(
                onClick = { viewModel.refreshExchangeRates() },
                modifier = Modifier.weight(1f),
                enabled = !viewModel.isRefreshingRates
            ) {
                if (viewModel.isRefreshingRates) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_refreshing))
                } else {
                    Icon(Icons.Default.Refresh, null)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.settings_refresh_rates))
                }
            }
        }

        if (viewModel.isRefreshingRates || viewModel.rateRefreshStatus != null) {
            Text(
                text = stringResource(R.string.settings_status, viewModel.rateRefreshStatus ?: stringResource(R.string.settings_waiting)),
                style = MaterialTheme.typography.labelSmall,
                color = if (viewModel.rateRefreshStatus == "Failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        
        viewModel.lastRateRefreshResult.value?.let { result ->
            Text(result, style = MaterialTheme.typography.labelSmall, color = if (result.contains("Successful")) Color(0xFF4CAF50) else Color.Red)
        }
        Text(stringResource(R.string.settings_last_refresh, viewModel.lastRateRefreshTime), style = MaterialTheme.typography.labelSmall, color = Color.Gray)
    }

    if (showBaseCurrencyDialog) {
        var searchQuery by remember { mutableStateOf("") }
        val filtered = remember(searchQuery) {
            if (searchQuery.isBlank()) currencies
            else currencies.filter { it.contains(searchQuery, ignoreCase = true) }
        }

        AlertDialog(
            onDismissRequest = { if (viewModel.enableMultiCurrency) showBaseCurrencyDialog = false },
            title = { Text(stringResource(R.string.settings_select_base_currency)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text(stringResource(R.string.settings_search_currency)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(modifier = Modifier.height(300.dp)) {
                        LazyColumn {
                            items(filtered) { code ->
                                val currency = java.util.Currency.getInstance(code)
                                ListItem(
                                    headlineContent = { Text("$code - ${currency.getDisplayName(java.util.Locale.getDefault())}") },
                                    modifier = Modifier.clickable {
                                        viewModel.updateBaseCurrency(code)
                                        viewModel.updateMultiCurrencyEnabled(true)
                                        showBaseCurrencyDialog = false
                                    }
                                )
                                Divider()
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                if (viewModel.enableMultiCurrency) {
                    TextButton(onClick = { showBaseCurrencyDialog = false }) { Text(stringResource(R.string.btn_cancel)) }
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoReadCriteria(viewModel: ExpenseViewModel, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.padding(top = 16.dp)) {
        Button(onClick = { onNavigate("rules") }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Rule, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.settings_manage_rules))
        }
        
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = viewModel.smsCurrencies,
            onValueChange = { viewModel.updateSmsCurrencies(it) },
            label = { Text(stringResource(R.string.settings_sms_currencies)) },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            stringResource(R.string.settings_sms_currencies_tip),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
        )
        
        OutlinedTextField(
            value = viewModel.smsKeywords,
            onValueChange = { viewModel.updateSmsKeywords(it) },
            label = { Text(stringResource(R.string.settings_sms_keywords)) },
            modifier = Modifier.fillMaxWidth()
        )
        
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.settings_match_criteria), style = MaterialTheme.typography.labelSmall)
        
        var criteriaExpanded by remember { mutableStateOf(false) }
        val criteriaOptions = listOf("OR" to "A or B", "AND" to "A and B", "ONLY_A" to "Only A", "ONLY_B" to "Only B")
        
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { criteriaExpanded = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(criteriaOptions.find { it.first == viewModel.smsConditionType }?.second ?: viewModel.smsConditionType)
                Icon(Icons.Default.ArrowDropDown, null)
            }
            DropdownMenu(expanded = criteriaExpanded, onDismissRequest = { criteriaExpanded = false }) {
                criteriaOptions.forEach { (key, label) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            viewModel.updateSmsConditionType(key)
                            criteriaExpanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun themeLabel(theme: String): String = when (theme) {
    "System" -> stringResource(R.string.settings_theme_system)
    "Light" -> stringResource(R.string.settings_theme_light)
    "Dark" -> stringResource(R.string.settings_theme_dark)
    else -> theme
}
