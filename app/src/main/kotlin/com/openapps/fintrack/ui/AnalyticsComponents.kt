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

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.AccountBalance
import com.openapps.fintrack.data.MajorHead
import com.openapps.fintrack.data.MinorHead
import com.openapps.fintrack.data.TransactionWithDetails
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.atan2


data class SankeyNode(
    val id: String,
    val name: String,
    val value: Double,
    val layer: Int, 
    val color: Color
)

data class SankeyLink(
    val sourceId: String,
    val targetId: String,
    val value: Double,
    val color: Color
)

data class SankeyGraph(
    val nodes: List<SankeyNode>,
    val links: List<SankeyLink>,
    val totalInflow: Double,
    val totalOutflow: Double
)

data class AssetSlice(
    val category: String,
    val amount: Double,
    val percentage: Float,
    val color: Color
)

data class AssetAllocationData(
    val totalAssets: Double,
    val totalLiabilities: Double,
    val netAssets: Double,
    val slices: List<AssetSlice>
)

@Composable
fun CashFlowSankeyView(
    viewModel: ExpenseViewModel,
    modifier: Modifier = Modifier,
    isEmbedded: Boolean = false,
    selectedMonth: LocalDate? = null,
    onMonthSelected: ((LocalDate) -> Unit)? = null
) {
    var internalMonth by remember { mutableStateOf(LocalDate.now().withDayOfMonth(1)) }
    val currentSelectedMonth = selectedMonth ?: internalMonth
    val updateMonth: (LocalDate) -> Unit = { newMonth ->
        if (onMonthSelected != null) {
            onMonthSelected(newMonth)
        } else {
            internalMonth = newMonth
        }
    }

    val monthStr = currentSelectedMonth.toString().substring(0, 7)
    val startDate = "$monthStr-01"
    val endDate = currentSelectedMonth.plusMonths(1).minusDays(1).toString()

    val refreshState by viewModel.refreshTrigger.collectAsState()
    val transactions by remember(startDate, endDate, refreshState) {
        viewModel.getFilteredTransactions(startDate, endDate)
    }.collectAsState(initial = emptyList())

    val accountBalances by viewModel.getAccountBalances(endDate).collectAsState(initial = emptyList())
    val majorHeads by viewModel.getAllMajorHeads().collectAsState(initial = emptyList())
    val minorHeads by viewModel.getAllMinorHeads().collectAsState(initial = emptyList())

    var selectedNodeId by remember { mutableStateOf<String?>(null) }

    val graph = remember(transactions, accountBalances, majorHeads, minorHeads, selectedNodeId, refreshState) {
        buildSankeyGraph(transactions, accountBalances, majorHeads, minorHeads, selectedNodeId)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .then(if (!isEmbedded) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(if (isEmbedded) 0.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { updateMonth(currentSelectedMonth.minusMonths(1)) }) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "Previous Month")
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = currentSelectedMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.cashflow_visualizer_title),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { updateMonth(currentSelectedMonth.plusMonths(1)) }) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "Next Month")
                }
            }
        }

        
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MetricCard(
                title = stringResource(R.string.cashflow_total_inflow),
                value = viewModel.formatAmount(graph.totalInflow),
                color = Color(0xFF2E7D32),
                modifier = Modifier.weight(1f)
            )
            MetricCard(
                title = stringResource(R.string.cashflow_total_outflow),
                value = viewModel.formatAmount(graph.totalOutflow),
                color = Color(0xFFD32F2F),
                modifier = Modifier.weight(1f)
            )
            val netSavings = graph.totalInflow - graph.totalOutflow
            val savingsRate = if (graph.totalInflow > 0) ((netSavings / graph.totalInflow) * 100).toInt() else 0
            MetricCard(
                title = stringResource(R.string.cashflow_savings_rate),
                value = "$savingsRate%",
                color = if (savingsRate >= 20) Color(0xFF1976D2) else Color(0xFFF57C00),
                modifier = Modifier.weight(1f)
            )
        }

        if (graph.nodes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.cashflow_no_transactions, currentSelectedMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy"))),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.SwapHoriz, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.cashflow_flow_diagram), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        if (selectedNodeId != null) {
                            TextButton(onClick = { selectedNodeId = null }) {
                                Text(stringResource(R.string.cashflow_reset_filter))
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    SankeyCanvas(
                        graph = graph,
                        selectedNodeId = selectedNodeId,
                        onNodeClick = { nodeId ->
                            selectedNodeId = if (selectedNodeId == nodeId) null else nodeId
                        },
                        viewModel = viewModel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp)
                    )
                }
            }

            
            val selectedNode = graph.nodes.find { it.id == selectedNodeId }
            val matchingTxns = remember(selectedNodeId, transactions) {
                if (selectedNodeId == null) emptyList()
                else filterTransactionsForSankeyNode(selectedNodeId!!, transactions, accountBalances, majorHeads, minorHeads)
            }

            if (selectedNode != null && matchingTxns.isNotEmpty()) {
                TwoLevelDrillDownList(
                    title = "Transactions in ${selectedNode.name}",
                    nodeId = selectedNode.id,
                    transactions = matchingTxns,
                    viewModel = viewModel
                )
            }
        }
    }
}

