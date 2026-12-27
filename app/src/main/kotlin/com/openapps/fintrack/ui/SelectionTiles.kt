/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.data.Account
import com.openapps.fintrack.data.Category
import com.openapps.fintrack.ui.theme.finColors

private val TILE_MIN = 100.dp

@Composable
fun SelectionTile(
    icon: String,
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    subtitle: String? = null,
    subtitleColor: Color = Color.Unspecified
) {
    OutlinedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 92.dp).semantics { this.selected = selected; role = Role.RadioButton },
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(icon, style = MaterialTheme.typography.titleLarge)
            Text(
                title, style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
            )
            if (subtitle != null) Text(
                subtitle, style = MaterialTheme.typography.labelSmall, color = if (subtitleColor == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else subtitleColor,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun GroupHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
}

@Composable
fun AccountTileGrid(
    accounts: List<Account>,
    selectedId: Int?,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    groupOf: ((Account) -> String?)? = null,
    balanceText: ((Account) -> Pair<String, Boolean>?)? = null,
    extraFirst: (@Composable () -> Unit)? = null
) {
    val fin = MaterialTheme.finColors
    val groups: List<Pair<String?, List<Account>>> =
        if (groupOf == null) listOf(null to accounts)
        else accounts.groupBy { groupOf(it) }.toList().let { g -> if (g.size <= 1) listOf(null to accounts) else g }
    LazyVerticalGrid(GridCells.Adaptive(TILE_MIN), modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (extraFirst != null) item { extraFirst() }
        groups.forEach { (group, list) ->
            if (group != null) item(span = { GridItemSpan(maxLineSpan) }) { GroupHeader(group) }
            items(list, key = { "a${it.id}" }) { a ->
                val bal = balanceText?.invoke(a)
                SelectionTile(
                    icon = a.icon ?: "🏦", title = a.name, selected = a.id == selectedId, onClick = { onPick(a.id) },
                    subtitle = bal?.first, subtitleColor = if (bal == null) Color.Unspecified else if (bal.second) fin.income else fin.over
                )
            }
        }
    }
}

@Composable
fun CategoryTileGrid(
    categories: List<Category>,
    selectedId: Int?,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    typeLabel: (String) -> String = { it.replaceFirstChar { c -> c.uppercase() } }
) {
    val groups = categories.groupBy { it.type.lowercase() }.toList()
    LazyVerticalGrid(GridCells.Adaptive(TILE_MIN), modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        groups.forEach { (type, list) ->
            if (groups.size > 1) item(span = { GridItemSpan(maxLineSpan) }) { GroupHeader(typeLabel(type)) }
            items(list, key = { "c${it.id}" }) { c ->
                SelectionTile(icon = c.icon ?: "📁", title = c.name, selected = c.id == selectedId, onClick = { onPick(c.id) })
            }
        }
    }
}
