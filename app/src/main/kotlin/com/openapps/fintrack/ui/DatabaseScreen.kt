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

package com.openapps.fintrack.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.Log
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Sync
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import java.io.File
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.work.*
import androidx.compose.ui.res.stringResource
import com.openapps.fintrack.R
import com.openapps.fintrack.data.AppDatabase
import com.openapps.fintrack.data.BackupWorker
import com.openapps.fintrack.data.DbProfile
import com.openapps.fintrack.data.DatabaseKeys
import com.openapps.fintrack.data.DbProfileManager
import com.openapps.fintrack.data.EncryptedDb
import com.openapps.fintrack.data.EncryptedPrefsHelper
import com.openapps.fintrack.data.EncryptionService
import com.openapps.fintrack.data.SafeLogger
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatabaseScreen(viewModel: ExpenseViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    
    val enableUltraSecure: () -> Unit = {
        var c: Context? = context
        while (c is android.content.ContextWrapper && c !is com.openapps.fintrack.MainActivity) c = c.baseContext
        val act = c as? com.openapps.fintrack.MainActivity
        if (act != null) act.authenticateForKeyAccess { viewModel.updateSecureMode(true) } else viewModel.updateSecureMode(true)
    }
    val activeProfileId by DbProfileManager.activeProfileId.collectAsState()
    val activeProfile = remember(activeProfileId) { DbProfileManager.getActiveProfile() }
    val dbFile = remember(activeProfile) { DbProfileManager.getProfileFile(context, activeProfile) }
    val scrollState = rememberScrollState()

    LaunchedEffect(activeProfileId) {
        viewModel.reloadDatabaseLevelSettings()
    }
    
    var showSchedule by remember { mutableStateOf(false) }
    var showRemoteEncryptPassDialog by remember { mutableStateOf(false) }
    
    var dialogEnablesUltraSecure by remember { mutableStateOf(false) }
    var dialogAppliesMaster by remember { mutableStateOf(false) }
    var showDisableE2EEDialog by remember { mutableStateOf(false) }
    var showSecureModeE2EEPrompt by remember { mutableStateOf(false) }
    var showDisableSecureModePasswordDialog by remember { mutableStateOf(false) }
    var disableSecureModePassInput by remember { mutableStateOf("") }
    var disableSecureModeError by remember { mutableStateOf<String?>(null) }
    
    var showImportPasswordDialog by remember { mutableStateOf(false) }
    var pickedImportName by remember { mutableStateOf<String?>(null) }
    
    var showBackupOptionsDialog by remember { mutableStateOf(false) }
    var showRemoteSyncWarning by remember { mutableStateOf(false) }
    var showOpenDifferentDbConfirm by remember { mutableStateOf(false) }
    var showDbInfoDialog by remember { mutableStateOf(false) }
    var isLoadingDbInfo by remember { mutableStateOf(false) }
    var dbInfoDetails by remember { mutableStateOf<DatabaseInfoDetails?>(null) }

    val openDbLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            viewModel.isPickingFile = false
            uri?.let {
                scope.launch {
                    val tempPicked = File(context.cacheDir, "picked_import.db")
                    
                    var keepPicked = false
                    val pickedName = ImportDiagnostics.displayName(context, it)
                    pickedImportName = pickedName
                    try {
                    EncryptedDb.deleteDbFiles(tempPicked)
                    try {
                        context.contentResolver.openInputStream(it)?.use { input ->
                            FileOutputStream(tempPicked).use { output -> input.copyTo(output) }
                        } ?: throw java.io.IOException("The file could not be opened for reading")
                    } catch (e: Exception) {
                        ImportDiagnostics.report(context, context.getString(R.string.msg_import_failed), null,
                            "Reading the selected file failed: ${e.javaClass.simpleName}: ${e.message.orEmpty()}", pickedName)
                        return@launch
                    }

                    if (!validateDatabaseSchema(tempPicked) && !EncryptionService.isEncrypted(tempPicked)) {
                        ImportDiagnostics.report(context, context.getString(R.string.msg_invalid_db_structure), tempPicked,
                            databaseSchemaProblem(tempPicked), pickedName)
                        return@launch
                    }

                    if (EncryptionService.isEncrypted(tempPicked) || tempPicked.name.endsWith(".xpt")) {
                        keepPicked = true
                        showImportPasswordDialog = true
                    } else if (EncryptionService.isValidSQLite(tempPicked) || tempPicked.name.endsWith(".ftd")) {
                        if (!validateDatabaseSchema(tempPicked)) {
                            ImportDiagnostics.report(context, context.getString(R.string.msg_invalid_db_structure), tempPicked,
                                databaseSchemaProblem(tempPicked), pickedName)
                            return@launch
                        }

                        val importedVersion = getDatabaseVersion(tempPicked)
                        Log.d("DatabaseImport", "Imported DB version: $importedVersion")
                        
                        if (importFileDirectly(context, tempPicked, viewModel)) {
                            showMessage(context, context.getString(R.string.msg_db_imported_success) + (if (importedVersion > 0) " (v$importedVersion)" else " (Legacy)"), long = true)
                            EncryptionService.wipeAndDelete(tempPicked) 
                            restartApp(context)
                        } else {
                            ImportDiagnostics.report(context, context.getString(R.string.msg_import_failed), tempPicked,
                                ImportDiagnostics.lastError, pickedName)
                        }
                    } else {
                        ImportDiagnostics.report(context, context.getString(R.string.msg_not_valid_db), tempPicked,
                            "The file is neither a SQLite database nor an encrypted FinTrack backup.", pickedName)
                    }
                    } finally {
                        if (!keepPicked) EncryptedDb.deleteDbFiles(tempPicked)
                    }
                }
            }
        }
    )

    if (showImportPasswordDialog) {
        var importPass by remember { mutableStateOf("") }
        var isProcessing by remember { mutableStateOf(false) }
        var progress by remember { mutableStateOf(0f) }

        AlertDialog(
            onDismissRequest = { if (!isProcessing) { showImportPasswordDialog = false; EncryptionService.wipeAndDelete(File(context.cacheDir, "picked_import.db")) } },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.title_encrypted_backup_detected), color = MaterialTheme.colorScheme.primary) },
            text = {
                Column {
                    if (isProcessing) {
                        Text(stringResource(R.string.msg_decrypting_file))
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(progress = progress, modifier = Modifier.fillMaxWidth())
                        Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                    } else {
                        Text(stringResource(R.string.msg_file_encrypted_enter_pass))
                        OutlinedTextField(
                            value = importPass,
                            onValueChange = { importPass = it },
                            label = { Text(stringResource(R.string.label_password)) },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                if (!isProcessing) {
                    Button(onClick = {
                        scope.launch {
                            isProcessing = true
                            val tempPicked = File(context.cacheDir, "picked_import.db")
                            val decrypted = File(context.cacheDir, "import_decrypted.db")
                            
                            try {
                            EncryptedDb.deleteDbFiles(decrypted)
                            val result = withContext(Dispatchers.IO) {
                                val pChars = importPass.toCharArray()
                                val res = EncryptionService.decryptFile(tempPicked, decrypted, pChars) { p ->
                                    progress = p
                                }
                                pChars.fill('\u0000')
                                res
                            }
                            
                            if (result.isSuccess && validateDatabaseSchema(decrypted)) {
                                if (importFileDirectly(context, decrypted, viewModel, importPass)) {
                                    showMessage(context, context.getString(R.string.msg_decrypted_imported_success), long = true)
                                    showImportPasswordDialog = false
                                    
                                    EncryptionService.wipeAndDelete(decrypted)
                                    EncryptionService.wipeAndDelete(tempPicked)
                                    restartApp(context)
                                } else {
                                    ImportDiagnostics.report(context, context.getString(R.string.msg_import_failed_after_decryption), decrypted,
                                        ImportDiagnostics.lastError, pickedImportName, encryptedSource = true)
                                    isProcessing = false
                                }
                            } else {
                                if (result.isSuccess) {
                                    ImportDiagnostics.report(context, context.getString(R.string.msg_invalid_db_structure), decrypted,
                                        databaseSchemaProblem(decrypted), pickedImportName, encryptedSource = true)
                                } else {
                                    ImportDiagnostics.report(context, context.getString(R.string.msg_decryption_failed), tempPicked,
                                        "Decryption failed (wrong password, or the file is damaged): " +
                                            (result.exceptionOrNull()?.message ?: "no details"), pickedImportName)
                                }
                                isProcessing = false
                            }
                            } finally {
                                
                                EncryptionService.wipeAndDelete(decrypted)
                            }
                        }
                    }, enabled = importPass.isNotEmpty()) {
                        Text(stringResource(R.string.btn_decrypt_open))
                    }
                }
            },
            dismissButton = {
                if (!isProcessing) {
                    TextButton(onClick = { showImportPasswordDialog = false; EncryptionService.wipeAndDelete(File(context.cacheDir, "picked_import.db")) }) { Text(stringResource(R.string.btn_cancel)) }
                }
            }
        )
    }

    if (showDisableE2EEDialog) {
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showDisableE2EEDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.title_verify_password), color = MaterialTheme.colorScheme.primary) },
            text = {
                Column {
                    Text(stringResource(R.string.msg_enter_master_pass_disable))
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text(stringResource(R.string.label_master_password)) },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val pChars = pass.toCharArray()
                    scope.launch {
                        val ok = viewModel.verifyMasterPassword(pChars)
                        pChars.fill('\u0000')
                        if (ok) {
                            viewModel.updateEncryptRemote(false)
                            showDisableE2EEDialog = false
                            showMessage(context, context.getString(R.string.msg_e2ee_disabled))
                        } else {
                            showMessage(context, context.getString(R.string.msg_incorrect_password))
                        }
                    }
                }, enabled = pass.isNotEmpty()) {
                    Text(stringResource(R.string.btn_verify_disable))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisableE2EEDialog = false }) { Text(stringResource(R.string.btn_cancel)) }
            }
        )
    }

    if (showRemoteSyncWarning) {
        AlertDialog(
            onDismissRequest = { showRemoteSyncWarning = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.title_privacy_warning), color = MaterialTheme.colorScheme.primary) },
            text = { Text(stringResource(R.string.msg_privacy_warning_desc)) },
            confirmButton = {
                TextButton(onClick = { 
                    viewModel.updateRemoteSyncEnabled(true)
                    scheduleWebDavSync(context, viewModel.syncFrequency)
                    showRemoteSyncWarning = false 
                }) { Text(stringResource(R.string.btn_enable_sync)) }
            },
            dismissButton = {
                TextButton(onClick = { showRemoteSyncWarning = false }) { Text(stringResource(R.string.btn_cancel)) }
            }
        )
    }

    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
        onResult = { uri ->
            viewModel.isPickingFile = false
            uri?.let {
                viewModel.viewModelScope.launch {
                    val success = viewModel.performSafeBackup(context, it)
                    if (success) {
                        showMessage(context, context.getString(R.string.msg_backup_saved_success))
                    } else {
                        showMessage(context, context.getString(R.string.msg_backup_failed) + "\n" + viewModel.lastBackupError.orEmpty(), long = true)
                    }
                }
            }
        }
    )
    
    val encryptedBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
        onResult = { uri ->
            viewModel.isPickingFile = false
            uri?.let {
                viewModel.viewModelScope.launch {
                    val tempEnc = File(context.cacheDir, "temp_export.xpt")
                    val success = viewModel.performSafeEncryptedBackup(context, tempEnc, uri)
                    if (!success) {
                        showMessage(context, context.getString(R.string.msg_encrypted_backup_failed) + "\n" + viewModel.lastBackupError.orEmpty(), long = true)
                    }
                }
            }
        }
    )

    if (showBackupOptionsDialog) {
        AlertDialog(
            onDismissRequest = { 
                showBackupOptionsDialog = false 
                viewModel.isPickingFile = false
            },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.title_backup_options), color = MaterialTheme.colorScheme.primary) },
            text = { Text(if (viewModel.secureModeEnabled) stringResource(R.string.msg_ultra_secure_backup) else stringResource(R.string.msg_how_to_export)) },
            confirmButton = {
                Button(onClick = { 
                    showBackupOptionsDialog = false
                    encryptedBackupLauncher.launch("fintrack_backup.xpt")
                }) {
                    Text(stringResource(R.string.btn_encrypted_e2ee))
                }
            },
            dismissButton = {
                if (!viewModel.secureModeEnabled) {
                    TextButton(onClick = { 
                        showBackupOptionsDialog = false
                        backupLauncher.launch("fintrack_backup.db")
                    }) {
                        Text(stringResource(R.string.btn_plaintext))
                    }
                }
            }
        )
    }

    if (showOpenDifferentDbConfirm) {
        AlertDialog(
            onDismissRequest = { 
                showOpenDifferentDbConfirm = false 
                viewModel.isPickingFile = false
            },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.title_replace_database), color = MaterialTheme.colorScheme.primary) },
            text = { Text(stringResource(R.string.msg_replace_database_desc)) },
            confirmButton = {
                Button(onClick = {
                    showOpenDifferentDbConfirm = false
                    viewModel.isPickingFile = true
                    openDbLauncher.launch(arrayOf("*/*"))
                }) {
                    Text(stringResource(R.string.btn_proceed))
                }
            },
            dismissButton = {
                TextButton(onClick = { 
                    showOpenDifferentDbConfirm = false 
                    viewModel.isPickingFile = false
                }) { Text(stringResource(R.string.btn_cancel)) }
            }
        )
    }

    if (showDbInfoDialog) {
        AlertDialog(
            onDismissRequest = { showDbInfoDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.title_database_info), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            },
            text = {
                if (isLoadingDbInfo || dbInfoDetails == null) {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    val info = dbInfoDetails!!
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        info.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(R.string.db_storage_info), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                HorizontalDivider(modifier = Modifier.alpha(0.2f))

                                InfoRow("File Path", info.path)
                                InfoRow("Size", info.sizeFormatted)
                                InfoRow("Last Modified", info.lastModifiedFormatted)
                                if (info.error == null) {
                                    InfoRow("Database Version", "v${info.version}")
                                    InfoRow("Journal Mode", info.journalMode)
                                }
                                InfoRow("Encryption", if (info.isEncryptedAtRest) "Encrypted (At Rest)" else "Unencrypted")
                                if (info.error == null) InfoRow("Total Tables", info.tableCount.toString())
                            }
                        }

                        if (info.error == null) Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(R.string.db_record_stats), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                HorizontalDivider(modifier = Modifier.alpha(0.2f))

                                InfoRow("Transactions", "${info.totalTransactions} headers (${info.totalLines} lines)")
                                InfoRow("Accounts", info.totalAccounts.toString())
                                InfoRow("Categories", info.totalCategories.toString())
                                InfoRow("Tags", info.totalTags.toString())
                                InfoRow("Loans", info.totalLoans.toString())
                                InfoRow("Budgets", info.totalBudgets.toString())
                                InfoRow("Notes", info.totalNotes.toString())
                                InfoRow("Parties", info.totalParties.toString())
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDbInfoDialog = false }) {
                    Text(stringResource(R.string.btn_ok))
                }
            }
        )
    }

    val exportConfigsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
        onResult = { uri ->
            viewModel.isPickingFile = false
            uri?.let {
                    scope.launch {
                        val json = viewModel.exportConfigsJson()
                        context.contentResolver.openOutputStream(it)?.use { output ->
                            output.write(json.toByteArray())
                        }
                        showMessage(context, context.getString(R.string.msg_configs_exported))
                    }
            }
        }
    )

    val importConfigsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            viewModel.isPickingFile = false
            uri?.let {
                    scope.launch {
                        val json = context.contentResolver.openInputStream(it)?.bufferedReader()?.use { it.readText() }
                        if (json != null) {
                            val result = viewModel.importConfigsJson(json)
                            if (result.isSuccess) {
                                showMessage(context, context.getString(R.string.msg_configs_imported_success))
                            } else {
                                showMessage(context, context.getString(R.string.msg_import_failed) + ": ${result.exceptionOrNull()?.message}", long = true)
                            }
                        }
                    }
            }
        }
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_database_management)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.btn_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(16.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.db_active_profile), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(activeProfile.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                            Text(if (!activeProfile.originalPath.isNullOrBlank()) "Mapped Path: ${activeProfile.originalPath}" else "Local internal database (${dbFile.name})", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        }

                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    isLoadingDbInfo = true
                                    showDbInfoDialog = true
                                    dbInfoDetails = getDatabaseCompleteInfo(context, dbFile, viewModel.viewModelScope)
                                    isLoadingDbInfo = false
                                }
                            }
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.btn_database_info))
                        }
                    }
                }
            }
            
            Spacer(Modifier.height(24.dp))
            
            Button(onClick = { 
                viewModel.isPickingFile = true
                if (viewModel.secureModeEnabled || viewModel.encryptRemoteEnabled) {
                    showBackupOptionsDialog = true
                } else {
                    backupLauncher.launch("fintrack_backup.db")
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.btn_backup_database))
            }
            
            Spacer(Modifier.height(8.dp))
            
            Button(onClick = { showSchedule = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.btn_schedule_backup))
            }
            
            Spacer(Modifier.height(8.dp))

            Button(onClick = {
                viewModel.isPickingFile = true
                showOpenDifferentDbConfirm = true
            }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.btn_open_different_db))
            }
            
            if (showSchedule) {
                ScheduleBackupDashboard(context, viewModel) { showSchedule = false }
            }

            Spacer(Modifier.height(24.dp))
            Divider()
            Spacer(Modifier.height(24.dp))

            Text(stringResource(R.string.title_encryption_e2ee), style = MaterialTheme.typography.titleMedium)
            
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.label_ultra_secure_mode), color = if (viewModel.secureModeEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    Text(stringResource(R.string.label_ultra_secure_desc), style = MaterialTheme.typography.labelSmall)
                }
                Switch(checked = viewModel.secureModeEnabled, onCheckedChange = { checked ->
                    if (checked) {
                        val hasMasterPass = viewModel.remoteMasterPassword.isNotEmpty()
                        if (!hasMasterPass) {
                            dialogEnablesUltraSecure = true
                            showRemoteEncryptPassDialog = true
                        } else {
                            if (!viewModel.encryptRemoteEnabled) {
                                showSecureModeE2EEPrompt = true
                            }
                            enableUltraSecure()
                        }
                    } else {
                        viewModel.disableUltraSecureMode(
                            onRequirePassword = {
                                disableSecureModePassInput = ""
                                disableSecureModeError = null
                                showDisableSecureModePasswordDialog = true
                            }
                        )
                    }
                })
            }

            if (showDisableSecureModePasswordDialog) {
                AlertDialog(
                    onDismissRequest = { showDisableSecureModePasswordDialog = false },
                    containerColor = MaterialTheme.colorScheme.surface,
                    title = { Text(stringResource(R.string.title_enter_master_password), color = MaterialTheme.colorScheme.primary) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.db_disable_ultra_body), style = MaterialTheme.typography.bodyMedium)
                            OutlinedTextField(
                                value = disableSecureModePassInput,
                                onValueChange = {
                                    disableSecureModePassInput = it
                                    disableSecureModeError = null
                                },
                                label = { Text(stringResource(R.string.label_master_password)) },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            disableSecureModeError?.let { err ->
                                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                scope.launch {
                                    val success = viewModel.disableSecureModeWithPassword(disableSecureModePassInput)
                                    if (success) {
                                        showDisableSecureModePasswordDialog = false
                                        showMessage(context, context.getString(R.string.db_ultra_disabled))
                                    } else {
                                        disableSecureModeError = "Incorrect Master Password"
                                    }
                                }
                            },
                            enabled = disableSecureModePassInput.isNotEmpty()
                        ) {
                            Text(stringResource(R.string.btn_ok))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDisableSecureModePasswordDialog = false }) {
                            Text(stringResource(R.string.btn_cancel))
                        }
                    }
                )
            }

            if (showSecureModeE2EEPrompt) {
                AlertDialog(
                    onDismissRequest = { showSecureModeE2EEPrompt = false },
                    containerColor = MaterialTheme.colorScheme.surface,
                    title = { Text(stringResource(R.string.title_e2ee_required), color = MaterialTheme.colorScheme.primary) },
                    text = { Text(stringResource(R.string.msg_e2ee_required_desc)) },
                    confirmButton = {
                        Button(onClick = { showSecureModeE2EEPrompt = false }) { Text(stringResource(R.string.btn_ok)) }
                    }
                )
            }

            Spacer(Modifier.height(8.dp))

            val keyModeNow by produceState(
                initialValue = com.openapps.fintrack.data.DatabaseKeys.mode(activeProfileId),
                activeProfileId
            ) {
                while (true) {
                    value = com.openapps.fintrack.data.DatabaseKeys.mode(activeProfileId)
                    kotlinx.coroutines.delay(1500)
                }
            }
            if (viewModel.encryptRemoteEnabled && !viewModel.secureModeEnabled &&
                keyModeNow == com.openapps.fintrack.data.DatabaseKeys.MODE_DEVICE) {
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(
                        "Master password not applied to this database. It is currently protected only by your phone lock, so Purge Keys cannot lock it.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = {
                        dialogEnablesUltraSecure = false
                        dialogAppliesMaster = true
                        showRemoteEncryptPassDialog = true
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.db_apply_master))
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Lock, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(stringResource(R.string.label_encrypt_backups_remote))
                        Text(stringResource(R.string.label_encrypt_remote_desc), style = MaterialTheme.typography.labelSmall)
                    }
                }
                Switch(checked = viewModel.encryptRemoteEnabled, onCheckedChange = { 
                    if (it) {
                        dialogEnablesUltraSecure = false
                        dialogAppliesMaster = true
                        showRemoteEncryptPassDialog = true
                    } else {
                        if (viewModel.secureModeEnabled) {
                            showMessage(context, context.getString(R.string.msg_turn_off_ultra_secure), long = true)
                        } else {
                            showDisableE2EEDialog = true
                        }
                    }
                })
            }

            if (showRemoteEncryptPassDialog) {
                var pass by remember { mutableStateOf("") }
                var confirmPass by remember { mutableStateOf("") }
                var error by remember { mutableStateOf<String?>(null) }
                var applying by remember { mutableStateOf<String?>(null) }
                var applyJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                
                val hasExistingMasterSetup = viewModel.encryptRemoteEnabled

                fun closeDialog() {
                    applyJob?.cancel(); applyJob = null; applying = null
                    dialogAppliesMaster = false
                    showRemoteEncryptPassDialog = false
                }
                
                AlertDialog(
                    onDismissRequest = { if (applying == null) closeDialog() },
                    containerColor = MaterialTheme.colorScheme.surface,
                    title = { Text(stringResource(if (hasExistingMasterSetup) R.string.title_enter_master_password else R.string.title_set_sync_password), color = MaterialTheme.colorScheme.primary) },
                    text = {
                        Column {
                            Text(
                                stringResource(R.string.msg_password_responsibility),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            Text(stringResource(if (hasExistingMasterSetup) R.string.msg_enter_existing_master_password_desc else R.string.msg_sync_password_desc))
                            OutlinedTextField(
                                value = pass,
                                onValueChange = { pass = it; error = null },
                                label = { Text(stringResource(R.string.label_master_password)) },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = confirmPass,
                                onValueChange = { confirmPass = it; error = null },
                                label = { Text(stringResource(R.string.label_confirm_password_plain)) },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                                isError = error != null
                            )
                            if (error != null) {
                                Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                            }
                            applying?.let { step ->
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(step, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Button(onClick = {
                            if (dialogAppliesMaster) {
                                if (pass != confirmPass) { error = context.getString(R.string.msg_passwords_not_match); return@Button }
                                error = null
                                applyJob = scope.launch {
                                    applying = context.getString(R.string.db_apply_preparing)
                                    val chars = pass.toCharArray()
                                    val (result, detail) = try {
                                        viewModel.applyMasterPasswordToActiveDb(chars, enableEncryptRemote = !hasExistingMasterSetup) {
                                            applying = context.getString(R.string.db_apply_unlock)
                                            val ok = unlockForKeyStore(context)
                                            if (ok) applying = context.getString(R.string.db_apply_applying)
                                            ok
                                        }
                                    } finally { chars.fill('\u0000') }
                                    applying = null
                                    applyJob = null
                                    when (result) {
                                        ExpenseViewModel.ApplyMasterResult.APPLIED -> {
                                            closeDialog()
                                            showMessage(context, context.getString(if (hasExistingMasterSetup) R.string.db_apply_done else R.string.db_encrypt_enabled_done))
                                        }
                                        ExpenseViewModel.ApplyMasterResult.MISMATCH -> error = context.getString(R.string.db_apply_mismatch)
                                        ExpenseViewModel.ApplyMasterResult.CANCELLED -> error = context.getString(R.string.db_apply_cancelled)
                                        ExpenseViewModel.ApplyMasterResult.UNLOCK_EXPIRED -> error = context.getString(R.string.db_apply_unlock_expired)
                                        ExpenseViewModel.ApplyMasterResult.FAILED -> error = context.getString(R.string.db_apply_failed, detail ?: "—")
                                    }
                                }
                                return@Button
                            }
                            if (pass == confirmPass) {
                                viewModel.updateRemoteMasterPassword(pass)
                                if (!hasExistingMasterSetup) viewModel.updateEncryptRemote(true)
                                if (dialogEnablesUltraSecure) enableUltraSecure()
                                dialogEnablesUltraSecure = false
                                showRemoteEncryptPassDialog = false
                            } else {
                                error = context.getString(R.string.msg_passwords_not_match)
                            }
                        }, enabled = pass.isNotEmpty() && confirmPass.isNotEmpty() && applying == null) {
                            Text(stringResource(if (!hasExistingMasterSetup) R.string.btn_set_enable else if (dialogAppliesMaster) R.string.db_apply_master else R.string.btn_ok))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { closeDialog() }) { Text(stringResource(R.string.btn_cancel)) }
                    }
                )
            }

            Spacer(Modifier.height(24.dp))
            Divider()
            Spacer(Modifier.height(24.dp))

            Text(stringResource(R.string.title_export_configs), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.label_export_configs_desc), style = MaterialTheme.typography.labelSmall)
            
            Spacer(Modifier.height(16.dp))
            
            Button(onClick = { 
                viewModel.isPickingFile = true
                exportConfigsLauncher.launch("fintrack_configs.json") 
            }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.title_export_configs))
            }
            
            Spacer(Modifier.height(8.dp))
            
            OutlinedButton(onClick = { 
                viewModel.isPickingFile = true
                importConfigsLauncher.launch(arrayOf("application/json")) 
            }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.btn_import_configs))
            }

            Spacer(Modifier.height(24.dp))
            Divider()
            Spacer(Modifier.height(24.dp))

            Text(stringResource(R.string.title_remote_sync_webdav), style = MaterialTheme.typography.titleMedium)
            
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.label_enable_remote_sync))
                    Text(stringResource(R.string.label_remote_sync_desc), style = MaterialTheme.typography.labelSmall)
                }
                Switch(checked = viewModel.remoteSyncEnabled, onCheckedChange = { 
                    if (it && !viewModel.encryptRemoteEnabled) {
                        showRemoteSyncWarning = true
                    } else {
                        viewModel.updateRemoteSyncEnabled(it)
                        if (it) {
                            scheduleWebDavSync(context, viewModel.syncFrequency)
                        } else {
                            scheduleWebDavSync(context, viewModel.syncFrequency) 
                        }
                    }
                })
            }

            if (viewModel.remoteSyncEnabled) {
                Spacer(Modifier.height(16.dp))
                
                OutlinedTextField(
                    value = viewModel.webdavUrl,
                    onValueChange = { viewModel.updateWebdavUrl(it) },
                    label = { Text(stringResource(R.string.label_webdav_url)) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("https://example.com/remote.php/dav/files/user/") }
                )
                OutlinedTextField(
                    value = viewModel.webdavUsername,
                    onValueChange = { viewModel.updateWebdavUsername(it) },
                    label = { Text(stringResource(R.string.label_username)) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = viewModel.webdavPassword,
                    onValueChange = { viewModel.updateWebdavPassword(it) },
                    label = { Text(stringResource(R.string.label_password)) },
                    modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation()
                )
                
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        scope.launch {
                            val result = viewModel.testWebdavConnection()
                            result.onSuccess {
                                showMessage(context, context.getString(R.string.msg_connection_success))
                            }.onFailure {
                                showMessage(context, context.getString(R.string.title_error) + ": ${it.message}", long = true)
                            }
                        }
                    }, 
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !viewModel.isTestingConnection
                ) {
                    Text(if (viewModel.isTestingConnection) stringResource(R.string.label_testing) else stringResource(R.string.btn_test_connection))
                }

                Spacer(Modifier.height(8.dp))
                Button(onClick = {
                    scope.launch {
                        val result = viewModel.syncNow()
                        result.onSuccess {
                            showMessage(context, context.getString(R.string.msg_sync_success))
                        }.onFailure {
                            showMessage(context, context.getString(R.string.title_error) + ": ${it.message}", long = true)
                        }
                    }
                }, modifier = Modifier.fillMaxWidth(), enabled = !viewModel.isSyncing) {
                    Text(if (viewModel.isSyncing) stringResource(R.string.label_syncing) else stringResource(R.string.btn_sync_now))
                }

                if (viewModel.isSyncing) {
                    Spacer(Modifier.height(8.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(viewModel.syncMessage, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = viewModel.syncProgress,
                            modifier = Modifier.fillMaxWidth()
                        )
                        val progressPercent = (viewModel.syncProgress * 100).toInt()
                        val processedKb = String.format("%.2f", (viewModel.syncProcessedSize / 1024.0))
                        val totalKb = String.format("%.2f", viewModel.syncTotalSize / 1024.0)
                        
                        Text(
                            "$progressPercent% (${viewModel.syncMessage.lowercase()}) $processedKb / $totalKb KB",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }

                val downloadLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
                    onResult = { uri ->
                        uri?.let {
                            scope.launch {
                                val result = viewModel.downloadRemoteToLocal(it)
                                result.onSuccess {
                                    showMessage(context, context.getString(R.string.msg_file_download_success))
                                }.onFailure {
                                    showMessage(context, "Failed: ${it.message}", long = true)
                                }
                            }
                        }
                    }
                )

                Spacer(Modifier.height(8.dp))
                Button(onClick = {
                    downloadLauncher.launch("expenses_database_cloud.db")
                }, modifier = Modifier.fillMaxWidth(), enabled = !viewModel.isSyncing) {
                    Text(stringResource(R.string.label_copy_remote_to_local))
                }

                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.label_sync_frequency), style = MaterialTheme.typography.labelSmall)
                var freqExpanded by remember { mutableStateOf(false) }
                val frequencies = listOf("On new record", "5 minutes", "10 minutes", "30 minutes", "2 hours", "8 hours", "1 day", "1 week")
                
                Box {
                    OutlinedTextField(
                        value = viewModel.syncFrequency,
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier.fillMaxWidth().clickable { freqExpanded = true },
                        enabled = false,
                        colors = OutlinedTextFieldDefaults.colors(
                            disabledTextColor = MaterialTheme.colorScheme.onSurface,
                            disabledBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        trailingIcon = { Icon(Icons.Default.ArrowDropDown, "") }
                    )
                    DropdownMenu(expanded = freqExpanded, onDismissRequest = { freqExpanded = false }) {
                        frequencies.forEach { freq ->
                            DropdownMenuItem(text = { Text(freq) }, onClick = {
                                viewModel.updateSyncFrequency(freq)
                                scheduleWebDavSync(context, freq)
                                freqExpanded = false
                            })
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.label_last_success), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(viewModel.syncLastSuccessTime, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.label_last_attempt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(viewModel.syncLastAttemptTime, style = MaterialTheme.typography.labelSmall)
                    }
                    if (viewModel.syncLastAttemptError.isNotEmpty()) {
                        Text(
                            stringResource(R.string.label_status, viewModel.syncLastStatus) + " - ${viewModel.syncLastAttemptError}", 
                            style = MaterialTheme.typography.labelSmall, 
                            color = if (viewModel.syncLastStatus == "Failed" || viewModel.syncLastStatus == "Error") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    } else if (viewModel.syncLastStatus != "Never") {
                        Text(
                            stringResource(R.string.label_status, viewModel.syncLastStatus),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ScheduleBackupDashboard(context: Context, viewModel: ExpenseViewModel, onDismiss: () -> Unit) {
    val prefs = context.getSharedPreferences("backup_prefs", Context.MODE_PRIVATE)
    
    var hour by remember { mutableStateOf(prefs.getString("hour", "00") ?: "00") }
    var day by remember { mutableStateOf(prefs.getString("day", "01") ?: "01") }
    var month by remember { mutableStateOf(prefs.getString("month", "*") ?: "*") }
    var isEnabled by remember { mutableStateOf(prefs.getBoolean("enabled", false)) }
    var encryptScheduled by remember { mutableStateOf(prefs.getBoolean("encrypt_scheduled_backup", false)) }
    
    var backupPath by remember { mutableStateOf(prefs.getString("path", context.getString(R.string.label_not_set)) ?: context.getString(R.string.label_not_set)) }
    var showE2EEWarning by remember { mutableStateOf(false) }

    if (showE2EEWarning) {
        AlertDialog(
            onDismissRequest = { showE2EEWarning = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.title_e2ee_required), color = MaterialTheme.colorScheme.primary) },
            text = { Text(stringResource(R.string.msg_e2ee_required_scheduled)) },
            confirmButton = {
                TextButton(onClick = { showE2EEWarning = false }) { Text(stringResource(R.string.btn_ok)) }
            }
        )
    }

    val pathLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { uri ->
            uri?.let {
                backupPath = it.toString()
                try {
                    val takeFlags: Int = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    context.contentResolver.takePersistableUriPermission(it, takeFlags)
                } catch (e: Exception) { com.openapps.fintrack.data.SafeLogger.e("DatabaseScreen error", e) }
            }
        }
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.title_set_backup_frequency), color = MaterialTheme.colorScheme.primary) },
        text = {
            Column {
                Row(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(value = hour, onValueChange = { hour = it }, label = { Text(stringResource(R.string.label_hour)) }, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(4.dp))
                    OutlinedTextField(value = day, onValueChange = { day = it }, label = { Text(stringResource(R.string.label_day)) }, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(4.dp))
                    OutlinedTextField(value = month, onValueChange = { month = it }, label = { Text(stringResource(R.string.label_month)) }, modifier = Modifier.weight(1f))
                }
                
                Spacer(Modifier.height(16.dp))
                
                Text(stringResource(R.string.label_backup_path), style = MaterialTheme.typography.labelSmall)
                Text(backupPath, style = MaterialTheme.typography.bodySmall)
                Button(onClick = { pathLauncher.launch(null) }) {
                    Text(stringResource(R.string.btn_select_backup_folder))
                }

                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.label_enable_schedule))
                    Spacer(Modifier.weight(1f))
                    Switch(checked = isEnabled, onCheckedChange = { isEnabled = it })
                }
                
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.label_encrypt_backup_e2ee))
                    Spacer(Modifier.weight(1f))
                    Switch(
                        checked = encryptScheduled || viewModel.secureModeEnabled, 
                        enabled = !viewModel.secureModeEnabled,
                        onCheckedChange = { 
                            if (it && !viewModel.encryptRemoteEnabled) {
                                showE2EEWarning = true
                            } else {
                                encryptScheduled = it 
                            }
                        }
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { 
                prefs.edit().apply {
                    putString("hour", hour)
                    putString("day", day)
                    putString("month", month)
                    putBoolean("enabled", isEnabled)
                    putBoolean("encrypt_scheduled_backup", encryptScheduled)
                    putString("path", backupPath)
                    apply()
                }

                if (isEnabled) {
                    val backupWorkRequest = PeriodicWorkRequestBuilder<BackupWorker>(24, TimeUnit.HOURS)
                        .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).build())
                        .build()
                    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                        "scheduled_backup",
                        ExistingPeriodicWorkPolicy.UPDATE,
                        backupWorkRequest
                    )
                } else {
                    WorkManager.getInstance(context).cancelUniqueWork("scheduled_backup")
                }

                showMessage(context, context.getString(R.string.msg_schedule_saved), long = true)
                onDismiss() 
            }) {
                Text(stringResource(R.string.btn_save))
            }
        }
    )
}

