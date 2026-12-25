/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.domain.recurring

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

object MiniJson {
    fun write(v: Any?): String = StringBuilder().also { w(it, v) }.toString()

    private fun w(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is Boolean -> sb.append(v)
            is Int, is Long -> sb.append(v)
            is Double -> if (v.isFinite()) sb.append(if (v == Math.floor(v) && kotlin.math.abs(v) < 1e15) v.toLong().toString() else v.toString()) else sb.append("null")
            is Number -> w(sb, v.toDouble())
            is String -> {
                sb.append('"')
                for (c in v) when (c) {
                    '"' -> sb.append("\\\""); '\\' -> sb.append("\\\\"); '\n' -> sb.append("\\n"); '\r' -> sb.append("\\r"); '\t' -> sb.append("\\t")
                    else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
                }
                sb.append('"')
            }
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, value) in v) {
                    if (value == null) continue
                    if (!first) sb.append(','); first = false
                    w(sb, k.toString()); sb.append(':'); w(sb, value)
                }
                sb.append('}')
            }
            is Iterable<*> -> { sb.append('['); v.forEachIndexed { i, x -> if (i > 0) sb.append(','); w(sb, x) }; sb.append(']') }
            else -> w(sb, v.toString())
        }
    }

    fun parse(s: String): Any? = Parser(s).run { val v = value(); ws(); v }

    private class Parser(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            ws()
            if (i >= s.length) throw IllegalArgumentException("Unexpected end")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> if (c == '-' || c.isDigit()) num() else throw IllegalArgumentException("Bad char '$c' at $i")
            }
        }
        fun obj(): Map<String, Any?> {
            i++
            val m = LinkedHashMap<String, Any?>()
            ws()
            if (s[i] == '}') { i++; return m }
            while (true) {
                ws(); val k = str(); ws(); expect(':'); m[k] = value(); ws()
                if (s[i] == ',') i++ else { expect('}'); return m }
            }
        }
        fun arr(): List<Any?> {
            i++
            val l = ArrayList<Any?>()
            ws()
            if (s[i] == ']') { i++; return l }
            while (true) {
                l.add(value()); ws()
                if (s[i] == ',') i++ else { expect(']'); return l }
            }
        }
        fun expect(c: Char) { if (i >= s.length || s[i] != c) throw IllegalArgumentException("Expected '$c' at $i"); i++ }
        fun str(): String {
            expect('"'); val sb = StringBuilder()
            while (s[i] != '"') {
                val c = s[i++]
                if (c == '\\') when (val e = s[i++]) {
                    'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t'); 'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                    'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                    else -> sb.append(e)
                } else sb.append(c)
            }
            i++; return sb.toString()
        }
        fun num(): Double { val st = i; while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++; return s.substring(st, i).toDouble() }
    }
}

private fun Map<*, *>.str(k: String) = this[k] as? String
private fun Map<*, *>.int(k: String) = (this[k] as? Number)?.toInt()
private fun Map<*, *>.dbl(k: String) = (this[k] as? Number)?.toDouble()
private fun Map<*, *>.bool(k: String) = this[k] as? Boolean ?: false

data class PayloadRow(
    val categoryId: Int? = null,
    val accountId: Int? = null,
    val amount: Double = 0.0,
    val note: String? = null,
    val currency: String? = null,
    val tags: String? = null
)

