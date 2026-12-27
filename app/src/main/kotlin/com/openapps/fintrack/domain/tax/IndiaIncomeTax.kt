/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.domain.tax

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

enum class TaxRegime(val label: String) { NEW("New regime"), OLD("Old regime") }

enum class AgeGroup(val label: String) { BELOW_60("Below 60"), SENIOR("60 to 79"), SUPER_SENIOR("80 and above") }

data class TaxYearRules(
    val label: String,
    val newSlabs: List<Pair<Double, Double>>,
    val newStandardDeduction: Double,
    val newRebateLimit: Double,
    val newRebateMax: Double,
    val oldStandardDeduction: Double,
    val oldRebateLimit: Double,
    val oldRebateMax: Double,
    val employerNpsNewPct: Double,
    val employerNpsOldPct: Double,
    val metroCities: List<String> = listOf("Delhi", "Mumbai", "Kolkata", "Chennai")
)

object IndiaTaxYears {
    private val fy2526Rules = TaxYearRules(
        label = "",
        newSlabs = listOf(
            400_000.0 to 0.0, 800_000.0 to 0.05, 1_200_000.0 to 0.10, 1_600_000.0 to 0.15,
            2_000_000.0 to 0.20, 2_400_000.0 to 0.25, Double.POSITIVE_INFINITY to 0.30
        ),
        newStandardDeduction = 75_000.0,
        newRebateLimit = 1_200_000.0, newRebateMax = 60_000.0,
        oldStandardDeduction = 50_000.0,
        oldRebateLimit = 500_000.0, oldRebateMax = 12_500.0,
        employerNpsNewPct = 0.14, employerNpsOldPct = 0.10
    )
    val all: List<TaxYearRules> = listOf(
        fy2526Rules.copy(
            label = "FY 2026-27 (AY 2027-28)",
            metroCities = listOf("Delhi", "Mumbai", "Kolkata", "Chennai", "Bengaluru", "Hyderabad", "Pune", "Ahmedabad")
        ),
        fy2526Rules.copy(label = "FY 2025-26 (AY 2026-27)")
    )
}

data class TaxInput(
    val regime: TaxRegime,
    val age: AgeGroup = AgeGroup.BELOW_60,
    val grossSalary: Double = 0.0,
    val basicSalary: Double = 0.0,
    val otherIncome: Double = 0.0,
    val savingsInterest: Double = 0.0,
    val hraReceived: Double = 0.0,
    val rentPaid: Double = 0.0,
    val metroCity: Boolean = false,
    val professionalTax: Double = 0.0,
    val employeePf: Double = 0.0,
    val other80C: Double = 0.0,
    val nps80CCD1B: Double = 0.0,
    val health80DSelf: Double = 0.0,
    val health80DParents: Double = 0.0,
    val parentsSenior: Boolean = false,
    val homeLoanInterest: Double = 0.0,
    val educationLoanInterest: Double = 0.0,
    val otherDeductions: Double = 0.0,
    val employerNps: Double = 0.0,
    val employerPf: Double = 0.0
)

data class SlabLine(val from: Double, val to: Double, val rate: Double, val taxable: Double, val tax: Double)

data class DeductionLine(val name: String, val claimed: Double, val allowed: Double, val note: String? = null)

data class TaxResult(
    val regime: TaxRegime,
    val grossIncome: Double,
    val exemptions: List<DeductionLine>,
    val deductions: List<DeductionLine>,
    val taxableIncome: Double,
    val slabs: List<SlabLine>,
    val taxOnIncome: Double,
    val rebate: Double,
    val rebateMarginalRelief: Double,
    val surchargeRate: Double,
    val surcharge: Double,
    val surchargeMarginalRelief: Double,
    val cess: Double,
    val totalTax: Double,
    val inHand: Double
) {
    val monthlyTax: Double get() = totalTax / 12.0
    val effectiveRate: Double get() = if (grossIncome > 0) totalTax / grossIncome else 0.0
    val totalDeductions: Double get() = exemptions.sumOf { it.allowed } + deductions.sumOf { it.allowed }
}

