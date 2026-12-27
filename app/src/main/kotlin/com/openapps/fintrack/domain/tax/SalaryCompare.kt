/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.domain.tax

import kotlin.math.min

enum class PfMode(val label: String) {
    FULL("12% of basic"),
    CAPPED("12% of ₹15,000 basic"),
    NONE("No PF"),
    OTHER("Other amount")
}

enum class RegimeChoice(val label: String) { BEST("Lower of the two"), NEW("New regime"), OLD("Old regime") }

data class SalaryPackage(
    val ctc: Double,
    val variablePay: Double = 0.0,
    val basicAmount: Double? = null,
    val hraAmount: Double? = null,
    val pfMode: PfMode = PfMode.FULL,
    val otherEmployerPf: Double = 0.0,
    val otherEmployeePf: Double? = null,
    val gratuityInCtc: Boolean = true,
    val gratuityAmount: Double? = null,
    val employerNps: Double = 0.0,
    val professionalTax: Double = 2_400.0
)

data class SalaryContext(
    val age: AgeGroup = AgeGroup.BELOW_60,
    val regime: RegimeChoice = RegimeChoice.BEST,
    val rentPaid: Double = 0.0,
    val metroCity: Boolean = false,
    val other80C: Double = 0.0,
    val nps80CCD1B: Double = 0.0,
    val health80DSelf: Double = 0.0,
    val health80DParents: Double = 0.0,
    val parentsSenior: Boolean = false,
    val homeLoanInterest: Double = 0.0,
    val otherDeductions: Double = 0.0,
    val variablePayoutPct: Double = 1.0,
    val rules: TaxYearRules = IndiaTaxYears.all.first()
)

data class SalaryBreakdown(
    val pkg: SalaryPackage,
    val fixedCtc: Double,
    val variablePaid: Double,
    val basic: Double,
    val hra: Double,
    val employerPf: Double,
    val employeePf: Double,
    val gratuity: Double,
    val employerNps: Double,
    val grossSalary: Double,
    val fixedGross: Double,
    val tax: TaxResult,
    val otherRegimeTax: Double,
    val fixedTax: TaxResult,
    val taxOnFixed: Double,
    val monthlyTds: Double,
    val bonusTds: Double,
    val monthlyInHand: Double,
    val variableInHand: Double,
    val yearlyInHand: Double,
    val retirement: Double
) {
    val regime: TaxRegime get() = tax.regime
    val effectiveTaxRate: Double get() = if (grossSalary > 0) tax.totalTax / grossSalary else 0.0
}

data class SalaryComparison(
    val current: SalaryBreakdown,
    val offered: SalaryBreakdown,
    val ctcIncrease: Double,
    val ctcIncreasePct: Double,
    val grossIncrease: Double,
    val grossIncreasePct: Double,
    val fixedIncreasePct: Double,
    val taxIncrease: Double,
    val inHandIncrease: Double,
    val inHandIncreasePct: Double,
    val monthlyInHandIncrease: Double,
    val retirementIncrease: Double,
    val marginalTaxRate: Double,
    val keptAsCashPct: Double,
    val insights: List<String>
)

object SalaryCompare {
    private const val PF_RATE = 0.12
    private const val PF_WAGE_CEILING = 15_000.0 * 12
    private const val GRATUITY_RATE = 0.0481
    const val DEFAULT_BASIC_SHARE = 0.50
    const val DEFAULT_HRA_SHARE = 0.40

