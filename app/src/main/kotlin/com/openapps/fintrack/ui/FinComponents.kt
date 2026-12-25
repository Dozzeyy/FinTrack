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

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.ui.theme.Spacing
import com.openapps.fintrack.ui.theme.TABULAR_NUMS
import com.openapps.fintrack.ui.theme.finColors
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

object AmountFormatInfo {
    @Volatile var decimalSeparator: Char = '.'
    @Volatile var decimalPlaces: Int = 2
}

enum class AmountTone { NEUTRAL, INCOME, EXPENSE, TRANSFER, WARNING, OVER, ON_TRACK }

@Composable
fun AmountTone.color(): Color = when (this) {
    AmountTone.NEUTRAL -> MaterialTheme.colorScheme.onSurface
    AmountTone.INCOME -> MaterialTheme.finColors.income
    AmountTone.EXPENSE -> MaterialTheme.finColors.expense
    AmountTone.TRANSFER -> MaterialTheme.finColors.transfer
    AmountTone.WARNING -> MaterialTheme.finColors.warning
    AmountTone.OVER -> MaterialTheme.finColors.over
    AmountTone.ON_TRACK -> MaterialTheme.finColors.onTrack
}

@Composable
fun AmountText(
    formatted: String,
    modifier: Modifier = Modifier,
    tone: AmountTone = AmountTone.NEUTRAL,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    sign: String = "",
    hidden: Boolean = false
) {
    val color = tone.color()
    val muted = MaterialTheme.finColors.muted
    val hiddenLabel = androidx.compose.ui.res.stringResource(com.openapps.fintrack.R.string.a11y_amount_hidden)
    if (hidden) {
        Text("••••", modifier = modifier.semantics { contentDescription = hiddenLabel }, style = style.copy(fontFeatureSettings = TABULAR_NUMS), color = color)
        return
    }
    val places = AmountFormatInfo.decimalPlaces
    val sep = if (places > 0) formatted.lastIndexOf(AmountFormatInfo.decimalSeparator) else -1
    val decimals = if (sep >= 0 && formatted.length - sep - 1 == places && formatted.substring(sep + 1).all { it.isDigit() }) sep else -1
    Text(
        buildAnnotatedString {
            append(sign)
            if (decimals < 0) append(formatted)
            else {
                append(formatted.substring(0, decimals))
                withStyle(SpanStyle(color = muted)) { append(formatted.substring(decimals)) }
            }
        },
        modifier = modifier,
        style = style.copy(fontFeatureSettings = TABULAR_NUMS),
        color = color
    )
}

@Composable
fun AmountLine(label: String, formatted: String, modifier: Modifier = Modifier, tone: AmountTone = AmountTone.NEUTRAL, sub: String? = null) {
    Row(modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AmountText(formatted, tone = tone, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = Spacing.l, bottom = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (actionLabel != null && onAction != null) TextButton(onClick = onAction) { Text(actionLabel) }
    }
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, tone: AmountTone = AmountTone.NEUTRAL, sub: String? = null, onClick: (() -> Unit)? = null) {
    val content: @Composable ColumnScope.() -> Unit = {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(Spacing.xs))
        AmountText(value, tone = tone, style = MaterialTheme.typography.titleLarge)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (onClick != null) {
        Card(onClick = onClick, modifier = modifier, shape = MaterialTheme.shapes.medium) { Column(Modifier.padding(Spacing.l), content = content) }
    } else {
        Card(modifier = modifier, shape = MaterialTheme.shapes.medium) { Column(Modifier.padding(Spacing.l), content = content) }
    }
}

@Composable
fun IconBadge(icon: ImageVector?, text: String? = null, tint: Color = MaterialTheme.colorScheme.primary, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        when {
            icon != null -> Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.55f))
            !text.isNullOrBlank() -> Text(text.take(2), color = tint, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(modifier.fillMaxWidth().padding(Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally) {
        IconBadge(icon, size = 72.dp)
        Spacer(Modifier.height(Spacing.l))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(Spacing.xs))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Spacing.l))
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun SkeletonBox(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "skeleton")
    val a by t.animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "skeletonAlpha")
    Box(modifier.clip(MaterialTheme.shapes.small).alpha(a).background(MaterialTheme.colorScheme.surfaceVariant))
}