object IndiaIncomeTax {

    fun compute(i: TaxInput, rules: TaxYearRules = IndiaTaxYears.all.first()): TaxResult {
        val gross = i.grossSalary + i.otherIncome
        val exemptions = mutableListOf<DeductionLine>()
        val deductions = mutableListOf<DeductionLine>()
        val hasSalary = i.grossSalary > 0

        if (i.employerPf > 0) {
            val cap = i.basicSalary * 0.12
            exemptions += DeductionLine("Employer PF", i.employerPf, min(i.employerPf, cap), "max 12% of basic")
        }
        if (i.regime == TaxRegime.OLD) {
            if (i.hraReceived > 0) {
                val hra = hraExemption(i.hraReceived, i.basicSalary, i.rentPaid, i.metroCity)
                exemptions += DeductionLine("HRA exemption", i.hraReceived, hra, "least of HRA, ${if (i.metroCity) 50 else 40}% of basic, rent − 10% of basic")
            }
            if (hasSalary) exemptions += DeductionLine("Standard deduction", rules.oldStandardDeduction, min(rules.oldStandardDeduction, i.grossSalary))
            if (i.professionalTax > 0) exemptions += DeductionLine("Professional tax", i.professionalTax, min(i.professionalTax, 2_500.0), "max ₹2,500")
        } else if (hasSalary) {
            exemptions += DeductionLine("Standard deduction", rules.newStandardDeduction, min(rules.newStandardDeduction, i.grossSalary))
        }
        val salaryIncome = max(0.0, i.grossSalary - exemptions.sumOf { it.allowed })

        if (i.regime == TaxRegime.OLD) {
            if (i.homeLoanInterest > 0) deductions += DeductionLine("Home loan interest (24b)", i.homeLoanInterest, min(i.homeLoanInterest, 200_000.0), "max ₹2,00,000")
            val c80 = i.employeePf + i.other80C
            if (c80 > 0) deductions += DeductionLine("80C (incl. employee PF)", c80, min(c80, 150_000.0), "max ₹1,50,000")
            if (i.nps80CCD1B > 0) deductions += DeductionLine("80CCD(1B) NPS", i.nps80CCD1B, min(i.nps80CCD1B, 50_000.0), "max ₹50,000")
            val selfCap = if (i.age == AgeGroup.BELOW_60) 25_000.0 else 50_000.0
            if (i.health80DSelf > 0) deductions += DeductionLine("80D self and family", i.health80DSelf, min(i.health80DSelf, selfCap), "max ₹${fmt(selfCap)}")
            val parentCap = if (i.parentsSenior) 50_000.0 else 25_000.0
            if (i.health80DParents > 0) deductions += DeductionLine("80D parents", i.health80DParents, min(i.health80DParents, parentCap), "max ₹${fmt(parentCap)}")
            if (i.educationLoanInterest > 0) deductions += DeductionLine("80E education loan interest", i.educationLoanInterest, i.educationLoanInterest)
            if (i.savingsInterest > 0) {
                if (i.age == AgeGroup.BELOW_60) deductions += DeductionLine("80TTA savings interest", i.savingsInterest, min(i.savingsInterest, 10_000.0), "max ₹10,000")
                else deductions += DeductionLine("80TTB deposit interest", i.savingsInterest, min(i.savingsInterest, 50_000.0), "max ₹50,000")
            }
            if (i.otherDeductions > 0) deductions += DeductionLine("Other deductions", i.otherDeductions, i.otherDeductions)
        }
        if (i.employerNps > 0) {
            val pct = if (i.regime == TaxRegime.NEW) rules.employerNpsNewPct else rules.employerNpsOldPct
            val cap = i.basicSalary * pct
            deductions += DeductionLine("80CCD(2) employer NPS", i.employerNps, min(i.employerNps, cap), "max ${(pct * 100).toInt()}% of basic")
        }

        val beforeDeductions = salaryIncome + i.otherIncome
        val taxable = roundTo10(max(0.0, beforeDeductions - deductions.sumOf { it.allowed }))

        val slabTable = if (i.regime == TaxRegime.NEW) rules.newSlabs else oldSlabs(i.age)
        val slabs = slabLines(taxable, slabTable)
        val taxOnIncome = slabs.sumOf { it.tax }

        var rebate = 0.0
        var rebateRelief = 0.0
        if (i.regime == TaxRegime.NEW) {
            if (taxable <= rules.newRebateLimit) rebate = min(taxOnIncome, rules.newRebateMax)
            else {
                val excess = taxable - rules.newRebateLimit
                if (taxOnIncome > excess) rebateRelief = taxOnIncome - excess
            }
        } else if (taxable <= rules.oldRebateLimit) rebate = min(taxOnIncome, rules.oldRebateMax)
        val taxAfterRebate = max(0.0, taxOnIncome - rebate - rebateRelief)

        val (rate, threshold) = surchargeBand(taxable, i.regime)
        var surcharge = taxAfterRebate * rate
        var surchargeRelief = 0.0
        if (rate > 0) {
            val atThreshold = slabTax(threshold, slabTable)
            val prevRate = surchargeBand(threshold, i.regime).first
            val limit = atThreshold * (1 + prevRate) + (taxable - threshold)
            val withSurcharge = taxAfterRebate + surcharge
            if (withSurcharge > limit) {
                surchargeRelief = withSurcharge - limit
                surcharge = max(0.0, surcharge - surchargeRelief)
            }
        }
        val cess = (taxAfterRebate + surcharge) * 0.04
        val total = roundTo10(taxAfterRebate + surcharge + cess)
        val pt = if (hasSalary) i.professionalTax else 0.0
        return TaxResult(
            regime = i.regime, grossIncome = gross, exemptions = exemptions, deductions = deductions,
            taxableIncome = taxable, slabs = slabs, taxOnIncome = taxOnIncome,
            rebate = rebate, rebateMarginalRelief = rebateRelief,
            surchargeRate = rate, surcharge = surcharge, surchargeMarginalRelief = surchargeRelief,
            cess = cess, totalTax = total,
            inHand = gross - total - i.employeePf - pt - i.employerPf - i.employerNps
        )
    }

