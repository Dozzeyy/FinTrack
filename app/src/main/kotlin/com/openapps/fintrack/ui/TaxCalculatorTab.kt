/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openapps.fintrack.domain.tax.*
import com.openapps.fintrack.ui.theme.finColors
import java.text.NumberFormat
import java.util.Locale

private val inr: NumberFormat = NumberFormat.getIntegerInstance(Locale("en", "IN"))
private fun rupees(v: Double): String = "₹" + inr.format(kotlin.math.round(v).toLong())
private fun lakh(v: Double): String = if (v >= 10_000_000) "₹%.2f Cr".format(v / 10_000_000) else "₹%.2f L".format(v / 100_000)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaxCalculatorTab() {
    var country by rememberSaveable { mutableStateOf("India") }
    var yearIndex by rememberSaveable { mutableStateOf(0) }
    var regime by rememberSaveable { mutableStateOf(TaxRegime.NEW) }
    var age by rememberSaveable { mutableStateOf(AgeGroup.BELOW_60) }

    var gross by rememberSaveable { mutableStateOf("1200000") }
    var basic by rememberSaveable { mutableStateOf("") }
    var other by rememberSaveable { mutableStateOf("") }
    var savingsInt by rememberSaveable { mutableStateOf("") }
    var hra by rememberSaveable { mutableStateOf("") }
    var rent by rememberSaveable { mutableStateOf("") }
    var metro by rememberSaveable { mutableStateOf(false) }
    var pt by rememberSaveable { mutableStateOf("") }
    var empPf by rememberSaveable { mutableStateOf("") }
    var c80 by rememberSaveable { mutableStateOf("") }
    var nps1b by rememberSaveable { mutableStateOf("") }
    var d80Self by rememberSaveable { mutableStateOf("") }
    var d80Par by rememberSaveable { mutableStateOf("") }
    var parSenior by rememberSaveable { mutableStateOf(false) }
    var homeInt by rememberSaveable { mutableStateOf("") }
    var eduInt by rememberSaveable { mutableStateOf("") }
    var otherDed by rememberSaveable { mutableStateOf("") }
    var empNps by rememberSaveable { mutableStateOf("") }
    var empPfEr by rememberSaveable { mutableStateOf("") }

    fun v(s: String) = s.replace(",", "").toDoubleOrNull() ?: 0.0
    val rules = IndiaTaxYears.all[yearIndex]
    val grossV = v(gross)
    val basicV = if (basic.isBlank()) grossV * 0.5 else v(basic)
    fun input(r: TaxRegime) = TaxInput(
        regime = r, age = age, grossSalary = grossV, basicSalary = basicV,
        otherIncome = v(other) + v(savingsInt), savingsInterest = v(savingsInt),
        hraReceived = v(hra), rentPaid = v(rent), metroCity = metro, professionalTax = v(pt),
        employeePf = v(empPf), other80C = v(c80), nps80CCD1B = v(nps1b),
        health80DSelf = v(d80Self), health80DParents = v(d80Par), parentsSenior = parSenior,
        homeLoanInterest = v(homeInt), educationLoanInterest = v(eduInt), otherDeductions = v(otherDed),
        employerNps = v(empNps), employerPf = v(empPfEr)
    )
    val result = IndiaIncomeTax.compute(input(regime), rules)
    val otherRegime = if (regime == TaxRegime.NEW) TaxRegime.OLD else TaxRegime.NEW
    val otherResult = IndiaIncomeTax.compute(input(otherRegime), rules)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterDropdown("Country", country, listOf("India"), { it }, { country = it }, Modifier.weight(0.8f))
            FilterDropdown("Year", rules.label.substringBefore(" ("), IndiaTaxYears.all.indices.toList(),
                { IndiaTaxYears.all[it].label }, { yearIndex = it }, Modifier.weight(1f))
            FilterDropdown("Regime", if (regime == TaxRegime.NEW) "New" else "Old", TaxRegime.values().toList(),
                { it.label }, { regime = it }, Modifier.weight(0.8f))
        }

        TaxSection("Income") {
            Text("Age on 31 March", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AgeGroup.values().forEach { a ->
                    FilterChip(selected = age == a, onClick = { age = a }, label = { Text(a.label, style = MaterialTheme.typography.labelSmall) }, modifier = Modifier.weight(1f))
                }
            }
            if (regime == TaxRegime.NEW) Text("Age doesn't change the new regime's slabs.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AmountField("Gross salary (yearly)", gross, { gross = it }, (lakhHint(v(gross))?.let { "$it · " } ?: "") + "include employer PF and NPS if your salary slip does")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf(775_000, 1_000_000, 1_275_000, 1_500_000, 2_000_000, 3_000_000, 5_000_000).forEach { p ->
                    AssistChip(onClick = { gross = p.toString() }, label = { Text(lakh(p.toDouble()), style = MaterialTheme.typography.labelSmall) })
                }
            }
            AmountField("Basic salary + DA (yearly)", basic, { basic = it }, if (basic.isBlank()) "Using 50% of gross: ${rupees(basicV)}" else lakhHint(basicV))
            AmountField("Employer PF contribution (yearly)", empPfEr, { empPfEr = it },
                "Part of gross. Tax-free up to 12% of basic (${rupees(basicV * 0.12)}); not paid in hand")
            if (empPfEr.isBlank() && basicV > 0) TextButton(onClick = { empPfEr = kotlin.math.round(basicV * 0.12).toLong().toString() }) {
                Text("Use 12% of basic: ${rupees(basicV * 0.12)}")
            }
            AmountField("Other income (rent, interest, freelance…)", other, { other = it }, "Taxed at slab rates; not capital gains")
            AmountField(if (age == AgeGroup.BELOW_60) "Savings account interest" else "Savings and deposit interest", savingsInt, { savingsInt = it },
                if (regime == TaxRegime.OLD) (if (age == AgeGroup.BELOW_60) "80TTA: up to ₹10,000 deducted" else "80TTB: up to ₹50,000 deducted") else "Fully taxed in the new regime")
        }

        if (regime == TaxRegime.OLD) {
            TaxSection("Salary exemptions") {
                AmountField("HRA received (yearly)", hra, { hra = it })
                AmountField("Rent paid (yearly)", rent, { rent = it })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Metro city")
                        Text(rules.metroCities.joinToString(", ") + ": 50% of basic; elsewhere 40%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(metro, { metro = it })
                }
                AmountField("Professional tax (yearly)", pt, { pt = it }, "Up to ₹2,500 deducted")
            }
            TaxSection("Deductions") {
                AmountField("Employee PF (your share)", empPf, { empPf = it }, "Counts in 80C")
                AmountField("Other 80C (PPF, ELSS, LIC, tuition, loan principal)", c80, { c80 = it }, "80C total limit ₹1,50,000")
                AmountField("NPS, 80CCD(1B)", nps1b, { nps1b = it }, "Extra, up to ₹50,000")
                AmountField("Health insurance, self and family (80D)", d80Self, { d80Self = it }, if (age == AgeGroup.BELOW_60) "Up to ₹25,000" else "Up to ₹50,000")
                AmountField("Health insurance, parents (80D)", d80Par, { d80Par = it }, if (parSenior) "Up to ₹50,000" else "Up to ₹25,000")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Parents are 60 or older", Modifier.weight(1f))
                    Switch(parSenior, { parSenior = it })
                }
                AmountField("Home loan interest, self-occupied (24b)", homeInt, { homeInt = it }, "Up to ₹2,00,000")
                AmountField("Education loan interest (80E)", eduInt, { eduInt = it }, "No limit")
                AmountField("Employer NPS (80CCD(2))", empNps, { empNps = it }, "Part of gross; deductible up to 10% of basic")
                AmountField("Other deductions (80G, 80EEB…)", otherDed, { otherDed = it }, "Enter the amount you can claim")
            }
        } else {
            TaxSection("Deductions") {
                AmountField("Employer NPS (80CCD(2))", empNps, { empNps = it }, "Part of gross; deductible up to 14% of basic")
                AmountField("Employee PF (your share)", empPf, { empPf = it }, "Not deductible here; used for in-hand pay")
                AmountField("Professional tax (yearly)", pt, { pt = it }, "Not deductible here; used for in-hand pay")
                Text("The new regime allows the ₹75,000 standard deduction and employer NPS, but not 80C, 80D, HRA or home loan interest.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        TaxResultCard(result, otherResult, rules)
        SalaryReconciliationCard(input(regime), result)
    }
}

@Composable
private fun SalaryReconciliationCard(i: TaxInput, r: TaxResult) {
    if (i.grossSalary <= 0) return
    val fin = MaterialTheme.finColors
    val m = { v: Double -> v / 12.0 }
    val pt = i.professionalTax
    val salaryShare = if (r.grossIncome > 0) i.grossSalary / r.grossIncome else 1.0
    val salaryTax = r.totalTax * salaryShare
    data class Item(val label: String, val amount: Double, val color: androidx.compose.ui.graphics.Color, val note: String)
    val items = listOf(
        Item("Employer PF", i.employerPf, fin.income, "Saved in your PF account"),
        Item("Employee PF", i.employeePf, fin.income, "Saved in your PF account"),
        Item("Employer NPS", i.employerNps, fin.income, "Saved in your NPS account"),
        Item("Professional tax", pt, fin.over, "Tax"),
        Item("Income tax (TDS)", salaryTax, fin.over, "Tax")
    ).filter { it.amount > 0.5 }
    val inHand = i.grossSalary - items.sumOf { it.amount }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Monthly salary: gross to in-hand", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth()) {
                Text("Gross monthly salary", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(rupees(m(i.grossSalary)), fontWeight = FontWeight.SemiBold)
            }
            items.forEach { it ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text("− ${it.label}", color = it.color)
                        Text(it.note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(rupees(m(it.amount)), color = it.color)
                }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth()) {
                Text("In-hand monthly salary", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Text(rupees(m(inHand)), fontWeight = FontWeight.Bold)
            }
            val saved = items.filter { it.color == fin.income }.sumOf { it.amount }
            val taxes = items.filter { it.color == fin.over }.sumOf { it.amount }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Saved: ${rupees(m(saved))}", color = fin.income, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                Text("Taxes: ${rupees(m(taxes))}", color = fin.over, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            }
            if (i.otherIncome > 0) Text(
                "Income tax here is the salary's share (${"%.0f".format(salaryShare * 100)}%) of the year's ${rupees(r.totalTax)}; the rest falls on your other income.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun <T> FilterDropdown(label: String, value: String, options: List<T>, text: (T) -> String, onPick: (T) -> Unit, modifier: Modifier) {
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
private fun TaxSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

private fun lakhHint(v: Double): String? = if (v > 0) lakh(v) else null

@Composable
private fun AmountField(label: String, value: String, onChange: (String) -> Unit, hint: String? = null) {
    OutlinedTextField(
        value = value,
        onValueChange = { s -> onChange(s.filter { it.isDigit() || it == '.' }) },
        label = { Text(label) },
        prefix = { Text("₹") },
        supportingText = hint?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun Line(label: String, value: String, bold: Boolean = false, sub: String? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
            if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
private fun TaxResultCard(r: TaxResult, other: TaxResult, rules: TaxYearRules) {
    val fin = MaterialTheme.finColors
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Tax payable · ${r.regime.label}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(rupees(r.totalTax), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = if (r.totalTax > 0) fin.over else fin.income)
            Text("${rupees(r.monthlyTax)} a month · effective rate ${"%.2f".format(r.effectiveRate * 100)}%", style = MaterialTheme.typography.bodySmall)

            val diff = other.totalTax - r.totalTax
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
                Text(
                    when {
                        diff > 0 -> "${other.regime.label}: ${rupees(other.totalTax)}. ${r.regime.label} saves you ${rupees(diff)}."
                        diff < 0 -> "${other.regime.label}: ${rupees(other.totalTax)}. Switching saves you ${rupees(-diff)}."
                        else -> "${other.regime.label}: ${rupees(other.totalTax)}, the same."
                    },
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp)
                )
            }

            HorizontalDivider()
            Line("Gross income", rupees(r.grossIncome))
            r.exemptions.forEach { Line("− ${it.name}", rupees(it.allowed), sub = if (it.allowed < it.claimed) "claimed ${rupees(it.claimed)}, ${it.note ?: "capped"}" else it.note) }
            r.deductions.forEach { Line("− ${it.name}", rupees(it.allowed), sub = if (it.allowed < it.claimed) "claimed ${rupees(it.claimed)}, ${it.note ?: "capped"}" else null) }
            Line("Taxable income", rupees(r.taxableIncome), bold = true, sub = "rounded to the nearest ₹10")

            HorizontalDivider()
            Text("Tax by slab", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            r.slabs.filter { it.taxable > 0 || it.from < r.taxableIncome }.forEach { s ->
                val range = if (s.to.isInfinite()) "Above ${lakh(s.from)}" else "${lakh(s.from)} – ${lakh(s.to)}"
                Line("$range at ${(s.rate * 100).toInt()}%", rupees(s.tax), sub = "on ${rupees(s.taxable)}")
            }
            Line("Tax on income", rupees(r.taxOnIncome))
            if (r.rebate > 0) Line("− Rebate 87A", rupees(r.rebate),
                sub = "taxable income up to ${rupees(if (r.regime == TaxRegime.NEW) rules.newRebateLimit else rules.oldRebateLimit)}")
            if (r.rebateMarginalRelief > 0) Line("− Marginal relief (87A)", rupees(r.rebateMarginalRelief), sub = "tax can't exceed the income above ₹12,00,000")
            if (r.surchargeRate > 0) Line("+ Surcharge ${(r.surchargeRate * 100).toInt()}%", rupees(r.surcharge),
                sub = if (r.surchargeMarginalRelief > 0) "after marginal relief of ${rupees(r.surchargeMarginalRelief)}" else null)
            Line("+ Health and education cess 4%", rupees(r.cess))
            Line("Total tax", rupees(r.totalTax), bold = true, sub = "rounded to the nearest ₹10")

            HorizontalDivider()
            Line("In-hand, yearly", rupees(r.inHand), bold = true, sub = "income − tax − PF (both shares) − employer NPS − professional tax")
            Line("In-hand, monthly", rupees(r.inHand / 12))

            Text(
                "Estimate for a resident individual (${rules.label}). Capital gains and other special-rate income aren't included. Check with Form 16 or a tax adviser before filing.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
