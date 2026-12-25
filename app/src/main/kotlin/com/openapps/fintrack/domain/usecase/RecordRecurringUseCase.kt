/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.domain.usecase

import com.openapps.fintrack.domain.recurring.OccurrenceStatus
import com.openapps.fintrack.domain.recurring.RecurringEntry
import com.openapps.fintrack.domain.recurring.RecurringSchedule
import com.openapps.fintrack.domain.recurring.TemplatePayload
import com.openapps.fintrack.domain.repository.FinanceRepository
import java.time.LocalDate
import javax.inject.Inject

class RecordRecurringUseCase @Inject constructor(private val repository: FinanceRepository) {

    private val addTransaction = AddTransactionUseCase(repository)

    suspend fun record(entry: RecurringEntry, date: LocalDate, payload: TemplatePayload, baseCurrency: String): Int? {
        val headerId = toTransaction(entry, date, payload, baseCurrency) ?: return null
        repository.recurring.mark(entry.id, date, OccurrenceStatus.RECORDED, headerId)
        return headerId
    }

    suspend fun skip(entry: RecurringEntry, date: LocalDate) = repository.recurring.mark(entry.id, date, OccurrenceStatus.SKIPPED, null)

    suspend fun catchUp(entry: RecurringEntry, payload: TemplatePayload, today: LocalDate, baseCurrency: String): Int {
        val handled = repository.recurring.occurrences(entry.id).map { it.dueDate }.toSet()
        var n = 0
        for (d in RecurringSchedule.pending(entry, handled, today)) if (record(entry, d, payload, baseCurrency) != null) n++
        return n
    }

    suspend fun autoRecordAll(today: LocalDate, baseCurrency: String): Int {
        val store = repository.recurring
        val payloads = store.payloads()
        var n = 0
        for (e in store.entries()) {
            if (e.stopped || !e.autoRecord) continue
            val p = payloads[e.templateId] ?: continue
            n += catchUp(e, p, today, baseCurrency)
        }
        return n
    }

    private suspend fun toTransaction(entry: RecurringEntry, date: LocalDate, p: TemplatePayload, baseCurrency: String): Int? {
        val note = TemplatePayload.fill(p.note, date)?.takeIf { it.isNotBlank() }
        val invoice = TemplatePayload.fill(p.invoiceNumber, date)?.takeIf { it.isNotBlank() }
        val currency = p.currency ?: baseCurrency
        val type = p.type.lowercase()

        if (p.isMulti && type != "transfer") {
            val byAccount = p.multiType.equals("Account", ignoreCase = true)
            val lines = p.rows.mapNotNull { r ->
                val acc = (if (byAccount) r.accountId else p.accountId) ?: return@mapNotNull null
                val rowNote = listOfNotNull(r.note?.trim()?.takeIf { it.isNotEmpty() }, note).joinToString(" / ").ifBlank { null }
                TransactionLineData(
                    accountId = acc,
                    categoryId = if (byAccount) p.categoryId else r.categoryId,
                    amount = r.amount,
                    amountOriginal = r.amount,
                    currencyCode = r.currency ?: currency,
                    amountBase = r.amount,
                    isDiscretionary = p.discretionary,
                    note = rowNote,
                    tags = r.tags
                )
            }
            if (lines.isEmpty()) return null
            val tagIds = (p.tagIds + p.rows.flatMap { r -> r.tags?.split(",")?.mapNotNull { it.trim().toIntOrNull() } ?: emptyList() }).distinct()
            return addTransaction(
                date = date.toString(), time = entry.time, note = null,
                type = if (type == "income") "multi_income" else "multi_expense",
                lines = lines, tags = tagIds, partyId = p.partyId,
                subName = p.subName, subFrequency = p.subFrequency, subFrequencyUnit = p.subFrequencyUnit,
                merchantName = p.merchant, invoiceNumber = invoice, dueDays = p.dueDays,
                baseCurrency = baseCurrency, goalId = p.goalId,
                subEffectiveFrom = null
            )
        }

        val account = p.accountId ?: return null
        val base = p.baseTotal.takeIf { it > 0 } ?: return null
        val line = TransactionLineData(
            accountId = account,
            toAccountId = if (type == "transfer") p.toAccountId else null,
            categoryId = if (type == "transfer") null else p.categoryId,
            amount = base,
            amountOriginal = p.amount ?: base,
            currencyCode = currency,
            amountBase = base,
            isNegotiated = p.negotiated,
            negotiationAmountOriginal = p.negotiationOriginal,
            isDiscretionary = p.discretionary,
            fuelPricePerLiter = p.fuelPricePerLiter
        )
        if (type == "transfer" && line.toAccountId == null) return null
        return addTransaction(
            date = date.toString(), time = entry.time, note = note, type = type,
            lines = listOf(line), tags = p.tagIds, partyId = p.partyId, toPartyId = p.toPartyId,
            subName = p.subName, subFrequency = p.subFrequency, subFrequencyUnit = p.subFrequencyUnit,
            merchantName = p.merchant, invoiceNumber = invoice, dueDays = p.dueDays,
            baseCurrency = baseCurrency, goalId = p.goalId,
            subEffectiveFrom = null
        )
    }
}
