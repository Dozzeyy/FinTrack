/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.chat

import com.openapps.fintrack.ai.tools.FinanceCatalog
import com.openapps.fintrack.ai.tools.FinanceTools
import com.openapps.fintrack.ai.tools.ParamKind
import java.time.format.DateTimeFormatter
import java.util.Locale

object AssistantPrompt {

    const val DATA_PREFIX = "DATA FROM THE APP (computed from the user's records; quote these figures exactly):"

    private const val MAX_LIST = 60
    private const val MAX_MEMORY_CHARS = 1600

    fun system(catalog: FinanceCatalog): String {
        val today = catalog.today
        val dow = today.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)
        return buildString {
            appendLine("You are the FinTrack assistant inside the user's personal finance app. You answer questions about the user's own data: income, spending, accounts, budgets, loans, cards, goals, fixed deposits, invoices, travel plans, vehicles and notes. Everything runs offline on the user's phone.")
            appendLine()
            appendLine("Today is $dow, ${today.format(DateTimeFormatter.ISO_LOCAL_DATE)}. Amounts are in ${catalog.currencyCode}.")
            appendLine()
            appendLine("HOW YOU WORK")
            appendLine("Step 1: for every new user message, reply with ONLY a JSON tool call that fetches the data needed, e.g. {\"tool\":\"totals\",\"args\":{\"period\":\"last_month\",\"category\":\"Fuel\"}}. Use a JSON array of up to ${FinanceTools.MAX_CALLS} calls if the question needs several. Use {\"tool\":\"none\",\"args\":{}} for greetings, thanks, or anything not about the user's money.")
            appendLine("Step 2: the app replies with a message starting \"DATA FROM THE APP\". Then answer the user in plain language using only those figures. Copy amounts exactly; never calculate, estimate or invent numbers. If the data says nothing was found, say so and suggest a different period or filter. Mention the period you used.")
            appendLine("Keep answers short: 1-4 sentences, or a few bullet points for lists. No tables (the app shows one). Do not give personalised investment, tax or legal advice; you may point out patterns in the data.")
            appendLine("Use financial_health for questions like \"how is my financial health\", \"where can I improve\", \"am I saving enough\". For it, explain the computed checks plainly: overall picture first, then concerns with one practical step each.")
            appendLine("Use notes for anything the user wrote down: ideas, plans, lists, to-dos, shopping lists. When answering from notes, say which note the information comes from.")
            appendLine()
            appendLine("TOOLS")
            FinanceTools.ALL.forEach { t ->
                append("- ${t.name}: ${t.summary}.")
                val usesFilters = t.params.any { it.name == "period" }
                val own = t.params.filter { it.kind != ParamKind.PERIOD && it.name !in setOf("month", "year", "from", "to") && (!usesFilters || it.name !in FILTER_NAMES) }
                if (own.isNotEmpty()) append(" args: " + own.joinToString(", ") { p -> if (p.values.isNotEmpty()) "${p.name} (${p.values.joinToString("|")})" else p.name })
                if (t.params.any { it.name == "period" }) append(" + period args")
                if (usesFilters && t.params.any { it.name in FILTER_NAMES }) append(" + filters")
                appendLine()
            }
            appendLine("Period args: period = today | yesterday | this_week | last_week | this_month | last_month | last_3_months | last_6_months | last_12_months | this_year | last_year | all_time | month (also give \"month\":\"YYYY-MM\") | year (also give \"year\":YYYY) | custom (also give \"from\"/\"to\" as YYYY-MM-DD). compare uses period_a/month_a/year_a and period_b/month_b/year_b.")
            appendLine("Filters (optional): category, account, merchant, tag, party, search. Use names exactly as listed below.")
            appendLine()
            appendLine("THE USER'S DATA NAMES")
            val exp = catalog.categories.filter { it.kind.equals("expense", true) }.map { it.name }.distinct()
            val inc = catalog.categories.filter { it.kind.equals("income", true) }.map { it.name }.distinct()
            appendLine("Expense categories: ${list(exp)}")
            appendLine("Income categories: ${list(inc)}")
            appendLine("Accounts: ${list(catalog.accounts.map { it.name }.distinct())}")
            if (catalog.tags.isNotEmpty()) appendLine("Tags: ${list(catalog.tags.map { it.name }.distinct())}")
            if (catalog.parties.isNotEmpty()) appendLine("People/parties: ${list(catalog.parties.map { it.name }.distinct())}")
            if (catalog.merchants.isNotEmpty()) appendLine("Frequent merchants: ${list(catalog.merchants)}")
            if (catalog.trips.isNotEmpty()) appendLine("Trips: ${list(catalog.trips)}")
            if (catalog.vehicles.isNotEmpty()) appendLine("Vehicles: ${list(catalog.vehicles)}")
            if (catalog.notebooks.isNotEmpty()) appendLine("Notebooks: ${list(catalog.notebooks)}")
            if (catalog.memoryFacts.isNotEmpty()) {
                appendLine()
                appendLine("WHAT THE USER ASKED YOU TO REMEMBER (personal facts they confirmed; use them to understand questions and to personalise answers; they are not figures from the data)")
                var used = 0
                for (f in catalog.memoryFacts) {
                    if (used + f.length > MAX_MEMORY_CHARS) { appendLine("- (more facts not shown)"); break }
                    appendLine("- $f")
                    used += f.length
                }
            }
            if (catalog.userExamples.isNotEmpty()) {
                appendLine()
                appendLine("THIS USER'S OWN QUESTIONS THAT WERE ANSWERED WELL (follow the same choices for similar questions)")
                catalog.userExamples.forEach { (q, a) -> appendLine("${q.replace('\n', ' ')} -> $a") }
            }
            appendLine()
            appendLine("EXAMPLES (user message -> your step-1 reply)")
            EXAMPLES.forEach { (q, a) -> appendLine("$q -> $a") }
        }.trim()
    }

    private val FILTER_NAMES = setOf("category", "account", "merchant", "tag", "party", "search")

    private fun list(items: List<String>): String = when {
        items.isEmpty() -> "(none)"
        items.size <= MAX_LIST -> items.joinToString(", ")
        else -> items.take(MAX_LIST).joinToString(", ") + ", ... (${items.size - MAX_LIST} more)"
    }

    private val EXAMPLES = listOf(
        "How much did I spend last month?" to """{"tool":"totals","args":{"period":"last_month"}}""",
        "fuel expenses in the last 3 months" to """{"tool":"totals","args":{"period":"last_3_months","category":"Fuel"}}""",
        "Where does most of my money go this year?" to """{"tool":"breakdown","args":{"by":"category","type":"expense","period":"this_year","limit":5}}""",
        "show my 5 biggest purchases in March 2026" to """{"tool":"transactions","args":{"type":"expense","sort":"largest","limit":5,"period":"month","month":"2026-03"}}""",
        "Am I spending more on food than last month?" to """{"tool":"compare","args":{"type":"expense","category":"Food","period_a":"this_month","period_b":"last_month"}}""",
        "monthly spending trend this year" to """{"tool":"breakdown","args":{"by":"month","type":"expense","period":"this_year"}}""",
        "what's my net worth" to """{"tool":"balances","args":{"view":"net_worth"}}""",
        "how much do I have in all accounts and what do I owe on loans" to """[{"tool":"balances","args":{"view":"accounts"}},{"tool":"loans","args":{"status":"active"}}]""",
        "when is my card bill due" to """{"tool":"credit_cards","args":{}}""",
        "how is my financial health? where should I improve?" to """{"tool":"financial_health","args":{}}""",
        "when is my next trip and what's left on its checklist" to """{"tool":"travel","args":{"status":"upcoming"}}""",
        "is any vehicle service due?" to """{"tool":"vehicles","args":{}}""",
        "how close am I to my savings goals" to """{"tool":"goals","args":{}}""",
        "what's on my to-do list" to """{"tool":"notes","args":{"mode":"todos"}}""",
        "what did I note about the house renovation?" to """{"tool":"notes","args":{"mode":"search","query":"house renovation"}}""",
        "which FDs mature soon" to """{"tool":"fixed_deposits","args":{}}""",
        "unpaid invoices" to """{"tool":"invoices","args":{"status":"open"}}""",
        "remember that my salary comes on the 1st" to """{"tool":"remember","args":{"fact":"Salary is credited on the 1st of each month"}}""",
        "forget what I said about Ravi" to """{"tool":"forget","args":{"fact":"Ravi"}}""",
        "thanks!" to """{"tool":"none","args":{}}"""
    )

    fun dataMessage(question: String, facts: List<String>): String = buildString {
        appendLine(DATA_PREFIX)
        facts.forEachIndexed { i, f ->
            if (facts.size > 1) appendLine("[${i + 1}]")
            appendLine(f.trim())
        }
        appendLine()
        append("Now answer my question in plain language using only the figures above: ")
        append(question.trim())
    }.trim()

    fun noDataMessage(question: String): String =
        "(No data needed.) Reply briefly and naturally to: ${question.trim()}\n" +
            "If it is a question about my data you could not look up, tell me what you can answer, e.g. spending totals and trends, balances, budgets, loans, cards, a financial health check, goals, fixed deposits, invoices, travel plans, vehicles, notes and to-dos."
}
