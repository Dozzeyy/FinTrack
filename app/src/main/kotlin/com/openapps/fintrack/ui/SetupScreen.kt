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

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.openapps.fintrack.R
import com.openapps.fintrack.data.EncryptedPrefsHelper
import kotlinx.coroutines.launch

@Composable
fun SetupScreen(viewModel: ExpenseViewModel, onComplete: () -> Unit) {
    val context = LocalContext.current
    val passwordsNotMatchMsg = stringResource(R.string.msg_passwords_not_match)
    val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
    val backupPrefs = context.getSharedPreferences("backup_prefs", Context.MODE_PRIVATE)
    
    var selectedPath by remember { mutableStateOf("Not Selected") }
    var isPathSelected by remember { mutableStateOf(false) }
    
    var scheduleBackupEnabled by remember { mutableStateOf(true) }
    var e2eeEnabled by remember { mutableStateOf(false) }
    var showRemoteEncryptPassDialog by remember { mutableStateOf(false) }
    var tempPassword by remember { mutableStateOf("") }
    val setupScope = rememberCoroutineScope()
    var setupStep by remember { mutableStateOf<String?>(null) }
    var setupJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    if (showRemoteEncryptPassDialog) {
        var pass by remember { mutableStateOf("") }
        var confirmPass by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        
        AlertDialog(
            onDismissRequest = { 
                if (setupStep == null) {
                    showRemoteEncryptPassDialog = false 
                    e2eeEnabled = false
                }
            },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.title_set_backup_password), color = MaterialTheme.colorScheme.primary) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.msg_password_responsibility),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    Text(stringResource(R.string.msg_backup_password_desc))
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
                    setupStep?.let { step ->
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
                    if (pass != confirmPass) { error = passwordsNotMatchMsg; return@Button }
                    error = null
                    setupJob = setupScope.launch {
                        setupStep = context.getString(R.string.db_apply_preparing)
                        val chars = pass.toCharArray()
                        val (result, detail) = try {
                            viewModel.applyMasterPasswordToActiveDb(chars, enableEncryptRemote = true) {
                                setupStep = context.getString(R.string.db_apply_unlock)
                                val ok = unlockForKeyStore(context)
                                if (ok) setupStep = context.getString(R.string.db_apply_applying)
                                ok
                            }
                        } finally { chars.fill('\u0000') }
                        setupStep = null
                        setupJob = null
                        when (result) {
                            ExpenseViewModel.ApplyMasterResult.APPLIED -> {
                                tempPassword = pass
                                e2eeEnabled = true
                                showRemoteEncryptPassDialog = false
                            }
                            ExpenseViewModel.ApplyMasterResult.CANCELLED -> error = context.getString(R.string.db_apply_cancelled)
                            ExpenseViewModel.ApplyMasterResult.UNLOCK_EXPIRED -> error = context.getString(R.string.db_apply_unlock_expired)
                            else -> error = context.getString(R.string.db_apply_failed, detail ?: "—")
                        }
                    }
                }, enabled = pass.isNotEmpty() && confirmPass.isNotEmpty() && setupStep == null) {
                    Text(stringResource(R.string.btn_set_enable))
                }
            },
            dismissButton = {
                TextButton(onClick = { 
                    setupJob?.cancel(); setupJob = null; setupStep = null
                    showRemoteEncryptPassDialog = false 
                    e2eeEnabled = false
                }) { Text(stringResource(R.string.btn_cancel)) }
            }
        )
    }

    val pathLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { uri ->
            uri?.let {
                selectedPath = it.toString()
                isPathSelected = true
                try {
                    val takeFlags: Int = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    context.contentResolver.takePersistableUriPermission(it, takeFlags)
                    
                    backupPrefs.edit()
                        .putString("path", it.toString())
                        .putBoolean("enabled", scheduleBackupEnabled)
                        .putBoolean("encrypt_scheduled_backup", e2eeEnabled)
                        .apply()
                } catch (e: Exception) {
                    com.openapps.fintrack.data.SafeLogger.e("SetupScreen error", e)
                }
            }
        }
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            stringResource(R.string.title_welcome_fintrack),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center
        )
        
        Spacer(Modifier.height(16.dp))
        
        Text(
            stringResource(R.string.msg_setup_welcome_desc),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        
        Spacer(Modifier.height(32.dp))
        
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(stringResource(R.string.label_backup_location), style = MaterialTheme.typography.labelSmall)
                Text(selectedPath, style = MaterialTheme.typography.bodySmall)
            }
        }
        
        Spacer(Modifier.height(24.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(stringResource(R.string.btn_schedule_backup), style = MaterialTheme.typography.bodyLarge)
            Switch(
                checked = scheduleBackupEnabled,
                onCheckedChange = { scheduleBackupEnabled = it }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(stringResource(R.string.label_e2ee_encryption), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.label_encrypted_backup_files), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            Switch(
                checked = e2eeEnabled,
                onCheckedChange = { 
                    if (it) {
                        showRemoteEncryptPassDialog = true
                    } else {
                        e2eeEnabled = false
                        tempPassword = ""
                    }
                }
            )
        }

        Spacer(Modifier.height(16.dp))
        
        Button(
            onClick = { 
                try {
                    pathLauncher.launch(null) 
                } catch (e: Exception) {
                    com.openapps.fintrack.data.SafeLogger.e("SetupScreen error", e)
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isPathSelected) stringResource(R.string.btn_change_backup_folder) else stringResource(R.string.btn_select_backup_folder))
        }
        
        Spacer(Modifier.height(24.dp))
        
        Button(
            onClick = {
                backupPrefs.edit()
                    .putBoolean("enabled", scheduleBackupEnabled)
                    .putBoolean("encrypt_scheduled_backup", e2eeEnabled)
                    .apply()
                if (scheduleBackupEnabled && isPathSelected) {
                    viewModel.scheduleBackup(context)
                }
                prefs.edit().putBoolean("setup_complete", true).apply()
                viewModel.triggerRefresh()
                onComplete()
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = isPathSelected,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
        ) {
            Text(stringResource(R.string.btn_get_started))
        }

        Spacer(Modifier.height(8.dp))

        TextButton(
            onClick = {
                prefs.edit().putBoolean("setup_complete", true).apply()
                backupPrefs.edit().putBoolean("enabled", false).apply()
                onComplete()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.btn_skip_setup))
        }
    }
}