private fun calculateNodeBounds(
    nodes: List<SankeyNode>,
    width: Float,
    height: Float,
    colWidth: Float,
    colSpacing: Float
): Map<String, Triple<Float, Float, Float>> {
    val nodeBounds = mutableMapOf<String, Triple<Float, Float, Float>>()
    val topPadding = 20f
    val bottomPadding = 20f
    val spacing = 12f

    for (layer in 0..2) {
        val layerNodes = nodes.filter { it.layer == layer }
        if (layerNodes.isEmpty()) continue
        val layerTotal = layerNodes.sumOf { it.value }.coerceAtLeast(1.0)
        val availableHeight = (height - topPadding - bottomPadding - ((layerNodes.size - 1) * spacing)).coerceAtLeast(10f)

        val rawHeights = layerNodes.map { node ->
            ((node.value / layerTotal) * availableHeight).toFloat().coerceAtLeast(18f)
        }
        val sumHeights = rawHeights.sum()
        val scale = if (sumHeights > availableHeight && availableHeight > 0) availableHeight / sumHeights else 1f

        var currentY = topPadding
        layerNodes.forEachIndexed { idx, node ->
            val nodeH = rawHeights[idx] * scale
            val x = layer * (colWidth + colSpacing)
            nodeBounds[node.id] = Triple(x, currentY, nodeH)
            currentY += nodeH + spacing
        }
    }
    return nodeBounds
}

@Composable
private fun MetricCard(
    title: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = color)
            Spacer(Modifier.height(2.dp))
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = color)
        }
    }
}

@Composable
private fun SankeyCanvas(
    graph: SankeyGraph,
    selectedNodeId: String?,
    onNodeClick: (String) -> Unit,
    viewModel: ExpenseViewModel,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val textColor = MaterialTheme.colorScheme.onSurface

    Canvas(
        modifier = modifier.pointerInput(graph, selectedNodeId) {
            detectTapGestures { offset ->
                val canvasWidth = size.width.toFloat()
                val canvasHeight = size.height.toFloat()
                val colWidth = 22.dp.toPx()
                val colSpacing = (canvasWidth - (3 * colWidth)) / 2f
                val nodeBounds = calculateNodeBounds(graph.nodes, canvasWidth, canvasHeight, colWidth, colSpacing)

                graph.nodes.forEach { node ->
                    val bounds = nodeBounds[node.id] ?: return@forEach
                    val (x, topY, nodeH) = bounds
                    if (offset.x >= x - 10f && offset.x <= x + colWidth + 10f &&
                        offset.y >= topY - 10f && offset.y <= topY + nodeH + 10f
                    ) {
                        onNodeClick(node.id)
                    }
                }
            }
        }
    ) {
        val width = size.width
        val height = size.height
        val colWidth = 22.dp.toPx()
        val colSpacing = (width - (3 * colWidth)) / 2f
        val nodeBounds = calculateNodeBounds(graph.nodes, width, height, colWidth, colSpacing)

        graph.links.forEach { link ->
            val srcBounds = nodeBounds[link.sourceId] ?: return@forEach
            val dstBounds = nodeBounds[link.targetId] ?: return@forEach

            val x1 = srcBounds.first + colWidth
            val y1 = srcBounds.second + (srcBounds.third / 2f)
            val x2 = dstBounds.first
            val y2 = dstBounds.second + (dstBounds.third / 2f)

            val isHighlighted = selectedNodeId == null || selectedNodeId == link.sourceId || selectedNodeId == link.targetId
            val alpha = if (isHighlighted) 0.5f else 0.08f

            val linkPath = Path().apply {
                val bandHeight = 12.dp.toPx()
                moveTo(x1, y1 - bandHeight / 2f)
                cubicTo(
                    x1 + colSpacing / 2f, y1 - bandHeight / 2f,
                    x1 + colSpacing / 2f, y2 - bandHeight / 2f,
                    x2, y2 - bandHeight / 2f
                )
                lineTo(x2, y2 + bandHeight / 2f)
                cubicTo(
                    x1 + colSpacing / 2f, y2 + bandHeight / 2f,
                    x1 + colSpacing / 2f, y1 + bandHeight / 2f,
                    x1, y1 + bandHeight / 2f
                )
                close()
            }

            drawPath(
                path = linkPath,
                brush = Brush.horizontalGradient(
                    listOf(link.color.copy(alpha = alpha), link.color.copy(alpha = alpha))
                )
            )
        }

        graph.nodes.forEach { node ->
            val (x, topY, nodeH) = nodeBounds[node.id] ?: return@forEach
            val isSelected = selectedNodeId == node.id

            drawRoundRect(
                color = if (isSelected) node.color else node.color.copy(alpha = 0.85f),
                topLeft = Offset(x, topY),
                size = Size(colWidth, nodeH),
                cornerRadius = CornerRadius(6.dp.toPx())
            )

            if (isSelected) {
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(x - 2f, topY - 2f),
                    size = Size(colWidth + 4f, nodeH + 4f),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                    style = Stroke(2.dp.toPx())
                )
            }

            
            if (node.layer < 2) {
                val labelText = "${node.name} (${viewModel.formatAmount(node.value)})"
                val textLayoutResult = textMeasurer.measure(
                    text = labelText,
                    style = TextStyle(
                        fontSize = 10.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = textColor
                    )
                )

                val labelX = x + colWidth + 6f
                val labelY = topY + (nodeH / 2f) - (textLayoutResult.size.height / 2f)

                drawText(
                    textLayoutResult = textLayoutResult,
                    topLeft = Offset(labelX, labelY)
                )
            }
        }
    }
}