data class TemplatePayload(
    val type: String = "expense",
    val amount: Double? = null,
    val currency: String? = null,
    val amountBase: Double? = null,
    val accountId: Int? = null,
    val toAccountId: Int? = null,
    val categoryId: Int? = null,
    val partyId: Int? = null,
    val toPartyId: Int? = null,
    val note: String? = null,
    val merchant: String? = null,
    val tagIds: List<Int> = emptyList(),
    val discretionary: Boolean = false,
    val negotiated: Boolean = false,
    val negotiationOriginal: Double? = null,
    val invoiceNumber: String? = null,
    val dueDays: Int? = null,
    val goalId: Int? = null,
    val fuelPricePerLiter: Double? = null,
    val fdLast4: String? = null,
    val multiType: String? = null,
    val rows: List<PayloadRow> = emptyList(),
    val subName: String? = null,
    val subFrequency: Int? = null,
    val subFrequencyUnit: String? = null
) {
    val isMulti: Boolean get() = rows.isNotEmpty()

    val baseTotal: Double get() = when {
        amountBase != null && amountBase > 0 -> amountBase
        isMulti -> rows.sumOf { it.amount } * rate
        else -> (amount ?: 0.0)
    }

    val rate: Double get() = if (amountBase != null && amount != null && amount > 0 && amountBase > 0) amountBase / amount else 1.0

    fun toJson(): String = MiniJson.write(
        linkedMapOf(
            "v" to 1, "type" to type, "amount" to amount, "currency" to currency, "amountBase" to amountBase,
            "accountId" to accountId, "toAccountId" to toAccountId, "categoryId" to categoryId,
            "partyId" to partyId, "toPartyId" to toPartyId, "note" to note, "merchant" to merchant,
            "tagIds" to tagIds.takeIf { it.isNotEmpty() },
            "discretionary" to discretionary.takeIf { it }, "negotiated" to negotiated.takeIf { it },
            "negotiationOriginal" to negotiationOriginal, "invoiceNumber" to invoiceNumber, "dueDays" to dueDays,
            "goalId" to goalId, "fuelPricePerLiter" to fuelPricePerLiter, "fdLast4" to fdLast4,
            "multiType" to multiType,
            "rows" to rows.takeIf { it.isNotEmpty() }?.map {
                linkedMapOf("categoryId" to it.categoryId, "accountId" to it.accountId, "amount" to it.amount, "note" to it.note, "currency" to it.currency, "tags" to it.tags)
            },
            "subName" to subName, "subFrequency" to subFrequency, "subFrequencyUnit" to subFrequencyUnit
        )
    )

    companion object {
        fun fromJson(s: String?): TemplatePayload? {
            if (s.isNullOrBlank()) return null
            val m = try { MiniJson.parse(s) as? Map<*, *> } catch (e: Exception) { null } ?: return null
            return TemplatePayload(
                type = m.str("type") ?: "expense", amount = m.dbl("amount"), currency = m.str("currency"), amountBase = m.dbl("amountBase"),
                accountId = m.int("accountId"), toAccountId = m.int("toAccountId"), categoryId = m.int("categoryId"),
                partyId = m.int("partyId"), toPartyId = m.int("toPartyId"), note = m.str("note"), merchant = m.str("merchant"),
                tagIds = (m["tagIds"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() } ?: emptyList(),
                discretionary = m.bool("discretionary"), negotiated = m.bool("negotiated"), negotiationOriginal = m.dbl("negotiationOriginal"),
                invoiceNumber = m.str("invoiceNumber"), dueDays = m.int("dueDays"), goalId = m.int("goalId"),
                fuelPricePerLiter = m.dbl("fuelPricePerLiter"), fdLast4 = m.str("fdLast4"), multiType = m.str("multiType"),
                rows = (m["rows"] as? List<*>)?.mapNotNull { r ->
                    val rm = r as? Map<*, *> ?: return@mapNotNull null
                    PayloadRow(rm.int("categoryId"), rm.int("accountId"), rm.dbl("amount") ?: 0.0, rm.str("note"), rm.str("currency"), rm.str("tags"))
                } ?: emptyList(),
                subName = m.str("subName"), subFrequency = m.int("subFrequency"), subFrequencyUnit = m.str("subFrequencyUnit")
            )
        }

        fun fill(text: String?, date: LocalDate): String? = text
            ?.replace("{date}", date.toString())
            ?.replace("{month}", date.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())))
            ?.replace("{year}", date.year.toString())
    }
}

data class ScheduledLine(val accountId: Int?, val toAccountId: Int?, val categoryId: Int?, val kind: String, val amount: Double)

