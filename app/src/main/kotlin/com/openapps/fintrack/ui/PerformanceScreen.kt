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
import androidx.compose.ui.res.stringResource
import com.openapps.fintrack.R
import com.openapps.fintrack.domain.model.*
import com.openapps.fintrack.domain.performance.statusOf
import com.openapps.fintrack.domain.performance.FiscalYear
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import com.openapps.fintrack.ui.theme.finColors
import androidx.compose.ui.text.drawText
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ColumnGrouping(val labelRes: Int) {
    MONTHLY(R.string.label_monthly),
    QUARTERLY(R.string.label_quarterly),
    HALF_YEARLY(R.string.label_half_yearly),
    YEARLY(R.string.label_yearly),
    CUSTOM(R.string.label_custom)
}

data class GroupedColumn(
    val label: String,
    val chartLabel: String,
    val months: List<String>
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PerformanceScreen(
    viewModel: ExpenseViewModel,
    onBack: () -> Unit,
    isEmbedded: Boolean = false,
    onNavigate: (String) -> Unit = {}
) {
    FiscalYear.startMonth = viewModel.prefs.getInt("fiscal_year_start_month", 1).coerceIn(1, 12)
    var startDate by remember { mutableStateOf(LocalDate.now().minusMonths(6).withDayOfMonth(1).format(DateTimeFormatter.ISO_DATE)) }
    var endDate by remember { mutableStateOf(LocalDate.now().format(DateTimeFormatter.ISO_DATE)) }
    var showFilter by remember { mutableStateOf(false) }
    var grouping by remember { mutableStateOf(ColumnGrouping.MONTHLY) }
    var customValue by remember { mutableStateOf("1") }
    var customUnit by remember { mutableStateOf("month/s") }
    var showCustomDialog by remember { mutableStateOf(false) }
    
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedBudgetId by remember { mutableIntStateOf(-1) }
    var selectedCategoryId by remember { mutableIntStateOf(-1) }

    val performanceData by viewModel.getPerformanceData(startDate, endDate).collectAsState(initial = PerformanceDashboardData(emptyList(), emptyList(), emptyList(), emptyList()))
    val metrics = performanceData.metrics
    val budgets = performanceData.budgetSummaries
    val budgetTrends = performanceData.budgetTrends
    val categoryTrends = performanceData.categoryTrends

    Scaffold(
        topBar = {
            if (!isEmbedded) {
                TopAppBar(
                    title = { Text(stringResource(R.string.title_performance_dashboard)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.btn_back))
                        }
                    },
                    actions = {
                        var showGroupingMenu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { showGroupingMenu = true }) {
                                Icon(Icons.Default.ViewColumn, stringResource(R.string.label_column_grouping))
                            }
                            DropdownMenu(expanded = showGroupingMenu, onDismissRequest = { showGroupingMenu = false }) {
                                ColumnGrouping.entries.forEach { g ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(g.labelRes)) },
                                        onClick = {
                                            if (g == ColumnGrouping.CUSTOM) {
                                                showCustomDialog = true
                                            } else {
                                                grouping = g
                                            }
                                            showGroupingMenu = false
                                        },
                                        trailingIcon = { if (grouping == g) Icon(Icons.Default.Check, null) }
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { showFilter = true }) {
                            Icon(Icons.Default.DateRange, stringResource(R.string.label_select_period))
                        }
                    }
                )
            }
        }
    ) { padding ->
        val contentPadding = if (isEmbedded) PaddingValues(0.dp) else padding
        Column(modifier = Modifier.padding(contentPadding).fillMaxSize()) {
            if (isEmbedded) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 0.dp, end = 8.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    var showGroupingMenu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { showGroupingMenu = true }) {
                            Icon(Icons.Default.ViewColumn, stringResource(R.string.label_column_grouping))
                        }
                        DropdownMenu(expanded = showGroupingMenu, onDismissRequest = { showGroupingMenu = false }) {
                            ColumnGrouping.entries.forEach { g ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(g.labelRes)) },
                                    onClick = {
                                        if (g == ColumnGrouping.CUSTOM) {
                                            showCustomDialog = true
                                        } else {
                                            grouping = g
                                        }
                                        showGroupingMenu = false
                                    },
                                    trailingIcon = { if (grouping == g) Icon(Icons.Default.Check, null) }
                                )
                            }
                        }
                    }
                    IconButton(onClick = { showFilter = true }) {
                        Icon(Icons.Default.DateRange, stringResource(R.string.label_select_period))
                    }
                }
            }
            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text(stringResource(R.string.perf_tab_overview)) })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text(stringResource(R.string.label_numbers)) })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text(stringResource(R.string.label_charts)) })
            }

            if (showCustomDialog) {
                var tempValue by remember { mutableStateOf(customValue) }
                var tempUnit by remember { mutableStateOf(customUnit) }
                
                AlertDialog(
                    onDismissRequest = { showCustomDialog = false },
                    title = { Text(stringResource(R.string.label_custom)) },
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = tempValue,
                                onValueChange = { tempValue = it },
                                modifier = Modifier.width(80.dp),
                                label = { Text("No.") },
                                singleLine = true,
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                            )
                            
                            var unitExpanded by remember { mutableStateOf(false) }
                            val unitOptions = listOf("day/s" to R.string.label_days, "week/s" to R.string.label_weeks, "month/s" to R.string.label_months, "year/s" to R.string.label_years)
                            
                            Box(modifier = Modifier.weight(1f)) {
                                OutlinedTextField(
                                    value = stringResource(unitOptions.find { it.first == tempUnit }?.second ?: R.string.label_months),
                                    onValueChange = {},
                                    readOnly = true,
                                    modifier = Modifier.fillMaxWidth().clickable { unitExpanded = true },
                                    enabled = false,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        disabledTextColor = MaterialTheme.colorScheme.onSurface,
                                        disabledBorderColor = MaterialTheme.colorScheme.outline,
                                        disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    trailingIcon = { Icon(Icons.Default.ArrowDropDown, "") }
                                )
                                DropdownMenu(expanded = unitExpanded, onDismissRequest = { unitExpanded = false }) {
                                    unitOptions.forEach { (key, res) ->
                                        DropdownMenuItem(text = { Text(stringResource(res)) }, onClick = { tempUnit = key; unitExpanded = false })
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Button(onClick = {
                            customValue = tempValue
                            customUnit = tempUnit
                            grouping = ColumnGrouping.CUSTOM
                            showCustomDialog = false
                        }) { Text(stringResource(R.string.btn_apply)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showCustomDialog = false }) { Text(stringResource(R.string.btn_cancel)) }
                    }
                )
            }

            if (showFilter) {
                DateRangeFilterDialog(onDismiss = { showFilter = false }, onApply = { s, e -> startDate = s; endDate = e; showFilter = false })
            }

            val cVal = customValue.toIntOrNull() ?: 1
            if (selectedTab == 0) {
                PerformanceOverview(viewModel)
            } else if (selectedTab == 1) {
                NumbersView(metrics, budgets, budgetTrends, categoryTrends, selectedBudgetId, selectedCategoryId, { selectedBudgetId = it }, { selectedCategoryId = it }, grouping, cVal, customUnit, viewModel,
                    onCompareCategory = { onNavigate("category_compare/$it") },
                    onCompareType = { onNavigate("type_compare/$it") })
            } else {
                ChartsView(metrics, budgets, grouping, cVal, customUnit, viewModel)
            }
        }
    }
}