fun scheduleWebDavSync(context: Context, @Suppress("UNUSED_PARAMETER") frequency: String) {
    val wm = WorkManager.getInstance(context)
    val minutes = com.openapps.fintrack.data.WebDavSyncSchedule.shortestPeriodMinutes(context)
    if (minutes == null) {
        wm.cancelUniqueWork("webdav_sync")
        return
    }

    wm.enqueue(
        OneTimeWorkRequestBuilder<com.openapps.fintrack.data.WebDavWorker>()
            .setInputData(
                androidx.work.workDataOf(
                    com.openapps.fintrack.data.WebDavWorker.KEY_FORCE_PROFILE_ID to DbProfileManager.activeProfileId.value
                )
            )
            .build()
    )

    val syncWorkRequest = PeriodicWorkRequestBuilder<com.openapps.fintrack.data.WebDavWorker>(minutes, TimeUnit.MINUTES)
        .setConstraints(Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build())
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
        .build()

    wm.enqueueUniquePeriodicWork(
        "webdav_sync",
        ExistingPeriodicWorkPolicy.REPLACE,
        syncWorkRequest
    )

    SafeLogger.d("WebDAV Sync Scheduled for every $minutes minutes (all profiles with sync enabled)")
}

fun getDatabaseVersion(file: File): Int {
    if (!EncryptionService.isValidSQLite(file)) return 0
    var db: android.database.sqlite.SQLiteDatabase? = null
    return try {
        db = android.database.sqlite.SQLiteDatabase.openDatabase(file.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
        db.version
    } catch (e: Exception) {
        Log.e("DatabaseVersion", "Failed to get version", e)
        0
    } finally {
        db?.close()
    }
}

fun validateDatabaseSchema(file: File): Boolean = databaseSchemaProblem(file) == null

fun invalidDatabaseMessage(context: Context, file: File, messageRes: Int = R.string.msg_invalid_db_structure): String {
    val problem = databaseSchemaProblem(file)
    return context.getString(messageRes) + if (problem != null) "\n$problem" else ""
}

fun databaseSchemaProblem(file: File): String? {
    if (!file.exists() || file.length() == 0L) return "The file is empty or could not be read."
    if (!EncryptionService.isValidSQLite(file)) return "Not a plain SQLite file (${file.length()} bytes)."
    var db: android.database.sqlite.SQLiteDatabase? = null
    return try {
        db = android.database.sqlite.SQLiteDatabase.openDatabase(file.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)

        val integrity = db.rawQuery("PRAGMA integrity_check", null).use { c -> if (c.moveToFirst()) c.getString(0) ?: "" else "no result" }
        if (integrity != "ok") return "Integrity check: ${integrity.take(200)}"

        val tables = HashSet<String>()
        db.rawQuery("SELECT type, name, sql FROM sqlite_master", null).use { c ->
            while (c.moveToNext()) {
                val type = c.getString(0) ?: ""
                val name = c.getString(1) ?: ""
                val sql = c.getString(2) ?: ""
                if (type == "trigger" || type == "view" ||
                    sql.trimStart().startsWith("CREATE VIRTUAL", ignoreCase = true) ||
                    name.contains('`') || name.contains('\u0000')) {
                    return "Contains a $type that is not allowed: ${name.take(80)}"
                }
                if (type == "table") tables.add(name)
            }
        }

        val version = db.version
        if (version > 100) return "Database version $version is not supported."

        val missing = listOf("accounts", "categories").filter { it !in tables }
        if (missing.isNotEmpty()) return "Missing table: ${missing.joinToString()} (v$version, ${tables.size} tables)."
        if ("transactions" !in tables && "transaction_headers" !in tables) return "Missing transaction tables (v$version, ${tables.size} tables)."
        null
    } catch (e: Exception) {
        "${e.javaClass.simpleName}: ${e.message.orEmpty().take(200)}"
    } finally {
        db?.close()
    }
}

suspend fun importFileDirectly(
    context: Context, 
    file: File, 
    viewModel: ExpenseViewModel? = null,
    importPassword: String? = null
): Boolean = withContext(Dispatchers.IO) {
    if (viewModel != null) viewModel.isImportingDatabase = true
    ImportDiagnostics.lastError = null
    AppDatabase.databaseMutex.withLock {
        try {
            val activeProf = DbProfileManager.getActiveProfile()
            val dbFile = DbProfileManager.getProfileFile(context, activeProf)
            val xptFile = File(dbFile.path + ".xpt")
            
            AppDatabase.closeDatabase(activeProf.id)

            dbFile.parentFile?.mkdirs()

            val staged = File(dbFile.path + ".import.tmp")
            EncryptedDb.deleteDbFiles(staged)
            FileInputStream(file).use { input ->
                FileOutputStream(staged).use { output -> input.copyTo(output) }
            }
            if (!validateDatabaseSchema(staged)) {
                ImportDiagnostics.lastError = "The copied file failed validation: ${databaseSchemaProblem(staged) ?: "unknown problem"}. Your existing data was left untouched."
                EncryptionService.wipeAndDelete(staged)
                Log.e("DatabaseImport", "Import rejected: file failed validation; existing data left untouched")
                return@withLock false
            }
            com.openapps.fintrack.data.AppDatabase.sanitizeDatabaseForRoom(staged)

            val liveFiles = listOf(
                dbFile,
                File(dbFile.path + "-shm"),
                File(dbFile.path + "-wal"),
                File(dbFile.path + "-journal"),
                xptFile
            )
            val rollback = liveFiles.filter { it.exists() }.map { it to File(it.path + ".preimport") }
            rollback.forEach { (src, dst) -> EncryptionService.wipeAndDelete(dst); if (!src.renameTo(dst)) throw java.io.IOException("Cannot stage rollback for ${src.name}") }

            try {
                
                val liveKey = DatabaseKeys.keyFor(activeProf.id)
                    ?: throw java.io.IOException("Database is locked; unlock it before importing")
                try {
                    AppDatabase.withDatabaseClosed(activeProf.id) { EncryptedDb.installPlainAsEncrypted(staged, dbFile, liveKey) }
                } finally {
                    liveKey.fill(0)
                }
                EncryptionService.wipeAndDelete(staged)
            } catch (e: Exception) {
                
                EncryptedDb.deleteDbFiles(dbFile)
                rollback.forEach { (src, dst) -> dst.renameTo(src) }
                EncryptionService.wipeAndDelete(staged)
                throw e
            }
            rollback.forEach { (_, dst) -> EncryptionService.wipeAndDelete(dst) }
            EncryptionService.wipeAndDelete(File(dbFile.path + ".bak"))

            if (!importPassword.isNullOrEmpty()) {
                viewModel?.updateRemoteMasterPassword(importPassword)
            }

            if (viewModel != null) viewModel.isDatabaseDecrypted = true
            context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("db_encrypted_at_rest", false)
                .apply()
            
            Log.d("DatabaseImport", "Database file replaced successfully: ${dbFile.length()} bytes")
            true
        } catch (e: Exception) {
            ImportDiagnostics.lastError = "${e.javaClass.simpleName}: ${e.message.orEmpty()}" +
                (e.cause?.let { c -> " (caused by ${c.javaClass.simpleName}: ${c.message.orEmpty()})" } ?: "") +
                ". Your existing data was restored."
            Log.e("DatabaseImport", "Failed to import file", e)
            false
        }
    }
}

fun restartApp(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
    if (intent != null) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        (context as? Activity)?.finishAffinity()
        android.os.Process.killProcess(android.os.Process.myPid())
        kotlin.system.exitProcess(0)
    } else {
        (context as? Activity)?.recreate()
    }
}

