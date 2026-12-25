/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.tools

object ToolCallGrammar {

    private const val MAX_ENUM = 400

    fun build(catalog: FinanceCatalog, tools: List<ToolSpec> = FinanceTools.ALL): String {
        val rules = LinkedHashMap<String, String>()

        rules["root"] = "call | \"[\" ws call (ws \",\" ws call){0,${FinanceTools.MAX_CALLS - 1}} ws \"]\""
        rules["call"] = "\"{\" ws \"\\\"tool\\\"\" ws \":\" ws tool ws \"}\""
        rules["tool"] = tools.joinToString(" | ") { "t-${id(it.name)}" }

        for (t in tools) {
            val tn = id(t.name)
            rules["t-$tn"] = "${lit(MiniJson.quote(t.name))} ws \",\" ws \"\\\"args\\\"\" ws \":\" ws a-$tn"
            if (t.params.isEmpty()) {
                rules["a-$tn"] = "\"{\" ws \"}\""
                continue
            }
            val n = t.params.size
            rules["a-$tn"] = "\"{\" ws (kv-$tn (ws \",\" ws kv-$tn){0,${n - 1}})? ws \"}\""
            rules["kv-$tn"] = t.params.joinToString(" | ") { "p-$tn-${id(it.name)}" }
            for (p in t.params) {
                rules["p-$tn-${id(p.name)}"] = "${lit(MiniJson.quote(p.name))} ws \":\" ws ${valueRule(p, t, catalog, rules)}"
            }
        }

        rules["v-text"] = "\"\\\"\" tchar{1,60} \"\\\"\""
        rules["v-longtext"] = "\"\\\"\" tchar{1,200} \"\\\"\""
        rules["tchar"] = "[^\"\\\\\\x00-\\x1F\\x7F] | \"\\\\\" [\"\\\\/nrt]"
        rules["v-date"] = "\"\\\"\" [12] [0-9] [0-9] [0-9] \"-\" [01] [0-9] \"-\" [0-3] [0-9] \"\\\"\""
        rules["v-month"] = "\"\\\"\" [12] [0-9] [0-9] [0-9] \"-\" [01] [0-9] \"\\\"\""
        rules["v-year"] = "[12] [0-9] [0-9] [0-9]"
        rules["v-int"] = "[1-9] [0-9]{0,2}"
        rules["v-number"] = "[0-9]{1,12} (\".\" [0-9]{1,2})?"
        rules["ws"] = "[ \\t\\n]{0,3}"

        return rules.entries.joinToString("\n") { "${it.key} ::= ${it.value}" } + "\n"
    }

    private fun valueRule(p: ParamSpec, t: ToolSpec, catalog: FinanceCatalog, rules: MutableMap<String, String>): String =
        when (p.kind) {
            ParamKind.PERIOD, ParamKind.ENUM -> {
                val name = "e-${id(t.name)}-${id(p.name)}"
                rules[name] = p.values.joinToString(" | ") { lit(MiniJson.quote(it)) }
                name
            }
            ParamKind.CATEGORY -> entityRule("v-category", catalog.categories.map { it.name }, rules)
            ParamKind.ACCOUNT -> entityRule("v-account", catalog.accounts.map { it.name }, rules)
            ParamKind.TAG -> entityRule("v-tag", catalog.tags.map { it.name }, rules)
            ParamKind.PARTY -> entityRule("v-party", catalog.parties.map { it.name }, rules)
            ParamKind.MONTH -> "v-month"
            ParamKind.DATE -> "v-date"
            ParamKind.YEAR -> "v-year"
            ParamKind.INT -> "v-int"
            ParamKind.NUMBER -> "v-number"
            ParamKind.TEXT -> "v-text"
            ParamKind.LONG_TEXT -> "v-longtext"
        }

    private fun entityRule(name: String, names: List<String>, rules: MutableMap<String, String>): String {
        val distinct = names.map { it.trim() }.filter { it.isNotEmpty() && it.length <= 80 }.distinct()
        if (distinct.isEmpty() || distinct.size > MAX_ENUM) return "v-text"
        if (name !in rules) rules[name] = distinct.joinToString(" | ") { lit(MiniJson.quote(it)) }
        return name
    }

    private fun id(s: String): String = s.replace(Regex("[^A-Za-z0-9-]"), "-")

    fun lit(raw: String): String {
        val sb = StringBuilder("\"")
        for (c in raw) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c < ' ') sb.append(String.format("\\x%02X", c.code)) else sb.append(c)
            }
        }
        return sb.append('"').toString()
    }
}
