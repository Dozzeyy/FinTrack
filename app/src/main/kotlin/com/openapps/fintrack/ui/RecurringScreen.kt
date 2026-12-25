/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.TemplateLegacy
import com.openapps.fintrack.domain.recurring.*
import com.openapps.fintrack.ui.theme.finColors
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val dayFmt = DateTimeFormatter.ofPattern("d MMM yyyy")

@Composable
internal fun repeatText(e: RecurringEntry): String {
    val f = e.frequency
    return when {
        f == 1 && e.unit == RepeatUnit.DAYS -> stringResource(R.string.label_daily)
        f == 1 && e.unit == RepeatUnit.WEEKS -> stringResource(R.string.label_weekly)
        f == 1 && e.unit == RepeatUnit.MONTHS -> stringResource(R.string.label_monthly)
        f == 3 && e.unit == RepeatUnit.MONTHS -> stringResource(R.string.label_quarterly)
        f == 6 && e.unit == RepeatUnit.MONTHS -> stringResource(R.string.label_half_yearly)
        f == 1 && e.unit == RepeatUnit.YEARS -> stringResource(R.string.label_yearly)
        else -> stringResource(R.string.rec_every_n, f, stringResource(unitLabel(e.unit)).lowercase())
    }
}

private fun unitLabel(u: RepeatUnit) = when (u) {
    RepeatUnit.DAYS -> R.string.label_unit_days
    RepeatUnit.WEEKS -> R.string.label_unit_weeks
    RepeatUnit.MONTHS -> R.string.label_unit_months
    RepeatUnit.YEARS -> R.string.label_unit_years
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecurringScreen(viewModel: ExpenseViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    val entries by viewModel.recurringEntries.collectAsState()
    val occurrences by viewModel.recurringOccurrences.collectAsState()
    val payloads by viewModel.templatePayloads.collectAsState()
    val templates by viewModel.getAllTemplates().collectAsState(initial = emptyList())
    val allTxns by viewModel.allTransactions.collectAsState(initial = emptyList())
    val today = remember { LocalDate.now() }
    var editing by remember { mutableStateOf<RecurringEntry?>(null) }
    var creating by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.reloadRecurring() }

    if (viewModel.selectedTransactionDetail != null) {
        BackHandler { viewModel.selectedTransactionDetail = null }
        AddTransactionScreen(viewModel = viewModel, onBack = { viewModel.selectedTransactionDetail = null }, onNavigate = onNavigate, readOnly = true)
        return
    }

    val handledBy = remember(occurrences) { occurrences.groupBy { it.recurringId }.mapValues { e -> e.value.map { it.dueDate }.toSet() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.rec_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.btn_back)) } },
                actions = { TextButton(onClick = { onNavigate("templates") }) { Text(stringResource(R.string.menu_templates)) } }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text(stringResource(R.string.rec_create)) }
            )
        }
    ) { padding ->
        if (entries.isEmpty()) {
            Box(Modifier.padding(padding).fillMaxSize()) {
                EmptyState(Icons.Default.EventRepeat, stringResource(R.string.rec_empty_title), stringResource(R.string.rec_empty_body))
            }
            return@Scaffold
        }
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                var out = 0.0; var inc = 0.0
                entries.filter { !it.stopped }.forEach { e ->
                    val p = payloads[e.templateId] ?: return@forEach
                    val m = p.baseTotal * RecurringSchedule.perMonth(e)
                    when (p.type.lowercase()) { "income" -> inc += m; "expense" -> out += m }
                }
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
                    Row(Modifier.padding(16.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.rec_monthly_out), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            AmountText(viewModel.formatAmount(out), tone = AmountTone.EXPENSE, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.rec_monthly_in), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            AmountText(viewModel.formatAmount(inc), tone = AmountTone.INCOME, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                        }
                    }
                }
            }
            items(entries.sortedWith(compareBy<RecurringEntry> { it.stopped }.thenBy { RecurringSchedule.nextDue(it, handledBy[it.id] ?: emptySet(), today) ?: LocalDate.MAX }), key = { it.id }) { e ->
                RecurringCard(
                    e, payloads[e.templateId], templates.find { it.id == e.templateId }, occurrences.filter { it.recurringId == e.id },
                    handledBy[e.id] ?: emptySet(), today, viewModel,
                    onEdit = { editing = e },
                    onOpenEntry = { headerId -> allTxns.find { it.transaction.id == headerId }?.let { viewModel.selectedTransactionDetail = it } }
                )
            }
        }
    }

    if (creating || editing != null) {
        RecurringEditor(
            initial = editing, templates = templates, payloads = payloads, viewModel = viewModel, today = today,
            onNewTemplate = { creating = false; editing = null; viewModel.editingTemplate = null; onNavigate("add_transaction_template") },
            onDismiss = { creating = false; editing = null }
        )
    }
}

