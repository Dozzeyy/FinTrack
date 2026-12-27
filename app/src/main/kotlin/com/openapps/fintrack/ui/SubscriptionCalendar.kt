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

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.ui.theme.Spacing
import com.openapps.fintrack.ui.theme.finColors
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

internal data class Renewal(val date: LocalDate, val name: String, val amount: Double, val paid: Boolean)

private fun stepFreq(d: LocalDate, n: Int, unit: String): LocalDate {
    val k = n.coerceAtLeast(1).toLong()
    return when (unit.uppercase()) {
        "DAYS", "DAY" -> d.plusDays(k)
        "WEEKS", "WEEK" -> d.plusWeeks(k)
        "YEARS", "YEAR" -> d.plusYears(k)
        else -> d.plusMonths(k)
    }
}

internal fun renewalsIn(month: YearMonth, subs: List<SubscriptionInfo>): List<Renewal> {
    val start = month.atDay(1)
    val end = month.atEndOfMonth()
    val out = ArrayList<Renewal>()
    subs.filter { !it.isStopped && !it.isDeleted }.forEach { s ->
        s.transactions.forEach { t ->
            val d = try { LocalDate.parse(t.transaction.date.take(10)) } catch (e: Exception) { null } ?: return@forEach
            if (!d.isBefore(start) && !d.isAfter(end)) out += Renewal(d, s.name, t.transaction.amount, paid = true)
        }
        if (s.frequencyUnit.equals("WHEN_NEEDED", ignoreCase = true)) return@forEach
        var d = s.nextDueDate
        var guard = 0
        while (!d.isAfter(end) && guard++ < 400) {
            if (!d.isBefore(start)) out += Renewal(d, s.name, s.amount, paid = false)
            d = stepFreq(d, s.frequency, s.frequencyUnit)
        }
    }
    return out.sortedBy { it.date }
}

@Composable
fun SubscriptionCalendarCard(subs: List<SubscriptionInfo>, viewModel: ExpenseViewModel) {
    var open by remember { mutableStateOf(false) }
    var month by remember { mutableStateOf(YearMonth.now()) }
    var picked by remember { mutableStateOf<LocalDate?>(null) }
    val recEntries by viewModel.recurringEntries.collectAsState()
    val recOcc by viewModel.recurringOccurrences.collectAsState()
    val recPayloads by viewModel.templatePayloads.collectAsState()
    val renewals = remember(subs, month, recEntries, recOcc, recPayloads) {
        val handled = recOcc.groupBy { it.recurringId }.mapValues { e -> e.value.filter { it.status == com.openapps.fintrack.domain.recurring.OccurrenceStatus.RECORDED }.map { it.dueDate }.toSet() }
        val scheduled = recEntries.filter { !it.stopped }.flatMap { e ->
            val p = recPayloads[e.templateId] ?: return@flatMap emptyList()
            if (p.type.equals("income", true)) return@flatMap emptyList()
            com.openapps.fintrack.domain.recurring.RecurringSchedule.dueDates(e, month.atDay(1), month.atEndOfMonth())
                .map { d -> Renewal(d, e.name, p.baseTotal, d in (handled[e.id] ?: emptySet())) }
        }
        (renewalsIn(month, subs) + scheduled).sortedBy { it.date }
    }
    val today = LocalDate.now()
    val dueTotal = renewals.filter { !it.paid }.sumOf { it.amount }
    val fin = MaterialTheme.finColors

    Card(Modifier.fillMaxWidth().padding(bottom = Spacing.s), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(Spacing.m)) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.sub_calendar_title), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.sub_calendar_summary, renewals.count { !it.paid }, viewModel.formatAmount(dueTotal)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            if (!open) return@Column
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { month = month.minusMonths(1); picked = null }) { Icon(Icons.Default.ChevronLeft, stringResource(R.string.a11y_previous_month)) }
                Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                IconButton(onClick = { month = month.plusMonths(1); picked = null }) { Icon(Icons.Default.ChevronRight, stringResource(R.string.a11y_next_month)) }
            }
            Row(Modifier.fillMaxWidth()) {
                DayOfWeek.values().forEach { d ->
                    Text(d.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val lead = month.atDay(1).dayOfWeek.value - 1
            val cells = lead + month.lengthOfMonth()
            val byDay = renewals.groupBy { it.date.dayOfMonth }
            for (w in 0 until (cells + 6) / 7) {
                Row(Modifier.fillMaxWidth()) {
                    for (c in 0 until 7) {
                        val day = w * 7 + c - lead + 1
                        Box(Modifier.weight(1f).heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                            if (day in 1..month.lengthOfMonth()) {
                                val date = month.atDay(day)
                                val rs = byDay[day].orEmpty()
                                val selected = picked == date
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.clip(CircleShape).clickable(enabled = rs.isNotEmpty()) { picked = if (selected) null else date }
                                        .then(if (selected) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                                        .padding(4.dp)
                                ) {
                                    Text(day.toString(), style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (date == today) FontWeight.Bold else FontWeight.Normal,
                                        color = if (date == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        rs.take(3).forEach { r ->
                                            val col = when { r.paid -> fin.onTrack; r.date.isBefore(today) -> fin.over; else -> MaterialTheme.colorScheme.primary }
                                            Box(Modifier.size(5.dp).clip(CircleShape).background(col))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m), modifier = Modifier.padding(top = Spacing.xs)) {
                Legend(fin.onTrack, stringResource(R.string.sub_calendar_paid))
                Legend(MaterialTheme.colorScheme.primary, stringResource(R.string.sub_calendar_due))
                Legend(fin.over, stringResource(R.string.forecast_overdue))
            }
            picked?.let { d ->
                HorizontalDivider(Modifier.padding(vertical = Spacing.s))
                Text(d.format(DateTimeFormatter.ofPattern("EEE, dd MMM")), style = MaterialTheme.typography.labelLarge)
                byDay[d.dayOfMonth].orEmpty().forEach { r ->
                    AmountLine(r.name, viewModel.formatAmount(r.amount),
                        tone = if (r.paid) AmountTone.ON_TRACK else AmountTone.NEUTRAL,
                        sub = stringResource(if (r.paid) R.string.sub_calendar_paid else R.string.sub_calendar_due))
                }
            }
        }
    }
}

@Composable
private fun Legend(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(c))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}
