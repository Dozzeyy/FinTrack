/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ui

import com.openapps.fintrack.data.TemplateLegacy
import com.openapps.fintrack.domain.recurring.PayloadRow
import com.openapps.fintrack.domain.recurring.TemplatePayload

val TEMPLATE_FIELD_GROUPS = listOf(
    "type", "account", "category", "amount", "note", "tags", "merchant", "party",
    "flags", "invoice", "goal", "fuel", "subscription", "multi"
)

private fun num(s: String): Double? = s.takeIf { it.isNotBlank() }?.let { evaluateExpression(it) }?.takeIf { it > 0 }

fun AddTransactionState.toPayload(tagIds: List<Int>, viewModel: ExpenseViewModel): TemplatePayload {
    val foreign = viewModel.enableMultiCurrency && type != "transfer" && foreignCurrency != viewModel.baseCurrency
    val amt = if (foreign) num(amountForeign) else num(amount)
    val base = if (foreign) num(amountLocal) else amt
    return TemplatePayload(
        type = type,
        amount = amt,
        currency = if (foreign) foreignCurrency else viewModel.baseCurrency,
        amountBase = base,
        accountId = selectedAccountId,
        toAccountId = if (type == "transfer") selectedToAccountId else null,
        categoryId = if (type == "transfer") null else selectedCategoryId,
        partyId = selectedPartyId,
        toPartyId = selectedToPartyId,
        note = note.ifBlank { null },
        merchant = merchantName.ifBlank { null },
        tagIds = tagIds,
        discretionary = isDiscretionary,
        negotiated = isNegotiated,
        negotiationOriginal = if (isNegotiated) num(negotiationAmountOriginal) else null,
        invoiceNumber = invoiceNumber.ifBlank { null },
        dueDays = dueDays.toIntOrNull(),
        goalId = if (isForGoal) selectedGoalId else null,
        fuelPricePerLiter = fuelPricePerLiter.toDoubleOrNull()?.takeIf { it > 0 },
        fdLast4 = fdLast4.ifBlank { null },
        multiType = if (isMultiEntry && type != "transfer") multiEntryType else null,
        rows = if (isMultiEntry && type != "transfer") multiEntryRows.filter { it.amount.isNotBlank() }.map {
            PayloadRow(it.categoryId, it.accountId, num(it.amount) ?: 0.0, it.note?.ifBlank { null }, it.currencyCode, it.tags?.ifBlank { null })
        } else emptyList(),
        subName = if (isSubscription) subName.ifBlank { null } else null,
        subFrequency = if (isSubscription) subFrequency.toIntOrNull() else null,
        subFrequencyUnit = if (isSubscription) subFrequencyUnit else null
    )
}

fun TemplatePayload.toLegacy(name: String, id: Int = 0): TemplateLegacy = TemplateLegacy(
    id = id,
    name = name.trim(),
    type = type,
    accountId = accountId,
    toAccountId = toAccountId,
    categoryId = categoryId,
    amount = amountBase ?: amount,
    note = note,
    tags = tagIds.takeIf { it.isNotEmpty() }?.joinToString(","),
    multiEntries = rows.takeIf { it.isNotEmpty() }?.joinToString("|") { "${it.categoryId}:${it.amount}:${it.note ?: ""}:${it.currency ?: ""}:${it.tags ?: ""}" },
    subName = subName,
    subFrequency = subFrequency
)

fun AddTransactionState.applyPayload(p: TemplatePayload, selectedTagIds: MutableList<Int>, viewModel: ExpenseViewModel, skip: Set<String>) {
    fun on(g: String) = g !in skip
    if (on("type")) {
        type = p.type
        if (p.type == "transfer") { selectedCategoryId = null } else selectedToAccountId = null
    }
    if (on("account")) {
        selectedAccountId = p.accountId ?: selectedAccountId
        if (p.type == "transfer") selectedToAccountId = p.toAccountId
    }
    if (on("category") && p.type != "transfer") selectedCategoryId = p.categoryId ?: selectedCategoryId
    if (on("amount")) {
        val a = p.amount ?: p.amountBase
        if (a != null) {
            val cur = p.currency ?: viewModel.baseCurrency
            if (viewModel.enableMultiCurrency && cur != viewModel.baseCurrency) {
                foreignCurrency = cur
                amountForeign = plainNumber(a)
                amountLocal = plainNumber(p.amountBase ?: a)
                amount = plainNumber(a)
            } else {
                foreignCurrency = viewModel.baseCurrency
                amount = plainNumber(p.amountBase ?: a)
                amountForeign = amount
                amountLocal = amount
            }
            amountTouched = true
        }
    }
    if (on("note")) note = p.note ?: ""
    if (on("tags")) { selectedTagIds.clear(); selectedTagIds.addAll(p.tagIds) }
    if (on("merchant")) merchantName = p.merchant ?: ""
    if (on("party")) { selectedPartyId = p.partyId; selectedToPartyId = p.toPartyId }
    if (on("flags")) {
        isDiscretionary = p.discretionary
        isNegotiated = p.negotiated
        negotiationAmountOriginal = p.negotiationOriginal?.let { plainNumber(it) } ?: ""
    }
    if (on("invoice")) { invoiceNumber = p.invoiceNumber ?: ""; dueDays = p.dueDays?.toString() ?: "" }
    if (on("goal")) { isForGoal = p.goalId != null; selectedGoalId = p.goalId }
    if (on("fuel")) fuelPricePerLiter = p.fuelPricePerLiter?.let { plainNumber(it) } ?: ""
    if (on("subscription")) {
        if (p.subName != null) {
            isSubscription = true
            subName = p.subName
            subFrequency = p.subFrequency?.toString() ?: ""
            subFrequencyUnit = p.subFrequencyUnit ?: "MONTHS"
            isExistingSubscription = true
        } else isSubscription = false
    }
    if (on("multi")) {
        if (p.isMulti && p.type != "transfer") {
            isMultiEntry = true
            multiEntryType = p.multiType ?: "Category"
            multiEntryRows.clear()
            p.rows.forEach { r ->
                multiEntryRows.add(MultiEntryRow(categoryId = r.categoryId, accountId = r.accountId, amount = plainNumber(r.amount), note = r.note, tags = r.tags, currencyCode = r.currency ?: viewModel.baseCurrency))
            }
        } else isMultiEntry = false
    }
}
