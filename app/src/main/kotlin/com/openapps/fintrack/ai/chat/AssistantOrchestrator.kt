/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.chat

import com.openapps.fintrack.ai.llm.ChatRole
import com.openapps.fintrack.ai.llm.ChatTurn
import com.openapps.fintrack.ai.llm.GenerationParams
import com.openapps.fintrack.ai.llm.GenerationResult
import com.openapps.fintrack.ai.tools.FinanceCatalog
import com.openapps.fintrack.ai.tools.FinanceToolExecutor
import com.openapps.fintrack.ai.tools.FinanceTools
import com.openapps.fintrack.ai.tools.MiniJson
import com.openapps.fintrack.ai.tools.ToolCall
import com.openapps.fintrack.ai.tools.ToolCallGrammar
import com.openapps.fintrack.ai.tools.ToolResult

interface LlmBackend {
    val contextSize: Int
    suspend fun countTokens(turns: List<ChatTurn>): Int
    suspend fun generate(turns: List<ChatTurn>, params: GenerationParams, onText: (String) -> Unit = {}): GenerationResult
}

data class Exchange(val question: String, val answer: String)

enum class AssistantStage { READING_DATA_NAMES, CHOOSING_DATA, RUNNING_QUERIES, ANALYSING, WRITING_ANSWER }

sealed class AssistantEvent {
    data class Stage(val stage: AssistantStage) : AssistantEvent()
    data class Queried(val results: List<ToolResult>) : AssistantEvent()
    data class AnswerDelta(val text: String) : AssistantEvent()
}

sealed class MemoryProposal {
    data class Add(val fact: String) : MemoryProposal()
    data class Remove(val query: String, val matches: List<MemoryFact>) : MemoryProposal()
}

sealed class AssistantOutcome {
    data class Answered(
        val answer: String,
        val results: List<ToolResult>,
        val unverifiedNumbers: List<String>,
        val toolCallJson: String? = null,
        val proposals: List<MemoryProposal> = emptyList()
    ) : AssistantOutcome()
    data class Cancelled(val partial: String, val results: List<ToolResult>) : AssistantOutcome()
    data class Failed(val message: String) : AssistantOutcome()
}

