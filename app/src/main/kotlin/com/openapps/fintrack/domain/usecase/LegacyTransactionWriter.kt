/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later

 This program is free software: you can redistribute it and/or modify
 it under the terms of the GNU General Public License as published by
 the Free Software Foundation, either version 3 of the License, or
 (at your option) any later version.

 This program is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.
 */

package com.openapps.fintrack.domain.usecase

import android.util.Log
import com.openapps.fintrack.data.TransactionLegacy
import com.openapps.fintrack.domain.repository.FinanceRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

object LegacyTransactionWriter {

    private val repairMutex = Mutex()

    suspend fun write(repository: FinanceRepository, baseCurrency: String, t: TransactionLegacy): Int {
        val categoryType = t.categoryId?.let { id ->
            repository.getAllCategories().first().find { it.id == id }?.type?.lowercase()
        }
        val type = when {
            t.categoryId == null && t.toAccountId != null -> "transfer"
            categoryType == "income" -> "income"
            else -> "expense"
        }
        val tagIds = t.tags?.split(",")?.mapNotNull { it.trim().toIntOrNull() }?.distinct() ?: emptyList()
        return AddTransactionUseCase(repository)(
            date = t.date,
            time = t.time,
            note = t.note,
            type = type,
            lines = listOf(
                TransactionLineData(
                    accountId = t.accountId,
                    toAccountId = t.toAccountId,
                    categoryId = if (type == "transfer") null else t.categoryId,
                    amount = t.amount,
                    amountOriginal = t.amountOriginal ?: t.amount,
                    currencyCode = t.currencyCode ?: baseCurrency,
                    amountBase = t.amountBase ?: t.amount,
                    isDiscretionary = t.isDiscretionary,
                    tags = t.tags,
                    odometerValue = t.odometerValue,
                    fuelPricePerLiter = t.fuelPricePerLiter
                )
            ),
            tags = tagIds,
            partyId = t.partyId,
            toPartyId = t.toPartyId,
            subName = t.subName,
            subFrequency = t.subFrequency,
            subFrequencyUnit = t.subFrequencyUnit,
            merchantName = t.merchantName,
            invoiceNumber = t.invoiceNumber,
            dueDays = t.dueDays,
            baseCurrency = baseCurrency,
            subEffectiveFrom = null
        )
    }

    suspend fun repairHiddenRows(repository: FinanceRepository, baseCurrency: String): Pair<Int, Int> = repairMutex.withLock {
        var copied = 0
        var removed = 0
        try {
            val hidden = repository.getHiddenLegacyLoanRows()
            if (hidden.isNotEmpty()) {
                val visible = repository.getAllTransactionsWithDetails().first()
                for (row in hidden) {
                    val alreadyThere = visible.any { v ->
                        v.transaction.date.take(10) == row.date.take(10) &&
                            v.transaction.accountId == row.accountId &&
                            v.transaction.toAccountId == row.toAccountId &&
                            abs(v.transaction.amount - row.amount) < 0.005 &&
                            (v.transaction.note ?: "") == (row.note ?: "")
                    }
                    if (!alreadyThere) {
                        write(repository, baseCurrency, row)
                        copied++
                    }
                    repository.deleteTransactionLegacy(row.id)
                }
            }
            removed = repository.deleteHiddenAutoRecordedLegacyRows()
            if (copied > 0 || removed > 0) {
                Log.i("LegacyRepair", "Copied $copied hidden loan rows, removed $removed hidden auto-recorded subscription rows")
            }
        } catch (e: Exception) {
            Log.w("LegacyRepair", "Could not repair hidden legacy rows", e)
        }
        copied to removed
    }
}
