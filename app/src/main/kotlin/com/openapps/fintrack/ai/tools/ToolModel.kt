/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.tools

import java.time.LocalDate

enum class ParamKind { PERIOD, MONTH, DATE, YEAR, CATEGORY, ACCOUNT, TAG, PARTY, TEXT, LONG_TEXT, ENUM, INT, NUMBER }

data class ParamSpec(
    val name: String,
    val kind: ParamKind,
    val help: String,
    val values: List<String> = emptyList()
)

data class ToolSpec(val name: String, val summary: String, val params: List<ParamSpec>)

data class ToolCall(val name: String, val args: Map<String, Any?>) {
    fun str(key: String): String? = (args[key] as? String)?.trim()?.takeIf { it.isNotEmpty() }
    fun int(key: String): Int? = when (val v = args[key]) {
        is Number -> v.toInt()
        is String -> v.trim().toIntOrNull()
        else -> null
    }
    fun num(key: String): Double? = when (val v = args[key]) {
        is Number -> v.toDouble()
        is String -> v.trim().toDoubleOrNull()
        else -> null
    }
    fun toJson(): String = MiniJson.stringify(mapOf("tool" to name, "args" to args))
}

data class NamedEntity(val id: Int, val name: String, val kind: String? = null)

data class FinanceCatalog(
    val today: LocalDate,
    val currencyCode: String,
    val categories: List<NamedEntity>,
    val accounts: List<NamedEntity>,
    val tags: List<NamedEntity>,
    val parties: List<NamedEntity>,
    val merchants: List<String>,
    val notebooks: List<String> = emptyList(),
    val trips: List<String> = emptyList(),
    val vehicles: List<String> = emptyList(),
    val memoryFacts: List<String> = emptyList(),
    val userExamples: List<Pair<String, String>> = emptyList()
) {
    companion object {
        fun empty(today: LocalDate = LocalDate.now(), currency: String = "INR") =
            FinanceCatalog(today, currency, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    }
}

data class ResultTable(
    val columns: List<String>,
    val rows: List<List<String>>,
    val numeric: Set<Int> = emptySet()
)

data class ToolResult(
    val call: ToolCall,
    val title: String,
    val facts: String,
    val table: ResultTable? = null,
    val isError: Boolean = false
)

object FinanceTools {

    val PERIODS = listOf(
        "today", "yesterday", "this_week", "last_week", "this_month", "last_month",
        "last_3_months", "last_6_months", "last_12_months", "this_year", "last_year",
        "all_time", "month", "year", "custom"
    )

    private val period = listOf(
        ParamSpec("period", ParamKind.PERIOD, "time window", PERIODS),
        ParamSpec("month", ParamKind.MONTH, "YYYY-MM, with period=month"),
        ParamSpec("year", ParamKind.YEAR, "e.g. 2025, with period=year"),
        ParamSpec("from", ParamKind.DATE, "YYYY-MM-DD, with period=custom"),
        ParamSpec("to", ParamKind.DATE, "YYYY-MM-DD, with period=custom")
    )

    private val filters = listOf(
        ParamSpec("category", ParamKind.CATEGORY, "category name"),
        ParamSpec("account", ParamKind.ACCOUNT, "account name"),
        ParamSpec("merchant", ParamKind.TEXT, "merchant / payee name"),
        ParamSpec("tag", ParamKind.TAG, "tag name"),
        ParamSpec("party", ParamKind.PARTY, "person or party"),
        ParamSpec("search", ParamKind.TEXT, "words in note or merchant")
    )

    private val type = ParamSpec("type", ParamKind.ENUM, "expense or income", listOf("expense", "income"))

    val TOTALS = ToolSpec(
        "totals",
        "income, expense and net totals with counts and averages",
        period + filters
    )

    val BREAKDOWN = ToolSpec(
        "breakdown",
        "ranked totals grouped by category, merchant, account, tag, party, month or weekday",
        listOf(
            ParamSpec("by", ParamKind.ENUM, "grouping", listOf("category", "merchant", "account", "tag", "party", "month", "weekday")),
            type,
            ParamSpec("limit", ParamKind.INT, "max rows, default 10")
        ) + period + filters
    )

    val TRANSACTIONS = ToolSpec(
        "transactions",
        "list individual transactions",
        listOf(
            ParamSpec("type", ParamKind.ENUM, "expense, income, transfer or any", listOf("expense", "income", "transfer", "any")),
            ParamSpec("sort", ParamKind.ENUM, "order", listOf("recent", "largest", "smallest")),
            ParamSpec("limit", ParamKind.INT, "max rows, default 10, at most 25"),
            ParamSpec("min_amount", ParamKind.NUMBER, "minimum amount"),
            ParamSpec("max_amount", ParamKind.NUMBER, "maximum amount")
        ) + period + filters
    )

    val COMPARE = ToolSpec(
        "compare",
        "compare totals of two periods",
        listOf(
            type,
            ParamSpec("period_a", ParamKind.PERIOD, "first period", PERIODS),
            ParamSpec("month_a", ParamKind.MONTH, "YYYY-MM for period_a=month"),
            ParamSpec("year_a", ParamKind.YEAR, "for period_a=year"),
            ParamSpec("period_b", ParamKind.PERIOD, "second period", PERIODS),
            ParamSpec("month_b", ParamKind.MONTH, "YYYY-MM for period_b=month"),
            ParamSpec("year_b", ParamKind.YEAR, "for period_b=year")
        ) + filters
    )

    val BALANCES = ToolSpec(
        "balances",
        "current balances of accounts, account groups or net worth",
        listOf(
            ParamSpec("view", ParamKind.ENUM, "what to show", listOf("accounts", "groups", "net_worth")),
            ParamSpec("account", ParamKind.ACCOUNT, "single account"),
            ParamSpec("as_of", ParamKind.DATE, "YYYY-MM-DD, default today")
        )
    )

    val BUDGETS = ToolSpec("budgets", "budget vs actual spending for the current budget periods", emptyList())

    val LOANS = ToolSpec(
        "loans",
        "loans taken or given: outstanding, EMI, next due date",
        listOf(ParamSpec("status", ParamKind.ENUM, "which loans", listOf("active", "all")))
    )

    val CREDIT_CARDS = ToolSpec("credit_cards", "credit card unbilled amounts, cycle and due dates", emptyList())

    val DUES = ToolSpec(
        "dues",
        "money owed to or by people/parties",
        listOf(ParamSpec("party", ParamKind.PARTY, "single party"))
    )

    val RECURRING = ToolSpec("recurring", "subscriptions and recurring payments", emptyList())

    val FINANCIAL_HEALTH = ToolSpec(
        "financial_health",
        "overall financial health check: savings rate, emergency fund, debt load, card use, budgets, subscriptions, spending spikes, net worth trend; use for 'how am I doing', 'where can I improve', advice questions",
        emptyList()
    )

    val TRAVEL = ToolSpec(
        "travel",
        "travel plans: dates, route, participants, checklist, trip expenses and who paid",
        listOf(
            ParamSpec("status", ParamKind.ENUM, "which trips", listOf("upcoming", "ongoing", "past", "all")),
            ParamSpec("trip", ParamKind.TEXT, "trip name or destination")
        )
    )

    val VEHICLES = ToolSpec(
        "vehicles",
        "vehicles: odometer, mileage, registration expiry, maintenance due or overdue, maintenance costs",
        listOf(ParamSpec("vehicle", ParamKind.TEXT, "vehicle name"))
    )

    val GOALS = ToolSpec("goals", "savings goals: target, saved so far, progress, target date, monthly amount needed", emptyList())

    val FIXED_DEPOSITS = ToolSpec("fixed_deposits", "fixed deposits: amounts and maturity dates", emptyList())

    val INVOICES = ToolSpec(
        "invoices",
        "invoices / bills raised or received: outstanding amounts and overdue days",
        listOf(
            ParamSpec("status", ParamKind.ENUM, "which invoices", listOf("open", "all")),
            ParamSpec("party", ParamKind.PARTY, "person or party")
        )
    )

    val NOTES = ToolSpec(
        "notes",
        "the user's notes and checklists: search them by meaning, list open to-do items, or list recent notes",
        listOf(
            ParamSpec("mode", ParamKind.ENUM, "search, todos or recent", listOf("search", "todos", "recent")),
            ParamSpec("query", ParamKind.TEXT, "what to look for"),
            ParamSpec("notebook", ParamKind.TEXT, "notebook name")
        )
    )

    val REMEMBER = ToolSpec(
        "remember",
        "save a lasting fact about the user for future chats, only when they ask you to remember or note something (e.g. 'remember my salary comes on the 1st', 'Ravi is my brother, remember that'); write the fact in third person, short and clear",
        listOf(ParamSpec("fact", ParamKind.LONG_TEXT, "the fact, e.g. Salary is credited on the 1st of each month"))
    )

    val FORGET = ToolSpec(
        "forget",
        "remove a remembered fact when the user asks you to forget it or says it is no longer true",
        listOf(ParamSpec("fact", ParamKind.LONG_TEXT, "words identifying the fact to forget"))
    )

        val NONE = ToolSpec("none", "no data needed: greetings, thanks, help, or questions not about the user's data", emptyList())

    val ALL: List<ToolSpec> = listOf(
        TOTALS, BREAKDOWN, TRANSACTIONS, COMPARE, BALANCES, BUDGETS, LOANS, CREDIT_CARDS, DUES, RECURRING,
        FINANCIAL_HEALTH, GOALS, FIXED_DEPOSITS, INVOICES, TRAVEL, VEHICLES, NOTES, REMEMBER, FORGET, NONE
    )

    val MEMORY_TOOLS: Set<String> = setOf("remember", "forget")

    val ANALYTICAL: Set<String> = setOf("financial_health")

    fun byName(name: String): ToolSpec? = ALL.firstOrNull { it.name == name }

    const val MAX_CALLS = 3

    fun parseCalls(text: String): List<ToolCall> {
        val cleaned = stripThinking(text).trim()
        val root = try { MiniJson.parse(cleaned) } catch (_: Exception) { MiniJson.parseLenient(cleaned) }
        val items = when (root) {
            is List<*> -> root
            is Map<*, *> -> listOf(root)
            else -> emptyList()
        }
        return items.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val name = (m["tool"] as? String)?.trim()?.lowercase() ?: return@mapNotNull null
            val spec = byName(name) ?: return@mapNotNull null
            val allowed = spec.params.map { it.name }.toSet()
            val rawArgs = m["args"] as? Map<*, *> ?: emptyMap<String, Any?>()
            val args = LinkedHashMap<String, Any?>()
            for ((k, v) in rawArgs) {
                val key = k?.toString() ?: continue
                if (key in allowed && v != null && !(v is String && v.isBlank())) args[key] = v
            }
            ToolCall(name, args)
        }.take(MAX_CALLS)
    }

    fun stripThinking(text: String): String {
        var t = text
        val end = t.lastIndexOf("</think>")
        if (end >= 0) t = t.substring(end + "</think>".length)
        return t.replace("<think>", "")
    }
}
