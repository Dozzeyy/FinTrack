/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.Account
import com.openapps.fintrack.data.AccountBalance
import com.openapps.fintrack.data.MajorHead
import com.openapps.fintrack.data.MinorHead
import com.openapps.fintrack.data.TransactionWithDetails
import com.openapps.fintrack.domain.budget.BudgetInsights
import com.openapps.fintrack.domain.forecast.MoneyAccountKind
import com.openapps.fintrack.domain.performance.*
import com.openapps.fintrack.ui.theme.finColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

internal class PerfAccountKinds(accounts: List<Account>, majorHeads: List<MajorHead>, minorHeads: List<MinorHead>) {
    private val majorOf: Map<Int, MajorHead?> = run {
        val majorById = majorHeads.associateBy { it.id }
        val minorById = minorHeads.associateBy { it.id }
        accounts.associate { a -> a.id to a.minorHeadId?.let { minorById[it] }?.let { majorById[it.majorHeadId] } }
    }
    private fun name(id: Int?) = id?.let { majorOf[it]?.name }?.lowercase() ?: ""
    fun isLoan(id: Int?) = "loan" in name(id)
    fun isInvestment(id: Int?) = "investment" in name(id)
    fun moneyKind(id: Int?): MoneyAccountKind? = moneyKindOf(id?.let { majorOf[it]?.name })
    fun isLiquid(id: Int?) = moneyKind(id)?.let { it != MoneyAccountKind.CARD } == true
}

internal fun toPerfLines(txns: List<TransactionWithDetails>, kinds: PerfAccountKinds, recurringHeaderIds: Set<Int> = emptySet()): List<PerfLine> {
    val out = ArrayList<PerfLine>(txns.size)
    for (t in txns) {
        val x = t.transaction
        val sched = x.id in recurringHeaderIds
        if (x.reconciliationStatus.equals("VOID", true)) continue
        val date = try { LocalDate.parse(x.date.take(10)) } catch (e: Exception) { continue }
        val amt = x.amountBase ?: x.amount
        if (amt <= 0) continue
        val type = t.categoryType?.lowercase()
        when {
            type == "income" && x.toAccountId == null -> out.add(PerfLine(date, PerfKind.INCOME, amt, t.categoryName, scheduled = sched))
            type == "expense" && x.toAccountId == null -> out.add(
                PerfLine(date, PerfKind.EXPENSE, amt, t.categoryName,
                    committed = sched || (x.subName != null && !x.subName.startsWith("LOAN:")),
                    discretionary = x.isDiscretionary, scheduled = sched)
            )
            x.categoryId == null && x.toAccountId != null && kinds.isLoan(x.toAccountId) && !kinds.isLoan(x.accountId) ->
                out.add(PerfLine(date, PerfKind.EMI, amt, scheduled = sched))
            x.categoryId == null && x.toAccountId != null && kinds.isInvestment(x.toAccountId) && !kinds.isInvestment(x.accountId) ->
                out.add(PerfLine(date, PerfKind.INVEST, amt, scheduled = sched))
        }
    }
    return out
}

internal fun scheduledPerfLines(occ: List<com.openapps.fintrack.domain.recurring.ScheduledOccurrence>, kinds: PerfAccountKinds, categoryNames: Map<Int, String>): List<PerfLine> =
    occ.flatMap { o ->
        o.lines.mapNotNull { l ->
            if (l.amount <= 0) return@mapNotNull null
            when (l.kind) {
                "income" -> PerfLine(o.date, PerfKind.INCOME, l.amount, l.categoryId?.let { categoryNames[it] }, scheduled = true)
                "expense" -> PerfLine(o.date, PerfKind.EXPENSE, l.amount, l.categoryId?.let { categoryNames[it] }, committed = true, scheduled = true)
                "transfer" -> when {
                    kinds.isLoan(l.toAccountId) && !kinds.isLoan(l.accountId) -> PerfLine(o.date, PerfKind.EMI, l.amount, scheduled = true)
                    kinds.isInvestment(l.toAccountId) && !kinds.isInvestment(l.accountId) -> PerfLine(o.date, PerfKind.INVEST, l.amount, scheduled = true)
                    else -> null
                }
                else -> null
            }
        }
    }

internal fun netWorthOf(txns: List<TransactionWithDetails>, accounts: List<Account>, parties: List<com.openapps.fintrack.data.Party>, upTo: String): Double {
    fun opening(major: Double, minor: Long?) = minor?.let { it / 100.0 } ?: major
    val base = accounts.filter { it.name != "On Account" }.sumOf { opening(it.openingBalance, it.openingBalanceMinorUnits) } +
        parties.filter { it.isEnabled }.sumOf { opening(it.openingBalance, it.openingBalanceMinorUnits) }
    var flow = 0.0
    for (t in txns) {
        val x = t.transaction
        if (x.date.take(10) > upTo || x.reconciliationStatus.equals("VOID", true)) continue
        when (t.categoryType) { "income" -> flow += x.amount; "expense" -> flow -= x.amount }
    }
    return base + flow
}