private fun getMajorHeadName(
    accountId: Int?,
    accounts: List<AccountBalance>,
    minorHeads: List<MinorHead>,
    majorHeads: List<MajorHead>
): String? {
    if (accountId == null) return null
    val acc = accounts.find { it.id == accountId } ?: return null
    val minor = minorHeads.find { it.id == acc.minorHeadId } ?: return null
    val major = majorHeads.find { it.id == minor.majorHeadId } ?: return null
    return major.name
}

private fun filterTransactionsForSankeyNode(
    nodeId: String,
    transactions: List<TransactionWithDetails>,
    accounts: List<AccountBalance>,
    majorHeads: List<MajorHead>,
    minorHeads: List<MinorHead>
): List<TransactionWithDetails> {
    return when {
        nodeId == "inc_bf_savings" -> {
            transactions.filter { it.categoryType == "expense" || it.transaction.toAccountId != null || it.categoryType == "transfer" }
        }
        nodeId.startsWith("inc_") -> {
            val catName = nodeId.removePrefix("inc_")
            transactions.filter { it.categoryType == "income" && (it.categoryName ?: "Other Income") == catName }
        }
        nodeId == "alloc_living" -> {
            transactions.filter {
                it.categoryType == "expense" &&
                !it.transaction.isDiscretionary &&
                it.categoryName?.contains("Investment", true) != true &&
                it.categoryName?.contains("Loan", true) != true &&
                it.categoryName?.contains("Credit", true) != true &&
                it.categoryName?.contains("EMI", true) != true
            }
        }
        nodeId == "alloc_discretionary" -> {
            transactions.filter {
                it.categoryType == "expense" && it.transaction.isDiscretionary
            }
        }
        nodeId == "alloc_debt" -> {
            transactions.filter {
                (it.categoryType == "expense" && (
                    it.categoryName?.contains("Loan", true) == true ||
                    it.categoryName?.contains("Credit", true) == true ||
                    it.categoryName?.contains("EMI", true) == true
                )) || (
                    (it.transaction.toAccountId != null || it.categoryType == "transfer") &&
                    getMajorHeadName(it.transaction.toAccountId, accounts, minorHeads, majorHeads)?.contains("Loan", true) == true
                )
            }
        }
        nodeId == "alloc_invest" -> {
            transactions.filter {
                (it.categoryType == "expense" && it.categoryName?.contains("Investment", true) == true) ||
                ((it.transaction.toAccountId != null || it.categoryType == "transfer") && (
                    getMajorHeadName(it.transaction.toAccountId, accounts, minorHeads, majorHeads)?.contains("Investment", true) == true ||
                    getMajorHeadName(it.transaction.accountId, accounts, minorHeads, majorHeads)?.contains("Investment", true) == true
                ))
            }
        }
        nodeId.startsWith("exp_living_") -> {
            val catName = nodeId.removePrefix("exp_living_")
            transactions.filter {
                it.categoryType == "expense" &&
                !it.transaction.isDiscretionary &&
                (it.categoryName ?: "Uncategorized") == catName
            }
        }
        nodeId.startsWith("exp_discretionary_") -> {
            val catName = nodeId.removePrefix("exp_discretionary_")
            transactions.filter {
                it.categoryType == "expense" &&
                it.transaction.isDiscretionary &&
                (it.categoryName ?: "Discretionary") == catName
            }
        }
        nodeId.startsWith("exp_debt_") -> {
            val itemName = nodeId.removePrefix("exp_debt_")
            transactions.filter { t ->
                val isDirectDebt = t.categoryType == "expense" && (
                    t.categoryName?.contains("Loan", true) == true ||
                    t.categoryName?.contains("Credit", true) == true ||
                    t.categoryName?.contains("EMI", true) == true
                ) && (t.categoryName ?: "Debt Expense") == itemName

                val isTransferDebt = (t.transaction.toAccountId != null || t.categoryType == "transfer") &&
                    getMajorHeadName(t.transaction.toAccountId, accounts, minorHeads, majorHeads)?.contains("Loan", true) == true &&
                    (t.toAccountName ?: "Loan Account") == itemName

                isDirectDebt || isTransferDebt
            }
        }
        nodeId.startsWith("exp_invest_") -> {
            val itemName = nodeId.removePrefix("exp_invest_")
            transactions.filter { t ->
                val isDirectInvest = t.categoryType == "expense" &&
                    t.categoryName?.contains("Investment", true) == true &&
                    (t.categoryName ?: "Investment") == itemName

                val fromMajor = getMajorHeadName(t.transaction.accountId, accounts, minorHeads, majorHeads)
                val toMajor = getMajorHeadName(t.transaction.toAccountId, accounts, minorHeads, majorHeads)
                val isToInvest = toMajor?.contains("Investment", ignoreCase = true) == true
                val isFromInvest = fromMajor?.contains("Investment", ignoreCase = true) == true

                val isTransferInvest = (t.transaction.toAccountId != null || t.categoryType == "transfer") &&
                    (isToInvest && !isFromInvest) &&
                    (t.toAccountName ?: "Investment Account") == itemName

                isDirectInvest || isTransferInvest
            }
        }
        nodeId.startsWith("exp_") -> {
            val catName = nodeId.removePrefix("exp_")
            transactions.filter {
                (it.categoryName ?: "Uncategorized") == catName ||
                (it.toAccountName ?: "") == catName ||
                (it.accountName) == catName
            }
        }
        else -> emptyList()
    }
}