class AssistantOrchestrator(
    private val llm: LlmBackend,
    private val loadCatalog: suspend () -> FinanceCatalog,
    private val executorFor: (FinanceCatalog) -> FinanceToolExecutor,
    private val deepAnalysis: () -> Boolean = { false },
    private val findFacts: suspend (String) -> List<MemoryFact> = { emptyList() }
) {
    companion object {
        const val MAX_HISTORY = 4
        private const val ROUTER_TOKENS = 160
        private const val ANSWER_TOKENS = 450
        private const val DEEP_ANSWER_TOKENS = 1800
        private const val MAX_FACTS_CHARS = 6000
    }

    suspend fun ask(question: String, history: List<Exchange>, emit: (AssistantEvent) -> Unit): AssistantOutcome {
        emit(AssistantEvent.Stage(AssistantStage.READING_DATA_NAMES))
        val catalog = loadCatalog()
        val system = AssistantPrompt.system(catalog)
        val grammar = ToolCallGrammar.build(catalog)

        emit(AssistantEvent.Stage(AssistantStage.CHOOSING_DATA))
        val (base, baseTokens) = fitHistory(system, history, question)
        val routing = llm.generate(
            base,
            GenerationParams(maxTokens = ROUTER_TOKENS, temperature = 0f, grammar = grammar),
            onText = {}
        )
        val callsText = when (routing) {
            is GenerationResult.Done -> routing.text
            is GenerationResult.Cancelled -> return AssistantOutcome.Cancelled("", emptyList())
            is GenerationResult.PromptTooLong -> return AssistantOutcome.Failed("The question and history are too long for the model. Clear the chat and try again.")
            is GenerationResult.Failed -> return AssistantOutcome.Failed(routing.message)
        }
        val calls = try { FinanceTools.parseCalls(callsText) } catch (_: Exception) { emptyList() }
            .ifEmpty { listOf(ToolCall("none", emptyMap())) }

        val proposals = calls.filter { it.name in FinanceTools.MEMORY_TOOLS }.mapNotNull { c ->
            val text = c.str("fact") ?: return@mapNotNull null
            when (c.name) {
                "remember" -> AssistantMemory.cleanFact(text).takeIf { it.isNotEmpty() }?.let { MemoryProposal.Add(it) }
                else -> MemoryProposal.Remove(text, try { findFacts(text) } catch (_: Exception) { emptyList() })
            }
        }

        val dataCalls = calls.filter { it.name != "none" && it.name !in FinanceTools.MEMORY_TOOLS }
        if (dataCalls.isEmpty() && proposals.isNotEmpty()) {
            return AssistantOutcome.Answered(memoryReply(proposals), emptyList(), emptyList(), null, proposals)
        }
        val results: List<ToolResult>
        if (dataCalls.isNotEmpty()) {
            emit(AssistantEvent.Stage(AssistantStage.RUNNING_QUERIES))
            val exec = executorFor(catalog)
            results = dataCalls.map { exec.execute(it) }
            emit(AssistantEvent.Queried(results))
        } else {
            results = emptyList()
        }

        val callJson = if (calls.size == 1) calls[0].toJson() else MiniJson.stringify(calls.map { mapOf("tool" to it.name, "args" to it.args) })
        val dataCallJson = when {
            dataCalls.isEmpty() -> null
            dataCalls.size == 1 -> dataCalls[0].toJson()
            else -> MiniJson.stringify(dataCalls.map { mapOf("tool" to it.name, "args" to it.args) })
        }
        val facts = results.map { it.facts }
        val deep = deepAnalysis() && dataCalls.any { it.name in FinanceTools.ANALYTICAL }
        val answerTokens = if (deep) DEEP_ANSWER_TOKENS else ANSWER_TOKENS
        val factsBudget = if (baseTokens > 0) ((llm.contextSize - baseTokens - answerTokens - 250) * 3).coerceIn(800, MAX_FACTS_CHARS) else MAX_FACTS_CHARS
        val dataMsg = if (results.isEmpty()) AssistantPrompt.noDataMessage(question)
                      else AssistantPrompt.dataMessage(question, clip(facts, factsBudget))
        val answerTurns = base + ChatTurn(ChatRole.ASSISTANT, callJson) + ChatTurn(ChatRole.USER, dataMsg)
        emit(AssistantEvent.Stage(if (deep) AssistantStage.ANALYSING else AssistantStage.WRITING_ANSWER))

        val filter = ThinkFilter()
        val answer = llm.generate(
            answerTurns,
            GenerationParams(
                maxTokens = answerTokens,
                temperature = if (deep) 0.6f else 0.2f, topP = 0.9f, topK = if (deep) 20 else 40,
                enableThinking = deep
            ),
            onText = { chunk ->
                filter.feed(chunk).takeIf { it.isNotEmpty() }?.let {
                    if (deep) emit(AssistantEvent.Stage(AssistantStage.WRITING_ANSWER))
                    emit(AssistantEvent.AnswerDelta(it))
                }
            }
        )
        filter.flush().takeIf { it.isNotEmpty() }?.let { emit(AssistantEvent.AnswerDelta(it)) }

        return when (answer) {
            is GenerationResult.Done -> {
                val text = FinanceTools.stripThinking(answer.text).trim()
                val final = text.ifEmpty { results.joinToString("\n\n") { it.facts } }
                AssistantOutcome.Answered(final, results, NumberCheck.unsupported(final, facts + question + catalog.memoryFacts), dataCallJson, proposals)
            }
            is GenerationResult.Cancelled -> AssistantOutcome.Cancelled(FinanceTools.stripThinking(answer.partialText).trim(), results)
            is GenerationResult.PromptTooLong ->
                AssistantOutcome.Answered(results.joinToString("\n\n") { it.facts }, results, emptyList(), dataCallJson, proposals)
            is GenerationResult.Failed -> AssistantOutcome.Failed(answer.message)
        }
    }

    private fun memoryReply(proposals: List<MemoryProposal>): String = proposals.joinToString("\n") { p ->
        when (p) {
            is MemoryProposal.Add -> "Shall I remember this? Tap Save to keep it (you can edit it first)."
            is MemoryProposal.Remove ->
                if (p.matches.isEmpty()) "I couldn't find anything I remember about \"${p.query}\". You can see everything I remember under ⋮ → Memory."
                else "Here's what I remember about \"${p.query}\". Tap Forget on the ones to remove."
        }
    }.lines().distinct().joinToString("\n")

    private suspend fun fitHistory(system: String, history: List<Exchange>, question: String): Pair<List<ChatTurn>, Int> {
        var kept = history.takeLast(MAX_HISTORY)
        val reserve = (if (deepAnalysis()) DEEP_ANSWER_TOKENS else ANSWER_TOKENS) + 1600
        while (true) {
            val turns = buildList {
                add(ChatTurn(ChatRole.SYSTEM, system))
                kept.forEach {
                    add(ChatTurn(ChatRole.USER, it.question))
                    add(ChatTurn(ChatRole.ASSISTANT, it.answer))
                }
                add(ChatTurn(ChatRole.USER, question))
            }
            val n = llm.countTokens(turns)
            if (kept.isEmpty() || n in 0..(llm.contextSize - reserve)) return turns to n
            kept = kept.drop(1)
        }
    }

    private fun clip(facts: List<String>, budget: Int): List<String> {
        val per = budget / facts.size.coerceAtLeast(1)
        return facts.map { if (it.length <= per) it else it.take(per).substringBeforeLast('\n') + "\n(... list shortened)" }
    }
}

class ThinkFilter {
    private val buf = StringBuilder()
    private var state = 0

    fun feed(chunk: String): String {
        if (state == 2) return chunk
        buf.append(chunk)
        if (state == 0) {
            val t = buf.trimStart()
            if (t.isEmpty()) return ""
            if ("<think>".startsWith(t.take(7)) && t.length < 7) return ""
            if (t.startsWith("<think>")) state = 1 else { state = 2; return buf.toString().also { buf.clear() } }
        }
        val end = buf.indexOf("</think>")
        if (end < 0) return ""
        val rest = buf.substring(end + "</think>".length).trimStart()
        buf.clear()
        state = 2
        return rest
    }

    fun flush(): String = if (state == 2) buf.toString().also { buf.clear() } else ""
}

object NumberCheck {
    private val NUM = Regex("""\d[\d,]*(?:\.\d+)?""")

    private fun norm(s: String): String {
        var t = s.replace(",", "")
        if (t.contains('.')) t = t.trimEnd('0').trimEnd('.')
        return t
    }

    fun unsupported(answer: String, sources: List<String>): List<String> {
        val known = HashSet<String>()
        sources.forEach { src -> NUM.findAll(src).forEach { known += norm(it.value) } }
        return NUM.findAll(answer)
            .map { it.value.trimEnd(',', '.') }
            .filter { v -> norm(v).replace(".", "").trimStart('0').length >= 3 }
            .filter { v -> norm(v) !in known }
            .distinct()
            .toList()
    }
}