internal fun liquidOf(balances: List<AccountBalance>?, kinds: PerfAccountKinds): Double? =
    balances?.filter { kinds.isLiquid(it.id) }?.takeIf { it.isNotEmpty() }?.sumOf { it.balance / 100.0 }

enum class PerfPeriod(val labelRes: Int) {
    THIS_MONTH(R.string.period_this_month),
    LAST_MONTH(R.string.period_last_month),
    THIS_QUARTER(R.string.perf_period_this_quarter),
    THIS_YEAR(R.string.perf_period_this_year),
    LAST_12_MONTHS(R.string.perf_period_last_12);

    fun range(today: LocalDate): Pair<LocalDate, LocalDate> = when (this) {
        THIS_MONTH -> today.withDayOfMonth(1) to today
        LAST_MONTH -> YearMonth.from(today).minusMonths(1).let { it.atDay(1) to it.atEndOfMonth() }
        THIS_QUARTER -> LocalDate.of(today.year, ((today.monthValue - 1) / 3) * 3 + 1, 1) to today
        THIS_YEAR -> LocalDate.of(today.year, 1, 1) to today
        LAST_12_MONTHS -> YearMonth.from(today).minusMonths(11).atDay(1) to today
    }
}

internal fun loadPerfTargets(viewModel: ExpenseViewModel): Map<PerfMetric, Double> =
    PerfMetric.entries.associateWith { m -> viewModel.prefs.getFloat("perf_target_${m.key}", m.defaultTarget.toFloat()).toDouble() }

internal fun formatMetric(m: PerfMetric, v: Double?): String = when {
    v == null -> "—"
    m.unit == PerfUnit.MONTHS -> String.format(Locale.getDefault(), "%.1f", v)
    else -> String.format(Locale.getDefault(), "%.0f%%", v)
}

@Composable
internal fun perfMetricName(m: PerfMetric): String = stringResource(
    when (m) {
        PerfMetric.SAVINGS_RATE -> R.string.perf_metric_savings_rate
        PerfMetric.EMERGENCY_MONTHS -> R.string.perf_metric_emergency
        PerfMetric.DEBT_TO_INCOME -> R.string.perf_metric_dti
        PerfMetric.COMMITTED_SHARE -> R.string.perf_metric_committed
        PerfMetric.INVESTMENT_RATE -> R.string.perf_metric_invest_rate
    }
)

@Composable
internal fun TargetStatus.tone(): AmountTone = when (this) {
    TargetStatus.MET -> AmountTone.ON_TRACK
    TargetStatus.NEAR -> AmountTone.WARNING
    TargetStatus.MISSED -> AmountTone.OVER
    TargetStatus.NO_DATA -> AmountTone.NEUTRAL
}

private class PerfOverviewData(
    val now: PeriodStats,
    val before: PeriodStats,
    val lastYear: PeriodStats,
    val scorecard: List<ScoreItem>,
    val health: HealthScore?,
    val summary: PerfSummary?,
    val months: List<MonthResult>,
    val projection: YearProjection,
    val efNow: Double?,
    val investments: List<InvestmentReturn>,
    val investTotal: InvestmentReturn?,
    val interestPeriod: InterestCost,
    val interestYear: InterestCost,
    val runway: Runway?
)

