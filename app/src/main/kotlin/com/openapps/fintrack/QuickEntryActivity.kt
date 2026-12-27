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

package com.openapps.fintrack

import android.os.Bundle
import android.widget.Toast
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.openapps.fintrack.ui.ExpenseViewModel
import com.openapps.fintrack.ui.QuickEntryScreen
import com.openapps.fintrack.ui.FinSnackbarRoot
import com.openapps.fintrack.ui.theme.FinTrackTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class QuickEntryActivity : AppCompatActivity() {
    private val viewModel: ExpenseViewModel by viewModels()
    private val isDecryptionRequired = mutableStateOf(false)
    private val isDecrypting = mutableStateOf(false)
    private val decryptionProgress = mutableStateOf(0f)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isDecryptionRequired.value = viewModel.checkDatabaseEncryptionStatus()

        setContent {
            val decryptionRequired by isDecryptionRequired
            val decrypting by isDecrypting
            val progress by decryptionProgress

            FinTrackTheme(
                theme = viewModel.currentTheme,
                primaryColor = viewModel.currentPrimaryColor,
                surfaceColor = viewModel.currentSurfaceColor,
                dynamicColor = viewModel.useDynamicColor
            ) {
                val disableScreenshots = viewModel.disableScreenshots
                LaunchedEffect(disableScreenshots) {
                    if (disableScreenshots) {
                        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (decryptionRequired) {
                        DecryptionScreen(
                            isProcessing = decrypting,
                            progress = progress,
                            onDecrypt = { password ->
                                isDecrypting.value = true
                                decryptionProgress.value = 0.05f
                                lifecycleScope.launch {
                                    val success = viewModel.decryptDatabaseAtRest(password) { p ->
                                        decryptionProgress.value = 0.1f + (p * 0.9f)
                                    }
                                    if (success) {
                                        isDecryptionRequired.value = false
                                        viewModel.triggerRefresh()
                                    } else {
                                        Toast.makeText(this@QuickEntryActivity, getString(R.string.msg_incorrect_password), Toast.LENGTH_LONG).show()
                                    }
                                    isDecrypting.value = false
                                }
                            }
                        )
                    } else {
                        FinSnackbarRoot { QuickEntryScreen(viewModel = viewModel, onExit = { finish() }) }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (viewModel.secureModeEnabled && !viewModel.isPickingFile && !viewModel.isImportingDatabase && !isChangingConfigurations) {
            viewModel.encryptDatabaseAtRest()
        }
    }

    override fun onStart() {
        super.onStart()
        if (!isDecrypting.value) {
            val required = viewModel.checkDatabaseEncryptionStatus()
            isDecryptionRequired.value = required
            if (!required && !viewModel.isDatabaseDecrypted) {
                lifecycleScope.launch { viewModel.refreshDatabase(false) }
            }
        }
    }
}