fun getGroupedColumns(days: List<String>, grouping: ColumnGrouping, customValue: Int = 1, customUnit: String = "month/s"): List<GroupedColumn> {
    if (days.isEmpty()) return emptyList()
    val sortedDays = days.sorted()

    if (grouping == ColumnGrouping.MONTHLY) {
        val months = sortedDays.map { it.substring(0, 7) }.distinct()
        return months.map { m ->
            val label = try {
                LocalDate.parse("$m-01").format(DateTimeFormatter.ofPattern("MMM-yy"))
            } catch (e: Exception) { m }
            GroupedColumn(label, label, days.filter { it.startsWith(m) })
        }
    }

    if (grouping == ColumnGrouping.CUSTOM) {
        val groups = mutableListOf<GroupedColumn>()
        val start = LocalDate.parse(sortedDays.first())
        val end = LocalDate.parse(sortedDays.last())
        
        var currentStart = start
        while (!currentStart.isAfter(end)) {
            val currentEnd = when (customUnit) {
                "day/s" -> currentStart.plusDays(customValue.toLong() - 1)
                "week/s" -> currentStart.plusWeeks(customValue.toLong()).minusDays(1)
                "month/s" -> currentStart.plusMonths(customValue.toLong()).minusDays(1)
                "year/s" -> currentStart.plusYears(customValue.toLong()).minusDays(1)
                else -> currentStart.plusMonths(1).minusDays(1)
            }
            
            val periodDays = sortedDays.filter { 
                val d = LocalDate.parse(it)
                !d.isBefore(currentStart) && !d.isAfter(currentEnd)
            }
            
            if (periodDays.isNotEmpty()) {
                val label = if (customUnit == "day/s" && customValue == 1) {
                    currentStart.format(DateTimeFormatter.ofPattern("dd-MMM"))
                } else {
                    "${currentStart.format(DateTimeFormatter.ofPattern("dd-MMM"))} to ${currentEnd.coerceAtMost(end).format(DateTimeFormatter.ofPattern("dd-MMM-yy"))}"
                }
                
                val chartLabel = if (customUnit == "day/s" && customValue == 1) {
                    currentStart.format(DateTimeFormatter.ofPattern("dd-MMM"))
                } else {
                    val startMonth = currentStart.format(DateTimeFormatter.ofPattern("MMM-yy"))
                    val endMonth = currentEnd.coerceAtMost(end).format(DateTimeFormatter.ofPattern("MMM-yy"))
                    if (startMonth == endMonth) startMonth else "$startMonth\nto\n$endMonth"
                }
                
                groups.add(GroupedColumn(label, chartLabel, periodDays))
            }
            
            currentStart = when (customUnit) {
                "day/s" -> currentStart.plusDays(customValue.toLong())
                "week/s" -> currentStart.plusWeeks(customValue.toLong())
                "month/s" -> currentStart.plusMonths(customValue.toLong())
                "year/s" -> currentStart.plusYears(customValue.toLong())
                else -> currentStart.plusMonths(1)
            }
        }
        return groups
    }

    val groups = mutableListOf<GroupedColumn>()
    var currentGroupDays = mutableListOf<String>()
    var currentGroupKey = ""

    for (dStr in sortedDays) {
        val date = LocalDate.parse(dStr)
        val fyYear = FiscalYear.yearStart(date).year
        val fyIndex = FiscalYear.index(date.monthValue)
        val key = when (grouping) {
            ColumnGrouping.QUARTERLY -> "$fyYear-Q${fyIndex / 3 + 1}"
            ColumnGrouping.HALF_YEARLY -> "$fyYear-H${fyIndex / 6 + 1}"
            ColumnGrouping.YEARLY -> "$fyYear"
            else -> dStr.substring(0, 7)
        }

        if (currentGroupKey == "") {
            currentGroupKey = key
            currentGroupDays.add(dStr)
        } else if (currentGroupKey == key) {
            currentGroupDays.add(dStr)
        } else {
            groups.add(createGroupedColumn(currentGroupDays, grouping))
            currentGroupKey = key
            currentGroupDays = mutableListOf(dStr)
        }
    }
    if (currentGroupDays.isNotEmpty()) {
        groups.add(createGroupedColumn(currentGroupDays, grouping))
    }

    return groups
}

