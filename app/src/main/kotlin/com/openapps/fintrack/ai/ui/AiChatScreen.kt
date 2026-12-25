/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.openapps.fintrack.ai.ProposalState
import com.openapps.fintrack.ai.chat.AssistantMemory
import com.openapps.fintrack.ai.chat.MemoryFact
import com.openapps.fintrack.ai.chat.MemoryProposal
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import com.openapps.fintrack.ai.chat.QuickPrompts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.openapps.fintrack.ai.ChatMessage
import com.openapps.fintrack.ai.EngineState
import com.openapps.fintrack.ai.MessageRole
import com.openapps.fintrack.ai.MessageState
import com.openapps.fintrack.ai.chat.AssistantStage
import com.openapps.fintrack.ai.model.CatalogModel
import com.openapps.fintrack.ai.model.ModelCatalog
import com.openapps.fintrack.ai.tools.ResultTable
import com.openapps.fintrack.ai.tools.ToolResult
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiChatScreen(onBack: () -> Unit, vm: AiChatViewModel = hiltViewModel()) {
    val messages by vm.messages.collectAsState()
    val busy by vm.busy.collectAsState()
    val engine by vm.engineState.collectAsState()
    val download by vm.download.collectAsState()
    val installed by vm.installed.collectAsState()
    val importProgress by vm.importProgress.collectAsState()
    val notice by vm.notice.collectAsState()
    val deep by vm.deepAnalysis.collectAsState()
    val quickPrompts by vm.quickPrompts.collectAsState()
    val showQuick by vm.showQuickPrompts.collectAsState()
    var showQuickEditor by remember { mutableStateOf(false) }
    var showMemory by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val bubbleActions = remember(vm) {
        BubbleActions(
            onCopy = { copyToClipboard(context, it) },
            onRate = vm::rate,
            onRemember = vm::confirmRemember,
            onForget = vm::confirmForget,
            onDismiss = vm::dismissProposal
        )
    }

    var showModels by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.import(uri)
    }

    LaunchedEffect(Unit) { vm.onScreenShown() }
    LaunchedEffect(engine) { if (engine is EngineState.Idle) vm.manager.ensureLoaded() }
    LaunchedEffect(notice) { notice?.let { snackbar.showSnackbar(it); vm.consumeNotice() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("AI Assistant", style = MaterialTheme.typography.titleLarge)
                        Text(
                            when (val e = engine) {
                                is EngineState.Ready -> "${e.model} · on-device"
                                is EngineState.Loading -> "Loading ${e.model}…"
                                is EngineState.Error -> "Model error"
                                else -> "Private · runs on this phone"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "Menu") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Clear conversation") }, enabled = messages.isNotEmpty(),
                            onClick = { menuOpen = false; vm.clearChat() })
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text("Deep analysis")
                                    Text("Better advice on health questions; much slower", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            trailingIcon = { Checkbox(checked = deep, onCheckedChange = null) },
                            onClick = { vm.setDeepAnalysis(!deep) }
                        )
                        DropdownMenuItem(text = { Text("Quick prompts") }, onClick = { menuOpen = false; showQuickEditor = true })
                        DropdownMenuItem(text = { Text("Memory") }, onClick = { menuOpen = false; vm.refreshMemory(); showMemory = true })
                        DropdownMenuItem(text = { Text("Models") }, onClick = { menuOpen = false; showModels = true })
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
            when (val e = engine) {
                EngineState.Unsupported -> CenteredInfo(
                    "On-device AI isn't available on this phone",
                    "It needs a 64-bit ARM or x86-64 processor."
                )
                EngineState.NoModel -> ModelSetup(
                    vm = vm, download = download, importProgress = importProgress,
                    onImport = { importLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f)
                )
                is EngineState.Error -> Column(Modifier.weight(1f)) {
                    CenteredInfo("The model could not be loaded", e.message)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        OutlinedButton(onClick = { showModels = true }) { Text("Manage models") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { vm.manager.ensureLoaded() }) { Text("Retry") }
                    }
                }
                else -> {
                    ChatList(
                        messages = messages,
                        loading = engine is EngineState.Loading || engine is EngineState.Idle,
                        starters = quickPrompts,
                        onSuggestion = { if (!busy) vm.send(it) },
                        onEditStarters = { showQuickEditor = true },
                        actions = bubbleActions,
                        modifier = Modifier.weight(1f)
                    )
                    InputBar(
                        enabled = engine is EngineState.Ready,
                        busy = busy,
                        quickPrompts = if (showQuick && messages.isNotEmpty()) quickPrompts else emptyList(),
                        onEditQuickPrompts = { showQuickEditor = true },
                        onSend = vm::send,
                        onStop = vm::stop
                    )
                }
            }
        }
    }

    if (showMemory) {
        MemorySheet(vm = vm, onDismiss = { showMemory = false })
    }

    if (showQuickEditor) {
        QuickPromptsSheet(vm = vm, onDismiss = { showQuickEditor = false })
    }

    if (showModels) {
        ModelsSheet(
            vm = vm,
            installed = installed,
            download = download,
            importProgress = importProgress,
            onImport = { importLauncher.launch(arrayOf("*/*")) },
            onDismiss = { showModels = false }
        )
    }
}