    fun breakdown(p: SalaryPackage, c: SalaryContext): SalaryBreakdown {
        val fixedCtc = (p.ctc - p.variablePay).coerceAtLeast(0.0)
        val basic = (p.basicAmount ?: fixedCtc * DEFAULT_BASIC_SHARE).coerceIn(0.0, fixedCtc)
        val pfBase = when (p.pfMode) { PfMode.FULL -> basic; PfMode.CAPPED -> min(basic, PF_WAGE_CEILING); PfMode.NONE, PfMode.OTHER -> 0.0 }
        val employerPf = if (p.pfMode == PfMode.OTHER) p.otherEmployerPf.coerceIn(0.0, fixedCtc) else pfBase * PF_RATE
        val gratuity = when {
            !p.gratuityInCtc -> 0.0
            p.gratuityAmount != null -> p.gratuityAmount.coerceIn(0.0, fixedCtc)
            else -> basic * GRATUITY_RATE
        }
        val variablePaid = p.variablePay * c.variablePayoutPct
        val fixedGross = (fixedCtc - gratuity).coerceAtLeast(0.0)
        val gross = fixedGross + variablePaid
        val employeePf = if (p.pfMode == PfMode.OTHER) (p.otherEmployeePf ?: employerPf).coerceAtLeast(0.0) else pfBase * PF_RATE
        val hra = (p.hraAmount ?: basic * DEFAULT_HRA_SHARE).coerceIn(0.0, (fixedCtc - basic).coerceAtLeast(0.0))

        fun taxInput(regime: TaxRegime, salary: Double) = TaxInput(
            regime = regime, age = c.age, grossSalary = salary, basicSalary = basic,
            hraReceived = if (regime == TaxRegime.OLD) hra else 0.0, rentPaid = c.rentPaid, metroCity = c.metroCity,
            professionalTax = p.professionalTax, employeePf = employeePf,
            other80C = c.other80C, nps80CCD1B = c.nps80CCD1B,
            health80DSelf = c.health80DSelf, health80DParents = c.health80DParents, parentsSenior = c.parentsSenior,
            homeLoanInterest = c.homeLoanInterest, otherDeductions = c.otherDeductions,
            employerNps = p.employerNps, employerPf = employerPf
        )
        val newT = IndiaIncomeTax.compute(taxInput(TaxRegime.NEW, gross), c.rules)
        val oldT = IndiaIncomeTax.compute(taxInput(TaxRegime.OLD, gross), c.rules)
        val chosen = when (c.regime) {
            RegimeChoice.NEW -> newT
            RegimeChoice.OLD -> oldT
            RegimeChoice.BEST -> if (oldT.totalTax < newT.totalTax) oldT else newT
        }
        val other = if (chosen.regime == TaxRegime.NEW) oldT.totalTax else newT.totalTax
        val fixedTax = IndiaIncomeTax.compute(taxInput(chosen.regime, fixedGross), c.rules)
        val taxOnFixed = fixedTax.totalTax

        val monthly = (fixedGross - employerPf - employeePf - p.employerNps - p.professionalTax - taxOnFixed) / 12.0
        val variableInHand = variablePaid - (chosen.totalTax - taxOnFixed)
        val yearly = gross - employerPf - employeePf - p.employerNps - p.professionalTax - chosen.totalTax
        return SalaryBreakdown(
            pkg = p, fixedCtc = fixedCtc, variablePaid = variablePaid, basic = basic, hra = hra,
            employerPf = employerPf, employeePf = employeePf, gratuity = gratuity, employerNps = p.employerNps,
            grossSalary = gross, fixedGross = fixedGross, tax = chosen, otherRegimeTax = other, fixedTax = fixedTax, taxOnFixed = taxOnFixed,
            monthlyTds = taxOnFixed / 12.0, bonusTds = (chosen.totalTax - taxOnFixed).coerceAtLeast(0.0),
            monthlyInHand = monthly, variableInHand = variableInHand, yearlyInHand = yearly,
            retirement = employeePf + employerPf + p.employerNps + gratuity
        )
    }