private fun buildSankeyGraph(
    transactions: List<TransactionWithDetails>,
    accounts: List<AccountBalance>,
    majorHeads: List<MajorHead>,
    minorHeads: List<MinorHead>,
    selectedNodeId: String? = null
): SankeyGraph {
    val incomeTxns = transactions.filter { it.categoryType == "income" }
    val expenseTxns = transactions.filter { it.categoryType == "expense" }

    val totalInflow = incomeTxns.sumOf { it.transaction.amount }

    
    var debtRepaymentTransfers = 0.0
    transactions.filter { it.transaction.toAccountId != null || it.categoryType == "transfer" }.forEach { t ->
        val toMajor = getMajorHeadName(t.transaction.toAccountId, accounts, minorHeads, majorHeads)
        if (toMajor?.contains("Loan", ignoreCase = true) == true) {
            debtRepaymentTransfers += t.transaction.amount
        }
    }

    val directDebtExpenses = expenseTxns.filter {
        it.categoryName?.contains("Loan", true) == true ||
        it.categoryName?.contains("Credit", true) == true ||
        it.categoryName?.contains("EMI", true) == true
    }.sumOf { it.transaction.amount }

    val totalDebtAmt = debtRepaymentTransfers + directDebtExpenses

    
    val totalExpenseAmount = expenseTxns.sumOf { it.transaction.amount }
    val totalOutflow = totalExpenseAmount + debtRepaymentTransfers

    if (totalInflow == 0.0 && totalOutflow == 0.0) {
        return SankeyGraph(emptyList(), emptyList(), 0.0, 0.0)
    }

    val nodes = mutableListOf<SankeyNode>()
    val links = mutableListOf<SankeyLink>()

    
    val incomeByCat = incomeTxns.groupBy { it.categoryName ?: "Other Income" }
        .mapValues { it.value.sumOf { t -> t.transaction.amount } }

    if (totalInflow == 0.0 && totalOutflow > 0.0) {
        nodes.add(SankeyNode("inc_bf_savings", "b/f savings", totalOutflow, 0, Color(0xFF0288D1)))
    } else {
        incomeByCat.forEach { (cat, amt) ->
            val nodeId = "inc_$cat"
            nodes.add(SankeyNode(nodeId, cat, amt, 0, Color(0xFF2E7D32)))
        }
    }

    
    var netInvestmentTransfers = 0.0
    transactions.filter { it.transaction.toAccountId != null || it.categoryType == "transfer" }.forEach { t ->
        val fromMajor = getMajorHeadName(t.transaction.accountId, accounts, minorHeads, majorHeads)
        val toMajor = getMajorHeadName(t.transaction.toAccountId, accounts, minorHeads, majorHeads)

        val isToInvest = toMajor?.contains("Investment", ignoreCase = true) == true
        val isFromInvest = fromMajor?.contains("Investment", ignoreCase = true) == true

        if (isToInvest && !isFromInvest) {
            netInvestmentTransfers += t.transaction.amount
        } else if (isFromInvest && !isToInvest) {
            netInvestmentTransfers -= t.transaction.amount
        }
    }

    val directInvestExpenses = expenseTxns.filter {
        it.categoryName?.contains("Investment", true) == true
    }.sumOf { it.transaction.amount }

    val totalInvestmentAmt = (netInvestmentTransfers + directInvestExpenses).coerceAtLeast(0.0)

    
    val remainingExpenseTxns = expenseTxns.filter {
        it.categoryName?.contains("Investment", true) != true &&
        it.categoryName?.contains("Loan", true) != true &&
        it.categoryName?.contains("Credit", true) != true &&
        it.categoryName?.contains("EMI", true) != true
    }

    val discretionaryTxns = remainingExpenseTxns.filter { it.transaction.isDiscretionary }
    val discretionaryAmt = discretionaryTxns.sumOf { it.transaction.amount }
    val livingNeedsAmt = (remainingExpenseTxns.sumOf { it.transaction.amount } - discretionaryAmt).coerceAtLeast(0.0)

    
    nodes.add(SankeyNode("alloc_living", "Living Exp", livingNeedsAmt, 1, Color(0xFF1976D2)))
    if (discretionaryAmt > 0) {
        nodes.add(SankeyNode("alloc_discretionary", "Discr. Exp", discretionaryAmt, 1, Color(0xFFFF8F00)))
    }
    nodes.add(SankeyNode("alloc_debt", "Debt Repmt", totalDebtAmt, 1, Color(0xFFD32F2F)))
    nodes.add(SankeyNode("alloc_invest", "Savings", totalInvestmentAmt, 1, Color(0xFF388E3C)))

    
    if (totalInflow == 0.0 && totalOutflow > 0.0) {
        val bfId = "inc_bf_savings"
        if (livingNeedsAmt > 0) links.add(SankeyLink(bfId, "alloc_living", livingNeedsAmt, Color(0xFF1976D2)))
        if (discretionaryAmt > 0) links.add(SankeyLink(bfId, "alloc_discretionary", discretionaryAmt, Color(0xFFFF8F00)))
        if (totalDebtAmt > 0) links.add(SankeyLink(bfId, "alloc_debt", totalDebtAmt, Color(0xFFD32F2F)))
        if (totalInvestmentAmt > 0) links.add(SankeyLink(bfId, "alloc_invest", totalInvestmentAmt, Color(0xFF388E3C)))
    } else {
        val baseInflow = totalInflow.coerceAtLeast(1.0)
        incomeByCat.forEach { (cat, incAmt) ->
            val srcId = "inc_$cat"
            val ratio = incAmt / baseInflow
            if (livingNeedsAmt > 0) links.add(SankeyLink(srcId, "alloc_living", livingNeedsAmt * ratio, Color(0xFF1976D2)))
            if (discretionaryAmt > 0) links.add(SankeyLink(srcId, "alloc_discretionary", discretionaryAmt * ratio, Color(0xFFFF8F00)))
            if (totalDebtAmt > 0) links.add(SankeyLink(srcId, "alloc_debt", totalDebtAmt * ratio, Color(0xFFD32F2F)))
            if (totalInvestmentAmt > 0) links.add(SankeyLink(srcId, "alloc_invest", totalInvestmentAmt * ratio, Color(0xFF388E3C)))
        }
    }

    
    val activeHubId = when {
        selectedNodeId == "alloc_discretionary" || selectedNodeId?.startsWith("exp_discretionary_") == true -> {
            if (discretionaryAmt > 0) "alloc_discretionary" else "alloc_living"
        }
        selectedNodeId == "alloc_debt" || selectedNodeId?.startsWith("exp_debt_") == true -> {
            if (totalDebtAmt > 0) "alloc_debt" else "alloc_living"
        }
        selectedNodeId == "alloc_invest" || selectedNodeId?.startsWith("exp_invest_") == true -> {
            if (totalInvestmentAmt > 0) "alloc_invest" else "alloc_living"
        }
        selectedNodeId == "alloc_living" || selectedNodeId?.startsWith("exp_living_") == true -> {
            "alloc_living"
        }
        else -> {
            when {
                livingNeedsAmt > 0 -> "alloc_living"
                discretionaryAmt > 0 -> "alloc_discretionary"
                totalDebtAmt > 0 -> "alloc_debt"
                totalInvestmentAmt > 0 -> "alloc_invest"
                else -> "alloc_living"
            }
        }
    }

    val breakdownItems: List<Pair<String, Double>> = when (activeHubId) {
        "alloc_discretionary" -> {
            discretionaryTxns.groupBy { it.categoryName ?: "Discretionary" }
                .mapValues { it.value.sumOf { t -> t.transaction.amount } }
                .toList().sortedByDescending { it.second }.take(6)
        }
        "alloc_debt" -> {
            val debtItems = mutableMapOf<String, Double>()
            expenseTxns.filter {
                it.categoryName?.contains("Loan", true) == true ||
                it.categoryName?.contains("Credit", true) == true ||
                it.categoryName?.contains("EMI", true) == true
            }.forEach { t ->
                val name = t.categoryName ?: "Debt Expense"
                debtItems[name] = (debtItems[name] ?: 0.0) + t.transaction.amount
            }
            transactions.filter { it.transaction.toAccountId != null || it.categoryType == "transfer" }.forEach { t ->
                val toMajor = getMajorHeadName(t.transaction.toAccountId, accounts, minorHeads, majorHeads)
                if (toMajor?.contains("Loan", ignoreCase = true) == true) {
                    val name = t.toAccountName ?: "Loan Account"
                    debtItems[name] = (debtItems[name] ?: 0.0) + t.transaction.amount
                }
            }
            debtItems.toList().sortedByDescending { it.second }.take(6)
        }
        "alloc_invest" -> {
            val investItems = mutableMapOf<String, Double>()
            expenseTxns.filter {
                it.categoryName?.contains("Investment", true) == true
            }.forEach { t ->
                val name = t.categoryName ?: "Investment"
                investItems[name] = (investItems[name] ?: 0.0) + t.transaction.amount
            }
            transactions.filter { it.transaction.toAccountId != null || it.categoryType == "transfer" }.forEach { t ->
                val fromMajor = getMajorHeadName(t.transaction.accountId, accounts, minorHeads, majorHeads)
                val toMajor = getMajorHeadName(t.transaction.toAccountId, accounts, minorHeads, majorHeads)
                val isToInvest = toMajor?.contains("Investment", ignoreCase = true) == true
                val isFromInvest = fromMajor?.contains("Investment", ignoreCase = true) == true
                if (isToInvest && !isFromInvest) {
                    val name = t.toAccountName ?: "Investment Account"
                    investItems[name] = (investItems[name] ?: 0.0) + t.transaction.amount
                }
            }
            investItems.toList().sortedByDescending { it.second }.take(6)
        }
        else -> {
            remainingExpenseTxns.filter { !it.transaction.isDiscretionary }
                .groupBy { it.categoryName ?: "Uncategorized" }
                .mapValues { it.value.sumOf { t -> t.transaction.amount } }
                .toList().sortedByDescending { it.second }.take(6)
        }
    }

    val categoryColors = listOf(
        Color(0xFF8E24AA), Color(0xFFD81B60), Color(0xFF00897B),
        Color(0xFFF4511E), Color(0xFF3949AB), Color(0xFF5D4037)
    )

    val hubPrefix = when (activeHubId) {
        "alloc_discretionary" -> "exp_discretionary_"
        "alloc_debt" -> "exp_debt_"
        "alloc_invest" -> "exp_invest_"
        else -> "exp_living_"
    }

    breakdownItems.forEachIndexed { idx, (itemLabel, amt) ->
        val dstId = "$hubPrefix$itemLabel"
        val color = categoryColors[idx % categoryColors.size]
        nodes.add(SankeyNode(dstId, itemLabel, amt, 2, color))
        links.add(SankeyLink(activeHubId, dstId, amt, color))
    }

    return SankeyGraph(nodes, links, totalInflow, totalOutflow)
}

