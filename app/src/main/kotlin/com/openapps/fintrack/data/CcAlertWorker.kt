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

package com.openapps.fintrack.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.openapps.fintrack.data.TransactionLegacy
import com.openapps.fintrack.domain.repository.FinanceRepository
import com.openapps.fintrack.domain.model.calculateCcCycle
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

@HiltWorker
class CcAlertWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: FinanceRepository
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!AppDatabase.isRealDatabaseAvailable(applicationContext)) return Result.success()
        com.openapps.fintrack.domain.usecase.LegacyTransactionWriter.repairHiddenRows(repository, baseCur())
        val prefs = applicationContext.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        val today = LocalDate.now(ZoneId.of("UTC"))

        if (prefs.getBoolean("cc_alert_enabled", false)) {
            processAlerts(repository, today)
            processRecurringAlerts(today)
        }

        processLoanAutoRecords(repository, today)

        processSubscriptionAutoRecords(repository, today)

        try {
            val base = runCatching { com.openapps.fintrack.data.EncryptedPrefsHelper.getString("base_currency", null) }.getOrNull() ?: "INR"
            val n = com.openapps.fintrack.domain.usecase.RecordRecurringUseCase(repository).autoRecordAll(LocalDate.now(), base)
            if (n > 0) Log.d("CcAlertWorker", "Auto-recorded $n recurring entries")
        } catch (e: Exception) {
            Log.w("CcAlertWorker", "Recurring auto-record skipped", e)
        }

        return Result.success()
    }

    private suspend fun processSubscriptionAutoRecords(repository: FinanceRepository, today: LocalDate) {
        val masterSubs = repository.getAllSubscriptionsMaster().first().filter { it.isEnabled }
        val statuses = repository.getAllSubscriptionStatuses().first()
        val allTxns = repository.getAllTransactionsWithDetails().first()
        
        for (sub in masterSubs) {
            val status = statuses.find { it.subName == sub.name }
            val isStopped = status?.isStopped ?: false
            val isAutoRecordEnabled = status?.isAutoRecordEnabled ?: true
            
            if (isStopped || !isAutoRecordEnabled) continue
            
            val subTxns = allTxns.filter { it.transaction.subName == sub.name }
            if (subTxns.isEmpty()) continue
            
            val lastTxn = subTxns.maxBy { it.subscriptionAnchor }
            val lastDate = try { LocalDate.parse(lastTxn.subscriptionAnchor) } catch (e: Exception) { today }
            val freq = sub.frequency.toLong().coerceAtLeast(1)
            val unit = (sub.frequencyUnit ?: lastTxn.transaction.subFrequencyUnit)?.uppercase()
            fun step(d: LocalDate): LocalDate? = when (unit) {
                "DAYS", "DAY" -> d.plusDays(freq)
                "WEEKS", "WEEK" -> d.plusWeeks(freq)
                "YEARS", "YEAR" -> d.plusYears(freq)
                "WHEN_NEEDED" -> null
                else -> d.plusMonths(freq)
            }

            var nextDue = step(lastDate) ?: continue
            var guard = 0

            while (!nextDue.isAfter(today) && guard++ < 400) {
                val dateStr = nextDue.format(DateTimeFormatter.ISO_DATE)
                val originalNote = lastTxn.transaction.note ?: sub.name
                val autoNote = if (originalNote.startsWith("[Auto-Recorded]")) originalNote else "[Auto-Recorded] $originalNote"

                com.openapps.fintrack.domain.usecase.LegacyTransactionWriter.write(
                    repository, baseCur(),
                    lastTxn.transaction.copy(
                        id = 0,
                        date = dateStr,
                        time = lastTxn.transaction.time,
                        transactionNumber = null,
                        note = autoNote,
                        subName = sub.name,
                        editedAt = System.currentTimeMillis()
                    )
                )
                Log.d("CcAlertWorker", "Auto-recorded subscription: ${sub.name} for date $dateStr")

                nextDue = step(nextDue) ?: break
            }
        }
    }

    private suspend fun processAlerts(repository: FinanceRepository, today: LocalDate) {
        val accounts = repository.getEnabledAccounts().first()
        val minorHeads = repository.getAllMinorHeads().first()

        accounts.filter { it.minorHeadId != null }.forEach { acc ->
            val minor = minorHeads.find { it.id == acc.minorHeadId }
            if (minor?.majorHeadId == 8) { 
                val daysPost = acc.paymentDueDate?.toIntOrNull() ?: return@forEach
                val endDay = acc.billingCycleEnd?.toIntOrNull()
                val startDay = acc.billingCycleStart?.toIntOrNull()
                
                val cycleInfo = calculateCcCycle(today, startDay, endDay, daysPost)
                val dueDate = cycleInfo.nextDueDate

                if (ChronoUnit.DAYS.between(today, dueDate) == 2L) {
                    val amount = calculateCcPayable(repository, acc, startDay ?: 1, endDay ?: (if ((startDay ?: 1) == 1) 31 else (startDay ?: 1) - 1), dueDate, daysPost)
                    if (amount != 0.0) {
                        sendNotification(acc.name, amount, dueDate)
                    }
                }
            }
        }

        val allTransactions = repository.getAllTransactionsWithDetails().first()
        val statuses = repository.getAllSubscriptionStatuses().first()

        allTransactions.filter { it.transaction.subName != null }
            .groupBy { it.transaction.subName!! }
            .entries.forEach { entry ->
                val name = entry.key
                val txns = entry.value
                
                val status = statuses.find { it.subName == name }
                if (status?.isStopped == true || status?.isDeleted == true) return@forEach

                val lastTxn = txns.maxBy { it.subscriptionAnchor }
                val freq = lastTxn.transaction.subFrequency ?: 1
                val unit = lastTxn.transaction.subFrequencyUnit
                val lastDate = try { LocalDate.parse(lastTxn.subscriptionAnchor) } catch (e: Exception) { today }
                val nextDue = when (unit?.uppercase()) {
                    "DAYS", "DAY" -> lastDate.plusDays(freq.toLong())
                    "WEEKS", "WEEK" -> lastDate.plusWeeks(freq.toLong())
                    "YEARS", "YEAR" -> lastDate.plusYears(freq.toLong())
                    "WHEN_NEEDED" -> null
                    else -> lastDate.plusMonths(freq.toLong())
                } ?: return@forEach

                if (ChronoUnit.DAYS.between(today, nextDue) == 2L) {
                    val isTransfer = lastTxn.transaction.categoryId == null && lastTxn.transaction.toAccountId != null
                    sendSubNotification(name, lastTxn.transaction.amount, nextDue, isTransfer)
                }
            }
    }

    private suspend fun processRecurringAlerts(today: LocalDate) {
        try {
            val store = repository.recurring
            val payloads = store.payloads()
            val handledBy = store.occurrences().groupBy { it.recurringId }.mapValues { e -> e.value.map { it.dueDate }.toSet() }
            val local = LocalDate.now()
            store.entries().filter { !it.stopped }.forEach { e ->
                val p = payloads[e.templateId] ?: return@forEach
                val next = com.openapps.fintrack.domain.recurring.RecurringSchedule.nextDue(e, handledBy[e.id] ?: emptySet(), local) ?: return@forEach
                if (ChronoUnit.DAYS.between(local, next) == 2L) sendRecurringNotification(e.id, e.name, p.baseTotal, next, p.type, e.autoRecord)
            }
        } catch (ex: Exception) {
            Log.w("CcAlertWorker", "Recurring alerts skipped", ex)
        }
    }

    private fun sendRecurringNotification(id: Long, name: String, amount: Double, dueDate: LocalDate, type: String, auto: Boolean) {
        val channelId = "cc_alerts"
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "Due Date Alerts", NotificationManager.IMPORTANCE_HIGH))
        }
        val title = applicationContext.getString(com.openapps.fintrack.R.string.rec_notify_title)
        val text = applicationContext.getString(
            if (auto) com.openapps.fintrack.R.string.rec_notify_auto else com.openapps.fintrack.R.string.rec_notify_manual,
            name, String.format("%.2f", amount), dueDate.toString()
        )
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(channelId, title))
            .build()
        manager.notify(("REC_$id").hashCode(), notification)
    }

    private suspend fun processLoanAutoRecords(repository: FinanceRepository, today: LocalDate) {
        val loans = repository.getAllActiveLoans().first()
        val allCategories = repository.getAllCategories().first()
        val intExpCat = allCategories.find { it.name.equals("Interest expense - Loans", ignoreCase = true) }
        val intIncCat = allCategories.find { it.name.equals("Interest Income - Loans", ignoreCase = true) }
        val intMiscCat = allCategories.find { it.name.equals("Interest Exp Misc", ignoreCase = true) }
        
        val suspenseAcc = repository.getSuspenseAccountInternal() ?: run {
            val othersMajorId = repository.getAllMajorHeads().first().find { it.name.equals("Others", true) }?.id
            val defaultMinorId = othersMajorId?.let { repository.getMinorHeadsByMajor(it).first().find { it.name.equals("Default", true) }?.id }
            repository.upsertAccount(Account(name = "Suspense", type = "asset", openingBalance = 0.0, minorHeadId = defaultMinorId, isEnabled = true))
            repository.getSuspenseAccountInternal()
        }

        loans.filter { it.isAutoRecordEnabled }.forEach { loan ->
            var nextDue = Instant.ofEpochMilli(loan.nextDueDate).atZone(ZoneId.of("UTC")).toLocalDate()
            val effectiveSourceId = loan.sourceAccountId ?: suspenseAcc?.id ?: return@forEach

            while (!nextDue.isAfter(today) && !loan.isClosed) {

                recordRepayment(repository, loan, nextDue, intExpCat, intIncCat, intMiscCat, effectiveSourceId)
                
                val updatedLoan = repository.getLoanById(loan.id) ?: break
                if (updatedLoan.isClosed) break
                nextDue = Instant.ofEpochMilli(updatedLoan.nextDueDate).atZone(ZoneId.of("UTC")).toLocalDate()
            }
        }
    }

    private fun sendLoanClosureNotification(loan: Loan) {
        val channelId = "cc_alerts"
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "Due Date Alerts", NotificationManager.IMPORTANCE_HIGH))
        }

        val message = "Loan '${loan.name}' has reached approximately zero balance. Auto-record disabled."
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Loan Fully Repaid")
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(channelId, "Loan Fully Repaid"))
            .build()

        manager.notify(("LOAN_CLOSE_" + loan.id).hashCode(), notification)
    }

    private suspend fun recordRepayment(
        repository: FinanceRepository, 
        loan: Loan, 
        dueDate: LocalDate, 
        intExpCat: Category?, 
        intIncCat: Category?, 
        intMiscCat: Category?,
        sourceId: Int
    ) {
        val dateStr = dueDate.format(DateTimeFormatter.ISO_DATE)
        val timeStr = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))

        val split = LoanCalculator.calculatePaymentSplit(
            loan.outstandingBalance,
            loan.interestRateAnnual / getMultiplier(loan.frequency),
            loan.installmentAmount,
            gapInterest = loan.gapInterest,
            isFirstPayment = loan.periodsPassed == 0
        )

        val actualTotal = if (loan.isActualEmiDifferent) loan.actualRepaymentAmount else loan.installmentAmount
        val diff = actualTotal - loan.installmentAmount

        if (loan.loanType == "BORROWING") {
        
            com.openapps.fintrack.domain.usecase.LegacyTransactionWriter.write(repository, baseCur(), TransactionLegacy(
                date = dateStr,
                time = timeStr,
                accountId = sourceId,
                toAccountId = loan.accountId,
                categoryId = null,
                amount = loan.installmentAmount,
                note = "Loan EMI Repayment: ${loan.name}",
                subName = "LOAN:${loan.id}",
                tags = loan.tags
            ))

            if (intExpCat != null) {
                com.openapps.fintrack.domain.usecase.LegacyTransactionWriter.write(repository, baseCur(), TransactionLegacy(
                    date = dateStr,
                    time = timeStr,
                    accountId = loan.accountId,
                    categoryId = intExpCat.id,
                    amount = split.second,
                    note = "Loan Interest Accrual: ${loan.name}",
                    tags = loan.tags
                ))
            }

            if (diff != 0.0 && intMiscCat != null) {
                com.openapps.fintrack.domain.usecase.LegacyTransactionWriter.write(repository, baseCur(), TransactionLegacy(
                    date = dateStr,
                    time = timeStr,
                    accountId = sourceId,
                    categoryId = intMiscCat.id,
                    amount = diff,
                    note = "Loan Repayment Adjustment: ${loan.name}",
                    tags = loan.tags
                ))
            }
        } else {

            com.openapps.fintrack.domain.usecase.LegacyTransactionWriter.write(repository, baseCur(), TransactionLegacy(
                date = dateStr,
                time = timeStr,
                accountId = loan.accountId,
                toAccountId = sourceId,
                categoryId = null,
                amount = loan.installmentAmount,
                note = "Loan EMI Recovery: ${loan.name}",
                subName = "LOAN:${loan.id}",
                tags = loan.tags
            ))

            if (intIncCat != null) {
                com.openapps.fintrack.domain.usecase.LegacyTransactionWriter.write(repository, baseCur(), TransactionLegacy(
                    date = dateStr,
                    time = timeStr,
                    accountId = loan.accountId,
                    categoryId = intIncCat.id,
                    amount = split.second,
                    note = "Loan Interest Earned: ${loan.name}",
                    tags = loan.tags
                ))
            }

            if (diff != 0.0 && intMiscCat != null) {
                com.openapps.fintrack.domain.usecase.LegacyTransactionWriter.write(repository, baseCur(), TransactionLegacy(
                    date = dateStr,
                    time = timeStr,
                    accountId = sourceId,
                    categoryId = intMiscCat.id,
                    amount = diff,
                    note = "Loan Recovery Adjustment: ${loan.name}",
                    tags = loan.tags
                ))
            }
        }

        val updatedLoan = loan.copy(
            totalInterestPaid = loan.totalInterestPaid + split.second,
            totalPrincipalRepaid = loan.totalPrincipalRepaid + split.first,
            outstandingBalance = (loan.outstandingBalance - split.first).coerceAtLeast(0.0),
            periodsPassed = loan.periodsPassed + 1,
            nextDueDate = LoanCalculator.getNextDate(loan.nextDueDate, loan.frequency),
            isClosed = abs(loan.outstandingBalance - split.first) < 1.0
        )
        repository.upsertLoan(updatedLoan)

        repository.upsertLoanRepayment(LoanRepayment(
            loanId = loan.id,
            amountPaid = actualTotal,
            principalPortion = split.first,
            interestPortion = split.second,
            paymentDate = dueDate.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli(),
            isScheduled = true
        ))
    }

    private fun baseCur(): String =
        runCatching { EncryptedPrefsHelper.getString("base_currency", null) }.getOrNull()
            ?: applicationContext.getSharedPreferences("app_settings", Context.MODE_PRIVATE).getString("base_currency", "INR")
            ?: "INR"

    private fun getMultiplier(frequency: String) = when(frequency) {
        "MONTHLY" -> 12.0
        "QUARTERLY" -> 4.0
        "HALF_YEARLY" -> 2.0
        "YEARLY" -> 1.0
        else -> 12.0
    }

    private suspend fun calculateCcPayable(repository: FinanceRepository, acc: Account, startDay: Int, endDay: Int, dueDate: LocalDate, daysPost: Int): Double {

        var cycleEnd = dueDate.minusDays(daysPost.toLong())
        
        var cycleStart = try {
            var s = cycleEnd.withDayOfMonth(startDay.coerceAtMost(cycleEnd.lengthOfMonth()))
            if (s.isAfter(cycleEnd) || s.isEqual(cycleEnd)) {
                s = s.minusMonths(1)
            }
            s
        } catch (e: Exception) { cycleEnd.minusMonths(1) }

        val startStr = cycleStart.format(DateTimeFormatter.ISO_DATE)
        val endStr = cycleEnd.format(DateTimeFormatter.ISO_DATE)
        
        val txns = repository.getAccountTransactionsByDateRange(acc.id, startStr, endStr).first()
        return txns.sumOf { 
            if (it.transaction.toAccountId == acc.id) it.transaction.amount 
            else -it.transaction.amount 
        }
    }

    private fun sendNotification(name: String, amount: Double, dueDate: LocalDate) {
        val channelId = "cc_alerts"
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "Due Date Alerts", NotificationManager.IMPORTANCE_HIGH))
        }

        val formattedAmount = String.format("%.2f", abs(amount))
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Credit Card Payment Due")
            .setContentText("$name payment of $formattedAmount is due on $dueDate")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(channelId, "Credit Card Payment Due"))
            .build()

        manager.notify(name.hashCode(), notification)
    }

    private fun sendSubNotification(name: String, amount: Double, dueDate: LocalDate, isTransfer: Boolean) {
        val channelId = "cc_alerts"
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "Due Date Alerts", NotificationManager.IMPORTANCE_HIGH))
        }

        val formattedAmount = String.format("%.2f", amount)
        val title = if (isTransfer) "Recurring Transfer Due" else "Subscription Payment Due"
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText("$name of $formattedAmount is due on $dueDate")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(channelId, title))
            .build()

        manager.notify(("SUB_" + name).hashCode(), notification)
    }

    private fun publicVersion(channelId: String, title: String) =
        NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText("Open FinTrack for details")
            .build()
}
