/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai

import android.content.Context
import android.util.Log
import com.openapps.fintrack.ai.chat.AssistantEvent
import com.openapps.fintrack.ai.chat.AssistantOrchestrator
import com.openapps.fintrack.ai.chat.AssistantOutcome
import com.openapps.fintrack.ai.chat.AssistantStage
import com.openapps.fintrack.ai.chat.Exchange
import com.openapps.fintrack.ai.chat.AssistantMemory
import com.openapps.fintrack.ai.chat.AssistantPrompt
import com.openapps.fintrack.ai.chat.MemoryProposal
import com.openapps.fintrack.ai.llm.ChatRole
import com.openapps.fintrack.ai.llm.ChatTurn
import com.openapps.fintrack.ai.llm.GenerationParams
import com.openapps.fintrack.ai.llm.RemoteLlmEngine
import com.openapps.fintrack.ai.llm.RemoteTextEmbedder
import com.openapps.fintrack.ai.tools.NoteIndex
import com.openapps.fintrack.ai.llm.ModelInfo
import com.openapps.fintrack.ai.model.InstalledModel
import com.openapps.fintrack.ai.model.ModelStore
import com.openapps.fintrack.ai.tools.FinanceToolExecutor
import com.openapps.fintrack.ai.tools.ToolResult
import com.openapps.fintrack.data.SecurityPurgeHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

object AiSessionEvents {
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    fun addLockListener(l: () -> Unit) { listeners.addIfAbsent(l) }
    fun notifyLocked() { listeners.forEach { runCatching { it() } } }
}

enum class MessageRole { USER, ASSISTANT }
enum class MessageState { STREAMING, DONE, CANCELLED, ERROR }

data class ChatMessage(
    val id: Long,
    val role: MessageRole,
    val text: String,
    val state: MessageState = MessageState.DONE,
    val stage: AssistantStage? = null,
    val results: List<ToolResult> = emptyList(),
    val unverifiedNumbers: List<String> = emptyList(),
    val seconds: Double? = null,
    val question: String? = null,
    val toolCallJson: String? = null,
    val proposals: List<ProposalState> = emptyList(),
    val rating: Int = 0
)

data class ProposalState(val proposal: MemoryProposal, val status: Status = Status.PENDING, val savedText: String? = null) {
    enum class Status { PENDING, SAVED, REMOVED, DISMISSED }
}

sealed class EngineState {
    data object NoModel : EngineState()
    data object Unsupported : EngineState()
    data object Idle : EngineState()
    data class Loading(val model: String) : EngineState()
    data class Ready(val model: String, val info: ModelInfo?) : EngineState()
    data class Error(val message: String) : EngineState()
}

