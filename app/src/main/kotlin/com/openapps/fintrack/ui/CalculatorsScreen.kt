/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later

 This program is free software; you can redistribute it and/or modify
 it under the terms of the GNU General Public License as published by
 the Free Software Foundation; either version 2 of the License, or
 (at your option) any later version.

 This program is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.
 */

package com.openapps.fintrack.ui

import android.app.DatePickerDialog
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.*
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.pow
import kotlin.math.roundToInt

data class UnequalCashFlow(
    val id: String = UUID.randomUUID().toString(),
    val amountText: String = "",
    val periodText: String = "1"
)

data class NpvScheduleRow(
    val period: Int,
    val cashFlow: Double,
    val discountFactor: Double,
    val presentValue: Double,
    val cumulativeNpv: Double
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalculatorsScreen(
    viewModel: ExpenseViewModel,
    onNavigate: ((String) -> Unit)? = null
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var calcSchedule by remember { mutableStateOf<List<AmortizationRow>?>(null) }

    calcSchedule?.let { schedule ->
        AmortizationScheduleOverlay(
            title = "Loan Amortization Schedule",
            schedule = schedule,
            viewModel = viewModel,
            onBack = { calcSchedule = null }
        )
        return
    }

    var dropdownExpanded by remember { mutableStateOf(false) }
    val calculatorOptions = listOf(
        "FIRE Simulator",
        stringResource(R.string.calc_tab_loan_emi),
        stringResource(R.string.calc_tab_sip),
        stringResource(R.string.calc_tab_step_up_sip),
        stringResource(R.string.calc_tab_npv),
        stringResource(R.string.calc_tab_fv),
        stringResource(R.string.calc_tab_irr),
        stringResource(R.string.calc_tab_xirr),
        "Exchange Rate"
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { dropdownExpanded = true }
                    ) {
                        Text("Calculators: ", fontWeight = FontWeight.Bold)
                        Text(
                            text = calculatorOptions.getOrElse(selectedTab) { "" },
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "Select Calculator",
                            tint = MaterialTheme.colorScheme.primary
                        )

                        DropdownMenu(
                            expanded = dropdownExpanded,
                            onDismissRequest = { dropdownExpanded = false }
                        ) {
                            calculatorOptions.forEachIndexed { index, name ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            name,
                                            fontWeight = if (index == selectedTab) FontWeight.Bold else FontWeight.Normal,
                                            color = if (index == selectedTab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        selectedTab = index
                                        dropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { onNavigate?.invoke("home") }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            when (selectedTab) {
                0 -> FireSimulatorTab(viewModel = viewModel)
                1 -> LoanCalculatorTab(viewModel = viewModel, onSeeSchedule = { calcSchedule = it })
                2 -> SipCalculatorTab(viewModel = viewModel)
                3 -> StepUpSipCalculatorTab(viewModel = viewModel)
                4 -> NpvCalculatorTab(viewModel = viewModel)
                5 -> FvCalculatorTab(viewModel = viewModel)
                6 -> IrrCalculatorTab(viewModel = viewModel)
                7 -> XirrCalculatorTab(viewModel = viewModel)
                8 -> ExchangeRateCalculatorTab(viewModel = viewModel)
            }
        }
    }
}

@Composable
fun LoanCalculatorTab(
    viewModel: ExpenseViewModel,
    onSeeSchedule: (List<AmortizationRow>) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        LoanCalculatorCard(viewModel = viewModel, onSeeSchedule = onSeeSchedule)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoanCalculatorCard(
    viewModel: ExpenseViewModel,
    onSeeSchedule: (List<AmortizationRow>) -> Unit
) {
    val context = LocalContext.current
    var isExpanded by remember { mutableStateOf(true) }

    val useMillions = viewModel.useMillionsSystem

    var amountInputText by remember { mutableStateOf("1000000") }
    val amountValue = amountInputText.toDoubleOrNull() ?: 0.0

    val amountFactor = if (useMillions) 1_000_000.0 else 100_000.0
    val maxSliderVal = if (useMillions) 20.0 else 200.0
    val currentAmountSliderVal = (amountValue / amountFactor).coerceIn(0.0, maxSliderVal)

    var tenureUnit by remember { mutableStateOf("mo") }
    var tenureInputText by remember { mutableStateOf("12") }
    val tenureValue = tenureInputText.toDoubleOrNull() ?: 0.0

    val maxTenureSliderVal = if (tenureUnit == "mo") 360.0 else 30.0
    val currentTenureSliderVal = tenureValue.coerceIn(0.0, maxTenureSliderVal)

    val totalMonths = remember(tenureValue, tenureUnit) {
        if (tenureUnit == "yr") (tenureValue * 12.0).roundToInt() else tenureValue.roundToInt()
    }

    var rateInputText by remember { mutableStateOf("10.0") }
    val rateValue = rateInputText.toDoubleOrNull() ?: 0.0
    val currentRateSliderVal = rateValue.coerceIn(5.0, 20.0)

    var issueDate by remember { mutableStateOf(LocalDate.now()) }
    var firstRepaymentDate by remember { mutableStateOf(LocalDate.now().plusMonths(1)) }
    var gapMethod by remember { mutableStateOf("DAYS") }

    val monthlyRate = rateValue / 12.0

    val gapInterest = remember(amountValue, rateValue, monthlyRate, issueDate, firstRepaymentDate, gapMethod) {
        if (gapMethod == "DAYS") {
            LoanCalculator.calculateGapInterestDays(amountValue, rateValue, issueDate, firstRepaymentDate)
        } else {
            LoanCalculator.calculateGapInterestBankConvention(amountValue, monthlyRate, issueDate, firstRepaymentDate)
        }
    }

    val periodicRate = rateValue / 12.0
    val emi = remember(amountValue, periodicRate, totalMonths, gapInterest) {
        if (amountValue > 0 && totalMonths > 0) {
            LoanCalculator.calculateStandardEMI(amountValue, periodicRate, totalMonths, gapInterest)
        } else 0.0
    }

    val schedule = remember(amountValue, periodicRate, totalMonths, emi, gapInterest, firstRepaymentDate) {
        if (amountValue > 0 && totalMonths > 0) {
            LoanCalculator.generateSchedule(
                principal = amountValue,
                periodicRatePercent = periodicRate,
                totalPeriods = totalMonths,
                installment = emi,
                gapInterest = gapInterest,
                firstRepaymentDate = firstRepaymentDate,
                frequency = "MONTHLY"
            )
        } else emptyList()
    }

    val totalInterestPayable = remember(schedule) {
        if (schedule.isNotEmpty()) schedule.sumOf { it.interestPortion } else 0.0
    }

    val totalRepayment = remember(amountValue, totalInterestPayable) {
        amountValue + totalInterestPayable
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isExpanded = !isExpanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Calculate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.title_loan_calculator),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(onClick = { isExpanded = !isExpanded }) {
                    Icon(
                        if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (isExpanded) "Collapse" else "Expand"
                    )
                }
            }

            if (isExpanded) {
                Spacer(Modifier.height(12.dp))

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.label_loan_amount),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            if (useMillions) "Slider: 0 - 20M (0.5M)" else "Slider: 0 - 200L (0.5L)",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.Gray
                        )
                    }
                    OutlinedTextField(
                        value = amountInputText,
                        onValueChange = { amountInputText = it },
                        label = { Text(stringResource(R.string.label_loan_amount)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Slider(
                        value = currentAmountSliderVal.toFloat(),
                        onValueChange = { raw ->
                            val stepped = (raw * 2).roundToInt() / 2.0
                            val calculatedAmount = stepped * amountFactor
                            amountInputText = if (calculatedAmount % 1.0 == 0.0) calculatedAmount.toLong().toString() else String.format(Locale.US, "%.2f", calculatedAmount)
                        },
                        valueRange = 0f..maxSliderVal.toFloat(),
                        steps = ((maxSliderVal / 0.5) - 1).coerceAtLeast(0.0).toInt(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(8.dp))

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.label_tenure),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilterChip(
                                selected = tenureUnit == "yr",
                                onClick = {
                                    if (tenureUnit != "yr") {
                                        tenureUnit = "yr"
                                        val yrs = (tenureValue / 12.0)
                                        tenureInputText = if (yrs % 1.0 == 0.0) yrs.toInt().toString() else String.format(Locale.US, "%.1f", yrs)
                                    }
                                },
                                label = { Text(stringResource(R.string.label_yr)) }
                            )
                            FilterChip(
                                selected = tenureUnit == "mo",
                                onClick = {
                                    if (tenureUnit != "mo") {
                                        tenureUnit = "mo"
                                        val mos = (tenureValue * 12.0)
                                        tenureInputText = if (mos % 1.0 == 0.0) mos.toInt().toString() else String.format(Locale.US, "%.1f", mos)
                                    }
                                },
                                label = { Text(stringResource(R.string.label_mo)) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = tenureInputText,
                        onValueChange = { tenureInputText = it },
                        label = { Text("${stringResource(R.string.label_tenure)} (${if (tenureUnit == "yr") stringResource(R.string.label_yr) else stringResource(R.string.label_mo)})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Slider(
                        value = currentTenureSliderVal.toFloat(),
                        onValueChange = { raw ->
                            val stepped = (raw * 2).roundToInt() / 2.0
                            tenureInputText = if (stepped % 1.0 == 0.0) stepped.toInt().toString() else stepped.toString()
                        },
                        valueRange = 0f..maxTenureSliderVal.toFloat(),
                        steps = ((maxTenureSliderVal / 0.5) - 1).coerceAtLeast(0.0).toInt(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(8.dp))

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.label_interest_rate_pct),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Slider: 5% - 20% (0.5%)",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.Gray
                        )
                    }
                    OutlinedTextField(
                        value = rateInputText,
                        onValueChange = { rateInputText = it },
                        label = { Text(stringResource(R.string.label_interest_rate_pct)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Slider(
                        value = currentRateSliderVal.toFloat(),
                        onValueChange = { raw ->
                            val stepped = (raw * 2).roundToInt() / 2.0
                            rateInputText = String.format(Locale.US, "%.1f", stepped)
                        },
                        valueRange = 5f..20f,
                        steps = 29,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            val d = issueDate
                            DatePickerDialog(context, { _, y, m, day ->
                                issueDate = LocalDate.of(y, m + 1, day)
                            }, d.year, d.monthValue - 1, d.dayOfMonth).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(R.string.label_issue_date), style = MaterialTheme.typography.labelSmall)
                            Text(issueDate.format(DateTimeFormatter.ofPattern("dd MMM yyyy")), style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val d = firstRepaymentDate
                            DatePickerDialog(context, { _, y, m, day ->
                                firstRepaymentDate = LocalDate.of(y, m + 1, day)
                            }, d.year, d.monthValue - 1, d.dayOfMonth).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(R.string.label_1st_repayment), style = MaterialTheme.typography.labelSmall)
                            Text(firstRepaymentDate.format(DateTimeFormatter.ofPattern("dd MMM yyyy")), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.label_gap_interest_method), style = MaterialTheme.typography.labelMedium)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = gapMethod == "DAYS",
                            onClick = { gapMethod = "DAYS" },
                            label = { Text(stringResource(R.string.label_actual_365_days)) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = gapMethod == "MONTH_ODD",
                            onClick = { gapMethod = "MONTH_ODD" },
                            label = { Text(stringResource(R.string.label_months_odd_days)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (gapInterest > 0.01) {
                    Spacer(Modifier.height(4.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.2f))
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                text = stringResource(R.string.label_est_gap_interest, viewModel.formatAmount(gapInterest)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.label_monthly_emi), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(viewModel.formatAmount(emi), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.label_total_interest_payable), style = MaterialTheme.typography.bodySmall)
                            Text(viewModel.formatAmount(totalInterestPayable), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        }
                        HorizontalDivider(modifier = Modifier.alpha(0.3f))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.label_total_repayment), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            Text(viewModel.formatAmount(totalRepayment), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                Button(
                    onClick = {
                        if (schedule.isNotEmpty()) {
                            onSeeSchedule(schedule)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = schedule.isNotEmpty()
                ) {
                    Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("See Amortization Schedule")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SipCalculatorTab(viewModel: ExpenseViewModel) {
    var sipAmountInput by remember { mutableStateOf("10000") }
    val sipAmount = sipAmountInput.toDoubleOrNull() ?: 0.0

    var frequency by remember { mutableStateOf("Monthly") }
    val freqPeriods = when (frequency) {
        "Quarterly" -> 4
        "Half Yearly" -> 2
        "Yearly" -> 1
        else -> 12
    }

    var rateInput by remember { mutableStateOf("12.0") }
    val annualRate = rateInput.toDoubleOrNull() ?: 0.0

    var tenureInput by remember { mutableStateOf("60") }
    val tenurePeriods = tenureInput.toIntOrNull() ?: 0

    val periodRate = (annualRate / 100.0) / freqPeriods

    val totalCorpus = remember(sipAmount, periodRate, tenurePeriods) {
        if (sipAmount > 0 && tenurePeriods > 0 && periodRate > 0) {
            sipAmount * (((1 + periodRate).pow(tenurePeriods.toDouble()) - 1) / periodRate) * (1 + periodRate)
        } else if (sipAmount > 0 && tenurePeriods > 0) {
            sipAmount * tenurePeriods
        } else 0.0
    }

    val totalInvestment = sipAmount * tenurePeriods
    val estReturns = (totalCorpus - totalInvestment).coerceAtLeast(0.0)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("SIP Investment Inputs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                OutlinedTextField(
                    value = sipAmountInput,
                    onValueChange = { sipAmountInput = it },
                    label = { Text("SIP Amount per Period") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )

                Text("Investment Frequency", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Monthly", "Quarterly", "Half Yearly", "Yearly").forEach { freq ->
                        FilterChip(
                            selected = frequency == freq,
                            onClick = { frequency = freq },
                            label = { Text(freq, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                OutlinedTextField(
                    value = rateInput,
                    onValueChange = { rateInput = it },
                    label = { Text("Expected Return Rate (% p.a.)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )

                OutlinedTextField(
                    value = tenureInput,
                    onValueChange = { tenureInput = it },
                    label = { Text("Investment Tenure (Number of Periods)") },
                    supportingText = { Text("e.g. 60 for 5 Years if Monthly is selected, 10 for 10 Years if Yearly is selected") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )
            }
        }

        SipResultSummaryCard(
            totalInvestment = totalInvestment,
            estReturns = estReturns,
            totalCorpus = totalCorpus,
            viewModel = viewModel
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StepUpSipCalculatorTab(viewModel: ExpenseViewModel) {
    var initialSipInput by remember { mutableStateOf("10000") }
    val initialSip = initialSipInput.toDoubleOrNull() ?: 0.0

    var frequency by remember { mutableStateOf("Monthly") }
    val freqPeriods = when (frequency) {
        "Quarterly" -> 4
        "Half Yearly" -> 2
        "Yearly" -> 1
        else -> 12
    }

    var rateInput by remember { mutableStateOf("12.0") }
    val annualRate = rateInput.toDoubleOrNull() ?: 0.0

    var tenureInput by remember { mutableStateOf("60") }
    val tenurePeriods = tenureInput.toIntOrNull() ?: 0

    var stepUpPercentInput by remember { mutableStateOf("10.0") }
    val stepUpPercent = stepUpPercentInput.toDoubleOrNull() ?: 0.0

    var stepUpIntervalYearsInput by remember { mutableStateOf("1") }
    val stepUpIntervalYears = stepUpIntervalYearsInput.toIntOrNull()?.coerceAtLeast(1) ?: 1
    val stepUpIntervalPeriods = stepUpIntervalYears * freqPeriods

    val periodRate = (annualRate / 100.0) / freqPeriods

    val (totalInvestment, totalCorpus) = remember(initialSip, periodRate, tenurePeriods, stepUpPercent, stepUpIntervalPeriods) {
        if (initialSip > 0 && tenurePeriods > 0) {
            var investedSum = 0.0
            var accumCorpus = 0.0
            for (i in 1..tenurePeriods) {
                val stepCount = (i - 1) / stepUpIntervalPeriods
                val currentSip = initialSip * (1.0 + (stepUpPercent / 100.0)).pow(stepCount.toDouble())
                investedSum += currentSip
                accumCorpus = (accumCorpus + currentSip) * (1.0 + periodRate)
            }
            Pair(investedSum, accumCorpus)
        } else Pair(0.0, 0.0)
    }

    val estReturns = (totalCorpus - totalInvestment).coerceAtLeast(0.0)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Step-Up SIP (SUSIP) Inputs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                OutlinedTextField(
                    value = initialSipInput,
                    onValueChange = { initialSipInput = it },
                    label = { Text("Initial SIP Amount per Period") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )

                Text("Investment Frequency", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Monthly", "Quarterly", "Half Yearly", "Yearly").forEach { freq ->
                        FilterChip(
                            selected = frequency == freq,
                            onClick = { frequency = freq },
                            label = { Text(freq, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                OutlinedTextField(
                    value = rateInput,
                    onValueChange = { rateInput = it },
                    label = { Text("Expected Return Rate (% p.a.)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )

                OutlinedTextField(
                    value = tenureInput,
                    onValueChange = { tenureInput = it },
                    label = { Text("Investment Tenure (Number of Periods)") },
                    supportingText = { Text("e.g. 60 for 5 Years if Monthly is selected") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )

                OutlinedTextField(
                    value = stepUpPercentInput,
                    onValueChange = { stepUpPercentInput = it },
                    label = { Text("Step-Up Percentage (%)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )

                OutlinedTextField(
                    value = stepUpIntervalYearsInput,
                    onValueChange = { stepUpIntervalYearsInput = it },
                    label = { Text("Step-Up Interval (in Years, default: 1 Year)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )
            }
        }

        SipResultSummaryCard(
            totalInvestment = totalInvestment,
            estReturns = estReturns,
            totalCorpus = totalCorpus,
            viewModel = viewModel
        )
    }
}

@Composable
fun SipResultSummaryCard(
    totalInvestment: Double,
    estReturns: Double,
    totalCorpus: Double,
    viewModel: ExpenseViewModel
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Investment Summary Output", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Total Investment:", style = MaterialTheme.typography.bodyMedium)
                Text(viewModel.formatAmount(totalInvestment), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Estimated Returns:", style = MaterialTheme.typography.bodyMedium)
                Text(viewModel.formatAmount(estReturns), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }

            HorizontalDivider()

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Total Corpus (Future Value):", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(viewModel.formatAmount(totalCorpus), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }

            if (totalCorpus > 0) {
                val investRatio = if (totalCorpus > 0.0) (totalInvestment / totalCorpus).toFloat().let { if (it.isNaN()) 0f else it.coerceIn(0f, 1f) } else 0f
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { investRatio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = MaterialTheme.colorScheme.outline,
                    trackColor = MaterialTheme.colorScheme.primary
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Invested: ${(investRatio * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                    Text("Returns: ${((1f - investRatio) * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NpvCalculatorTab(viewModel: ExpenseViewModel) {
    var discountRateInput by remember { mutableStateOf("10.0") }
    val discountRate = discountRateInput.toDoubleOrNull() ?: 0.0

    var recurringAmountInput by remember { mutableStateOf("5000") }
    val recurringAmount = recurringAmountInput.toDoubleOrNull() ?: 0.0

    var frequency by remember { mutableStateOf("Monthly") }
    val freqPeriods = when (frequency) {
        "Quarterly" -> 4
        "Half Yearly" -> 2
        "Yearly" -> 1
        else -> 12
    }

    var recurringPeriodsInput by remember { mutableStateOf("12") }
    val recurringPeriods = recurringPeriodsInput.toIntOrNull() ?: 0

    var isBeginningOfPeriod by remember { mutableStateOf(false) }

    val unequalRows = remember { mutableStateListOf<UnequalCashFlow>() }

    var showNpvSchedule by remember { mutableStateOf<List<NpvScheduleRow>?>(null) }

    showNpvSchedule?.let { schedule ->
        NpvScheduleOverlay(
            schedule = schedule,
            viewModel = viewModel,
            onBack = { showNpvSchedule = null }
        )
        return
    }

    val periodicDiscountRate = (discountRate / 100.0) / freqPeriods

    val (schedule, npvTotal, totalInflow) = remember(
        discountRate, recurringAmount, recurringPeriods,
        unequalRows.map { Triple(it.id, it.amountText, it.periodText) },
        isBeginningOfPeriod, freqPeriods
    ) {
        val maxUnequalPeriod = unequalRows.maxOfOrNull { it.periodText.toIntOrNull() ?: 0 } ?: 0
        val maxPeriods = maxOf(recurringPeriods, maxUnequalPeriod).coerceAtLeast(1)

        val scheduleList = mutableListOf<NpvScheduleRow>()
        var accumulatedNpv = 0.0
        var totalRawCashFlow = 0.0

        for (t in 1..maxPeriods) {
            var periodCf = if (t <= recurringPeriods) recurringAmount else 0.0
            
            unequalRows.forEach { row ->
                val pNum = row.periodText.toIntOrNull() ?: 0
                if (pNum == t) {
                    periodCf += (row.amountText.toDoubleOrNull() ?: 0.0)
                }
            }

            val exp = if (isBeginningOfPeriod) (t - 1).toDouble() else t.toDouble()
            val discountFactor = 1.0 / (1.0 + periodicDiscountRate).pow(exp)
            val pv = periodCf * discountFactor
            accumulatedNpv += pv
            totalRawCashFlow += periodCf

            scheduleList.add(
                NpvScheduleRow(
                    period = t,
                    cashFlow = periodCf,
                    discountFactor = discountFactor,
                    presentValue = pv,
                    cumulativeNpv = accumulatedNpv
                )
            )
        }

        Triple(scheduleList, accumulatedNpv, totalRawCashFlow)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("NPV Inputs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                OutlinedTextField(
                    value = discountRateInput,
                    onValueChange = { discountRateInput = it },
                    label = { Text("Annual Discount Rate (%)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )

                OutlinedTextField(
                    value = recurringAmountInput,
                    onValueChange = { recurringAmountInput = it },
                    label = { Text("Recurring Cash Flow Amount") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )

                Text("Cash Flow Frequency", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Monthly", "Quarterly", "Half Yearly", "Yearly").forEach { freq ->
                        FilterChip(
                            selected = frequency == freq,
                            onClick = { frequency = freq },
                            label = { Text(freq, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                OutlinedTextField(
                    value = recurringPeriodsInput,
                    onValueChange = { recurringPeriodsInput = it },
                    label = { Text("Number of Periods for Recurring Cash Flow") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Cash Flow Timing", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (isBeginningOfPeriod) "Beginning of Period (Annuity Due)" else "End of Period (Ordinary Annuity)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isBeginningOfPeriod,
                        onCheckedChange = { isBeginningOfPeriod = it }
                    )
                }
            }
        }

    
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Unequal / Lump-Sum Cash Flows", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    IconButton(
                        onClick = { unequalRows.add(UnequalCashFlow(amountText = "", periodText = "${unequalRows.size + 1}")) }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Row", tint = MaterialTheme.colorScheme.primary)
                    }
                }

                if (unequalRows.isEmpty()) {
                    Text("No unequal cash flows added. Tap + to add lump-sum cash flows for specific periods.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    unequalRows.forEachIndexed { idx, row ->
                        key(row.id) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = row.amountText,
                                    onValueChange = { input -> unequalRows[idx] = row.copy(amountText = input) },
                                    label = { Text("Amount ($/₹)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = CircleShape
                                )
                                OutlinedTextField(
                                    value = row.periodText,
                                    onValueChange = { input -> unequalRows[idx] = row.copy(periodText = input) },
                                    label = { Text("Period #") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(0.7f),
                                    shape = CircleShape
                                )
                                IconButton(
                                    onClick = { unequalRows.removeAt(idx) }
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }

    
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("NPV Valuation Output", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Total Cash Flow (Nominal):", style = MaterialTheme.typography.bodyMedium)
                    Text(viewModel.formatAmount(totalInflow), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Total Discount Value:", style = MaterialTheme.typography.bodyMedium)
                    Text(viewModel.formatAmount(totalInflow - npvTotal), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
                }

                HorizontalDivider()

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Net Present Value (NPV):", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(viewModel.formatAmount(npvTotal), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }

                Button(
                    onClick = { showNpvSchedule = schedule },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    shape = CircleShape
                ) {
                    Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("See Discounting Schedule")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NpvScheduleOverlay(
    schedule: List<NpvScheduleRow>,
    viewModel: ExpenseViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
        onResult = { uri ->
            uri?.let {
                try {
                    context.contentResolver.openOutputStream(it)?.use { os ->
                        val sb = StringBuilder("Period,Cash Flow,Discount Factor,Present Value,Cumulative NPV\n")
                        schedule.forEach { r ->
                            sb.append("${r.period},${r.cashFlow},${String.format(Locale.US, "%.4f", r.discountFactor)},${r.presentValue},${r.cumulativeNpv}\n")
                        }
                        os.write(sb.toString().toByteArray())
                    }
                    Toast.makeText(context, "Exported NPV schedule to CSV", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(context, "Export failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("NPV Discounting Schedule", maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null) } },
                actions = {
                    IconButton(onClick = { exportLauncher.launch("NPV_Schedule.csv") }) {
                        Icon(Icons.Default.FileDownload, "Export")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Period", modifier = Modifier.weight(0.8f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                Text("Cash Flow", modifier = Modifier.weight(1.3f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                Text("Discount Factor", modifier = Modifier.weight(1.3f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                Text("Present Value", modifier = Modifier.weight(1.4f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                Text("Cumulative NPV", modifier = Modifier.weight(1.5f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
            }

            LazyColumn(modifier = Modifier.fillMaxSize().weight(1f)) {
                items(schedule, key = { it.period }) { r ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${r.period}", modifier = Modifier.weight(0.8f), style = MaterialTheme.typography.bodySmall)
                        Text(viewModel.formatAmount(r.cashFlow), modifier = Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall)
                        Text(String.format(Locale.US, "%.4f", r.discountFactor), modifier = Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall)
                        Text(viewModel.formatAmount(r.presentValue), modifier = Modifier.weight(1.4f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        Text(viewModel.formatAmount(r.cumulativeNpv), modifier = Modifier.weight(1.5f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }
    }
}

data class FvScheduleRow(
    val period: Int,
    val cashFlow: Double,
    val compoundingFactor: Double,
    val futureValue: Double,
    val cumulativeFv: Double
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FvCalculatorTab(viewModel: ExpenseViewModel) {
    var interestRateInput by remember { mutableStateOf("10.0") }
    val annualRate = interestRateInput.toDoubleOrNull() ?: 0.0

    var recurringAmountInput by remember { mutableStateOf("5000") }
    val recurringAmount = recurringAmountInput.toDoubleOrNull() ?: 0.0

    var frequency by remember { mutableStateOf("Monthly") }
    val freqPeriods = when (frequency) {
        "Quarterly" -> 4
        "Half Yearly" -> 2
        "Yearly" -> 1
        else -> 12
    }

    var recurringPeriodsInput by remember { mutableStateOf("12") }
    val recurringPeriods = recurringPeriodsInput.toIntOrNull() ?: 0

    var isBeginningOfPeriod by remember { mutableStateOf(false) }

    val unequalRows = remember { mutableStateListOf<UnequalCashFlow>() }

    var showFvSchedule by remember { mutableStateOf<List<FvScheduleRow>?>(null) }

    showFvSchedule?.let { schedule ->
        FvScheduleOverlay(
            schedule = schedule,
            viewModel = viewModel,
            onBack = { showFvSchedule = null }
        )
        return
    }

    val periodicRate = (annualRate / 100.0) / freqPeriods

    val (schedule, fvTotal, totalNominal) = remember(
        annualRate, recurringAmount, recurringPeriods,
        unequalRows.map { Triple(it.id, it.amountText, it.periodText) },
        isBeginningOfPeriod, freqPeriods
    ) {
        val maxUnequalPeriod = unequalRows.maxOfOrNull { it.periodText.toIntOrNull() ?: 0 } ?: 0
        val maxPeriods = maxOf(recurringPeriods, maxUnequalPeriod).coerceAtLeast(1)

        val scheduleList = mutableListOf<FvScheduleRow>()
        var accumulatedFv = 0.0
        var totalRawCashFlow = 0.0

        for (t in 1..maxPeriods) {
            var periodCf = if (t <= recurringPeriods) recurringAmount else 0.0
            
            unequalRows.forEach { row ->
                val pNum = row.periodText.toIntOrNull() ?: 0
                if (pNum == t) {
                    periodCf += (row.amountText.toDoubleOrNull() ?: 0.0)
                }
            }

            val exp = if (isBeginningOfPeriod) (maxPeriods - t + 1).toDouble() else (maxPeriods - t).toDouble()
            val compoundingFactor = (1.0 + periodicRate).pow(exp)
            val fv = periodCf * compoundingFactor
            accumulatedFv += fv
            totalRawCashFlow += periodCf

            scheduleList.add(
                FvScheduleRow(
                    period = t,
                    cashFlow = periodCf,
                    compoundingFactor = compoundingFactor,
                    futureValue = fv,
                    cumulativeFv = accumulatedFv
                )
            )
        }

        Triple(scheduleList, accumulatedFv, totalRawCashFlow)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Future Value (FV) Inputs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                OutlinedTextField(
                    value = interestRateInput,
                    onValueChange = { interestRateInput = it },
                    label = { Text("Annual Interest / Growth Rate (%)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )

                OutlinedTextField(
                    value = recurringAmountInput,
                    onValueChange = { recurringAmountInput = it },
                    label = { Text("Recurring Cash Flow Amount") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )

                Text("Cash Flow Frequency", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Monthly", "Quarterly", "Half Yearly", "Yearly").forEach { freq ->
                        FilterChip(
                            selected = frequency == freq,
                            onClick = { frequency = freq },
                            label = { Text(freq, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                OutlinedTextField(
                    value = recurringPeriodsInput,
                    onValueChange = { recurringPeriodsInput = it },
                    label = { Text("Number of Periods for Recurring Cash Flow") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Cash Flow Timing", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (isBeginningOfPeriod) "Beginning of Period (Annuity Due)" else "End of Period (Ordinary Annuity)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isBeginningOfPeriod,
                        onCheckedChange = { isBeginningOfPeriod = it }
                    )
                }
            }
        }

    
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Unequal / Lump-Sum Cash Flows", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    IconButton(
                        onClick = { unequalRows.add(UnequalCashFlow(amountText = "", periodText = "${unequalRows.size + 1}")) }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Row", tint = MaterialTheme.colorScheme.primary)
                    }
                }

                if (unequalRows.isEmpty()) {
                    Text("No unequal cash flows added. Tap + to add lump-sum cash flows for specific periods.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    unequalRows.forEachIndexed { idx, row ->
                        key(row.id) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = row.amountText,
                                    onValueChange = { input -> unequalRows[idx] = row.copy(amountText = input) },
                                    label = { Text("Amount ($/₹)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = CircleShape
                                )
                                OutlinedTextField(
                                    value = row.periodText,
                                    onValueChange = { input -> unequalRows[idx] = row.copy(periodText = input) },
                                    label = { Text("Period #") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(0.7f),
                                    shape = CircleShape
                                )
                                IconButton(
                                    onClick = { unequalRows.removeAt(idx) }
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }


        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Future Value (FV) Output", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Total Cash Invested (Nominal):", style = MaterialTheme.typography.bodyMedium)
                    Text(viewModel.formatAmount(totalNominal), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Total Interest / Growth Earned:", style = MaterialTheme.typography.bodyMedium)
                    Text(viewModel.formatAmount((fvTotal - totalNominal).coerceAtLeast(0.0)), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }

                HorizontalDivider()

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Future Value (FV):", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(viewModel.formatAmount(fvTotal), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }

                Button(
                    onClick = { showFvSchedule = schedule },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    shape = CircleShape
                ) {
                    Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("See Compounding Schedule")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FvScheduleOverlay(
    schedule: List<FvScheduleRow>,
    viewModel: ExpenseViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
        onResult = { uri ->
            uri?.let {
                try {
                    context.contentResolver.openOutputStream(it)?.use { os ->
                        val sb = StringBuilder("Period,Cash Flow,Compounding Factor,Future Value,Cumulative FV\n")
                        schedule.forEach { r ->
                            sb.append("${r.period},${r.cashFlow},${String.format(Locale.US, "%.4f", r.compoundingFactor)},${r.futureValue},${r.cumulativeFv}\n")
                        }
                        os.write(sb.toString().toByteArray())
                    }
                    Toast.makeText(context, "Exported FV schedule to CSV", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(context, "Export failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("FV Compounding Schedule", maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null) } },
                actions = {
                    IconButton(onClick = { exportLauncher.launch("FV_Schedule.csv") }) {
                        Icon(Icons.Default.FileDownload, "Export")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Period", modifier = Modifier.weight(0.8f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                Text("Cash Flow", modifier = Modifier.weight(1.3f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                Text("Compounding Factor", modifier = Modifier.weight(1.4f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                Text("Future Value", modifier = Modifier.weight(1.4f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                Text("Cumulative FV", modifier = Modifier.weight(1.5f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
            }

            LazyColumn(modifier = Modifier.fillMaxSize().weight(1f)) {
                items(schedule, key = { it.period }) { r ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${r.period}", modifier = Modifier.weight(0.8f), style = MaterialTheme.typography.bodySmall)
                        Text(viewModel.formatAmount(r.cashFlow), modifier = Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall)
                        Text(String.format(Locale.US, "%.4f", r.compoundingFactor), modifier = Modifier.weight(1.4f), style = MaterialTheme.typography.bodySmall)
                        Text(viewModel.formatAmount(r.futureValue), modifier = Modifier.weight(1.4f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        Text(viewModel.formatAmount(r.cumulativeFv), modifier = Modifier.weight(1.5f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }
    }
}

data class CashflowRowInput(
    var amountStr: String = "",
    var periodsStr: String = ""
)

fun calculateIrr(
    rawCashflow: Double,
    isBeginning: Boolean,
    periods: Int,
    intervalFrequency: Int,
    futureValue: Double
): Pair<Double, Double> {
    if (periods <= 0) return Pair(0.0, 0.0)

    val cashflow = -Math.abs(rawCashflow)

    fun f(r: Double): Double {
        if (1.0 + r <= 0.0) return 1e9
        var sum = 0.0
        for (t in 1..periods) {
            val discount = if (isBeginning) Math.pow(1.0 + r, (t - 1).toDouble()) else Math.pow(1.0 + r, t.toDouble())
            if (discount != 0.0) {
                sum += cashflow / discount
            }
        }
        val fvDiscount = Math.pow(1.0 + r, periods.toDouble())
        if (fvDiscount != 0.0) {
            sum += futureValue / fvDiscount
        }
        return sum
    }

    fun fPrime(r: Double): Double {
        if (1.0 + r <= 0.0) return 1e9
        var sum = 0.0
        for (t in 1..periods) {
            val exp = if (isBeginning) t.toDouble() else (t + 1).toDouble()
            val factor = if (isBeginning) (t - 1).toDouble() else t.toDouble()
            val denom = Math.pow(1.0 + r, exp)
            if (denom != 0.0) {
                sum -= (factor * cashflow) / denom
            }
        }
        val fvDenom = Math.pow(1.0 + r, (periods + 1).toDouble())
        if (fvDenom != 0.0) {
            sum -= (periods * futureValue) / fvDenom
        }
        return sum
    }

    var r = 0.05
    var iter = 0
    while (iter < 100) {
        val y = f(r)
        val dy = fPrime(r)
        if (Math.abs(y) < 1e-7 || dy.isNaN() || Math.abs(dy) < 1e-12) break
        val nextR = r - y / dy
        if (nextR.isNaN() || nextR.isInfinite() || Math.abs(nextR - r) < 1e-7) {
            r = if (nextR.isNaN() || nextR.isInfinite()) r else nextR
            break
        }
        r = nextR
        iter++
    }

    val periodicIrrPercent = if (r.isNaN() || r.isInfinite()) 0.0 else r * 100.0
    val annualizedIrrPercent = if (r <= -1.0 || r.isNaN() || r.isInfinite()) 0.0 else ((Math.pow(1.0 + r, intervalFrequency.toDouble()) - 1.0) * 100.0).let { if (it.isNaN() || it.isInfinite()) 0.0 else it }

    return Pair(periodicIrrPercent, annualizedIrrPercent)
}

fun calculateXirr(
    rows: List<CashflowRowInput>,
    isBeginning: Boolean,
    futureValue: Double
): Pair<Double, Double> {
    val expandedCashflows = mutableListOf<Pair<Int, Double>>()
    var maxPeriod = 0

    rows.forEach { row ->
        val rawAmt = row.amountStr.toDoubleOrNull() ?: 0.0
        val amt = -Math.abs(rawAmt)
        val pList = row.periodsStr.split(",")
            .mapNotNull { it.trim().toIntOrNull() }

        pList.forEach { p ->
            expandedCashflows.add(Pair(p, amt))
            if (p > maxPeriod) maxPeriod = p
        }
    }

    if (maxPeriod <= 0 && futureValue > 0) maxPeriod = 1

    fun f(r: Double): Double {
        if (1.0 + r <= 0.0) return 1e9
        var sum = 0.0
        expandedCashflows.forEach { (p, amt) ->
            val actualP = if (isBeginning) Math.max(0, p - 1) else p
            val discount = Math.pow(1.0 + r, actualP.toDouble())
            if (discount != 0.0) {
                sum += amt / discount
            }
        }
        val fvDiscount = Math.pow(1.0 + r, maxPeriod.toDouble())
        if (fvDiscount != 0.0) {
            sum += futureValue / fvDiscount
        }
        return sum
    }

    fun fPrime(r: Double): Double {
        if (1.0 + r <= 0.0) return 1e9
        var sum = 0.0
        expandedCashflows.forEach { (p, amt) ->
            val actualP = if (isBeginning) Math.max(0, p - 1) else p
            val denom = Math.pow(1.0 + r, (actualP + 1).toDouble())
            if (denom != 0.0) {
                sum -= (actualP * amt) / denom
            }
        }
        val fvDenom = Math.pow(1.0 + r, (maxPeriod + 1).toDouble())
        if (fvDenom != 0.0) {
            sum -= (maxPeriod * futureValue) / fvDenom
        }
        return sum
    }

    var r = 0.05
    var iter = 0
    while (iter < 100) {
        val y = f(r)
        val dy = fPrime(r)
        if (Math.abs(y) < 1e-7 || dy.isNaN() || Math.abs(dy) < 1e-12) break
        val nextR = r - y / dy
        if (nextR.isNaN() || nextR.isInfinite() || Math.abs(nextR - r) < 1e-7) {
            r = if (nextR.isNaN() || nextR.isInfinite()) r else nextR
            break
        }
        r = nextR
        iter++
    }

    val periodXirrPercent = if (r.isNaN() || r.isInfinite()) 0.0 else r * 100.0
    val annualizedXirrPercent = if (r <= -1.0 || r.isNaN() || r.isInfinite()) 0.0 else ((Math.pow(1.0 + r, 12.0) - 1.0) * 100.0).let { if (it.isNaN() || it.isInfinite()) 0.0 else it }

    return Pair(periodXirrPercent, annualizedXirrPercent)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IrrCalculatorTab(viewModel: ExpenseViewModel) {
    var cashflowInput by remember { mutableStateOf("") }
    var isBeginningOfPeriod by remember { mutableStateOf(false) }
    var periodsInput by remember { mutableStateOf("") }
    var frequency by remember { mutableStateOf("Monthly") }
    var futureValueInput by remember { mutableStateOf("") }

    val freqPeriods = when (frequency) {
        "Quarterly" -> 4
        "Half Yearly" -> 2
        "Yearly" -> 1
        else -> 12
    }

    val cashflow = cashflowInput.toDoubleOrNull() ?: 0.0
    val periods = periodsInput.toIntOrNull() ?: 0
    val futureValue = futureValueInput.toDoubleOrNull() ?: 0.0

    val (periodicIrr, annualizedIrr) = remember(cashflow, isBeginningOfPeriod, periods, freqPeriods, futureValue) {
        calculateIrr(cashflow, isBeginningOfPeriod, periods, freqPeriods, futureValue)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("IRR Inputs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = cashflowInput,
                    onValueChange = { cashflowInput = it },
                    label = { Text("Periodic Cashflow Amount") },
                    placeholder = { Text("e.g. 10000") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )

                Spacer(Modifier.height(12.dp))

                Text("Cashflow Timing", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !isBeginningOfPeriod,
                        onClick = { isBeginningOfPeriod = false },
                        label = { Text("End of Period") }
                    )
                    FilterChip(
                        selected = isBeginningOfPeriod,
                        onClick = { isBeginningOfPeriod = true },
                        label = { Text("Beginning of Period") }
                    )
                }

                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = periodsInput,
                    onValueChange = { periodsInput = it },
                    label = { Text("Number of Periods") },
                    placeholder = { Text("e.g. 12") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )

                Spacer(Modifier.height(12.dp))

                var freqExpanded by remember { mutableStateOf(false) }
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = frequency,
                        onValueChange = {},
                        label = { Text("Interval / Frequency") },
                        readOnly = true,
                        modifier = Modifier.fillMaxWidth().clickable { freqExpanded = true },
                        enabled = false,
                        colors = OutlinedTextFieldDefaults.colors(
                            disabledTextColor = MaterialTheme.colorScheme.onSurface,
                            disabledBorderColor = MaterialTheme.colorScheme.outline,
                            disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        trailingIcon = { Icon(Icons.Default.ArrowDropDown, "") }
                    )
                    DropdownMenu(expanded = freqExpanded, onDismissRequest = { freqExpanded = false }) {
                        listOf("Monthly", "Quarterly", "Half Yearly", "Yearly").forEach { item ->
                            DropdownMenuItem(
                                text = { Text(item) },
                                onClick = {
                                    frequency = item
                                    freqExpanded = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = futureValueInput,
                    onValueChange = { futureValueInput = it },
                    label = { Text("Future Value (Terminal Amount)") },
                    placeholder = { Text("e.g. 135000") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("IRR Valuation Output", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Periodic IRR ($frequency):", style = MaterialTheme.typography.bodyLarge)
                    Text(String.format(Locale.US, "%.2f%%", periodicIrr), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                }

                Spacer(Modifier.height(8.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Annualized Return:", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        String.format(Locale.US, "%.2f%% p.a.", annualizedIrr),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

data class XirrRowInputState(
    val id: Int,
    var amountText: String = "",
    var periodsText: String = ""
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XirrCalculatorTab(viewModel: ExpenseViewModel) {
    var nextRowId by remember { mutableStateOf(2) }
    val rowInputs = remember {
        mutableStateListOf(
            XirrRowInputState(1, "", "")
        )
    }

    var isBeginningOfPeriod by remember { mutableStateOf(false) }
    var futureValueInput by remember { mutableStateOf("") }
    val futureValue = futureValueInput.toDoubleOrNull() ?: 0.0

    val (periodXirr, annualizedXirr) = remember(
        rowInputs.map { Triple(it.id, it.amountText, it.periodsText) },
        isBeginningOfPeriod, futureValue
    ) {
        val calcRows = rowInputs.map { CashflowRowInput(it.amountText, it.periodsText) }
        calculateXirr(calcRows, isBeginningOfPeriod, futureValue)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("XIRR Inputs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))

                Text("Cashflow Rows:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))

                rowInputs.forEachIndexed { idx, rowState ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = rowState.amountText,
                            onValueChange = {
                                rowInputs[idx] = rowState.copy(amountText = it)
                            },
                            label = { Text("Cashflow Amount") },
                            placeholder = { Text("e.g. 10000") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )

                        OutlinedTextField(
                            value = rowState.periodsText,
                            onValueChange = {
                                rowInputs[idx] = rowState.copy(periodsText = it)
                            },
                            label = { Text("Period(s)") },
                            placeholder = { Text("e.g. 1, 2, 3") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )

                        if (rowInputs.size > 1) {
                            IconButton(onClick = { rowInputs.removeAt(idx) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete Row", tint = Color.Red)
                            }
                        }
                    }
                }

                TextButton(onClick = {
                    rowInputs.add(XirrRowInputState(nextRowId, "", ""))
                    nextRowId++
                }) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(4.dp))
                    Text("Add Cashflow Row")
                }

                Spacer(Modifier.height(12.dp))

                Text("Cashflow Timing", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !isBeginningOfPeriod,
                        onClick = { isBeginningOfPeriod = false },
                        label = { Text("End of Period") }
                    )
                    FilterChip(
                        selected = isBeginningOfPeriod,
                        onClick = { isBeginningOfPeriod = true },
                        label = { Text("Beginning of Period") }
                    )
                }

                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = futureValueInput,
                    onValueChange = { futureValueInput = it },
                    label = { Text("Future Value (Terminal Amount)") },
                    placeholder = { Text("e.g. 100000") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("XIRR Valuation Output", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Period XIRR:", style = MaterialTheme.typography.bodyLarge)
                    Text(String.format(Locale.US, "%.2f%%", periodXirr), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                }

                Spacer(Modifier.height(8.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Annualized XIRR:", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        String.format(Locale.US, "%.2f%% p.a.", annualizedXirr),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
fun FireSimulatorTab(viewModel: ExpenseViewModel) {
    val autoPreFill by viewModel.getFireAutoPreFillData().collectAsState(
        initial = FireAutoPreFillData(50000.0, 30000.0, 1500.0)
    )

    var currentAge by remember { mutableStateOf(30) }
    var targetAge by remember { mutableStateOf(50) }
    var investedAssets by remember(autoPreFill) { mutableStateOf(autoPreFill.investedAssets) }
    var annualExpenses by remember(autoPreFill) { mutableStateOf(if (autoPreFill.annualExpenses > 0) autoPreFill.annualExpenses.coerceIn(100000.0, 2000000.0) else 300000.0) }
    var monthlySavings by remember(autoPreFill) { mutableStateOf(autoPreFill.monthlySavings) }
    var expectedReturnPct by remember { mutableStateOf(10.0) }
    var expectedInflationPct by remember { mutableStateOf(6.0) }
    var swrPct by remember { mutableStateOf(4.0) }

    val inputs = FireSimulationInputs(
        currentAge = currentAge,
        targetRetirementAge = targetAge,
        investedAssets = investedAssets,
        annualExpenses = annualExpenses,
        monthlySavings = monthlySavings,
        expectedReturnPct = expectedReturnPct,
        expectedInflationPct = expectedInflationPct,
        safeWithdrawalRatePct = swrPct
    )

    val result = remember(inputs) {
        FireSimulatorEngine.calculateFire(inputs)
    }

    var inspectedProjection by remember { mutableStateOf<FireYearProjection?>(null) }
    var metricExplanationKey by remember { mutableStateOf<String?>(null) }

    if (metricExplanationKey != null) {
        val (dialogTitle, contentItems) = when (metricExplanationKey) {
            "fire_target" -> "FIRE Target (25x Rule)" to listOf(
                "Formula" to "Annual Expenses ÷ SWR (e.g., Annual Expenses × 25 at 4% SWR).",
                "Meaning" to "The total accumulated portfolio size required to achieve complete financial independence at current expense levels."
            )
            "projected_fire" -> "Projected FIRE Age & Year" to listOf(
                "Meaning" to "The exact age and calendar year when your compounding portfolio (initial assets + monthly contributions + investment returns) will cross your inflated FIRE target line.",
                "Green Accent" to "Indicates you reach FIRE before or by your target retirement age.",
                "Red Accent" to "Indicates your current savings rate is insufficient to reach FIRE within the 40-year projection window."
            )
            "coast_fire" -> "Coast FIRE Target Today" to listOf(
                "Meaning" to "The amount of money you need in your portfolio today such that, even if you stop saving completely (0 further monthly contributions), your existing assets will compound on their own to reach your FIRE target by your target retirement age.",
                "If Reached (Green)" to "You have achieved Coast FIRE. You only need to earn enough to cover current living expenses; you no longer need to save extra for retirement."
            )
            "lean_fat_fire" -> "Lean FIRE vs. Fat FIRE" to listOf(
                "Lean FIRE (80% Expenses)" to "Target for a minimalist lifestyle budget (0.80 × Standard Target).",
                "Fat FIRE (125% Expenses)" to "Target for a luxury lifestyle budget (1.25 × Standard Target)."
            )
            else -> "" to emptyList()
        }

        AlertDialog(
            onDismissRequest = { metricExplanationKey = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(dialogTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    contentItems.forEach { (header, desc) ->
                        Column {
                            Text("• $header:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text(desc, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp, top = 2.dp))
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { metricExplanationKey = null }) {
                    Text("Got It")
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.LocalFireDepartment,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "FIRE Retirement Simulator",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Project your portfolio compounding timeline to Financial Independence and Early Retirement. Tap cards or chart points for details.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FireMetricCard(
                title = "FIRE Target (25x)",
                value = viewModel.formatAmount(result.standardFireTarget),
                color = MaterialTheme.colorScheme.primary,
                onClick = { metricExplanationKey = "fire_target" },
                modifier = Modifier.weight(1f)
            )
            FireMetricCard(
                title = "Projected FIRE",
                value = if (result.projectedFireAge != null) "Age ${result.projectedFireAge} (${result.projectedFireYear})" else "50+ Years",
                color = if (result.isFireReachedInProjection) Color(0xFF2E7D32) else Color(0xFFD32F2F),
                onClick = { metricExplanationKey = "projected_fire" },
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FireMetricCard(
                title = "Coast FIRE Today",
                value = viewModel.formatAmount(result.coastFireTargetToday),
                color = if (result.isCoastFireReachedToday) Color(0xFF2E7D32) else Color(0xFF1976D2),
                onClick = { metricExplanationKey = "coast_fire" },
                modifier = Modifier.weight(1f)
            )
            FireMetricCard(
                title = "Lean / Fat FIRE",
                value = "${viewModel.formatAmount(result.leanFireTarget)} / ${viewModel.formatAmount(result.fatFireTarget)}",
                color = Color(0xFF7B1FA2),
                onClick = { metricExplanationKey = "lean_fat_fire" },
                modifier = Modifier.weight(1f)
            )
        }

        
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "40-Year Portfolio Growth vs FIRE Target",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(12.dp))

                FireProjectionCanvas(
                    result = result,
                    viewModel = viewModel,
                    inspectedProjection = inspectedProjection,
                    onInspectYear = { inspectedProjection = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                )

                val proj = inspectedProjection
                if (proj != null) {
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Year ${proj.year} (Age ${proj.age})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (proj.portfolioValue >= proj.fireTarget) {
                                    Surface(color = Color(0xFF2E7D32).copy(alpha = 0.15f), shape = RoundedCornerShape(6.dp)) {
                                        Text("FIRE Reached 🎉", style = MaterialTheme.typography.labelSmall, color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                                    }
                                }
                            }
                            HorizontalDivider()
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Portfolio Value:", style = MaterialTheme.typography.bodyMedium)
                                Text(viewModel.formatAmount(proj.portfolioValue), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Inflated FIRE Target:", style = MaterialTheme.typography.bodyMedium)
                                Text(viewModel.formatAmount(proj.fireTarget), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = Color(0xFFFF8F00))
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Annual Contribution:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(viewModel.formatAmount(proj.annualContribution), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "What-If Scenario Controls",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Current Age: $currentAge", style = MaterialTheme.typography.labelLarge)
                        Text("Retirement Target: Age $targetAge", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = currentAge.toFloat(),
                        onValueChange = { currentAge = it.toInt(); if (targetAge <= currentAge) targetAge = currentAge + 5 },
                        valueRange = 18f..70f,
                        steps = 51
                    )
                }

                
                Column {
                    Text("Target Retirement Age: Age $targetAge", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = targetAge.toFloat(),
                        onValueChange = { targetAge = it.toInt() },
                        valueRange = (currentAge + 1).toFloat()..80f
                    )
                }

                
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Monthly Savings / Contribution", style = MaterialTheme.typography.labelLarge)
                        Text(viewModel.formatAmount(monthlySavings), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = monthlySavings.toFloat(),
                        onValueChange = { monthlySavings = it.toDouble() },
                        valueRange = 0f..100000f
                    )
                }

                
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Annual Living Expenses", style = MaterialTheme.typography.labelLarge)
                        Text(viewModel.formatAmount(annualExpenses), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = annualExpenses.toFloat().coerceIn(100000f, 2000000f),
                        onValueChange = { annualExpenses = it.toDouble() },
                        valueRange = 100000f..2000000f
                    )
                }

                
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Expected Annual Return", style = MaterialTheme.typography.labelLarge)
                        Text("${String.format(Locale.US, "%.1f", expectedReturnPct)}%", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = expectedReturnPct.toFloat(),
                        onValueChange = { expectedReturnPct = it.toDouble() },
                        valueRange = 1f..20f
                    )
                }

                
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Expected Inflation Rate", style = MaterialTheme.typography.labelLarge)
                        Text("${String.format(Locale.US, "%.1f", expectedInflationPct)}%", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = expectedInflationPct.toFloat(),
                        onValueChange = { expectedInflationPct = it.toDouble() },
                        valueRange = 0f..15f
                    )
                }

                
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Safe Withdrawal Rate (SWR)", style = MaterialTheme.typography.labelLarge)
                        Text("${String.format(Locale.US, "%.1f", swrPct)}%", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = swrPct.toFloat(),
                        onValueChange = { swrPct = it.toDouble() },
                        valueRange = 2f..8f
                    )
                }
            }
        }
    }
}

@Composable
private fun FireProjectionCanvas(
    result: FireSimulationResult,
    viewModel: ExpenseViewModel,
    inspectedProjection: FireYearProjection?,
    onInspectYear: (FireYearProjection) -> Unit,
    modifier: Modifier = Modifier
) {
    val projections = result.yearlyProjections
    if (projections.isEmpty()) return

    val textMeasurer = rememberTextMeasurer()
    val axisTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val textStyle = MaterialTheme.typography.labelSmall.copy(color = axisTextColor)

    val selectedIndex = inspectedProjection?.let { p ->
        projections.indexOfFirst { it.year == p.year }.takeIf { it >= 0 }
    } ?: (projections.size / 2)

    androidx.compose.foundation.Canvas(
        modifier = modifier.pointerInput(result) {
            detectTapGestures { offset ->
                val paddingLeft = 50.dp.toPx()
                val paddingRight = 16.dp.toPx()
                val width = size.width - paddingLeft - paddingRight
                val stepX = width / (projections.size - 1).toFloat()
                val rawIndex = ((offset.x - paddingLeft) / stepX).toInt()
                val index = rawIndex.coerceIn(0, projections.size - 1)
                onInspectYear(projections[index])
            }
        }
    ) {
        val paddingLeft = 50.dp.toPx()
        val paddingRight = 16.dp.toPx()
        val paddingTop = 20.dp.toPx()
        val paddingBottom = 32.dp.toPx()

        val chartWidth = size.width - paddingLeft - paddingRight
        val chartHeight = size.height - paddingTop - paddingBottom

        if (chartWidth <= 0 || chartHeight <= 0) return@Canvas

        val maxVal = projections.maxOf { maxOf(it.portfolioValue, it.fireTarget) }.coerceAtLeast(100.0)
        val stepX = chartWidth / (projections.size - 1).toFloat()

        
        drawText(
            textMeasurer = textMeasurer,
            text = "Amount",
            style = textStyle,
            topLeft = Offset(4.dp.toPx(), 0f)
        )

        
        val maxFormatted = viewModel.formatAmount(maxVal)
        val midFormatted = viewModel.formatAmount(maxVal / 2)

        drawText(
            textMeasurer = textMeasurer,
            text = maxFormatted,
            style = textStyle,
            topLeft = Offset(4.dp.toPx(), paddingTop)
        )
        drawLine(
            color = gridLineColor,
            start = Offset(paddingLeft, paddingTop),
            end = Offset(paddingLeft + chartWidth, paddingTop),
            strokeWidth = 1.dp.toPx()
        )

        drawText(
            textMeasurer = textMeasurer,
            text = midFormatted,
            style = textStyle,
            topLeft = Offset(4.dp.toPx(), paddingTop + chartHeight / 2 - 6.dp.toPx())
        )
        drawLine(
            color = gridLineColor,
            start = Offset(paddingLeft, paddingTop + chartHeight / 2),
            end = Offset(paddingLeft + chartWidth, paddingTop + chartHeight / 2),
            strokeWidth = 1.dp.toPx()
        )

        drawLine(
            color = gridLineColor,
            start = Offset(paddingLeft, paddingTop + chartHeight),
            end = Offset(paddingLeft + chartWidth, paddingTop + chartHeight),
            strokeWidth = 1.dp.toPx()
        )

        
        val xStepCount = 4
        for (i in 0..xStepCount) {
            val projIndex = (i * (projections.size - 1) / xStepCount).coerceIn(0, projections.size - 1)
            val proj = projections[projIndex]
            val x = paddingLeft + (projIndex * stepX)
            val label = "Age ${proj.age}"
            val measured = textMeasurer.measure(label, textStyle)
            drawText(
                textMeasurer = textMeasurer,
                text = label,
                style = textStyle,
                topLeft = Offset(x - measured.size.width / 2f, paddingTop + chartHeight + 4.dp.toPx())
            )
        }

        
        val xHeader = "Timeline (Age / Year)"
        val xHeaderMeasured = textMeasurer.measure(xHeader, textStyle)
        drawText(
            textMeasurer = textMeasurer,
            text = xHeader,
            style = textStyle,
            topLeft = Offset(paddingLeft + (chartWidth - xHeaderMeasured.size.width) / 2f, paddingTop + chartHeight + 18.dp.toPx())
        )

        
        val targetPath = Path()
        projections.forEachIndexed { i, proj ->
            val x = paddingLeft + (i * stepX)
            val y = paddingTop + chartHeight - ((proj.fireTarget / maxVal) * chartHeight).toFloat()
            if (i == 0) targetPath.moveTo(x, y) else targetPath.lineTo(x, y)
        }
        drawPath(
            path = targetPath,
            color = Color(0xFFFF8F00),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
        )

        
        val portfolioPath = Path()
        projections.forEachIndexed { i, proj ->
            val x = paddingLeft + (i * stepX)
            val y = paddingTop + chartHeight - ((proj.portfolioValue / maxVal) * chartHeight).toFloat()
            if (i == 0) portfolioPath.moveTo(x, y) else portfolioPath.lineTo(x, y)
        }
        drawPath(
            path = portfolioPath,
            color = Color(0xFF2E7D32),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx())
        )

        
        if (selectedIndex in projections.indices) {
            val proj = projections[selectedIndex]
            val x = paddingLeft + (selectedIndex * stepX)
            val yPortfolio = paddingTop + chartHeight - ((proj.portfolioValue / maxVal) * chartHeight).toFloat()
            val yTarget = paddingTop + chartHeight - ((proj.fireTarget / maxVal) * chartHeight).toFloat()

            drawLine(
                color = Color(0xFF1976D2).copy(alpha = 0.6f),
                start = Offset(x, paddingTop),
                end = Offset(x, paddingTop + chartHeight),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
            )

            drawCircle(color = Color(0xFFFF8F00), radius = 6.dp.toPx(), center = Offset(x, yTarget))
            drawCircle(color = Color.White, radius = 3.dp.toPx(), center = Offset(x, yTarget))

            drawCircle(color = Color(0xFF2E7D32), radius = 7.dp.toPx(), center = Offset(x, yPortfolio))
            drawCircle(color = Color.White, radius = 3.5.dp.toPx(), center = Offset(x, yPortfolio))
        }
    }
}

@Composable
private fun FireMetricCard(
    title: String,
    value: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.clickable { onClick() }
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.labelSmall, color = color)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Default.Info, contentDescription = "Info", modifier = Modifier.size(12.dp), tint = color.copy(alpha = 0.8f))
            }
            Spacer(Modifier.height(2.dp))
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = color)
        }
    }
}

@Composable
fun ExchangeRateCalculatorTab(viewModel: ExpenseViewModel) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("app_settings", Context.MODE_PRIVATE) }
    val exchangeRates by viewModel.getExchangeRates().collectAsState(initial = emptyList())

    val todayStr = remember { java.time.LocalDate.now().toString() }

    LaunchedEffect(Unit) {
        val lastFetchDate = prefs.getString("last_ecb_fetch_date", null)
        if (lastFetchDate != todayStr || exchangeRates.isEmpty()) {
            viewModel.refreshExchangeRates()
            prefs.edit().putString("last_ecb_fetch_date", todayStr).apply()
        }
    }

    var foreignCurrency by remember { mutableStateOf("USD") }
    var foreignAmountInput by remember { mutableStateOf("100") }
    var localCurrency by remember { mutableStateOf(if (viewModel.baseCurrency.isNotBlank()) viewModel.baseCurrency else "INR") }

    val availableCurrencies = remember(exchangeRates) {
        val fromDb = exchangeRates.map { it.currencyCode }
        val defaults = listOf("USD", "EUR", "INR", "GBP", "JPY", "AUD", "CAD", "CHF", "CNY", "NZD", "SGD", "AED", "BRL", "ZAR")
        (fromDb + defaults + java.util.Currency.getAvailableCurrencies().map { it.currencyCode })
            .distinct()
            .sorted()
    }

    val foreignAmount = foreignAmountInput.toDoubleOrNull() ?: 0.0

    val foreignRateObj = exchangeRates.find { it.currencyCode == foreignCurrency }
    val localRateObj = exchangeRates.find { it.currencyCode == localCurrency }

    val baseCurr = viewModel.baseCurrency
    val foreignRateToBase = when {
        foreignCurrency == baseCurr -> 1.0
        foreignRateObj != null -> foreignRateObj.rateToBase
        else -> 1.0
    }
    val localRateToBase = when {
        localCurrency == baseCurr -> 1.0
        localRateObj != null -> localRateObj.rateToBase
        else -> 1.0
    }

    val effectiveRate = if (localRateToBase != 0.0) (foreignRateToBase / localRateToBase) else 0.0
    val computedLocalAmount = foreignAmount * effectiveRate

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.SwapHoriz,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            "ECB Exchange Rate Calculator",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Rates provided by European Central Bank (ECB)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                Text("Foreign Currency", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                CurrencyDropdownSelector(
                    selectedCurrency = foreignCurrency,
                    currencies = availableCurrencies,
                    onCurrencySelected = { foreignCurrency = it },
                    label = "Select Foreign Currency"
                )

                Spacer(Modifier.height(12.dp))

                Text("Amount of Foreign Currency", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = foreignAmountInput,
                    onValueChange = { foreignAmountInput = it },
                    placeholder = { Text("0.00") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                Spacer(Modifier.height(12.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    IconButton(
                        onClick = {
                            val temp = foreignCurrency
                            foreignCurrency = localCurrency
                            localCurrency = temp
                        }
                    ) {
                        Icon(
                            Icons.Default.SwapVert,
                            contentDescription = "Swap Currencies",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Text("Local Currency", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                CurrencyDropdownSelector(
                    selectedCurrency = localCurrency,
                    currencies = availableCurrencies,
                    onCurrencySelected = { localCurrency = it },
                    label = "Select Local Currency"
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Computed Local Value",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = String.format("%.2f %s", computedLocalAmount, localCurrency),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = String.format("1 %s = %.4f %s", foreignCurrency, effectiveRate, localCurrency),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (viewModel.isRefreshingRates) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Fetching ECB rates...", style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    val lastDate = prefs.getString("last_ecb_fetch_date", null)
                    Text(
                        if (lastDate != null) "Last fetched: $lastDate" else "Rates up to date",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            OutlinedButton(
                onClick = {
                    viewModel.refreshExchangeRates()
                    prefs.edit().putString("last_ecb_fetch_date", todayStr).apply()
                },
                enabled = !viewModel.isRefreshingRates
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Refresh Rates")
            }
        }
    }
}

@Composable
fun CurrencyDropdownSelector(
    selectedCurrency: String,
    currencies: List<String>,
    onCurrencySelected: (String) -> Unit,
    label: String
) {
    var showDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable { showDialog = true }
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = selectedCurrency,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Icon(
                Icons.Default.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showDialog) {
        var searchQuery by remember { mutableStateOf("") }
        val filtered = remember(searchQuery, currencies) {
            if (searchQuery.isBlank()) currencies
            else currencies.filter { it.contains(searchQuery, ignoreCase = true) }
        }

        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = {
                Column {
                    Text(label)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search currency (e.g. USD)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, null) }
                    )
                }
            },
            text = {
                Box(Modifier.height(300.dp)) {
                    LazyColumn {
                        items(filtered) { code ->
                            ListItem(
                                headlineContent = { Text(code, fontWeight = FontWeight.SemiBold) },
                                modifier = Modifier.clickable {
                                    onCurrencySelected(code)
                                    showDialog = false
                                }
                            )
                            Divider()
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) { Text("Cancel") }
            }
        )
    }
}