@Composable
private fun ChatList(
    messages: List<ChatMessage>,
    loading: Boolean,
    starters: List<String>,
    onSuggestion: (String) -> Unit,
    onEditStarters: () -> Unit,
    actions: BubbleActions,
    modifier: Modifier
) {
    val listState = rememberLazyListState()
    val lastText = messages.lastOrNull()?.let { it.text.length + it.results.size } ?: 0
    LaunchedEffect(messages.size, lastText) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    if (messages.isEmpty()) {
        Column(
            modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))
            Icon(Icons.Default.AutoAwesome, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text("Ask about your money", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "Answers are computed from your FinTrack data on this phone. Nothing is sent to the internet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (loading) {
                Spacer(Modifier.height(20.dp))
                CircularProgressIndicator(Modifier.size(28.dp))
                Text("Loading the model…", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(24.dp))
            starters.forEach { s ->
                AssistChip(onClick = { if (!loading) onSuggestion(s) }, label = { Text(s) }, modifier = Modifier.padding(vertical = 2.dp))
            }
            TextButton(onClick = onEditStarters) {
                Icon(Icons.Default.Edit, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (starters.isEmpty()) "Add quick prompts" else "Customise quick prompts")
            }
        }
        return
    }

    LazyColumn(modifier.fillMaxWidth(), state = listState, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(messages, key = { it.id }) { m ->
            if (m.role == MessageRole.USER) UserBubble(m.text, actions) else AssistantBubble(m, actions)
        }
    }
}

private class BubbleActions(
    val onCopy: (String) -> Unit,
    val onRate: (Long, Boolean) -> Unit,
    val onRemember: (Long, Int, String) -> Unit,
    val onForget: (Long, Int, Long) -> Unit,
    val onDismiss: (Long, Int) -> Unit
)

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText("FinTrack AI", text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    cm.setPrimaryClip(clip)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

@Composable
private fun SmallAction(icon: ImageVector, description: String, tint: Color = MaterialTheme.colorScheme.outline, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
        Icon(icon, description, Modifier.size(16.dp), tint = tint)
    }
}

@Composable
private fun UserBubble(text: String, actions: BubbleActions) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp),
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            SelectionContainer {
                Text(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        SmallAction(Icons.Default.ContentCopy, "Copy message") { actions.onCopy(text) }
    }
}

