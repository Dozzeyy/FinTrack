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

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private sealed class PickerRequest {
    class Date(val year: Int, val month0: Int, val day: Int, val onSet: (Any?, Int, Int, Int) -> Unit) : PickerRequest()
    class Time(val hour: Int, val minute: Int, val is24h: Boolean, val onSet: (Any?, Int, Int) -> Unit) : PickerRequest()
}

private object FinPickers {
    var request by mutableStateOf<PickerRequest?>(null)
}

class FinDatePickerDialog(
    @Suppress("UNUSED_PARAMETER") context: Context,
    private val onSet: (Any?, Int, Int, Int) -> Unit,
    private val year: Int,
    private val month0: Int,
    private val day: Int
) {
    fun show() { FinPickers.request = PickerRequest.Date(year, month0, day, onSet) }
}

class FinTimePickerDialog(
    @Suppress("UNUSED_PARAMETER") context: Context,
    private val onSet: (Any?, Int, Int) -> Unit,
    private val hour: Int,
    private val minute: Int,
    private val is24h: Boolean
) {
    fun show() { FinPickers.request = PickerRequest.Time(hour, minute, is24h, onSet) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinPickerHost() {
    when (val r = FinPickers.request) {
        is PickerRequest.Date -> {
            val initial = try { LocalDate.of(r.year, r.month0 + 1, r.day) } catch (e: Exception) { LocalDate.now() }
            val state = rememberDatePickerState(
                initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                initialDisplayMode = DisplayMode.Picker
            )
            DatePickerDialog(
                onDismissRequest = { FinPickers.request = null },
                confirmButton = {
                    TextButton(
                        onClick = {
                            state.selectedDateMillis?.let { ms ->
                                val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                                r.onSet(null, d.year, d.monthValue - 1, d.dayOfMonth)
                            }
                            FinPickers.request = null
                        },
                        enabled = state.selectedDateMillis != null
                    ) { Text(stringResource(R.string.btn_ok)) }
                },
                dismissButton = { TextButton(onClick = { FinPickers.request = null }) { Text(stringResource(R.string.btn_cancel)) } },
                shape = MaterialTheme.shapes.extraLarge
            ) {
                Column {
                    DatePicker(state = state, showModeToggle = true)
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            stringResource(R.string.picker_today) to LocalDate.now(),
                            stringResource(R.string.picker_yesterday) to LocalDate.now().minusDays(1)
                        ).forEach { (label, d) ->
                            AssistChip(
                                onClick = { r.onSet(null, d.year, d.monthValue - 1, d.dayOfMonth); FinPickers.request = null },
                                label = { Text(label) },
                                leadingIcon = { Icon(Icons.Default.EditCalendar, null, Modifier.size(16.dp)) }
                            )
                        }
                    }
                }
            }
        }
        is PickerRequest.Time -> {
            val state = rememberTimePickerState(initialHour = r.hour.coerceIn(0, 23), initialMinute = r.minute.coerceIn(0, 59), is24Hour = r.is24h)
            var typing by remember { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = { FinPickers.request = null },
                confirmButton = {
                    TextButton(onClick = { r.onSet(null, state.hour, state.minute); FinPickers.request = null }) { Text(stringResource(R.string.btn_ok)) }
                },
                dismissButton = { TextButton(onClick = { FinPickers.request = null }) { Text(stringResource(R.string.btn_cancel)) } },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (typing) TimeInput(state = state) else TimePicker(state = state)
                        IconButton(onClick = { typing = !typing }) {
                            Icon(if (typing) Icons.Default.Schedule else Icons.Default.Keyboard, stringResource(R.string.picker_switch_input))
                        }
                    }
                },
                shape = MaterialTheme.shapes.extraLarge
            )
        }
        null -> {}
    }
}