suspend fun performBackupFile(context: Context, dbFile: File, destUri: Uri) = withContext(Dispatchers.IO) {
    try {
        if (!dbFile.exists()) {
            withContext(Dispatchers.Main) { showMessage(context, context.getString(R.string.msg_db_file_not_found), long = true) }
            return@withContext
        }
        val plainTmp = File(context.cacheDir, "backup_file_${System.currentTimeMillis()}.db")
        try {
            if (!DbProfileManager.exportProfilePlain(context, DbProfileManager.getActiveProfile(), plainTmp)) {
                withContext(Dispatchers.Main) { showMessage(context, context.getString(R.string.msg_db_file_not_found), long = true) }
                return@withContext
            }
            context.contentResolver.openOutputStream(destUri)?.use { output ->
                FileInputStream(plainTmp).use { input ->
                    input.copyTo(output)
                }
            }
        } finally {
            EncryptedDb.deleteDbFiles(plainTmp, wipePlaintext = true)
        }
        withContext(Dispatchers.Main) {
            showMessage(context, context.getString(R.string.msg_backup_saved_success))
        }
    } catch (e: Exception) {
        com.openapps.fintrack.data.SafeLogger.e("DatabaseScreen error", e)
        withContext(Dispatchers.Main) {
            showMessage(context, context.getString(R.string.msg_backup_failed) + ": ${e.message}")
        }
    }
}