@Composable
private fun AssistantBubble(m: ChatMessage, actions: BubbleActions) {
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp),
            modifier = Modifier.widthIn(max = 360.dp)
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (m.state == MessageState.STREAMING && m.text.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(stageLabel(m.stage), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    SelectionContainer {
                        Text(
                            m.text.ifEmpty { if (m.state == MessageState.CANCELLED) "(stopped)" else "" },
                            color = if (m.state == MessageState.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (m.state == MessageState.CANCELLED && m.text.isNotEmpty()) {
                    Text("(stopped)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
        }
        m.proposals.forEachIndexed { i, p ->
            if (p.status != ProposalState.Status.DISMISSED) {
                Spacer(Modifier.height(6.dp))
                ProposalCard(m.id, i, p, actions)
            }
        }
        if (m.unverifiedNumbers.isNotEmpty()) {
            Row(Modifier.padding(top = 4.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.WarningAmber, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(4.dp))
                Text(
                    "Couldn't match ${m.unverifiedNumbers.joinToString(", ")} to your data. Check the figures below.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error
                )
            }
        }
        m.results.filter { it.table != null && it.table.rows.isNotEmpty() || it.isError }.forEach { r ->
            Spacer(Modifier.height(6.dp))
            DataCard(r)
        }
        if (m.state != MessageState.STREAMING) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (m.text.isNotBlank()) SmallAction(Icons.Default.ContentCopy, "Copy answer") { actions.onCopy(m.text) }
                if (m.state == MessageState.DONE && m.toolCallJson != null) {
                    SmallAction(
                        if (m.rating == 1) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                        if (m.rating == 1) "Rated helpful (saved as example). Tap to undo" else "Answered well: learn this phrasing",
                        if (m.rating == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    ) { actions.onRate(m.id, true) }
                    SmallAction(
                        if (m.rating == -1) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
                        "Not helpful",
                        if (m.rating == -1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline
                    ) { actions.onRate(m.id, false) }
                    if (m.rating == 1) Text("Saved as an example", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                m.seconds?.let {
                    Text(String.format(Locale.US, "%.1f s", it), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun ProposalCard(msgId: Long, index: Int, p: ProposalState, actions: BubbleActions) {
    Card(
        Modifier.widthIn(max = 360.dp).fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(Modifier.padding(12.dp)) {
            when (val prop = p.proposal) {
                is MemoryProposal.Add -> when (p.status) {
                    ProposalState.Status.SAVED -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text("Remembered: ${p.savedText ?: prop.fact}", style = MaterialTheme.typography.bodySmall)
                    }
                    else -> {
                        var text by rememberSaveable(msgId, index) { mutableStateOf(prop.fact) }
                        Text("Remember this?", style = MaterialTheme.typography.labelLarge)
                        OutlinedTextField(
                            value = text,
                            onValueChange = { if (it.length <= AssistantMemory.MAX_FACT_CHARS) text = it },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            textStyle = MaterialTheme.typography.bodyMedium,
                            maxLines = 3
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { actions.onDismiss(msgId, index) }) { Text("Dismiss") }
                            Button(onClick = { actions.onRemember(msgId, index, text) }, enabled = text.isNotBlank()) { Text("Save") }
                        }
                    }
                }
                is MemoryProposal.Remove -> when {
                    p.status == ProposalState.Status.REMOVED -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text("Forgotten.", style = MaterialTheme.typography.bodySmall)
                    }
                    prop.matches.isEmpty() -> Text("Nothing matching \"${prop.query}\" is remembered.", style = MaterialTheme.typography.bodySmall)
                    else -> {
                        Text("Forget any of these?", style = MaterialTheme.typography.labelLarge)
                        prop.matches.forEach { f ->
                            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(f.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { actions.onForget(msgId, index, f.id) }) { Text("Forget") }
                            }
                        }
                        TextButton(onClick = { actions.onDismiss(msgId, index) }, modifier = Modifier.align(Alignment.End)) { Text("Keep all") }
                    }
                }
            }
        }
    }
}

private fun stageLabel(s: AssistantStage?) = when (s) {
    AssistantStage.READING_DATA_NAMES -> "Reading your categories and accounts…"
    AssistantStage.CHOOSING_DATA -> "Working out what to look up…"
    AssistantStage.RUNNING_QUERIES -> "Querying your data…"
    AssistantStage.ANALYSING -> "Analysing (deep analysis is on, this takes a while)…"
    AssistantStage.WRITING_ANSWER -> "Writing the answer…"
    null -> "Thinking…"
}

@Composable
private fun DataCard(r: ToolResult) {
    var open by rememberSaveable(r.title) { mutableStateOf(false) }
    Card(
        Modifier.widthIn(max = 360.dp).fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = CardDefaults.outlinedCardBorder()
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(if (r.isError) Icons.Default.WarningAmber else Icons.Default.TableChart, null, Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(r.title, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, if (open) "Hide data" else "Show data")
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp)) {
                if (r.isError) Text(r.facts, style = MaterialTheme.typography.bodySmall)
                r.table?.let { DataTable(it) }
            }
        }
    }
}

@Composable
private fun DataTable(t: ResultTable) {
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        val widths = t.columns.indices.map { c -> if (c == 0 || t.columns[c] == "Description") 150.dp else 100.dp }
        Row {
            t.columns.forEachIndexed { i, h ->
                Text(h, Modifier.width(widths[i]).padding(vertical = 4.dp), style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold, textAlign = if (i in t.numeric) TextAlign.End else TextAlign.Start)
            }
        }
        HorizontalDivider()
        t.rows.forEach { row ->
            Row {
                row.forEachIndexed { i, cell ->
                    Text(cell, Modifier.width(widths.getOrElse(i) { 100.dp }).padding(vertical = 3.dp),
                        style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        textAlign = if (i in t.numeric) TextAlign.End else TextAlign.Start)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InputBar(
    enabled: Boolean,
    busy: Boolean,
    quickPrompts: List<String>,
    onEditQuickPrompts: () -> Unit,
    onSend: (String) -> Unit,
    onStop: () -> Unit
) {
    var text by rememberSaveable { mutableStateOf("") }
    val send = { if (text.isNotBlank() && enabled && !busy) { onSend(text); text = "" } }
    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
        if (quickPrompts.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
            ) {
                items(quickPrompts) { p ->
                    val canSend = enabled && !busy
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .widthIn(max = 240.dp)
                            .combinedClickable(
                                onClick = { if (canSend) onSend(p) },
                                onLongClick = { text = p },
                                onClickLabel = "Ask",
                                onLongClickLabel = "Edit before asking"
                            )
                    ) {
                        Text(
                            p,
                            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = if (canSend) 1f else 0.5f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clickable(onClickLabel = "Customise quick prompts", onClick = onEditQuickPrompts)
                    ) {
                        Icon(Icons.Default.Edit, "Customise quick prompts", Modifier.padding(horizontal = 10.dp, vertical = 6.dp).size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= 500) text = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(if (enabled) "Ask about your finances…" else "Loading model…") },
                enabled = enabled,
                maxLines = 4,
                shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() })
            )
            Spacer(Modifier.width(8.dp))
            if (busy) {
                FilledIconButton(onClick = onStop) { Icon(Icons.Default.Stop, "Stop") }
            } else {
                FilledIconButton(onClick = send, enabled = enabled && text.isNotBlank()) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
            }
        }
    }
}

@Composable
private fun CenteredInfo(title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ModelSetup(vm: AiChatViewModel, download: DownloadUi?, importProgress: Float?, onImport: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Icon(Icons.Default.AutoAwesome, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(10.dp))
        Text("Set up the on-device assistant", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        PrivacyPoint("Your data never leaves this phone. The AI model runs offline.")
        PrivacyPoint("The model reads only what you ask about, through the same queries the app uses. It cannot change your data.")
        PrivacyPoint("The conversation is not saved, and it's wiped when FinTrack locks.")
        Spacer(Modifier.height(16.dp))
        Text("This phone has about ${String.format(Locale.US, "%.0f", vm.ramGb)} GB of RAM.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        DownloadChooser(vm, download)
        Spacer(Modifier.height(16.dp))
        ImportRow(importProgress, onImport)
    }
}

@Composable
private fun PrivacyPoint(text: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Icon(Icons.Default.Lock, null, Modifier.size(16.dp).padding(top = 2.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DownloadChooser(vm: AiChatViewModel, download: DownloadUi?) {
    var choice by rememberSaveable { mutableStateOf(vm.recommended.id) }
    var mobileData by rememberSaveable { mutableStateOf(false) }

    if (download != null && download.running) {
        DownloadProgress(download, onCancel = vm::cancelDownload)
        return
    }
    if (download?.phase == "failed") {
        Text(download.error ?: "Download failed", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
    }
    ModelCatalog.ALL.forEach { m ->
        val tooBig = vm.ramGb + 0.5 < m.minRamGb
        Row(
            Modifier.fillMaxWidth().clickable { choice = m.id }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.Top
        ) {
            RadioButton(selected = choice == m.id, onClick = { choice = m.id })
            Column(Modifier.weight(1f).padding(top = 10.dp)) {
                Text(m.displayName, fontWeight = FontWeight.SemiBold)
                Text("${m.sizeBytes / 1_000_000} MB download · ${m.license}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(m.description, style = MaterialTheme.typography.bodySmall)
                if (tooBig) Text("May be too large for this phone.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Allow mobile data", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = mobileData, onCheckedChange = { mobileData = it })
    }
    Text(
        "The file comes from huggingface.co. It's checked against a known SHA-256 checksum before it's used.",
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(10.dp))
    Button(onClick = { ModelCatalog.ALL.firstOrNull { it.id == choice }?.let { vm.startDownload(it, mobileData) } }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.Download, null)
        Spacer(Modifier.width(8.dp))
        Text("Download")
    }
}

@Composable
private fun DownloadProgress(d: DownloadUi, onCancel: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(d.model?.displayName ?: "Model", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            when (d.phase) {
                "queued" -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Waiting for a network connection${if (d.totalBytes == 0L) " (Wi-Fi unless mobile data is allowed)" else ""}…",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
                "verify" -> {
                    LinearProgressIndicator(progress = { d.progress }, modifier = Modifier.fillMaxWidth())
                    Text("Verifying the file…", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
                else -> {
                    LinearProgressIndicator(progress = { d.progress }, modifier = Modifier.fillMaxWidth())
                    Text("${d.doneBytes / 1_000_000} of ${d.totalBytes / 1_000_000} MB · continues in the background",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
            }
            TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End)) { Text("Cancel") }
        }
    }
}

@Composable
private fun ImportRow(importProgress: Float?, onImport: () -> Unit) {
    if (importProgress != null) {
        Text("Importing model file…", style = MaterialTheme.typography.bodySmall)
        LinearProgressIndicator(progress = { importProgress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
    } else {
        OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.FolderOpen, null)
            Spacer(Modifier.width(8.dp))
            Text("Import a .gguf file instead")
        }
        Text("Any GGUF chat model works. Models with tool-use training (Qwen3, Gemma, Llama 3.2) answer best.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelsSheet(
    vm: AiChatViewModel,
    installed: List<com.openapps.fintrack.ai.model.InstalledModel>,
    download: DownloadUi?,
    importProgress: Float?,
    onImport: () -> Unit,
    onDismiss: () -> Unit
) {
    var confirmDelete by remember { mutableStateOf<com.openapps.fintrack.ai.model.InstalledModel?>(null) }
    val selected = vm.selectedFile()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("Models", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            if (installed.isEmpty()) Text("No models installed.", style = MaterialTheme.typography.bodyMedium)
            installed.forEach { m ->
                Row(Modifier.fillMaxWidth().clickable { vm.select(m); onDismiss() }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (m.file.name == selected) Icons.Default.CheckCircle else Icons.Default.Memory, null,
                        tint = if (m.file.name == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.name, fontWeight = FontWeight.SemiBold)
                        Text("${m.sizeBytes / 1_000_000} MB · ${m.file.name}", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { confirmDelete = m }) { Icon(Icons.Default.DeleteOutline, "Delete") }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            NotesSearchSection(vm)
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("Get another model", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            val missing = ModelCatalog.ALL.filter { c -> installed.none { it.file.name == c.fileName } }
            if (missing.isNotEmpty() || download?.running == true) DownloadChooser(vm, download)
            Spacer(Modifier.height(12.dp))
            ImportRow(importProgress, onImport)
        }
    }
    confirmDelete?.let { m ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete ${m.name}?") },
            text = { Text("This frees ${m.sizeBytes / 1_000_000} MB. You can download it again later.") },
            confirmButton = { TextButton(onClick = { vm.delete(m); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun NotesSearchSection(vm: AiChatViewModel) {
    val has by vm.hasNotesModel.collectAsState()
    val dl by vm.embedderDownload.collectAsState()
    var mobileData by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val m = ModelCatalog.NOMIC_EMBED

    Text("Notes search by meaning", style = MaterialTheme.typography.titleSmall)
    Text(
        "Installed automatically with the chat model (Wi-Fi only unless you allowed mobile data). With it, \"home repairs\" also finds a note about \"kitchen tiles\"; " +
            "until it's installed, notes are searched by matching words. Runs in the same private sandbox.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(8.dp))
    when {
        has -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("${m.displayName} installed", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            IconButton(onClick = { confirm = true }) { Icon(Icons.Default.DeleteOutline, "Delete") }
        }
        dl != null && dl!!.running -> DownloadProgress(dl!!, onCancel = vm::cancelNotesModelDownload)
        else -> {
            if (dl?.phase == "failed") Text(dl?.error ?: "Download failed", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Allow mobile data", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(checked = mobileData, onCheckedChange = { mobileData = it })
            }
            OutlinedButton(onClick = { vm.downloadNotesModel(mobileData) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Download, null)
                Spacer(Modifier.width(8.dp))
                Text("Download (${m.sizeBytes / 1_000_000} MB, ${m.license})")
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete the notes search model?") },
            text = { Text("Notes will be searched by matching words only. You can download it again later.") },
            confirmButton = { TextButton(onClick = { vm.deleteNotesModel(); confirm = false }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickPromptsSheet(vm: AiChatViewModel, onDismiss: () -> Unit) {
    val prompts by vm.quickPrompts.collectAsState()
    val show by vm.showQuickPrompts.collectAsState()
    var editing by remember { mutableStateOf<Int?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("Quick prompts", style = MaterialTheme.typography.titleLarge)
            Text(
                "Shortcuts above the message box. Tap one to ask it; long-press to edit it before asking.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Show above the message box", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(checked = show, onCheckedChange = vm::setShowQuickPrompts)
            }
            HorizontalDivider()

            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                itemsIndexed(prompts, key = { _, p -> p }) { i, p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            p,
                            Modifier.weight(1f).clickable(onClickLabel = "Edit") { editing = i }.padding(vertical = 10.dp),
                            style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        IconButton(onClick = { vm.moveQuickPrompt(i, -1) }, enabled = i > 0) {
                            Icon(Icons.Default.KeyboardArrowUp, "Move up")
                        }
                        IconButton(onClick = { vm.moveQuickPrompt(i, 1) }, enabled = i < prompts.lastIndex) {
                            Icon(Icons.Default.KeyboardArrowDown, "Move down")
                        }
                        IconButton(onClick = { vm.deleteQuickPrompt(i) }) { Icon(Icons.Default.DeleteOutline, "Delete") }
                    }
                }
                if (prompts.isEmpty()) {
                    item {
                        Text("No quick prompts yet.", Modifier.padding(vertical = 16.dp),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { editing = -1 }, enabled = prompts.size < QuickPrompts.MAX_COUNT) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Add prompt")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { confirmReset = true }) { Text("Reset to defaults") }
            }
            if (prompts.size >= QuickPrompts.MAX_COUNT) {
                Text("You can keep up to ${QuickPrompts.MAX_COUNT} quick prompts.", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    editing?.let { index ->
        QuickPromptDialog(
            initial = prompts.getOrNull(index) ?: "",
            isNew = index < 0,
            onDismiss = { editing = null },
            onSave = { text ->
                if (index < 0) vm.addQuickPrompt(text) else vm.editQuickPrompt(index, text)
                editing = null
            }
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset quick prompts?") },
            text = { Text("Your list will be replaced with the default prompts.") },
            confirmButton = { TextButton(onClick = { vm.resetQuickPrompts(); confirmReset = false }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun QuickPromptDialog(initial: String, isNew: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New quick prompt" else "Edit quick prompt") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= QuickPrompts.MAX_LENGTH) text = it },
                    placeholder = { Text("e.g. How much did I spend on fuel this month?") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("${text.length}/${QuickPrompts.MAX_LENGTH}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.End).padding(top = 4.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemorySheet(vm: AiChatViewModel, onDismiss: () -> Unit) {
    val facts by vm.facts.collectAsState()
    val examples by vm.examples.collectAsState()
    var editing by remember { mutableStateOf<MemoryFact?>(null) }
    var adding by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Text("Memory", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Stored in your encrypted database (per profile) and included with every question. " +
                        "Say \"remember …\" or \"forget …\" in the chat, or edit here.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Facts (${facts.size}/${AssistantMemory.MAX_FACTS})", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { adding = true }, enabled = facts.size < AssistantMemory.MAX_FACTS) {
                        Icon(Icons.Default.Add, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Add")
                    }
                }
            }
            if (facts.isEmpty()) item {
                Text("Nothing remembered yet. Try: \"remember that my salary comes on the 1st\".", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
            }
            items(facts, key = { "f${it.id}" }) { f ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(f.text, Modifier.weight(1f).clickable(onClickLabel = "Edit") { editing = f }.padding(vertical = 10.dp),
                        style = MaterialTheme.typography.bodyMedium)
                    IconButton(onClick = { vm.deleteFact(f.id) }) { Icon(Icons.Default.DeleteOutline, "Delete fact") }
                }
            }
            item {
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("Learned phrasing (${examples.size})", style = MaterialTheme.typography.titleSmall)
                Text("Questions you rated 👍, with the lookup that answered them. Similar questions are handled the same way.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (examples.isEmpty()) item {
                Text("None yet: tap 👍 under a good answer.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
            }
            items(examples, key = { "e${it.id}" }) { e ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Text(e.question, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            com.openapps.fintrack.ai.tools.FinanceTools.parseCalls(e.toolCall).joinToString { it.name.replace('_', ' ') },
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { vm.deleteExample(e.id) }) { Icon(Icons.Default.DeleteOutline, "Delete example") }
                }
            }
            item {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { confirmClear = true }, enabled = facts.isNotEmpty() || examples.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                    Text("Clear all memory")
                }
            }
        }
    }

    if (adding || editing != null) {
        val f = editing
        QuickPromptLikeDialog(
            title = if (f == null) "New fact" else "Edit fact",
            initial = f?.text ?: "",
            placeholder = "e.g. Ravi is my brother",
            maxLength = AssistantMemory.MAX_FACT_CHARS,
            onDismiss = { adding = false; editing = null },
            onSave = { text ->
                if (f == null) vm.addFact(text) else vm.updateFact(f.id, text)
                adding = false; editing = null
            }
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all memory?") },
            text = { Text("All remembered facts and learned phrasing will be deleted from this profile.") },
            confirmButton = { TextButton(onClick = { vm.clearMemory(); confirmClear = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun QuickPromptLikeDialog(title: String, initial: String, placeholder: String, maxLength: Int, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= maxLength) text = it },
                placeholder = { Text(placeholder) },
                minLines = 2, maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text) }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