@Composable
private fun RecurringCard(
    e: RecurringEntry,
    p: TemplatePayload?,
    template: TemplateLegacy?,
    occ: List<RecurringOccurrence>,
    handled: Set<LocalDate>,
    today: LocalDate,
    viewModel: ExpenseViewModel,
    onEdit: () -> Unit,
    onOpenEntry: (Int) -> Unit
) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var confirmCatchUp by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val pending = remember(e, handled, today) { RecurringSchedule.pending(e, handled, today) }
    val next = remember(e, handled, today) { RecurringSchedule.nextDue(e, handled, today) }
    val type = p?.type?.lowercase() ?: "expense"
    val icon: ImageVector = when (type) { "income" -> Icons.Default.SouthWest; "transfer" -> Icons.Default.SwapHoriz; else -> Icons.Default.NorthEast }
    val tone = when (type) { "income" -> AmountTone.INCOME; "transfer" -> AmountTone.TRANSFER; else -> AmountTone.EXPENSE }

    Card(Modifier.fillMaxWidth().clickable { expanded = !expanded }, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(icon, tint = tone.color())
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.name + if (e.stopped) " · " + stringResource(R.string.rec_stopped) else "", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(repeatText(e) + " · " + (template?.name ?: stringResource(R.string.rec_template_missing)),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                p?.let { AmountText(viewModel.formatAmount(it.baseTotal), tone = tone, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.a11y_show_options)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (!e.stopped && next != null && p != null) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.rec_record_now, next.format(dayFmt))) }, leadingIcon = { Icon(Icons.Default.Check, null) }, onClick = {
                                menu = false
                                viewModel.recordRecurringOccurrence(e, next) { ok -> showMessage(context, context.getString(if (ok) R.string.rec_recorded else R.string.rec_record_failed)) }
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.rec_skip, next.format(dayFmt))) }, leadingIcon = { Icon(Icons.Default.SkipNext, null) }, onClick = {
                                menu = false; viewModel.skipRecurringOccurrence(e, next)
                            })
                        }
                        DropdownMenuItem(text = { Text(stringResource(R.string.btn_edit)) }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menu = false; onEdit() })
                        DropdownMenuItem(
                            text = { Text(stringResource(if (e.stopped) R.string.rec_resume else R.string.rec_stop)) },
                            leadingIcon = { Icon(if (e.stopped) Icons.Default.PlayArrow else Icons.Default.Pause, null) },
                            onClick = { menu = false; viewModel.setRecurringStopped(e, !e.stopped) }
                        )
                        DropdownMenuItem(text = { Text(stringResource(R.string.btn_delete)) }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { menu = false; confirmDelete = true })
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (e.stopped) {
                        Text(stringResource(R.string.rec_stopped_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (next == null) {
                        Text(stringResource(R.string.rec_ended), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        val days = ChronoUnit.DAYS.between(today, next)
                        Text(
                            when {
                                days < 0 -> stringResource(R.string.rec_overdue_since, next.format(dayFmt))
                                days == 0L -> stringResource(R.string.rec_due_today)
                                else -> stringResource(R.string.rec_next_in, next.format(dayFmt), days.toInt())
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (days < 0) MaterialTheme.finColors.over else if (days <= 3) MaterialTheme.finColors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (days <= 3) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                    if (p == null) Text(stringResource(R.string.rec_template_missing_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.finColors.over)
                }
                Text(stringResource(R.string.label_auto_record), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(6.dp))
                Switch(checked = e.autoRecord, onCheckedChange = { viewModel.setRecurringAutoRecord(e, it) }, enabled = !e.stopped)
            }
            if (pending.isNotEmpty() && !e.stopped && p != null) {
                Spacer(Modifier.height(6.dp))
                FilledTonalButton(onClick = { confirmCatchUp = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.History, null); Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.btn_catchup_missing_entries, pending.size))
                }
            }
            if (expanded) {
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                p?.let { pl ->
                    Text(stringResource(R.string.rec_records), style = MaterialTheme.typography.labelLarge)
                    Text(
                        listOfNotNull(pl.note, pl.merchant, pl.subName?.let { stringResource(R.string.label_subscription) + ": " + it }).joinToString(" · ").ifBlank { "—" },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                }
                val upcoming = RecurringSchedule.upcoming(e, handled, today, today.plusYears(2)).take(5)
                if (upcoming.isNotEmpty() && !e.stopped) {
                    Text(stringResource(R.string.rec_upcoming), style = MaterialTheme.typography.labelLarge)
                    upcoming.forEach { d -> Text("• " + d.format(dayFmt), style = MaterialTheme.typography.bodySmall) }
                    Spacer(Modifier.height(8.dp))
                }
                Text(stringResource(R.string.rec_history), style = MaterialTheme.typography.labelLarge)
                val hist = occ.sortedByDescending { it.dueDate }
                if (hist.isEmpty()) Text(stringResource(R.string.msg_no_payments_recorded), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                hist.take(24).forEach { o ->
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = o.headerId != null) { o.headerId?.let(onOpenEntry) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(if (o.status == OccurrenceStatus.RECORDED) Icons.Default.CheckCircle else Icons.Default.SkipNext, null,
                            tint = if (o.status == OccurrenceStatus.RECORDED) MaterialTheme.finColors.onTrack else MaterialTheme.colorScheme.outline, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(o.dueDate.format(dayFmt), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(if (o.status == OccurrenceStatus.RECORDED) R.string.rec_status_recorded else R.string.rec_status_skipped),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    if (confirmCatchUp) {
        AlertDialog(
            onDismissRequest = { confirmCatchUp = false },
            title = { Text(stringResource(R.string.title_catchup_missing_entries)) },
            text = {
                Column {
                    Text(stringResource(R.string.msg_catchup_missing_entries, pending.size, e.name))
                    Spacer(Modifier.height(6.dp))
                    Text(pending.take(12).joinToString(", ") { it.format(DateTimeFormatter.ofPattern("d MMM")) } + if (pending.size > 12) "…" else "",
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    confirmCatchUp = false
                    viewModel.catchUpRecurring(e) { n -> showMessage(context, context.getString(R.string.msg_recorded_n_entries, n)) }
                }) { Text(stringResource(R.string.btn_record)) }
            },
            dismissButton = { TextButton(onClick = { confirmCatchUp = false }) { Text(stringResource(R.string.btn_cancel)) } }
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.rec_delete_title)) },
            text = { Text(stringResource(R.string.rec_delete_body, e.name)) },
            confirmButton = { Button(onClick = { confirmDelete = false; viewModel.deleteRecurring(e) }) { Text(stringResource(R.string.btn_delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.btn_cancel)) } }
        )
    }
}

private enum class RepeatPreset(val n: Int, val unit: RepeatUnit?, val label: Int) {
    DAILY(1, RepeatUnit.DAYS, R.string.label_daily),
    WEEKLY(1, RepeatUnit.WEEKS, R.string.label_weekly),
    FORTNIGHTLY(2, RepeatUnit.WEEKS, R.string.rec_fortnightly),
    MONTHLY(1, RepeatUnit.MONTHS, R.string.label_monthly),
    QUARTERLY(3, RepeatUnit.MONTHS, R.string.label_quarterly),
    HALF_YEARLY(6, RepeatUnit.MONTHS, R.string.label_half_yearly),
    YEARLY(1, RepeatUnit.YEARS, R.string.label_yearly),
    CUSTOM(0, null, R.string.label_custom);

    companion object {
        fun of(n: Int, u: RepeatUnit) = entries.firstOrNull { it.n == n && it.unit == u } ?: CUSTOM
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecurringEditor(
    initial: RecurringEntry?,
    templates: List<TemplateLegacy>,
    payloads: Map<Int, TemplatePayload>,
    viewModel: ExpenseViewModel,
    today: LocalDate,
    onNewTemplate: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var templateId by remember { mutableStateOf(initial?.templateId ?: templates.firstOrNull()?.id) }
    var preset by remember { mutableStateOf(initial?.let { RepeatPreset.of(it.frequency, it.unit) } ?: RepeatPreset.MONTHLY) }
    var customN by remember { mutableStateOf(initial?.frequency?.toString() ?: "1") }
    var customUnit by remember { mutableStateOf(initial?.unit ?: RepeatUnit.MONTHS) }
    var start by remember { mutableStateOf(initial?.startDate ?: today) }
    var endMode by remember { mutableStateOf(if (initial?.endDate != null) 1 else 0) }
    var endDate by remember { mutableStateOf(initial?.endDate ?: today.plusYears(1)) }
    var endCount by remember { mutableStateOf("12") }
    var time by remember { mutableStateOf(initial?.time ?: "09:00") }
    var auto by remember { mutableStateOf(initial?.autoRecord ?: true) }
    var templateMenu by remember { mutableStateOf(false) }
    var presetMenu by remember { mutableStateOf(false) }
    var unitMenu by remember { mutableStateOf(false) }

    val freqN = if (preset == RepeatPreset.CUSTOM) customN.toIntOrNull()?.coerceIn(1, 999) ?: 1 else preset.n
    val freqUnit = if (preset == RepeatPreset.CUSTOM) customUnit else preset.unit!!
    val draft = RecurringEntry(
        id = initial?.id ?: 0, name = name.trim(), templateId = templateId ?: 0, frequency = freqN, unit = freqUnit, startDate = start,
        endDate = null, time = time, autoRecord = auto, stopped = initial?.stopped ?: false
    ).let { d ->
        when (endMode) {
            1 -> d.copy(endDate = endDate)
            2 -> d.copy(endDate = RecurringSchedule.endAfter(d, endCount.toIntOrNull()?.coerceAtLeast(1) ?: 1))
            else -> d
        }
    }
    val pastDue = if (initial == null) RecurringSchedule.pending(draft, emptySet(), today).size else 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.rec_create else R.string.rec_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.rec_name)) }, placeholder = { Text(stringResource(R.string.rec_name_hint)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())

                Box {
                    OutlinedTextField(
                        value = templates.find { it.id == templateId }?.name ?: "", onValueChange = {}, readOnly = true,
                        label = { Text(stringResource(R.string.rec_template)) },
                        trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Box(Modifier.matchParentSize().clickable { templateMenu = true })
                    DropdownMenu(expanded = templateMenu, onDismissRequest = { templateMenu = false }) {
                        templates.forEach { t ->
                            val p = payloads[t.id]
                            DropdownMenuItem(
                                text = { Column { Text(t.name); p?.let { Text(it.type.replaceFirstChar { c -> c.uppercase() } + " · " + viewModel.formatAmount(it.baseTotal), style = MaterialTheme.typography.labelSmall) } } },
                                onClick = { templateId = t.id; if (name.isBlank()) name = t.name; templateMenu = false }
                            )
                        }
                        DropdownMenuItem(text = { Text(stringResource(R.string.rec_new_template)) }, leadingIcon = { Icon(Icons.Default.Add, null) }, onClick = { templateMenu = false; onNewTemplate() })
                    }
                }
                if (templates.isEmpty()) {
                    Text(stringResource(R.string.rec_no_templates), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = onNewTemplate) { Text(stringResource(R.string.rec_new_template)) }
                }

                Box {
                    OutlinedTextField(
                        value = stringResource(preset.label), onValueChange = {}, readOnly = true, label = { Text(stringResource(R.string.label_frequency)) },
                        trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) }, modifier = Modifier.fillMaxWidth()
                    )
                    Box(Modifier.matchParentSize().clickable { presetMenu = true })
                    DropdownMenu(expanded = presetMenu, onDismissRequest = { presetMenu = false }) {
                        RepeatPreset.entries.forEach { r -> DropdownMenuItem(text = { Text(stringResource(r.label)) }, onClick = { preset = r; presetMenu = false }) }
                    }
                }
                if (preset == RepeatPreset.CUSTOM) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.rec_every), modifier = Modifier.padding(end = 8.dp))
                        OutlinedTextField(customN, { customN = it.filter(Char::isDigit).take(3) }, singleLine = true, modifier = Modifier.width(80.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f)) {
                            OutlinedButton(onClick = { unitMenu = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(unitLabel(customUnit))) }
                            DropdownMenu(expanded = unitMenu, onDismissRequest = { unitMenu = false }) {
                                RepeatUnit.entries.forEach { u -> DropdownMenuItem(text = { Text(stringResource(unitLabel(u))) }, onClick = { customUnit = u; unitMenu = false }) }
                            }
                        }
                    }
                }

                OutlinedButton(onClick = {
                    FinDatePickerDialog(context, { _, y, m, d -> start = LocalDate.of(y, m + 1, d) }, start.year, start.monthValue - 1, start.dayOfMonth).show()
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.rec_first_date, start.format(dayFmt))) }
                OutlinedButton(onClick = {
                    val h = time.substringBefore(":").toIntOrNull() ?: 9; val mi = time.substringAfter(":").toIntOrNull() ?: 0
                    FinTimePickerDialog(context, { _, hh, mm -> time = String.format("%02d:%02d", hh, mm) }, h, mi, true).show()
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.rec_time, time)) }

                Text(stringResource(R.string.rec_ends), style = MaterialTheme.typography.labelLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(R.string.rec_end_never, R.string.rec_end_on, R.string.rec_end_after).forEachIndexed { i, l ->
                        SegmentedButton(selected = endMode == i, onClick = { endMode = i }, shape = SegmentedButtonDefaults.itemShape(i, 3)) { Text(stringResource(l), maxLines = 1) }
                    }
                }
                when (endMode) {
                    1 -> OutlinedButton(onClick = {
                        FinDatePickerDialog(context, { _, y, m, d -> endDate = LocalDate.of(y, m + 1, d) }, endDate.year, endDate.monthValue - 1, endDate.dayOfMonth).show()
                    }, modifier = Modifier.fillMaxWidth()) { Text(endDate.format(dayFmt)) }
                    2 -> OutlinedTextField(endCount, { endCount = it.filter(Char::isDigit).take(4) }, singleLine = true, label = { Text(stringResource(R.string.rec_times)) },
                        supportingText = { draft.endDate?.let { Text(stringResource(R.string.rec_last_on, it.format(dayFmt))) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.label_auto_record))
                        Text(stringResource(if (auto) R.string.rec_auto_on else R.string.rec_auto_off), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(auto, { auto = it })
                }
                if (pastDue > 0) {
                    Text(
                        stringResource(if (auto) R.string.rec_past_auto else R.string.rec_past_manual, pastDue),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.finColors.warning
                    )
                }
            }
        },
        confirmButton = {
            Button(enabled = name.isNotBlank() && templateId != null, onClick = {
                scope.launch {
                    viewModel.saveRecurring(draft)
                    if (draft.autoRecord) viewModel.autoRecordRecurring()
                    showMessage(context, context.getString(R.string.rec_saved))
                    onDismiss()
                }
            }) { Text(stringResource(R.string.btn_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } }
    )
}
