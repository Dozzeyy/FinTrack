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

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.FdDashboardItem
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FixedDepositsScreen(
    viewModel: ExpenseViewModel,
    onBack: () -> Unit,
    isEmbedded: Boolean = false
) {
    val fixedDeposits by viewModel.getFixedDeposits().collectAsState(initial = emptyList())

    Scaffold(
        topBar = {
            if (!isEmbedded) {
                TopAppBar(
                    title = { Text(stringResource(R.string.fd_title_dashboard)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.btn_back))
                        }
                    }
                )
            }
        }
    ) { padding ->
        val contentPadding = if (isEmbedded) PaddingValues(0.dp) else padding
        Column(modifier = Modifier.padding(contentPadding).fillMaxSize().padding(start = 16.dp, top = if (isEmbedded) 0.dp else 16.dp, end = 16.dp, bottom = 16.dp)) {
            if (fixedDeposits.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.fd_no_active_fds), style = MaterialTheme.typography.bodyLarge)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { FdMaturityTimeline(fixedDeposits, viewModel) }
                    items(fixedDeposits) { fd ->
                        FdCard(fd, viewModel)
                    }
                }
            }
        }
    }
}

@Composable
fun FdCard(fd: FdDashboardItem, viewModel: ExpenseViewModel) {
    val today = LocalDate.now()
    val maturityDate = try { LocalDate.parse(fd.maturityDate) } catch (e: Exception) { null }
    val daysLeft = if (maturityDate != null) ChronoUnit.DAYS.between(today, maturityDate) else null

    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = fd.accountName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = stringResource(R.string.fd_acc_last_4, fd.fdLast4 ?: "----"),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(stringResource(R.string.fd_minor_head, fd.minorHeadName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val maturityStr = fd.maturityDate ?: stringResource(R.string.fd_na)
                    val maturityText = if (daysLeft != null) stringResource(R.string.fd_maturity_days_left, maturityStr, daysLeft) else stringResource(R.string.fd_maturity_date, maturityStr)
                    Text(maturityText, style = MaterialTheme.typography.bodySmall)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.fd_initial, viewModel.formatAmount(fd.initialAmount)), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.fd_outstanding, viewModel.formatAmount(fd.outstandingAmount)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
fun FdMaturityTimeline(fds: List<FdDashboardItem>, viewModel: ExpenseViewModel) {
    val today = LocalDate.now()
    val dated = fds.mapNotNull { fd ->
        val d = try { fd.maturityDate?.let { LocalDate.parse(it.take(10)) } } catch (e: Exception) { null }
        d?.let { it to fd }
    }.sortedBy { it.first }
    if (dated.isEmpty()) return
    val soonTotal = dated.filter { !it.first.isBefore(today) && ChronoUnit.DAYS.between(today, it.first) <= 90 }.sumOf { it.second.outstandingAmount }
    Card(shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.fd_timeline_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (soonTotal > 0) {
                Text(stringResource(R.string.fd_timeline_next_90, viewModel.formatAmount(soonTotal)), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(8.dp))
            dated.forEachIndexed { i, (date, fd) ->
                val days = ChronoUnit.DAYS.between(today, date)
                val past = days < 0
                val soon = !past && days <= 90
                val dot = when { past -> MaterialTheme.colorScheme.outline; soon -> MaterialTheme.colorScheme.primary; else -> MaterialTheme.colorScheme.secondary }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    Box(Modifier.width(24.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                        if (i < dated.lastIndex) Box(Modifier.padding(top = 12.dp).width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                        Box(Modifier.padding(top = 4.dp).size(12.dp).clip(CircleShape).background(dot))
                    }
                    Column(Modifier.weight(1f).padding(start = 8.dp, bottom = 12.dp)) {
                        Text(
                            date.format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy")) + " · " +
                                if (past) stringResource(R.string.fd_timeline_matured) else stringResource(R.string.fd_timeline_days, days.toInt()),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (soon) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(fd.accountName + (fd.fdLast4?.let { " ••$it" } ?: ""), style = MaterialTheme.typography.bodyMedium)
                    }
                    AmountText(viewModel.formatAmount(fd.outstandingAmount), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                }
            }
        }
    }
}
