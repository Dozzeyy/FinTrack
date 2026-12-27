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

package com.openapps.fintrack.domain.model

import java.time.LocalDate

data class CcCycleInfo(
    val accountId: Int,
    val accountName: String,
    val cycleStartDate: LocalDate,
    val cycleEndDate: LocalDate,
    val dueDate: LocalDate,
    val daysRemaining: Long,
    val unbilledAmount: Long, 
    val statementBalance: Long, 
    val interestFreeDaysLeft: Long
)

data class SmartCardSuggestion(
    val bestAccountId: Int,
    val reason: String
)

data class CcCycleDates(
    val currentCycleStart: LocalDate,
    val currentCycleEnd: LocalDate,
    val lastCycleStart: LocalDate,
    val lastCycleEnd: LocalDate,
    val nextDueDate: LocalDate
)

fun calculateCcCycle(
    today: LocalDate,
    rawStartDay: Int?,
    rawEndDay: Int?,
    rawDaysPost: Int?,
    isPaid: Boolean = false
): CcCycleDates {
    val startDay = (rawStartDay ?: 1).coerceIn(1, 31)
    val endDay = (rawEndDay ?: if (startDay == 1) 31 else startDay - 1).coerceIn(1, 31)
    val daysPost = (rawDaysPost ?: 20).coerceAtLeast(0)

    val candidateEnd = try {
        val lastDay = today.lengthOfMonth()
        LocalDate.of(today.year, today.monthValue, endDay.coerceAtMost(lastDay))
    } catch (e: Exception) {
        today
    }

    val currentCycleEnd: LocalDate
    val currentCycleStart: LocalDate

    if (today.isAfter(candidateEnd)) {
        val nextMonthEnd = candidateEnd.plusMonths(1)
        val lastDay = nextMonthEnd.lengthOfMonth()
        currentCycleEnd = LocalDate.of(nextMonthEnd.year, nextMonthEnd.monthValue, endDay.coerceAtMost(lastDay))

        currentCycleStart = if (startDay > endDay || startDay == endDay) {
            candidateEnd.withDayOfMonth(startDay.coerceAtMost(candidateEnd.lengthOfMonth()))
        } else {
            currentCycleEnd.withDayOfMonth(startDay.coerceAtMost(currentCycleEnd.lengthOfMonth()))
        }
    } else {
        currentCycleEnd = candidateEnd

        currentCycleStart = if (startDay > endDay || startDay == endDay) {
            val prevMonth = candidateEnd.minusMonths(1)
            prevMonth.withDayOfMonth(startDay.coerceAtMost(prevMonth.lengthOfMonth()))
        } else {
            candidateEnd.withDayOfMonth(startDay.coerceAtMost(candidateEnd.lengthOfMonth()))
        }
    }

    val lastCycleEnd = currentCycleStart.minusDays(1)
    val lastCycleStart = if (startDay > endDay || startDay == endDay) {
        val prevMonth = lastCycleEnd.minusMonths(1)
        prevMonth.withDayOfMonth(startDay.coerceAtMost(prevMonth.lengthOfMonth()))
    } else {
        lastCycleEnd.withDayOfMonth(startDay.coerceAtMost(lastCycleEnd.lengthOfMonth()))
    }

    val lastDueDate = lastCycleEnd.plusDays(daysPost.toLong())
    val currentDueDate = currentCycleEnd.plusDays(daysPost.toLong())

    val nextDueDate = if (isPaid || today.isAfter(lastDueDate)) {
        currentDueDate
    } else {
        lastDueDate
    }

    return CcCycleDates(
        currentCycleStart = currentCycleStart,
        currentCycleEnd = currentCycleEnd,
        lastCycleStart = lastCycleStart,
        lastCycleEnd = lastCycleEnd,
        nextDueDate = nextDueDate
    )
}

fun interestFreeDaysForPurchase(
    purchaseDate: LocalDate,
    startDay: Int?,
    endDay: Int?,
    daysPostCycle: Int?
): Long {
    val cycle = calculateCcCycle(purchaseDate, startDay, endDay, daysPostCycle, isPaid = true)
    return java.time.temporal.ChronoUnit.DAYS.between(purchaseDate, cycle.nextDueDate)
}

fun ccPaidKey(accountId: Int, startDay: Int?, endDay: Int?, daysPost: Int?, today: LocalDate = LocalDate.now()): String =
    "${accountId}_" + calculateCcCycle(today, startDay, endDay, daysPost, isPaid = false)
        .lastCycleEnd.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM"))

fun ccBaseAmount(t: com.openapps.fintrack.data.TransactionWithDetails): Double =
    t.transaction.amountBase ?: t.transaction.amount

fun ccSignedOnCard(t: com.openapps.fintrack.data.TransactionWithDetails, cardId: Int): Double = when {
    t.transaction.reconciliationStatus.equals("VOID", ignoreCase = true) -> 0.0
    t.transaction.toAccountId == cardId -> ccBaseAmount(t)
    t.transaction.accountId == cardId && t.categoryType.equals("income", ignoreCase = true) -> ccBaseAmount(t)
    t.transaction.accountId == cardId -> -ccBaseAmount(t)
    else -> 0.0
}
