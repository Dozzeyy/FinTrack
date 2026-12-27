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

import android.content.Context
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.LocalDate

@Database(entities = [Account::class, Category::class, Tag::class, Budget::class, TransactionLegacy::class, TemplateLegacy::class, Party::class, MajorHead::class, MinorHead::class, SubscriptionStatus::class, Note::class, ExchangeRate::class, Loan::class, LoanRepayment::class, Subscription::class, Notebook::class, Rule::class, InvoiceClearance::class, TransactionHeader::class, TransactionLine::class, TransactionTag::class, BudgetCategory::class, BudgetAccount::class, TemplateHeader::class, TemplateLine::class, TemplateTag::class, SmsLog::class, SmsTransactionDraft::class, Goal::class, GoalAccountAllocation::class, GoalRule::class, GoalTransaction::class, GoalAllocationHistory::class, FdClearance::class, Vehicle::class, VehicleMaintenanceActivity::class, VehicleMaintenanceTransaction::class, TravelPlanEntity::class, TravelPointEntity::class, TravelChecklistItemEntity::class, TravelExpenseEntity::class], version = com.openapps.fintrack.ui.FINTRACK_DB_SCHEMA_VERSION, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun expenseDao(): ExpenseDao

    fun checkpoint() {
        try {
            val db = this.openHelper.writableDatabase
            try { db.execSQL("PRAGMA cipher_memory_security = ON") } catch (_: Exception) {}
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
            db.query("PRAGMA journal_mode=DELETE").close()
            db.query("PRAGMA journal_mode=WAL").close()
            Log.d("AppDatabase", "Checkpoint Success: WAL fully merged and zeroed")
        } catch (e: Exception) {
            Log.e("AppDatabase", "Checkpoint failed", e)
        }
    }

    fun prepareForBackup() {
        try {
            val db = this.openHelper.writableDatabase
            try { db.execSQL("PRAGMA cipher_memory_security = ON") } catch (_: Exception) {}
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
            db.query("PRAGMA journal_mode=DELETE").close()
            Log.d("AppDatabase", "Prepare For Backup Success: Journal mode set to DELETE")
        } catch (e: Exception) {
            Log.e("AppDatabase", "Prepare for backup failed", e)
        }
    }

    enum class FileState { NO_FILE, ENCRYPTED, CONVERTED, CONVERSION_FAILED, KEY_UNAVAILABLE }

    companion object {
        private const val DB_NAME = "expenses_database"
        
        private val INSTANCES = java.util.concurrent.ConcurrentHashMap<String, AppDatabase>()

        @Volatile var lastEncryptionFailure: String? = null
        
        val databaseMutex = Mutex()

        val keyNeeded = kotlinx.coroutines.flow.MutableStateFlow(false)
        @Volatile private var placeholder: AppDatabase? = null

        fun isPlaceholder(db: AppDatabase): Boolean = db === placeholder

        fun isRealDatabaseAvailable(context: Context): Boolean =
            !isPlaceholder(getDatabase(context, CoroutineScope(Dispatchers.IO)))

        fun retryAfterUnlock() {
            synchronized(this) {
                placeholder?.let { try { it.close() } catch (_: Exception) {} }
                placeholder = null
            }
            keyNeeded.value = false
        }

        private fun placeholderDatabase(context: Context): AppDatabase = synchronized(this) {
            placeholder ?: Room.inMemoryDatabaseBuilder(context.applicationContext, AppDatabase::class.java)
                .fallbackToDestructiveMigration().build().also { placeholder = it }
        }

        fun <T> withDatabaseClosed(profileId: String, block: () -> T): T = synchronized(this) {
            closeDatabase(profileId)
            block()
        }

        val MIGRATION_1_2 = object : Migration(1, 2) { override fun migrate(db: SupportSQLiteDatabase) {} }
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `tags` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL)")
                try { db.execSQL("ALTER TABLE `transactions` ADD COLUMN `tags` TEXT") } catch (e: Exception) {}
            }
        }
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `budgets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `categoryId` INTEGER NOT NULL, `amount` REAL NOT NULL, `duration` TEXT NOT NULL, `note` TEXT)")
            }
        }
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `transactions` ADD COLUMN `transactionNumber` TEXT") } catch (e: Exception) {}
            }
        }
        
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `budgets_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT, `categoryIds` TEXT NOT NULL, `amount` REAL NOT NULL, `duration` TEXT NOT NULL, `note` TEXT)")
                db.execSQL("INSERT INTO budgets_new (id, categoryIds, amount, duration, note) SELECT id, categoryIds, amount, duration, note FROM budgets")
                db.execSQL("DROP TABLE budgets")
                db.execSQL("ALTER TABLE budgets_new RENAME TO budgets")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `templates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `accountId` INTEGER, `toAccountId` INTEGER, `categoryId` INTEGER, `amount` REAL, `note` TEXT, `tags` TEXT)")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `templates` ADD COLUMN `multiEntries` TEXT") } catch (e: Exception) {}
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `parties` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL)")
                try { db.execSQL("ALTER TABLE `transactions` ADD COLUMN `partyId` INTEGER") } catch (e: Exception) {}
                db.execSQL("INSERT INTO accounts (name, type, openingBalance, isEnabled) VALUES ('On Account', 'asset', 0.0, 1)")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `parties` ADD COLUMN `openingBalance` REAL NOT NULL DEFAULT 0.0") } catch (e: Exception) {}
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `transactions` ADD COLUMN `toPartyId` INTEGER") } catch (e: Exception) {}
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `major_heads` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `minor_heads` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `majorHeadId` INTEGER NOT NULL, `isEnabled` INTEGER NOT NULL)")
                
                db.execSQL("ALTER TABLE `accounts` ADD COLUMN `minorHeadId` INTEGER")
                db.execSQL("ALTER TABLE `accounts` ADD COLUMN `creditLimit` REAL")
                db.execSQL("ALTER TABLE `accounts` ADD COLUMN `billingCycleStart` TEXT")
                db.execSQL("ALTER TABLE `accounts` ADD COLUMN `billingCycleEnd` TEXT")
                db.execSQL("ALTER TABLE `accounts` ADD COLUMN `paymentDueDate` TEXT")

                val majorHeads = listOf("Investments", "Bank Accounts", "Digital Wallets", "Crypto", "Precious metals", "On Account (Loan)", "Cash", "credit cards", "Bank Loan", "Others")
                majorHeads.forEach { db.execSQL("INSERT INTO major_heads (name, isEnabled) VALUES ('$it', 1)") }

                val minorMap = mapOf(
                    1 to listOf("Equity", "mutual funds", "Fixed Deposit", "Recurring Deposit", "Retirement funds"),
                    2 to listOf("Savings account", "Current Account", "Overdraft Account"),
                    3 to listOf("PayPal", "Paytm", "UPI Lite", "Amazon"),
                    4 to listOf("XMR", "BTC", "USDT"),
                    5 to listOf("Gold", "Silver", "Diamond"),
                    6 to listOf("Relative", "Friend", "My Ex", "Business party"),
                    7 to listOf("Default"),
                    8 to listOf("US Bank", "Wells Fargo", "JP Morgan", "HDFC", "ICICI", "Axis", "Kotak"),
                    9 to listOf("Bank Loan"),
                    10 to listOf("Default")
                )
                
                minorMap.forEach { (majorId, minors) ->
                    minors.forEach { db.execSQL("INSERT INTO minor_heads (name, majorHeadId, isEnabled) VALUES ('$it', $majorId, 1)") }
                }
                
                db.execSQL("UPDATE accounts SET minorHeadId = (SELECT id FROM minor_heads WHERE majorHeadId = 2 LIMIT 1) WHERE name = 'Savings Bank'")
                db.execSQL("UPDATE accounts SET minorHeadId = (SELECT id FROM minor_heads WHERE majorHeadId = 7 LIMIT 1) WHERE name = 'Cash'")
                db.execSQL("UPDATE accounts SET minorHeadId = (SELECT id FROM minor_heads WHERE majorHeadId = 1 LIMIT 1) WHERE name = 'Investments'")
                db.execSQL("UPDATE accounts SET minorHeadId = (SELECT id FROM minor_heads WHERE majorHeadId = 8 LIMIT 1) WHERE name = 'Credit Cards'")
                db.execSQL("UPDATE accounts SET minorHeadId = (SELECT id FROM minor_heads WHERE majorHeadId = 6 LIMIT 1) WHERE name = 'On Account'")
                db.execSQL("UPDATE accounts SET minorHeadId = (SELECT id FROM minor_heads WHERE majorHeadId = 10 LIMIT 1) WHERE minorHeadId IS NULL")
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE `transactions` ADD COLUMN `subName` TEXT")
                    db.execSQL("ALTER TABLE `transactions` ADD COLUMN `subFrequency` INTEGER")
                } catch (e: Exception) {}
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `subscription_status` (`subName` TEXT NOT NULL, `isStopped` INTEGER NOT NULL, PRIMARY KEY(`subName`))")
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
            }
        }

        val MIGRATION_14_15_FTD = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `notes` ADD COLUMN `tags` TEXT") } catch (e: Exception) {}
            }
        }

        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `budgets` ADD COLUMN `higherIsBetter` INTEGER NOT NULL DEFAULT 0") } catch (e: Exception) {}
            }
        }

        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `exchange_rates` (`currencyCode` TEXT NOT NULL, `rateToBase` REAL NOT NULL, `baseCurrency` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`currencyCode`))")
                try { db.execSQL("ALTER TABLE `transactions` ADD COLUMN `amountOriginal` REAL") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `transactions` ADD COLUMN `currencyCode` TEXT") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `transactions` ADD COLUMN `amountBase` REAL") } catch (e: Exception) {}
            }
        }

        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `loans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `loanType` TEXT NOT NULL, `principalAmount` REAL NOT NULL, `interestRateAnnual` REAL NOT NULL, `frequency` TEXT NOT NULL, `installmentAmount` REAL NOT NULL, `paymentTiming` TEXT NOT NULL, `startDate` INTEGER NOT NULL, `totalInterestPaid` REAL NOT NULL DEFAULT 0.0, `totalPrincipalRepaid` REAL NOT NULL DEFAULT 0.0, `outstandingBalance` REAL NOT NULL, `nextDueDate` INTEGER NOT NULL, `periodsTotal` INTEGER NOT NULL, `periodsPassed` INTEGER NOT NULL DEFAULT 0, `accountId` INTEGER NOT NULL, `partyId` INTEGER NOT NULL, `notes` TEXT, `isClosed` INTEGER NOT NULL DEFAULT 0)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `loan_repayments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `loanId` INTEGER NOT NULL, `amountPaid` REAL NOT NULL, `principalPortion` REAL NOT NULL, `interestPortion` REAL NOT NULL, `paymentDate` INTEGER NOT NULL, `transactionId` INTEGER, `isScheduled` INTEGER NOT NULL DEFAULT 1)")
            }
        }

        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM categories WHERE id NOT IN (SELECT MIN(id) FROM categories GROUP BY name, type)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_name_type` ON `categories` (`name`, `type`)")
                db.execSQL("DELETE FROM tags WHERE id NOT IN (SELECT MIN(id) FROM tags GROUP BY name)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_name` ON `tags` (`name`)")
            }
        }

        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `loans_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `loanType` TEXT NOT NULL, `principalAmount` REAL NOT NULL, `interestRateAnnual` REAL NOT NULL, `frequency` TEXT NOT NULL, `installmentAmount` REAL NOT NULL, `disbursementDate` INTEGER NOT NULL, `firstRepaymentDate` INTEGER NOT NULL, `totalInterestPaid` REAL NOT NULL DEFAULT 0.0, `totalPrincipalRepaid` REAL NOT NULL DEFAULT 0.0, `outstandingBalance` REAL NOT NULL, `nextDueDate` INTEGER NOT NULL, `periodsTotal` INTEGER NOT NULL, `periodsPassed` INTEGER NOT NULL DEFAULT 0, `accountId` INTEGER NOT NULL, `partyId` INTEGER NOT NULL, `notes` TEXT, `isClosed` INTEGER NOT NULL DEFAULT 0)")
                db.execSQL("INSERT INTO loans_new (id, name, loanType, principalAmount, interestRateAnnual, frequency, installmentAmount, disbursementDate, firstRepaymentDate, totalInterestPaid, totalPrincipalRepaid, outstandingBalance, nextDueDate, periodsTotal, periodsPassed, accountId, partyId, notes, isClosed) SELECT id, name, loanType, principalAmount, interestRateAnnual, frequency, installmentAmount, startDate, startDate, totalInterestPaid, totalPrincipalRepaid, outstandingBalance, nextDueDate, periodsTotal, periodsPassed, accountId, partyId, notes, isClosed FROM loans")
                db.execSQL("DROP TABLE loans")
                db.execSQL("ALTER TABLE loans_new RENAME TO loans")
            }
        }

        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE loans ADD COLUMN gapMethod TEXT NOT NULL DEFAULT 'DAYS'") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE loans ADD COLUMN gapInterest REAL NOT NULL DEFAULT 0.0") } catch (e: Exception) {}
            }
        }

        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE loans ADD COLUMN isActualEmiDifferent INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE loans ADD COLUMN actualRepaymentAmount REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE loans ADD COLUMN isAutoRecordEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE loans ADD COLUMN sourceAccountId INTEGER")
                db.execSQL("ALTER TABLE loans ADD COLUMN tags TEXT")
            }
        }

        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `subscriptions_master` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `frequency` INTEGER NOT NULL, `note` TEXT, `isTransfer` INTEGER NOT NULL, `isEnabled` INTEGER NOT NULL)")
            }
        }

        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `templates` ADD COLUMN `subName` TEXT") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `templates` ADD COLUMN `subFrequency` INTEGER") } catch (e: Exception) {}
            }
        }

        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `transactions` ADD COLUMN `editedAt` INTEGER") } catch (e: Exception) {}
            }
        }

        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `budgets` ADD COLUMN `accountIds` TEXT") } catch (e: Exception) {}
            }
        }

        val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("INSERT OR IGNORE INTO major_heads (name, isEnabled) VALUES ('Others', 1)")
                db.execSQL("INSERT OR IGNORE INTO minor_heads (name, majorHeadId, isEnabled) SELECT 'Default', id, 1 FROM major_heads WHERE name = 'Others'")
                db.execSQL("UPDATE accounts SET minorHeadId = (SELECT mih.id FROM minor_heads mih JOIN major_heads mah ON mih.majorHeadId = mah.id WHERE mah.name = 'Others' AND mih.name = 'Default' LIMIT 1) WHERE minorHeadId IS NULL AND name != 'Suspense'")
                db.execSQL("INSERT OR IGNORE INTO accounts (name, type, openingBalance, isEnabled, minorHeadId) SELECT 'Others', 'asset', 0.0, 1, mih.id FROM minor_heads mih JOIN major_heads mah ON mih.majorHeadId = mah.id WHERE mah.name = 'Others' AND mih.name = 'Default' LIMIT 1")
            }
        }

        val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `notes` ADD COLUMN `type` TEXT NOT NULL DEFAULT 'text'") } catch (e: Exception) {}
            }
        }

        val MIGRATION_29_30 = object : Migration(29, 30) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `notebooks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                try { db.execSQL("ALTER TABLE `notes` ADD COLUMN `notebookId` INTEGER") } catch (e: Exception) {}
            }
        }

        val MIGRATION_30_31 = object : Migration(30, 31) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `notes` ADD COLUMN `editedAt` INTEGER") } catch (e: Exception) {}
            }
        }

        val MIGRATION_31_32 = object : Migration(31, 32) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `rules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `msgFrom` TEXT, `textContaining` TEXT NOT NULL, `type` TEXT NOT NULL, `categoryId` INTEGER, `accountId` INTEGER, `toAccountId` INTEGER, `partyId` INTEGER, `toPartyId` INTEGER, `note` TEXT, `tags` TEXT, `isEnabled` INTEGER NOT NULL DEFAULT 1)")
            }
        }

        val MIGRATION_32_33 = object : Migration(32, 33) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `accounts` ADD COLUMN `icon` TEXT")
                db.execSQL("ALTER TABLE `categories` ADD COLUMN `icon` TEXT")
                db.execSQL("UPDATE accounts SET icon = '🏦' WHERE name LIKE '%Bank%'")
                db.execSQL("UPDATE accounts SET icon = '💵' WHERE name = 'Cash'")
                db.execSQL("UPDATE accounts SET icon = '📈' WHERE name = 'Investments'")
                db.execSQL("UPDATE accounts SET icon = '💳' WHERE name LIKE '%Card%'")
                db.execSQL("UPDATE categories SET icon = '🍔' WHERE name = 'Food'")
                db.execSQL("UPDATE categories SET icon = '🛒' WHERE name = 'Groceries'")
                db.execSQL("UPDATE categories SET icon = '🚗' WHERE name = 'Travel'")
                db.execSQL("UPDATE categories SET icon = '📱' WHERE name = 'Telephone'")
                db.execSQL("UPDATE categories SET icon = '🎬' WHERE name = 'Entertainment'")
                db.execSQL("UPDATE categories SET icon = '🎓' WHERE name = 'Education'")
                db.execSQL("UPDATE categories SET icon = '👔' WHERE name = 'Clothing'")
                db.execSQL("UPDATE categories SET icon = '🏠' WHERE name = 'Rent'")
                db.execSQL("UPDATE categories SET icon = '💡' WHERE name = 'Utilities'")
                db.execSQL("UPDATE categories SET icon = '💰' WHERE name = 'Salary'")
            }
        }

        val MIGRATION_33_34 = object : Migration(33, 34) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `accounts` ADD COLUMN `isEmergencyFund` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `isNegotiated` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `negotiationAmountOriginal` REAL")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `merchantName` TEXT")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `isDiscretionary` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_34_35 = object : Migration(34, 35) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tags` ADD COLUMN `trackingType` TEXT NOT NULL DEFAULT 'Both'")
                db.execSQL("ALTER TABLE `tags` ADD COLUMN `targetNumber` REAL")
            }
        }

        val MIGRATION_35_36 = object : Migration(35, 36) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE `subscription_status` ADD COLUMN `isAutoRecordEnabled` INTEGER NOT NULL DEFAULT 0")
                } catch (e: Exception) {}
            }
        }

        val MIGRATION_36_37 = object : Migration(36, 37) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_major_heads_name` ON `major_heads` (`name`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `minor_heads_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `majorHeadId` INTEGER NOT NULL, `isEnabled` INTEGER NOT NULL, FOREIGN KEY(`majorHeadId`) REFERENCES `major_heads`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("INSERT INTO `minor_heads_new` (`id`, `name`, `majorHeadId`, `isEnabled`) SELECT `id`, `name`, `majorHeadId`, `isEnabled` FROM `minor_heads`")
                db.execSQL("DROP TABLE `minor_heads`")
                db.execSQL("ALTER TABLE `minor_heads_new` RENAME TO `minor_heads`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_minor_heads_name_majorHeadId` ON `minor_heads` (`name`, `majorHeadId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_accounts_name_minorHeadId` ON `accounts` (`name`, `minorHeadId`)")
            }
        }

        val MIGRATION_37_38 = object : Migration(37, 38) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `invoiceNumber` TEXT")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `dueDays` INTEGER")
                db.execSQL("CREATE TABLE IF NOT EXISTS `invoice_clearances` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `transferTransactionId` INTEGER NOT NULL, `invoiceTransactionId` INTEGER NOT NULL, `amountCleared` REAL NOT NULL, FOREIGN KEY(`transferTransactionId`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`invoiceTransactionId`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            }
        }

        val MIGRATION_38_39 = object : Migration(38, 39) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `accounts` ADD COLUMN `defaultDueDays` INTEGER")
            }
        }

        val MIGRATION_39_40 = object : Migration(39, 40) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `notes` ADD COLUMN `isPinned` INTEGER NOT NULL DEFAULT 0") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `notes` ADD COLUMN `color` INTEGER") } catch (e: Exception) {}
            }
        }

        val MIGRATION_40_41 = object : Migration(40, 41) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN openingBalanceMinorUnits INTEGER")
                db.execSQL("ALTER TABLE accounts ADD COLUMN creditLimitMinorUnits INTEGER")
                db.execSQL("UPDATE accounts SET openingBalanceMinorUnits = CAST(ROUND(openingBalance * 100) AS INTEGER)")
                db.execSQL("UPDATE accounts SET creditLimitMinorUnits = CAST(ROUND(creditLimit * 100) AS INTEGER) WHERE creditLimit IS NOT NULL")

                db.execSQL("ALTER TABLE tags ADD COLUMN targetNumberMinorUnits INTEGER")
                db.execSQL("UPDATE tags SET targetNumberMinorUnits = CAST(ROUND(targetNumber * 100) AS INTEGER) WHERE targetNumber IS NOT NULL")

                db.execSQL("ALTER TABLE parties ADD COLUMN openingBalanceMinorUnits INTEGER")
                db.execSQL("UPDATE parties SET openingBalanceMinorUnits = CAST(ROUND(openingBalance * 100) AS INTEGER)")

                db.execSQL("ALTER TABLE budgets ADD COLUMN amountMinorUnits INTEGER")
                db.execSQL("UPDATE budgets SET amountMinorUnits = CAST(ROUND(amount * 100) AS INTEGER)")

                db.execSQL("ALTER TABLE templates ADD COLUMN amountMinorUnits INTEGER")
                db.execSQL("UPDATE templates SET amountMinorUnits = CAST(ROUND(amount * 100) AS INTEGER) WHERE amount IS NOT NULL")

                db.execSQL("ALTER TABLE transactions ADD COLUMN amountMinorUnits INTEGER")
                db.execSQL("ALTER TABLE transactions ADD COLUMN amountOriginalMinorUnits INTEGER")
                db.execSQL("ALTER TABLE transactions ADD COLUMN amountBaseMinorUnits INTEGER")
                db.execSQL("ALTER TABLE transactions ADD COLUMN negotiationAmountOriginalMinorUnits INTEGER")
                db.execSQL("UPDATE transactions SET amountMinorUnits = CAST(ROUND(amount * 100) AS INTEGER)")
                db.execSQL("UPDATE transactions SET amountOriginalMinorUnits = CAST(ROUND(amountOriginal * 100) AS INTEGER) WHERE amountOriginal IS NOT NULL")
                db.execSQL("UPDATE transactions SET amountBaseMinorUnits = CAST(ROUND(amountBase * 100) AS INTEGER) WHERE amountBase IS NOT NULL")
                db.execSQL("UPDATE transactions SET negotiationAmountOriginalMinorUnits = CAST(ROUND(negotiationAmountOriginal * 100) AS INTEGER) WHERE negotiationAmountOriginal IS NOT NULL")

                db.execSQL("ALTER TABLE invoice_clearances ADD COLUMN amountClearedMinorUnits INTEGER")
                db.execSQL("UPDATE invoice_clearances SET amountClearedMinorUnits = CAST(ROUND(amountCleared * 100) AS INTEGER)")

                db.execSQL("ALTER TABLE loans ADD COLUMN principalAmountMinorUnits INTEGER")
                db.execSQL("ALTER TABLE loans ADD COLUMN installmentAmountMinorUnits INTEGER")
                db.execSQL("ALTER TABLE loans ADD COLUMN totalInterestPaidMinorUnits INTEGER")
                db.execSQL("ALTER TABLE loans ADD COLUMN totalPrincipalRepaidMinorUnits INTEGER")
                db.execSQL("ALTER TABLE loans ADD COLUMN outstandingBalanceMinorUnits INTEGER")
                db.execSQL("ALTER TABLE loans ADD COLUMN gapInterestMinorUnits INTEGER")
                db.execSQL("ALTER TABLE loans ADD COLUMN actualRepaymentAmountMinorUnits INTEGER")
                db.execSQL("UPDATE loans SET principalAmountMinorUnits = CAST(ROUND(principalAmount * 100) AS INTEGER)")
                db.execSQL("UPDATE loans SET installmentAmountMinorUnits = CAST(ROUND(installmentAmount * 100) AS INTEGER)")
                db.execSQL("UPDATE loans SET totalInterestPaidMinorUnits = CAST(ROUND(totalInterestPaid * 100) AS INTEGER)")
                db.execSQL("UPDATE loans SET totalPrincipalRepaidMinorUnits = CAST(ROUND(totalPrincipalRepaid * 100) AS INTEGER)")
                db.execSQL("UPDATE loans SET outstandingBalanceMinorUnits = CAST(ROUND(outstandingBalance * 100) AS INTEGER)")
                db.execSQL("UPDATE loans SET gapInterestMinorUnits = CAST(ROUND(gapInterest * 100) AS INTEGER)")
                db.execSQL("UPDATE loans SET actualRepaymentAmountMinorUnits = CAST(ROUND(actualRepaymentAmount * 100) AS INTEGER)")

                db.execSQL("ALTER TABLE loan_repayments ADD COLUMN amountPaidMinorUnits INTEGER")
                db.execSQL("ALTER TABLE loan_repayments ADD COLUMN principalPortionMinorUnits INTEGER")
                db.execSQL("ALTER TABLE loan_repayments ADD COLUMN interestPortionMinorUnits INTEGER")
                db.execSQL("UPDATE loan_repayments SET amountPaidMinorUnits = CAST(ROUND(amountPaid * 100) AS INTEGER)")
                db.execSQL("UPDATE loan_repayments SET principalPortionMinorUnits = CAST(ROUND(principalPortion * 100) AS INTEGER)")
                db.execSQL("UPDATE loan_repayments SET interestPortionMinorUnits = CAST(ROUND(interestPortion * 100) AS INTEGER)")
            }
        }

        val MIGRATION_41_42 = object : Migration(41, 42) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `transaction_headers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `transactionNumber` TEXT NOT NULL, `date` TEXT NOT NULL, `time` TEXT NOT NULL, `note` TEXT, `partyId` INTEGER, `toPartyId` INTEGER, `subName` TEXT, `subFrequency` INTEGER, `merchantName` TEXT, `invoiceNumber` TEXT, `dueDays` INTEGER, `editedAt` INTEGER)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_transaction_headers_transactionNumber` ON `transaction_headers` (`transactionNumber`)")

                db.execSQL("CREATE TABLE IF NOT EXISTS `transaction_lines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `headerId` INTEGER NOT NULL, `accountId` INTEGER NOT NULL, `toAccountId` INTEGER, `categoryId` INTEGER, `amount` REAL NOT NULL, `amountMinorUnits` INTEGER, `amountOriginal` REAL, `amountOriginalMinorUnits` INTEGER, `currencyCode` TEXT, `amountBase` REAL, `amountBaseMinorUnits` INTEGER, `isNegotiated` INTEGER NOT NULL, `negotiationAmountOriginal` REAL, `negotiationAmountOriginalMinorUnits` INTEGER, `isDiscretionary` INTEGER NOT NULL, `note` TEXT, FOREIGN KEY(`headerId`) REFERENCES `transaction_headers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )")

                db.execSQL("CREATE TABLE IF NOT EXISTS `transaction_tags` (`headerId` INTEGER NOT NULL, `tagId` INTEGER NOT NULL, PRIMARY KEY(`headerId`, `tagId`), FOREIGN KEY(`headerId`) REFERENCES `transaction_headers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")

                db.execSQL("CREATE TABLE IF NOT EXISTS `budget_categories` (`budgetId` INTEGER NOT NULL, `categoryId` INTEGER NOT NULL, PRIMARY KEY(`budgetId`, `categoryId`), FOREIGN KEY(`budgetId`) REFERENCES `budgets`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")

                db.execSQL("CREATE TABLE IF NOT EXISTS `budget_accounts` (`budgetId` INTEGER NOT NULL, `accountId` INTEGER NOT NULL, PRIMARY KEY(`budgetId`, `accountId`), FOREIGN KEY(`budgetId`) REFERENCES `budgets`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")

                db.execSQL("CREATE TABLE IF NOT EXISTS `template_headers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `note` TEXT, `subName` TEXT, `subFrequency` INTEGER)")

                db.execSQL("CREATE TABLE IF NOT EXISTS `template_lines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `headerId` INTEGER NOT NULL, `accountId` INTEGER, `toAccountId` INTEGER, `categoryId` INTEGER, `amount` REAL, `amountMinorUnits` INTEGER, `note` TEXT, FOREIGN KEY(`headerId`) REFERENCES `template_headers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")

                db.execSQL("CREATE TABLE IF NOT EXISTS `template_tags` (`headerId` INTEGER NOT NULL, `tagId` INTEGER NOT NULL, PRIMARY KEY(`headerId`, `tagId`), FOREIGN KEY(`headerId`) REFERENCES `template_headers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")

                val txnCursor = db.query("SELECT * FROM transactions")
                val txnGroups = mutableMapOf<String, MutableList<Map<String, Any?>>>()
                
                if (txnCursor.moveToFirst()) {
                    val columnNames = txnCursor.columnNames
                    do {
                        val row = mutableMapOf<String, Any?>()
                        for (i in columnNames.indices) {
                            row[columnNames[i]] = when (txnCursor.getType(i)) {
                                android.database.Cursor.FIELD_TYPE_INTEGER -> txnCursor.getLong(i)
                                android.database.Cursor.FIELD_TYPE_FLOAT -> txnCursor.getDouble(i)
                                android.database.Cursor.FIELD_TYPE_STRING -> txnCursor.getString(i)
                                else -> null
                            }
                        }
                        val txnNum = row["transactionNumber"] as? String ?: "LEGACY_${row["id"]}"
                        txnGroups.getOrPut(txnNum) { mutableListOf() }.add(row)
                    } while (txnCursor.moveToNext())
                }
                txnCursor.close()

                txnGroups.forEach { (txnNum, rows) ->
                    val first = rows[0]
                    db.execSQL("INSERT INTO transaction_headers (transactionNumber, date, time, note, partyId, toPartyId, subName, subFrequency, merchantName, invoiceNumber, dueDays, editedAt) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        arrayOf<Any?>(txnNum, first["date"], first["time"], first["note"], first["partyId"], first["toPartyId"], first["subName"], first["subFrequency"], first["merchantName"], first["invoiceNumber"], first["dueDays"], first["editedAt"]))
                    
                    val headerIdCursor = db.query("SELECT last_insert_rowid()")
                    headerIdCursor.moveToFirst()
                    val headerId = headerIdCursor.getLong(0)
                    headerIdCursor.close()

                    rows.forEach { row ->
                        db.execSQL("INSERT INTO transaction_lines (headerId, accountId, toAccountId, categoryId, amount, amountMinorUnits, amountOriginal, amountOriginalMinorUnits, currencyCode, amountBase, amountBaseMinorUnits, isNegotiated, negotiationAmountOriginal, negotiationAmountOriginalMinorUnits, isDiscretionary, note) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                            arrayOf<Any?>(headerId, row["accountId"], row["toAccountId"], row["categoryId"], row["amount"], row["amountMinorUnits"], row["amountOriginal"], row["amountOriginalMinorUnits"], row["currencyCode"], row["amountBase"], row["amountBaseMinorUnits"], row["isNegotiated"], row["negotiationAmountOriginal"], row["negotiationAmountOriginalMinorUnits"], row["isDiscretionary"], row["note"]))
                    }

                    val tagsStr = first["tags"] as? String
                    if (!tagsStr.isNullOrBlank()) {
                        tagsStr.split(",").mapNotNull { it.trim().toIntOrNull() }.forEach { tagId ->
                            db.execSQL("INSERT OR IGNORE INTO transaction_tags (headerId, tagId) VALUES (?, ?)", arrayOf<Any?>(headerId, tagId))
                        }
                    }
                }

                val budgetCursor = db.query("SELECT * FROM budgets")
                if (budgetCursor.moveToFirst()) {
                    do {
                        val budgetId = budgetCursor.getLong(budgetCursor.getColumnIndexOrThrow("id"))
                        val catIdsStr = budgetCursor.getString(budgetCursor.getColumnIndexOrThrow("categoryIds"))
                        val accIdsStr = budgetCursor.getString(budgetCursor.getColumnIndexOrThrow("accountIds"))

                        if (!catIdsStr.isNullOrBlank()) {
                            catIdsStr.split(",").mapNotNull { it.trim().toIntOrNull() }.forEach { catId ->
                                db.execSQL("INSERT OR IGNORE INTO budget_categories (budgetId, categoryId) VALUES (?, ?)", arrayOf<Any?>(budgetId, catId))
                            }
                        }
                        if (!accIdsStr.isNullOrBlank()) {
                            accIdsStr.split(",").mapNotNull { it.trim().toIntOrNull() }.forEach { accId ->
                                db.execSQL("INSERT OR IGNORE INTO budget_accounts (budgetId, accountId) VALUES (?, ?)", arrayOf<Any?>(budgetId, accId))
                            }
                        }
                    } while (budgetCursor.moveToNext())
                }
                budgetCursor.close()

                val templateCursor = db.query("SELECT * FROM templates")
                if (templateCursor.moveToFirst()) {
                    val columnNames = templateCursor.columnNames
                    do {
                        val row = mutableMapOf<String, Any?>()
                        for (i in columnNames.indices) {
                            row[columnNames[i]] = when (templateCursor.getType(i)) {
                                android.database.Cursor.FIELD_TYPE_INTEGER -> templateCursor.getLong(i)
                                android.database.Cursor.FIELD_TYPE_FLOAT -> templateCursor.getDouble(i)
                                android.database.Cursor.FIELD_TYPE_STRING -> templateCursor.getString(i)
                                else -> null
                            }
                        }

                        db.execSQL("INSERT INTO template_headers (name, type, note, subName, subFrequency) VALUES (?, ?, ?, ?, ?)",
                            arrayOf<Any?>(row["name"], row["type"], row["note"], row["subName"], row["subFrequency"]))
                        
                        val tHeaderIdCursor = db.query("SELECT last_insert_rowid()")
                        tHeaderIdCursor.moveToFirst()
                        val tHeaderId = tHeaderIdCursor.getLong(0)
                        tHeaderIdCursor.close()

                        val multiEntries = row["multiEntries"] as? String
                        if (!multiEntries.isNullOrBlank()) {
                            multiEntries.split("|").forEach { entry ->
                                val parts = entry.split(":")
                                if (parts.size >= 2) {
                                    val catId = parts[0].toIntOrNull()
                                    val amt = parts[1].toDoubleOrNull() ?: 0.0
                                    val note = if (parts.size > 2) parts[2] else null
                                    db.execSQL("INSERT INTO template_lines (headerId, categoryId, amount, amountMinorUnits, note) VALUES (?, ?, ?, ?, ?)",
                                        arrayOf<Any?>(tHeaderId, catId, amt, (amt * 100).toLong(), note))
                                }
                            }
                        } else {
                            db.execSQL("INSERT INTO template_lines (headerId, accountId, toAccountId, categoryId, amount, amountMinorUnits, note) VALUES (?, ?, ?, ?, ?, ?, ?)",
                                arrayOf<Any?>(tHeaderId, row["accountId"], row["toAccountId"], row["categoryId"], row["amount"], row["amountMinorUnits"], row["note"]))
                        }

                        val tagsStr = row["tags"] as? String
                        if (!tagsStr.isNullOrBlank()) {
                            tagsStr.split(",").mapNotNull { it.trim().toIntOrNull() }.forEach { tagId ->
                                db.execSQL("INSERT OR IGNORE INTO template_tags (headerId, tagId) VALUES (?, ?)", arrayOf<Any?>(tHeaderId, tagId))
                            }
                        }
                    } while (templateCursor.moveToNext())
                }
                templateCursor.close()
            }
        }

        val MIGRATION_42_43 = object : Migration(42, 43) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `sms_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sender` TEXT NOT NULL, `bodyHash` TEXT NOT NULL, `timestamp` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sms_logs_bodyHash` ON `sms_logs` (`bodyHash`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `sms_drafts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, `time` TEXT NOT NULL, `amount` REAL NOT NULL, `amountMinorUnits` INTEGER NOT NULL, `sender` TEXT NOT NULL, `body` TEXT NOT NULL, `merchantName` TEXT, `accountLastFour` TEXT, `type` TEXT NOT NULL)")
            }
        }

        val MIGRATION_43_44 = object : Migration(43, 44) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transaction_lines` ADD COLUMN `isReconciled` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `isReconciled` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `budgets` ADD COLUMN `rolloverEnabled` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_44_45 = object : Migration(44, 45) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val now = System.currentTimeMillis()
                
                db.execSQL("CREATE TABLE IF NOT EXISTS `budgets_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT, `amount` REAL NOT NULL, `amountMinorUnits` INTEGER, `duration` TEXT NOT NULL, `note` TEXT, `higherIsBetter` INTEGER NOT NULL, `rolloverEnabled` INTEGER NOT NULL, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL)")
                db.execSQL("INSERT INTO `budgets_new` (id, name, amount, amountMinorUnits, duration, note, higherIsBetter, rolloverEnabled, editedAt, isDeleted) SELECT id, name, amount, amountMinorUnits, duration, note, higherIsBetter, rolloverEnabled, $now, 0 FROM budgets")
                db.execSQL("DROP TABLE budgets")
                db.execSQL("ALTER TABLE budgets_new RENAME TO budgets")

                db.execSQL("CREATE TABLE IF NOT EXISTS `transaction_headers_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `transactionNumber` TEXT NOT NULL, `date` TEXT NOT NULL, `time` TEXT NOT NULL, `note` TEXT, `partyId` INTEGER, `toPartyId` INTEGER, `subName` TEXT, `subFrequency` INTEGER, `merchantName` TEXT, `invoiceNumber` TEXT, `dueDays` INTEGER, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_transaction_headers_transactionNumber` ON `transaction_headers_new` (`transactionNumber`)")
                db.execSQL("INSERT INTO `transaction_headers_new` (id, transactionNumber, date, time, note, partyId, toPartyId, subName, subFrequency, merchantName, invoiceNumber, dueDays, editedAt, isDeleted) SELECT id, transactionNumber, date, time, note, partyId, toPartyId, subName, subFrequency, merchantName, invoiceNumber, dueDays, COALESCE(editedAt, $now), 0 FROM transaction_headers")
                db.execSQL("DROP TABLE transaction_headers")
                db.execSQL("ALTER TABLE transaction_headers_new RENAME TO transaction_headers")

                db.execSQL("CREATE TABLE IF NOT EXISTS `accounts_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `openingBalance` REAL NOT NULL, `openingBalanceMinorUnits` INTEGER, `description` TEXT, `isEnabled` INTEGER NOT NULL, `minorHeadId` INTEGER, `creditLimit` REAL, `creditLimitMinorUnits` INTEGER, `billingCycleStart` TEXT, `billingCycleEnd` TEXT, `paymentDueDate` TEXT, `icon` TEXT, `isEmergencyFund` INTEGER NOT NULL, `defaultDueDays` INTEGER, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_accounts_name_minorHeadId` ON `accounts_new` (`name`, `minorHeadId`)")
                db.execSQL("INSERT INTO `accounts_new` (id, name, type, openingBalance, openingBalanceMinorUnits, description, isEnabled, minorHeadId, creditLimit, creditLimitMinorUnits, billingCycleStart, billingCycleEnd, paymentDueDate, icon, isEmergencyFund, defaultDueDays, editedAt, isDeleted) SELECT id, name, type, openingBalance, openingBalanceMinorUnits, description, isEnabled, minorHeadId, creditLimit, creditLimitMinorUnits, billingCycleStart, billingCycleEnd, paymentDueDate, icon, isEmergencyFund, defaultDueDays, $now, 0 FROM accounts")
                db.execSQL("DROP TABLE accounts")
                db.execSQL("ALTER TABLE accounts_new RENAME TO accounts")

                db.execSQL("CREATE TABLE IF NOT EXISTS `categories_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `description` TEXT, `isEnabled` INTEGER NOT NULL, `icon` TEXT, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_name_type` ON `categories_new` (`name`, `type`)")
                db.execSQL("INSERT INTO `categories_new` (id, name, type, description, isEnabled, icon, editedAt, isDeleted) SELECT id, name, type, description, isEnabled, icon, $now, 0 FROM categories")
                db.execSQL("DROP TABLE categories")
                db.execSQL("ALTER TABLE categories_new RENAME TO categories")

                db.execSQL("CREATE TABLE IF NOT EXISTS `tags_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL, `trackingType` TEXT NOT NULL, `targetNumber` REAL, `targetNumberMinorUnits` INTEGER, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_name` ON `tags_new` (`name`)")
                db.execSQL("INSERT INTO `tags_new` (id, name, isEnabled, trackingType, targetNumber, targetNumberMinorUnits, editedAt, isDeleted) SELECT id, name, isEnabled, trackingType, targetNumber, targetNumberMinorUnits, $now, 0 FROM tags")
                db.execSQL("DROP TABLE tags")
                db.execSQL("ALTER TABLE tags_new RENAME TO tags")

                db.execSQL("CREATE TABLE IF NOT EXISTS `major_heads_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_major_heads_name` ON `major_heads_new` (`name`)")
                db.execSQL("INSERT INTO `major_heads_new` (id, name, isEnabled, editedAt, isDeleted) SELECT id, name, isEnabled, $now, 0 FROM major_heads")
                db.execSQL("DROP TABLE major_heads")
                db.execSQL("ALTER TABLE major_heads_new RENAME TO major_heads")

                db.execSQL("CREATE TABLE IF NOT EXISTS `minor_heads_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `majorHeadId` INTEGER NOT NULL, `isEnabled` INTEGER NOT NULL, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL, FOREIGN KEY(`majorHeadId`) REFERENCES `major_heads`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_minor_heads_name_majorHeadId` ON `minor_heads_new` (`name`, `majorHeadId`)")
                db.execSQL("INSERT INTO `minor_heads_new` (id, name, majorHeadId, isEnabled, editedAt, isDeleted) SELECT id, name, majorHeadId, isEnabled, $now, 0 FROM minor_heads")
                db.execSQL("DROP TABLE minor_heads")
                db.execSQL("ALTER TABLE minor_heads_new RENAME TO minor_heads")

                db.execSQL("CREATE TABLE IF NOT EXISTS `parties_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `openingBalance` REAL NOT NULL, `openingBalanceMinorUnits` INTEGER, `isEnabled` INTEGER NOT NULL, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL)")
                db.execSQL("INSERT INTO `parties_new` (id, name, openingBalance, openingBalanceMinorUnits, isEnabled, editedAt, isDeleted) SELECT id, name, openingBalance, openingBalanceMinorUnits, isEnabled, $now, 0 FROM parties")
                db.execSQL("DROP TABLE parties")
                db.execSQL("ALTER TABLE parties_new RENAME TO parties")

                db.execSQL("CREATE TABLE IF NOT EXISTS `template_headers_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `note` TEXT, `subName` TEXT, `subFrequency` INTEGER, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL)")
                db.execSQL("INSERT INTO `template_headers_new` (id, name, type, note, subName, subFrequency, editedAt, isDeleted) SELECT id, name, type, note, subName, subFrequency, $now, 0 FROM template_headers")
                db.execSQL("DROP TABLE template_headers")
                db.execSQL("ALTER TABLE template_headers_new RENAME TO template_headers")

                db.execSQL("CREATE TABLE IF NOT EXISTS `subscriptions_master_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `frequency` INTEGER NOT NULL, `note` TEXT, `isTransfer` INTEGER NOT NULL, `isEnabled` INTEGER NOT NULL, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL)")
                db.execSQL("INSERT INTO `subscriptions_master_new` (id, name, frequency, note, isTransfer, isEnabled, editedAt, isDeleted) SELECT id, name, frequency, note, isTransfer, isEnabled, $now, 0 FROM subscriptions_master")
                db.execSQL("DROP TABLE subscriptions_master")
                db.execSQL("ALTER TABLE subscriptions_master_new RENAME TO subscriptions_master")

                db.execSQL("CREATE TABLE IF NOT EXISTS `rules_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `msgFrom` TEXT, `textContaining` TEXT NOT NULL, `type` TEXT NOT NULL, `categoryId` INTEGER, `accountId` INTEGER, `toAccountId` INTEGER, `partyId` INTEGER, `toPartyId` INTEGER, `note` TEXT, `tags` TEXT, `isEnabled` INTEGER NOT NULL, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL)")
                db.execSQL("INSERT INTO `rules_new` (id, name, msgFrom, textContaining, type, categoryId, accountId, toAccountId, partyId, toPartyId, note, tags, isEnabled, editedAt, isDeleted) SELECT id, name, msgFrom, textContaining, type, categoryId, accountId, toAccountId, partyId, toPartyId, note, tags, isEnabled, $now, 0 FROM rules")
                db.execSQL("DROP TABLE rules")
                db.execSQL("ALTER TABLE rules_new RENAME TO rules")

                db.execSQL("CREATE TABLE IF NOT EXISTS `notes_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL, `type` TEXT NOT NULL, `notebookId` INTEGER, `createdAt` INTEGER NOT NULL, `tags` TEXT, `editedAt` INTEGER NOT NULL, `isPinned` INTEGER NOT NULL, `color` INTEGER, `isDeleted` INTEGER NOT NULL)")
                db.execSQL("INSERT INTO `notes_new` (id, title, content, type, notebookId, createdAt, tags, editedAt, isPinned, color, isDeleted) SELECT id, title, content, type, notebookId, createdAt, tags, COALESCE(editedAt, $now), isPinned, color, 0 FROM notes")
                db.execSQL("DROP TABLE notes")
                db.execSQL("ALTER TABLE notes_new RENAME TO notes")

                val tablesToAlter = listOf("subscription_status", "notebooks", "notes", "loans", "loan_repayments", "subscriptions_master", "rules")
                tablesToAlter.forEach { table ->
                    try {
                        db.execSQL("ALTER TABLE `$table` ADD COLUMN `editedAt` INTEGER NOT NULL DEFAULT $now")
                        db.execSQL("ALTER TABLE `$table` ADD COLUMN `isDeleted` INTEGER NOT NULL DEFAULT 0")
                    } catch (e: Exception) {}
                }
            }
        }

        val MIGRATION_45_46 = object : Migration(45, 46) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val now = System.currentTimeMillis()
                
                fun tableHasColumn(table: String, column: String): Boolean {
                    val cursor = db.query("SELECT * FROM `$table` LIMIT 0")
                    val has = cursor.columnNames.contains(column)
                    cursor.close()
                    return has
                }

                val hasSyncTxn = tableHasColumn("transactions", "isDeleted")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `transactions_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, `time` TEXT NOT NULL, 
                        `accountId` INTEGER NOT NULL, `toAccountId` INTEGER, `categoryId` INTEGER, 
                        `amount` REAL NOT NULL, `amountMinorUnits` INTEGER, `note` TEXT, `tags` TEXT, 
                        `transactionNumber` TEXT, `partyId` INTEGER, `toPartyId` INTEGER, `subName` TEXT, 
                        `subFrequency` INTEGER, `amountOriginal` REAL, `amountOriginalMinorUnits` INTEGER, 
                        `currencyCode` TEXT, `amountBase` REAL, `amountBaseMinorUnits` INTEGER, 
                        `editedAt` INTEGER NOT NULL, `isNegotiated` INTEGER NOT NULL, 
                        `negotiationAmountOriginal` REAL, `negotiationAmountOriginalMinorUnits` INTEGER, 
                        `merchantName` TEXT, `isDiscretionary` INTEGER NOT NULL, 
                        `invoiceNumber` TEXT, `dueDays` INTEGER, `isReconciled` INTEGER NOT NULL, 
                        FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , 
                        FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL 
                    )
                """.trimIndent())
                
                val txnEditedAt = if (hasSyncTxn) "COALESCE(editedAt, $now)" else "$now"
                db.execSQL("""
                    INSERT INTO `transactions_new` (id, date, time, accountId, toAccountId, categoryId, amount, amountMinorUnits, note, tags, transactionNumber, partyId, toPartyId, subName, subFrequency, amountOriginal, amountOriginalMinorUnits, currencyCode, amountBase, amountBaseMinorUnits, editedAt, isNegotiated, negotiationAmountOriginal, negotiationAmountOriginalMinorUnits, merchantName, isDiscretionary, invoiceNumber, dueDays, isReconciled)
                    SELECT id, date, time, accountId, toAccountId, categoryId, amount, amountMinorUnits, note, tags, transactionNumber, partyId, toPartyId, subName, subFrequency, amountOriginal, amountOriginalMinorUnits, currencyCode, amountBase, amountBaseMinorUnits, $txnEditedAt, isNegotiated, negotiationAmountOriginal, negotiationAmountOriginalMinorUnits, merchantName, isDiscretionary, invoiceNumber, dueDays, isReconciled FROM transactions
                """.trimIndent())
                db.execSQL("DROP TABLE transactions")
                db.execSQL("ALTER TABLE transactions_new RENAME TO transactions")

                val hasSyncNb = tableHasColumn("notebooks", "isDeleted")
                db.execSQL("CREATE TABLE IF NOT EXISTS `notebooks_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL)")
                val nbEditedAt = if (hasSyncNb) "COALESCE(editedAt, $now)" else "$now"
                val nbIsDeleted = if (hasSyncNb) "isDeleted" else "0"
                db.execSQL("INSERT INTO `notebooks_new` (id, name, createdAt, editedAt, isDeleted) SELECT id, name, createdAt, $nbEditedAt, $nbIsDeleted FROM notebooks")
                db.execSQL("DROP TABLE notebooks")
                db.execSQL("ALTER TABLE notebooks_new RENAME TO notebooks")

                val hasSyncSs = tableHasColumn("subscription_status", "isDeleted")
                db.execSQL("CREATE TABLE IF NOT EXISTS `subscription_status_new` (`subName` TEXT NOT NULL, `isStopped` INTEGER NOT NULL, `isAutoRecordEnabled` INTEGER NOT NULL, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL, PRIMARY KEY(`subName`))")
                val ssEditedAt = if (hasSyncSs) "COALESCE(editedAt, $now)" else "$now"
                val ssIsDeleted = if (hasSyncSs) "isDeleted" else "0"
                db.execSQL("INSERT INTO `subscription_status_new` (subName, isStopped, isAutoRecordEnabled, editedAt, isDeleted) SELECT subName, isStopped, isAutoRecordEnabled, $ssEditedAt, $ssIsDeleted FROM subscription_status")
                db.execSQL("DROP TABLE subscription_status")
                db.execSQL("ALTER TABLE subscription_status_new RENAME TO subscription_status")
                
                val hasSyncLoans = tableHasColumn("loans", "isDeleted")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `loans_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `loanType` TEXT NOT NULL, 
                        `principalAmount` REAL NOT NULL, `principalAmountMinorUnits` INTEGER, `interestRateAnnual` REAL NOT NULL, 
                        `frequency` TEXT NOT NULL, `installmentAmount` REAL NOT NULL, `installmentAmountMinorUnits` INTEGER, 
                        `disbursementDate` INTEGER NOT NULL, `firstRepaymentDate` INTEGER NOT NULL, `totalInterestPaid` REAL NOT NULL, 
                        `totalInterestPaidMinorUnits` INTEGER, `totalPrincipalRepaid` REAL NOT NULL, `totalPrincipalRepaidMinorUnits` INTEGER, 
                        `outstandingBalance` REAL NOT NULL, `outstandingBalanceMinorUnits` INTEGER, `nextDueDate` INTEGER NOT NULL, 
                        `periodsTotal` INTEGER NOT NULL, `periodsPassed` INTEGER NOT NULL, `accountId` INTEGER NOT NULL, 
                        `partyId` INTEGER NOT NULL, `gapMethod` TEXT NOT NULL, `gapInterest` REAL NOT NULL, 
                        `gapInterestMinorUnits` INTEGER, `isActualEmiDifferent` INTEGER NOT NULL, `actualRepaymentAmount` REAL NOT NULL, 
                        `actualRepaymentAmountMinorUnits` INTEGER, `isAutoRecordEnabled` INTEGER NOT NULL, `sourceAccountId` INTEGER, 
                        `tags` TEXT, `notes` TEXT, `isClosed` INTEGER NOT NULL, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL
                    )
                """.trimIndent())
                val loanEditedAt = if (hasSyncLoans) "COALESCE(editedAt, $now)" else "$now"
                val loanIsDeleted = if (hasSyncLoans) "isDeleted" else "0"
                db.execSQL("""
                    INSERT INTO `loans_new` (id, name, loanType, principalAmount, principalAmountMinorUnits, interestRateAnnual, frequency, installmentAmount, installmentAmountMinorUnits, disbursementDate, firstRepaymentDate, totalInterestPaid, totalInterestPaidMinorUnits, totalPrincipalRepaid, totalPrincipalRepaidMinorUnits, outstandingBalance, outstandingBalanceMinorUnits, nextDueDate, periodsTotal, periodsPassed, accountId, partyId, gapMethod, gapInterest, gapInterestMinorUnits, isActualEmiDifferent, actualRepaymentAmount, actualRepaymentAmountMinorUnits, isAutoRecordEnabled, sourceAccountId, tags, notes, isClosed, editedAt, isDeleted)
                    SELECT id, name, loanType, principalAmount, principalAmountMinorUnits, interestRateAnnual, frequency, installmentAmount, installmentAmountMinorUnits, disbursementDate, firstRepaymentDate, totalInterestPaid, totalInterestPaidMinorUnits, totalPrincipalRepaid, totalPrincipalRepaidMinorUnits, outstandingBalance, outstandingBalanceMinorUnits, nextDueDate, periodsTotal, periodsPassed, accountId, partyId, gapMethod, gapInterest, gapInterestMinorUnits, isActualEmiDifferent, actualRepaymentAmount, actualRepaymentAmountMinorUnits, isAutoRecordEnabled, sourceAccountId, tags, notes, isClosed, $loanEditedAt, $loanIsDeleted FROM loans
                """.trimIndent())
                db.execSQL("DROP TABLE loans")
                db.execSQL("ALTER TABLE loans_new RENAME TO loans")

                val hasSyncLr = tableHasColumn("loan_repayments", "isDeleted")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `loan_repayments_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `loanId` INTEGER NOT NULL, `amountPaid` REAL NOT NULL, 
                        `amountPaidMinorUnits` INTEGER, `principalPortion` REAL NOT NULL, `principalPortionMinorUnits` INTEGER, 
                        `interestPortion` REAL NOT NULL, `interestPortionMinorUnits` INTEGER, `paymentDate` INTEGER NOT NULL, 
                        `transactionId` INTEGER, `isScheduled` INTEGER NOT NULL, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL
                    )
                """.trimIndent())
                val lrEditedAt = if (hasSyncLr) "COALESCE(editedAt, $now)" else "$now"
                val lrIsDeleted = if (hasSyncLr) "isDeleted" else "0"
                db.execSQL("""
                    INSERT INTO `loan_repayments_new` (id, loanId, amountPaid, amountPaidMinorUnits, principalPortion, principalPortionMinorUnits, interestPortion, interestPortionMinorUnits, paymentDate, transactionId, isScheduled, editedAt, isDeleted)
                    SELECT id, loanId, amountPaid, amountPaidMinorUnits, principalPortion, principalPortionMinorUnits, interestPortion, interestPortionMinorUnits, paymentDate, transactionId, isScheduled, $lrEditedAt, $lrIsDeleted FROM loan_repayments
                """.trimIndent())
                db.execSQL("DROP TABLE loan_repayments")
                db.execSQL("ALTER TABLE loan_repayments_new RENAME TO loan_repayments")

                val hasSyncNotes = tableHasColumn("notes", "isDeleted")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `notes_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 
                        `title` TEXT NOT NULL, 
                        `content` TEXT NOT NULL, 
                        `type` TEXT NOT NULL, 
                        `notebookId` INTEGER, 
                        `createdAt` INTEGER NOT NULL, 
                        `tags` TEXT, 
                        `editedAt` INTEGER NOT NULL, 
                        `isPinned` INTEGER NOT NULL, 
                        `color` INTEGER, 
                        `isDeleted` INTEGER NOT NULL
                    )
                """.trimIndent())
                val notesEditedAt = if (hasSyncNotes) "COALESCE(editedAt, $now)" else if (tableHasColumn("notes", "editedAt")) "COALESCE(editedAt, $now)" else "$now"
                val notesIsDeleted = if (hasSyncNotes) "isDeleted" else "0"
                db.execSQL("""
                    INSERT INTO `notes_new` (id, title, content, type, notebookId, createdAt, tags, editedAt, isPinned, color, isDeleted)
                    SELECT id, title, content, type, notebookId, createdAt, tags, $notesEditedAt, isPinned, color, $notesIsDeleted FROM notes
                """.trimIndent())
                db.execSQL("DROP TABLE notes")
                db.execSQL("ALTER TABLE notes_new RENAME TO notes")

                val hasSyncRules = tableHasColumn("rules", "isDeleted")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `rules_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 
                        `name` TEXT NOT NULL, 
                        `msgFrom` TEXT, 
                        `textContaining` TEXT NOT NULL, 
                        `type` TEXT NOT NULL, 
                        `categoryId` INTEGER, 
                        `accountId` INTEGER, 
                        `toAccountId` INTEGER, 
                        `partyId` INTEGER, 
                        `toPartyId` INTEGER, 
                        `note` TEXT, 
                        `tags` TEXT, 
                        `isEnabled` INTEGER NOT NULL, 
                        `editedAt` INTEGER NOT NULL, 
                        `isDeleted` INTEGER NOT NULL
                    )
                """.trimIndent())
                val rulesEditedAt = if (hasSyncRules) "COALESCE(editedAt, $now)" else "$now"
                val rulesIsDeleted = if (hasSyncRules) "isDeleted" else "0"
                db.execSQL("""
                    INSERT INTO `rules_new` (id, name, msgFrom, textContaining, type, categoryId, accountId, toAccountId, partyId, toPartyId, note, tags, isEnabled, editedAt, isDeleted)
                    SELECT id, name, msgFrom, textContaining, type, categoryId, accountId, toAccountId, partyId, toPartyId, note, tags, isEnabled, $rulesEditedAt, $rulesIsDeleted FROM rules
                """.trimIndent())
                db.execSQL("DROP TABLE rules")
                db.execSQL("ALTER TABLE rules_new RENAME TO rules")

                val hasSyncSm = tableHasColumn("subscriptions_master", "isDeleted")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `subscriptions_master_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 
                        `name` TEXT NOT NULL, 
                        `frequency` INTEGER NOT NULL, 
                        `note` TEXT, 
                        `isTransfer` INTEGER NOT NULL, 
                        `isEnabled` INTEGER NOT NULL, 
                        `editedAt` INTEGER NOT NULL, 
                        `isDeleted` INTEGER NOT NULL
                    )
                """.trimIndent())
                val smEditedAt = if (hasSyncSm) "COALESCE(editedAt, $now)" else "$now"
                val smIsDeleted = if (hasSyncSm) "isDeleted" else "0"
                db.execSQL("""
                    INSERT INTO `subscriptions_master_new` (id, name, frequency, note, isTransfer, isEnabled, editedAt, isDeleted)
                    SELECT id, name, frequency, note, isTransfer, isEnabled, $smEditedAt, $smIsDeleted FROM subscriptions_master
                """.trimIndent())
                db.execSQL("DROP TABLE subscriptions_master")
                db.execSQL("ALTER TABLE subscriptions_master_new RENAME TO subscriptions_master")
            }
        }

        val MIGRATION_46_47 = object : Migration(46, 47) {
            override fun migrate(db: SupportSQLiteDatabase) {

                val now = System.currentTimeMillis()
                                
                db.execSQL("UPDATE accounts SET openingBalanceMinorUnits = 0 WHERE openingBalanceMinorUnits IS NULL")
                db.execSQL("UPDATE accounts SET isEmergencyFund = 0 WHERE isEmergencyFund IS NULL")
                db.execSQL("UPDATE accounts SET editedAt = $now WHERE editedAt IS NULL")
                db.execSQL("UPDATE accounts SET isDeleted = 0 WHERE isDeleted IS NULL")

                db.execSQL("INSERT OR IGNORE INTO accounts (name, type, openingBalance, openingBalanceMinorUnits, isEnabled, editedAt, isDeleted, isEmergencyFund) VALUES ('On Account', 'asset', 0.0, 0, 1, $now, 0, 0)")
            }
        }

        val MIGRATION_47_48 = object : Migration(47, 48) {
            override fun migrate(db: SupportSQLiteDatabase) {
    
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `invoice_clearances_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 
                        `transferTransactionId` INTEGER NOT NULL, 
                        `invoiceTransactionId` INTEGER NOT NULL, 
                        `amountCleared` REAL NOT NULL, 
                        `amountClearedMinorUnits` INTEGER,
                        FOREIGN KEY(`transferTransactionId`) REFERENCES `transaction_headers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`invoiceTransactionId`) REFERENCES `transaction_headers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())

                db.execSQL("""
                    INSERT INTO `invoice_clearances_new` (transferTransactionId, invoiceTransactionId, amountCleared, amountClearedMinorUnits)
                    SELECT 
                        (SELECT h.id FROM transaction_headers h JOIN transactions t ON h.transactionNumber = COALESCE(t.transactionNumber, 'LEGACY_' || t.id) WHERE t.id = ic.transferTransactionId LIMIT 1),
                        (SELECT h.id FROM transaction_headers h JOIN transactions t ON h.transactionNumber = COALESCE(t.transactionNumber, 'LEGACY_' || t.id) WHERE t.id = ic.invoiceTransactionId LIMIT 1),
                        ic.amountCleared, ic.amountClearedMinorUnits
                    FROM invoice_clearances ic
                """.trimIndent())

                db.execSQL("DELETE FROM `invoice_clearances_new` WHERE transferTransactionId IS NULL OR invoiceTransactionId IS NULL")
                db.execSQL("DROP TABLE invoice_clearances")
                db.execSQL("ALTER TABLE invoice_clearances_new RENAME TO invoice_clearances")
            }
        }

        val MIGRATION_48_49 = object : Migration(48, 49) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE `loans` ADD COLUMN `isUpdateBank` INTEGER NOT NULL DEFAULT 1")
                } catch (e: Exception) {}
            }
        }

        val MIGRATION_49_50 = object : Migration(49, 50) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_accounts_name_minorHeadId` ON `accounts` (`name`, `minorHeadId`)") } catch(e: Exception) {}
                try { db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_name_type` ON `categories` (`name`, `type`)") } catch(e: Exception) {}
                try { db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_name` ON `tags` (`name`)") } catch(e: Exception) {}
                try { db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_major_heads_name` ON `major_heads` (`name`)") } catch(e: Exception) {}
                try { db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_minor_heads_name_majorHeadId` ON `minor_heads` (`name`, `majorHeadId`)") } catch(e: Exception) {}
                try { db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_transaction_headers_transactionNumber` ON `transaction_headers` (`transactionNumber`)") } catch(e: Exception) {}
            }
        }

        val MIGRATION_50_51 = object : Migration(50, 51) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("DELETE FROM accounts WHERE id NOT IN (SELECT MAX(id) FROM accounts GROUP BY name, minorHeadId)")
                    db.execSQL("DELETE FROM categories WHERE id NOT IN (SELECT MAX(id) FROM categories GROUP BY name, type)")
                    db.execSQL("DELETE FROM tags WHERE id NOT IN (SELECT MAX(id) FROM tags GROUP BY name)")
                    db.execSQL("DELETE FROM major_heads WHERE id NOT IN (SELECT MAX(id) FROM major_heads GROUP BY name)")
                    db.execSQL("DELETE FROM minor_heads WHERE id NOT IN (SELECT MAX(id) FROM minor_heads GROUP BY name, majorHeadId)")

                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_accounts_name_minorHeadId` ON `accounts` (`name`, `minorHeadId`)")
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_name_type` ON `categories` (`name`, `type`)")
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_name` ON `tags` (`name`)")
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_major_heads_name` ON `major_heads` (`name`)")
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_minor_heads_name_majorHeadId` ON `minor_heads` (`name`, `majorHeadId`)")
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_transaction_headers_transactionNumber` ON `transaction_headers` (`transactionNumber`)")
                } catch(e: Exception) {
                    Log.e("AppDatabase", "Migration 51 failed", e)
                }
            }
        }

        val MIGRATION_51_52 = object : Migration(51, 52) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `transaction_lines` ADD COLUMN `reconciliationStatus` TEXT NOT NULL DEFAULT 'PENDING'") } catch(e: Exception) {}
                try { db.execSQL("ALTER TABLE `transactions` ADD COLUMN `reconciliationStatus` TEXT NOT NULL DEFAULT 'PENDING'") } catch(e: Exception) {}
                try { db.execSQL("UPDATE `transaction_lines` SET `reconciliationStatus` = 'VERIFIED' WHERE `isReconciled` = 1") } catch(e: Exception) {}
                try { db.execSQL("UPDATE `transactions` SET `reconciliationStatus` = 'VERIFIED' WHERE `isReconciled` = 1") } catch(e: Exception) {}
            }
        }

        val MIGRATION_52_53 = object : Migration(52, 53) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `transaction_lines` ADD COLUMN `tags` TEXT") } catch(e: Exception) {}
            }
        }

        val MIGRATION_53_54 = object : Migration(53, 54) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `goals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `targetAmount` REAL NOT NULL, `targetAmountMinorUnits` INTEGER NOT NULL, `targetDate` INTEGER, `icon` TEXT NOT NULL, `color` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `editedAt` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goal_account_allocations` (`goalId` INTEGER NOT NULL, `accountId` INTEGER NOT NULL, `allocatedAmount` REAL NOT NULL, `allocatedAmountMinorUnits` INTEGER NOT NULL, PRIMARY KEY(`goalId`, `accountId`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goal_rules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `goalId` INTEGER NOT NULL, `accountId` INTEGER NOT NULL, `amount` REAL NOT NULL, `amountMinorUnits` INTEGER NOT NULL, `frequency` TEXT NOT NULL, `triggerDay` INTEGER NOT NULL, `isEnabled` INTEGER NOT NULL, `lastExecutedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goal_transactions` (`goalId` INTEGER NOT NULL, `transactionId` INTEGER NOT NULL, PRIMARY KEY(`goalId`, `transactionId`))")
            }
        }

        val MIGRATION_54_55 = object : Migration(54, 55) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `goal_transactions` (`goalId` INTEGER NOT NULL, `transactionId` INTEGER NOT NULL, PRIMARY KEY(`goalId`, `transactionId`))")
            }
        }

        val MIGRATION_55_56 = object : Migration(55, 56) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `goal_allocation_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `goalId` INTEGER NOT NULL, `accountId` INTEGER NOT NULL, `amount` REAL NOT NULL, `amountMinorUnits` INTEGER NOT NULL, `source` TEXT NOT NULL, `timestamp` INTEGER NOT NULL)")
            }
        }

        val MIGRATION_56_57 = object : Migration(56, 57) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `accounts` ADD COLUMN `last4Digits` TEXT") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `accounts` ADD COLUMN `ifscCode` TEXT") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `accounts` ADD COLUMN `branchName` TEXT") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `accounts` ADD COLUMN `websiteUrl` TEXT") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `accounts` ADD COLUMN `contactPerson` TEXT") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `accounts` ADD COLUMN `minimumBalance` REAL") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `accounts` ADD COLUMN `minimumBalanceMinorUnits` INTEGER") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `accounts` ADD COLUMN `maturityDate` TEXT") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `accounts` ADD COLUMN `bankName` TEXT") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `sms_drafts` ADD COLUMN `accountId` INTEGER") } catch (e: Exception) {}
            }
        }

        val MIGRATION_57_58 = object : Migration(57, 58) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `transaction_lines` ADD COLUMN `fdLast4` TEXT") } catch (e: Exception) {}
                try { db.execSQL("ALTER TABLE `transaction_lines` ADD COLUMN `fdMaturityDate` TEXT") } catch (e: Exception) {}
                try {
                    db.execSQL("""
                        CREATE TABLE IF NOT EXISTS `fd_clearances` (
                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            `redemptionHeaderId` INTEGER NOT NULL,
                            `creationHeaderId` INTEGER NOT NULL,
                            `amountCleared` REAL NOT NULL
                        )
                    """.trimIndent())
                } catch (e: Exception) {}
            }
        }

        val MIGRATION_58_59 = object : Migration(58, 59) {
            override fun migrate(db: SupportSQLiteDatabase) {
                
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_minor_heads_majorHeadId` ON `minor_heads` (`majorHeadId`)")
                
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_budget_categories_categoryId` ON `budget_categories` (`categoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_budget_accounts_accountId` ON `budget_accounts` (`accountId`)")
                
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_template_lines_headerId` ON `template_lines` (`headerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_template_tags_tagId` ON `template_tags` (`tagId`)")
                
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_lines_headerId` ON `transaction_lines` (`headerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_lines_accountId` ON `transaction_lines` (`accountId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_lines_categoryId` ON `transaction_lines` (`categoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_tags_tagId` ON `transaction_tags` (`tagId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_accountId` ON `transactions` (`accountId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_categoryId` ON `transactions` (`categoryId`)")
                
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_invoice_clearances_transferTransactionId` ON `invoice_clearances` (`transferTransactionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_invoice_clearances_invoiceTransactionId` ON `invoice_clearances` (`invoiceTransactionId`)")
            }
        }

        val MIGRATION_59_60 = object : Migration(59, 60) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    val cursor = db.query("PRAGMA table_info(loan_repayments)")
                    var hasNotes = false
                    val nameIndex = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        if (nameIndex != -1 && cursor.getString(nameIndex) == "notes") {
                            hasNotes = true
                            break
                        }
                    }
                    cursor.close()
                    if (!hasNotes) {
                        db.execSQL("ALTER TABLE `loan_repayments` ADD COLUMN `notes` TEXT")
                    }
                } catch (e: Exception) {
                    Log.e("AppDatabase", "Error migrating 59-60", e)
                }
            }
        }

        val MIGRATION_60_61 = object : Migration(60, 61) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `vehicles` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `estimatedMileage` REAL NOT NULL DEFAULT 0.0,
                        `regDate` TEXT NOT NULL,
                        `regExpiryDate` TEXT NOT NULL,
                        `regCertNo` TEXT,
                        `chassisNo` TEXT,
                        `engineNo` TEXT,
                        `fuelCategoryId` INTEGER,
                        `currentOdometer` REAL NOT NULL DEFAULT 0.0,
                        `fuelLeft` REAL NOT NULL DEFAULT 0.0,
                        `lastRefuelOdometer` REAL NOT NULL DEFAULT 0.0,
                        `estimatedRunCapability` REAL NOT NULL DEFAULT 0.0,
                        `mileage` REAL NOT NULL DEFAULT 0.0,
                        `editedAt` INTEGER NOT NULL DEFAULT 0,
                        `isDeleted` INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `vehicle_maintenance_activities` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `vehicleId` INTEGER NOT NULL,
                        `activityName` TEXT NOT NULL,
                        `dateTime` TEXT NOT NULL,
                        `isDirectlyUsageRelated` INTEGER NOT NULL DEFAULT 1,
                        `trackingType` TEXT,
                        `currentOdometerAtMaintenance` REAL,
                        `workKms` REAL,
                        `computedValidOdometer` REAL,
                        `workMonths` INTEGER,
                        `computedValidDate` TEXT,
                        `editedAt` INTEGER NOT NULL DEFAULT 0,
                        `isDeleted` INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(`vehicleId`) REFERENCES `vehicles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicle_maintenance_activities_vehicleId` ON `vehicle_maintenance_activities` (`vehicleId`)")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `vehicle_maintenance_transactions` (
                        `maintenanceId` INTEGER NOT NULL,
                        `transactionNumber` TEXT NOT NULL,
                        PRIMARY KEY(`maintenanceId`, `transactionNumber`),
                        FOREIGN KEY(`maintenanceId`) REFERENCES `vehicle_maintenance_activities`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicle_maintenance_transactions_transactionNumber` ON `vehicle_maintenance_transactions` (`transactionNumber`)")
            }
        }

        val MIGRATION_61_62 = object : Migration(61, 62) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `transaction_lines` ADD COLUMN `odometerValue` REAL") } catch(e: Exception) {}
                try { db.execSQL("ALTER TABLE `transaction_lines` ADD COLUMN `fuelPricePerLiter` REAL") } catch(e: Exception) {}
                try { db.execSQL("ALTER TABLE `transactions` ADD COLUMN `odometerValue` REAL") } catch(e: Exception) {}
                try { db.execSQL("ALTER TABLE `transactions` ADD COLUMN `fuelPricePerLiter` REAL") } catch(e: Exception) {}
            }
        }

        val MIGRATION_62_63 = object : Migration(62, 63) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `travel_plans` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `startDate` TEXT NOT NULL,
                        `endDate` TEXT NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `sourceDate` TEXT NOT NULL,
                        `destinationName` TEXT NOT NULL,
                        `destinationDate` TEXT NOT NULL,
                        `participants` TEXT NOT NULL,
                        `isRoundTrip` INTEGER NOT NULL DEFAULT 0,
                        `trackFuelAndOdometer` INTEGER NOT NULL DEFAULT 0,
                        `avgMileage` REAL NOT NULL DEFAULT 0.0,
                        `startOdometer` REAL NOT NULL DEFAULT 0.0,
                        `endOdometer` REAL NOT NULL DEFAULT 0.0,
                        `isCompleted` INTEGER NOT NULL DEFAULT 0,
                        `isSettled` INTEGER NOT NULL DEFAULT 0,
                        `createdDate` TEXT NOT NULL DEFAULT ''
                    )
                """.trimIndent())

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `travel_points` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `planId` INTEGER NOT NULL,
                        `pointName` TEXT NOT NULL,
                        `pointDate` TEXT NOT NULL,
                        `sequenceOrder` INTEGER NOT NULL DEFAULT 0,
                        `isReturnLeg` INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(`planId`) REFERENCES `travel_plans`(`id`) ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_points_planId` ON `travel_points` (`planId`)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `travel_checklist_items` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `planId` INTEGER NOT NULL,
                        `itemText` TEXT NOT NULL,
                        `isCompleted` INTEGER NOT NULL DEFAULT 0,
                        `responsibleParticipant` TEXT NOT NULL DEFAULT 'Self',
                        FOREIGN KEY(`planId`) REFERENCES `travel_plans`(`id`) ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_checklist_items_planId` ON `travel_checklist_items` (`planId`)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `travel_expenses` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `planId` INTEGER NOT NULL,
                        `pointId` INTEGER,
                        `date` TEXT NOT NULL,
                        `time` TEXT NOT NULL,
                        `broadCategory` TEXT NOT NULL,
                        `minorCategoryId` INTEGER,
                        `amount` REAL NOT NULL,
                        `paidBy` TEXT NOT NULL,
                        `notes` TEXT,
                        `accountId` INTEGER,
                        `merchantName` TEXT,
                        `isDiscretionary` INTEGER NOT NULL DEFAULT 0,
                        `negotiationAmountOriginal` REAL,
                        `tags` TEXT,
                        `travelLegSource` TEXT,
                        `travelLegDestination` TEXT,
                        `odometerReading` REAL,
                        `fuelPricePerLiter` REAL,
                        `mainTransactionId` INTEGER,
                        `transferTransactionIds` TEXT,
                        FOREIGN KEY(`planId`) REFERENCES `travel_plans`(`id`) ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_expenses_planId` ON `travel_expenses` (`planId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_expenses_pointId` ON `travel_expenses` (`pointId`)")
            }
        }

        val MIGRATION_64_65 = object : Migration(64, 65) {
            override fun migrate(db: SupportSQLiteDatabase) {
                fun addTextColumnIfMissing(table: String, column: String) {
                    var has = false
                    db.query("PRAGMA table_info($table)").use { c ->
                        val nameIdx = c.getColumnIndexOrThrow("name")
                        while (c.moveToNext()) if (c.getString(nameIdx) == column) { has = true; break }
                    }
                    if (!has) db.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` TEXT")
                }
                addTextColumnIfMissing("transaction_headers", "subFrequencyUnit")
                addTextColumnIfMissing("subscriptions_master", "frequencyUnit")
                addTextColumnIfMissing("transactions", "subFrequencyUnit")
                addTextColumnIfMissing("transaction_headers", "subEffectiveFrom")
            }
        }

        val MIGRATION_63_64 = object : Migration(63, 64) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE `transaction_headers` ADD COLUMN `subFrequencyUnit` TEXT DEFAULT NULL") } catch (_: Exception) {}
                try { db.execSQL("ALTER TABLE `subscriptions_master` ADD COLUMN `frequencyUnit` TEXT DEFAULT NULL") } catch (_: Exception) {}
                try { db.execSQL("ALTER TABLE `transactions` ADD COLUMN `subFrequencyUnit` TEXT DEFAULT NULL") } catch (_: Exception) {}
                
                try {
                    val cursor = db.query("PRAGMA table_info(transaction_lines)")
                    var hasIsDeleted = false
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(cursor.getColumnIndexOrThrow("name"))
                        if (name == "isDeleted") {
                            hasIsDeleted = true
                            break
                        }
                    }
                    cursor.close()

                    if (hasIsDeleted) {
                        try {
                            db.execSQL("ALTER TABLE transaction_lines DROP COLUMN isDeleted")
                        } catch (_: Exception) {
                            db.execSQL("""
                                CREATE TABLE IF NOT EXISTS `transaction_lines_temp` (
                                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                    `headerId` INTEGER NOT NULL,
                                    `accountId` INTEGER NOT NULL,
                                    `toAccountId` INTEGER,
                                    `categoryId` INTEGER,
                                    `amount` REAL NOT NULL,
                                    `amountMinorUnits` INTEGER,
                                    `amountOriginal` REAL,
                                    `amountOriginalMinorUnits` INTEGER,
                                    `currencyCode` TEXT,
                                    `amountBase` REAL,
                                    `amountBaseMinorUnits` INTEGER,
                                    `isNegotiated` INTEGER NOT NULL,
                                    `negotiationAmountOriginal` REAL,
                                    `negotiationAmountOriginalMinorUnits` INTEGER,
                                    `isDiscretionary` INTEGER NOT NULL,
                                    `note` TEXT,
                                    `tags` TEXT,
                                    `isReconciled` INTEGER NOT NULL,
                                    `reconciliationStatus` TEXT NOT NULL,
                                    `fdLast4` TEXT,
                                    `fdMaturityDate` TEXT,
                                    `odometerValue` REAL,
                                    `fuelPricePerLiter` REAL,
                                    FOREIGN KEY(`headerId`) REFERENCES `transaction_headers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                                    FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                                    FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                                )
                            """.trimIndent())
                            db.execSQL("""
                                INSERT INTO `transaction_lines_temp` (id, headerId, accountId, toAccountId, categoryId, amount, amountMinorUnits, amountOriginal, amountOriginalMinorUnits, currencyCode, amountBase, amountBaseMinorUnits, isNegotiated, negotiationAmountOriginal, negotiationAmountOriginalMinorUnits, isDiscretionary, note, tags, isReconciled, reconciliationStatus, fdLast4, fdMaturityDate, odometerValue, fuelPricePerLiter)
                                SELECT id, headerId, accountId, toAccountId, categoryId, amount, amountMinorUnits, amountOriginal, amountOriginalMinorUnits, currencyCode, amountBase, amountBaseMinorUnits, isNegotiated, negotiationAmountOriginal, negotiationAmountOriginalMinorUnits, isDiscretionary, note, tags, isReconciled, reconciliationStatus, fdLast4, fdMaturityDate, odometerValue, fuelPricePerLiter FROM transaction_lines
                            """.trimIndent())
                            db.execSQL("DROP TABLE transaction_lines")
                            db.execSQL("ALTER TABLE transaction_lines_temp RENAME TO transaction_lines")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_lines_headerId` ON `transaction_lines` (`headerId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_lines_accountId` ON `transaction_lines` (`accountId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_lines_categoryId` ON `transaction_lines` (`categoryId`)")
                        }
                    }
                } catch (_: Exception) {}
            }
        }

        fun getDatabase(context: Context, scope: CoroutineScope): AppDatabase {
            val activeProfile = DbProfileManager.getActiveProfile()
            val dbKey = activeProfile.id
            val dbFileName = if (activeProfile.id == "default") DB_NAME else activeProfile.fileName

            INSTANCES[dbKey]?.let { return it }
            if (keyNeeded.value) placeholder?.let { return it }
            return INSTANCES[dbKey] ?: synchronized(this) {
                INSTANCES[dbKey] ?: let {
                    val dbFile = context.getDatabasePath(dbFileName)
                    
                    val legacyFiles = listOf("expensesrepository", "expenses_database.ftd", "expensesrepository.ftd")
                    for (name in legacyFiles) {
                        val legacyFile = context.getDatabasePath(name)
                        if (legacyFile.exists() && EncryptionService.isValidSQLite(legacyFile) && (!dbFile.exists() || dbFile.length() < 1024)) {
                            Log.w("AppDatabase", "Found valid legacy data file '$name'. Migrating to '$dbFileName'...")
                            try {
                                if (dbFile.exists()) dbFile.delete()
                                legacyFile.renameTo(dbFile)
                                File(legacyFile.path + "-shm").renameTo(File(dbFile.path + "-shm"))
                                File(legacyFile.path + "-wal").renameTo(File(dbFile.path + "-wal"))
                                File(legacyFile.path + ".xpt").renameTo(File(dbFile.path + ".xpt"))
                                break
                            } catch (e: Exception) {
                                Log.e("AppDatabase", "Failed to migrate legacy file $name", e)
                            }
                        }
                    }

                    val encryptedFile = File(dbFile.path + ".xpt")
                    val legacyLocked = encryptedFile.exists()
                    if (legacyLocked) {
                        Log.w("AppDatabase", "Database is currently encrypted at rest (.xpt exists). Awaiting user decryption.")
                    }

                    var usePlainFallback = false
                    if (!legacyLocked) {
                        when (ensureEncryptedFile(dbFile, activeProfile.id)) {
                            FileState.CONVERSION_FAILED, FileState.KEY_UNAVAILABLE -> usePlainFallback = true
                            else -> {}
                        }
                    }

                    var key: ByteArray? = null
                    try {
                        key = DatabaseKeys.keyFor(activeProfile.id)
                    } catch (e: Exception) {
                        Log.e("AppDatabase", "Database key unavailable", e)
                    }
                    if (key == null && !legacyLocked && !usePlainFallback) {
                        keyNeeded.value = true
                        return@synchronized placeholderDatabase(context)
                    }

                    val builder: RoomDatabase.Builder<AppDatabase> = when {
                        usePlainFallback -> {
                            
                            Log.e("AppDatabase", "Opening unencrypted database because encryption migration failed")
                            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, dbFileName)
                                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                        }
                        key != null && !legacyLocked -> {
                            EncryptedDb.ensureLoaded()
                            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, dbFileName)
                                .openHelperFactory(net.zetetic.database.sqlcipher.SupportOpenHelperFactory(DatabaseKeys.passphrase(key)))
                                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                        }
                        else -> {

                            Room.inMemoryDatabaseBuilder(context.applicationContext, AppDatabase::class.java)
                        }
                    }
                    key?.fill(0)

                    val instance = builder
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_14_15_FTD, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26, MIGRATION_26_27, MIGRATION_27_28, MIGRATION_28_29, MIGRATION_29_30, MIGRATION_30_31, MIGRATION_31_32, MIGRATION_32_33, MIGRATION_33_34, MIGRATION_34_35, MIGRATION_35_36, MIGRATION_36_37, MIGRATION_37_38, MIGRATION_38_39, MIGRATION_39_40, MIGRATION_40_41, MIGRATION_41_42, MIGRATION_42_43, MIGRATION_43_44, MIGRATION_44_45, MIGRATION_45_46, MIGRATION_46_47, MIGRATION_47_48, MIGRATION_48_49, MIGRATION_49_50, MIGRATION_50_51, MIGRATION_51_52, MIGRATION_52_53, MIGRATION_53_54, MIGRATION_54_55, MIGRATION_55_56, MIGRATION_56_57, MIGRATION_57_58, MIGRATION_58_59, MIGRATION_59_60, MIGRATION_60_61, MIGRATION_61_62, MIGRATION_62_63, MIGRATION_63_64, MIGRATION_64_65)
                    .addCallback(object : RoomDatabase.Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                        }
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            try {
                                if (db.isOpen) {
                                    try { db.execSQL("PRAGMA cipher_memory_security = ON") } catch (_: Exception) {}
                                    repairLegacyData(db)
                                    populateDatabaseIfEmpty(db)
                                    try { db.execSQL("DELETE FROM goal_account_allocations WHERE goalId NOT IN (SELECT id FROM goals WHERE isDeleted = 0)") } catch (e: Exception) {}
                                    try { db.execSQL("DELETE FROM goal_rules WHERE goalId NOT IN (SELECT id FROM goals WHERE isDeleted = 0)") } catch (e: Exception) {}
                                }
                            } catch (e: Exception) {
                                Log.e("AppDatabase", "Error in onOpen callback", e)
                            }
                        }
                    })
                    .build()
                    INSTANCES[dbKey] = instance
                    instance
                }
            }
        }

        fun ensureEncryptedFile(dbFile: File, profileId: String): FileState {
            lastEncryptionFailure = null
            if (!dbFile.exists()) return FileState.NO_FILE
            if (EncryptedDb.looksEncrypted(dbFile)) return FileState.ENCRYPTED
            if (!EncryptionService.isValidSQLite(dbFile)) {
                
                Log.e("AppDatabase", "Database file on disk is corrupted or invalid. Deleting to allow clean creation...")
                EncryptedDb.deleteDbFiles(dbFile)
                return FileState.NO_FILE
            }
            
            var keyError: Exception? = null
            val key = try { DatabaseKeys.keyFor(profileId) } catch (e: Exception) { keyError = e; null }
            if (key == null) {
                val why = if (keyError != null) "key lookup failed: ${keyError.javaClass.simpleName}: ${keyError.message}"
                          else "profile is in password mode and its key is not in memory"
                lastEncryptionFailure = "Plaintext database found but no key is available to encrypt it ($why)"
                Log.e("AppDatabase", lastEncryptionFailure!!, keyError)
                return FileState.KEY_UNAVAILABLE
            }
            return try {
                sanitizeDatabaseForRoom(dbFile)
                EncryptedDb.installPlainAsEncrypted(dbFile, dbFile, key)
                Log.i("AppDatabase", "Encrypted plaintext database ${dbFile.name} with SQLCipher")
                FileState.CONVERTED
            } catch (e: Exception) {
                lastEncryptionFailure = "Encrypting the plaintext database failed: ${e.javaClass.simpleName}: ${e.message}"
                Log.e("AppDatabase", "Encryption migration failed", e)
                FileState.CONVERSION_FAILED
            } finally {
                key.fill(0)
            }
        }

        fun normalizeDateStringToIso(raw: String?): String {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return java.time.LocalDate.now().toString()
            if (s.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$"))) return s
            if (s.length > 10 && s[4] == '-' && s[7] == '-') return s.substring(0, 10)

            val datePatterns = listOf(
                "uuuu-M-d", "uuuu/M/d", "uuuu.M.d",
                "d-M-uuuu", "d/M/uuuu", "d.M.uuuu",
                "M-d-uuuu", "M/d/uuuu", "M.d.uuuu"
            )
            for (pattern in datePatterns) {
                try {
                    val formatter = java.time.format.DateTimeFormatter.ofPattern(pattern).withResolverStyle(java.time.format.ResolverStyle.STRICT)
                    val parsed = java.time.LocalDate.parse(s, formatter)
                    if (parsed.year in 1970..2100) {
                        return parsed.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE)
                    }
                } catch (_: Exception) {}
            }
            return s
        }

        fun closeDatabase(profileId: String? = null) {
            synchronized(this) {
                if (profileId != null) {
                    INSTANCES[profileId]?.let { db ->
                        try {
                            db.checkpoint()
                            db.close()
                        } catch (e: Exception) {
                            Log.e("AppDatabase", "Error during close profile $profileId", e)
                        }
                    }
                    INSTANCES.remove(profileId)
                } else {
                    INSTANCES.forEach { (id, db) ->
                        try {
                            db.checkpoint()
                            db.close()
                        } catch (e: Exception) {
                            Log.e("AppDatabase", "Error during close $id", e)
                        }
                    }
                    INSTANCES.clear()
                }
            }
        }

        private const val IDENTITY_HASH_V64 = "ec0a5276ce6779e54767e6112acb5e68"

        fun sanitizeDatabaseForRoom(dbFile: File) {
            if (!dbFile.exists() || dbFile.length() < 1024L) return
            Log.d("SanitizeDB", "Starting database sanitization for ${dbFile.absolutePath}")
            try {
                val rawDb = android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE)
                try {
                    rawDb.execSQL("PRAGMA foreign_keys=OFF;")

                    val accCursor = rawDb.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='accounts'", null)
                    val hasAccounts = accCursor.moveToFirst()
                    accCursor.close()

                    if (hasAccounts) {
                        val colCursor = rawDb.rawQuery("PRAGMA table_info(accounts)", null)
                        val accCols = mutableSetOf<String>()
                        while (colCursor.moveToNext()) {
                            accCols.add(colCursor.getString(colCursor.getColumnIndexOrThrow("name")))
                        }
                        colCursor.close()

                        val expectedAccCols = mapOf(
                            "last4Digits" to "TEXT",
                            "ifscCode" to "TEXT",
                            "branchName" to "TEXT",
                            "websiteUrl" to "TEXT",
                            "contactPerson" to "TEXT",
                            "minimumBalance" to "REAL",
                            "minimumBalanceMinorUnits" to "INTEGER",
                            "maturityDate" to "TEXT",
                            "bankName" to "TEXT",
                            "defaultDueDays" to "INTEGER",
                            "minorHeadId" to "INTEGER",
                            "creditLimit" to "REAL",
                            "creditLimitMinorUnits" to "INTEGER",
                            "billingCycleStart" to "TEXT",
                            "billingCycleEnd" to "TEXT",
                            "paymentDueDate" to "TEXT",
                            "icon" to "TEXT",
                            "isEmergencyFund" to "INTEGER NOT NULL DEFAULT 0",
                            "description" to "TEXT",
                            "openingBalanceMinorUnits" to "INTEGER",
                            "editedAt" to "INTEGER NOT NULL DEFAULT 0",
                            "isDeleted" to "INTEGER NOT NULL DEFAULT 0"
                        )

                        expectedAccCols.forEach { (colName, colType) ->
                            if (colName !in accCols) {
                                try {
                                    rawDb.execSQL("ALTER TABLE accounts ADD COLUMN `$colName` $colType")
                                    Log.d("SanitizeDB", "Added missing column '$colName' to accounts")
                                } catch (e: Exception) {
                                    Log.e("SanitizeDB", "Error adding column $colName to accounts", e)
                                }
                            }
                        }

                        try {
                            rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_accounts_name_minorHeadId` ON `accounts` (`name`, `minorHeadId`)")
                        } catch (e: Exception) {}
                    }

                    val lineCursor = rawDb.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='transaction_lines'", null)
                    val hasTxnLines = lineCursor.moveToFirst()
                    lineCursor.close()

                    if (hasTxnLines) {
                        val colCursor = rawDb.rawQuery("PRAGMA table_info(transaction_lines)", null)
                        val lineCols = mutableSetOf<String>()
                        while (colCursor.moveToNext()) {
                            lineCols.add(colCursor.getString(colCursor.getColumnIndexOrThrow("name")))
                        }
                        colCursor.close()

                        val expectedLineCols = mapOf(
                            "toAccountId" to "INTEGER",
                            "categoryId" to "INTEGER",
                            "amountMinorUnits" to "INTEGER",
                            "amountOriginal" to "REAL",
                            "amountOriginalMinorUnits" to "INTEGER",
                            "currencyCode" to "TEXT",
                            "amountBase" to "REAL",
                            "amountBaseMinorUnits" to "INTEGER",
                            "isNegotiated" to "INTEGER NOT NULL DEFAULT 0",
                            "negotiationAmountOriginal" to "REAL",
                            "negotiationAmountOriginalMinorUnits" to "INTEGER",
                            "isDiscretionary" to "INTEGER NOT NULL DEFAULT 0",
                            "fdLast4" to "TEXT",
                            "fdMaturityDate" to "TEXT",
                            "isReconciled" to "INTEGER NOT NULL DEFAULT 0",
                            "reconciliationStatus" to "TEXT NOT NULL DEFAULT 'PENDING'",
                            "tags" to "TEXT",
                            "odometerValue" to "REAL",
                            "fuelPricePerLiter" to "REAL"
                        )

                        expectedLineCols.forEach { (colName, colType) ->
                            if (colName !in lineCols) {
                                try {
                                    rawDb.execSQL("ALTER TABLE transaction_lines ADD COLUMN `$colName` $colType")
                                } catch (e: Exception) {}
                            }
                        }

                        if ("isDeleted" in lineCols) {
                            try {
                                rawDb.execSQL("ALTER TABLE transaction_lines DROP COLUMN isDeleted")
                            } catch (_: Exception) {
                                try {
                                    rawDb.execSQL("""
                                        CREATE TABLE IF NOT EXISTS `transaction_lines_temp` (
                                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                            `headerId` INTEGER NOT NULL,
                                            `accountId` INTEGER NOT NULL,
                                            `toAccountId` INTEGER,
                                            `categoryId` INTEGER,
                                            `amount` REAL NOT NULL,
                                            `amountMinorUnits` INTEGER,
                                            `amountOriginal` REAL,
                                            `amountOriginalMinorUnits` INTEGER,
                                            `currencyCode` TEXT,
                                            `amountBase` REAL,
                                            `amountBaseMinorUnits` INTEGER,
                                            `isNegotiated` INTEGER NOT NULL,
                                            `negotiationAmountOriginal` REAL,
                                            `negotiationAmountOriginalMinorUnits` INTEGER,
                                            `isDiscretionary` INTEGER NOT NULL,
                                            `note` TEXT,
                                            `tags` TEXT,
                                            `isReconciled` INTEGER NOT NULL,
                                            `reconciliationStatus` TEXT NOT NULL,
                                            `fdLast4` TEXT,
                                            `fdMaturityDate` TEXT,
                                            `odometerValue` REAL,
                                            `fuelPricePerLiter` REAL,
                                            FOREIGN KEY(`headerId`) REFERENCES `transaction_headers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                                            FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                                            FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                                        )
                                    """.trimIndent())
                                    rawDb.execSQL("""
                                        INSERT INTO `transaction_lines_temp` (id, headerId, accountId, toAccountId, categoryId, amount, amountMinorUnits, amountOriginal, amountOriginalMinorUnits, currencyCode, amountBase, amountBaseMinorUnits, isNegotiated, negotiationAmountOriginal, negotiationAmountOriginalMinorUnits, isDiscretionary, note, tags, isReconciled, reconciliationStatus, fdLast4, fdMaturityDate, odometerValue, fuelPricePerLiter)
                                        SELECT id, headerId, accountId, toAccountId, categoryId, amount, amountMinorUnits, amountOriginal, amountOriginalMinorUnits, currencyCode, amountBase, amountBaseMinorUnits, isNegotiated, negotiationAmountOriginal, negotiationAmountOriginalMinorUnits, isDiscretionary, note, tags, isReconciled, reconciliationStatus, fdLast4, fdMaturityDate, odometerValue, fuelPricePerLiter FROM transaction_lines
                                    """.trimIndent())
                                    rawDb.execSQL("DROP TABLE transaction_lines")
                                    rawDb.execSQL("ALTER TABLE transaction_lines_temp RENAME TO transaction_lines")
                                    rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_lines_headerId` ON `transaction_lines` (`headerId`)")
                                    rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_lines_accountId` ON `transaction_lines` (`accountId`)")
                                    rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_lines_categoryId` ON `transaction_lines` (`categoryId`)")
                                } catch (ex: Exception) {
                                    Log.e("SanitizeDB", "Error stripping isDeleted from transaction_lines", ex)
                                }
                            }
                        }
                    }

                    val legacyTxnCursor = rawDb.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='transactions'", null)
                    val hasLegacyTxns = legacyTxnCursor.moveToFirst()
                    legacyTxnCursor.close()

                    if (hasLegacyTxns) {
                        val colCursor = rawDb.rawQuery("PRAGMA table_info(transactions)", null)
                        val txnCols = mutableSetOf<String>()
                        while (colCursor.moveToNext()) {
                            txnCols.add(colCursor.getString(colCursor.getColumnIndexOrThrow("name")))
                        }
                        colCursor.close()

                        val expectedTxnCols = mapOf(
                            "odometerValue" to "REAL",
                            "fuelPricePerLiter" to "REAL"
                        )

                        expectedTxnCols.forEach { (colName, colType) ->
                            if (colName !in txnCols) {
                                try {
                                    rawDb.execSQL("ALTER TABLE transactions ADD COLUMN `$colName` $colType")
                                } catch (e: Exception) {}
                            }
                        }
                    }

                    val headerCursor = rawDb.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='transaction_headers'", null)
                    val hasHeaders = headerCursor.moveToFirst()
                    headerCursor.close()

                    if (hasHeaders) {
                        val colCursor = rawDb.rawQuery("PRAGMA table_info(transaction_headers)", null)
                        val headerCols = mutableSetOf<String>()
                        while (colCursor.moveToNext()) {
                            headerCols.add(colCursor.getString(colCursor.getColumnIndexOrThrow("name")))
                        }
                        colCursor.close()

                        val expectedHeaderCols = mapOf(
                            "partyId" to "INTEGER",
                            "toPartyId" to "INTEGER",
                            "subName" to "TEXT",
                            "subFrequency" to "INTEGER",
                            "merchantName" to "TEXT",
                            "invoiceNumber" to "TEXT",
                            "dueDays" to "INTEGER",
                            "editedAt" to "INTEGER NOT NULL DEFAULT 0",
                            "isDeleted" to "INTEGER NOT NULL DEFAULT 0"
                        )

                        expectedHeaderCols.forEach { (colName, colType) ->
                            if (colName !in headerCols) {
                                try {
                                    rawDb.execSQL("ALTER TABLE transaction_headers ADD COLUMN `$colName` $colType")
                                } catch (e: Exception) {}
                            }
                        }

                        if ("goalId" in headerCols) {
                            Log.w("SanitizeDB", "Removing extraneous 'goalId' column from transaction_headers...")
                            try {
                                rawDb.execSQL("ALTER TABLE transaction_headers DROP COLUMN `goalId`")
                                Log.d("SanitizeDB", "Successfully dropped 'goalId' from transaction_headers")
                            } catch (e: Exception) {
                                Log.w("SanitizeDB", "DROP COLUMN failed, re-creating transaction_headers table...", e)
                                rawDb.execSQL("PRAGMA foreign_keys=OFF;")
                                rawDb.beginTransaction()
                                try {
                                    rawDb.execSQL("""
                                        CREATE TABLE transaction_headers_fixed (
                                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                            transactionNumber TEXT NOT NULL,
                                            date TEXT NOT NULL,
                                            time TEXT NOT NULL,
                                            note TEXT,
                                            partyId INTEGER,
                                            toPartyId INTEGER,
                                            subName TEXT,
                                            subFrequency INTEGER,
                                            merchantName TEXT,
                                            invoiceNumber TEXT,
                                            dueDays INTEGER,
                                            editedAt INTEGER NOT NULL,
                                            isDeleted INTEGER NOT NULL
                                        )
                                    """)
                                    rawDb.execSQL("""
                                        INSERT INTO transaction_headers_fixed (
                                            id, transactionNumber, date, time, note, partyId, toPartyId, subName, subFrequency, merchantName, invoiceNumber, dueDays, editedAt, isDeleted
                                        ) SELECT 
                                            id, transactionNumber, date, time, note, partyId, toPartyId, subName, subFrequency, merchantName, invoiceNumber, dueDays, editedAt, isDeleted
                                        FROM transaction_headers
                                    """)
                                    rawDb.execSQL("DROP TABLE transaction_headers")
                                    rawDb.execSQL("ALTER TABLE transaction_headers_fixed RENAME TO transaction_headers")
                                    rawDb.setTransactionSuccessful()
                                } finally {
                                    rawDb.endTransaction()
                                    rawDb.execSQL("PRAGMA foreign_keys=ON;")
                                }
                            }
                        }

                        try {
                            rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_transaction_headers_transactionNumber` ON `transaction_headers` (`transactionNumber`)")
                        } catch (e: Exception) {}

                        try {
                            rawDb.execSQL("UPDATE transaction_headers SET date = SUBSTR(date, 1, 10) WHERE LENGTH(date) > 10")
                        } catch (e: Exception) {}
                    }

                    rawDb.execSQL("""
                        CREATE TABLE IF NOT EXISTS `fd_clearances` (
                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            `redemptionHeaderId` INTEGER NOT NULL,
                            `creationHeaderId` INTEGER NOT NULL,
                            `amountCleared` REAL NOT NULL
                        )
                    """)

                    try { rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_major_heads_name` ON `major_heads` (`name`)") } catch(e: Exception) {}
                    try { rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_minor_heads_name_majorHeadId` ON `minor_heads` (`name`, `majorHeadId`)") } catch(e: Exception) {}
                    try { rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_name_type` ON `categories` (`name`, `type`)") } catch(e: Exception) {}
                    try { rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_name` ON `tags` (`name`)") } catch(e: Exception) {}

                    val loansCursor = rawDb.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='loans'", null)
                    val hasLoans = loansCursor.moveToFirst()
                    loansCursor.close()

                    if (hasLoans) {
                        val colCursor = rawDb.rawQuery("PRAGMA table_info(loans)", null)
                        var hasTotalPeriods = false
                        val oldCols = mutableSetOf<String>()
                        while (colCursor.moveToNext()) {
                            val colName = colCursor.getString(colCursor.getColumnIndexOrThrow("name"))
                            oldCols.add(colName)
                            if (colName.equals("totalPeriods", true)) {
                                hasTotalPeriods = true
                            }
                        }
                        colCursor.close()

                        if (hasTotalPeriods) {
                            Log.w("SanitizeDB", "Legacy 'totalPeriods' column found in loans table. Re-creating loans table for Room compatibility...")
                            rawDb.execSQL("PRAGMA foreign_keys=OFF;")
                            rawDb.beginTransaction()
                            try {
                                rawDb.execSQL("""
                                    CREATE TABLE loans_fixed (
                                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                        name TEXT NOT NULL,
                                        loanType TEXT NOT NULL,
                                        principalAmount REAL NOT NULL,
                                        principalAmountMinorUnits INTEGER,
                                        interestRateAnnual REAL NOT NULL,
                                        frequency TEXT NOT NULL,
                                        periodsTotal INTEGER NOT NULL,
                                        disbursementDate INTEGER NOT NULL,
                                        firstRepaymentDate INTEGER NOT NULL,
                                        installmentAmount REAL NOT NULL,
                                        installmentAmountMinorUnits INTEGER,
                                        totalInterestPaid REAL NOT NULL,
                                        totalInterestPaidMinorUnits INTEGER,
                                        totalPrincipalRepaid REAL NOT NULL,
                                        totalPrincipalRepaidMinorUnits INTEGER,
                                        outstandingBalance REAL NOT NULL,
                                        outstandingBalanceMinorUnits INTEGER,
                                        accountId INTEGER NOT NULL,
                                        partyId INTEGER NOT NULL,
                                        nextDueDate INTEGER NOT NULL,
                                        isClosed INTEGER NOT NULL,
                                        periodsPassed INTEGER NOT NULL,
                                        gapMethod TEXT NOT NULL,
                                        gapInterest REAL NOT NULL,
                                        gapInterestMinorUnits INTEGER,
                                        isActualEmiDifferent INTEGER NOT NULL,
                                        actualRepaymentAmount REAL NOT NULL,
                                        actualRepaymentAmountMinorUnits INTEGER,
                                        isAutoRecordEnabled INTEGER NOT NULL,
                                        sourceAccountId INTEGER,
                                        isUpdateBank INTEGER NOT NULL,
                                        tags TEXT,
                                        notes TEXT,
                                        editedAt INTEGER NOT NULL,
                                        isDeleted INTEGER NOT NULL
                                    )
                                """)

                                val nameExpr = if ("name" in oldCols) "COALESCE(name, '')" else "''"
                                val loanTypeExpr = if ("loanType" in oldCols) "COALESCE(loanType, 'BORROWING')" else "'BORROWING'"
                                val principalAmtExpr = if ("principalAmount" in oldCols) "COALESCE(principalAmount, 0.0)" else "0.0"
                                val principalAmtMinorExpr = if ("principalAmountMinorUnits" in oldCols) "principalAmountMinorUnits" else "NULL"
                                val interestRateExpr = if ("interestRateAnnual" in oldCols) "COALESCE(interestRateAnnual, 0.0)" else "0.0"
                                val frequencyExpr = if ("frequency" in oldCols) "COALESCE(frequency, 'MONTHLY')" else "'MONTHLY'"
                                val periodsTotalExpr = when {
                                    "periodsTotal" in oldCols -> "COALESCE(periodsTotal, 0)"
                                    "totalPeriods" in oldCols -> "COALESCE(totalPeriods, 0)"
                                    else -> "0"
                                }
                                val disburseDateExpr = if ("disbursementDate" in oldCols) "COALESCE(disbursementDate, 0)" else "0"
                                val firstRepayExpr = if ("firstRepaymentDate" in oldCols) "COALESCE(firstRepaymentDate, 0)" else "0"
                                val installmentAmtExpr = if ("installmentAmount" in oldCols) "COALESCE(installmentAmount, 0.0)" else "0.0"
                                val installmentAmtMinorExpr = if ("installmentAmountMinorUnits" in oldCols) "installmentAmountMinorUnits" else "NULL"
                                val totalIntPaidExpr = if ("totalInterestPaid" in oldCols) "COALESCE(totalInterestPaid, 0.0)" else "0.0"
                                val totalIntPaidMinorExpr = if ("totalInterestPaidMinorUnits" in oldCols) "totalInterestPaidMinorUnits" else "NULL"
                                val totalPrinRepaidExpr = if ("totalPrincipalRepaid" in oldCols) "COALESCE(totalPrincipalRepaid, 0.0)" else "0.0"
                                val totalPrinRepaidMinorExpr = if ("totalPrincipalRepaidMinorUnits" in oldCols) "totalPrincipalRepaidMinorUnits" else "NULL"
                                val outBalExpr = if ("outstandingBalance" in oldCols) "COALESCE(outstandingBalance, 0.0)" else "0.0"
                                val outBalMinorExpr = if ("outstandingBalanceMinorUnits" in oldCols) "outstandingBalanceMinorUnits" else "NULL"
                                val accIdExpr = if ("accountId" in oldCols) "COALESCE(accountId, 0)" else "0"
                                val partyIdExpr = if ("partyId" in oldCols) "COALESCE(partyId, 0)" else "0"
                                val nextDueDateExpr = if ("nextDueDate" in oldCols) "COALESCE(nextDueDate, 0)" else "0"
                                val isClosedExpr = if ("isClosed" in oldCols) "COALESCE(isClosed, 0)" else "0"
                                val periodsPassedExpr = if ("periodsPassed" in oldCols) "COALESCE(periodsPassed, 0)" else "0"
                                val gapMethodExpr = if ("gapMethod" in oldCols) "COALESCE(gapMethod, 'DAYS')" else "'DAYS'"
                                val gapInterestExpr = if ("gapInterest" in oldCols) "COALESCE(gapInterest, 0.0)" else "0.0"
                                val gapInterestMinorExpr = if ("gapInterestMinorUnits" in oldCols) "gapInterestMinorUnits" else "NULL"
                                val isActualEmiDiffExpr = if ("isActualEmiDifferent" in oldCols) "COALESCE(isActualEmiDifferent, 0)" else "0"
                                val actualRepayAmtExpr = if ("actualRepaymentAmount" in oldCols) "COALESCE(actualRepaymentAmount, 0.0)" else "0.0"
                                val actualRepayAmtMinorExpr = if ("actualRepaymentAmountMinorUnits" in oldCols) "actualRepaymentAmountMinorUnits" else "NULL"
                                val isAutoRecordExpr = if ("isAutoRecordEnabled" in oldCols) "COALESCE(isAutoRecordEnabled, 0)" else "0"
                                val sourceAccIdExpr = if ("sourceAccountId" in oldCols) "sourceAccountId" else "NULL"
                                val isUpdateBankExpr = if ("isUpdateBank" in oldCols) "COALESCE(isUpdateBank, 1)" else "1"
                                val tagsExpr = if ("tags" in oldCols) "tags" else "NULL"
                                val notesExpr = if ("notes" in oldCols) "notes" else "NULL"
                                val editedAtExpr = if ("editedAt" in oldCols) "COALESCE(editedAt, 0)" else "0"
                                val isDeletedExpr = if ("isDeleted" in oldCols) "COALESCE(isDeleted, 0)" else "0"

                                rawDb.execSQL("""
                                    INSERT INTO loans_fixed (
                                        name, loanType, principalAmount, principalAmountMinorUnits, interestRateAnnual, frequency, periodsTotal, disbursementDate, firstRepaymentDate, installmentAmount, installmentAmountMinorUnits, totalInterestPaid, totalInterestPaidMinorUnits, totalPrincipalRepaid, totalPrincipalRepaidMinorUnits, outstandingBalance, outstandingBalanceMinorUnits, accountId, partyId, nextDueDate, isClosed, periodsPassed, gapMethod, gapInterest, gapInterestMinorUnits, isActualEmiDifferent, actualRepaymentAmount, actualRepaymentAmountMinorUnits, isAutoRecordEnabled, sourceAccountId, isUpdateBank, tags, notes, editedAt, isDeleted
                                    ) SELECT 
                                        $nameExpr, $loanTypeExpr, $principalAmtExpr, $principalAmtMinorExpr, $interestRateExpr, $frequencyExpr, $periodsTotalExpr, $disburseDateExpr, $firstRepayExpr, $installmentAmtExpr, $installmentAmtMinorExpr, $totalIntPaidExpr, $totalIntPaidMinorExpr, $totalPrinRepaidExpr, $totalPrinRepaidMinorExpr, $outBalExpr, $outBalMinorExpr, $accIdExpr, $partyIdExpr, $nextDueDateExpr, $isClosedExpr, $periodsPassedExpr, $gapMethodExpr, $gapInterestExpr, $gapInterestMinorExpr, $isActualEmiDiffExpr, $actualRepayAmtExpr, $actualRepayAmtMinorExpr, $isAutoRecordExpr, $sourceAccIdExpr, $isUpdateBankExpr, $tagsExpr, $notesExpr, $editedAtExpr, $isDeletedExpr 
                                    FROM loans
                                """)

                                rawDb.execSQL("DROP TABLE loans")
                                rawDb.execSQL("ALTER TABLE loans_fixed RENAME TO loans")

                                rawDb.setTransactionSuccessful()
                            } finally {
                                rawDb.endTransaction()
                                rawDb.execSQL("PRAGMA foreign_keys=ON;")
                            }
                        }
                    }

                    val lrCursor = rawDb.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='loan_repayments'", null)
                    val hasLr = lrCursor.moveToFirst()
                    lrCursor.close()

                    if (hasLr) {
                        val colCursor = rawDb.rawQuery("PRAGMA table_info(loan_repayments)", null)
                        val lrCols = mutableSetOf<String>()
                        while (colCursor.moveToNext()) {
                            lrCols.add(colCursor.getString(colCursor.getColumnIndexOrThrow("name")))
                        }
                        colCursor.close()

                        if ("notes" !in lrCols) {
                            try {
                                rawDb.execSQL("ALTER TABLE loan_repayments ADD COLUMN `notes` TEXT")
                                Log.d("SanitizeDB", "Added missing column 'notes' to loan_repayments")
                            } catch (e: Exception) {
                                Log.e("SanitizeDB", "Error adding notes column to loan_repayments", e)
                            }
                        }
                    }

                    try {
                        rawDb.execSQL("""
                            CREATE TABLE IF NOT EXISTS `vehicles` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `name` TEXT NOT NULL,
                                `estimatedMileage` REAL NOT NULL DEFAULT 0.0,
                                `regDate` TEXT NOT NULL,
                                `regExpiryDate` TEXT NOT NULL,
                                `regCertNo` TEXT,
                                `chassisNo` TEXT,
                                `engineNo` TEXT,
                                `fuelCategoryId` INTEGER,
                                `currentOdometer` REAL NOT NULL DEFAULT 0.0,
                                `fuelLeft` REAL NOT NULL DEFAULT 0.0,
                                `lastRefuelOdometer` REAL NOT NULL DEFAULT 0.0,
                                `estimatedRunCapability` REAL NOT NULL DEFAULT 0.0,
                                `mileage` REAL NOT NULL DEFAULT 0.0,
                                `editedAt` INTEGER NOT NULL DEFAULT 0,
                                `isDeleted` INTEGER NOT NULL DEFAULT 0
                            )
                        """)
                        rawDb.execSQL("""
                            CREATE TABLE IF NOT EXISTS `vehicle_maintenance_activities` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `vehicleId` INTEGER NOT NULL,
                                `activityName` TEXT NOT NULL,
                                `dateTime` TEXT NOT NULL,
                                `isDirectlyUsageRelated` INTEGER NOT NULL DEFAULT 1,
                                `trackingType` TEXT,
                                `currentOdometerAtMaintenance` REAL,
                                `workKms` REAL,
                                `computedValidOdometer` REAL,
                                `workMonths` INTEGER,
                                `computedValidDate` TEXT,
                                `editedAt` INTEGER NOT NULL DEFAULT 0,
                                `isDeleted` INTEGER NOT NULL DEFAULT 0,
                                FOREIGN KEY(`vehicleId`) REFERENCES `vehicles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                            )
                        """)
                        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicle_maintenance_activities_vehicleId` ON `vehicle_maintenance_activities` (`vehicleId`)")
                        rawDb.execSQL("""
                            CREATE TABLE IF NOT EXISTS `vehicle_maintenance_transactions` (
                                `maintenanceId` INTEGER NOT NULL,
                                `transactionNumber` TEXT NOT NULL,
                                PRIMARY KEY(`maintenanceId`, `transactionNumber`),
                                FOREIGN KEY(`maintenanceId`) REFERENCES `vehicle_maintenance_activities`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                            )
                        """)
                        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicle_maintenance_transactions_transactionNumber` ON `vehicle_maintenance_transactions` (`transactionNumber`)")

                        rawDb.execSQL("""
                            CREATE TABLE IF NOT EXISTS `travel_plans` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `name` TEXT NOT NULL,
                                `startDate` TEXT NOT NULL,
                                `endDate` TEXT NOT NULL,
                                `sourceName` TEXT NOT NULL,
                                `sourceDate` TEXT NOT NULL,
                                `destinationName` TEXT NOT NULL,
                                `destinationDate` TEXT NOT NULL,
                                `participants` TEXT NOT NULL,
                                `isRoundTrip` INTEGER NOT NULL DEFAULT 0,
                                `trackFuelAndOdometer` INTEGER NOT NULL DEFAULT 0,
                                `avgMileage` REAL NOT NULL DEFAULT 0.0,
                                `startOdometer` REAL NOT NULL DEFAULT 0.0,
                                `endOdometer` REAL NOT NULL DEFAULT 0.0,
                                `isCompleted` INTEGER NOT NULL DEFAULT 0,
                                `isSettled` INTEGER NOT NULL DEFAULT 0,
                                `createdDate` TEXT NOT NULL DEFAULT ''
                            )
                        """.trimIndent())

                        rawDb.execSQL("""
                            CREATE TABLE IF NOT EXISTS `travel_points` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `planId` INTEGER NOT NULL,
                                `pointName` TEXT NOT NULL,
                                `pointDate` TEXT NOT NULL,
                                `sequenceOrder` INTEGER NOT NULL DEFAULT 0,
                                `isReturnLeg` INTEGER NOT NULL DEFAULT 0,
                                FOREIGN KEY(`planId`) REFERENCES `travel_plans`(`id`) ON DELETE CASCADE
                            )
                        """.trimIndent())
                        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_points_planId` ON `travel_points` (`planId`)")

                        rawDb.execSQL("""
                            CREATE TABLE IF NOT EXISTS `travel_checklist_items` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `planId` INTEGER NOT NULL,
                                `itemText` TEXT NOT NULL,
                                `isCompleted` INTEGER NOT NULL DEFAULT 0,
                                `responsibleParticipant` TEXT NOT NULL DEFAULT 'Self',
                                FOREIGN KEY(`planId`) REFERENCES `travel_plans`(`id`) ON DELETE CASCADE
                            )
                        """.trimIndent())
                        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_checklist_items_planId` ON `travel_checklist_items` (`planId`)")

                        rawDb.execSQL("""
                            CREATE TABLE IF NOT EXISTS `travel_expenses` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `planId` INTEGER NOT NULL,
                                `pointId` INTEGER,
                                `date` TEXT NOT NULL,
                                `time` TEXT NOT NULL,
                                `broadCategory` TEXT NOT NULL,
                                `minorCategoryId` INTEGER,
                                `amount` REAL NOT NULL,
                                `paidBy` TEXT NOT NULL,
                                `notes` TEXT,
                                `accountId` INTEGER,
                                `merchantName` TEXT,
                                `isDiscretionary` INTEGER NOT NULL DEFAULT 0,
                                `negotiationAmountOriginal` REAL,
                                `tags` TEXT,
                                `travelLegSource` TEXT,
                                `travelLegDestination` TEXT,
                                `odometerReading` REAL,
                                `fuelPricePerLiter` REAL,
                                `mainTransactionId` INTEGER,
                                `transferTransactionIds` TEXT,
                                FOREIGN KEY(`planId`) REFERENCES `travel_plans`(`id`) ON DELETE CASCADE
                            )
                        """.trimIndent())
                        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_expenses_planId` ON `travel_expenses` (`planId`)")
                        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_expenses_pointId` ON `travel_expenses` (`pointId`)")

                        if (rawDb.version <= 64) {
                            rawDb.execSQL("CREATE TABLE IF NOT EXISTS `room_master_table` (`id` INTEGER PRIMARY KEY, `identity_hash` TEXT)")
                            rawDb.execSQL("INSERT OR REPLACE INTO `room_master_table` (`id`, `identity_hash`) VALUES (42, '$IDENTITY_HASH_V64')")
                        } else {
                            val wrongHash = try {
                                rawDb.rawQuery("SELECT 1 FROM room_master_table WHERE identity_hash = ?", arrayOf(IDENTITY_HASH_V64)).use { it.moveToFirst() }
                            } catch (_: Exception) { false }
                            if (wrongHash) rawDb.execSQL("DROP TABLE room_master_table")
                        }
                    } catch (e: Exception) {
                        Log.e("SanitizeDB", "Error updating vehicle / travel tables / room_master_table identity hash", e)
                    }

                    try {
                        rawDb.execSQL("UPDATE transaction_lines SET amountMinorUnits = CAST(ROUND(amount * 100) AS INTEGER) WHERE (amountMinorUnits IS NULL OR amountMinorUnits = 0) AND amount IS NOT NULL AND amount > 0")
                        rawDb.execSQL("UPDATE transaction_lines SET amountBase = COALESCE(amountBase, amount), amountBaseMinorUnits = COALESCE(amountBaseMinorUnits, amountMinorUnits, CAST(ROUND(COALESCE(amountBase, amount, 0.0) * 100) AS INTEGER)), amountOriginal = COALESCE(amountOriginal, amount), amountOriginalMinorUnits = COALESCE(amountOriginalMinorUnits, amountMinorUnits, CAST(ROUND(COALESCE(amountOriginal, amount, 0.0) * 100) AS INTEGER)), currencyCode = COALESCE(currencyCode, '" + legacyBaseCurrency() + "'), isReconciled = COALESCE(isReconciled, 0), reconciliationStatus = COALESCE(reconciliationStatus, 'PENDING') WHERE amountBase IS NULL OR reconciliationStatus IS NULL")
                        rawDb.execSQL("UPDATE transaction_headers SET isDeleted = COALESCE(isDeleted, 0), editedAt = COALESCE(editedAt, 0) WHERE isDeleted IS NULL OR editedAt IS NULL")
                        rawDb.execSQL("UPDATE accounts SET openingBalanceMinorUnits = CAST(ROUND(openingBalance * 100) AS INTEGER) WHERE (openingBalanceMinorUnits IS NULL OR openingBalanceMinorUnits = 0) AND openingBalance IS NOT NULL AND openingBalance != 0")
                        rawDb.execSQL("UPDATE parties SET openingBalanceMinorUnits = CAST(ROUND(openingBalance * 100) AS INTEGER) WHERE (openingBalanceMinorUnits IS NULL OR openingBalanceMinorUnits = 0) AND openingBalance IS NOT NULL AND openingBalance != 0")
                    } catch (e: Exception) {
                        Log.e("SanitizeDB", "Error backfilling legacy line/header data", e)
                    }

                    try {
                        val cursor = rawDb.rawQuery("SELECT id, date FROM transaction_headers", null)
                        val updates = mutableListOf<Pair<Long, String>>()
                        val idIdx = cursor.getColumnIndex("id")
                        val dateIdx = cursor.getColumnIndex("date")
                        if (idIdx != -1 && dateIdx != -1) {
                            while (cursor.moveToNext()) {
                                val id = cursor.getLong(idIdx)
                                val rawDate = cursor.getString(dateIdx)
                                if (!rawDate.isNullOrBlank()) {
                                    val norm = normalizeDateStringToIso(rawDate)
                                    if (norm != rawDate) updates.add(id to norm)
                                }
                            }
                        }
                        cursor.close()
                        if (updates.isNotEmpty()) {
                            rawDb.beginTransaction()
                            try {
                                val stmt = rawDb.compileStatement("UPDATE transaction_headers SET date = ? WHERE id = ?")
                                updates.forEach { (id, normDate) ->
                                    stmt.bindString(1, normDate)
                                    stmt.bindLong(2, id)
                                    stmt.execute()
                                    stmt.clearBindings()
                                }
                                rawDb.setTransactionSuccessful()
                            } finally {
                                rawDb.endTransaction()
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("SanitizeDB", "Error normalizing dates in transaction_headers", e)
                    }

                    val verCursor = rawDb.rawQuery("PRAGMA user_version", null)
                    var currVer = 0
                    if (verCursor.moveToFirst()) {
                        currVer = verCursor.getInt(0)
                    }
                    verCursor.close()
                    if (currVer < 64) {
                        rawDb.execSQL("PRAGMA user_version = 64;")
                    }
                } finally {
                    rawDb.close()
                }
            } catch (e: Exception) {
                Log.e("AppDatabase", "Error sanitizing database for Room", e)
            }
        }

        private fun legacyBaseCurrency(): String =
            (runCatching { EncryptedPrefsHelper.getString("base_currency", null) }.getOrNull() ?: "INR")
                .uppercase().takeIf { Regex("[A-Z]{3}").matches(it) } ?: "INR"

        private fun repairLegacyData(db: SupportSQLiteDatabase) {
            if (!db.isOpen) return
            try {
                try { db.execSQL("ALTER TABLE transaction_headers ADD COLUMN subFrequencyUnit TEXT DEFAULT NULL") } catch (_: Exception) {}
                try { db.execSQL("ALTER TABLE transaction_headers ADD COLUMN subEffectiveFrom TEXT") } catch (_: Exception) {}
                try { db.execSQL("ALTER TABLE subscriptions_master ADD COLUMN frequencyUnit TEXT DEFAULT NULL") } catch (_: Exception) {}
                db.execSQL("UPDATE transaction_lines SET amountMinorUnits = CAST(ROUND(amount * 100) AS INTEGER) WHERE (amountMinorUnits IS NULL OR amountMinorUnits = 0) AND amount IS NOT NULL AND amount > 0")
                db.execSQL("UPDATE transaction_lines SET amountBase = COALESCE(amountBase, amount), amountBaseMinorUnits = COALESCE(amountBaseMinorUnits, amountMinorUnits, CAST(ROUND(COALESCE(amountBase, amount, 0.0) * 100) AS INTEGER)), amountOriginal = COALESCE(amountOriginal, amount), amountOriginalMinorUnits = COALESCE(amountOriginalMinorUnits, amountMinorUnits, CAST(ROUND(COALESCE(amountOriginal, amount, 0.0) * 100) AS INTEGER)), currencyCode = COALESCE(currencyCode, '" + legacyBaseCurrency() + "'), isReconciled = COALESCE(isReconciled, 0), reconciliationStatus = COALESCE(reconciliationStatus, 'PENDING') WHERE amountBase IS NULL OR reconciliationStatus IS NULL")
                db.execSQL("UPDATE transaction_headers SET isDeleted = COALESCE(isDeleted, 0), editedAt = COALESCE(editedAt, 0) WHERE isDeleted IS NULL OR editedAt IS NULL")
                db.execSQL("UPDATE accounts SET openingBalanceMinorUnits = CAST(ROUND(openingBalance * 100) AS INTEGER) WHERE (openingBalanceMinorUnits IS NULL OR openingBalanceMinorUnits = 0) AND openingBalance IS NOT NULL AND openingBalance != 0")
                db.execSQL("UPDATE parties SET openingBalanceMinorUnits = CAST(ROUND(openingBalance * 100) AS INTEGER) WHERE (openingBalanceMinorUnits IS NULL OR openingBalanceMinorUnits = 0) AND openingBalance IS NOT NULL AND openingBalance != 0")
                try {
                    val cursor = db.query("PRAGMA table_info(transaction_lines)")
                    var hasIsDeleted = false
                    while (cursor.moveToNext()) {
                        val colName = cursor.getString(cursor.getColumnIndexOrThrow("name"))
                        if (colName == "isDeleted") {
                            hasIsDeleted = true
                            break
                        }
                    }
                    cursor.close()

                    if (hasIsDeleted) {
                        try {
                            db.execSQL("ALTER TABLE transaction_lines DROP COLUMN isDeleted")
                        } catch (_: Exception) {
                            db.execSQL("""
                                CREATE TABLE IF NOT EXISTS `transaction_lines_temp` (
                                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                    `headerId` INTEGER NOT NULL,
                                    `accountId` INTEGER NOT NULL,
                                    `toAccountId` INTEGER,
                                    `categoryId` INTEGER,
                                    `amount` REAL NOT NULL,
                                    `amountMinorUnits` INTEGER,
                                    `amountOriginal` REAL,
                                    `amountOriginalMinorUnits` INTEGER,
                                    `currencyCode` TEXT,
                                    `amountBase` REAL,
                                    `amountBaseMinorUnits` INTEGER,
                                    `isNegotiated` INTEGER NOT NULL,
                                    `negotiationAmountOriginal` REAL,
                                    `negotiationAmountOriginalMinorUnits` INTEGER,
                                    `isDiscretionary` INTEGER NOT NULL,
                                    `note` TEXT,
                                    `tags` TEXT,
                                    `isReconciled` INTEGER NOT NULL,
                                    `reconciliationStatus` TEXT NOT NULL,
                                    `fdLast4` TEXT,
                                    `fdMaturityDate` TEXT,
                                    `odometerValue` REAL,
                                    `fuelPricePerLiter` REAL,
                                    FOREIGN KEY(`headerId`) REFERENCES `transaction_headers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                                    FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                                    FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                                )
                            """.trimIndent())
                            db.execSQL("""
                                INSERT INTO `transaction_lines_temp` (id, headerId, accountId, toAccountId, categoryId, amount, amountMinorUnits, amountOriginal, amountOriginalMinorUnits, currencyCode, amountBase, amountBaseMinorUnits, isNegotiated, negotiationAmountOriginal, negotiationAmountOriginalMinorUnits, isDiscretionary, note, tags, isReconciled, reconciliationStatus, fdLast4, fdMaturityDate, odometerValue, fuelPricePerLiter)
                                SELECT id, headerId, accountId, toAccountId, categoryId, amount, amountMinorUnits, amountOriginal, amountOriginalMinorUnits, currencyCode, amountBase, amountBaseMinorUnits, isNegotiated, negotiationAmountOriginal, negotiationAmountOriginalMinorUnits, isDiscretionary, note, tags, isReconciled, reconciliationStatus, fdLast4, fdMaturityDate, odometerValue, fuelPricePerLiter FROM transaction_lines
                            """.trimIndent())
                            db.execSQL("DROP TABLE transaction_lines")
                            db.execSQL("ALTER TABLE transaction_lines_temp RENAME TO transaction_lines")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_lines_headerId` ON `transaction_lines` (`headerId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_lines_accountId` ON `transaction_lines` (`accountId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_lines_categoryId` ON `transaction_lines` (`categoryId`)")
                        }
                    }
                } catch (_: Exception) {}
            } catch (e: Exception) {
                Log.e("AppDatabase", "Error during data repair backfill", e)
            }
            try {
                db.execSQL("ALTER TABLE `transaction_lines` ADD COLUMN `fdLast4` TEXT")
            } catch (e: Exception) {}
            try {
                db.execSQL("ALTER TABLE `transaction_lines` ADD COLUMN `fdMaturityDate` TEXT")
            } catch (e: Exception) {}
            try {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `fd_clearances` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `redemptionHeaderId` INTEGER NOT NULL,
                        `creationHeaderId` INTEGER NOT NULL,
                        `amountCleared` REAL NOT NULL
                    )
                """.trimIndent())
            } catch (e: Exception) {}
            try {
                val now = System.currentTimeMillis()
                
                val accountCountCursor = db.query("SELECT COUNT(*) FROM accounts")
                accountCountCursor.moveToFirst()
                val accountCount = accountCountCursor.getInt(0)
                accountCountCursor.close()

                if (accountCount == 0) {
                     val legacyAccCheck = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('accounts_old', 'Accounts')")
                     if (legacyAccCheck.count > 0) {
                         legacyAccCheck.moveToFirst()
                         val source = legacyAccCheck.getString(0)
                         Log.w("AppDatabase", "Recovering accounts from '$source'...")
                         db.execSQL("INSERT OR IGNORE INTO accounts (id, name, type, openingBalance, openingBalanceMinorUnits, isEnabled, editedAt, isDeleted, isEmergencyFund) SELECT id, name, type, openingBalance, CAST(ROUND(openingBalance * 100) AS INTEGER), 1, $now, 0, 0 FROM `$source`")
                     }
                     legacyAccCheck.close()
                }

                val headerCountCursor = db.query("SELECT COUNT(*) FROM transaction_headers")
                headerCountCursor.moveToFirst()
                val headerCount = headerCountCursor.getInt(0)
                headerCountCursor.close()

                if (headerCount > 0) return

                var sourceTable = "transactions"
                val tableCheck = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='transactions'")
                val transactionsExists = tableCheck.count > 0
                tableCheck.close()

                if (!transactionsExists) {
                    val expTableCheck = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('expenses', 'Expenses')")
                    val expensesExists = expTableCheck.count > 0
                    if (expensesExists) {
                        expTableCheck.moveToFirst()
                        sourceTable = expTableCheck.getString(0)
                    } else {
                        expTableCheck.close()
                        return
                    }
                    expTableCheck.close()
                }

                val txnRowCountCursor = db.query("SELECT COUNT(*) FROM `$sourceTable`")
                txnRowCountCursor.moveToFirst()
                val rowCount = txnRowCountCursor.getInt(0)
                txnRowCountCursor.close()

                if (rowCount == 0) return

                Log.w("AppDatabase", "Emergency Repair: Found $rowCount rows in legacy table '$sourceTable' but 'transaction_headers' is empty. Migrating...")

                val txnCursor = db.query("SELECT * FROM `$sourceTable`")
                val txnGroups = mutableMapOf<String, MutableList<Map<String, Any?>>>()
                
                if (txnCursor.moveToFirst()) {
                    val columnNames = txnCursor.columnNames
                    do {
                        val row = mutableMapOf<String, Any?>()
                        for (i in columnNames.indices) {
                            row[columnNames[i]] = when (txnCursor.getType(i)) {
                                android.database.Cursor.FIELD_TYPE_INTEGER -> txnCursor.getLong(i)
                                android.database.Cursor.FIELD_TYPE_FLOAT -> txnCursor.getDouble(i)
                                android.database.Cursor.FIELD_TYPE_STRING -> txnCursor.getString(i)
                                else -> null
                            }
                        }
                        
                        val idVal = row["id"] ?: row["_id"] ?: 0L
                        val txnNum = row["transactionNumber"] as? String ?: "LEGACY_$idVal"
                        txnGroups.getOrPut(txnNum) { mutableListOf() }.add(row)
                    } while (txnCursor.moveToNext())
                }
                txnCursor.close()

                db.beginTransaction()
                try {
                    txnGroups.forEach { (txnNum, rows) ->
                        val first = rows[0]
                        val dateVal = (first["date"] ?: first["entryDate"] ?: LocalDate.now().toString()).toString()
                        val timeVal = (first["time"] ?: "12:00").toString()
                        val noteVal = (first["note"] ?: first["description"])?.toString()
                        
                        db.execSQL("INSERT INTO transaction_headers (transactionNumber, date, time, note, partyId, toPartyId, subName, subFrequency, merchantName, invoiceNumber, dueDays, editedAt, isDeleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                            arrayOf<Any?>(txnNum, dateVal, timeVal, noteVal, first["partyId"], first["toPartyId"], first["subName"], first["subFrequency"], first["merchantName"], first["invoiceNumber"], first["dueDays"], first["editedAt"] ?: now, first["isDeleted"] ?: 0))
                        
                        val headerIdCursor = db.query("SELECT last_insert_rowid()")
                        headerIdCursor.moveToFirst()
                        val headerId = headerIdCursor.getLong(0)
                        headerIdCursor.close()

                        rows.forEach { row ->
                            val amt = (row["amount"] ?: row["value"] ?: 0.0).toString().toDoubleOrNull() ?: 0.0
                            val amtMinor = (row["amountMinorUnits"] ?: (amt * 100).toLong())
                            
                            db.execSQL("INSERT INTO transaction_lines (headerId, accountId, toAccountId, categoryId, amount, amountMinorUnits, amountOriginal, amountOriginalMinorUnits, currencyCode, amountBase, amountBaseMinorUnits, isNegotiated, negotiationAmountOriginal, negotiationAmountOriginalMinorUnits, isDiscretionary, note, isReconciled) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                                arrayOf<Any?>(headerId, row["accountId"] ?: 0, row["toAccountId"], row["categoryId"], amt, amtMinor, row["amountOriginal"] ?: amt, row["amountOriginalMinorUnits"] ?: amtMinor, row["currencyCode"] ?: "INR", row["amountBase"] ?: amt, row["amountBaseMinorUnits"] ?: amtMinor, row["isNegotiated"] ?: 0, row["negotiationAmountOriginal"], row["negotiationAmountOriginalMinorUnits"], row["isDiscretionary"] ?: 0, row["note"], row["isReconciled"] ?: 0))
                        }

                        val tagsStr = first["tags"] as? String
                        if (!tagsStr.isNullOrBlank()) {
                            tagsStr.split(",").mapNotNull { it.trim().toIntOrNull() }.forEach { tagId ->
                                db.execSQL("INSERT OR IGNORE INTO transaction_tags (headerId, tagId) VALUES (?, ?)", arrayOf<Any?>(headerId, tagId))
                            }
                        }
                    }

                    val budgetCheck = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='budget_categories'")
                    val budgetsEmpty = budgetCheck.count == 0 || run {
                         val c = db.query("SELECT COUNT(*) FROM budget_categories")
                         c.moveToFirst()
                         val count = c.getInt(0)
                         c.close()
                         count == 0
                    }
                    budgetCheck.close()

                    if (budgetsEmpty) {
                        val budgetCursor = db.query("SELECT * FROM budgets")
                        if (budgetCursor.moveToFirst()) {
                            do {
                                val budgetId = budgetCursor.getLong(budgetCursor.getColumnIndexOrThrow("id"))
                                val catIdsIdx = budgetCursor.getColumnIndex("categoryIds")
                                val accIdsIdx = budgetCursor.getColumnIndex("accountIds")
                                
                                val catIdsStr = if (catIdsIdx != -1) budgetCursor.getString(catIdsIdx) else null
                                val accIdsStr = if (accIdsIdx != -1) budgetCursor.getString(accIdsIdx) else null

                                if (!catIdsStr.isNullOrBlank()) {
                                    catIdsStr.split(",").mapNotNull { it.trim().toIntOrNull() }.forEach { catId ->
                                        db.execSQL("INSERT OR IGNORE INTO budget_categories (budgetId, categoryId) VALUES (?, ?)", arrayOf<Any?>(budgetId, catId))
                                    }
                                }
                                if (!accIdsStr.isNullOrBlank()) {
                                    accIdsStr.split(",").mapNotNull { it.trim().toIntOrNull() }.forEach { accId ->
                                        db.execSQL("INSERT OR IGNORE INTO budget_accounts (budgetId, accountId) VALUES (?, ?)", arrayOf<Any?>(budgetId, accId))
                                    }
                                }
                            } while (budgetCursor.moveToNext())
                        }
                        budgetCursor.close()
                    }

                    db.setTransactionSuccessful()
                    Log.i("AppDatabase", "Repair Migration Completed Successfully.")
                } finally {
                    db.endTransaction()
                }
            } catch (e: Exception) {
                Log.e("AppDatabase", "Emergency Repair Failed", e)
            }
        }

        private fun populateDatabaseIfEmpty(db: SupportSQLiteDatabase) {
            if (!db.isOpen) return
            try {
                val dbPath = db.path ?: return
                val encryptedFile = File("$dbPath.xpt")
                if (encryptedFile.exists()) {
                    Log.w("AppDatabase", "Encrypted file .xpt exists on disk. Skipping default population.")
                    return
                }

                val countCursor = db.query("SELECT COUNT(*) FROM major_heads")
                countCursor.moveToFirst()
                val count = countCursor.getInt(0)
                countCursor.close()
                
                if (count == 0) {
                    Log.d("AppDatabase", "Database is empty. Populating with fresh default data.")
                    val now = System.currentTimeMillis()
                    db.beginTransaction()
                    try {
                        val majorHeads = listOf("Investments", "Bank Accounts", "Digital Wallets", "Crypto", "Precious metals", "On Account (Loan)", "Cash", "credit cards", "Others")
                        majorHeads.forEach { db.execSQL("INSERT OR IGNORE INTO major_heads (name, isEnabled, editedAt, isDeleted) VALUES ('$it', 1, $now, 0)") }

                        val expenseCategories = listOf("Apps" to "📱", "Clothing" to "👔", "Education" to "🎓", "Electronics" to "💻", "Entertainment" to "🎬", "Food" to "🍔", "Groceries" to "🛒", "Social" to "🥂", "Telephone" to "📞", "Travel" to "🚗", "Travel Distance" to "⛽", "Misc" to "📦", "Rent" to "🏠", "Utilities" to "💡")
                        val incomeCategories = listOf("Interest Income" to "📈", "Investment Income" to "💹", "Prof Fees" to "👨‍💼", "Lucky Reward" to "🍀", "Salary" to "💰")
                        expenseCategories.forEach { (name, icon) -> db.execSQL("INSERT OR IGNORE INTO categories (name, type, isEnabled, icon, editedAt, isDeleted) VALUES ('$name', 'expense', 1, '$icon', $now, 0)") }
                        incomeCategories.forEach { (name, icon) -> db.execSQL("INSERT OR IGNORE INTO categories (name, type, isEnabled, icon, editedAt, isDeleted) VALUES ('$name', 'income', 1, '$icon', $now, 0)") }

                        val minorMap = mapOf(
                            "Investments" to listOf("Equity", "mutual funds", "Fixed Deposit", "Recurring Deposit", "Retirement funds"),
                            "Bank Accounts" to listOf("Savings account", "Current Account", "Overdraft Account"),
                            "Digital Wallets" to listOf("PayPal", "Paytm", "UPI Lite", "Amazon"),
                            "Crypto" to listOf("XMR", "BTC", "USDT"),
                            "Precious metals" to listOf("Gold", "Silver", "Diamond"),
                            "On Account (Loan)" to listOf("Relative", "Friend", "My Ex", "Business party"),
                            "Cash" to listOf("Cash"),
                            "credit cards" to listOf("US Bank", "Wells Fargo", "JP Morgan", "HDFC", "ICICI", "Axis", "Kotak"),
                            "Others" to listOf("Default")
                        )
                        
                        minorMap.forEach { (majorName, minors) ->
                            minors.forEach { db.execSQL("INSERT OR IGNORE INTO minor_heads (name, majorHeadId, isEnabled, editedAt, isDeleted) SELECT '$it', id, 1, $now, 0 FROM major_heads WHERE TRIM(name) = '$majorName'") }
                        }

                        db.execSQL("INSERT OR IGNORE INTO accounts (name, type, openingBalance, openingBalanceMinorUnits, isEnabled, icon, minorHeadId, editedAt, isDeleted, isEmergencyFund) SELECT 'Savings Acct 1', 'asset', 0.0, 0, 1, '🏦', id, $now, 0, 0 FROM minor_heads WHERE TRIM(name) = 'Savings account'")
                        db.execSQL("INSERT OR IGNORE INTO accounts (name, type, openingBalance, openingBalanceMinorUnits, isEnabled, icon, minorHeadId, editedAt, isDeleted, isEmergencyFund) SELECT 'Cash', 'asset', 0.0, 0, 1, '💵', id, $now, 0, 0 FROM minor_heads WHERE TRIM(name) = 'Cash'")
                        db.execSQL("INSERT OR IGNORE INTO accounts (name, type, openingBalance, openingBalanceMinorUnits, isEnabled, icon, minorHeadId, editedAt, isDeleted, isEmergencyFund) SELECT 'Others', 'asset', 0.0, 0, 1, '📁', id, $now, 0, 0 FROM minor_heads WHERE TRIM(name) = 'Default'")

                        val defaultTags = listOf("Personal", "Work", "Urgent", "Subscription")
                        defaultTags.forEach { db.execSQL("INSERT OR IGNORE INTO tags (name, isEnabled, editedAt, isDeleted, trackingType) VALUES ('$it', 1, $now, 0, 'Both')") }
                        
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                }
            } catch (e: Exception) {
                Log.e("AppDatabase", "Error populating database if empty", e)
            }
        }
    }
}