@Composable
fun SkeletonList(rows: Int = 5, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        repeat(rows) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonBox(Modifier.size(40.dp).clip(CircleShape))
                Spacer(Modifier.width(Spacing.m))
                Column(Modifier.weight(1f)) {
                    SkeletonBox(Modifier.fillMaxWidth(0.6f).height(14.dp))
                    Spacer(Modifier.height(Spacing.xs))
                    SkeletonBox(Modifier.fillMaxWidth(0.35f).height(12.dp))
                }
                SkeletonBox(Modifier.width(64.dp).height(16.dp))
            }
        }
    }
}

class FinSnackbar(val host: SnackbarHostState, private val scope: CoroutineScope) {
    fun show(message: String) { scope.launch { host.currentSnackbarData?.dismiss(); host.showSnackbar(message, withDismissAction = true) } }

    fun showUndoable(message: String, undoLabel: String, onUndo: () -> Unit = {}, onCommit: () -> Unit) {
        scope.launch {
            host.currentSnackbarData?.dismiss()
            when (host.showSnackbar(message, actionLabel = undoLabel, duration = SnackbarDuration.Long)) {
                SnackbarResult.ActionPerformed -> onUndo()
                SnackbarResult.Dismissed -> onCommit()
            }
        }
    }
}

val LocalFinSnackbar = staticCompositionLocalOf<FinSnackbar?> { null }

object FinMessages {
    @Volatile internal var current: FinSnackbar? = null
}

fun showMessage(context: Context, text: CharSequence, long: Boolean = false) {
    val s = FinMessages.current
    if (s != null) s.show(text.toString())
    else Toast.makeText(context, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
}

@Composable
fun FinSnackbarRoot(content: @Composable () -> Unit) {
    val host = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val controller = remember(host, scope) { FinSnackbar(host, scope) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, controller) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> FinMessages.current = controller
                Lifecycle.Event.ON_PAUSE -> if (FinMessages.current === controller) FinMessages.current = null
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) FinMessages.current = controller
        onDispose { lifecycle.removeObserver(obs); if (FinMessages.current === controller) FinMessages.current = null }
    }
    var resumed by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val o = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) resumed = true
            if (e == Lifecycle.Event.ON_PAUSE) resumed = false
        }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o) }
    }
    CompositionLocalProvider(LocalFinSnackbar provides controller) {
        Box(Modifier.fillMaxSize()) {
            content()
            if (resumed) FinPickerHost()
            SnackbarHost(host, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(Spacing.s))
        }
    }
}

enum class QuickPeriod { THIS_MONTH, LAST_MONTH, THREE_MONTHS, YEAR }

fun QuickPeriod.range(today: LocalDate = LocalDate.now()): Pair<LocalDate, LocalDate> = when (this) {
    QuickPeriod.THIS_MONTH -> today.withDayOfMonth(1) to today.with(TemporalAdjusters.lastDayOfMonth())
    QuickPeriod.LAST_MONTH -> today.minusMonths(1).withDayOfMonth(1) to today.minusMonths(1).with(TemporalAdjusters.lastDayOfMonth())
    QuickPeriod.THREE_MONTHS -> today.minusMonths(2).withDayOfMonth(1) to today.with(TemporalAdjusters.lastDayOfMonth())
    QuickPeriod.YEAR -> today.minusMonths(11).withDayOfMonth(1) to today.with(TemporalAdjusters.lastDayOfMonth())
}

fun quickPeriodOf(start: String, end: String, today: LocalDate = LocalDate.now()): QuickPeriod? =
    QuickPeriod.values().firstOrNull { p -> p.range(today).let { it.first.toString() == start && it.second.toString() == end } }

@Composable
fun PeriodPicker(selected: QuickPeriod?, labels: Map<QuickPeriod, String>, onPick: (QuickPeriod) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.s), contentPadding = PaddingValues(vertical = Spacing.xs)) {
        items(QuickPeriod.values().toList()) { p ->
            FilterChip(selected = selected == p, onClick = { onPick(p) }, label = { Text(labels[p] ?: p.name) })
        }
    }
}

@Composable
fun ChartHeadline(text: String, tone: AmountTone = AmountTone.NEUTRAL, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier.padding(vertical = Spacing.xs), style = MaterialTheme.typography.titleSmall, color = tone.color())
}
