/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.TransactionWithDetails
import com.openapps.fintrack.domain.performance.*
import com.openapps.fintrack.ui.theme.finColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val dayFmt = DateTimeFormatter.ofPattern("d MMM")

@Composable
private fun periodLabel(p: ComparePeriod, freq: CompareFrequency, today: LocalDate): String {
    val base = when {
        freq == CompareFrequency.MONTHLY -> p.start.format(DateTimeFormatter.ofPattern("MMM yyyy"))
        freq == CompareFrequency.CUSTOM -> p.start.format(DateTimeFormatter.ofPattern("d MMM yy")) + " – " + p.end.format(DateTimeFormatter.ofPattern("d MMM yy"))
        else -> p.start.format(DateTimeFormatter.ofPattern("MMM yy")) + " – " + p.end.format(DateTimeFormatter.ofPattern("MMM yy"))
    }
    return if (p.end.isAfter(today) && !p.start.isAfter(today)) base + " " + stringResource(R.string.cmp_so_far) else base
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryCompareScreen(
    viewModel: ExpenseViewModel,
    categoryId: Int,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit,
    typeFilter: String? = null
) {
    val today = remember { LocalDate.now() }
    FiscalYear.startMonth = viewModel.prefs.getInt("fiscal_year_start_month", 1).coerceIn(1, 12)
    val txns by viewModel.allTransactions.collectAsState(initial = emptyList())
    val categories by viewModel.getEnabledCategories().collectAsState(initial = emptyList())
    val byType = typeFilter != null
    val category = if (byType) null else categories.find { it.id == categoryId }
    val isIncome = if (byType) typeFilter.equals("income", true) else category?.type.equals("income", true)
    val title = when {
        !byType -> category?.name ?: ""
        isIncome -> stringResource(R.string.cmp_all_income)
        else -> stringResource(R.string.cmp_all_expenses)
    }

    val handoff = remember { CompareHandoff.take(categoryId) }
    var freq by rememberSaveable { mutableStateOf(handoff?.freq ?: runCatching { CompareFrequency.valueOf(viewModel.prefs.getString("cmp_freq", null) ?: "") }.getOrDefault(CompareFrequency.MONTHLY)) }
    val options = remember(freq, today) {
        CategoryComparison.periods(freq, today, when (freq) { CompareFrequency.MONTHLY -> 24; CompareFrequency.QUARTERLY -> 12; CompareFrequency.HALF_YEARLY -> 8; else -> 5 })
    }
    var periodB by remember(freq) { mutableStateOf(handoff?.takeIf { it.freq == freq }?.b ?: options.getOrNull(0) ?: ComparePeriod(today.minusDays(29), today)) }
    var periodA by remember(freq) { mutableStateOf(handoff?.takeIf { it.freq == freq }?.a ?: options.getOrNull(1) ?: ComparePeriod(today.minusDays(59), today.minusDays(30))) }

    val categoryName = remember(categories) { categories.associate { it.id to it.name } }
    val byId = remember(txns, categoryId, typeFilter) {
        txns.filter {
            val x = it.transaction
            x.toAccountId == null && !x.reconciliationStatus.equals("VOID", true) &&
                (if (byType) it.categoryType.equals(typeFilter, true) && x.categoryId != null else x.categoryId == categoryId)
        }.withIndex().associate { (i, t) -> i.toLong() to t }
    }
    val entries = remember(byId, categoryName) {
        byId.mapNotNull { (id, t) ->
            val d = try { LocalDate.parse(t.transaction.date.take(10)) } catch (e: Exception) { return@mapNotNull null }
            CmpEntry(
                id, d, t.transaction.amount, t.transaction.note ?: "", t.transaction.merchantName, t.accountName,
                group = if (byType) (t.categoryName ?: categoryName[t.transaction.categoryId] ?: "") else null
            )
        }
    }
    val categoryOfGroup: (DriverGroup) -> Int? = { g -> (g.b + g.a).firstOrNull()?.let { byId[it.id]?.transaction?.categoryId } }
    val result = remember(entries, periodA, periodB) { CategoryComparison.compare(entries, periodA, periodB) }
    val kindById = remember(result) { result.drivers.flatMap { g -> (g.a + g.b).map { it.id to g.kind } }.toMap() }

    if (viewModel.selectedTransactionDetail != null) {
        BackHandler { viewModel.selectedTransactionDetail = null }
        AddTransactionScreen(viewModel = viewModel, onBack = { viewModel.selectedTransactionDetail = null }, onNavigate = onNavigate, readOnly = true)
        return
    }
    val openEntry: (Long) -> Unit = { id -> byId[id]?.let { viewModel.selectedTransactionDetail = it } }

    val labelA = periodLabel(periodA, freq, today)
    val labelB = periodLabel(periodB, freq, today)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1)
                        Text(stringResource(R.string.cmp_title), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.btn_back)) } }
            )
        }
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.cmp_frequency), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            var open by remember { mutableStateOf(false) }
                            Box {
                                TextButton(onClick = { open = true }) {
                                    Text(stringResource(freqLabel(freq))); Icon(Icons.Default.ArrowDropDown, null)
                                }
                                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                    CompareFrequency.entries.forEach { f ->
                                        DropdownMenuItem(text = { Text(stringResource(freqLabel(f))) }, onClick = {
                                            freq = f; open = false
                                            viewModel.prefs.edit().putString("cmp_freq", f.name).apply()
                                        })
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PeriodPickerField(stringResource(R.string.cmp_period_1), labelA, periodA, freq, options, today, { periodA = it }, Modifier.weight(1f))
                            IconButton(onClick = { val t = periodA; periodA = periodB; periodB = t }) {
                                Icon(Icons.Default.SwapHoriz, stringResource(R.string.cmp_swap))
                            }
                            PeriodPickerField(stringResource(R.string.cmp_period_2), labelB, periodB, freq, options, today, { periodB = it }, Modifier.weight(1f))
                        }
                    }
                }
            }

            item { CompareSummaryCard(result, title, isIncome, labelA, labelB, viewModel) }

            if (result.days.isNotEmpty()) item { CumulativeChart(result, labelA, labelB) }

            if (result.drivers.isNotEmpty()) {
                item {
                    SectionHeader(stringResource(R.string.cmp_drivers_title))
                    Text(stringResource(if (byType) R.string.cmp_drivers_sub_type else R.string.cmp_drivers_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(result.drivers.take(if (byType) 40 else 15), key = { "drv_" + it.key }) { g ->
                    DriverRow(
                        g, g in result.mainDrivers, result.change, isIncome, viewModel, openEntry,
                        onDrill = if (!byType) null else categoryOfGroup(g)?.let { id ->
                            {
                                CompareHandoff.put(id, freq, periodA, periodB)
                                onNavigate("category_compare/$id")
                            }
                        }
                    )
                }
            }

            if (result.days.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.cmp_daywise_title)) }
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                        Text(stringResource(R.string.cmp_day), Modifier.width(44.dp), style = MaterialTheme.typography.labelSmall)
                        Text(labelA, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End, maxLines = 1)
                        Text(labelB, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End, maxLines = 1)
                        Text(stringResource(R.string.perf_change), Modifier.width(84.dp), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End)
                    }
                    HorizontalDivider()
                }
                val highlight = result.highlightIds
                val bigDays = result.biggestDays.map { it.dayNo }.toSet()
                items(result.days, key = { "day_" + it.dayNo }) { row ->
                    DayCompareRow(row, (row.a + row.b).any { it.id in highlight }, row.dayNo in bigDays, isIncome, kindById, viewModel, openEntry, showGroup = byType)
                }
            }
            item { Spacer(Modifier.height(48.dp)) }
        }
    }
}