@Composable
fun AssetAllocationView(
    viewModel: ExpenseViewModel,
    modifier: Modifier = Modifier,
    isEmbedded: Boolean = false,
    selectedMonth: LocalDate? = null
) {
    val today = remember { LocalDate.now().toString() }
    val refreshState by viewModel.refreshTrigger.collectAsState()

    val asOfDate = remember(selectedMonth) {
        selectedMonth?.plusMonths(1)?.minusDays(1)?.toString() ?: today
    }

    val accountBalances by viewModel.getAccountBalances(asOfDate).collectAsState(initial = emptyList())
    val majorHeads by viewModel.getAllMajorHeads().collectAsState(initial = emptyList())
    val minorHeads by viewModel.getAllMinorHeads().collectAsState(initial = emptyList())

    val allocationData = remember(accountBalances, majorHeads, minorHeads, refreshState) {
        buildAssetAllocationData(accountBalances, majorHeads, minorHeads)
    }

    var selectedSliceIndex by remember { mutableStateOf<Int?>(null) }

    val startDateForTxns = remember(asOfDate) {
        try {
            LocalDate.parse(asOfDate).minusMonths(6).toString()
        } catch (e: Exception) {
            LocalDate.now().minusMonths(6).toString()
        }
    }
    val recentTxns by viewModel.getFilteredTransactions(
        startDateForTxns,
        asOfDate
    ).collectAsState(initial = emptyList())

    Column(
        modifier = modifier
            .fillMaxSize()
            .then(if (!isEmbedded) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(if (isEmbedded) 0.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    val labelText = if (selectedMonth != null) {
                        "Total Net Worth (${selectedMonth.format(DateTimeFormatter.ofPattern("MMM yyyy"))})"
                    } else {
                        stringResource(R.string.allocation_total_net_worth)
                    }
                    Text(labelText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = viewModel.formatAmount(allocationData.netAssets),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.allocation_assets_prefix, viewModel.formatAmount(allocationData.totalAssets)), style = MaterialTheme.typography.bodySmall, color = Color(0xFF2E7D32))
                    Text(stringResource(R.string.allocation_debts_prefix, viewModel.formatAmount(allocationData.totalLiabilities)), style = MaterialTheme.typography.bodySmall, color = Color(0xFFD32F2F))
                }
            }
        }

        if (allocationData.slices.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.allocation_no_data),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.PieChart, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.allocation_asset_distribution), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        if (selectedMonth != null) {
                            Text(
                                text = "As of ${selectedMonth.format(DateTimeFormatter.ofPattern("MMM yyyy"))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(220.dp)
                    ) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(allocationData, selectedSliceIndex) {
                                    detectTapGestures { offset ->
                                        val center = Offset(size.width / 2f, size.height / 2f)
                                        val touchVector = offset - center
                                        val distance = touchVector.getDistance()
                                        val outerRadius = size.width / 2f
                                        val innerRadius = outerRadius * 0.55f

                                        if (distance in innerRadius..outerRadius) {
                                            var angle = Math.toDegrees(atan2(touchVector.y.toDouble(), touchVector.x.toDouble())).toFloat()
                                            if (angle < 0) angle += 360f

                                            var currentAngle = -90f
                                            allocationData.slices.forEachIndexed { index, slice ->
                                                val sweep = (slice.percentage / 100f) * 360f
                                                val start = (currentAngle + 360f) % 360f
                                                val end = (start + sweep) % 360f

                                                if (start < end && angle in start..end) selectedSliceIndex = index
                                                else if (start > end && (angle >= start || angle <= end)) selectedSliceIndex = index

                                                currentAngle += sweep
                                            }
                                        }
                                    }
                                }
                        ) {
                            var startAngle = -90f
                            val strokeWidth = 32.dp.toPx()

                            allocationData.slices.forEachIndexed { index, slice ->
                                val sweepAngle = (slice.percentage / 100f) * 360f
                                val isSelected = selectedSliceIndex == index
                                val extraWidth = if (isSelected) 10.dp.toPx() else 0f

                                drawArc(
                                    color = slice.color,
                                    startAngle = startAngle,
                                    sweepAngle = (sweepAngle - 2f).coerceAtLeast(1f),
                                    useCenter = false,
                                    style = Stroke(width = strokeWidth + extraWidth, cap = StrokeCap.Round),
                                    topLeft = Offset(strokeWidth / 2f - extraWidth / 2f, strokeWidth / 2f - extraWidth / 2f),
                                    size = Size(size.width - strokeWidth + extraWidth, size.height - strokeWidth + extraWidth)
                                )
                                startAngle += sweepAngle
                            }
                        }

                        
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val activeSlice = selectedSliceIndex?.let { allocationData.slices.getOrNull(it) }
                            if (activeSlice != null) {
                                Text(activeSlice.category, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${activeSlice.percentage.toInt()}%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text(viewModel.formatAmount(activeSlice.amount), style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text("Net Assets", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(viewModel.formatAmount(allocationData.netAssets), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        allocationData.slices.forEachIndexed { index, slice ->
                            val isSelected = selectedSliceIndex == index
                            Surface(
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else Color.Transparent,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { selectedSliceIndex = if (selectedSliceIndex == index) null else index }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .background(slice.color, CircleShape)
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = slice.category,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                    Text(
                                        text = "${viewModel.formatAmount(slice.amount)} (${slice.percentage.toInt()}%)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            }

            
            val activeSlice = selectedSliceIndex?.let { allocationData.slices.getOrNull(it) }
            val matchingSliceTxns = remember(selectedSliceIndex, recentTxns) {
                if (activeSlice == null) emptyList()
                else filterTransactionsForAssetSlice(activeSlice.category, recentTxns, accountBalances, majorHeads, minorHeads)
            }

            if (activeSlice != null && matchingSliceTxns.isNotEmpty()) {
                TwoLevelDrillDownList(
                    title = "Recent Transactions in ${activeSlice.category}",
                    nodeId = activeSlice.category,
                    transactions = matchingSliceTxns,
                    viewModel = viewModel
                )
            }
        }
    }
}


@Composable
fun TwoLevelDrillDownList(
    title: String,
    nodeId: String,
    transactions: List<TransactionWithDetails>,
    viewModel: ExpenseViewModel,
    modifier: Modifier = Modifier
) {
    if (transactions.isEmpty()) return

    var selectedSubGroup by remember(nodeId) { mutableStateOf<String?>(null) }

    
    val isAccountGrouping = nodeId == "alloc_invest" || nodeId == "alloc_debt"

    val groupedMap = remember(nodeId, transactions) {
        if (isAccountGrouping) {
            transactions.groupBy { it.toAccountName ?: it.accountName }
        } else {
            transactions.groupBy { it.categoryName ?: "Uncategorized" }
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (selectedSubGroup == null) {
                
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${groupedMap.size} ${if (isAccountGrouping) "accounts" else "categories"} (${transactions.size} entries)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    groupedMap.forEach { (groupName, groupTxns) ->
                        val groupTotal = groupTxns.sumOf { it.transaction.amount }
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedSubGroup = groupName }
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(12.dp)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = groupName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "${groupTxns.size} entries",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = viewModel.formatAmount(groupTotal),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        Icons.Default.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                
                val level2Txns = groupedMap[selectedSubGroup] ?: emptyList()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { selectedSubGroup = null }
                            .padding(end = 8.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Breakdown",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Back",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Text(
                        text = "${level2Txns.size} entries",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(6.dp))

                Text(
                    text = selectedSubGroup!!,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Spacer(Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    level2Txns.forEach { txn ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    viewModel.selectedTransactionDetail = txn
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(12.dp)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = txn.categoryName ?: txn.accountName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${txn.transaction.date} • ${txn.accountName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                val isIncome = txn.categoryType == "income"
                                Text(
                                    text = (if (isIncome) "+" else "-") + viewModel.formatAmount(txn.transaction.amount),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isIncome) Color(0xFF2E7D32) else Color(0xFFD32F2F)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun filterTransactionsForAssetSlice(
    category: String,
    transactions: List<TransactionWithDetails>,
    accounts: List<AccountBalance>,
    majorHeads: List<MajorHead>,
    minorHeads: List<MinorHead>
): List<TransactionWithDetails> {
    val targetAccountIds = accounts.filter { acc ->
        val minor = minorHeads.find { it.id == acc.minorHeadId }
        val major = majorHeads.find { it.id == minor?.majorHeadId }
        val name = major?.name ?: ""

        when (category) {
            "Cash & Bank" -> name.contains("Bank", true) || name.contains("Cash", true)
            "Fixed Income" -> name.contains("Fixed", true) || name.contains("Deposit", true)
            "Equity & Investments" -> name.contains("Investment", true) || name.contains("Stock", true)
            "Receivables (On Account)" -> name.contains("On Account", true)
            "Real Estate & Other" -> name.contains("Property", true) || name.contains("Gold", true)
            else -> false
        }
    }.map { it.id }.toSet()

    return transactions.filter { it.transaction.accountId in targetAccountIds || (it.transaction.toAccountId != null && it.transaction.toAccountId in targetAccountIds) }
}

private fun buildAssetAllocationData(
    accounts: List<AccountBalance>,
    majorHeads: List<MajorHead>,
    minorHeads: List<MinorHead>
): AssetAllocationData {
    var cashBank = 0.0
    var fixedIncome = 0.0
    var equityInvest = 0.0
    var receivables = 0.0
    var realEstateOther = 0.0
    var debtLiabilities = 0.0

    accounts.forEach { acc ->
        val minor = minorHeads.find { it.id == acc.minorHeadId }
        val major = majorHeads.find { it.id == minor?.majorHeadId }
        val bal = acc.balance.toDouble() / 100.0

        when {
            major?.name?.contains("On Account", true) == true -> receivables += bal
            major?.name?.contains("Bank", true) == true || major?.name?.contains("Cash", true) == true -> cashBank += bal
            major?.name?.contains("Fixed", true) == true || major?.name?.contains("Deposit", true) == true -> fixedIncome += bal
            major?.name?.contains("Investment", true) == true || major?.name?.contains("Stock", true) == true -> equityInvest += bal
            major?.name?.contains("Property", true) == true || major?.name?.contains("Gold", true) == true -> realEstateOther += bal
            major?.name?.contains("Credit", true) == true || major?.name?.contains("Loan", true) == true -> debtLiabilities += abs(bal)
            else -> cashBank += bal
        }
    }

    val totalAssets = (cashBank + fixedIncome + equityInvest + receivables + realEstateOther).coerceAtLeast(0.0)
    if (totalAssets == 0.0) {
        return AssetAllocationData(0.0, debtLiabilities, -debtLiabilities, emptyList())
    }

    val slices = listOf(
        AssetSlice("Cash & Bank", cashBank, ((cashBank / totalAssets) * 100).toFloat(), Color(0xFF1976D2)),
        AssetSlice("Equity & Investments", equityInvest, ((equityInvest / totalAssets) * 100).toFloat(), Color(0xFF388E3C)),
        AssetSlice("Fixed Income", fixedIncome, ((fixedIncome / totalAssets) * 100).toFloat(), Color(0xFFF57C00)),
        AssetSlice("Receivables (On Account)", receivables, ((receivables / totalAssets) * 100).toFloat(), Color(0xFF00897B)),
        AssetSlice("Real Estate & Other", realEstateOther, ((realEstateOther / totalAssets) * 100).toFloat(), Color(0xFF7B1FA2))
    ).filter { it.amount > 0 }

    return AssetAllocationData(
        totalAssets = totalAssets,
        totalLiabilities = debtLiabilities,
        netAssets = totalAssets - debtLiabilities,
        slices = slices
    )
}
