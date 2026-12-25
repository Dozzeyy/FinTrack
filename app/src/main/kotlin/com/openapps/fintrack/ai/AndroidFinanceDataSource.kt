/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai

import android.content.Context
import android.database.Cursor
import androidx.sqlite.db.SimpleSQLiteQuery
import com.openapps.fintrack.ai.chat.AssistantMemory
import com.openapps.fintrack.ai.chat.MemorySql
import com.openapps.fintrack.ai.tools.AccountBalanceInfo
import com.openapps.fintrack.ai.tools.BudgetInfo
import com.openapps.fintrack.ai.tools.CardInfo
import com.openapps.fintrack.ai.tools.DueInfo
import com.openapps.fintrack.ai.tools.FdInfo
import com.openapps.fintrack.ai.tools.FinanceCatalog
import com.openapps.fintrack.ai.tools.FinanceDataSource
import com.openapps.fintrack.ai.tools.GroupBalanceInfo
import com.openapps.fintrack.ai.tools.LoanInfo
import com.openapps.fintrack.ai.tools.NamedEntity
import com.openapps.fintrack.ai.tools.RecurringInfo
import com.openapps.fintrack.data.AppDatabase
import com.openapps.fintrack.data.DbProfileManager
import com.openapps.fintrack.domain.repository.FinanceRepository
import com.openapps.fintrack.domain.usecase.DetectRecurringTransactionsUseCase
import com.openapps.fintrack.domain.usecase.GetBudgetPerformanceUseCase
import com.openapps.fintrack.domain.usecase.GetCcCycleInfoUseCase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidFinanceDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: FinanceRepository,
    private val budgetPerformance: GetBudgetPerformanceUseCase,
    private val ccCycleInfo: GetCcCycleInfoUseCase,
    private val detectRecurring: DetectRecurringTransactionsUseCase
) : FinanceDataSource, MemorySql {

    @Volatile
    var accessAllowed: Boolean = true

    class SessionLockedException : IllegalStateException("The database is locked")

    private val db: AppDatabase
        get() {
            if (!accessAllowed) throw SessionLockedException()
            if (DbProfileManager.isLockedAtRest(context, DbProfileManager.getActiveProfile())) throw SessionLockedException()
            return AppDatabase.getDatabase(context, CoroutineScope(SupervisorJob() + Dispatchers.IO))
        }

    override suspend fun query(sql: String, args: List<Any>): List<Map<String, Any?>> = withContext(Dispatchers.IO) {
        require(sql.trimStart().startsWith("SELECT", ignoreCase = true)) { "Only SELECT is allowed" }
        db.openHelper.readableDatabase.query(SimpleSQLiteQuery(sql, args.toTypedArray())).use { c ->
            val out = ArrayList<Map<String, Any?>>(c.count.coerceAtLeast(0))
            while (c.moveToNext()) {
                val row = LinkedHashMap<String, Any?>(c.columnCount)
                for (i in 0 until c.columnCount) {
                    row[c.getColumnName(i)] = when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> null
                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                        Cursor.FIELD_TYPE_BLOB -> null
                        else -> c.getString(i)
                    }
                }
                out += row
            }
            out
        }
    }

    private val WRITE_ALLOWED = Regex(
        "^\\s*(CREATE TABLE IF NOT EXISTS|INSERT INTO|UPDATE|DELETE FROM)\\s+(${AssistantMemory.TABLES.joinToString("|")})\\b",
        RegexOption.IGNORE_CASE
    )

    override suspend fun execute(sql: String, args: List<Any>) = withContext(Dispatchers.IO) {
        require(WRITE_ALLOWED.containsMatchIn(sql)) { "The assistant may only write its own tables" }
        val tableRefs = Regex("\\b(FROM|INTO|UPDATE|JOIN|TABLE IF NOT EXISTS)\\s+(\\w+)", RegexOption.IGNORE_CASE)
            .findAll(sql).map { it.groupValues[2] }.toSet()
        require(tableRefs.all { it in AssistantMemory.TABLES }) { "The assistant may only write its own tables" }
        db.openHelper.writableDatabase.execSQL(sql, args.toTypedArray())
    }

    suspend fun catalog(): FinanceCatalog {
        fun List<Map<String, Any?>>.entities() = mapNotNull { r ->
            val id = (r["id"] as? Long)?.toInt() ?: return@mapNotNull null
            val name = r["name"] as? String ?: return@mapNotNull null
            NamedEntity(id, name, r["kind"] as? String)
        }
        val categories = query("SELECT id, name, LOWER(type) AS kind FROM categories WHERE isEnabled = 1 AND COALESCE(isDeleted, 0) = 0 ORDER BY name", emptyList()).entities()
        val accounts = query("SELECT id, name, type AS kind FROM accounts WHERE isEnabled = 1 AND COALESCE(isDeleted, 0) = 0 AND name != 'Suspense' ORDER BY name", emptyList()).entities()
        val tags = query("SELECT id, name FROM tags WHERE isEnabled = 1 AND COALESCE(isDeleted, 0) = 0 ORDER BY name", emptyList()).entities()
        val parties = query("SELECT id, name FROM parties WHERE isEnabled = 1 AND COALESCE(isDeleted, 0) = 0 ORDER BY name", emptyList()).entities()
        val merchants = query(
            "SELECT MAX(TRIM(merchantName)) AS m, COUNT(*) AS n FROM transaction_headers " +
                "WHERE merchantName IS NOT NULL AND TRIM(merchantName) != '' AND COALESCE(isDeleted, 0) = 0 " +
                "GROUP BY LOWER(TRIM(merchantName)) ORDER BY n DESC LIMIT 40", emptyList()
        ).mapNotNull { it["m"] as? String }
        val notebooks = query("SELECT name AS m FROM notebooks WHERE COALESCE(isDeleted, 0) = 0 ORDER BY name", emptyList()).mapNotNull { it["m"] as? String }
        val trips = query("SELECT name AS m FROM travel_plans ORDER BY startDate DESC LIMIT 30", emptyList()).mapNotNull { it["m"] as? String }
        val vehicles = query("SELECT name AS m FROM vehicles WHERE COALESCE(isDeleted, 0) = 0 ORDER BY name", emptyList()).mapNotNull { it["m"] as? String }
        val currency = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE).getString("base_currency", "INR") ?: "INR"
        val (facts, examples) = try { AssistantMemory(this).forPrompt() } catch (_: Exception) { emptyList<String>() to emptyList() }
        return FinanceCatalog(LocalDate.now(), currency, categories, accounts, tags, parties, merchants, notebooks, trips, vehicles, facts, examples)
    }

    private fun checkAccess() {
        if (!accessAllowed) throw SessionLockedException()
        if (DbProfileManager.isLockedAtRest(context, DbProfileManager.getActiveProfile())) throw SessionLockedException()
    }

    override suspend fun accountBalances(asOf: LocalDate): List<AccountBalanceInfo> {
        checkAccess()
        val minorNames = repository.getAllMinorHeads().first().associate { it.id to it.name }
        val accounts = repository.getAllAccounts().first().associateBy { it.id }
        return repository.getAccountBalances(asOf.toString()).first().map { b ->
            AccountBalanceInfo(
                id = b.id,
                name = b.name,
                type = b.type,
                group = b.minorHeadId?.let { minorNames[it] },
                balanceMinor = b.balance,
                creditLimitMinor = b.creditLimit ?: accounts[b.id]?.creditLimitMinorUnits
            )
        }
    }

    override suspend fun groupBalances(asOf: LocalDate): List<GroupBalanceInfo> {
        checkAccess()
        val d = asOf.toString()
        return repository.getMajorHeadBalances(d).first().map { GroupBalanceInfo(it.name, true, it.balance) } +
            repository.getMinorHeadBalances(d).first().map { GroupBalanceInfo(it.name, false, it.balance) }
    }

    override suspend fun budgets(today: LocalDate): List<BudgetInfo> {
        checkAccess()
        return budgetPerformance(today.toString()).first().map {
            BudgetInfo(it.categoryName, it.duration, it.budgetAmount, it.actualAmount, it.projectedAmount,
                it.startDate, it.endDate, it.higherIsBetter, it.rolloverAmount)
        }
    }

    override suspend fun loans(includeClosed: Boolean): List<LoanInfo> {
        checkAccess()
        val list = if (includeClosed) repository.getAllLoans().first() else repository.getAllActiveLoans().first()
        val zone = ZoneId.systemDefault()
        return list.filter { !it.isDeleted && (includeClosed || !it.isClosed) }.map { l ->
            LoanInfo(
                name = l.name,
                isLending = l.loanType.equals("LENDING", ignoreCase = true),
                outstanding = l.outstandingBalanceMinorUnits?.let { it / 100.0 } ?: l.outstandingBalance,
                installment = l.installmentAmountMinorUnits?.let { it / 100.0 } ?: l.installmentAmount,
                ratePct = l.interestRateAnnual,
                nextDue = l.nextDueDate.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() },
                periodsLeft = (l.periodsTotal - l.periodsPassed).coerceAtLeast(0),
                closed = l.isClosed
            )
        }
    }

    override suspend fun creditCards(): List<CardInfo> {
        checkAccess()
        val limits = repository.getAllAccounts().first().associate { it.id to it.creditLimitMinorUnits }
        return ccCycleInfo().first().map {
            CardInfo(it.accountName, it.unbilledAmount, it.cycleStartDate, it.cycleEndDate, it.dueDate, limits[it.accountId])
        }
    }

    override suspend fun partyDues(asOf: LocalDate): List<DueInfo> {
        checkAccess()
        return repository.getPartyBalances(asOf.toString()).first().map { DueInfo(it.name, it.balance) }
    }

    override suspend fun fixedDeposits(): List<FdInfo> {
        checkAccess()
        return repository.getFixedDeposits().first().map {
            FdInfo(it.accountName, it.fdLast4, it.outstandingAmount, it.maturityDate?.let { d -> runCatching { LocalDate.parse(d.take(10)) }.getOrNull() })
        }
    }

    override suspend fun recurring(): List<RecurringInfo> {
        checkAccess()
        val amt = "COALESCE(l.amountBaseMinorUnits, l.amountMinorUnits, CAST(ROUND(COALESCE(l.amountBase, l.amount, 0.0) * 100) AS INTEGER))"
        val known = query(
            "SELECT s.name AS name, s.frequency AS freq, s.frequencyUnit AS unit, " +
                "(SELECT SUBSTR(MAX(h.date), 1, 10) FROM transaction_headers h WHERE h.subName = s.name AND COALESCE(h.isDeleted, 0) = 0) AS last, " +
                "(SELECT SUM($amt) FROM transaction_lines l JOIN transaction_headers h ON h.id = l.headerId " +
                "  WHERE h.id = (SELECT h2.id FROM transaction_headers h2 WHERE h2.subName = s.name AND COALESCE(h2.isDeleted, 0) = 0 ORDER BY h2.date DESC, h2.time DESC LIMIT 1)) AS amt " +
                "FROM subscriptions_master s WHERE s.isEnabled = 1 AND COALESCE(s.isDeleted, 0) = 0 ORDER BY s.name",
            emptyList()
        ).map { r ->
            val n = (r["freq"] as? Long)?.toInt() ?: 1
            val unit = (r["unit"] as? String ?: "MONTHS").lowercase().removeSuffix("s")
            RecurringInfo(
                name = r["name"] as? String ?: "?",
                amount = (r["amt"] as? Long)?.let { it / 100.0 },
                frequency = if (n == 1) "every $unit" else "every $n ${unit}s",
                lastDate = r["last"] as? String,
                detected = false
            )
        }
        val scheduled = try {
            val store = repository.recurring
            val payloads = store.payloads()
            val occ = store.occurrences().groupBy { it.recurringId }
            store.entries().filter { !it.stopped }.map { e ->
                val unit = e.unit.name.lowercase().removeSuffix("s")
                RecurringInfo(
                    name = e.name,
                    amount = payloads[e.templateId]?.baseTotal,
                    frequency = if (e.frequency == 1) "every $unit" else "every ${e.frequency} ${unit}s",
                    lastDate = occ[e.id]?.filter { it.status == com.openapps.fintrack.domain.recurring.OccurrenceStatus.RECORDED }?.maxOfOrNull { it.dueDate }?.toString(),
                    detected = false
                )
            }
        } catch (_: Exception) { emptyList() }
        val detected = try {
            detectRecurring().first().map {
                RecurringInfo(it.merchantName, it.amount, if (it.frequencyMonths == 1) "monthly" else "every ${it.frequencyMonths} months", it.lastDate, true)
            }
        } catch (_: Exception) { emptyList() }
        return known + scheduled + detected
    }
}