@Singleton
class AiAssistantManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataSource: AndroidFinanceDataSource
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lifecycle = Mutex()
    val store = ModelStore(context)
    private val engine = RemoteLlmEngine(context)
    private val ids = AtomicLong(1)

    private val _engineState = MutableStateFlow<EngineState>(initialState())
    val engineState: StateFlow<EngineState> = _engineState.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private var askJob: Job? = null

    val memory = AssistantMemory(dataSource)

    private val _memoryVersion = MutableStateFlow(0)
    val memoryVersion: StateFlow<Int> = _memoryVersion.asStateFlow()

    private val noteIndex = NoteIndex()

    private val prefs get() = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    var deepAnalysis: Boolean
        get() = prefs.getBoolean(PREF_DEEP, false)
        set(v) { prefs.edit().putBoolean(PREF_DEEP, v).apply() }

    private fun currentEmbedder() = store.installedEmbedder()?.let { RemoteTextEmbedder(engine, it.file, it.catalog) }

    private val orchestrator = AssistantOrchestrator(
        llm = engine,
        loadCatalog = { dataSource.catalog() },
        executorFor = { catalog -> FinanceToolExecutor(dataSource, catalog, embedder = currentEmbedder(), noteIndex = noteIndex) },
        deepAnalysis = { deepAnalysis },
        findFacts = { memory.findFacts(it) }
    )

    private var prewarmJob: Job? = null

    init {
        SecurityPurgeHelper.addPurgeListener { onLocked() }
        AiSessionEvents.addLockListener { onLocked() }
    }

    private fun initialState(): EngineState = when {
        !isAbiSupported() -> EngineState.Unsupported
        store.selected() == null -> EngineState.NoModel
        else -> EngineState.Idle
    }

    private fun isAbiSupported() = android.os.Process.is64Bit()

    fun refresh() {
        if (engine.isLoaded && engine.loadedPath == store.selected()?.file?.absolutePath) return
        _engineState.value = initialState()
    }

    fun ensureLoaded() {
        dataSource.accessAllowed = true
        scope.launch {
            lifecycle.withLock {
                val model = store.selected() ?: run { _engineState.value = initialState(); return@withLock }
                if (engine.isLoaded && engine.loadedPath == model.file.absolutePath) {
                    _engineState.value = EngineState.Ready(model.name, engine.info)
                    return@withLock
                }
                load(model)
            }
        }
    }

    fun select(model: InstalledModel) {
        store.selectedFileName = model.file.name
        stop()
        scope.launch {
            lifecycle.withLock {
                clearMessages()
                load(model)
            }
        }
    }

    fun delete(model: InstalledModel) {
        scope.launch {
            lifecycle.withLock {
                if (engine.loadedPath == model.file.absolutePath) {
                    stop()
                    engine.unload()
                }
                store.delete(model)
                _engineState.value = initialState()
            }
        }
    }

    private suspend fun load(model: InstalledModel) {
        _engineState.value = EngineState.Loading(model.name)
        try {
            val ramGb = store.totalRamGb()
            val ctx = if (ramGb < 5.5) 4096 else 6144
            engine.load(model.file, ctx)
            _engineState.value = EngineState.Ready(model.name, engine.info)
            prewarm()
        } catch (e: Exception) {
            Log.e(TAG, "model load failed", e)
            _engineState.value = EngineState.Error(e.message ?: "The model could not be loaded")
        }
    }

    private fun prewarm() {
        prewarmJob?.cancel()
        prewarmJob = scope.launch {
            try {
                val system = AssistantPrompt.system(dataSource.catalog())
                engine.generate(
                    listOf(ChatTurn(ChatRole.SYSTEM, system), ChatTurn(ChatRole.USER, "Hi")),
                    GenerationParams(maxTokens = 1, temperature = 0f)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun ask(question: String) {
        val q = question.trim()
        if (q.isEmpty() || _busy.value) return
        dataSource.accessAllowed = true
        val history = completedExchanges()
        val userMsg = ChatMessage(ids.getAndIncrement(), MessageRole.USER, q)
        val botId = ids.getAndIncrement()
        _messages.update { it + userMsg + ChatMessage(botId, MessageRole.ASSISTANT, "", MessageState.STREAMING, AssistantStage.READING_DATA_NAMES) }
        _busy.value = true

        val warming = prewarmJob
        askJob = scope.launch {
            if (warming?.isActive == true) { engine.cancel(); warming.cancelAndJoin() }
            val started = System.nanoTime()
            try {
                if (!engine.isLoaded) {
                    lifecycle.withLock { store.selected()?.let { load(it) } }
                    if (!engine.isLoaded) {
                        updateBot(botId) { it.copy(text = "The AI model is not loaded.", state = MessageState.ERROR, stage = null) }
                        return@launch
                    }
                }
                val outcome = orchestrator.ask(q, history) { ev ->
                    when (ev) {
                        is AssistantEvent.Stage -> updateBot(botId) { it.copy(stage = ev.stage) }
                        is AssistantEvent.Queried -> updateBot(botId) { it.copy(results = ev.results) }
                        is AssistantEvent.AnswerDelta -> updateBot(botId) { it.copy(text = it.text + ev.text) }
                    }
                }
                val secs = (System.nanoTime() - started) / 1e9
                when (outcome) {
                    is AssistantOutcome.Answered -> updateBot(botId) {
                        it.copy(text = outcome.answer, state = MessageState.DONE, stage = null, results = outcome.results,
                            unverifiedNumbers = outcome.unverifiedNumbers, seconds = secs, question = q,
                            toolCallJson = outcome.toolCallJson, proposals = outcome.proposals.map { p -> ProposalState(p) })
                    }
                    is AssistantOutcome.Cancelled -> updateBot(botId) {
                        it.copy(text = outcome.partial, state = MessageState.CANCELLED, stage = null, results = outcome.results)
                    }
                    is AssistantOutcome.Failed -> updateBot(botId) {
                        it.copy(text = outcome.message, state = MessageState.ERROR, stage = null)
                    }
                }
            } catch (e: CancellationException) {
                updateBot(botId) { it.copy(state = MessageState.CANCELLED, stage = null) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "ask failed", e)
                updateBot(botId) { it.copy(text = "Something went wrong: ${e.message ?: e.javaClass.simpleName}", state = MessageState.ERROR, stage = null) }
            } finally {
                _busy.value = false
            }
        }
    }

    fun stop() {
        engine.cancel()
        askJob?.cancel()
    }

    fun clearChat() {
        stop()
        clearMessages()
        scope.launch { runCatching { engine.resetCache() } }
    }

    private fun clearMessages() { _messages.value = emptyList() }

    fun onLocked() {
        dataSource.accessAllowed = false
        prewarmJob?.cancel()
        stop()
        clearMessages()
        noteIndex.clear()
        scope.launch(Dispatchers.IO) {
            lifecycle.withLock { runCatching { engine.unload() } }
            _engineState.value = initialState()
        }
    }

    private fun completedExchanges(): List<Exchange> {
        val out = ArrayList<Exchange>()
        val msgs = _messages.value
        var i = 0
        while (i < msgs.size - 1) {
            val u = msgs[i]; val a = msgs[i + 1]
            if (u.role == MessageRole.USER && a.role == MessageRole.ASSISTANT && a.state == MessageState.DONE && a.text.isNotBlank()) {
                out += Exchange(u.question(), a.text)
                i += 2
            } else i++
        }
        return out
    }

    private fun ChatMessage.question() = text

    private fun updateBot(id: Long, f: (ChatMessage) -> ChatMessage) {
        _messages.update { list -> list.map { if (it.id == id) f(it) else it } }
    }

    private fun memoryChanged() {
        _memoryVersion.value += 1
        if (engine.isLoaded && !_busy.value) prewarm()
    }

    private fun updateProposal(msgId: Long, index: Int, f: (ProposalState) -> ProposalState) {
        updateBot(msgId) { m -> m.copy(proposals = m.proposals.mapIndexed { i, p -> if (i == index) f(p) else p }) }
    }

    fun confirmRemember(msgId: Long, index: Int, text: String) {
        scope.launch {
            try {
                val saved = memory.addFact(text)
                if (saved != null) {
                    updateProposal(msgId, index) { it.copy(status = ProposalState.Status.SAVED, savedText = saved.text) }
                    memoryChanged()
                } else {
                    updateBot(msgId) { it.copy(text = it.text + "\n\nMemory is full (${AssistantMemory.MAX_FACTS} facts). Remove some under ⋮ → Memory.") }
                }
            } catch (e: Exception) {
                Log.e(TAG, "remember failed", e)
            }
        }
    }

    fun confirmForget(msgId: Long, index: Int, factId: Long) {
        scope.launch {
            try {
                memory.deleteFact(factId)
                updateBot(msgId) { m ->
                    m.copy(proposals = m.proposals.mapIndexed { i, p ->
                        val r = p.proposal as? MemoryProposal.Remove
                        if (i != index || r == null) p
                        else {
                            val left = r.matches.filter { it.id != factId }
                            if (left.isEmpty()) p.copy(proposal = r.copy(matches = left), status = ProposalState.Status.REMOVED)
                            else p.copy(proposal = r.copy(matches = left))
                        }
                    })
                }
                memoryChanged()
            } catch (e: Exception) {
                Log.e(TAG, "forget failed", e)
            }
        }
    }

    fun dismissProposal(msgId: Long, index: Int) = updateProposal(msgId, index) { it.copy(status = ProposalState.Status.DISMISSED) }

    fun rate(msgId: Long, up: Boolean) {
        val msg = _messages.value.firstOrNull { it.id == msgId } ?: return
        val newRating = when {
            up && msg.rating == 1 -> 0
            !up && msg.rating == -1 -> 0
            up -> 1
            else -> -1
        }
        updateBot(msgId) { it.copy(rating = newRating) }
        val question = msg.question ?: return
        scope.launch {
            try {
                if (newRating == 1 && msg.toolCallJson != null) memory.saveExample(question, msg.toolCallJson)
                else memory.deleteExampleForQuestion(question)
                memoryChanged()
            } catch (e: Exception) {
                Log.e(TAG, "rating failed", e)
            }
        }
    }

    suspend fun facts() = memory.facts()
    suspend fun examples() = memory.examples()
    fun addFact(text: String) = scope.launch { runCatching { memory.addFact(text) }; memoryChanged() }
    fun updateFact(id: Long, text: String) = scope.launch { runCatching { memory.updateFact(id, text) }; memoryChanged() }
    fun deleteFact(id: Long) = scope.launch { runCatching { memory.deleteFact(id) }; memoryChanged() }
    fun deleteExample(id: Long) = scope.launch { runCatching { memory.deleteExample(id) }; memoryChanged() }
    fun clearMemory() = scope.launch { runCatching { memory.clearAll() }; memoryChanged() }

    fun hasNotesSearchModel(): Boolean = store.installedEmbedder() != null

    fun deleteNotesSearchModel() {
        store.installedEmbedder()?.let { m ->
            scope.launch {
                lifecycle.withLock {
                    stop()
                    engine.unload()
                    m.file.delete()
                    noteIndex.clear()
                    _engineState.value = initialState()
                }
            }
        }
    }

    private companion object {
        const val TAG = "AiAssistant"
        const val PREF_DEEP = "ai_deep_analysis"
    }
}
