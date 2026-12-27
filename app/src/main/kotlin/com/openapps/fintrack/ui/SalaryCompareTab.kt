/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.domain.tax.*
import com.openapps.fintrack.ui.theme.finColors
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

private val inrFmt: NumberFormat = NumberFormat.getIntegerInstance(Locale("en", "IN"))
private fun rs(v: Double): String = (if (v < -0.5) "−₹" else "₹") + inrFmt.format(abs(kotlin.math.round(v)).toLong())
private fun signedRs(v: Double): String = (if (v > 0.5) "+" else "") + rs(v)
private fun pct(v: Double): String = (if (v > 0.0005) "+" else "") + "%.1f%%".format(v * 100)
private fun lakhs(v: Double): String = if (v >= 10_000_000) "₹%.2f Cr".format(v / 10_000_000) else "₹%.2f L".format(v / 100_000)

private class PackageForm(ctc: String) {
    var ctc by mutableStateOf(ctc)
    var variable by mutableStateOf("")
    var basicAmt by mutableStateOf("")
    var hraAmt by mutableStateOf("")
    var pfMode by mutableStateOf(PfMode.FULL)
    var erPf by mutableStateOf("")
    var eePf by mutableStateOf("")
    var gratuity by mutableStateOf(true)
    var gratuityAmt by mutableStateOf("")
    var employerNps by mutableStateOf("")
    var pt by mutableStateOf("2400")

    fun toPackage(): SalaryPackage {
        fun v(s: String) = s.toDoubleOrNull() ?: 0.0
        return SalaryPackage(
            ctc = v(ctc), variablePay = v(variable).coerceAtMost(v(ctc)),
            basicAmount = basicAmt.toDoubleOrNull(), hraAmount = hraAmt.toDoubleOrNull(),
            pfMode = pfMode, otherEmployerPf = v(erPf), otherEmployeePf = eePf.toDoubleOrNull(), gratuityInCtc = gratuity, gratuityAmount = gratuityAmt.toDoubleOrNull(), employerNps = v(employerNps), professionalTax = v(pt)
        )
    }

    fun fixedCtc(): Double = ((ctc.toDoubleOrNull() ?: 0.0) - (variable.toDoubleOrNull() ?: 0.0)).coerceAtLeast(0.0)
    fun basicValue(): Double = (basicAmt.toDoubleOrNull() ?: fixedCtc() * SalaryCompare.DEFAULT_BASIC_SHARE).coerceIn(0.0, fixedCtc())
    fun hraValue(): Double = hraAmt.toDoubleOrNull() ?: basicValue() * SalaryCompare.DEFAULT_HRA_SHARE

    fun copyStructureFrom(o: PackageForm) {
        val basicShare = if (o.fixedCtc() > 0) o.basicValue() / o.fixedCtc() else SalaryCompare.DEFAULT_BASIC_SHARE
        val hraShare = if (o.basicValue() > 0) o.hraValue() / o.basicValue() else SalaryCompare.DEFAULT_HRA_SHARE
        val newBasic = fixedCtc() * basicShare
        basicAmt = if (o.basicAmt.isBlank()) "" else kotlin.math.round(newBasic).toLong().toString()
        hraAmt = if (o.hraAmt.isBlank() && o.basicAmt.isBlank()) "" else kotlin.math.round(newBasic * hraShare).toLong().toString()
        pfMode = o.pfMode; gratuity = o.gratuity; pt = o.pt
        fun scaled(v: String) = v.toDoubleOrNull()?.let { x ->
            if (o.basicValue() > 0) kotlin.math.round(x / o.basicValue() * basicValue()).toLong().toString() else v
        } ?: ""
        erPf = scaled(o.erPf); eePf = scaled(o.eePf)
    }
}

