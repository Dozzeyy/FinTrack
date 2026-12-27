/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.tools

import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Currency
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

class MoneyFormat(currencyCode: String, locale: Locale = Locale.getDefault()) {
    private val nf: NumberFormat = NumberFormat.getCurrencyInstance(locale).apply {
        try { currency = Currency.getInstance(currencyCode) } catch (_: Exception) { }
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }
    fun minor(v: Long): String = nf.format(v / 100.0)
    fun major(v: Double): String = nf.format(v)
}

class FinanceToolExecutor(
    private val data: FinanceDataSource,
    private val catalog: FinanceCatalog,
    locale: Locale = Locale.getDefault(),
    embedder: TextEmbedder? = null,
    noteIndex: NoteIndex? = null
) {
    private val money = MoneyFormat(catalog.currencyCode, locale)
    private val today = catalog.today
    private val domain = DomainTools(data, catalog, money, embedder, noteIndex)
    private val health = HealthCheck(data, catalog, money)

    suspend fun execute(call: ToolCall): ToolResult = try {
        when (call.name) {
            "totals" -> totals(call)
            "breakdown" -> breakdown(call)
            "transactions" -> transactions(call)
            "compare" -> compare(call)
            "balances" -> balances(call)
            "budgets" -> budgets(call)
            "loans" -> loans(call)
            "credit_cards" -> creditCards(call)
            "dues" -> dues(call)
            "recurring" -> recurring(call)
            "financial_health" -> health.run(call)
            "travel" -> domain.travel(call)
            "vehicles" -> domain.vehicles(call)
            "goals" -> domain.goals(call)
            "fixed_deposits" -> domain.fixedDeposits(call)
            "invoices" -> domain.invoices(call)
            "notes" -> domain.notes(call)
            "none" -> ToolResult(call, "", "No data was needed for this message.")
            else -> error(call, "Unknown tool ${call.name}")
        }
    } catch (e: Exception) {
        error(call, "The app could not read this data (${e.javaClass.simpleName}).")
    }

    private fun error(call: ToolCall, msg: String) = ToolResult(call, "Not available", msg, isError = true)

    private companion object {
        const val AMT = "COALESCE(l.amountBaseMinorUnits, l.amountMinorUnits, CAST(ROUND(COALESCE(l.amountBase, l.amount, 0.0) * 100) AS INTEGER))"
        const val KIND = "CASE WHEN l.toAccountId IS NOT NULL THEN 'transfer' " +
            "WHEN LOWER(COALESCE(c.type, '')) = 'income' THEN 'income' " +
            "WHEN c.id IS NULL AND (h.transactionNumber LIKE 'INC%' OR h.transactionNumber LIKE 'MINC%') THEN 'income' " +
            "ELSE 'expense' END"
        const val FROM = "FROM transaction_lines l " +
            "JOIN transaction_headers h ON h.id = l.headerId " +
            "LEFT JOIN categories c ON c.id = l.categoryId " +
            "LEFT JOIN accounts a ON a.id = l.accountId " +
            "LEFT JOIN accounts a2 ON a2.id = l.toAccountId " +
            "LEFT JOIN parties p ON p.id = h.partyId"
        const val BASE_WHERE = "COALESCE(h.isDeleted, 0) = 0 AND COALESCE(l.reconciliationStatus, 'PENDING') != 'VOID' " +
            "AND SUBSTR(h.date, 1, 10) BETWEEN ? AND ?"
        const val MERCHANT = "COALESCE(NULLIF(TRIM(h.merchantName), ''), p.name)"
    }

    private class Filter(val sql: String, val args: List<Any>, val described: List<String>, val warnings: List<String>)

    private fun filters(call: ToolCall, kind: String? = null): Filter {
        val sql = StringBuilder()
        val args = ArrayList<Any>()
        val described = ArrayList<String>()
        val warnings = ArrayList<String>()

        call.str("category")?.let { name ->
            val pool = if (kind == "income" || kind == "expense") catalog.categories.filter { it.kind.equals(kind, true) }.ifEmpty { catalog.categories } else catalog.categories
            val ids = EntityMatcher.match(name, pool)
            if (ids.isNotEmpty()) {
                sql.append(" AND l.categoryId IN (${ids.joinToString(",") { "?" }})"); args.addAll(ids)
                described += "category ${EntityMatcher.displayName(name, pool)}"
            } else {
                sql.append(" AND LOWER(COALESCE(c.name, '')) LIKE ?"); args += "%${name.lowercase()}%"
                described += "category matching \"$name\""
                warnings += "No category is named exactly \"$name\"; matched by partial name."
            }
        }
        call.str("account")?.let { name ->
            val ids = EntityMatcher.match(name, catalog.accounts)
            if (ids.isNotEmpty()) {
                val ph = ids.joinToString(",") { "?" }
                sql.append(" AND (l.accountId IN ($ph) OR l.toAccountId IN ($ph))"); args.addAll(ids); args.addAll(ids)
                described += "account ${EntityMatcher.displayName(name, catalog.accounts)}"
            } else {
                sql.append(" AND (LOWER(COALESCE(a.name, '')) LIKE ? OR LOWER(COALESCE(a2.name, '')) LIKE ?)")
                args += "%${name.lowercase()}%"; args += "%${name.lowercase()}%"
                described += "account matching \"$name\""
                warnings += "No account is named exactly \"$name\"; matched by partial name."
            }
        }
        call.str("merchant")?.let { name ->
            sql.append(" AND LOWER(COALESCE($MERCHANT, '')) LIKE ?"); args += "%${name.lowercase()}%"
            described += "merchant \"$name\""
        }
        call.str("tag")?.let { name ->
            val ids = EntityMatcher.match(name, catalog.tags)
            if (ids.isNotEmpty()) {
                sql.append(" AND EXISTS (SELECT 1 FROM transaction_tags tt WHERE tt.headerId = h.id AND tt.tagId IN (${ids.joinToString(",") { "?" }}))")
                args.addAll(ids)
                described += "tag ${EntityMatcher.displayName(name, catalog.tags)}"
            } else {
                sql.append(" AND EXISTS (SELECT 1 FROM transaction_tags tt JOIN tags tg ON tg.id = tt.tagId WHERE tt.headerId = h.id AND LOWER(tg.name) LIKE ?)")
                args += "%${name.lowercase()}%"
                described += "tag matching \"$name\""
            }
        }
        call.str("party")?.let { name ->
            val ids = EntityMatcher.match(name, catalog.parties)
            if (ids.isNotEmpty()) {
                val ph = ids.joinToString(",") { "?" }
                sql.append(" AND (h.partyId IN ($ph) OR h.toPartyId IN ($ph))"); args.addAll(ids); args.addAll(ids)
                described += "party ${EntityMatcher.displayName(name, catalog.parties)}"
            } else {
                sql.append(" AND LOWER(COALESCE(p.name, '')) LIKE ?"); args += "%${name.lowercase()}%"
                described += "party matching \"$name\""
            }
        }
        call.str("search")?.let { text ->
            sql.append(" AND (LOWER(COALESCE(h.note, '')) LIKE ? OR LOWER(COALESCE(l.note, '')) LIKE ? OR LOWER(COALESCE($MERCHANT, '')) LIKE ?)")
            val v = "%${text.lowercase()}%"
            args += v; args += v; args += v
            described += "text \"$text\""
        }
        return Filter(sql.toString(), args, described, warnings)
    }

    private fun Map<String, Any?>.long(k: String): Long = when (val v = this[k]) {
        is Number -> v.toLong()
        is String -> v.toLongOrNull() ?: 0L
        else -> 0L
    }

    private fun Map<String, Any?>.text(k: String): String? = this[k]?.toString()?.takeIf { it.isNotBlank() }

    private fun pct(part: Long, whole: Long): String =
        if (whole == 0L) "0%" else String.format(Locale.US, "%.1f%%", part * 100.0 / whole)

    private fun header(range: DateRange, f: Filter): String {
        val sb = StringBuilder("Period: ${range.label}.")
        if (f.described.isNotEmpty()) sb.append("\nFilters: ${f.described.joinToString(", ")}.")
        f.warnings.forEach { sb.append("\nNote: ").append(it) }
        return sb.toString()
    }

    private fun titleOf(what: String, range: DateRange, f: Filter): String =
        (listOf(what) + f.described + range.label.substringBefore(" (")).joinToString(" · ")

    private data class KindTotal(val count: Long, val total: Long, val min: Long, val max: Long, val first: String?, val last: String?)

    private suspend fun kindTotals(range: DateRange, f: Filter): Map<String, KindTotal> {
        val rows = data.query(
            "SELECT $KIND AS kind, COUNT(*) AS n, SUM($AMT) AS total, MIN($AMT) AS mn, MAX($AMT) AS mx, " +
                "MIN(SUBSTR(h.date, 1, 10)) AS first, MAX(SUBSTR(h.date, 1, 10)) AS last " +
                "$FROM WHERE $BASE_WHERE${f.sql} GROUP BY kind",
            listOf<Any>(range.fromSql, range.toSql) + f.args
        )
        return rows.associate {
            (it.text("kind") ?: "expense") to KindTotal(it.long("n"), it.long("total"), it.long("mn"), it.long("mx"), it.text("first"), it.text("last"))
        }
    }

    private fun monthsSpanned(range: DateRange, t: KindTotal?): Double {
        val from = if (range.isAllTime) t?.first?.let(PeriodResolver::parseDate) ?: range.from else range.from
        val to = if (range.isAllTime) t?.last?.let(PeriodResolver::parseDate) ?: range.to else range.to
        return (ChronoUnit.DAYS.between(from, to) + 1) / 30.4375
    }

    private fun describeKind(label: String, t: KindTotal?, range: DateRange): String {
        if (t == null || t.count == 0L) return "$label: none recorded."
        val avg = (t.total.toDouble() / t.count).roundToLong()
        val sb = StringBuilder("$label: ${money.minor(t.total)} in ${t.count} transaction${if (t.count == 1L) "" else "s"}")
        if (t.count > 1) sb.append(" (average ${money.minor(avg)} each, largest ${money.minor(t.max)}, smallest ${money.minor(t.min)})")
        sb.append('.')
        val months = monthsSpanned(range, t)
        if (months >= 1.9) {
            sb.append(" That is about ${money.minor((t.total / months).roundToLong())} per month over ${String.format(Locale.US, "%.1f", months)} months.")
        }
        return sb.toString()
    }

    private suspend fun totals(call: ToolCall): ToolResult {
        val range = PeriodResolver.resolve(call, today)
        val f = filters(call)
        val t = kindTotals(range, f)
        val exp = t["expense"]; val inc = t["income"]; val tr = t["transfer"]
        val net = (inc?.total ?: 0) - (exp?.total ?: 0)

        val facts = buildString {
            appendLine(header(range, f))
            appendLine(describeKind("Expenses", exp, range))
            appendLine(describeKind("Income", inc, range))
            if (inc != null || exp != null) {
                append("Net (income minus expenses): ${money.minor(net)}")
                if ((inc?.total ?: 0) > 0) append(", savings rate ${pct(net, inc!!.total)} of income")
                appendLine(".")
            }
            if (tr != null && tr.count > 0) appendLine("Transfers between own accounts (not counted above): ${money.minor(tr.total)} in ${tr.count} transfers.")
        }.trim()

        val table = ResultTable(
            listOf("", "Amount", "Count"),
            listOfNotNull(
                listOf("Income", money.minor(inc?.total ?: 0), "${inc?.count ?: 0}"),
                listOf("Expenses", money.minor(exp?.total ?: 0), "${exp?.count ?: 0}"),
                listOf("Net", money.minor(net), ""),
                tr?.takeIf { it.count > 0 }?.let { listOf("Transfers", money.minor(it.total), "${it.count}") }
            ),
            setOf(1, 2)
        )
        return ToolResult(call, titleOf("Totals", range, f), facts, table)
    }

    private suspend fun breakdown(call: ToolCall): ToolResult {
        val range = PeriodResolver.resolve(call, today)
        val kind = call.str("type")?.lowercase()?.takeIf { it == "income" } ?: "expense"
        val by = call.str("by")?.lowercase() ?: "category"
        val limit = (call.int("limit") ?: 10).coerceIn(1, 25)
        val f = filters(call, kind)

        val (keyExpr, extraJoin) = when (by) {
            "merchant" -> "COALESCE($MERCHANT, '(no merchant)')" to ""
            "account" -> "COALESCE(a.name, '(unknown account)')" to ""
            "party" -> "COALESCE(p.name, '(no party)')" to ""
            "tag" -> "tg.name" to " JOIN transaction_tags tt ON tt.headerId = h.id JOIN tags tg ON tg.id = tt.tagId"
            "month" -> "SUBSTR(h.date, 1, 7)" to ""
            "weekday" -> "strftime('%w', SUBSTR(h.date, 1, 10))" to ""
            else -> "COALESCE(c.name, '(uncategorised)')" to ""
        }
        val rows = data.query(
            "SELECT $keyExpr AS k, SUM($AMT) AS total, COUNT(*) AS n $FROM$extraJoin " +
                "WHERE $BASE_WHERE AND ($KIND) = ?${f.sql} GROUP BY k",
            listOf<Any>(range.fromSql, range.toSql, kind) + f.args
        ).map { Triple(it.text("k") ?: "(none)", it.long("total"), it.long("n")) }

        val grand = rows.sumOf { it.second }
        val sorted = when (by) {
            "month" -> rows.sortedBy { it.first }
            "weekday" -> rows.sortedBy { (it.first.toIntOrNull() ?: 0).let { d -> if (d == 0) 7 else d } }
            else -> rows.sortedByDescending { it.second }
        }
        val shown = if (by == "month" || by == "weekday") sorted else sorted.take(limit)
        val rest = sorted.drop(shown.size)

        fun label(k: String) = when (by) {
            "weekday" -> k.toIntOrNull()?.let { DayOfWeek.of(if (it == 0) 7 else it).getDisplayName(TextStyle.FULL, Locale.ENGLISH) } ?: k
            "month" -> PeriodResolver.parseMonth(k)?.let { "${it.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} ${it.year}" } ?: k
            else -> k
        }

        val kindLabel = if (kind == "income") "Income" else "Expenses"
        val facts = buildString {
            appendLine(header(range, f))
            if (rows.isEmpty()) {
                appendLine("$kindLabel by $by: no matching transactions.")
            } else {
                appendLine("$kindLabel by $by (total ${money.minor(grand)} across ${rows.sumOf { it.third }} transactions):")
                shown.forEachIndexed { i, r ->
                    val rank = if (by == "month" || by == "weekday") "-" else "${i + 1}."
                    appendLine("$rank ${label(r.first)}: ${money.minor(r.second)} (${pct(r.second, grand)}, ${r.third} txns)")
                }
                if (rest.isNotEmpty()) appendLine("Others (${rest.size} more): ${money.minor(rest.sumOf { it.second })} (${pct(rest.sumOf { it.second }, grand)}).")
                if (by == "month" && shown.size >= 2) {
                    val avg = grand / shown.size
                    val hi = shown.maxBy { it.second }; val lo = shown.minBy { it.second }
                    appendLine("Monthly average ${money.minor(avg)}; highest ${label(hi.first)} (${money.minor(hi.second)}), lowest ${label(lo.first)} (${money.minor(lo.second)}).")
                }
            }
        }.trim()

        val table = ResultTable(
            listOf(by.replaceFirstChar { it.uppercase() }, "Amount", "Share"),
            shown.map { listOf(label(it.first), money.minor(it.second), pct(it.second, grand)) } +
                (if (rest.isNotEmpty()) listOf(listOf("Others", money.minor(rest.sumOf { it.second }), pct(rest.sumOf { it.second }, grand))) else emptyList()),
            setOf(1, 2)
        )
        return ToolResult(call, titleOf("$kindLabel by $by", range, f), facts, table)
    }

    private suspend fun transactions(call: ToolCall): ToolResult {
        val kind = call.str("type")?.lowercase()?.takeIf { it in setOf("expense", "income", "transfer") }
        val range = PeriodResolver.resolve(call, today, defaultPeriod = if (call.str("sort") == "recent" || call.str("sort") == null) "all_time" else "this_month")
        val limit = (call.int("limit") ?: 10).coerceIn(1, 25)
        val f = filters(call, kind)
        val where = StringBuilder("WHERE $BASE_WHERE")
        val args = ArrayList<Any>(listOf(range.fromSql, range.toSql))
        if (kind != null) { where.append(" AND ($KIND) = ?"); args += kind }
        where.append(f.sql); args.addAll(f.args)
        call.num("min_amount")?.let { where.append(" AND $AMT >= ?"); args += (it * 100).roundToLong() }
        call.num("max_amount")?.let { where.append(" AND $AMT <= ?"); args += (it * 100).roundToLong() }

        val order = when (call.str("sort")) {
            "largest" -> "amt DESC, h.date DESC"
            "smallest" -> "amt ASC, h.date DESC"
            else -> "h.date DESC, h.time DESC"
        }
        val rows = data.query(
            "SELECT SUBSTR(h.date, 1, 10) AS d, $MERCHANT AS merchant, COALESCE(NULLIF(TRIM(l.note), ''), h.note) AS note, " +
                "c.name AS cat, a.name AS acc, a2.name AS toacc, $KIND AS kind, $AMT AS amt " +
                "$FROM $where ORDER BY $order LIMIT $limit",
            args
        )
        val agg = data.query("SELECT COUNT(*) AS n, SUM($AMT) AS total $FROM $where", args).firstOrNull()
        val n = agg?.long("n") ?: 0L
        val total = agg?.long("total") ?: 0L

        fun describe(r: Map<String, Any?>): String {
            val what = r.text("merchant") ?: r.text("note") ?: r.text("cat") ?: "(no description)"
            return when (r.text("kind")) {
                "transfer" -> "transfer ${r.text("acc") ?: "?"} → ${r.text("toacc") ?: "?"}" + (r.text("note")?.let { " ($it)" } ?: "")
                else -> what
            }
        }

        val facts = buildString {
            appendLine(header(range, f))
            if (kind != null) appendLine("Type: $kind.")
            if (n == 0L) appendLine("No matching transactions.")
            else {
                appendLine("$n matching transaction${if (n == 1L) "" else "s"}, together ${money.minor(total)}. Showing ${rows.size} (${call.str("sort") ?: "most recent"} first):")
                rows.forEach { r ->
                    appendLine("- ${r.text("d")} · ${describe(r).take(60)} · ${r.text("cat") ?: r.text("kind")} · ${r.text("acc") ?: ""} · ${money.minor(r.long("amt"))}")
                }
            }
        }.trim()

        val table = ResultTable(
            listOf("Date", "Description", "Category", "Amount"),
            rows.map { r ->
                listOf(r.text("d") ?: "", describe(r).take(40), r.text("cat") ?: (r.text("kind") ?: ""),
                    (if (r.text("kind") == "income") "+" else "") + money.minor(r.long("amt")))
            },
            setOf(3)
        )
        return ToolResult(call, titleOf("Transactions", range, f), facts, table)
    }

    private suspend fun compare(call: ToolCall): ToolResult {
        val a = PeriodResolver.resolve(call, today, "_a", defaultPeriod = "this_month")
        val b = PeriodResolver.resolve(call, today, "_b", defaultPeriod = "last_month")
        val kind = call.str("type")?.lowercase()?.takeIf { it == "income" } ?: "expense"
        val f = filters(call, kind)
        val ta = kindTotals(a, f)[kind]
        val tb = kindTotals(b, f)[kind]
        val va = ta?.total ?: 0L
        val vb = tb?.total ?: 0L
        val diff = va - vb
        val label = if (kind == "income") "Income" else "Spending"

        val facts = buildString {
            if (f.described.isNotEmpty()) appendLine("Filters: ${f.described.joinToString(", ")}.")
            f.warnings.forEach { appendLine("Note: $it") }
            appendLine("$label in ${a.label}: ${money.minor(va)} (${ta?.count ?: 0} transactions).")
            appendLine("$label in ${b.label}: ${money.minor(vb)} (${tb?.count ?: 0} transactions).")
            when {
                vb == 0L && va == 0L -> appendLine("Both periods are zero.")
                vb == 0L -> appendLine("The second period has nothing to compare against.")
                diff == 0L -> appendLine("They are exactly equal.")
                else -> appendLine("Difference: ${a.label.substringBefore(" (")} is ${money.minor(abs(diff))} ${if (diff > 0) "higher" else "lower"} than ${b.label.substringBefore(" (")} (${if (diff > 0) "+" else "-"}${pct(abs(diff), vb)}).")
            }
            if (a.days != b.days && va > 0 && vb > 0) {
                appendLine("Note: the periods have different lengths (${a.days} vs ${b.days} days); per day that is ${money.minor(va / a.days)} vs ${money.minor(vb / b.days)}.")
            }
        }.trim()

        val table = ResultTable(
            listOf("Period", label, "Count"),
            listOf(
                listOf(a.label.substringBefore(" ("), money.minor(va), "${ta?.count ?: 0}"),
                listOf(b.label.substringBefore(" ("), money.minor(vb), "${tb?.count ?: 0}"),
                listOf("Difference", (if (diff > 0) "+" else if (diff < 0) "-" else "") + money.minor(abs(diff)), if (vb != 0L) pct(diff, vb) else "")
            ),
            setOf(1, 2)
        )
        return ToolResult(call, (listOf("Compare $label") + f.described).joinToString(" · "), facts, table)
    }

    private suspend fun balances(call: ToolCall): ToolResult {
        val asOf = call.str("as_of")?.let(PeriodResolver::parseDate)?.takeIf { !it.isAfter(today) } ?: today
        val view = call.str("view") ?: "accounts"
        val all = data.accountBalances(asOf)
        val dateLabel = if (asOf == today) "today (${PeriodResolver.fmt(asOf)})" else PeriodResolver.fmt(asOf)

        call.str("account")?.let { name ->
            val ids = EntityMatcher.match(name, catalog.accounts).toSet()
            val hits = all.filter { it.id in ids }.ifEmpty { all.filter { it.name.contains(name, ignoreCase = true) } }
            if (hits.isEmpty()) return ToolResult(call, "Balance", "No account matching \"$name\" was found.", isError = true)
            val facts = "Balance as of $dateLabel:\n" + hits.joinToString("\n") { b ->
                "- ${b.name}${b.group?.let { " ($it)" } ?: ""}: ${money.minor(b.balanceMinor)}" +
                    (b.creditLimitMinor?.takeIf { it > 0 }?.let { lim -> ", credit limit ${money.minor(lim)}, available ${money.minor(lim + b.balanceMinor)}" } ?: "")
            }
            return ToolResult(call, "Balance · ${hits.joinToString { it.name }}", facts,
                ResultTable(listOf("Account", "Balance"), hits.map { listOf(it.name, money.minor(it.balanceMinor)) }, setOf(1)))
        }

        val assets = all.filter { it.balanceMinor > 0 }.sumOf { it.balanceMinor }
        val liabilities = all.filter { it.balanceMinor < 0 }.sumOf { it.balanceMinor }
        val net = assets + liabilities
        val summary = "Net worth (sum of all account balances) as of $dateLabel: ${money.minor(net)}. " +
            "Accounts in credit total ${money.minor(assets)}; accounts in debt (credit cards, loans) total ${money.minor(liabilities)}."

        return when (view) {
            "net_worth" -> ToolResult(call, "Net worth", summary,
                ResultTable(listOf("", "Amount"), listOf(listOf("Assets", money.minor(assets)), listOf("Liabilities", money.minor(liabilities)), listOf("Net worth", money.minor(net))), setOf(1)))
            "groups" -> {
                val groups = data.groupBalances(asOf).filter { it.balanceMinor != 0L }
                val major = groups.filter { it.isMajor }
                val minor = groups.filter { !it.isMajor }
                val facts = buildString {
                    appendLine(summary)
                    if (major.isNotEmpty()) appendLine("Major groups: " + major.joinToString("; ") { "${it.name} ${money.minor(it.balanceMinor)}" } + ".")
                    if (minor.isNotEmpty()) appendLine("Sub-groups: " + minor.joinToString("; ") { "${it.name} ${money.minor(it.balanceMinor)}" } + ".")
                }.trim()
                ToolResult(call, "Balances by group", facts,
                    ResultTable(listOf("Group", "Balance"), (major + minor).map { listOf((if (it.isMajor) "" else "  ") + it.name, money.minor(it.balanceMinor)) }, setOf(1)))
            }
            else -> {
                val nonZero = all.filter { it.balanceMinor != 0L }.sortedByDescending { it.balanceMinor }
                val facts = buildString {
                    appendLine(summary)
                    appendLine("Account balances (${nonZero.size} with a non-zero balance, ${all.size - nonZero.size} at zero):")
                    nonZero.take(30).forEach { appendLine("- ${it.name}${it.group?.let { g -> " ($g)" } ?: ""}: ${money.minor(it.balanceMinor)}") }
                }.trim()
                ToolResult(call, "Account balances", facts,
                    ResultTable(listOf("Account", "Balance"), nonZero.take(30).map { listOf(it.name, money.minor(it.balanceMinor)) }, setOf(1)))
            }
        }
    }

    private suspend fun budgets(call: ToolCall): ToolResult {
        val list = data.budgets(today)
        if (list.isEmpty()) return ToolResult(call, "Budgets", "The user has not set up any budgets.")
        val facts = buildString {
            appendLine("Budgets for their current period (as of ${PeriodResolver.fmt(today)}):")
            list.forEach { b ->
                val limit = b.budget + b.rollover
                val used = if (limit > 0) b.actual * 100 / limit else 0.0
                val left = limit - b.actual
                append("- ${b.name} (${b.duration}, ${b.from} to ${b.to}): spent ${money.major(b.actual)} of ${money.major(limit)} (${String.format(Locale.US, "%.0f", used)}%)")
                if (b.higherIsBetter) append(", target to reach")
                else append(if (left >= 0) ", ${money.major(left)} left" else ", over budget by ${money.major(-left)}")
                b.projected?.let { append(", projected ${money.major(it)} by period end") }
                appendLine(".")
            }
        }.trim()
        val table = ResultTable(listOf("Budget", "Spent", "Limit", "Used"),
            list.map { val lim = it.budget + it.rollover; listOf(it.name, money.major(it.actual), money.major(lim), if (lim > 0) "${(it.actual * 100 / lim).roundToLong()}%" else "-") },
            setOf(1, 2, 3))
        return ToolResult(call, "Budgets", facts, table)
    }

    private suspend fun loans(call: ToolCall): ToolResult {
        val includeClosed = call.str("status") == "all"
        val list = data.loans(includeClosed)
        if (list.isEmpty()) return ToolResult(call, "Loans", if (includeClosed) "No loans are recorded." else "No active loans are recorded.")
        val borrowed = list.filter { !it.isLending && !it.closed }
        val lent = list.filter { it.isLending && !it.closed }
        val facts = buildString {
            if (borrowed.isNotEmpty()) appendLine("Borrowed (you owe): total outstanding ${money.major(borrowed.sumOf { it.outstanding })}, total EMIs ${money.major(borrowed.sumOf { it.installment })} per instalment.")
            if (lent.isNotEmpty()) appendLine("Lent (owed to you): total outstanding ${money.major(lent.sumOf { it.outstanding })}.")
            list.forEach { l ->
                append("- ${l.name}: ${if (l.isLending) "lent" else "borrowed"}, outstanding ${money.major(l.outstanding)}, instalment ${money.major(l.installment)}, ${String.format(Locale.US, "%.2f", l.ratePct)}% p.a.")
                if (!l.closed) {
                    l.nextDue?.let { append(", next due ${PeriodResolver.fmt(it)}") }
                    if (l.periodsLeft > 0) append(", ${l.periodsLeft} instalments left")
                } else append(", closed")
                appendLine(".")
            }
        }.trim()
        val table = ResultTable(listOf("Loan", "Outstanding", "EMI", "Next due"),
            list.map { listOf(it.name, money.major(it.outstanding), money.major(it.installment), if (it.closed) "closed" else it.nextDue?.let(PeriodResolver::fmt) ?: "-") },
            setOf(1, 2))
        return ToolResult(call, "Loans", facts, table)
    }

    private suspend fun creditCards(call: ToolCall): ToolResult {
        val list = data.creditCards()
        if (list.isEmpty()) return ToolResult(call, "Credit cards", "No credit card accounts are set up.")
        val facts = buildString {
            appendLine("Credit cards (as of ${PeriodResolver.fmt(today)}):")
            list.sortedBy { it.dueDate }.forEach { c ->
                val owed = -c.unbilledMinor
                append("- ${c.name}: current cycle ${PeriodResolver.span(c.cycleStart, c.cycleEnd)}, unbilled ${money.minor(maxOf(owed, 0))}")
                append(", payment due ${PeriodResolver.fmt(c.dueDate)} (in ${ChronoUnit.DAYS.between(today, c.dueDate)} days)")
                c.creditLimitMinor?.takeIf { it > 0 }?.let { append(", limit ${money.minor(it)}") }
                appendLine(".")
            }
        }.trim()
        val table = ResultTable(listOf("Card", "Unbilled", "Due"),
            list.sortedBy { it.dueDate }.map { listOf(it.name, money.minor(maxOf(-it.unbilledMinor, 0)), PeriodResolver.fmt(it.dueDate)) }, setOf(1))
        return ToolResult(call, "Credit cards", facts, table)
    }

    private suspend fun dues(call: ToolCall): ToolResult {
        var list = data.partyDues(today).filter { it.balanceMinor != 0L }
        call.str("party")?.let { name -> list = list.filter { it.name.contains(name, true) || name.contains(it.name, true) } }
        if (list.isEmpty()) return ToolResult(call, "Dues", "No outstanding balances with people or parties" + (call.str("party")?.let { " matching \"$it\"" } ?: "") + ".")
        val owedToUser = list.filter { it.balanceMinor > 0 }.sortedByDescending { it.balanceMinor }
        val userOwes = list.filter { it.balanceMinor < 0 }.sortedBy { it.balanceMinor }
        val facts = buildString {
            if (owedToUser.isNotEmpty()) {
                appendLine("Others owe the user ${money.minor(owedToUser.sumOf { it.balanceMinor })} in total:")
                owedToUser.take(20).forEach { appendLine("- ${it.name} owes ${money.minor(it.balanceMinor)}") }
            }
            if (userOwes.isNotEmpty()) {
                appendLine("The user owes ${money.minor(-userOwes.sumOf { it.balanceMinor })} in total:")
                userOwes.take(20).forEach { appendLine("- to ${it.name}: ${money.minor(-it.balanceMinor)}") }
            }
        }.trim()
        val table = ResultTable(listOf("Party", "Owes you", "You owe"),
            (owedToUser + userOwes).take(25).map { listOf(it.name, if (it.balanceMinor > 0) money.minor(it.balanceMinor) else "", if (it.balanceMinor < 0) money.minor(-it.balanceMinor) else "") },
            setOf(1, 2))
        return ToolResult(call, "Dues", facts, table)
    }

    private suspend fun recurring(call: ToolCall): ToolResult {
        val list = data.recurring()
        if (list.isEmpty()) return ToolResult(call, "Recurring payments", "No subscriptions or recurring payments were found.")
        val facts = buildString {
            val known = list.filter { !it.detected }
            val detected = list.filter { it.detected }
            if (known.isNotEmpty()) {
                appendLine("Subscriptions set up in the app:")
                known.forEach { appendLine("- ${it.name}: ${it.frequency}${it.amount?.let { a -> ", about ${money.major(a)}" } ?: ""}${it.lastDate?.let { d -> ", last paid $d" } ?: ""}") }
            }
            if (detected.isNotEmpty()) {
                appendLine("Payments that look recurring but are not set up as subscriptions:")
                detected.forEach { appendLine("- ${it.name}: ${it.frequency}${it.amount?.let { a -> ", about ${money.major(a)}" } ?: ""}${it.lastDate?.let { d -> ", last on $d" } ?: ""}") }
                val monthly = detected.mapNotNull { it.amount }.sum()
                if (monthly > 0) appendLine("Detected recurring payments add up to about ${money.major(monthly)} per month.")
            }
        }.trim()
        val table = ResultTable(listOf("Name", "Frequency", "Amount"),
            list.map { listOf(it.name + if (it.detected) " *" else "", it.frequency, it.amount?.let(money::major) ?: "-") }, setOf(2))
        return ToolResult(call, "Recurring payments", facts, table)
    }
}

object EntityMatcher {

    private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    fun match(name: String, pool: List<NamedEntity>): List<Int> {
        if (pool.isEmpty()) return emptyList()
        val n = norm(name)
        if (n.isEmpty()) return emptyList()
        pool.filter { norm(it.name) == n }.takeIf { it.isNotEmpty() }?.let { return it.map { e -> e.id } }
        pool.filter { norm(it.name).startsWith(n) || n.startsWith(norm(it.name)) }.takeIf { it.isNotEmpty() && it.size <= 3 }?.let { return it.map { e -> e.id } }
        pool.filter { norm(it.name).contains(n) }.takeIf { it.isNotEmpty() && it.size <= 3 }?.let { return it.map { e -> e.id } }
        val stem = n.removeSuffix("s")
        pool.filter { norm(it.name).removeSuffix("s") == stem }.takeIf { it.isNotEmpty() }?.let { return it.map { e -> e.id } }
        return emptyList()
    }

    fun displayName(name: String, pool: List<NamedEntity>): String {
        val ids = match(name, pool).toSet()
        return pool.filter { it.id in ids }.map { it.name }.distinct().joinToString(" / ").ifEmpty { name }
    }
}
