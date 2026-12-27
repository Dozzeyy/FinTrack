/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.domain.performance

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.pow

data class CashFlow(val date: LocalDate, val amount: Double)

data class InvestmentReturn(
    val name: String,
    val netInvested: Double,
    val value: Double,
    val firstDate: LocalDate?,
    val xirr: Double?
) {
    val gain: Double get() = value - netInvested
    val gainPct: Double? get() = if (netInvested > 0) gain / netInvested * 100 else null
}

data class InterestItem(val name: String, val amount: Double, val estimated: Boolean)

data class InterestCost(val items: List<InterestItem>) {
    val total: Double get() = items.sumOf { it.amount }
}

data class Runway(
    val liquid: Double,
    val monthlyOutflow: Double,
    val monthlyEssential: Double,
    val months: Double?,
    val essentialMonths: Double?
)

data class LoanTerms(
    val id: Long,
    val name: String,
    val principal: Double,
    val annualRatePct: Double,
    val frequency: String,
    val installment: Double,
    val gapInterest: Double = 0.0
)

object MoneyHealth {

    fun xirr(flows: List<CashFlow>): Double? {
        if (flows.size < 2 || flows.none { it.amount < 0 } || flows.none { it.amount > 0 }) return null
        val t0 = flows.minOf { it.date }
        fun npv(r: Double) = flows.sumOf { it.amount / (1 + r).pow(ChronoUnit.DAYS.between(t0, it.date) / 365.0) }
        var lo = -0.9999; var hi = 10.0
        var fLo = npv(lo); val fHi = npv(hi)
        if (fLo.isNaN() || fHi.isNaN() || fLo * fHi > 0) return null
        repeat(200) {
            val mid = (lo + hi) / 2
            val fMid = npv(mid)
            if (abs(fMid) < 1e-7) return mid
            if (fLo * fMid < 0) hi = mid else { lo = mid; fLo = fMid }
        }
        return (lo + hi) / 2
    }

    fun investmentReturn(name: String, flows: List<CashFlow>, value: Double, today: LocalDate, minDays: Long = 180): InvestmentReturn {
        val first = flows.minOfOrNull { it.date }
        val net = -flows.sumOf { it.amount }
        val rate = if (first != null && ChronoUnit.DAYS.between(first, today) >= minDays && value >= 0)
            xirr(flows + CashFlow(today, value)) else null
        return InvestmentReturn(name, net, value, first, rate)
    }

    fun realReturn(nominal: Double, inflation: Double): Double = (1 + nominal) / (1 + inflation) - 1

    private fun periodsPerYear(freq: String) = when (freq.uppercase()) {
        "QUARTERLY" -> 4; "HALF_YEARLY" -> 2; "YEARLY" -> 1; else -> 12
    }

    fun interestSchedule(loan: LoanTerms, payments: Int): List<Double> {
        val r = loan.annualRatePct / 100 / periodsPerYear(loan.frequency)
        var balance = loan.principal
        val out = ArrayList<Double>(payments)
        for (k in 0 until payments) {
            if (balance <= 0.005) { out.add(0.0); continue }
            var interest = balance * r
            if (k == 0) interest += loan.gapInterest
            val principalPart = (loan.installment - interest).coerceAtLeast(0.0)
            balance -= principalPart
            out.add(interest)
        }
        return out
    }

    fun loanInterest(loan: LoanTerms, repayments: List<LocalDate>, start: LocalDate, end: LocalDate): Double {
        val sorted = repayments.sorted()
        val schedule = interestSchedule(loan, sorted.size)
        return sorted.withIndex().filter { (_, d) -> !d.isBefore(start) && !d.isAfter(end) }.sumOf { (i, _) -> schedule[i] }
    }

    val chargeWords = listOf(
        "interest", "finance charge", "late fee", "late payment", "penalty", "overdue", "annual fee", "processing fee",
        "bank charge", "service charge", "zinsen", "gebühr", "interés", "comisión", "recargo", "процент", "штраф", "комисси", "利息", "滞纳金", "手续费"
    )

    fun isCharge(category: String?, note: String?): Boolean {
        val text = ((category ?: "") + " " + (note ?: "")).lowercase()
        return chargeWords.any { it in text }
    }

    fun runway(liquid: Double?, monthlyOutflow: Double, monthlyEssential: Double): Runway? {
        if (liquid == null) return null
        return Runway(
            liquid, monthlyOutflow, monthlyEssential,
            if (monthlyOutflow > 0) (liquid / monthlyOutflow).coerceAtLeast(0.0) else null,
            if (monthlyEssential > 0) (liquid / monthlyEssential).coerceAtLeast(0.0) else null
        )
    }
}