@Composable
fun SalaryCompareTab() {
    var country by remember { mutableStateOf("India") }
    var yearIndex by remember { mutableStateOf(0) }
    var regime by remember { mutableStateOf(RegimeChoice.BEST) }
    var age by remember { mutableStateOf(AgeGroup.BELOW_60) }
    val current = remember { PackageForm("1200000") }
    val offered = remember { PackageForm("1500000") }
    var editing by remember { mutableStateOf(0) }
    var rent by remember { mutableStateOf("") }
    var metro by remember { mutableStateOf(false) }
    var c80 by remember { mutableStateOf("") }
    var nps1b by remember { mutableStateOf("") }
    var d80Self by remember { mutableStateOf("") }
    var d80Par by remember { mutableStateOf("") }
    var parSenior by remember { mutableStateOf(false) }
    var homeInt by remember { mutableStateOf("") }
    var otherDed by remember { mutableStateOf("") }
    var payout by remember { mutableStateOf("100") }

    val rules = IndiaTaxYears.all[yearIndex]
    val ctx = SalaryContext(
        age = age, regime = regime, rentPaid = rent.toDoubleOrNull() ?: 0.0, metroCity = metro,
        other80C = c80.toDoubleOrNull() ?: 0.0, nps80CCD1B = nps1b.toDoubleOrNull() ?: 0.0,
        health80DSelf = d80Self.toDoubleOrNull() ?: 0.0, health80DParents = d80Par.toDoubleOrNull() ?: 0.0, parentsSenior = parSenior,
        homeLoanInterest = homeInt.toDoubleOrNull() ?: 0.0, otherDeductions = otherDed.toDoubleOrNull() ?: 0.0,
        variablePayoutPct = ((payout.toDoubleOrNull() ?: 100.0) / 100).coerceIn(0.0, 2.0), rules = rules
    )
    val cmp = SalaryCompare.compare(current.toPackage(), offered.toPackage(), ctx)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SalaryDropdown("Country", country, listOf("India"), { it }, { country = it }, Modifier.weight(0.8f))
            SalaryDropdown("Year", rules.label.substringBefore(" ("), IndiaTaxYears.all.indices.toList(), { IndiaTaxYears.all[it].label }, { yearIndex = it }, Modifier.weight(1f))
            SalaryDropdown("Regime", when (regime) { RegimeChoice.BEST -> "Lower"; RegimeChoice.NEW -> "New"; RegimeChoice.OLD -> "Old" },
                RegimeChoice.values().toList(), { it.label }, { regime = it }, Modifier.weight(0.8f))
        }

        SalaryHeadline(cmp)

        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("Current salary", "New salary").forEachIndexed { i, l ->
                        SegmentedButton(selected = editing == i, onClick = { editing = i }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(l) }
                    }
                }
                val f = if (editing == 0) current else offered
                SalaryField("Annual CTC", f.ctc, { f.ctc = it }, (f.ctc.toDoubleOrNull() ?: 0.0).takeIf { it > 0 }?.let { lakhs(it) })
                if (editing == 1) {
                    Text("Hike on current CTC", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf(10, 15, 20, 30, 40, 50, 75, 100).forEach { h ->
                            AssistChip(onClick = {
                                val base = current.ctc.toDoubleOrNull() ?: 0.0
                                offered.ctc = kotlin.math.round(base * (1 + h / 100.0)).toLong().toString()
                            }, label = { Text("+$h%") })
                        }
                    }
                    TextButton(onClick = { offered.copyStructureFrom(current) }) { Text("Use the current salary's structure") }
                }
                SalaryField("Variable / bonus (part of CTC)", f.variable, { f.variable = it }, "Yearly; paid at the payout % below")
                val fixed = f.fixedCtc()
                fun share(v: Double, of: Double) = if (of > 0) "%.1f%%".format(100 * v / of) else "—"
                SalaryField("Basic + DA (yearly)", f.basicAmt, { f.basicAmt = it },
                    if (f.basicAmt.isBlank()) "Blank: 50% of fixed CTC = ${rs(f.basicValue())}"
                    else "${share(f.basicValue(), fixed)} of fixed CTC" + if ((f.basicAmt.toDoubleOrNull() ?: 0.0) > fixed) " (capped at fixed CTC)" else "")
                SalaryField("HRA (yearly)", f.hraAmt, { f.hraAmt = it },
                    if (f.hraAmt.isBlank()) "Blank: 40% of basic = ${rs(f.hraValue())}" else "${share(f.hraValue(), f.basicValue())} of basic")
                SalaryDropdown("Provident fund", f.pfMode.label, PfMode.values().toList(), { it.label }, { f.pfMode = it }, Modifier.fillMaxWidth())
                if (f.pfMode == PfMode.OTHER) {
                    val cap = f.basicValue() * 0.12
                    SalaryField("Employer PF (yearly)", f.erPf, { f.erPf = it },
                        "Part of CTC. Tax-free up to 12% of basic (${rs(cap)})" + if ((f.erPf.toDoubleOrNull() ?: 0.0) > cap + 0.5) "; the rest is taxed" else "")
                    SalaryField("Employee PF, your share (yearly)", f.eePf, { f.eePf = it },
                        if (f.eePf.isBlank()) "Blank: same as the employer's share" else "Cut from your pay; counts in 80C (old regime)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Gratuity included in CTC")
                        Text("Paid when you leave after 5 years of service", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(f.gratuity, { f.gratuity = it })
                }
                if (f.gratuity) {
                    val default = f.basicValue() * 0.0481
                    SalaryField("Gratuity in CTC (yearly)", f.gratuityAmt, { f.gratuityAmt = it },
                        if (f.gratuityAmt.isBlank()) "As in your offer letter. Blank: 4.81% of basic = ${rs(default)}"
                        else "As in your offer letter; leave blank for 4.81% of basic (${rs(default)})")
                }
                SalaryField("Employer NPS (yearly)", f.employerNps, { f.employerNps = it }, "Deductible up to 14% (new) or 10% (old) of basic")
                SalaryField("Professional tax (yearly)", f.pt, { f.pt = it }, "Depends on your state; deductible up to ₹2,500 in the old regime only")
            }
        }

        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("About you (same for both)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AgeGroup.values().forEach { a ->
                        FilterChip(selected = age == a, onClick = { age = a }, label = { Text(a.label, style = MaterialTheme.typography.labelSmall) }, modifier = Modifier.weight(1f))
                    }
                }
                PercentField("Expected variable payout %", payout, { payout = it }, Modifier.fillMaxWidth())
                if (regime != RegimeChoice.NEW) {
                    SalaryField("Rent paid (yearly)", rent, { rent = it }, "For HRA exemption (old regime)")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Live in " + rules.metroCities.joinToString(", "), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Switch(metro, { metro = it })
                    }
                    Text("Old regime deductions (yearly)", style = MaterialTheme.typography.labelLarge)
                    SalaryField("Other 80C (PPF, ELSS, LIC, tuition, loan principal)", c80, { c80 = it }, "Employee PF is added automatically; 80C limit ₹1,50,000")
                    SalaryField("NPS, 80CCD(1B)", nps1b, { nps1b = it }, "Extra, up to ₹50,000")
                    SalaryField("Health insurance, self and family (80D)", d80Self, { d80Self = it }, if (age == AgeGroup.BELOW_60) "Up to ₹25,000" else "Up to ₹50,000")
                    SalaryField("Health insurance, parents (80D)", d80Par, { d80Par = it }, if (parSenior) "Up to ₹50,000" else "Up to ₹25,000")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Parents are 60 or older", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Switch(parSenior, { parSenior = it })
                    }
                    SalaryField("Home loan interest, self-occupied (24b)", homeInt, { homeInt = it }, "Up to ₹2,00,000")
                    SalaryField("Other deductions (80E, 80G…)", otherDed, { otherDed = it }, "Enter the amount you can claim")
                }
            }
        }

        SalaryTable(cmp)
        TaxComputationCard(cmp, rules)
        InHandReconciliationCard(cmp)
        WhereTheRaiseGoes(cmp)

        if (cmp.insights.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Analysis", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    cmp.insights.forEach { Row { Text("• "); Text(it, style = MaterialTheme.typography.bodyMedium) } }
                }
            }
        }
        Text(
            "Estimate for a resident individual (${rules.label}), assuming PF as chosen, gratuity as entered (or 4.81% of basic) and tax deducted evenly through the year. Check your offer letter and Form 16.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SalaryHeadline(c: SalaryComparison) {
    val fin = MaterialTheme.finColors
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Monthly in-hand", style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(rs(c.current.monthlyInHand), style = MaterialTheme.typography.titleLarge)
                Text("  →  ", style = MaterialTheme.typography.titleLarge)
                Text(rs(c.offered.monthlyInHand), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            val up = c.monthlyInHandIncrease
            Text(
                "${signedRs(up)} a month (${pct(if (c.current.monthlyInHand > 0) up / c.current.monthlyInHand else 0.0)}), fixed pay only",
                color = if (up >= 0) fin.income else fin.over, fontWeight = FontWeight.SemiBold
            )
            Text(
                "CTC ${pct(c.ctcIncreasePct)} · gross ${pct(c.grossIncreasePct)} · yearly in-hand ${pct(c.inHandIncreasePct)}" +
                    if (c.ctcIncrease > 0) " · you keep ${"%.0f".format(c.keptAsCashPct * 100)}% of the raise as cash" else "",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun SalaryTable(c: SalaryComparison) {
    val a = c.current; val b = c.offered
    var monthly by rememberSaveable { mutableStateOf(false) }
    data class R(val label: String, val x: Double, val y: Double, val kind: Char = 'Y', val monthlyLabel: String? = null, val gap: Boolean = false)
    fun beforeTax(s: SalaryBreakdown) = s.fixedGross - s.employerPf - s.employeePf - s.employerNps - s.pkg.professionalTax
    fun retire(s: SalaryBreakdown) = s.employerPf + s.employeePf + s.employerNps
    fun fixedBenefit(s: SalaryBreakdown) = beforeTax(s) + retire(s)
    val hasBonus = a.variablePaid > 0.5 || b.variablePaid > 0.5
    val all = listOfNotNull(
        R("Total CTC", a.pkg.ctc, b.pkg.ctc),
        R("Basic + DA", a.basic, b.basic),
        R("Employer PF", a.employerPf, b.employerPf),
        R("Employee PF", a.employeePf, b.employeePf),
        R("Professional tax", a.pkg.professionalTax, b.pkg.professionalTax),
        if (a.employerNps > 0.5 || b.employerNps > 0.5) R("Employer NPS", a.employerNps, b.employerNps) else null,
        if (a.gratuity > 0.5 || b.gratuity > 0.5) R("Gratuity", a.gratuity, b.gratuity) else null,
        R("Taxable income (fixed)", a.fixedTax.taxableIncome, b.fixedTax.taxableIncome, gap = true),
        R("In-hand before tax (fixed)", beforeTax(a), beforeTax(b)),
        R("Retirement savings", retire(a), retire(b)),
        R("Total fixed benefit", fixedBenefit(a), fixedBenefit(b)),
        R("Income tax (fixed)", a.taxOnFixed, b.taxOnFixed, monthlyLabel = "Income tax (TDS)"),
        R("Monthly TDS", a.monthlyTds, b.monthlyTds, 'M'),
        R("Total fixed benefit after tax", fixedBenefit(a) - a.taxOnFixed, fixedBenefit(b) - b.taxOnFixed),
        if (hasBonus) R("Bonus", a.variablePaid, b.variablePaid, 'O', gap = true) else null,
        if (hasBonus) R("Tax on bonus", a.bonusTds, b.bonusTds, 'O') else null,
        if (hasBonus) R("Bonus in-hand", a.variableInHand, b.variableInHand, 'O') else null,
        R("Total benefit after tax", fixedBenefit(a) - a.taxOnFixed + a.variableInHand, fixedBenefit(b) - b.taxOnFixed + b.variableInHand, gap = true),
        R("Total in-hand benefit before tax", beforeTax(a) + a.variablePaid, beforeTax(b) + b.variablePaid),
        R("Total in-hand benefit after tax", a.yearlyInHand, b.yearlyInHand)
    )
    val rows = if (!monthly) all else all.filter { it.label != "Monthly TDS" }.map { r ->
        when (r.kind) {
            'Y' -> r.copy(x = r.x / 12, y = r.y / 12, label = r.monthlyLabel ?: r.label)
            'O' -> r.copy(label = r.label + " (once)")
            else -> r
        }
    }
    val taxLike = setOf("Income tax (fixed)", "Income tax (TDS)", "Professional tax", "Monthly TDS", "Tax on bonus", "Tax on bonus (once)")
    val strongRows = setOf("In-hand before tax (fixed)", "Total fixed benefit", "Income tax (fixed)", "Income tax (TDS)", "Total fixed benefit after tax",
        "Total benefit after tax", "Total in-hand benefit after tax")
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (monthly) "Side by side (monthly)" else "Side by side (yearly)", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                SingleChoiceSegmentedButtonRow {
                    listOf("Monthly", "Yearly").forEachIndexed { i, l ->
                        SegmentedButton(selected = monthly == (i == 0), onClick = { monthly = i == 0 },
                            shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {}) { Text(l, style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
            Row {
                Text("", Modifier.weight(1.3f))
                listOf("Current", "New", "Change").forEach { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End) }
            }
            rows.forEach { r ->
                if (r.gap) HorizontalDivider()
                val (label, x, y) = Triple(r.label, r.x, r.y)
                val strong = label in strongRows
                Row {
                    Text(label, Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall, fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal)
                    Text(rs(x), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, maxLines = 1)
                    Text(rs(y), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, maxLines = 1)
                    Text(signedRs(y - x), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, maxLines = 1,
                        color = if (label in taxLike) MaterialTheme.colorScheme.onSurface else if (y - x >= 0) MaterialTheme.finColors.income else MaterialTheme.finColors.over)
                }
            }
            if (monthly) Text("Monthly figures are the yearly amounts ÷ 12. Rows marked (once) are paid once a year and stay as they are.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider()
            Row {
                Text("Regime", Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall)
                Text(a.regime.label.substringBefore(" "), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
                Text(b.regime.label.substringBefore(" "), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
                Text("", Modifier.weight(1f))
            }
            Row {
                Text("Tax rate (effective)", Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall)
                Text("%.1f%%".format(a.effectiveTaxRate * 100), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
                Text("%.1f%%".format(b.effectiveTaxRate * 100), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
                Text("", Modifier.weight(1f))
            }
            Row {
                Text("Other regime's tax", Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall)
                Text(rs(a.otherRegimeTax), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
                Text(rs(b.otherRegimeTax), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
                Text(signedRs(b.otherRegimeTax - a.otherRegimeTax), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, maxLines = 1)
            }
            Row {
                Text("Current regime's tax", Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                Text(rs(a.tax.totalTax), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
                Text(rs(b.tax.totalTax), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
                Text(signedRs(b.tax.totalTax - a.tax.totalTax), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, maxLines = 1)
            }
            Text(
                "Lines down to total fixed benefit after tax are the fixed pay only; the bonus and its tax follow separately. " +
                    "Tax rate and both regimes' tax are for the full year, bonus included. " +
                    "Retirement savings here is employee and employer PF plus employer NPS. Gratuity is listed but left out of the benefit totals, as it's paid only when you leave after 5 years. " +
                    "Total fixed benefit is in-hand before tax plus retirement savings. " +
                    "Monthly TDS is the tax on your fixed pay spread over 12 months; the extra tax on the bonus is usually deducted in the month it's paid.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PairRow(
    label: String, a: String, b: String, d: Double? = null, up: Boolean? = null,
    bold: Boolean = false, color: Color = Color.Unspecified, sub: String? = null
) {
    val w = if (bold) FontWeight.Bold else FontWeight.Normal
    val fin = MaterialTheme.finColors
    val changeColor = when {
        d == null || abs(d) < 0.5 || up == null -> MaterialTheme.colorScheme.onSurface
        (d > 0) == up -> fin.income
        else -> fin.over
    }
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1.3f)) {
            Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = w, color = color)
            if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(a, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontWeight = w, color = color, textAlign = TextAlign.End, maxLines = 2)
        Text(b, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontWeight = w, color = color, textAlign = TextAlign.End, maxLines = 2)
        Text(d?.let { signedRs(it) } ?: "", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontWeight = w,
            color = changeColor, textAlign = TextAlign.End, maxLines = 1)
    }
}

@Composable
private fun PairHeader(a: String, b: String) {
    Row {
        Text("", Modifier.weight(1.3f))
        listOf(a, b, "Change").forEach { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End, maxLines = 2) }
    }
}

@Composable
private fun TaxComputationCard(c: SalaryComparison, rules: TaxYearRules) {
    val a = c.current; val b = c.offered
    val ta = a.tax; val tb = b.tax
    fun amt(v: Double?) = if (v == null) "—" else rs(v)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Tax computation (yearly)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            PairHeader("Current · ${ta.regime.label.substringBefore(" ")}", "New · ${tb.regime.label.substringBefore(" ")}")
            PairRow("Gross salary", rs(ta.grossIncome), rs(tb.grossIncome), tb.grossIncome - ta.grossIncome, up = true, bold = true)

            fun names(sel: (TaxResult) -> List<DeductionLine>) = (sel(ta).map { it.name } + sel(tb).map { it.name }).distinct()
            names { it.exemptions }.forEach { n ->
                val x = ta.exemptions.find { it.name == n }; val y = tb.exemptions.find { it.name == n }
                PairRow("− $n", amt(x?.allowed), amt(y?.allowed), (y?.allowed ?: 0.0) - (x?.allowed ?: 0.0), sub = (x ?: y)?.note)
            }
            val ptNa = listOf(a to ta, b to tb).any { (s, t) -> t.regime == TaxRegime.NEW && s.pkg.professionalTax > 0 }
            if (ptNa && names { it.exemptions }.none { it == "Professional tax" })
                PairRow("− Professional tax", if (ta.regime == TaxRegime.NEW) "Not allowed" else "—", if (tb.regime == TaxRegime.NEW) "Not allowed" else "—",
                    sub = "not deductible in the new regime")
            else if (ptNa) Text("Professional tax isn't deductible in the new regime.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            names { it.deductions }.forEach { n ->
                val x = ta.deductions.find { it.name == n }; val y = tb.deductions.find { it.name == n }
                val capped = listOfNotNull(x, y).any { it.allowed < it.claimed }
                PairRow("− $n", amt(x?.allowed), amt(y?.allowed), (y?.allowed ?: 0.0) - (x?.allowed ?: 0.0), sub = if (capped) (x ?: y)?.note else null)
            }
            PairRow("Taxable income", rs(ta.taxableIncome), rs(tb.taxableIncome), tb.taxableIncome - ta.taxableIncome, bold = true, sub = "rounded to the nearest ₹10")
            HorizontalDivider()
            PairRow("Tax on income (slabs)", rs(ta.taxOnIncome), rs(tb.taxOnIncome), tb.taxOnIncome - ta.taxOnIncome)
            if (ta.rebate > 0 || tb.rebate > 0) PairRow("− Rebate 87A", rs(ta.rebate), rs(tb.rebate), tb.rebate - ta.rebate)
            if (ta.rebateMarginalRelief > 0 || tb.rebateMarginalRelief > 0)
                PairRow("− Marginal relief (87A)", rs(ta.rebateMarginalRelief), rs(tb.rebateMarginalRelief), tb.rebateMarginalRelief - ta.rebateMarginalRelief, sub = "tax can't exceed the income above ₹${inrFmt.format(rules.newRebateLimit.toLong())}")
            if (ta.surcharge > 0 || tb.surcharge > 0)
                PairRow("+ Surcharge", rs(ta.surcharge), rs(tb.surcharge), tb.surcharge - ta.surcharge, sub = "${(ta.surchargeRate * 100).toInt()}% / ${(tb.surchargeRate * 100).toInt()}%, after marginal relief")
            PairRow("+ Health and education cess 4%", rs(ta.cess), rs(tb.cess), tb.cess - ta.cess)
            PairRow("Total tax", rs(ta.totalTax), rs(tb.totalTax), tb.totalTax - ta.totalTax, bold = true, color = MaterialTheme.finColors.over, sub = "rounded to the nearest ₹10")
            HorizontalDivider()
            PairRow("Likely monthly TDS", rs(a.monthlyTds), rs(b.monthlyTds), b.monthlyTds - a.monthlyTds, bold = true, color = MaterialTheme.finColors.over,
                sub = "tax on the fixed pay ÷ 12")
            if (a.bonusTds > 0.5 || b.bonusTds > 0.5)
                PairRow("+ Extra TDS in the bonus month", rs(a.bonusTds), rs(b.bonusTds), b.bonusTds - a.bonusTds, sub = "the tax the variable pay adds")
            PairRow("Average a month over the year", rs(ta.monthlyTax), rs(tb.monthlyTax), tb.monthlyTax - ta.monthlyTax, sub = "total tax ÷ 12")
            Text(
                "Same rules as the income tax calculator. The new regime allows the ₹${inrFmt.format(rules.newStandardDeduction.toLong())} standard deduction, " +
                    "tax-free employer PF (up to 12% of basic) and employer NPS, but not professional tax, 80C, 80D, HRA or home loan interest.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun InHandReconciliationCard(c: SalaryComparison) {
    val fin = MaterialTheme.finColors
    val a = c.current; val b = c.offered
    fun m(v: Double) = rs(v / 12.0)
    data class Item(val label: String, val x: Double, val y: Double, val saved: Boolean, val note: String)
    val items = listOf(
        Item("Employer PF", a.employerPf, b.employerPf, true, "into your PF account"),
        Item("Employee PF", a.employeePf, b.employeePf, true, "into your PF account"),
        Item("Employer NPS", a.employerNps, b.employerNps, true, "into your NPS account"),
        Item("Professional tax", a.pkg.professionalTax, b.pkg.professionalTax, false, "to your state"),
        Item("Income tax (TDS)", a.taxOnFixed, b.taxOnFixed, false, "likely monthly TDS")
    ).filter { it.x > 0.5 || it.y > 0.5 }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Monthly salary: gross to in-hand", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            PairHeader("Current", "New")
            PairRow("Gross monthly salary", m(a.fixedGross), m(b.fixedGross), (b.fixedGross - a.fixedGross) / 12, up = true, bold = true, sub = "fixed pay; bonus below")
            val (taxItems, otherItems) = items.partition { it.label.startsWith("Income tax") }
            otherItems.forEach {
                PairRow("− ${it.label}", m(it.x), m(it.y), (it.y - it.x) / 12, up = if (it.saved) true else null,
                    color = if (it.saved) fin.income else fin.over, sub = it.note)
            }
            fun before(s: SalaryBreakdown) = s.fixedGross - s.employerPf - s.employeePf - s.employerNps - s.pkg.professionalTax
            PairRow("In-hand monthly salary before tax", m(before(a)), m(before(b)), (before(b) - before(a)) / 12, up = true, bold = true)
            taxItems.forEach {
                PairRow("− ${it.label}", m(it.x), m(it.y), (it.y - it.x) / 12, up = if (it.saved) true else null,
                    color = if (it.saved) fin.income else fin.over, sub = it.note)
            }
            HorizontalDivider()
            PairRow("In-hand monthly salary", rs(a.monthlyInHand), rs(b.monthlyInHand), b.monthlyInHand - a.monthlyInHand, up = true, bold = true)
            PairRow("Saved each month", m(items.filter { it.saved }.sumOf { it.x }), m(items.filter { it.saved }.sumOf { it.y }),
                (items.filter { it.saved }.sumOf { it.y - it.x }) / 12, up = true, color = fin.income)
            PairRow("Taxes each month", m(items.filter { !it.saved }.sumOf { it.x }), m(items.filter { !it.saved }.sumOf { it.y }),
                (items.filter { !it.saved }.sumOf { it.y - it.x }) / 12, color = fin.over)
            if (a.variablePaid > 0.5 || b.variablePaid > 0.5) {
                HorizontalDivider()
                PairRow("Bonus paid (expected)", rs(a.variablePaid), rs(b.variablePaid), b.variablePaid - a.variablePaid, up = true, bold = true)
                PairRow("− Income tax on the bonus", rs(a.bonusTds), rs(b.bonusTds), b.bonusTds - a.bonusTds, color = fin.over)
                PairRow("Bonus in-hand", rs(a.variableInHand), rs(b.variableInHand), b.variableInHand - a.variableInHand, up = true, bold = true)
            }
            val diff = b.monthlyInHand - a.monthlyInHand
            Text("${signedRs(diff)} a month in hand with the new salary.", color = if (diff >= 0) fin.income else fin.over,
                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun WhereTheRaiseGoes(c: SalaryComparison) {
    if (c.ctcIncrease <= 0) return
    val fin = MaterialTheme.finColors
    val gratuityUp = c.offered.gratuity - c.current.gratuity
    val pfUp = c.retirementIncrease - gratuityUp
    val ptUp = c.offered.pkg.professionalTax - c.current.pkg.professionalTax
    val unpaid = c.ctcIncrease - c.inHandIncrease - c.taxIncrease - pfUp - gratuityUp - ptUp
    val parts = listOf(
        Triple("In-hand", c.inHandIncrease, fin.income),
        Triple("Tax", c.taxIncrease, fin.over),
        Triple("PF / NPS", pfUp, fin.transfer),
        Triple("Gratuity", gratuityUp, MaterialTheme.colorScheme.tertiary),
        Triple("Variable not paid", unpaid, MaterialTheme.colorScheme.outline),
        Triple("Professional tax", ptUp, MaterialTheme.colorScheme.secondary)
    ).filter { it.second > 0.5 }
    val total = parts.sumOf { it.second }.takeIf { it > 0 } ?: return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Where the ${rs(c.ctcIncrease)} CTC increase goes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))) {
                parts.forEach { (_, v, col) -> Box(Modifier.weight((v / total).toFloat().coerceAtLeast(0.001f)).fillMaxHeight().background(col)) }
            }
            parts.forEach { (label, v, col) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(col))
                    Spacer(Modifier.width(8.dp))
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Text("${rs(v)} · ${"%.0f".format(100 * v / c.ctcIncrease)}%", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun <T> SalaryDropdown(label: String, value: String, options: List<T>, text: (T) -> String, onPick: (T) -> Unit, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(text(o)) }, onClick = { onPick(o); open = false }) }
        }
    }
}

@Composable
private fun SalaryField(label: String, value: String, onChange: (String) -> Unit, hint: String? = null) {
    OutlinedTextField(
        value = value, onValueChange = { s -> onChange(s.filter { it.isDigit() || it == '.' }) },
        label = { Text(label) }, prefix = { Text("₹") }, supportingText = hint?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun PercentField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value = value, onValueChange = { s -> onChange(s.filter { it.isDigit() || it == '.' }) },
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }, suffix = { Text("%") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = modifier
    )
}