fun TemplatePayload.lines(): List<ScheduledLine> {
    val kind = type.lowercase()
    if (!isMulti) return listOf(ScheduledLine(accountId, toAccountId, categoryId, kind, baseTotal))
    val r = rate
    return rows.map { row ->
        if (multiType.equals("Account", true)) ScheduledLine(row.accountId, null, categoryId, kind, row.amount * r)
        else ScheduledLine(accountId, null, row.categoryId, kind, row.amount * r)
    }
}

enum class RepeatUnit { DAYS, WEEKS, MONTHS, YEARS;
    companion object { fun of(s: String?) = entries.firstOrNull { it.name.equals(s?.trim(), true) || it.name.removeSuffix("S").equals(s?.trim(), true) } ?: MONTHS }
}

data class RecurringEntry(
    val id: Long = 0,
    val name: String,
    val templateId: Int,
    val frequency: Int,
    val unit: RepeatUnit,
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
    val time: String = "09:00",
    val autoRecord: Boolean = true,
    val stopped: Boolean = false,
    val editedAt: Long = System.currentTimeMillis()
)

enum class OccurrenceStatus { RECORDED, SKIPPED }

data class RecurringOccurrence(val recurringId: Long, val dueDate: LocalDate, val status: OccurrenceStatus, val headerId: Int?, val recordedAt: Long)

object RecurringSchedule {
    private const val MAX_STEPS = 5000

    fun dateAt(e: RecurringEntry, k: Int): LocalDate {
        val n = e.frequency.coerceAtLeast(1).toLong() * k
        return when (e.unit) {
            RepeatUnit.DAYS -> e.startDate.plusDays(n)
            RepeatUnit.WEEKS -> e.startDate.plusWeeks(n)
            RepeatUnit.MONTHS -> e.startDate.plusMonths(n)
            RepeatUnit.YEARS -> e.startDate.plusYears(n)
        }
    }

    fun dueDates(e: RecurringEntry, from: LocalDate, to: LocalDate): List<LocalDate> {
        val out = ArrayList<LocalDate>()
        var k = 0
        if (e.unit == RepeatUnit.DAYS && from.isAfter(e.startDate)) {
            k = (java.time.temporal.ChronoUnit.DAYS.between(e.startDate, from) / e.frequency.coerceAtLeast(1)).toInt().coerceAtLeast(0)
        }
        var guard = 0
        while (guard++ < MAX_STEPS) {
            val d = dateAt(e, k++)
            if (e.endDate != null && d.isAfter(e.endDate)) break
            if (d.isAfter(to)) break
            if (!d.isBefore(from)) out.add(d)
        }
        return out
    }

    fun pending(e: RecurringEntry, handled: Set<LocalDate>, today: LocalDate): List<LocalDate> =
        if (e.startDate.isAfter(today)) emptyList() else dueDates(e, e.startDate, today).filter { it !in handled }

    fun nextDue(e: RecurringEntry, handled: Set<LocalDate>, today: LocalDate): LocalDate? {
        pending(e, handled, today).firstOrNull()?.let { return it }
        var k = 0
        var guard = 0
        while (guard++ < MAX_STEPS) {
            val d = dateAt(e, k++)
            if (e.endDate != null && d.isAfter(e.endDate)) return null
            if (d.isAfter(today) && d !in handled) return d
        }
        return null
    }

    fun upcoming(e: RecurringEntry, handled: Set<LocalDate>, today: LocalDate, to: LocalDate): List<LocalDate> =
        dueDates(e, today.plusDays(1), to).filter { it !in handled }

    fun perMonth(e: RecurringEntry): Double = when (e.unit) {
        RepeatUnit.DAYS -> 30.44 / e.frequency.coerceAtLeast(1)
        RepeatUnit.WEEKS -> 4.345 / e.frequency.coerceAtLeast(1)
        RepeatUnit.MONTHS -> 1.0 / e.frequency.coerceAtLeast(1)
        RepeatUnit.YEARS -> 1.0 / (12.0 * e.frequency.coerceAtLeast(1))
    }

    fun endAfter(e: RecurringEntry, count: Int): LocalDate = dateAt(e, (count - 1).coerceAtLeast(0))
}