private fun freqLabel(f: CompareFrequency): Int = when (f) {
    CompareFrequency.MONTHLY -> R.string.label_monthly
    CompareFrequency.QUARTERLY -> R.string.label_quarterly
    CompareFrequency.HALF_YEARLY -> R.string.label_half_yearly
    CompareFrequency.YEARLY -> R.string.label_yearly
    CompareFrequency.CUSTOM -> R.string.label_custom
}

@Composable
private fun PeriodPickerField(
    title: String, label: String, current: ComparePeriod, freq: CompareFrequency, options: List<ComparePeriod>, today: LocalDate,
    onPick: (ComparePeriod) -> Unit, modifier: Modifier
) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (freq == CompareFrequency.CUSTOM) {
            val pickEnd = { start: LocalDate ->
                FinDatePickerDialog(context, { _, y, m, d ->
                    val end = LocalDate.of(y, m + 1, d)
                    onPick(if (end.isBefore(start)) ComparePeriod(end, start) else ComparePeriod(start, end))
                }, current.end.year, current.end.monthValue - 1, current.end.dayOfMonth).show()
            }
            OutlinedButton(onClick = {
                FinDatePickerDialog(context, { _, y, m, d -> pickEnd(LocalDate.of(y, m + 1, d)) },
                    current.start.year, current.start.monthValue - 1, current.start.dayOfMonth).show()
            }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 2) }
        } else {
            Box {
                OutlinedButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    options.forEach { p ->
                        DropdownMenuItem(text = { Text(periodLabel(p, freq, today)) }, onClick = { onPick(p); open = false },
                            trailingIcon = { if (p == current) Icon(Icons.Default.Check, null) })
                    }
                }
            }
        }
    }
}

