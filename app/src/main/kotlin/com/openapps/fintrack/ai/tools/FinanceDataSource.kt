/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.tools

import java.time.LocalDate

interface FinanceDataSource {

    suspend fun query(sql: String, args: List<Any>): List<Map<String, Any?>>

    suspend fun accountBalances(asOf: LocalDate): List<AccountBalanceInfo>
    suspend fun groupBalances(asOf: LocalDate): List<GroupBalanceInfo>
    suspend fun budgets(today: LocalDate): List<BudgetInfo>
    suspend fun loans(includeClosed: Boolean): List<LoanInfo>
    suspend fun creditCards(): List<CardInfo>
    suspend fun partyDues(asOf: LocalDate): List<DueInfo>
    suspend fun recurring(): List<RecurringInfo>
    suspend fun fixedDeposits(): List<FdInfo>
}

data class AccountBalanceInfo(
    val id: Int,
    val name: String,
    val type: String,
    val group: String?,
    val balanceMinor: Long,
    val creditLimitMinor: Long? = null
)

data class GroupBalanceInfo(val name: String, val isMajor: Boolean, val balanceMinor: Long)

data class BudgetInfo(
    val name: String,
    val duration: String,
    val budget: Double,
    val actual: Double,
    val projected: Double?,
    val from: String,
    val to: String,
    val higherIsBetter: Boolean,
    val rollover: Double = 0.0
)

data class LoanInfo(
    val name: String,
    val isLending: Boolean,
    val outstanding: Double,
    val installment: Double,
    val ratePct: Double,
    val nextDue: LocalDate?,
    val periodsLeft: Int,
    val closed: Boolean
)

data class CardInfo(
    val name: String,
    val unbilledMinor: Long,
    val cycleStart: LocalDate,
    val cycleEnd: LocalDate,
    val dueDate: LocalDate,
    val creditLimitMinor: Long?
)

data class DueInfo(val name: String, val balanceMinor: Long)

data class RecurringInfo(val name: String, val amount: Double?, val frequency: String, val lastDate: String?, val detected: Boolean)

data class FdInfo(
    val account: String,
    val last4: String?,
    val outstanding: Double,
    val maturity: LocalDate?
)