data class DatabaseInfoDetails(
    val path: String,
    val sizeFormatted: String,
    val lastModifiedFormatted: String,
    val version: Int,
    val journalMode: String,
    val tableCount: Int,
    val totalTransactions: Long,
    val totalLines: Long,
    val totalAccounts: Long,
    val totalCategories: Long,
    val totalTags: Long,
    val totalLoans: Long,
    val totalBudgets: Long,
    val totalNotes: Long,
    val totalParties: Long,
    val isEncryptedAtRest: Boolean,
    val error: String? = null
)

suspend fun getDatabaseCompleteInfo(context: Context, file: File, scope: kotlinx.coroutines.CoroutineScope): DatabaseInfoDetails = withContext(Dispatchers.IO) {
    val sizeBytes = if (file.exists()) file.length() else 0L
    val sizeStr = when {
        sizeBytes < 1024 -> "$sizeBytes B"
        sizeBytes < 1024 * 1024 -> String.format(Locale.getDefault(), "%.2f KB", sizeBytes / 1024.0)
        else -> String.format(Locale.getDefault(), "%.2f MB", sizeBytes / (1024.0 * 1024.0))
    }

    val lastMod = if (file.exists()) {
        try {
            java.time.Instant.ofEpochMilli(file.lastModified())
                .atZone(java.time.ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
        } catch (e: Exception) { "Unknown" }
    } else "File Not Found"

    var version = 0
    var journalMode = "Unknown"
    var tableCount = 0
    var totalTxns = 0L
    var totalLines = 0L
    var totalAccs = 0L
    var totalCats = 0L
    var totalTags = 0L
    var totalLoans = 0L
    var totalBudgets = 0L
    var totalNotes = 0L
    var totalParties = 0L

    val encryptedFile = File(file.path + ".xpt")
    val isEncrypted = encryptedFile.exists() || EncryptedDb.looksEncrypted(file)

    var error: String? = null

    try {
        val profile = DbProfileManager.getActiveProfile()
        check(!DbProfileManager.isLockedAtRest(context, profile)) { "The database is locked. Unlock it and try again." }
        AppDatabase.databaseMutex.withLock {
            val helper = AppDatabase.getDatabase(context, scope).openHelper
            checkNotNull(helper.databaseName) { "The database could not be opened: its key is not available. Close the app, unlock the phone and open it again." }
            val db = helper.readableDatabase
            fun number(sql: String): Long = db.query(sql).use { if (it.moveToFirst()) it.getLong(0) else 0L }
            fun countTable(table: String): Long = number("SELECT count(*) FROM `$table`")

            version = db.version
            journalMode = db.query("PRAGMA journal_mode").use { if (it.moveToFirst()) it.getString(0).uppercase() else "Unknown" }
            tableCount = number("SELECT count(*) FROM sqlite_master WHERE type='table' AND name NOT LIKE 'android_%' AND name NOT LIKE 'sqlite_%'").toInt()
            totalTxns = countTable("transaction_headers")
            totalLines = countTable("transaction_lines")
            totalAccs = countTable("accounts")
            totalCats = countTable("categories")
            totalTags = countTable("tags")
            totalLoans = countTable("loans")
            totalBudgets = countTable("budgets")
            totalNotes = countTable("notes")
            totalParties = countTable("parties")
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("DatabaseInfo", "Error reading database info", e)
        error = e.message ?: e.javaClass.simpleName
    }

    DatabaseInfoDetails(
        path = file.absolutePath,
        sizeFormatted = sizeStr,
        lastModifiedFormatted = lastMod,
        version = version,
        journalMode = journalMode,
        tableCount = tableCount,
        totalTransactions = totalTxns,
        totalLines = totalLines,
        totalAccounts = totalAccs,
        totalCategories = totalCats,
        totalTags = totalTags,
        totalLoans = totalLoans,
        totalBudgets = totalBudgets,
        totalNotes = totalNotes,
        totalParties = totalParties,
        isEncryptedAtRest = isEncrypted,
        error = error
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        Spacer(Modifier.width(8.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

suspend fun unlockForKeyStore(context: Context): Boolean {
    var c: Context? = context
    while (c is android.content.ContextWrapper && c !is com.openapps.fintrack.MainActivity) c = c.baseContext
    val act = c as? com.openapps.fintrack.MainActivity ?: return true
    return kotlinx.coroutines.withTimeoutOrNull(120_000) {
        kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { cont ->
            act.authenticateForKeyAccess { if (cont.isActive) cont.resumeWith(Result.success(true)) }
        }
    } ?: false
}
