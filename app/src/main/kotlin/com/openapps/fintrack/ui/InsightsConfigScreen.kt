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

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.InsightThresholds

data class ThresholdRuleItem(
    val id: String,
    val prefKey: String,
    val title: String,
    val description: String,
    val prefixText: String,
    val defaultValue: Double,
    val unit: String,
    val suffixText: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsConfigScreen(
    viewModel: ExpenseViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var editingItem by remember { mutableStateOf<Pair<ThresholdRuleItem, Double>?>(null) }
    var inputValText by remember { mutableStateOf("") }
    var editError by remember { mutableStateOf<String?>(null) }

    val currentThresholds = remember(viewModel.refreshTrigger.value) {
        viewModel.getInsightThresholds()
    }

    val ruleItems = listOf(
        ThresholdRuleItem("credit_util", "insight_credit_util", "Credit Card Utilization", "Warns if credit card balance exceeds the specified percentage of total credit limit.", "Alert when Credit Card utilization exceeds ", currentThresholds.creditUtilPct, "%", "."),
        ThresholdRuleItem("windfall", "insight_windfall", "Windfall Income Threshold", "Recommends a 50/30/20 investment split when income spikes unexpectedly.", "Trigger Windfall recommendation when income exceeds 3-month average by ", currentThresholds.windfallMultPct, "%", "."),
        ThresholdRuleItem("vendor_risk", "insight_vendor_risk", "Vendor Concentration Risk", "Flags over-concentration of monthly expenses with a single merchant or party.", "Warn when spending with a single merchant exceeds ", currentThresholds.vendorConcentrationPct, "%", " of total monthly expenses."),
        ThresholdRuleItem("debt_ratio", "insight_debt_ratio", "Debt-to-Income Warning", "Alerts when monthly loan EMIs take up too high a share of income.", "Raise Debt Warning when total loan EMIs exceed ", currentThresholds.debtToIncomePct, "%", " of monthly income."),
        ThresholdRuleItem("invest_target", "insight_invest_target", "Investment Target Slump", "Notifies you if monthly investments fall short of your income-based target.", "Alert when monthly investments drop below ", currentThresholds.investTargetPct, "%", " of last month's income."),
        ThresholdRuleItem("spending_pulse", "insight_spending_pulse", "Spending Pulse Progress", "Tracks monthly expense milestones against your baseline income.", "Show Spending Pulse notification when expenses reach ", currentThresholds.spendingPulsePct, "%", " of last month's income."),
        ThresholdRuleItem("spending_velocity", "insight_spending_velocity", "High Spending Velocity", "Warns against rapid post-payday spending sprees.", "Trigger Spending Velocity alert if over ", currentThresholds.spendingVelocityPct, "%", " of average income is spent within 10 days of payday."),
        ThresholdRuleItem("price_hike", "insight_price_hike", "Category Price Hike Detection", "Flags categories where monthly spending has jumped significantly above 3-month average.", "Detect Price Hike when category spending exceeds 3-month average by ", currentThresholds.priceHikePct, "%", "."),
        ThresholdRuleItem("idle_cash", "insight_idle_cash", "Idle Cash Investment Opportunity", "Identifies surplus idle cash in bank accounts that could yield higher returns.", "Recommend investment opportunity when net bank balance exceeds ", currentThresholds.idleCashPct, "%", " of 3-month average expenses."),
        ThresholdRuleItem("ef_months", "insight_ef_months", "Emergency Fund Target Coverage", "Evaluates whether your designated emergency fund covers sufficient living expenses.", "Target Emergency Fund coverage of ", currentThresholds.emergencyFundMonths, " months", " of average expenses."),
        ThresholdRuleItem("savings_drop", "insight_savings_drop", "Savings Rate Drop Alert", "Warns when your net savings rate experiences a sudden decline.", "Alert when monthly savings rate drops by more than ", currentThresholds.savingsRateDropPct, "%", " compared to 3-month average."),
        ThresholdRuleItem("weekend_bias", "insight_weekend_bias", "Weekend Spending Spike", "Identifies weekend non-essential spending bias.", "Warn when weekend spending exceeds ", currentThresholds.weekendBiasPct, "%", " of total monthly expenses."),
        ThresholdRuleItem("sub_drain", "insight_sub_drain", "Subscription Audit Threshold", "Alerts when fixed recurring subscription costs consume an excessive share of income.", "Flag Subscription Audit when recurring subscriptions consume over ", currentThresholds.subDrainPct, "%", " of monthly income."),
        ThresholdRuleItem("micro_leak", "insight_micro_leak_amt", "Micro-Leak Aggregator (Latte Factor)", "Aggregates frequent small purchases below a threshold amount to highlight hidden spending leaks.", "Aggregate purchases under ", currentThresholds.microLeakMaxAmount, "$", " as micro-leaks."),
        ThresholdRuleItem("due_cluster", "insight_due_cluster_days", "Clustered Due Dates Warning", "Detects when multiple credit card bills or loan EMIs fall within a short time window.", "Flag clustered payments due within ", currentThresholds.dueClusteringWindowDays, " days", " of each other."),
        ThresholdRuleItem("burn_rate", "insight_burn_rate_days", "Payday Burn Rate (Runway Analysis)", "Calculates remaining days of liquidity based on daily burn rate before next salary date.", "Warn if available liquidity runs out ", currentThresholds.burnRateWarningDays, " days", " or more before next payday."),
        ThresholdRuleItem("cash_flow_buffer", "insight_cash_flow_buffer", "Cash Flow Low-Point Forecast", "Projects daily bank balances for 30 days to forecast balance dips or overdraft risks.", "Alert when 30-day projected balance dips below buffer of ", currentThresholds.cashFlowLowBuffer, "$", ".")
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Insights & Threshold Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.btn_back))
                    }
                },
                actions = {
                    IconButton(onClick = {
                        viewModel.resetInsightThresholdsToDefault()
                        Toast.makeText(context, "Thresholds reset to defaults", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reset to Defaults")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Lightbulb, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Tap on any highlighted threshold number to set your own custom rule trigger value.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(ruleItems) { item ->
                    val refreshState by viewModel.refreshTrigger.collectAsState()
                    val isEnabled = remember(refreshState) { viewModel.isInsightRuleEnabled(item.id) }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = isEnabled,
                                    onCheckedChange = { checked ->
                                        viewModel.setInsightRuleEnabled(item.id, checked)
                                    }
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(item.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(10.dp))

                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = item.prefixText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                                
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .align(Alignment.CenterVertically)
                                        .clip(CircleShape)
                                        .clickable {
                                            val currentVal = item.defaultValue
                                            editingItem = item to currentVal
                                            inputValText = if (currentVal % 1.0 == 0.0) currentVal.toInt().toString() else currentVal.toString()
                                            editError = null
                                        }
                                        .border(1.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                ) {
                                    Text(
                                        text = (if (item.defaultValue % 1.0 == 0.0) item.defaultValue.toInt().toString() else item.defaultValue.toString()) + item.unit,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }

                                if (item.suffixText.isNotBlank()) {
                                    Text(
                                        text = item.suffixText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (editingItem != null) {
        val (item, currentVal) = editingItem!!

        AlertDialog(
            onDismissRequest = { editingItem = null },
            title = { Text("Edit Threshold - ${item.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter custom threshold value for ${item.title}:", style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = inputValText,
                        onValueChange = { inputValText = it; editError = null },
                        label = { Text("Threshold (${item.unit.ifBlank { "Value" }})") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    editError?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val doubleVal = inputValText.toDoubleOrNull()
                    if (doubleVal == null || doubleVal < 0.0) {
                        editError = "Please enter a valid positive number"
                        return@Button
                    }
                    viewModel.saveInsightThreshold(item.prefKey, doubleVal)
                    Toast.makeText(context, "Threshold updated", Toast.LENGTH_SHORT).show()
                    editingItem = null
                }) {
                    Text("Save Threshold")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingItem = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}