    fun hraExemption(hra: Double, basic: Double, rent: Double, metro: Boolean): Double =
        max(0.0, minOf(hra, basic * (if (metro) 0.5 else 0.4), rent - 0.1 * basic))

    fun oldSlabs(age: AgeGroup): List<Pair<Double, Double>> {
        val exempt = when (age) { AgeGroup.BELOW_60 -> 250_000.0; AgeGroup.SENIOR -> 300_000.0; AgeGroup.SUPER_SENIOR -> 500_000.0 }
        return listOf(exempt to 0.0) + listOf(500_000.0 to 0.05, 1_000_000.0 to 0.20, Double.POSITIVE_INFINITY to 0.30).filter { it.first > exempt }
    }

    private fun slabLines(income: Double, slabs: List<Pair<Double, Double>>): List<SlabLine> {
        var lower = 0.0
        return slabs.map { (upper, rate) ->
            val part = max(0.0, min(income, upper) - lower)
            SlabLine(lower, upper, rate, part, part * rate).also { lower = upper }
        }
    }

    private fun slabTax(income: Double, slabs: List<Pair<Double, Double>>) = slabLines(income, slabs).sumOf { it.tax }

    private fun surchargeBand(income: Double, regime: TaxRegime): Pair<Double, Double> = when {
        income > 50_000_000 && regime == TaxRegime.OLD -> 0.37 to 50_000_000.0
        income > 20_000_000 -> 0.25 to 20_000_000.0
        income > 10_000_000 -> 0.15 to 10_000_000.0
        income > 5_000_000 -> 0.10 to 5_000_000.0
        else -> 0.0 to 0.0
    }

    fun roundTo10(v: Double): Double = (v / 10.0).roundToLong() * 10.0

    private fun fmt(v: Double): String = java.text.NumberFormat.getIntegerInstance(java.util.Locale("en", "IN")).format(v.toLong())
}