@Composable
private fun kindLabel(k: ChangeKind): String = stringResource(
    when (k) {
        ChangeKind.NEW -> R.string.cmp_kind_new
        ChangeKind.GONE -> R.string.cmp_kind_gone
        ChangeKind.HIGHER -> R.string.cmp_kind_higher
        ChangeKind.LOWER -> R.string.cmp_kind_lower
        ChangeKind.SAME -> R.string.cmp_kind_same
    }
)

@Composable
private fun changeColor(change: Double, isIncome: Boolean): Color = when {
    abs(change) < 0.005 -> MaterialTheme.colorScheme.onSurfaceVariant
    (change > 0) == isIncome -> MaterialTheme.finColors.onTrack
    else -> MaterialTheme.finColors.over
}

private fun signed(viewModel: ExpenseViewModel, v: Double) = (if (v > 0) "+" else if (v < 0) "−" else "") + viewModel.formatAmount(abs(v))

@Composable
private fun CompareSummaryCard(r: CategoryComparisonResult, name: String, isIncome: Boolean, labelA: String, labelB: String, viewModel: ExpenseViewModel) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp)) {
            Row {
                Column(Modifier.weight(1f)) {
                    Text(labelA, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    AmountText(viewModel.formatAmount(r.totalA), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.cmp_entries_avg, r.countA, viewModel.formatAmount(r.avgA)), style = MaterialTheme.typography.labelSmall)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text(labelB, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    AmountText(viewModel.formatAmount(r.totalB), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                    Text(stringResource(R.string.cmp_entries_avg, r.countB, viewModel.formatAmount(r.avgB)), style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                signed(viewModel, r.change) + (r.changePct?.let { " (" + (if (it > 0) "+" else "") + String.format(Locale.getDefault(), "%.0f%%", it) + ")" } ?: ""),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = changeColor(r.change, isIncome)
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            explanation(r, name, labelA, labelB, viewModel).forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
    }
}

@Composable
private fun explanation(r: CategoryComparisonResult, name: String, labelA: String, labelB: String, viewModel: ExpenseViewModel): List<String> {
    val out = ArrayList<String>()
    if (abs(r.change) < 0.005) {
        out.add(stringResource(R.string.cmp_head_same, name))
        return out
    }
    val pct = r.changePct?.let { String.format(Locale.getDefault(), "%.0f%%", abs(it)) } ?: "—"
    out.add(stringResource(if (r.change > 0) R.string.cmp_head_up else R.string.cmp_head_down, name, viewModel.formatAmount(abs(r.change)), labelB, labelA, pct))
    if (r.mainDrivers.isNotEmpty()) {
        val noNote = stringResource(R.string.cmp_no_note)
        val parts = r.mainDrivers.map { g ->
            val label = g.label.ifBlank { noNote }
            when (g.kind) {
                ChangeKind.NEW -> stringResource(R.string.cmp_part_new, label, viewModel.formatAmount(g.totalB), datesOf(g.b))
                ChangeKind.GONE -> stringResource(R.string.cmp_part_gone, label, viewModel.formatAmount(g.totalA), datesOf(g.a))
                ChangeKind.HIGHER -> stringResource(R.string.cmp_part_higher, label, viewModel.formatAmount(g.totalA), viewModel.formatAmount(g.totalB), g.a.size, g.b.size)
                ChangeKind.LOWER -> stringResource(R.string.cmp_part_lower, label, viewModel.formatAmount(g.totalA), viewModel.formatAmount(g.totalB), g.a.size, g.b.size)
                ChangeKind.SAME -> label
            }
        }
        out.add(stringResource(R.string.cmp_drivers_sentence, String.format(Locale.getDefault(), "%.0f%%", r.explainedShare * 100), parts.joinToString("; ")))
    }
    if (r.countA > 0 && r.countB > 0) {
        val countPart = abs(r.countEffect); val sizePart = abs(r.sizeEffect)
        out.add(
            stringResource(
                if (countPart >= sizePart) R.string.cmp_mostly_count else R.string.cmp_mostly_size,
                r.countB, r.countA, viewModel.formatAmount(r.avgB), viewModel.formatAmount(r.avgA)
            )
        )
    }
    if (r.biggestDays.isNotEmpty()) {
        val gapFmt = stringResource(R.string.cmp_day_gap)
        val days = r.biggestDays.joinToString(", ") { d ->
            val date = (d.dateB ?: d.dateA)?.format(dayFmt) ?: d.dayNo.toString()
            String.format(gapFmt, date, signed(viewModel, d.change))
        }
        out.add(stringResource(R.string.cmp_biggest_days, days))
    }
    return out
}

@Composable
private fun CumulativeChart(r: CategoryComparisonResult, labelA: String, labelB: String) {
    val colorA = MaterialTheme.colorScheme.outline
    val colorB = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val len = maxOf(r.periodA.days, r.periodB.days)
    val cumA = DoubleArray(len); val cumB = DoubleArray(len)
    run {
        val byDay = r.days.associateBy { it.dayNo }
        var a = 0.0; var b = 0.0
        for (i in 0 until len) {
            byDay[i + 1]?.let { a += it.totalA; b += it.totalB }
            cumA[i] = a; cumB[i] = b
        }
    }
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.cmp_running_total), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                Box(Modifier.size(10.dp).background(colorA, RoundedCornerShape(2.dp))); Text(" $labelA", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.size(10.dp).background(colorB, RoundedCornerShape(2.dp))); Text(" $labelB", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            val bigDays = r.biggestDays.map { it.dayNo }
            Canvas(Modifier.fillMaxWidth().height(160.dp)) {
                val maxV = maxOf(cumA.maxOrNull() ?: 0.0, cumB.maxOrNull() ?: 0.0).takeIf { it > 0 } ?: 1.0
                fun x(i: Int) = if (len <= 1) 0f else size.width * i / (len - 1)
                fun y(v: Double) = (size.height - size.height * v / maxV).toFloat()
                for (k in 0..3) drawLine(grid, Offset(0f, size.height * k / 3), Offset(size.width, size.height * k / 3), strokeWidth = 1f)
                bigDays.forEach { d -> drawLine(colorB.copy(alpha = 0.25f), Offset(x(d - 1), 0f), Offset(x(d - 1), size.height), strokeWidth = 6.dp.toPx()) }
                fun line(v: DoubleArray, c: Color, w: Float) {
                    val p = Path()
                    v.forEachIndexed { i, value -> if (i == 0) p.moveTo(x(i), y(value)) else p.lineTo(x(i), y(value)) }
                    drawPath(p, c, style = Stroke(width = w))
                }
                line(cumA, colorA, 2.dp.toPx())
                line(cumB, colorB, 2.5.dp.toPx())
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.cmp_day_n, 1), style = MaterialTheme.typography.labelSmall)
                Text(stringResource(R.string.cmp_day_n, len), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun DriverRow(g: DriverGroup, isMain: Boolean, total: Double, isIncome: Boolean, viewModel: ExpenseViewModel, openEntry: (Long) -> Unit, onDrill: (() -> Unit)? = null) {
    var expanded by remember { mutableStateOf(false) }
    val bg = if (isMain) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    Surface(color = bg, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(g.label.ifBlank { stringResource(R.string.cmp_no_note) }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        KindChip(g.kind)
                        Spacer(Modifier.width(6.dp))
                        Text(viewModel.formatAmount(g.totalA) + " → " + viewModel.formatAmount(g.totalB), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(signed(viewModel, g.change), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = changeColor(g.change, isIncome))
                    if (total != 0.0) Text(String.format(Locale.getDefault(), "%.0f%%", g.change / total * 100), style = MaterialTheme.typography.labelSmall)
                }
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, stringResource(R.string.a11y_show_options))
            }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                onDrill?.let { drill ->
                    OutlinedButton(onClick = drill, modifier = Modifier.padding(bottom = 4.dp)) { Text(stringResource(R.string.cmp_compare_this_category)) }
                }
                (g.a.map { it to false } + g.b.map { it to true }).forEach { (e, inB) ->
                    Row(Modifier.fillMaxWidth().clickable { openEntry(e.id) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (inB) "2" else "1", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                            color = if (inB) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, modifier = Modifier.width(16.dp))
                        Text(e.date.format(dayFmt), Modifier.width(56.dp), style = MaterialTheme.typography.labelSmall)
                        Text(e.note.ifBlank { e.account ?: "" }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        AmountText(viewModel.formatAmount(e.amount), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun KindChip(k: ChangeKind) {
    val c = when (k) {
        ChangeKind.NEW -> MaterialTheme.colorScheme.primary
        ChangeKind.GONE -> MaterialTheme.colorScheme.outline
        ChangeKind.HIGHER -> MaterialTheme.finColors.warning
        ChangeKind.LOWER -> MaterialTheme.finColors.onTrack
        ChangeKind.SAME -> MaterialTheme.colorScheme.outline
    }
    Text(kindLabel(k), color = c, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
        modifier = Modifier.background(c.copy(alpha = 0.12f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
}

@Composable
private fun DayCompareRow(
    row: DayRow, highlighted: Boolean, bigGap: Boolean, isIncome: Boolean, kindById: Map<Long, ChangeKind>,
    viewModel: ExpenseViewModel, openEntry: (Long) -> Unit, showGroup: Boolean = false
) {
    var expanded by remember { mutableStateOf(false) }
    val bg = when {
        bigGap -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
        highlighted -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
        else -> Color.Transparent
    }
    Column(Modifier.fillMaxWidth().background(bg, RoundedCornerShape(6.dp)).clickable { expanded = !expanded }.padding(horizontal = 4.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(row.dayNo.toString(), Modifier.width(44.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                if (row.a.isNotEmpty()) AmountText(viewModel.formatAmount(row.totalA), style = MaterialTheme.typography.bodySmall)
                row.dateA?.let { Text(it.format(dayFmt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                if (row.b.isNotEmpty()) AmountText(viewModel.formatAmount(row.totalB), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
                row.dateB?.let { Text(it.format(dayFmt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Text(signed(viewModel, row.change), Modifier.width(84.dp), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End,
                color = changeColor(row.change, isIncome), fontWeight = if (bigGap) FontWeight.Bold else FontWeight.Normal)
        }
        if (expanded) {
            (row.a.map { it to false } + row.b.map { it to true }).forEach { (e, inB) ->
                Row(Modifier.fillMaxWidth().clickable { openEntry(e.id) }.padding(start = 44.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (inB) "2" else "1", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                        color = if (inB) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, modifier = Modifier.width(16.dp))
                    Text(
                        (if (showGroup && e.group != null) e.group + " · " else "") + e.note.ifBlank { e.account ?: "" },
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1
                    )
                    kindById[e.id]?.takeIf { it != ChangeKind.SAME }?.let { KindChip(it); Spacer(Modifier.width(6.dp)) }
                    AmountText(viewModel.formatAmount(e.amount), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private fun datesOf(list: List<CmpEntry>): String {
    val dates = list.map { it.date }.distinct().sorted()
    return dates.take(3).joinToString(", ") { it.format(dayFmt) } + if (dates.size > 3) "…" else ""
}

internal object CompareHandoff {
    class Data(val categoryId: Int, val freq: CompareFrequency, val a: ComparePeriod, val b: ComparePeriod)
    private var pending: Data? = null
    fun put(categoryId: Int, freq: CompareFrequency, a: ComparePeriod, b: ComparePeriod) { pending = Data(categoryId, freq, a, b) }
    fun take(categoryId: Int): Data? = pending?.takeIf { it.categoryId == categoryId }.also { pending = null }
}
