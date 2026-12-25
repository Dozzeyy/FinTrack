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

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF2196F3),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E3A8A).copy(alpha = 0.4f),
    onPrimaryContainer = Color(0xFF93C5FD),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF121212),
    secondaryContainer = Color(0xFF262626),
    onSecondaryContainer = Color(0xFFE2E8F0),
    background = Color(0xFF121212),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF1E1E1E),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF2C2C2C),
    onSurfaceVariant = Color(0xFFCBD5E1),
    surfaceTint = Color(0xFF38BDF8),
    outline = Color(0xFF444444),
    outlineVariant = Color(0xFF333333),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E40AF),
    secondary = Color(0xFF0284C7),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color.Black,
    background = Color(0xFFF8FAFC),
    onBackground = Color.Black,
    surface = Color(0xFFFFFFFF),
    onSurface = Color.Black,
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color.Black,
    outline = Color(0xFF94A3B8),
    outlineVariant = Color(0xFFCBD5E1),
    error = Color(0xFFDC2626),
    onError = Color.White
)

private val OledDarkColorScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF0369A1).copy(alpha = 0.3f),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = Color(0xFF60A5FA),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF161B22),
    onSecondaryContainer = Color(0xFFE2E8F0),
    background = Color.Black,
    onBackground = Color(0xFFF0F6FC),
    surface = Color(0xFF0D1117),
    onSurface = Color(0xFFF0F6FC),
    surfaceVariant = Color(0xFF161B22),
    onSurfaceVariant = Color(0xFF8B949E),
    outline = Color(0xFF30363D),
    outlineVariant = Color(0xFF21262D),
    error = Color(0xFFF87171),
    onError = Color.Black
)

fun Color.lighten(factor: Float = 0.12f): Color {
    return Color(
        red = (red + (1f - red) * factor).coerceIn(0f, 1f),
        green = (green + (1f - green) * factor).coerceIn(0f, 1f),
        blue = (blue + (1f - blue) * factor).coerceIn(0f, 1f),
        alpha = alpha
    )
}

fun Color.darken(factor: Float = 0.12f): Color {
    return Color(
        red = (red * (1f - factor)).coerceIn(0f, 1f),
        green = (green * (1f - factor)).coerceIn(0f, 1f),
        blue = (blue * (1f - factor)).coerceIn(0f, 1f),
        alpha = alpha
    )
}

fun Color.blendOver(base: Color, alpha: Float): Color {
    val a = alpha.coerceIn(0f, 1f)
    return Color(
        red = (red * a + base.red * (1f - a)).coerceIn(0f, 1f),
        green = (green * a + base.green * (1f - a)).coerceIn(0f, 1f),
        blue = (blue * a + base.blue * (1f - a)).coerceIn(0f, 1f),
        alpha = 1f
    )
}

@Composable
fun FinTrackTheme(
    theme: String = "Dark",
    primaryColor: Int = 0xFF2196F3.toInt(),
    surfaceColor: Int = 0,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val mode = if (theme == "System") (if (systemDark) "Dark" else "Light") else theme
    val darkTheme = mode != "Light"
    val pColor = Color(primaryColor)
    
    val customScheme = when (mode) {
        "Light" -> {
            val defaultSurf = Color(0xFFFFFFFF)
            val customSurf = if (surfaceColor != 0) Color(surfaceColor) else defaultSurf
            val surfVariant = customSurf.darken(0.06f)
            val secContainer = customSurf.darken(0.04f)
            val primContainer = pColor.blendOver(customSurf, 0.12f)
            val bg = Color(0xFFF8FAFC)

            LightColorScheme.copy(
                primary = pColor,
                primaryContainer = primContainer,
                onPrimaryContainer = pColor,
                secondary = pColor.darken(0.2f),
                secondaryContainer = secContainer,
                onSecondaryContainer = Color.Black,
                background = bg,
                onBackground = Color.Black,
                surface = customSurf,
                onSurface = Color.Black,
                surfaceVariant = surfVariant,
                onSurfaceVariant = Color.Black,
                surfaceTint = Color.Transparent,
                surfaceContainer = customSurf,
                surfaceContainerHigh = customSurf,
                surfaceContainerHighest = customSurf,
                surfaceContainerLow = customSurf,
                surfaceContainerLowest = customSurf
            )
        }
        "OLED" -> {
            val defaultSurf = Color(0xFF0D1117)
            val customSurf = if (surfaceColor != 0) Color(surfaceColor) else defaultSurf
            val surfVariant = if (surfaceColor != 0) customSurf.lighten(0.12f) else Color(0xFF161B22)
            val secContainer = if (surfaceColor != 0) customSurf.lighten(0.08f) else Color(0xFF161B22)
            val primContainer = pColor.blendOver(customSurf, 0.25f)

            OledDarkColorScheme.copy(
                primary = pColor,
                primaryContainer = primContainer,
                onPrimaryContainer = Color(0xFFBAE6FD),
                secondary = pColor.lighten(0.3f),
                secondaryContainer = secContainer,
                onSecondaryContainer = Color(0xFFE2E8F0),
                background = Color.Black,
                onBackground = Color(0xFFF0F6FC),
                surface = customSurf,
                onSurface = Color(0xFFF0F6FC),
                surfaceVariant = surfVariant,
                onSurfaceVariant = Color(0xFF8B949E),
                surfaceTint = Color.Transparent,
                surfaceContainer = customSurf,
                surfaceContainerHigh = customSurf,
                surfaceContainerHighest = customSurf,
                surfaceContainerLow = customSurf,
                surfaceContainerLowest = customSurf
            )
        }
        else -> {
            val defaultSurf = Color(0xFF1E1E1E)
            val customSurf = if (surfaceColor != 0) Color(surfaceColor) else defaultSurf
            val surfVariant = customSurf.lighten(0.12f)
            val secContainer = customSurf.lighten(0.08f)
            val primContainer = pColor.blendOver(customSurf, 0.25f)
            val bg = Color(0xFF121212)

            DarkColorScheme.copy(
                primary = pColor,
                primaryContainer = primContainer,
                onPrimaryContainer = pColor.lighten(0.5f),
                secondary = pColor.lighten(0.3f),
                secondaryContainer = secContainer,
                onSecondaryContainer = Color(0xFFE2E8F0),
                background = bg,
                onBackground = Color(0xFFF8FAFC),
                surface = customSurf,
                onSurface = Color(0xFFF8FAFC),
                surfaceVariant = surfVariant,
                onSurfaceVariant = Color(0xFFCBD5E1),
                surfaceTint = Color.Transparent,
                surfaceContainer = customSurf,
                surfaceContainerHigh = customSurf,
                surfaceContainerHighest = customSurf,
                surfaceContainerLow = customSurf,
                surfaceContainerLowest = customSurf
            )
        }
    }

    val context = LocalContext.current
    val baseScheme = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        when {
            !darkTheme -> dynamicLightColorScheme(context)
            mode == "OLED" -> dynamicDarkColorScheme(context).copy(background = Color.Black, surface = Color(0xFF0D1117))
            else -> dynamicDarkColorScheme(context)
        }
    } else customScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as android.app.Activity).window
            @Suppress("DEPRECATION")
            window.statusBarColor = baseScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalFinColors provides if (darkTheme) DarkFinColors else LightFinColors) {
        MaterialTheme(
            colorScheme = baseScheme,
            typography = FinTypography,
            shapes = FinShapes,
            content = content
        )
    }
}
