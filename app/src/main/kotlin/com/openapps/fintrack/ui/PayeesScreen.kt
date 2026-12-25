/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.TransactionWithDetails
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.abs

enum class PayeeFlow { BILLED_TO, BILLED_BY, PAID_TO, RECEIVED_FROM }

data class PayeeLine(val line: TransactionWithDetails, val date: LocalDate, val flow: PayeeFlow, val amount: Double) {
    val effect: Double get() = if (flow == PayeeFlow.BILLED_TO || flow == PayeeFlow.PAID_TO) amount else -amount
}

data class Payee(val id: Int, val name: String, val icon: String?, val opening: Double, val enabled: Boolean)

fun payeesFrom(accounts: List<com.openapps.fintrack.data.Account>, minorHeads: List<com.openapps.fintrack.data.MinorHead>, majorHeads: List<com.openapps.fintrack.data.MajorHead>): List<Payee> {
    val onAccountMajor = majorHeads.find { it.name.contains("On Account", ignoreCase = true) }?.id ?: 6
    val minors = minorHeads.filter { it.majorHeadId == onAccountMajor }.map { it.id }.toSet()
    return accounts.filter { !it.isDeleted && it.minorHeadId in minors && !it.name.equals("On Account", ignoreCase = true) }
        .map { Payee(it.id, it.name, it.icon, it.openingBalanceMinorUnits?.let { m -> m / 100.0 } ?: it.openingBalance, it.isEnabled) }
}

fun payeeLines(all: List<TransactionWithDetails>, id: Int): List<PayeeLine> = all.mapNotNull { t ->
    val x = t.transaction
    if (x.reconciliationStatus.equals("VOID", true)) return@mapNotNull null
    val date = runCatching { LocalDate.parse(x.date.take(10)) }.getOrNull() ?: return@mapNotNull null
    val type = t.categoryType?.lowercase()
    val from = x.accountId == id || x.partyId == id
    val flow = when {
        x.toAccountId == id || x.toPartyId == id -> PayeeFlow.PAID_TO
        from && type == "income" -> PayeeFlow.BILLED_TO
        from && type == "expense" -> PayeeFlow.BILLED_BY
        from && x.categoryId == null -> PayeeFlow.RECEIVED_FROM
        else -> null
    } ?: return@mapNotNull null
    PayeeLine(t, date, flow, x.amount)
}.sortedWith(compareByDescending<PayeeLine> { it.date }.thenByDescending { it.line.transaction.time })

enum class PayeePeriod(val labelRes: Int) {
    THIS_MONTH(R.string.payee_period_this_month), LAST_MONTH(R.string.payee_period_last_month),
    THREE_MONTHS(R.string.payee_period_3_months), TWELVE_MONTHS(R.string.payee_period_12_months),
    THIS_YEAR(R.string.payee_period_this_year), LAST_YEAR(R.string.payee_period_last_year),
    ALL(R.string.payee_period_all), CUSTOM(R.string.payee_period_custom);

    fun range(today: LocalDate, first: LocalDate?): Pair<LocalDate, LocalDate> = when (this) {
        THIS_MONTH -> today.withDayOfMonth(1) to YearMonth.from(today).atEndOfMonth()
        LAST_MONTH -> YearMonth.from(today).minusMonths(1).let { it.atDay(1) to it.atEndOfMonth() }
        THREE_MONTHS -> YearMonth.from(today).minusMonths(2).atDay(1) to YearMonth.from(today).atEndOfMonth()
        TWELVE_MONTHS -> YearMonth.from(today).minusMonths(11).atDay(1) to YearMonth.from(today).atEndOfMonth()
        THIS_YEAR -> today.withDayOfYear(1) to LocalDate.of(today.year, 12, 31)
        LAST_YEAR -> LocalDate.of(today.year - 1, 1, 1) to LocalDate.of(today.year - 1, 12, 31)
        ALL, CUSTOM -> (first ?: today) to today.coerceAtLeast(first ?: today)
    }
}

private val dayFmt = DateTimeFormatter.ofPattern("dd MMM yyyy")

