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

package com.openapps.fintrack.data

import java.time.LocalDate
import kotlin.math.pow

data class FireSimulationInputs(
    val currentAge: Int = 30,
    val targetRetirementAge: Int = 50,
    val investedAssets: Double = 50000.0,
    val annualExpenses: Double = 30000.0,
    val monthlySavings: Double = 1500.0,
    val expectedReturnPct: Double = 10.0,
    val expectedInflationPct: Double = 6.0,
    val safeWithdrawalRatePct: Double = 4.0
)

data class FireYearProjection(
    val age: Int,
    val year: Int,
    val portfolioValue: Double,
    val fireTarget: Double,
    val coastFireTarget: Double,
    val annualContribution: Double
)

data class FireSimulationResult(
    val standardFireTarget: Double,
    val leanFireTarget: Double,
    val fatFireTarget: Double,
    val coastFireTargetToday: Double,
    val isCoastFireReachedToday: Boolean,
    val projectedFireAge: Int?,
    val projectedFireYear: Int?,
    val isFireReachedInProjection: Boolean,
    val yearlyProjections: List<FireYearProjection>
)

object FireSimulatorEngine {

    fun calculateFire(inputs: FireSimulationInputs): FireSimulationResult {
        val swrRatio = (inputs.safeWithdrawalRatePct / 100.0).coerceAtLeast(0.01)
        val nominalReturn = (inputs.expectedReturnPct / 100.0).coerceAtLeast(0.0)
        val inflationRate = (inputs.expectedInflationPct / 100.0).coerceAtLeast(0.0)

        val realReturn = if (1.0 + inflationRate > 0) ((1.0 + nominalReturn) / (1.0 + inflationRate)) - 1.0 else nominalReturn - inflationRate

        val currentYear = LocalDate.now().year
        val standardFireTarget = inputs.annualExpenses / swrRatio
        val leanFireTarget = (inputs.annualExpenses * 0.80) / swrRatio
        val fatFireTarget = (inputs.annualExpenses * 1.25) / swrRatio

        val yearsToRetirement = (inputs.targetRetirementAge - inputs.currentAge).coerceAtLeast(1)
        val coastFireTargetToday = standardFireTarget / ((1.0 + realReturn).pow(yearsToRetirement))
        val isCoastFireReachedToday = inputs.investedAssets >= coastFireTargetToday

        val yearlyProjections = mutableListOf<FireYearProjection>()
        var currentPortfolio = inputs.investedAssets
        var currentAnnualContribution = inputs.monthlySavings * 12.0
        var currentAnnualExpense = inputs.annualExpenses

        var projectedFireAge: Int? = null
        var projectedFireYear: Int? = null

        val projectionYears = 40

        for (i in 0..projectionYears) {
            val age = inputs.currentAge + i
            val year = currentYear + i
            val currentFireTarget = currentAnnualExpense / swrRatio
            val remainingYearsToRetire = (inputs.targetRetirementAge - age).coerceAtLeast(0)
            val currentCoastTarget = if (remainingYearsToRetire > 0) currentFireTarget / ((1.0 + realReturn).pow(remainingYearsToRetire)) else currentFireTarget

            yearlyProjections.add(
                FireYearProjection(
                    age = age,
                    year = year,
                    portfolioValue = currentPortfolio,
                    fireTarget = currentFireTarget,
                    coastFireTarget = currentCoastTarget,
                    annualContribution = currentAnnualContribution
                )
            )

            if (projectedFireAge == null && currentPortfolio >= currentFireTarget) {
                projectedFireAge = age
                projectedFireYear = year
            }

            val growthFromInterest = currentPortfolio * nominalReturn
            currentPortfolio = currentPortfolio + growthFromInterest + currentAnnualContribution
            
            currentAnnualContribution *= (1.0 + inflationRate)
            currentAnnualExpense *= (1.0 + inflationRate)
        }

        return FireSimulationResult(
            standardFireTarget = standardFireTarget,
            leanFireTarget = leanFireTarget,
            fatFireTarget = fatFireTarget,
            coastFireTargetToday = coastFireTargetToday,
            isCoastFireReachedToday = isCoastFireReachedToday,
            projectedFireAge = projectedFireAge,
            projectedFireYear = projectedFireYear,
            isFireReachedInProjection = projectedFireAge != null,
            yearlyProjections = yearlyProjections
        )
    }
}