data class ScheduledOccurrence(
    val recurringId: Long,
    val name: String,
    val date: LocalDate,
    val overdue: Boolean,
    val payload: TemplatePayload
) {
    val lines: List<ScheduledLine> get() = payload.lines()
}

object RecurringForecast {
    fun occurrences(
        entries: List<RecurringEntry>,
        payloads: Map<Int, TemplatePayload>,
        occurrences: List<RecurringOccurrence>,
        today: LocalDate,
        end: LocalDate
    ): List<ScheduledOccurrence> {
        val handledBy = occurrences.groupBy { it.recurringId }.mapValues { e -> e.value.map { it.dueDate }.toSet() }
        val out = ArrayList<ScheduledOccurrence>()
        for (e in entries) {
            if (e.stopped) continue
            val p = payloads[e.templateId] ?: continue
            val handled = handledBy[e.id] ?: emptySet()
            val pending = RecurringSchedule.pending(e, handled, today)
            if (pending.isNotEmpty()) out.add(ScheduledOccurrence(e.id, e.name, today, pending.first().isBefore(today), p))
            RecurringSchedule.dueDates(e, today.plusDays(1), end.minusDays(1)).filter { it !in handled }
                .forEach { d -> out.add(ScheduledOccurrence(e.id, e.name, d, false, p)) }
        }
        return out.sortedBy { it.date }
    }
}

object RecurringMarks {
    @Volatile var recordedHeaderIds: Set<Int> = emptySet()
}

interface RecurringSql {
    suspend fun query(sql: String, args: List<Any?>): List<Map<String, Any?>>
    suspend fun execute(sql: String, args: List<Any?>)
}

class RecurringStore(private val db: RecurringSql) {
    companion object {
        val TABLES = listOf("template_payloads", "recurring_entries", "recurring_occurrences")

        val DDL = listOf(
            "CREATE TABLE IF NOT EXISTS template_payloads (templateId INTEGER PRIMARY KEY NOT NULL, payload TEXT NOT NULL, editedAt INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS recurring_entries (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, templateId INTEGER NOT NULL, frequency INTEGER NOT NULL, frequencyUnit TEXT NOT NULL, startDate TEXT NOT NULL, endDate TEXT, time TEXT NOT NULL, autoRecord INTEGER NOT NULL DEFAULT 1, stopped INTEGER NOT NULL DEFAULT 0, editedAt INTEGER NOT NULL, isDeleted INTEGER NOT NULL DEFAULT 0)",
            "CREATE TABLE IF NOT EXISTS recurring_occurrences (recurringId INTEGER NOT NULL, dueDate TEXT NOT NULL, status TEXT NOT NULL, headerId INTEGER, recordedAt INTEGER NOT NULL, PRIMARY KEY(recurringId, dueDate))"
        )
    }

    @Volatile private var ready = false
    suspend fun ensureTables() { if (ready) return; DDL.forEach { db.execute(it, emptyList()) }; ready = true }

    private fun Map<String, Any?>.l(k: String) = (this[k] as? Number)?.toLong()
    private fun Map<String, Any?>.s(k: String) = this[k] as? String
    private fun date(s: String?) = try { s?.take(10)?.let { LocalDate.parse(it) } } catch (e: Exception) { null }

    suspend fun payloads(): Map<Int, TemplatePayload> {
        ensureTables()
        return db.query("SELECT templateId, payload FROM template_payloads", emptyList()).mapNotNull { r ->
            val id = r.l("templateId")?.toInt() ?: return@mapNotNull null
            TemplatePayload.fromJson(r.s("payload"))?.let { id to it }
        }.toMap()
    }

    suspend fun savePayload(templateId: Int, p: TemplatePayload) {
        ensureTables()
        db.execute("INSERT OR REPLACE INTO template_payloads (templateId, payload, editedAt) VALUES (?, ?, ?)", listOf(templateId, p.toJson(), System.currentTimeMillis()))
    }

