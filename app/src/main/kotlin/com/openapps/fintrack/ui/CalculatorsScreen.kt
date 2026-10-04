/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openapps.fintrack.R
import com.openapps.fintrack.data.AmortizationRow
import com.openapps.fintrack.data.LoanCalculator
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Financial Calculators", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { onNavigate?.invoke("home") }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 16.dp,
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(stringResource(R.string.calc_tab_loan_emi)) },
                    icon = { Icon(Icons.Default.CreditCard, null) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text(stringResource(R.string.calc_tab_sip)) },
                    icon = { Icon(Icons.Default.TrendingUp, null) }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text(stringResource(R.string.calc_tab_step_up_sip)) },
                    icon = { Icon(Icons.Default.ShowChart, null) }
                )
                Tab(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    text = { Text(stringResource(R.string.calc_tab_npv)) },
                    icon = { Icon(Icons.Default.Analytics, null) }
                )
                Tab(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    text = { Text(stringResource(R.string.calc_tab_fv)) },
                    icon = { Icon(Icons.Default.AccountBalance, null) }
                )
                Tab(
                    selected = selectedTab == 5,
                    onClick = { selectedTab = 5 },
                    text = { Text(stringResource(R.string.calc_tab_irr)) },
                    icon = { Icon(Icons.Default.Percent, null) }
                )
                Tab(
                    selected = selectedTab == 6,
                    onClick = { selectedTab = 6 },
                    text = { Text(stringResource(R.string.calc_tab_xirr)) },
                    icon = { Icon(Icons.Default.Timeline, null) }
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f)
            ) {
                when (selectedTab) {
                    0 -> LoanCalculatorTab(viewModel = viewModel, onSeeSchedule = { calcSchedule = it })
                    1 -> SipCalculatorTab(viewModel = viewModel)
                    2 -> StepUpSipCalculatorTab(viewModel = viewModel)
                    3 -> NpvCalculatorTab(viewModel = viewModel)
                    4 -> FvCalculatorTab(viewModel = viewModel)
                    5 -> IrrCalculatorTab(viewModel = viewModel)
                    6 -> XirrCalculatorTab(viewModel = viewModel)
                }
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
                val investRatio = (totalInvestment / totalCorpus).toFloat().coerceIn(0f, 1f)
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
        if (Math.abs(y) < 1e-7) break
        if (Math.abs(dy) < 1e-12) break
        val nextR = r - y / dy
        if (Math.abs(nextR - r) < 1e-7) {
            r = nextR
            break
        }
        r = nextR
        iter++
    }

    val periodicIrrPercent = r * 100.0
    val annualizedIrrPercent = (Math.pow(1.0 + r, intervalFrequency.toDouble()) - 1.0) * 100.0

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
        if (Math.abs(y) < 1e-7) break
        if (Math.abs(dy) < 1e-12) break
        val nextR = r - y / dy
        if (Math.abs(nextR - r) < 1e-7) {
            r = nextR
            break
        }
        r = nextR
        iter++
    }

    val periodXirrPercent = r * 100.0
    val annualizedXirrPercent = (Math.pow(1.0 + r, 12.0) - 1.0) * 100.0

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