private fun createGroupedColumn(days: List<String>, grouping: ColumnGrouping): GroupedColumn {
    val first = LocalDate.parse(days.first())
    val last = LocalDate.parse(days.last())
    val label = if (days.size <= 31 && grouping != ColumnGrouping.YEARLY) {
        first.format(DateTimeFormatter.ofPattern("MMM-yy"))
    } else {
        val firstPart = first.format(DateTimeFormatter.ofPattern("MMM-yy"))
        val lastPart = last.format(DateTimeFormatter.ofPattern("MMM-yy"))
        if (firstPart == lastPart) firstPart else "$firstPart-$lastPart"
    }
    return GroupedColumn(label, label, days)
}

@Composable
fun NumbersView(
    metrics: List<PerformanceMetricData>,
    budgets: List<BudgetPerformanceData>,
    budgetTrends: List<BudgetTrendData>,
    categoryTrends: List<CategoryPerformanceData>,
    selectedBudgetId: Int,
    selectedCategoryId: Int,
    onBudgetSelected: (Int) -> Unit,
    onCategorySelected: (Int) -> Unit,
    grouping: ColumnGrouping,
    customValue: Int,
    customUnit: String,
    viewModel: ExpenseViewModel,
    onCompareCategory: (Int) -> Unit = {},
    onCompareType: (String) -> Unit = {}
) {
    val perfTargets = remember { loadPerfTargets(viewModel) }
    val days = metrics.firstOrNull()?.periodValues?.keys?.sorted() ?: emptyList()
    
    val groupedColumns = remember(days, grouping, customValue, customUnit) { getGroupedColumns(days, grouping, customValue, customUnit) }
    
    val monthScrollState = rememberScrollState()
    val budgetSummaryScrollState = rememberScrollState()

    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.label_budget_performance), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                
                var expanded by remember { mutableStateOf(false) }
                val currentBudgetName = budgets.find { it.budgetId == selectedBudgetId }?.name ?: stringResource(R.string.label_all_budgets)
                
                Box {
                    TextButton(onClick = { expanded = true }) {
                        Text(currentBudgetName)
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.label_all_budgets)) }, onClick = { onBudgetSelected(-1); expanded = false })
                        budgets.forEach { b ->
                            DropdownMenuItem(text = { Text(b.name) }, onClick = { onBudgetSelected(b.budgetId); expanded = false })
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (selectedBudgetId == -1) {
            stickyHeader {
                Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 4.dp)) {
                    TableCell(stringResource(R.string.label_item), width = 140.dp, isHeader = true)
                    Box(Modifier.horizontalScroll(monthScrollState)) {
                        Row {
                            TableCell(stringResource(R.string.label_period), width = 120.dp, isHeader = true)
                            TableCell(stringResource(R.string.label_budget), width = 100.dp, isHeader = true)
                            TableCell(stringResource(R.string.label_actual), width = 100.dp, isHeader = true)
                            TableCell(stringResource(R.string.label_var_amt), width = 100.dp, isHeader = true)
                            TableCell(stringResource(R.string.label_var_pct), width = 80.dp, isHeader = true)
                        }
                    }
                }
            }
            items(budgets) { b ->
                Row(Modifier.padding(vertical = 4.dp)) {
                    TableCell(b.name, width = 140.dp, isHeader = true)
                    Box(Modifier.horizontalScroll(monthScrollState)) {
                        Row {
                            TableCell(b.duration, width = 120.dp)
                            TableCell(viewModel.formatAmount(b.budget), width = 100.dp)
                            TableCell(viewModel.formatAmount(b.actual), width = 100.dp)
                            TableCell(viewModel.formatAmount(b.variance), width = 100.dp, color = if (b.variance >= 0) Color(0xFF4CAF50) else Color.Red)
                            TableCell(String.format(Locale.US, "%.1f%%", b.variancePercent), width = 80.dp, color = if (b.variance >= 0) Color(0xFF4CAF50) else Color.Red)
                        }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        } else {
            val trend = budgetTrends.find { it.budgetId == selectedBudgetId }
            if (trend != null) {
                stickyHeader {
                    Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 4.dp)) {
                        TableCell(stringResource(R.string.label_metric), width = 140.dp, isHeader = true)
                        Box(Modifier.horizontalScroll(monthScrollState)) {
                            Row {
                                groupedColumns.forEach { g ->
                                    TableCell(g.label, width = 120.dp, isHeader = true)
                                }
                            }
                        }
                    }
                }
                val budgetMetrics = listOf("Budget", "Actual", "Var Amt", "Var %")
                items(budgetMetrics) { metric ->
                    Row(Modifier.padding(vertical = 4.dp)) {
                        val metricLabel = when(metric) {
                            "Budget" -> stringResource(R.string.label_budget)
                            "Actual" -> stringResource(R.string.label_actual)
                            "Var Amt" -> stringResource(R.string.label_var_amt)
                            "Var %" -> stringResource(R.string.label_var_pct)
                            else -> metric
                        }
                        TableCell(metricLabel, width = 140.dp, isHeader = true)
                        Box(Modifier.horizontalScroll(monthScrollState)) {
                            Row {
                                groupedColumns.forEach { g ->

                                    val monthsInGroup = g.months.map { it.substring(0, 7) }.distinct()
                                    val dataList = monthsInGroup.mapNotNull { trend.monthData[it] }
                                    
                                    val budget = dataList.sumOf { it.budget }
                                    val actual = dataList.sumOf { it.actual }
                                    val variance = budget - actual
                                    val varPct = if (budget > 0) (variance / budget) * 100 else 0.0

                                    val value = when(metric) {
                                        "Budget" -> viewModel.formatAmount(budget)
                                        "Actual" -> viewModel.formatAmount(actual)
                                        "Var Amt" -> viewModel.formatAmount(variance)
                                        "Var %" -> String.format(Locale.US, "%.1f%%", varPct)
                                        else -> ""
                                    }
                                    val color = if ((metric == "Var Amt" || metric == "Var %") && variance < 0) Color.Red else if ((metric == "Var Amt" || metric == "Var %") && variance > 0) Color(0xFF4CAF50) else Color.Unspecified
                                    TableCell(value, width = 120.dp, color = color)
                                }
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.label_category_performance), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                
                var expanded by remember { mutableStateOf(false) }
                val currentCategoryName = categoryTrends.find { it.categoryId == selectedCategoryId }?.categoryName ?: stringResource(R.string.label_all_categories)
                
                Box {
                    TextButton(onClick = { expanded = true }) {
                        Text(currentCategoryName)
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.label_all_categories)) }, onClick = { onCategorySelected(-1); expanded = false })
                        categoryTrends.sortedWith(compareByDescending<CategoryPerformanceData> { it.categoryType == "income" }.thenBy { it.categoryName.lowercase() }).forEach { c ->
                            DropdownMenuItem(
                                text = { Text(c.categoryName) },
                                leadingIcon = { Box(Modifier.size(8.dp).background(if (c.categoryType == "income") MaterialTheme.finColors.income else MaterialTheme.finColors.over, RoundedCornerShape(4.dp))) },
                                onClick = { onCategorySelected(c.categoryId); expanded = false }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (selectedCategoryId == -1) {
            stickyHeader {
                Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 4.dp)) {
                    TableCell(stringResource(R.string.label_category), width = 140.dp, isHeader = true)
                    Box(Modifier.horizontalScroll(monthScrollState)) {
                        Row {
                            groupedColumns.forEach { g ->
                                TableCell(g.label, width = 120.dp, isHeader = true)
                            }
                        }
                    }
                }
            }
            listOf("income" to R.string.label_income, "expense" to R.string.label_expense).forEach { (type, titleRes) ->
                val group = categoryTrends.filter { it.categoryType == type }
                    .filter { ct -> groupedColumns.any { g -> g.months.map { it.substring(0, 7) }.distinct().sumOf { ct.monthData[it]?.amount ?: 0.0 } != 0.0 } }
                if (group.isEmpty()) return@forEach
                item(key = "cat_head_$type") {
                    Text(
                        stringResource(titleRes), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                        color = if (type == "income") MaterialTheme.finColors.income else MaterialTheme.finColors.over,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp, start = 4.dp)
                    )
                }
                items(group, key = { "cat_${it.categoryId}" }) { ct ->
                    Row(Modifier.fillMaxWidth().clickable { onCompareCategory(ct.categoryId) }.padding(vertical = 4.dp)) {
                        TableCell(ct.categoryName, width = 140.dp, isHeader = true)
                        Box(Modifier.horizontalScroll(monthScrollState)) {
                            Row {
                                groupedColumns.forEach { g ->
                                    val monthsInGroup = g.months.map { it.substring(0, 7) }.distinct()
                                    val total = monthsInGroup.sumOf { ct.monthData[it]?.amount ?: 0.0 }
                                    TableCell(viewModel.formatAmount(total), width = 120.dp)
                                }
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
                item(key = "cat_total_$type") {
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).clickable { onCompareType(type) }.padding(vertical = 4.dp)) {
                        TableCell(stringResource(R.string.perf_subtotal), width = 140.dp, isHeader = true)
                        Box(Modifier.horizontalScroll(monthScrollState)) {
                            Row {
                                groupedColumns.forEach { g ->
                                    val monthsInGroup = g.months.map { it.substring(0, 7) }.distinct()
                                    val total = group.sumOf { ct -> monthsInGroup.sumOf { ct.monthData[it]?.amount ?: 0.0 } }
                                    Text(
                                        viewModel.formatAmount(total), modifier = Modifier.width(120.dp).padding(4.dp), maxLines = 1,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (type == "income") MaterialTheme.finColors.income else MaterialTheme.finColors.over
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val trend = categoryTrends.find { it.categoryId == selectedCategoryId }
            if (trend != null) {
                stickyHeader {
                    Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 4.dp)) {
                        TableCell(stringResource(R.string.label_metric), width = 140.dp, isHeader = true)
                        Box(Modifier.horizontalScroll(monthScrollState)) {
                            Row {
                                groupedColumns.forEach { g ->
                                    TableCell(g.label, width = 120.dp, isHeader = true)
                                }
                            }
                        }
                    }
                }
                item(key = "cat_compare_btn") {
                    OutlinedButton(onClick = { onCompareCategory(trend.categoryId) }, modifier = Modifier.padding(vertical = 8.dp)) {
                        Text(stringResource(R.string.perf_compare_periods_btn))
                    }
                }
                val upIsGood = trend.categoryType == "income"
                val catMetrics = listOf("Amount", "MoM Change", "MoM %", "YoY Amount", "YoY Change")
                items(catMetrics) { metric ->
                    Row(Modifier.padding(vertical = 4.dp)) {
                        val metricLabel = when(metric) {
                            "Amount" -> stringResource(R.string.label_amount)
                            "MoM Change" -> stringResource(R.string.label_mom_change)
                            "MoM %" -> stringResource(R.string.label_mom_pct)
                            "YoY Amount" -> stringResource(R.string.label_yoy_amount)
                            "YoY Change" -> stringResource(R.string.label_yoy_change)
                            else -> metric
                        }
                        TableCell(metricLabel, width = 140.dp, isHeader = true)
                        Box(Modifier.horizontalScroll(monthScrollState)) {
                            Row {
                                groupedColumns.forEach { g ->
                                    val monthsInGroup = g.months.map { it.substring(0, 7) }.distinct()
                                    val dataList = monthsInGroup.mapNotNull { trend.monthData[it] }
                                    val amount = dataList.sumOf { it.amount }
                                    val momChange = dataList.sumOf { it.momChange }
                                    val yoyAmount = dataList.sumOf { it.yoyAmount }
                                    val yoyChange = dataList.sumOf { it.yoyChange }
                                    
                                    val value = when(metric) {
                                        "Amount" -> viewModel.formatAmount(amount)
                                        "MoM Change" -> viewModel.formatAmount(momChange)
                                        "MoM %" -> {
                                            val prevTotal = amount - momChange
                                            val pct = if (prevTotal > 0) (momChange / prevTotal) * 100 else 0.0
                                            String.format(Locale.US, "%.1f%%", pct)
                                        }
                                        "YoY Amount" -> viewModel.formatAmount(yoyAmount)
                                        "YoY Change" -> viewModel.formatAmount(yoyChange)
                                        else -> ""
                                    }
                                    val delta = if (metric.startsWith("MoM")) momChange else if (metric.startsWith("YoY")) yoyChange else 0.0
                                    val color = if ((metric.contains("Change") || metric.contains("%")) && delta != 0.0) {
                                        if ((delta > 0) == upIsGood) MaterialTheme.finColors.onTrack else MaterialTheme.finColors.over
                                    } else Color.Unspecified
                                    Box(Modifier.clickable { onCompareCategory(trend.categoryId) }) { TableCell(value, width = 120.dp, color = color) }
                                }
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }

        item {
            Text(stringResource(R.string.label_financial_metrics, stringResource(grouping.labelRes)), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
        }

        stickyHeader {
            Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 4.dp)) {
                TableCell(stringResource(R.string.label_metric), width = 140.dp, isHeader = true)
                Box(Modifier.horizontalScroll(monthScrollState)) {
                    Row {
                        groupedColumns.forEach { g ->
                            TableCell(g.label, width = 120.dp, isHeader = true)
                        }
                    }
                }
            }
        }
        items(metrics) { m ->
            Row(Modifier.padding(vertical = 4.dp)) {
                TableCell(m.name, width = 140.dp, isHeader = true)
                Box(Modifier.horizontalScroll(monthScrollState)) {
                    Row {
                        groupedColumns.forEach { g ->
                            val value = m.valueFor(g.months)
                            val displayValue = when {
                                value == null -> "—"
                                m.unit == "%" -> String.format(Locale.US, "%.1f%%", value)
                                else -> viewModel.formatAmount(value)
                            }
                            val targetColor = perfMetricForRow(m.name)?.let { pm ->
                                statusOf(pm, value, perfTargets[pm] ?: pm.defaultTarget).tone().color()
                            } ?: Color.Unspecified
                            TableCell(displayValue, width = 120.dp, color = targetColor)
                        }
                    }
                }
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }

        item { Spacer(Modifier.height(80.dp)) }
    }
}

@Composable
fun ChartsView(
    metrics: List<PerformanceMetricData>,
    budgets: List<BudgetPerformanceData>,
    grouping: ColumnGrouping,
    customValue: Int,
    customUnit: String,
    viewModel: ExpenseViewModel
) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        val incomeMetric = metrics.find { it.name == "Income" }
        val expenseMetric = metrics.find { it.name == "Expense" }
        if (incomeMetric != null && expenseMetric != null) {
            item {
                val grouped = getGroupedColumns(incomeMetric.periodValues.keys.sorted(), grouping, customValue, customUnit)
                if (grouped.isNotEmpty()) {
                    Column {
                        Text(stringResource(R.string.perf_chart_income_expense), style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        Card(modifier = Modifier.fillMaxWidth()) {
                            IncomeExpenseChart(
                                income = grouped.map { g -> incomeMetric.valueFor(g.months) ?: 0.0 },
                                expense = grouped.map { g -> expenseMetric.valueFor(g.months) ?: 0.0 },
                                labels = grouped.map { it.chartLabel },
                                viewModel = viewModel,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }
            }
        }
        metrics.filter { it !== incomeMetric && it !== expenseMetric }.forEach { m ->
            item {
                val days = (m.periodValues.keys + m.denominator.keys).sorted()
                val grouped = getGroupedColumns(days, grouping, customValue, customUnit)
                
                val dataPoints = grouped.map { g -> m.valueFor(g.months) ?: 0.0 }
                val labels = grouped.map { it.chartLabel }

                if (dataPoints.isNotEmpty()) {
                    Column {
                        Text(m.name, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        Card(modifier = Modifier.fillMaxWidth().height(260.dp)) {
                            Box(Modifier.padding(16.dp)) {
                                LineChart(
                                    data = dataPoints,
                                    labels = labels,
                                    modifier = Modifier.fillMaxSize(),
                                    lineColor = MaterialTheme.colorScheme.primary,
                                    pointColor = MaterialTheme.colorScheme.secondary,
                                    showValuesAbovePoints = true
                                )
                            }
                        }
                    }
                }
            }
        }

        if (budgets.isNotEmpty()) {
            item {
                Text(stringResource(R.string.label_budget_variances_pct), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                Card(modifier = Modifier.fillMaxWidth().height(260.dp)) {
                    Box(Modifier.padding(16.dp)) {
                        LineChart(
                            data = budgets.map { it.variancePercent },
                            labels = budgets.map { it.name.take(5) },
                            modifier = Modifier.fillMaxSize(),
                            lineColor = Color.Magenta,
                            pointColor = Color.Blue,
                            showValuesAbovePoints = true
                        )
                    }
                }
            }
        }
        
        item { Spacer(Modifier.height(80.dp)) }
    }
}

@Composable
fun HorizontalTable(content: @Composable () -> Unit) {
    val scrollState = rememberScrollState()
    Box(modifier = Modifier.horizontalScroll(scrollState)) {
        content()
    }
}

@Composable
fun TableCell(
    text: String,
    width: Dp = 100.dp,
    isHeader: Boolean = false,
    color: Color = Color.Unspecified
) {
    Text(
        text = text,
        modifier = Modifier.width(width).padding(4.dp),
        style = if (isHeader) MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.bodySmall,
        color = color,
        maxLines = 1
    )
}

@Composable
fun IncomeExpenseChart(income: List<Double>, expense: List<Double>, labels: List<String>, viewModel: ExpenseViewModel, modifier: Modifier = Modifier) {
    val incColor = MaterialTheme.finColors.income
    val expColor = MaterialTheme.finColors.over
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val textMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = labelColor)
    var selected by remember(labels) { mutableStateOf(labels.lastIndex) }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(incColor, RoundedCornerShape(2.dp)))
            Text(" " + stringResource(R.string.label_income), style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.width(16.dp))
            Box(Modifier.size(10.dp).background(expColor, RoundedCornerShape(2.dp)))
            Text(" " + stringResource(R.string.label_expense), style = MaterialTheme.typography.labelMedium)
        }
        if (selected in labels.indices) {
            Text(
                labels[selected].replace("\n", " ") + ": " + viewModel.formatAmount(income[selected]) + " / " + viewModel.formatAmount(expense[selected]),
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        androidx.compose.foundation.Canvas(
            Modifier.fillMaxWidth().height(200.dp).pointerInput(labels) {
                detectTapGestures { pos ->
                    if (labels.size > 1) selected = ((pos.x / size.width) * (labels.size - 1) + 0.5f).toInt().coerceIn(0, labels.lastIndex)
                }
            }
        ) {
            val bottomPad = 28.dp.toPx()
            val h = size.height - bottomPad
            val maxV = (income + expense).maxOrNull()?.takeIf { it > 0 } ?: 1.0
            val n = labels.size
            fun x(i: Int) = if (n <= 1) size.width / 2 else size.width * i / (n - 1)
            fun y(v: Double) = (h - h * (v / maxV)).toFloat()
            for (k in 0..4) {
                val gy = h * k / 4
                drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
            }
            fun series(values: List<Double>, color: Color) {
                val path = androidx.compose.ui.graphics.Path()
                values.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)) }
                drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx()))
                values.forEachIndexed { i, v -> drawCircle(color, if (i == selected) 5.dp.toPx() else 3.dp.toPx(), Offset(x(i), y(v))) }
            }
            if (selected in 0 until n) drawLine(labelColor.copy(alpha = 0.4f), Offset(x(selected), 0f), Offset(x(selected), h), strokeWidth = 1f)
            series(income, incColor)
            series(expense, expColor)
            val step = maxOf(1, (n + 5) / 6)
            for (i in 0 until n step step) {
                val text = labels[i].substringBefore("\n")
                val m = textMeasurer.measure(text, labelStyle)
                val lx = (x(i) - m.size.width / 2).coerceIn(0f, size.width - m.size.width)
                drawText(m, topLeft = Offset(lx, h + 6.dp.toPx()))
            }
        }
    }
}