data class PayeeSummary(val party: Payee, val count: Int, val volume: Double, val balance: Double, val last: LocalDate?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PayeesScreen(viewModel: ExpenseViewModel, onBack: () -> Unit) {
    val accounts by viewModel.getAllAccounts().collectAsState(initial = emptyList())
    val minorHeads by viewModel.getAllMinorHeads().collectAsState(initial = emptyList())
    val majorHeads by viewModel.getAllMajorHeads().collectAsState(initial = emptyList())
    val parties = remember(accounts, minorHeads, majorHeads) { payeesFrom(accounts, minorHeads, majorHeads) }
    val all by viewModel.allTransactions.collectAsState(initial = emptyList())
    var search by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Payee?>(null) }

    val rows = remember(parties, all, search) {
        parties.filter { it.name.contains(search.trim(), ignoreCase = true) }.map { p ->
            val lines = payeeLines(all, p.id)
            PayeeSummary(p, lines.map { it.line.transaction.id }.distinct().size, lines.sumOf { it.amount }, p.opening + lines.sumOf { it.effect }, lines.firstOrNull()?.date)
        }.sortedWith(compareByDescending<PayeeSummary> { it.last ?: LocalDate.MIN }.thenBy { it.party.name.lowercase() })
    }

    if (viewModel.selectedTransactionDetail != null) {
        BackHandler { viewModel.selectedTransactionDetail = null }
        AddTransactionScreen(viewModel = viewModel, onBack = { viewModel.selectedTransactionDetail = null }, onNavigate = {}, readOnly = true)
        return
    }
    selected?.let { p ->
        BackHandler { selected = null }
        PayeeDetailScreen(viewModel, p, all, onBack = { selected = null })
        return
    }

    Scaffold(topBar = {
        TopAppBar(
            title = {
                if (searching) TextField(
                    search, { search = it }, singleLine = true, placeholder = { Text(stringResource(R.string.payee_search)) },
                    colors = TextFieldDefaults.colors(focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent, unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent),
                    modifier = Modifier.fillMaxWidth()
                ) else Text(stringResource(R.string.menu_payees))
            },
            navigationIcon = {
                IconButton(onClick = { if (searching) { searching = false; search = "" } else onBack() }) { Icon(Icons.Default.ArrowBack, stringResource(R.string.btn_back)) }
            },
            actions = { if (!searching) IconButton(onClick = { searching = true }) { Icon(Icons.Default.Search, stringResource(R.string.btn_search)) } }
        )
    }) { padding ->
        if (rows.isEmpty()) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(Icons.Default.People, stringResource(R.string.payee_empty_title), stringResource(R.string.payee_empty_body))
            }
            return@Scaffold
        }
        val receivable = rows.filter { it.balance > 0.005 }.sumOf { it.balance }
        val payable = rows.filter { it.balance < -0.005 }.sumOf { -it.balance }
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(stringResource(R.string.payee_total_owed_to_you), viewModel.formatAmount(receivable), Modifier.weight(1f), AmountTone.INCOME)
                    StatTile(stringResource(R.string.payee_total_you_owe), viewModel.formatAmount(payable), Modifier.weight(1f), AmountTone.OVER)
                }
            }
            items(rows, key = { it.party.id }) { r ->
                Card(Modifier.fillMaxWidth().clickable { selected = r.party }) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (r.party.icon != null) Text(r.party.icon, style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(40.dp))
                        else IconBadge(null, text = r.party.name.take(1).uppercase())
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.party.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                pluralStringResource(R.plurals.payee_entries, r.count, r.count) +
                                    (r.last?.let { " · " + stringResource(R.string.payee_last, it.format(dayFmt)) } ?: "") +
                                    (if (!r.party.enabled) " · " + stringResource(R.string.payee_disabled) else ""),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            BalanceText(viewModel, r.balance, MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BalanceText(viewModel: ExpenseViewModel, balance: Double, style: androidx.compose.ui.text.TextStyle) {
    when {
        balance > 0.005 -> {
            Text(stringResource(R.string.payee_owes_you), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AmountText(viewModel.formatAmount(balance), tone = AmountTone.INCOME, style = style)
        }
        balance < -0.005 -> {
            Text(stringResource(R.string.payee_you_owe), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AmountText(viewModel.formatAmount(-balance), tone = AmountTone.OVER, style = style)
        }
        else -> Text(stringResource(R.string.payee_settled), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun pluralStringResource(id: Int, count: Int, vararg args: Any): String =
    androidx.compose.ui.platform.LocalContext.current.resources.getQuantityString(id, count, *args)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PayeeDetailScreen(viewModel: ExpenseViewModel, party: Payee, all: List<TransactionWithDetails>, onBack: () -> Unit) {
    val today = remember { LocalDate.now() }
    val lines = remember(all, party.id) { payeeLines(all, party.id) }
    val firstDate = lines.lastOrNull()?.date
    var period by remember { mutableStateOf(PayeePeriod.TWELVE_MONTHS) }
    var custom by remember { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }
    var periodMenu by remember { mutableStateOf(false) }
    var showCustom by remember { mutableStateOf(false) }
    var flowFilter by remember { mutableStateOf<PayeeFlow?>(null) }

    val (start, end) = if (period == PayeePeriod.CUSTOM && custom != null) custom!! else period.range(today, firstDate)
    val inPeriod = lines.filter { !it.date.isBefore(start) && !it.date.isAfter(end) }
    val openingAt = party.opening + lines.filter { it.date.isBefore(start) }.sumOf { it.effect }
    val closing = openingAt + inPeriod.sumOf { it.effect }
    val balanceNow = party.opening + lines.sumOf { it.effect }
    fun total(f: PayeeFlow) = inPeriod.filter { it.flow == f }.sumOf { it.amount }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(party.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, stringResource(R.string.btn_back)) } }
        )
    }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.payee_balance_today), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(stringResource(R.string.payee_balance_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End) { BalanceText(viewModel, balanceNow, MaterialTheme.typography.headlineSmall) }
                    }
                }
            }
            item {
                Box {
                    OutlinedButton(onClick = { periodMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.DateRange, null); Spacer(Modifier.width(8.dp))
                        Text(stringResource(period.labelRes) + " · " + start.format(dayFmt) + " – " + end.format(dayFmt), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = periodMenu, onDismissRequest = { periodMenu = false }) {
                        PayeePeriod.values().forEach { p ->
                            DropdownMenuItem(text = { Text(stringResource(p.labelRes)) }, onClick = {
                                periodMenu = false
                                if (p == PayeePeriod.CUSTOM) showCustom = true else period = p
                            })
                        }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(stringResource(R.string.payee_opening), viewModel.formatAmount(abs(openingAt)), Modifier.weight(1f), if (openingAt < -0.005) AmountTone.OVER else AmountTone.NEUTRAL,
                        sub = stringResource(if (openingAt < -0.005) R.string.payee_you_owe else if (openingAt > 0.005) R.string.payee_owes_you else R.string.payee_settled))
                    StatTile(stringResource(R.string.payee_closing), viewModel.formatAmount(abs(closing)), Modifier.weight(1f), if (closing < -0.005) AmountTone.OVER else AmountTone.NEUTRAL,
                        sub = stringResource(if (closing < -0.005) R.string.payee_you_owe else if (closing > 0.005) R.string.payee_owes_you else R.string.payee_settled))
                }
            }
            item {
                val flows = listOf(
                    Triple(PayeeFlow.BILLED_TO, R.string.payee_flow_billed_to, AmountTone.INCOME),
                    Triple(PayeeFlow.RECEIVED_FROM, R.string.payee_flow_received_from, AmountTone.TRANSFER),
                    Triple(PayeeFlow.BILLED_BY, R.string.payee_flow_billed_by, AmountTone.OVER),
                    Triple(PayeeFlow.PAID_TO, R.string.payee_flow_paid_to, AmountTone.TRANSFER)
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    flows.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { (f, label, tone) ->
                                val n = inPeriod.count { it.flow == f }
                                StatTile(
                                    stringResource(label), viewModel.formatAmount(total(f)), Modifier.weight(1f), tone,
                                    sub = pluralStringResource(R.plurals.payee_entries, n, n) + if (flowFilter == f) " · " + stringResource(R.string.payee_filtered) else "",
                                    onClick = { flowFilter = if (flowFilter == f) null else f }
                                )
                            }
                        }
                    }
                }
            }

            val byCategory = inPeriod.filter { it.line.categoryName != null }.groupBy { it.line.categoryName!! to it.line.categoryType }
                .map { (k, l) -> Triple(k.first, k.second, l.sumOf { it.amount }) }.sortedByDescending { it.third }
            if (byCategory.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.payee_by_category)) }
                items(byCategory, key = { "c:${it.first}:${it.second}" }) { (name, type, amt) ->
                    AmountLine(name, viewModel.formatAmount(amt), tone = if (type == "income") AmountTone.INCOME else AmountTone.OVER)
                }
            }
            val months = generateSequence(YearMonth.from(start)) { it.plusMonths(1) }.takeWhile { !it.isAfter(YearMonth.from(end)) }.toList()
            if (months.size > 1 && inPeriod.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.payee_by_month)) }
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Row {
                                Text(stringResource(R.string.payee_col_month), Modifier.weight(1.1f), style = MaterialTheme.typography.labelSmall)
                                Text(stringResource(R.string.payee_col_up), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                                Text(stringResource(R.string.payee_col_down), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                                Text(stringResource(R.string.payee_col_balance), Modifier.weight(1.1f), style = MaterialTheme.typography.labelSmall)
                            }
                            data class MonthRow(val month: YearMonth, val up: Double, val down: Double, val balance: Double)
                            val monthRows = months.runningFold(MonthRow(months.first().minusMonths(1), 0.0, 0.0, openingAt)) { prev, m ->
                                val ml = inPeriod.filter { YearMonth.from(it.date) == m }
                                val up = ml.filter { it.effect > 0 }.sumOf { it.effect }
                                val down = ml.filter { it.effect < 0 }.sumOf { -it.effect }
                                MonthRow(m, up, down, prev.balance + up - down)
                            }.drop(1).reversed()
                            monthRows.forEach { r ->
                                Row(Modifier.padding(vertical = 3.dp)) {
                                    Text(r.month.format(DateTimeFormatter.ofPattern("MMM yy")), Modifier.weight(1.1f), style = MaterialTheme.typography.bodySmall)
                                    AmountText(viewModel.formatAmount(r.up), Modifier.weight(1f), AmountTone.INCOME, MaterialTheme.typography.bodySmall)
                                    AmountText(viewModel.formatAmount(r.down), Modifier.weight(1f), AmountTone.OVER, MaterialTheme.typography.bodySmall)
                                    AmountText(viewModel.formatAmount(r.balance), Modifier.weight(1.1f), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Text(stringResource(R.string.payee_month_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }

            val shown = inPeriod.filter { flowFilter == null || it.flow == flowFilter }
            item {
                SectionHeader(
                    stringResource(R.string.payee_lines, shown.size),
                    actionLabel = if (flowFilter != null) stringResource(R.string.payee_clear_filter) else null,
                    onAction = if (flowFilter != null) ({ flowFilter = null }) else null
                )
            }
            if (shown.isEmpty()) item {
                Text(stringResource(R.string.payee_no_lines), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            items(shown) { pl ->
                Column(Modifier.fillMaxWidth().clickable { viewModel.selectedTransactionDetail = pl.line }) {
                    Text(
                        stringResource(when (pl.flow) {
                            PayeeFlow.BILLED_TO -> R.string.payee_flow_billed_to
                            PayeeFlow.BILLED_BY -> R.string.payee_flow_billed_by
                            PayeeFlow.PAID_TO -> R.string.payee_flow_paid_to
                            PayeeFlow.RECEIVED_FROM -> R.string.payee_flow_received_from
                        }) + (pl.line.transaction.invoiceNumber?.let { " · #$it" } ?: ""),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TransactionRow(detail = pl.line, viewModel = viewModel, showTxnNumber = true)
                }
            }
        }
    }

    if (showCustom) {
        DateRangeFilterDialog(onDismiss = { showCustom = false }, onApply = { s, e ->
            val a = runCatching { LocalDate.parse(s) }.getOrNull(); val b = runCatching { LocalDate.parse(e) }.getOrNull()
            if (a != null && b != null) { custom = minOf(a, b) to maxOf(a, b); period = PayeePeriod.CUSTOM }
            showCustom = false
        })
    }
}