    suspend fun deletePayload(templateId: Int) {
        ensureTables()
        db.execute("DELETE FROM template_payloads WHERE templateId = ?", listOf(templateId))
    }

    suspend fun entries(includeDeleted: Boolean = false): List<RecurringEntry> {
        ensureTables()
        val where = if (includeDeleted) "" else " WHERE isDeleted = 0"
        return db.query("SELECT * FROM recurring_entries$where ORDER BY name COLLATE NOCASE", emptyList()).mapNotNull { r ->
            RecurringEntry(
                id = r.l("id") ?: return@mapNotNull null,
                name = r.s("name") ?: "",
                templateId = r.l("templateId")?.toInt() ?: return@mapNotNull null,
                frequency = r.l("frequency")?.toInt()?.coerceAtLeast(1) ?: 1,
                unit = RepeatUnit.of(r.s("frequencyUnit")),
                startDate = date(r.s("startDate")) ?: return@mapNotNull null,
                endDate = date(r.s("endDate")),
                time = r.s("time") ?: "09:00",
                autoRecord = (r.l("autoRecord") ?: 1L) != 0L,
                stopped = (r.l("stopped") ?: 0L) != 0L,
                editedAt = r.l("editedAt") ?: 0L
            )
        }
    }

    suspend fun save(e: RecurringEntry): Long {
        ensureTables()
        val now = System.currentTimeMillis()
        val args = listOf(e.name, e.templateId, e.frequency, e.unit.name, e.startDate.toString(), e.endDate?.toString(), e.time, if (e.autoRecord) 1 else 0, if (e.stopped) 1 else 0, now)
        return if (e.id > 0) {
            db.execute("UPDATE recurring_entries SET name = ?, templateId = ?, frequency = ?, frequencyUnit = ?, startDate = ?, endDate = ?, time = ?, autoRecord = ?, stopped = ?, editedAt = ? WHERE id = ?", args + e.id)
            e.id
        } else {
            db.execute("INSERT INTO recurring_entries (name, templateId, frequency, frequencyUnit, startDate, endDate, time, autoRecord, stopped, editedAt, isDeleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)", args)
            db.query("SELECT MAX(id) AS id FROM recurring_entries", emptyList()).firstOrNull()?.l("id") ?: 0L
        }
    }

    suspend fun delete(id: Long) {
        ensureTables()
        db.execute("UPDATE recurring_entries SET isDeleted = 1, editedAt = ? WHERE id = ?", listOf(System.currentTimeMillis(), id))
    }

    suspend fun usesTemplate(templateId: Int): List<RecurringEntry> = entries().filter { it.templateId == templateId }

    suspend fun occurrences(recurringId: Long? = null): List<RecurringOccurrence> {
        ensureTables()
        val rows = if (recurringId == null) db.query("SELECT * FROM recurring_occurrences", emptyList())
        else db.query("SELECT * FROM recurring_occurrences WHERE recurringId = ?", listOf(recurringId))
        return rows.mapNotNull { r ->
            RecurringOccurrence(
                r.l("recurringId") ?: return@mapNotNull null,
                date(r.s("dueDate")) ?: return@mapNotNull null,
                if (r.s("status") == OccurrenceStatus.SKIPPED.name) OccurrenceStatus.SKIPPED else OccurrenceStatus.RECORDED,
                r.l("headerId")?.toInt(),
                r.l("recordedAt") ?: 0L
            )
        }
    }

    suspend fun mark(recurringId: Long, dueDate: LocalDate, status: OccurrenceStatus, headerId: Int?) {
        ensureTables()
        db.execute(
            "INSERT OR REPLACE INTO recurring_occurrences (recurringId, dueDate, status, headerId, recordedAt) VALUES (?, ?, ?, ?, ?)",
            listOf(recurringId, dueDate.toString(), status.name, headerId, System.currentTimeMillis())
        )
    }

    suspend fun recordedHeaderIds(): Set<Int> = occurrences().mapNotNull { if (it.status == OccurrenceStatus.RECORDED) it.headerId else null }.toSet()
}