    fun compare(current: SalaryPackage, offered: SalaryPackage, c: SalaryContext): SalaryComparison {
        val a = breakdown(current, c)
        val b = breakdown(offered, c)
        fun pct(new: Double, old: Double) = if (old > 0) (new - old) / old else 0.0
        val ctcUp = b.pkg.ctc - a.pkg.ctc
        val grossUp = b.grossSalary - a.grossSalary
        val taxUp = b.tax.totalTax - a.tax.totalTax
        val inHandUp = b.yearlyInHand - a.yearlyInHand
        val retireUp = b.retirement - a.retirement
        val insights = mutableListOf<String>()

        if (ctcUp != 0.0) {
            val gratuityUp = b.gratuity - a.gratuity
            insights += "Of the ${rs(ctcUp)} CTC ${if (ctcUp > 0) "increase" else "decrease"}: ${rs(inHandUp)} reaches your bank, ${rs(taxUp)} goes in tax, " +
                "${rs(retireUp - gratuityUp)} into PF/NPS and ${rs(gratuityUp)} into gratuity" +
                (if (b.variablePaid != b.pkg.variablePay || a.variablePaid != a.pkg.variablePay) ", and the rest is variable pay you don't expect to be paid." else ".")
        }
        val taxableUp = b.tax.taxableIncome - a.tax.taxableIncome
        if (taxableUp > 0) insights += "Each extra ₹100 of taxable salary is taxed about ₹${"%.0f".format(100 * taxUp / taxableUp)} (your marginal rate on this raise)."
        val ctcPct = pct(b.pkg.ctc, a.pkg.ctc)
        val inHandPct = pct(b.yearlyInHand, a.yearlyInHand)
        if (ctcUp > 0 && inHandPct < ctcPct - 0.005)
            insights += "In-hand pay rises ${pc(inHandPct)} against a ${pc(ctcPct)} CTC rise: tax and retirement contributions take a bigger share of the new salary."
        val varShareA = if (a.pkg.ctc > 0) a.pkg.variablePay / a.pkg.ctc else 0.0
        val varShareB = if (b.pkg.ctc > 0) b.pkg.variablePay / b.pkg.ctc else 0.0
        if (varShareB > varShareA + 0.02)
            insights += "The new package has more variable pay (${pc(varShareB)} of CTC against ${pc(varShareA)}). Fixed pay rises only ${pc(pct(b.fixedCtc, a.fixedCtc))}; the rest depends on the bonus being paid."
        val rebateLimit = c.rules.newRebateLimit
        if (a.tax.regime == TaxRegime.NEW && a.tax.taxableIncome <= rebateLimit && b.tax.taxableIncome > rebateLimit)
            insights += "The new salary crosses the ₹12 lakh rebate limit, so tax starts on the whole income (with marginal relief just above it)."
        listOf(5_000_000.0 to "₹50 lakh", 10_000_000.0 to "₹1 crore").forEach { (t, name) ->
            if (a.tax.taxableIncome <= t && b.tax.taxableIncome > t) insights += "Taxable income crosses $name, so surcharge applies."
        }
        if (a.regime != b.regime) insights += "The better regime changes: ${a.regime.label.lowercase()} now, ${b.regime.label.lowercase()} with the new salary."
        else if (c.regime == RegimeChoice.BEST) insights += "The ${b.regime.label.lowercase()} gives lower tax for both salaries."
        if (retireUp > 0) insights += "Retirement savings (PF, NPS, gratuity) grow by ${rs(retireUp)} a year; that's money you get later, not now."
        return SalaryComparison(
            current = a, offered = b,
            ctcIncrease = ctcUp, ctcIncreasePct = ctcPct,
            grossIncrease = grossUp, grossIncreasePct = pct(b.grossSalary, a.grossSalary),
            fixedIncreasePct = pct(b.fixedCtc, a.fixedCtc),
            taxIncrease = taxUp, inHandIncrease = inHandUp, inHandIncreasePct = inHandPct,
            monthlyInHandIncrease = b.monthlyInHand - a.monthlyInHand,
            retirementIncrease = retireUp,
            marginalTaxRate = (b.tax.taxableIncome - a.tax.taxableIncome).let { if (it != 0.0) taxUp / it else 0.0 },
            keptAsCashPct = if (ctcUp != 0.0) inHandUp / ctcUp else 0.0,
            insights = insights
        )
    }

    private val inr = java.text.NumberFormat.getIntegerInstance(java.util.Locale("en", "IN"))
    private fun rs(v: Double) = (if (v < 0) "−₹" else "₹") + inr.format(kotlin.math.abs(kotlin.math.round(v)).toLong())
    private fun pc(v: Double) = "%.1f%%".format(v * 100)
}
