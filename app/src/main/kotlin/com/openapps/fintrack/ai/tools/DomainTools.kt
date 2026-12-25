/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.tools

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToLong

internal class DomainTools(
    private val data: FinanceDataSource,
    private val catalog: FinanceCatalog,
    private val money: MoneyFormat,
    private val embedder: TextEmbedder?,
    private val noteIndex: NoteIndex?,
    private val zone: ZoneId = ZoneId.systemDefault()
) {
    private val today = catalog.today

    private companion object {
        const val AMT = "COALESCE(l.amountBaseMinorUnits, l.amountMinorUnits, CAST(ROUND(COALESCE(l.amountBase, l.amount, 0.0) * 100) AS INTEGER))"
        const val KIND = "CASE WHEN l.toAccountId IS NOT NULL THEN 'transfer' " +
            "WHEN LOWER(COALESCE(c.type, '')) = 'income' THEN 'income' " +
            "WHEN c.id IS NULL AND (h.transactionNumber LIKE 'INC%' OR h.transactionNumber LIKE 'MINC%') THEN 'income' " +
            "ELSE 'expense' END"
        const val LIVE = "COALESCE(h.isDeleted, 0) = 0 AND COALESCE(l.reconciliationStatus, 'PENDING') != 'VOID'"
    }

    private fun Map<String, Any?>.s(k: String): String? = this[k]?.toString()?.takeIf { it.isNotBlank() }
    private fun Map<String, Any?>.l(k: String): Long = (this[k] as? Number)?.toLong() ?: this[k]?.toString()?.toLongOrNull() ?: 0L
    private fun Map<String, Any?>.d(k: String): Double = (this[k] as? Number)?.toDouble() ?: this[k]?.toString()?.toDoubleOrNull() ?: 0.0
    private fun Map<String, Any?>.b(k: String): Boolean = when (val v = this[k]) { is Number -> v.toInt() != 0; is Boolean -> v; else -> false }
    private fun date(s: String?): LocalDate? = s?.let { PeriodResolver.parseDate(it) }
    private fun fmt(d: LocalDate) = PeriodResolver.fmt(d)
    private fun inDays(d: LocalDate): String {
        val n = ChronoUnit.DAYS.between(today, d)
        return when {
            n == 0L -> "today"
            n == 1L -> "tomorrow"
            n > 0 -> "in $n days"
            n == -1L -> "yesterday"
            else -> "${-n} days ago"
        }
    }

    suspend fun travel(call: ToolCall): ToolResult {
        val status = call.str("status") ?: "all"
        val q = call.str("trip")?.lowercase()
        val plans = data.query(
            "SELECT id, name, startDate, endDate, sourceName, destinationName, participants, isRoundTrip, isCompleted, isSettled " +
                "FROM travel_plans ORDER BY startDate DESC", emptyList()
        )
        fun stateOf(p: Map<String, Any?>): String {
            val s = date(p.s("startDate")); val e = date(p.s("endDate")) ?: s
            return when {
                p.b("isCompleted") || (e != null && e.isBefore(today)) -> "past"
                s != null && s.isAfter(today) -> "upcoming"
                else -> "ongoing"
            }
        }
        val chosen = plans.filter { p ->
            (q == null || listOfNotNull(p.s("name"), p.s("destinationName"), p.s("sourceName")).any { it.lowercase().contains(q) || q.contains(it.lowercase()) }) &&
                (status == "all" || q != null || stateOf(p) == status)
        }.let { list -> if (status == "upcoming") list.sortedBy { it.s("startDate") } else list }.take(5)

        if (chosen.isEmpty()) {
            return ToolResult(call, "Travel", if (plans.isEmpty()) "No travel plans are recorded." else "No ${if (status == "all") "" else "$status "}trips match${q?.let { " \"$it\"" } ?: ""}. Recorded trips: ${plans.take(10).joinToString { it.s("name") ?: "?" }}.")
        }

        val rows = ArrayList<List<String>>()
        val facts = buildString {
            for (p in chosen) {
                val id = p.l("id").toInt()
                val s = date(p.s("startDate")); val e = date(p.s("endDate"))
                val points = data.query("SELECT pointName, pointDate FROM travel_points WHERE planId = ? ORDER BY sequenceOrder", listOf(id))
                val checklist = data.query("SELECT itemText, isCompleted, responsibleParticipant FROM travel_checklist_items WHERE planId = ?", listOf(id))
                val byCat = data.query("SELECT broadCategory AS k, SUM(amount) AS s, COUNT(*) AS n FROM travel_expenses WHERE planId = ? GROUP BY broadCategory ORDER BY s DESC", listOf(id))
                val byPayer = data.query("SELECT paidBy AS k, SUM(amount) AS s FROM travel_expenses WHERE planId = ? GROUP BY paidBy ORDER BY s DESC", listOf(id))
                val total = byCat.sumOf { it.d("s") }
                val state = stateOf(p)

                append("Trip \"${p.s("name")}\" (${state}): ")
                if (s != null && e != null) append("${PeriodResolver.span(s, e)}")
                if (s != null && state == "upcoming") append(", starts ${inDays(s)}")
                if (e != null && state == "ongoing") append(", ends ${inDays(e)}")
                appendLine(".")
                val route = points.mapNotNull { it.s("pointName") }.ifEmpty { listOfNotNull(p.s("sourceName"), p.s("destinationName")) }
                if (route.isNotEmpty()) appendLine("  Route: ${route.joinToString(" → ")}${if (p.b("isRoundTrip")) " (round trip)" else ""}.")
                p.s("participants")?.let { appendLine("  Participants: $it.") }
                if (checklist.isNotEmpty()) {
                    val open = checklist.filter { !it.b("isCompleted") }
                    append("  Checklist: ${checklist.size - open.size} of ${checklist.size} done")
                    if (open.isNotEmpty()) append("; still open: " + open.take(15).joinToString("; ") { o ->
                        (o.s("itemText") ?: "?") + (o.s("responsibleParticipant")?.takeIf { it != "Self" }?.let { " ($it)" } ?: "")
                    })
                    appendLine(".")
                }
                if (total > 0) {
                    appendLine("  Expenses: ${money.major(total)} — " + byCat.joinToString("; ") { "${it.s("k") ?: "Other"} ${money.major(it.d("s"))}" } + ".")
                    if (byPayer.size > 1 || (byPayer.firstOrNull()?.s("k") ?: "Self") != "Self") {
                        appendLine("  Paid by: " + byPayer.joinToString("; ") { "${it.s("k") ?: "?"} ${money.major(it.d("s"))}" } + (if (p.b("isSettled")) " (settled)" else " (not settled yet)") + ".")
                    }
                } else appendLine("  No trip expenses recorded yet.")
                rows += listOf(p.s("name") ?: "?", if (s != null) fmt(s) else "-", state, if (total > 0) money.major(total) else "-",
                    if (checklist.isEmpty()) "-" else "${checklist.count { it.b("isCompleted") }}/${checklist.size}")
            }
        }.trim()
        return ToolResult(call, "Travel", facts, ResultTable(listOf("Trip", "Starts", "Status", "Spent", "Checklist"), rows, setOf(3)))
    }

    suspend fun vehicles(call: ToolCall): ToolResult {
        val q = call.str("vehicle")?.lowercase()
        val list = data.query(
            "SELECT id, name, currentOdometer, mileage, estimatedMileage, regExpiryDate, fuelLeft, estimatedRunCapability, fuelCategoryId " +
                "FROM vehicles WHERE COALESCE(isDeleted, 0) = 0 ORDER BY name", emptyList()
        ).filter { q == null || (it.s("name")?.lowercase()?.let { n -> n.contains(q) || q.contains(n) } ?: false) }
        if (list.isEmpty()) return ToolResult(call, "Vehicles", if (q == null) "No vehicles are recorded." else "No vehicle matches \"$q\".")

        val yearAgo = today.minusYears(1).toString()
        val threeMonthsAgo = today.minusMonths(3).plusDays(1).toString()
        val rows = ArrayList<List<String>>()
        val facts = buildString {
            for (v in list) {
                val id = v.l("id").toInt()
                val odo = v.d("currentOdometer")
                appendLine("Vehicle \"${v.s("name")}\": odometer ${odo.roundToLong()} km" +
                    (v.d("mileage").takeIf { it > 0 } ?: v.d("estimatedMileage").takeIf { it > 0 })?.let { ", mileage ${String.format(Locale.US, "%.1f", it)} km/l" }.orEmpty() +
                    (v.d("estimatedRunCapability").takeIf { it > 0 }?.let { ", about ${it.roundToLong()} km of fuel left" }.orEmpty()) + ".")
                date(v.s("regExpiryDate"))?.let { exp ->
                    val days = ChronoUnit.DAYS.between(today, exp)
                    appendLine("  Registration ${if (days < 0) "EXPIRED" else "valid"} until ${fmt(exp)} (${inDays(exp)}).")
                }

                val acts = data.query(
                    "SELECT activityName, dateTime, trackingType, computedValidOdometer, computedValidDate " +
                        "FROM vehicle_maintenance_activities WHERE vehicleId = ? AND COALESCE(isDeleted, 0) = 0 ORDER BY dateTime DESC", listOf(id)
                )
                val latest = acts.groupBy { it.s("activityName")?.lowercase() ?: "?" }.map { it.value.first() }
                val dueLines = ArrayList<Pair<Double, String>>()
                for (a in latest) {
                    val name = a.s("activityName") ?: "?"
                    val last = date(a.s("dateTime"))
                    val byDate = date(a.s("computedValidDate"))
                    val byKm = a.d("computedValidOdometer").takeIf { it > 0 }
                    val parts = ArrayList<String>()
                    var urgency = Double.MAX_VALUE
                    if (byDate != null) {
                        val days = ChronoUnit.DAYS.between(today, byDate)
                        parts += if (days < 0) "overdue since ${fmt(byDate)}" else "due by ${fmt(byDate)} (${inDays(byDate)})"
                        urgency = minOf(urgency, days.toDouble())
                    }
                    if (byKm != null && odo > 0) {
                        val left = byKm - odo
                        parts += if (left < 0) "overdue by ${(-left).roundToLong()} km" else "due in ${left.roundToLong()} km (at ${byKm.roundToLong()} km)"
                        urgency = minOf(urgency, left / 40.0)
                    }
                    val lastTxt = last?.let { " (last done ${fmt(it)})" }.orEmpty()
                    if (parts.isNotEmpty()) dueLines += urgency to "$name: ${parts.joinToString(", ")}$lastTxt"
                    else dueLines += Double.MAX_VALUE to "$name: no next due recorded$lastTxt"
                }
                if (dueLines.isNotEmpty()) {
                    appendLine("  Maintenance:")
                    dueLines.sortedBy { it.first }.take(12).forEach { appendLine("  - ${it.second}") }
                }

                val cost = data.query(
                    "SELECT SUM($AMT) AS s, COUNT(DISTINCT h.id) AS n FROM vehicle_maintenance_transactions t " +
                        "JOIN vehicle_maintenance_activities a ON a.id = t.maintenanceId " +
                        "JOIN transaction_headers h ON h.transactionNumber = t.transactionNumber " +
                        "JOIN transaction_lines l ON l.headerId = h.id " +
                        "WHERE a.vehicleId = ? AND COALESCE(a.isDeleted, 0) = 0 AND $LIVE AND SUBSTR(h.date, 1, 10) >= ?",
                    listOf(id, yearAgo)
                ).firstOrNull()
                if (cost != null && cost.l("s") > 0) appendLine("  Maintenance spending in the last 12 months: ${money.minor(cost.l("s"))} (${cost.l("n")} payments).")

                val fuelCat = v.l("fuelCategoryId").toInt()
                if (fuelCat > 0) {
                    val fuel = data.query(
                        "SELECT SUM($AMT) AS s FROM transaction_lines l JOIN transaction_headers h ON h.id = l.headerId " +
                            "WHERE l.categoryId = ? AND l.toAccountId IS NULL AND $LIVE AND SUBSTR(h.date, 1, 10) >= ?",
                        listOf(fuelCat, threeMonthsAgo)
                    ).firstOrNull()?.l("s") ?: 0L
                    if (fuel > 0) appendLine("  Fuel spending in the last 3 months (its fuel category): ${money.minor(fuel)}.")
                }
                val next = dueLines.minByOrNull { it.first }?.takeIf { it.first != Double.MAX_VALUE }?.second
                rows += listOf(v.s("name") ?: "?", "${odo.roundToLong()} km", date(v.s("regExpiryDate"))?.let(::fmt) ?: "-", next?.take(40) ?: "-")
            }
        }.trim()
        return ToolResult(call, "Vehicles", facts, ResultTable(listOf("Vehicle", "Odometer", "Reg. expiry", "Next due"), rows, setOf(1)))
    }

    suspend fun goals(call: ToolCall): ToolResult {
        val goals = data.query(
            "SELECT g.id, g.name, g.targetAmount, g.targetAmountMinorUnits, g.targetDate, g.isCompleted, " +
                "COALESCE((SELECT SUM(COALESCE(a.allocatedAmountMinorUnits, CAST(ROUND(a.allocatedAmount * 100) AS INTEGER))) " +
                "FROM goal_account_allocations a WHERE a.goalId = g.id), 0) AS saved " +
                "FROM goals g WHERE COALESCE(g.isDeleted, 0) = 0 ORDER BY g.isCompleted, g.targetDate", emptyList()
        )
        if (goals.isEmpty()) return ToolResult(call, "Goals", "No savings goals are set up.")
        val rows = ArrayList<List<String>>()
        val facts = buildString {
            val active = goals.filter { !it.b("isCompleted") }
            val totalTarget = active.sumOf { it.l("targetAmountMinorUnits").takeIf { v -> v > 0 } ?: (it.d("targetAmount") * 100).roundToLong() }
            val totalSaved = active.sumOf { it.l("saved") }
            if (active.isNotEmpty()) appendLine("Active goals: ${active.size}, saved ${money.minor(totalSaved)} of ${money.minor(totalTarget)} in total.")
            for (g in goals) {
                val target = g.l("targetAmountMinorUnits").takeIf { it > 0 } ?: (g.d("targetAmount") * 100).roundToLong()
                val saved = g.l("saved")
                val pct = if (target > 0) saved * 100.0 / target else 0.0
                val by = g.l("targetDate").takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
                append("- ${g.s("name")}: ${money.minor(saved)} of ${money.minor(target)} (${String.format(Locale.US, "%.0f", pct)}%)")
                if (g.b("isCompleted")) append(", completed")
                else if (by != null) {
                    val months = ChronoUnit.DAYS.between(today, by) / 30.4375
                    val remaining = (target - saved).coerceAtLeast(0)
                    when {
                        remaining == 0L -> append(", target reached")
                        months <= 0 -> append(", target date ${fmt(by)} has passed with ${money.minor(remaining)} still to save")
                        else -> append(", target date ${fmt(by)} (${inDays(by)}); needs about ${money.minor((remaining / ceil(months)).roundToLong())} per month for ${ceil(months).toInt()} months")
                    }
                } else append(", no target date")
                appendLine(".")
                rows += listOf(g.s("name") ?: "?", money.minor(saved), money.minor(target), "${pct.roundToLong()}%", by?.let(::fmt) ?: "-")
            }
        }.trim()
        return ToolResult(call, "Goals", facts, ResultTable(listOf("Goal", "Saved", "Target", "Progress", "By"), rows, setOf(1, 2, 3)))
    }

    suspend fun fixedDeposits(call: ToolCall): ToolResult {
        val fds = data.fixedDeposits().sortedBy { it.maturity ?: LocalDate.MAX }
        if (fds.isEmpty()) return ToolResult(call, "Fixed deposits", "No open fixed deposits are recorded.")
        val facts = buildString {
            appendLine("Open fixed deposits: ${fds.size}, total ${money.major(fds.sumOf { it.outstanding })}.")
            fds.forEach { f ->
                appendLine("- ${f.account}${f.last4?.let { " (…$it)" }.orEmpty()}: ${money.major(f.outstanding)}" +
                    (f.maturity?.let { ", matures ${fmt(it)} (${inDays(it)})" } ?: ", no maturity date recorded") + ".")
            }
            fds.firstOrNull { it.maturity != null && !it.maturity.isBefore(today) }?.let {
                appendLine("Next maturity: ${it.account} on ${fmt(it.maturity!!)}.")
            }
        }.trim()
        return ToolResult(call, "Fixed deposits", facts, ResultTable(listOf("Deposit", "Amount", "Matures"),
            fds.map { listOf(it.account + (it.last4?.let { l -> " …$l" }.orEmpty()), money.major(it.outstanding), it.maturity?.let(::fmt) ?: "-") }, setOf(1)))
    }

    suspend fun invoices(call: ToolCall): ToolResult {
        val openOnly = call.str("status") != "all"
        val args = ArrayList<Any>()
        var partyFilter = ""
        call.str("party")?.let { name ->
            val ids = EntityMatcher.match(name, catalog.parties)
            if (ids.isNotEmpty()) { partyFilter = " AND (h.partyId IN (${ids.joinToString(",") { "?" }}) OR h.toPartyId IN (${ids.joinToString(",") { "?" }}))"; args.addAll(ids); args.addAll(ids) }
            else { partyFilter = " AND LOWER(COALESCE(p.name, '')) LIKE ?"; args += "%${name.lowercase()}%" }
        }
        val rows = data.query(
            "SELECT h.id AS id, h.invoiceNumber AS inv, SUBSTR(h.date, 1, 10) AS d, h.dueDays AS dueDays, p.name AS party, " +
                "MAX($KIND) AS kind, SUM($AMT) AS amt, " +
                "(SELECT SUM(COALESCE(ic.amountClearedMinorUnits, CAST(ROUND(ic.amountCleared * 100) AS INTEGER))) FROM invoice_clearances ic WHERE ic.invoiceTransactionId = h.id) AS cleared " +
                "FROM transaction_headers h JOIN transaction_lines l ON l.headerId = h.id " +
                "LEFT JOIN categories c ON c.id = l.categoryId LEFT JOIN parties p ON p.id = h.partyId " +
                "WHERE h.invoiceNumber IS NOT NULL AND TRIM(h.invoiceNumber) != '' AND $LIVE$partyFilter " +
                "GROUP BY h.id ORDER BY h.date", args
        ).map { r ->
            val outstanding = r.l("amt") - r.l("cleared")
            val due = date(r.s("d"))?.plusDays(r.l("dueDays").coerceAtLeast(0))
            Triple(r, outstanding, due)
        }.filter { !openOnly || it.second > 0 }

        if (rows.isEmpty()) return ToolResult(call, "Invoices", if (openOnly) "No unpaid invoices." else "No invoices are recorded.")
        val receivable = rows.filter { it.first.s("kind") == "income" }
        val payable = rows.filter { it.first.s("kind") != "income" }
        val facts = buildString {
            fun section(title: String, list: List<Triple<Map<String, Any?>, Long, LocalDate?>>) {
                if (list.isEmpty()) return
                appendLine("$title: ${list.size}, outstanding ${money.minor(list.sumOf { it.second.coerceAtLeast(0) })}.")
                list.sortedBy { it.third ?: LocalDate.MAX }.take(20).forEach { (r, out, due) ->
                    val overdue = due != null && due.isBefore(today) && out > 0
                    appendLine("- #${r.s("inv")} ${r.s("party")?.let { "($it) " }.orEmpty()}dated ${r.s("d")}: total ${money.minor(r.l("amt"))}, outstanding ${money.minor(out.coerceAtLeast(0))}" +
                        (due?.let { if (overdue) ", OVERDUE by ${abs(ChronoUnit.DAYS.between(today, it))} days" else ", due ${fmt(it)}" }.orEmpty()) + ".")
                }
            }
            section("Invoices you raised (owed to you)", receivable)
            section("Invoices you received (you owe)", payable)
        }.trim()
        return ToolResult(call, "Invoices", facts, ResultTable(listOf("Invoice", "Party", "Outstanding", "Due"),
            rows.take(25).map { (r, out, due) -> listOf("#" + (r.s("inv") ?: "?"), r.s("party") ?: "", money.minor(out.coerceAtLeast(0)), due?.let(::fmt) ?: "-") }, setOf(2)))
    }

    suspend fun notes(call: ToolCall): ToolResult {
        val nb = call.str("notebook")?.lowercase()
        val raw = data.query(
            "SELECT n.id, n.title, n.content, n.type, n.editedAt, n.isPinned, nb.name AS notebook FROM notes n " +
                "LEFT JOIN notebooks nb ON nb.id = n.notebookId " +
                "WHERE COALESCE(n.isDeleted, 0) = 0 AND (nb.id IS NULL OR COALESCE(nb.isDeleted, 0) = 0) " +
                "ORDER BY n.isPinned DESC, n.editedAt DESC LIMIT 3000", emptyList()
        ).filter { nb == null || (it.s("notebook")?.lowercase()?.contains(nb) ?: false) }
        if (raw.isEmpty()) return ToolResult(call, "Notes", if (nb != null) "No notes in a notebook matching \"$nb\"." else "There are no notes.")

        val docs = raw.map { r ->
            NoteDoc(r.l("id").toInt(), r.s("title") ?: "(untitled)", r.s("notebook"), r.s("type") ?: "text",
                NoteRenderer.render(r.s("type") ?: "text", r["content"]?.toString().orEmpty()), r.l("editedAt"), r.b("isPinned"))
        }
        val contents = raw.associate { it.l("id").toInt() to it["content"]?.toString().orEmpty() }
        val query = call.str("query")
        val mode = call.str("mode") ?: if (query != null) "search" else "recent"
        fun edited(n: NoteDoc) = Instant.ofEpochMilli(n.editedAt).atZone(zone).toLocalDate().let(::fmt)

        return when {
            mode == "todos" -> {
                var todos = NoteRenderer.openTodos(docs, contents)
                if (query != null) {
                    val ts = NoteIndex.terms(query)
                    val filtered = todos.filter { t -> ts.any { w -> t.text.lowercase().contains(w) || t.note.title.lowercase().contains(w) } }
                    if (filtered.isNotEmpty()) todos = filtered
                }
                val trips = data.query(
                    "SELECT p.name AS trip, i.itemText AS item FROM travel_checklist_items i JOIN travel_plans p ON p.id = i.planId " +
                        "WHERE i.isCompleted = 0 AND p.isCompleted = 0 AND p.endDate >= ? ORDER BY p.startDate", listOf(today.toString())
                )
                val facts = buildString {
                    if (todos.isEmpty()) appendLine("No open to-do items in notes${query?.let { " about \"$it\"" }.orEmpty()}.")
                    else {
                        appendLine("Open to-do items in notes (${todos.size}):")
                        todos.groupBy { it.note }.entries.take(15).forEach { (n, items) ->
                            appendLine("From \"${n.title}\"${n.notebook?.let { " [$it]" }.orEmpty()}: " +
                                items.take(20).joinToString("; ") { it.text + if (it.quantity > 1) " (x${it.quantity})" else "" })
                        }
                    }
                    if (trips.isNotEmpty() && query == null) {
                        appendLine("Open items on upcoming trip checklists: " +
                            trips.groupBy { it.s("trip") }.entries.joinToString("; ") { (t, l) -> "$t: " + l.take(10).joinToString(", ") { it.s("item") ?: "?" } } + ".")
                    }
                }.trim()
                ToolResult(call, "To-do items", facts, ResultTable(listOf("Item", "Note"),
                    todos.take(25).map { listOf(it.text.take(50), it.note.title.take(30)) }))
            }
            mode == "search" && query != null -> {
                val index = noteIndex ?: NoteIndex()
                val (hits, semantic) = index.search(docs, query, embedder)
                val facts = buildString {
                    appendLine("Searched ${docs.size} notes for \"$query\" (${if (semantic) "by meaning and keywords" else "by keywords only; install the notes search model for meaning-based search"}).")
                    if (hits.isEmpty()) appendLine("No note matched.")
                    hits.forEachIndexed { i, h ->
                        appendLine("[Note ${i + 1}] \"${h.note.title}\"${h.note.notebook?.let { " in $it" }.orEmpty()}, edited ${edited(h.note)}:")
                        appendLine(h.snippet)
                    }
                }.trim()
                ToolResult(call, "Notes · \"$query\"", facts, ResultTable(listOf("Note", "Notebook", "Edited"),
                    hits.map { listOf(it.note.title.take(40), it.note.notebook ?: "", edited(it.note)) }))
            }
            else -> {
                val recent = docs.sortedWith(compareByDescending<NoteDoc> { it.pinned }.thenByDescending { it.editedAt }).take(12)
                val facts = buildString {
                    appendLine("Most recent notes (${docs.size} in total):")
                    recent.forEach { n ->
                        val first = n.text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }?.take(100)
                        appendLine("- \"${n.title}\"${n.notebook?.let { " [$it]" }.orEmpty()}${if (n.pinned) " (pinned)" else ""}, edited ${edited(n)}${first?.let { ": $it" }.orEmpty()}")
                    }
                }.trim()
                ToolResult(call, "Notes", facts, ResultTable(listOf("Note", "Notebook", "Edited"),
                    recent.map { listOf(it.title.take(40), it.notebook ?: "", edited(it)) }))
            }
        }
    }
}