@Composable
fun PerformanceOverview(viewModel: ExpenseViewModel) {
    val today = remember { LocalDate.now() }
    var period by rememberSaveable { mutableStateOf(runCatching { PerfPeriod.valueOf(viewModel.prefs.getString("perf_overview_period", null) ?: "") }.getOrDefault(PerfPeriod.THIS_MONTH)) }
    var compareLastYear by rememberSaveable { mutableStateOf(false) }
    var targets by remember { mutableStateOf(loadPerfTargets(viewModel)) }
    var editTargets by remember { mutableStateOf(false) }

    val (start, end) = period.range(today)
    val (pStart, _) = PerformanceInsights.previousPeriod(start, end)

    val txns by viewModel.allTransactions.collectAsState(initial = emptyList())
    val accounts by viewModel.getEnabledAccounts().collectAsState(initial = emptyList())
    val allAccounts by viewModel.getAllAccounts().collectAsState(initial = emptyList())
    val parties by viewModel.getAllParties().collectAsState(initial = emptyList())
    val loans by viewModel.allLoans.collectAsState(initial = emptyList())
    var inflation by remember { mutableStateOf(viewModel.prefs.getFloat("inflation_rate", 6f).toDouble()) }
    val majorHeads by viewModel.getAllMajorHeads().collectAsState(initial = emptyList())
    val minorHeads by viewModel.getAllMinorHeads().collectAsState(initial = emptyList())
    val budgets by viewModel.getAllBudgetsDetailed().collectAsState(initial = emptyList())
    val balancesNow by remember(today) { viewModel.getAccountBalances(today.toString()) }.collectAsState(initial = null)
    val balancesBefore by remember(pStart) { viewModel.getAccountBalances(start.minusDays(1).toString()) }.collectAsState(initial = null)

    val recurringOcc by viewModel.recurringOccurrences.collectAsState()
    val recurringEntries by viewModel.recurringEntries.collectAsState()
    val categoriesAll by viewModel.getEnabledCategories().collectAsState(initial = emptyList())
    val recurringHeaders = remember(recurringOcc) { viewModel.recurringHeaderIds() }
    val scheduledYear = remember(recurringOcc, recurringEntries) { viewModel.scheduledOccurrences(today.plusDays(1), LocalDate.of(today.year + 1, 1, 1)) }

    val data by produceState<PerfOverviewData?>(null, txns, accounts, allAccounts, parties, loans, majorHeads, minorHeads, budgets, balancesNow, balancesBefore, period, targets, recurringHeaders, scheduledYear) {
        value = withContext(Dispatchers.Default) {
            val kinds = PerfAccountKinds(accounts, majorHeads, minorHeads)
            val futureScheduled = scheduledPerfLines(scheduledYear.filter { !it.overdue }, PerfAccountKinds(allAccounts, majorHeads, minorHeads), categoriesAll.associate { it.id to it.name })
            val lines = toPerfLines(txns, kinds, recurringHeaders)
            val (ps, pe) = PerformanceInsights.previousPeriod(start, end)
            val (ys, ye) = PerformanceInsights.samePeriodLastYear(start, end)
            val now = PerformanceInsights.stats(lines, start, end)
            val before = PerformanceInsights.stats(lines, ps, pe)
            val ess = PerformanceInsights.essentialMonthly(lines, today)
            val efNow = PerformanceInsights.emergencyMonths(liquidOf(balancesNow, kinds), ess)
            val efBefore = PerformanceInsights.emergencyMonths(liquidOf(balancesBefore, kinds), ess)
            val budgetLines = txns.mapNotNull { it.toBudgetLine() }
            var met = 0; var done = 0
            budgets.forEach { b ->
                val h = try { BudgetInsights.history(b.toSpec(), budgetLines, today, 6) } catch (e: Exception) { null }
                if (h != null) { met += h.metCount; done += h.completedCount }
            }
            val budgetShare = if (done > 0) met.toDouble() / done else null
            val allKinds = PerfAccountKinds(allAccounts, majorHeads, minorHeads)
            val (invList, invTotal) = investmentReturns(txns, allAccounts, allKinds, balancesNow, today)
            val periodInterest = interestCost(txns, loans, start, end)
            val yearInterest = interestCost(txns, loans, today.minusYears(1).plusDays(1), today)
            val runway = MoneyHealth.runway(liquidOf(balancesNow, kinds), PerformanceInsights.monthlyOutflow(lines, today), ess)
            PerfOverviewData(
                now, before, PerformanceInsights.stats(lines, ys, ye),
                PerformanceInsights.scorecard(now, before, efNow, efBefore, targets),
                PerformanceInsights.healthScore(now, efNow, budgetShare, targets),
                PerformanceInsights.summary(now, before),
                PerformanceInsights.months(lines, today, 12),
                PerformanceInsights.yearProjection(lines, today, netWorthOf(txns, allAccounts, parties, today.toString()), futureScheduled),
                efNow, invList, invTotal, periodInterest, yearInterest, runway
            )
        }
    }

    val d = data
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                var open by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { open = true }) {
                        Text(stringResource(period.labelRes), fontWeight = FontWeight.SemiBold)
                        Icon(Icons.Default.ArrowDropDown, stringResource(R.string.label_select_period))
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        PerfPeriod.entries.forEach { p ->
                            DropdownMenuItem(text = { Text(stringResource(p.labelRes)) }, onClick = {
                                period = p; open = false
                                viewModel.prefs.edit().putString("perf_overview_period", p.name).apply()
                            })
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                val fmt = DateTimeFormatter.ofPattern("d MMM yy")
                Text(start.format(fmt) + " – " + end.format(fmt), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (d == null) {
            item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            return@LazyColumn
        }
        if (!d.now.hasData) {
            item { EmptyState(Icons.Default.QueryStats, stringResource(R.string.perf_empty_title), stringResource(R.string.perf_empty_body)) }
        }
        d.health?.let { h -> item { HealthCard(h) } }
        d.summary?.let { s -> item { SummaryLine(s, viewModel) } }
        item {
            SectionHeader(stringResource(R.string.perf_scorecard), actionLabel = stringResource(R.string.perf_targets), onAction = { editTargets = true })
            Text(stringResource(R.string.perf_vs_previous), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        d.scorecard.chunked(2).forEach { row ->
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { s -> ScoreTile(s, Modifier.weight(1f), onClick = { editTargets = true }) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        if (d.now.outflow > 0) item { FixedFlexibleCard(d.now, targets[PerfMetric.COMMITTED_SHARE] ?: PerfMetric.COMMITTED_SHARE.defaultTarget, viewModel) }
        d.runway?.let { r -> item { RunwayCard(r) } }
        if (d.investTotal != null) item { InvestmentCard(d.investTotal, d.investments, inflation, viewModel) }
        if (d.interestYear.total > 0) item { InterestCard(d.interestPeriod, d.interestYear, viewModel) }
        item { CompareCard(d.now, if (compareLastYear) d.lastYear else d.before, compareLastYear, { compareLastYear = it }, viewModel) }
        if (d.months.size >= 2) item { BestWorstCard(d.months, viewModel) }
        item { ProjectionCard(d.projection, viewModel) }
    }

    if (editTargets) {
        TargetsDialog(targets, inflation, onDismiss = { editTargets = false }, onSave = { new, infl ->
            val e = viewModel.prefs.edit()
            new.forEach { (m, v) -> e.putFloat("perf_target_${m.key}", v.toFloat()) }
            e.putFloat("inflation_rate", infl.toFloat())
            e.apply()
            targets = new
            inflation = infl
            editTargets = false
        })
    }
}

@Composable
private fun HealthCard(h: HealthScore) {
    val color = when {
        h.score >= 75 -> MaterialTheme.finColors.onTrack
        h.score >= 50 -> MaterialTheme.finColors.warning
        else -> MaterialTheme.finColors.over
    }
    val verdict = stringResource(when { h.score >= 75 -> R.string.perf_health_strong; h.score >= 50 -> R.string.perf_health_ok; else -> R.string.perf_health_weak })
    val title = stringResource(R.string.perf_health_title)
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(84.dp).semantics { contentDescription = "$title ${h.score} / 100, $verdict" }, contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { h.score / 100f }, modifier = Modifier.fillMaxSize(), color = color,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant, strokeWidth = 8.dp, strokeCap = StrokeCap.Round
                )
                Text(h.score.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(verdict, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
                Spacer(Modifier.height(6.dp))
                h.parts.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                        Text(healthPartName(p.key), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(96.dp), maxLines = 1)
                        LinearProgressIndicator(
                            progress = { p.ratio.toFloat() },
                            modifier = Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = if (p.ratio >= 0.75) MaterialTheme.finColors.onTrack else if (p.ratio >= 0.5) MaterialTheme.finColors.warning else MaterialTheme.finColors.over,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
                h.weakest?.let { w ->
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.perf_health_weakest, healthPartName(w.key), (w.max - w.points).toInt()),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun healthPartName(key: String): String = stringResource(
    when (key) {
        "savings" -> R.string.perf_metric_savings_rate
        "emergency" -> R.string.perf_metric_emergency
        "debt" -> R.string.perf_metric_dti
        "committed" -> R.string.perf_metric_committed
        else -> R.string.perf_part_budgets
    }
)

@Composable
private fun SummaryLine(s: PerfSummary, viewModel: ExpenseViewModel) {
    val rate = s.rateNow?.let { String.format(Locale.getDefault(), "%.0f%%", it) }
    val head = when {
        rate != null && s.better -> stringResource(R.string.perf_summary_better, rate)
        rate != null -> stringResource(R.string.perf_summary_worse, rate)
        s.better -> stringResource(R.string.perf_summary_better_plain)
        else -> stringResource(R.string.perf_summary_worse_plain)
    }
    val why = when (val dr = s.driver) {
        is SummaryDriver.Category -> stringResource(
            if (dr.change < 0) R.string.perf_summary_cat_down else R.string.perf_summary_cat_up,
            dr.name, viewModel.formatAmount(abs(dr.change))
        )
        is SummaryDriver.Income -> stringResource(
            if (dr.change > 0) R.string.perf_summary_income_up else R.string.perf_summary_income_down,
            viewModel.formatAmount(abs(dr.change))
        )
        null -> null
    }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))
    ) {
        Column(Modifier.padding(14.dp)) {
            ChartHeadline(head, tone = if (s.better) AmountTone.ON_TRACK else AmountTone.WARNING)
            why?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun ScoreTile(s: ScoreItem, modifier: Modifier, onClick: () -> Unit) {
    val tone = s.status.tone()
    Card(onClick = onClick, modifier = modifier, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp)) {
            Text(perfMetricName(s.metric), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatMetric(s.metric, s.value) + if (s.metric.unit == PerfUnit.MONTHS && s.value != null) " " + stringResource(R.string.perf_months_short) else "",
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = tone.color())
                s.change?.let { c ->
                    s.improved?.let { good ->
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            if (c > 0) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                            contentDescription = stringResource(if (good) R.string.perf_improved else R.string.perf_worsened),
                            tint = if (good) MaterialTheme.finColors.onTrack else MaterialTheme.finColors.over,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            if (s.metric.unit == PerfUnit.MONTHS) String.format(Locale.getDefault(), "%.1f", abs(c)) else String.format(Locale.getDefault(), "%.0f", abs(c)),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (good) MaterialTheme.finColors.onTrack else MaterialTheme.finColors.over
                        )
                    }
                }
            }
            Text(
                stringResource(if (s.metric.higherIsBetter) R.string.perf_target_at_least else R.string.perf_target_at_most, formatMetric(s.metric, s.target)),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FixedFlexibleCard(now: PeriodStats, target: Double, viewModel: ExpenseViewModel) {
    val total = now.outflow
    val fixedShare = (now.committed / total).toFloat().coerceIn(0f, 1f)
    val discShare = (now.discretionary / total).toFloat().coerceIn(0f, 1f - fixedShare)
    val fixedColor = MaterialTheme.colorScheme.tertiary
    val flexColor = MaterialTheme.colorScheme.primary
    val discColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.perf_fixed_flexible), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))) {
                if (fixedShare > 0f) Box(Modifier.weight(fixedShare).fillMaxHeight().background(fixedColor))
                val flexOnly = 1f - fixedShare - discShare
                if (flexOnly > 0f) Box(Modifier.weight(flexOnly).fillMaxHeight().background(flexColor))
                if (discShare > 0f) Box(Modifier.weight(discShare).fillMaxHeight().background(discColor))
            }
            Spacer(Modifier.height(8.dp))
            LegendRow(fixedColor, stringResource(R.string.perf_fixed_label), viewModel.formatAmount(now.committed), fixedShare)
            LegendRow(flexColor, stringResource(R.string.perf_flexible_label), viewModel.formatAmount(now.flexible), 1f - fixedShare)
            if (now.discretionary > 0) LegendRow(discColor, stringResource(R.string.perf_discretionary_label), viewModel.formatAmount(now.discretionary), discShare, indent = true)
            Spacer(Modifier.height(4.dp))
            Text(
                if (fixedShare * 100 > target) stringResource(R.string.perf_fixed_high, String.format(Locale.getDefault(), "%.0f%%", target))
                else stringResource(R.string.perf_fixed_ok),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LegendRow(color: Color, label: String, amount: String, share: Float, indent: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = if (indent) 18.dp else 0.dp, top = 2.dp, bottom = 2.dp)) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        AmountText(amount, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
        Text("  " + String.format(Locale.getDefault(), "%.0f%%", share * 100), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(44.dp), textAlign = TextAlign.End)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompareCard(now: PeriodStats, other: PeriodStats, lastYear: Boolean, onMode: (Boolean) -> Unit, viewModel: ExpenseViewModel) {
    val rows = PerformanceInsights.compare(now, other)
    val fmt = DateTimeFormatter.ofPattern("d MMM yy")
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.perf_compare_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(selected = !lastYear, onClick = { onMode(false) }, shape = SegmentedButtonDefaults.itemShape(0, 2)) {
                    Text(stringResource(R.string.perf_compare_previous), maxLines = 1)
                }
                SegmentedButton(selected = lastYear, onClick = { onMode(true) }, shape = SegmentedButtonDefaults.itemShape(1, 2)) {
                    Text(stringResource(R.string.perf_compare_last_year), maxLines = 1)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                Text("", Modifier.weight(1.2f))
                Text(now.start.format(fmt) + "–\n" + now.end.format(fmt), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End)
                Text(other.start.format(fmt) + "–\n" + other.end.format(fmt), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End)
                Text(stringResource(R.string.perf_change), Modifier.weight(0.8f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End)
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            rows.forEach { r ->
                fun show(v: Double?) = when { v == null -> "—"; r.isPercent -> String.format(Locale.getDefault(), "%.0f%%", v); else -> viewModel.formatAmount(v) }
                val change = r.change
                val good = change?.let { if (abs(it) < 0.005) null else (it > 0) == r.higherIsBetter }
                val changeText = when {
                    change == null -> "—"
                    r.isPercent -> stringResource(R.string.perf_points, (if (change > 0) "+" else "") + String.format(Locale.getDefault(), "%.0f", change))
                    r.changePct != null -> (if (change > 0) "+" else "") + String.format(Locale.getDefault(), "%.0f%%", r.changePct)
                    else -> "—"
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(compareRowName(r.key), Modifier.weight(1.2f), style = MaterialTheme.typography.bodySmall)
                    AmountText(show(r.current), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End))
                    AmountText(show(r.other), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall.copy(textAlign = TextAlign.End))
                    Text(changeText, Modifier.weight(0.8f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End,
                        color = when (good) { true -> MaterialTheme.finColors.onTrack; false -> MaterialTheme.finColors.over; null -> MaterialTheme.colorScheme.onSurfaceVariant })
                }
            }
            if (!lastYear && now.days < other.days) {
                Text(stringResource(R.string.perf_compare_partial), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun compareRowName(key: String): String = stringResource(
    when (key) {
        "income" -> R.string.label_income
        "expense" -> R.string.label_expense
        "emi" -> R.string.perf_row_emi
        "savings" -> R.string.perf_row_savings
        "savings_rate" -> R.string.perf_metric_savings_rate
        "invest" -> R.string.perf_row_invest
        else -> R.string.perf_metric_committed
    }
)

@Composable
private fun BestWorstCard(months: List<MonthResult>, viewModel: ExpenseViewModel) {
    val (best, worst) = PerformanceInsights.bestAndWorst(months)
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.perf_best_worst_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.perf_best_worst_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.perf_best), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.finColors.onTrack)
            best.forEach { MonthRow(it, viewModel) }
            if (worst.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.perf_worst), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.finColors.over)
                worst.forEach { MonthRow(it, viewModel) }
            }
        }
    }
}

@Composable
private fun MonthRow(m: MonthResult, viewModel: ExpenseViewModel) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(m.month.format(DateTimeFormatter.ofPattern("MMM yyyy")), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            m.topCategory?.let {
                Text(stringResource(R.string.perf_top_category, it, viewModel.formatAmount(m.topCategoryAmount)),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(m.stats.savingsRate?.let { String.format(Locale.getDefault(), "%.0f%%", it) } ?: "—", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            AmountText(viewModel.formatAmount(abs(m.stats.savings)), tone = if (m.stats.savings >= 0) AmountTone.INCOME else AmountTone.OVER,
                style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ProjectionCard(p: YearProjection, viewModel: ExpenseViewModel) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.perf_projection_title, p.year), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.perf_projection_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                Text("", Modifier.weight(1.2f))
                Text(stringResource(R.string.perf_so_far), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End)
                Text(stringResource(R.string.perf_year_end), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End)
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            ProjRow(stringResource(R.string.label_income), viewModel.formatAmount(p.ytdIncome), viewModel.formatAmount(p.income))
            ProjRow(stringResource(R.string.label_expense), viewModel.formatAmount(p.ytdExpense), viewModel.formatAmount(p.expense))
            ProjRow(stringResource(R.string.perf_row_savings), viewModel.formatAmount(p.ytdSavings), viewModel.formatAmount(p.savings),
                tone = if (p.savings >= 0) AmountTone.INCOME else AmountTone.OVER)
            ProjRow(stringResource(R.string.perf_row_invest), viewModel.formatAmount(p.ytdInvest), viewModel.formatAmount(p.invest))
            if (p.netWorthNow != null && p.netWorthEnd != null) {
                ProjRow(stringResource(R.string.label_networth), viewModel.formatAmount(p.netWorthNow), viewModel.formatAmount(p.netWorthEnd))
            }
            p.savingsRate?.let {
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.perf_projection_rate, String.format(Locale.getDefault(), "%.0f%%", it)), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ProjRow(label: String, soFar: String, end: String, tone: AmountTone = AmountTone.NEUTRAL) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1.2f), style = MaterialTheme.typography.bodySmall)
        AmountText(soFar, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall.copy(textAlign = TextAlign.End))
        AmountText(end, Modifier.weight(1f), tone = tone, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold, textAlign = TextAlign.End))
    }
}

@Composable
private fun TargetsDialog(targets: Map<PerfMetric, Double>, inflation: Double, onDismiss: () -> Unit, onSave: (Map<PerfMetric, Double>, Double) -> Unit) {
    val inputs = remember { mutableStateMapOf<PerfMetric, String>().apply { targets.forEach { (m, v) -> put(m, plainNumber(v)) } } }
    var inflationInput by remember { mutableStateOf(plainNumber(inflation)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.perf_targets_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.perf_targets_body), style = MaterialTheme.typography.bodySmall)
                PerfMetric.entries.forEach { m ->
                    OutlinedTextField(
                        value = inputs[m] ?: "",
                        onValueChange = { inputs[m] = it },
                        singleLine = true,
                        label = { Text(perfMetricName(m) + " · " + stringResource(if (m.higherIsBetter) R.string.perf_higher_better else R.string.perf_lower_better)) },
                        suffix = { Text(if (m.unit == PerfUnit.MONTHS) stringResource(R.string.perf_months_short) else "%") },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = inflationInput, onValueChange = { inflationInput = it }, singleLine = true,
                    label = { Text(stringResource(R.string.perf_inflation)) }, suffix = { Text("%") },
                    supportingText = { Text(stringResource(R.string.perf_inflation_help)) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = { PerfMetric.entries.forEach { inputs[it] = plainNumber(it.defaultTarget) }; inflationInput = "6" }) {
                    Text(stringResource(R.string.perf_targets_reset))
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    PerfMetric.entries.associateWith { m -> inputs[m]?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it >= 0 } ?: targets[m] ?: m.defaultTarget },
                    inflationInput.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..100.0 } ?: inflation
                )
            }) { Text(stringResource(R.string.btn_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } }
    )
}

internal fun perfMetricForRow(name: String): PerfMetric? = when (name) {
    "Savings Rate" -> PerfMetric.SAVINGS_RATE
    "Investment Rate" -> PerfMetric.INVESTMENT_RATE
    "Debt-to-Income" -> PerfMetric.DEBT_TO_INCOME
    else -> null
}

internal fun investmentReturns(
    txns: List<TransactionWithDetails>, accounts: List<Account>, kinds: PerfAccountKinds,
    balances: List<AccountBalance>?, today: LocalDate
): Pair<List<InvestmentReturn>, InvestmentReturn?> {
    if (balances == null) return emptyList<InvestmentReturn>() to null
    val inv = accounts.filter { kinds.isInvestment(it.id) && !it.isDeleted }
    if (inv.isEmpty()) return emptyList<InvestmentReturn>() to null
    val ids = inv.map { it.id }.toSet()
    val live = txns.filter { !it.transaction.reconciliationStatus.equals("VOID", true) }
    val all = ArrayList<CashFlow>()
    var totalValue = 0.0
    val list = inv.mapNotNull { acc ->
        val flows = ArrayList<CashFlow>()
        var firstSeen: LocalDate? = null
        for (t in live) {
            val x = t.transaction
            if (x.accountId != acc.id && x.toAccountId != acc.id) continue
            val d = try { LocalDate.parse(x.date.take(10)) } catch (e: Exception) { continue }
            if (firstSeen == null || d.isBefore(firstSeen)) firstSeen = d
            if (x.categoryId != null) continue
            if (x.toAccountId == acc.id && x.accountId !in ids) flows.add(CashFlow(d, -x.amount))
            else if (x.accountId == acc.id && x.toAccountId != null && x.toAccountId !in ids) flows.add(CashFlow(d, x.amount))
        }
        val opening = acc.openingBalanceMinorUnits?.let { it / 100.0 } ?: acc.openingBalance
        if (opening > 0 && firstSeen != null) flows.add(CashFlow(firstSeen, -opening))
        val value = balances.find { it.id == acc.id }?.balance?.let { it / 100.0 } ?: 0.0
        if (flows.isEmpty() && value == 0.0) return@mapNotNull null
        all.addAll(flows); totalValue += value
        MoneyHealth.investmentReturn(acc.name, flows, value, today)
    }
    if (list.isEmpty()) return list to null
    return list.sortedByDescending { it.value } to MoneyHealth.investmentReturn("", all, totalValue, today)
}

internal fun interestCost(txns: List<TransactionWithDetails>, loans: List<com.openapps.fintrack.data.Loan>, start: LocalDate, end: LocalDate): InterestCost {
    val items = ArrayList<InterestItem>()
    val live = txns.filter { !it.transaction.reconciliationStatus.equals("VOID", true) }
    loans.filter { it.loanType.equals("BORROWING", true) }.forEach { loan ->
        val repayments = live.filter { it.transaction.subName == "LOAN:${loan.id}" && it.transaction.toAccountId == loan.accountId }
            .mapNotNull { try { LocalDate.parse(it.transaction.date.take(10)) } catch (e: Exception) { null } }
        if (repayments.isEmpty()) return@forEach
        val terms = LoanTerms(
            loan.id, loan.name,
            loan.principalAmountMinorUnits?.let { it / 100.0 } ?: loan.principalAmount,
            loan.interestRateAnnual, loan.frequency,
            loan.installmentAmountMinorUnits?.let { it / 100.0 } ?: loan.installmentAmount,
            loan.gapInterestMinorUnits?.let { it / 100.0 } ?: loan.gapInterest
        )
        val v = MoneyHealth.loanInterest(terms, repayments, start, end)
        if (v > 0.005) items.add(InterestItem(loan.name, v, estimated = true))
    }
    live.filter { it.categoryType == "expense" && it.transaction.toAccountId == null && MoneyHealth.isCharge(it.categoryName, it.transaction.note) }
        .filter { val d = it.transaction.date.take(10); d >= start.toString() && d <= end.toString() }
        .groupBy { it.categoryName ?: "" }
        .forEach { (cat, list) -> items.add(InterestItem(cat, list.sumOf { it.transaction.amount }, estimated = false)) }
    return InterestCost(items.sortedByDescending { it.amount })
}

private fun pct(v: Double) = String.format(Locale.getDefault(), "%.1f%%", v * 100)

@Composable
private fun RunwayCard(r: Runway) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.perf_runway_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.perf_runway_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(r.months to R.string.perf_runway_all, r.essentialMonths to R.string.perf_runway_essential).forEach { (m, label) ->
                    Column(Modifier.weight(1f)) {
                        val tone = when { m == null -> AmountTone.NEUTRAL; m >= 6 -> AmountTone.ON_TRACK; m >= 3 -> AmountTone.WARNING; else -> AmountTone.OVER }
                        Text(m?.let { String.format(Locale.getDefault(), "%.1f", it) + " " + stringResource(R.string.perf_months_short) } ?: "—",
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = tone.color())
                        Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        m?.let {
                            val until = LocalDate.now().plusDays((it * 30.44).toLong())
                            Text(stringResource(R.string.perf_runway_until, until.format(DateTimeFormatter.ofPattern("MMM yyyy"))),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InvestmentCard(total: InvestmentReturn, list: List<InvestmentReturn>, inflation: Double, viewModel: ExpenseViewModel) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.perf_invest_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                val x = total.xirr
                Text(x?.let { pct(it) } ?: "—", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                    color = when { x == null -> MaterialTheme.colorScheme.onSurface; x >= inflation / 100 -> MaterialTheme.finColors.onTrack; else -> MaterialTheme.finColors.over })
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.perf_invest_per_year), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 4.dp))
            }
            total.xirr?.let { x ->
                val real = MoneyHealth.realReturn(x, inflation / 100)
                Text(
                    stringResource(if (real >= 0) R.string.perf_invest_beats_inflation else R.string.perf_invest_below_inflation,
                        pct(real), String.format(Locale.getDefault(), "%.1f%%", inflation)),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (real >= 0) MaterialTheme.finColors.onTrack else MaterialTheme.finColors.over
                )
            } ?: Text(stringResource(R.string.perf_invest_too_new), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.perf_invest_summary, viewModel.formatAmount(total.netInvested), viewModel.formatAmount(total.value),
                (if (total.gain >= 0) "+" else "−") + viewModel.formatAmount(abs(total.gain))), style = MaterialTheme.typography.bodySmall)
            if (list.size > 1) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                list.take(6).forEach { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(r.name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        AmountText(viewModel.formatAmount(r.value), style = MaterialTheme.typography.bodySmall)
                        Text(r.xirr?.let { pct(it) } ?: r.gainPct?.let { String.format(Locale.getDefault(), "%.0f%%*", it) } ?: "—",
                            Modifier.width(64.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
                    }
                }
                if (list.any { it.xirr == null && it.gainPct != null }) {
                    Text(stringResource(R.string.perf_invest_star), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(stringResource(R.string.perf_invest_note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun InterestCard(period: InterestCost, year: InterestCost, viewModel: ExpenseViewModel) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.perf_interest_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    AmountText(viewModel.formatAmount(period.total), tone = AmountTone.EXPENSE, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                    Text(stringResource(R.string.perf_interest_this_period), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.weight(1f)) {
                    AmountText(viewModel.formatAmount(year.total), tone = AmountTone.EXPENSE, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                    Text(stringResource(R.string.perf_interest_12m), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            year.items.take(6).forEach { it ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(
                        (it.name.ifBlank { stringResource(R.string.perf_interest_charges) }) + if (it.estimated) " · " + stringResource(R.string.perf_interest_loan_est) else "",
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1
                    )
                    AmountText(viewModel.formatAmount(it.amount), style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(stringResource(R.string.perf_interest_note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp))
        }
    }
}
