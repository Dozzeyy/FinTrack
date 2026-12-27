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

package com.openapps.fintrack.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val touch = 48.dp
}

val FinShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

const val TABULAR_NUMS = "tnum"

private val base = Typography()

val FinTypography = Typography(
    displayLarge = base.displayLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR_NUMS),
    displayMedium = base.displayMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR_NUMS),
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR_NUMS),
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR_NUMS),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR_NUMS),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR_NUMS),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR_NUMS),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR_NUMS),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR_NUMS),
    bodyLarge = base.bodyLarge.copy(fontFeatureSettings = TABULAR_NUMS),
    bodyMedium = base.bodyMedium.copy(fontFeatureSettings = TABULAR_NUMS),
    bodySmall = base.bodySmall.copy(fontFeatureSettings = TABULAR_NUMS),
    labelLarge = base.labelLarge.copy(fontFeatureSettings = TABULAR_NUMS),
    labelMedium = base.labelMedium.copy(fontFeatureSettings = TABULAR_NUMS),
    labelSmall = base.labelSmall.copy(fontFeatureSettings = TABULAR_NUMS)
)

val HeroAmountStyle = TextStyle(fontSize = 44.sp, lineHeight = 52.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR_NUMS)

@Immutable
data class FinColors(
    val income: Color,
    val expense: Color,
    val transfer: Color,
    val warning: Color,
    val onTrack: Color,
    val over: Color,
    val muted: Color
)

val LightFinColors = FinColors(
    income = Color(0xFF15803D),
    expense = Color(0xFF1F2937),
    transfer = Color(0xFF2563EB),
    warning = Color(0xFFC2410C),
    onTrack = Color(0xFF15803D),
    over = Color(0xFFDC2626),
    muted = Color(0xFF64748B)
)

val DarkFinColors = FinColors(
    income = Color(0xFF4ADE80),
    expense = Color(0xFFF1F5F9),
    transfer = Color(0xFF60A5FA),
    warning = Color(0xFFFB923C),
    onTrack = Color(0xFF4ADE80),
    over = Color(0xFFF87171),
    muted = Color(0xFF94A3B8)
)

val LocalFinColors = staticCompositionLocalOf { DarkFinColors }

val MaterialTheme.finColors: FinColors
    @Composable @ReadOnlyComposable get() = LocalFinColors.current
