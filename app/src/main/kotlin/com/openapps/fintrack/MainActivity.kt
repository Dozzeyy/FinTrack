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

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import android.view.WindowManager
import androidx.activity.viewModels
import androidx.compose.ui.res.stringResource
import com.openapps.fintrack.ui.*
import com.openapps.fintrack.ui.theme.FinTrackTheme
import dagger.hilt.android.AndroidEntryPoint
import java.io.File


import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState


@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private var lockHandler = Handler(Looper.getMainLooper())
    private val viewModel: ExpenseViewModel by viewModels()
    private val isLockedState = mutableStateOf(false)
    private val isDecryptionRequired = mutableStateOf(false)
    private val isDecrypting = mutableStateOf(false)
    private val decryptionProgress = mutableStateOf(0f)
    private var lastInteractionTime: Long = System.currentTimeMillis()
    private val currentExtras = mutableStateOf<Bundle?>(null)
    private var activeBiometricPrompt: BiometricPrompt? = null

    override fun onDestroy() {
        viewModel.keyAuthRequester = null
        super.onDestroy()
    }

    private fun cancelPendingAuthentication() {
        try { activeBiometricPrompt?.cancelAuthentication() } catch (_: Exception) {}
        activeBiometricPrompt = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        currentExtras.value = intent.extras

        viewModel.keyAuthRequester = { onSuccess -> authenticateForKeyAccess(onSuccess) }
        
        try {
            val pInfo = packageManager.getPackageInfo(packageName, 0)
            val version = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                pInfo.longVersionCode.toInt()
            } else {
                pInfo.versionCode
            }
            viewModel.checkAppUpdate(version)
        } catch (e: Exception) {}

        isDecryptionRequired.value = viewModel.checkDatabaseEncryptionStatus()
        
        val prefs = getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        val appLockEnabledOnStart = prefs.getBoolean("app_lock_enabled", false)

        isLockedState.value = appLockEnabledOnStart

        setContent {
            val isLocked by isLockedState
            val keyNeeded by com.openapps.fintrack.data.AppDatabase.keyNeeded.collectAsState()
            val decryptionRequired by isDecryptionRequired
            val decrypting by isDecrypting
            val progress by decryptionProgress
            val themeToUse = viewModel.currentTheme
            val primaryColor = viewModel.currentPrimaryColor
            val surfaceColor = viewModel.currentSurfaceColor

            FinTrackTheme(theme = themeToUse, primaryColor = primaryColor, surfaceColor = surfaceColor, dynamicColor = viewModel.useDynamicColor) {
                val disableScreenshots = viewModel.disableScreenshots
                LaunchedEffect(disableScreenshots) {
                    if (disableScreenshots) {
                        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }

                FinSnackbarRoot {
                ImportFailureDialogHost()
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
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
                                        Toast.makeText(this@MainActivity, getString(R.string.msg_incorrect_password), Toast.LENGTH_LONG).show()
                                    }
                                    isDecrypting.value = false
                                }
                            }
                        )
                    } else if (decrypting) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(progress = progress)
                                Spacer(Modifier.height(8.dp))
                                Text(stringResource(R.string.msg_decrypting_secure_data, (progress * 100).toInt()), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    } else if (!isLocked && keyNeeded) {
                        DatabaseKeyUnlockScreen(onUnlock = { authenticateForKeyAccess { unlockDatabaseKey() } })
                    } else if (!isLocked) {
                        FinTrackApp(
                            viewModel = viewModel, 
                            extras = currentExtras.value,
                            onRequireAuth = { onAuthSuccess ->
                                authenticate(onAuthSuccess)
                            },
                            isLocked = isLocked,
                            onUnlock = { isLockedState.value = false }
                        )
                    } else {
                        UnlockScreen(
                            onUnlock = {
                                isLockedState.value = false
                                if (com.openapps.fintrack.data.AppDatabase.keyNeeded.value) unlockDatabaseKey()
                            }
                        )
                    }
                }
                }
            }
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        lastInteractionTime = System.currentTimeMillis()
        resetLockTimer()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val extras = intent.extras
        currentExtras.value = extras
        
    }

    override fun onResume() {
        super.onResume()
        val elapsed = System.currentTimeMillis() - lastInteractionTime
        val timeoutStr = viewModel.inactivityTimeout
        val timeoutMillis = getTimeoutMillis(timeoutStr)
        
        if (viewModel.appLockEnabled && elapsed > timeoutMillis) {
            com.openapps.fintrack.ai.AiSessionEvents.notifyLocked()
            isLockedState.value = true
        }
        resetLockTimer()
    }

    override fun onStop() {
        super.onStop()
        if (viewModel.secureModeEnabled && !viewModel.isPickingFile && !viewModel.isImportingDatabase && !isChangingConfigurations) {
            com.openapps.fintrack.ai.AiSessionEvents.notifyLocked()
            viewModel.encryptDatabaseAtRest()
        }
    }

    override fun onStart() {
        super.onStart()
        
        com.openapps.fintrack.data.SecureLockNotifier.consumePendingMessage(this)?.let { msg ->
            com.openapps.fintrack.data.SecureLockNotifier.clearNotification(this)
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            Toast.makeText(this, getString(R.string.msg_secure_lock_failed_hint), Toast.LENGTH_LONG).show()
        }
        if (!isDecrypting.value) {
            val required = viewModel.checkDatabaseEncryptionStatus()
            isDecryptionRequired.value = required
            
            if (!required && !viewModel.isDatabaseDecrypted) {
                lifecycleScope.launch {
                    viewModel.refreshDatabase(false)
                }
            }
            
            if (!required) viewModel.reconcileEncryptionMode()
        }
    }

    override fun onPause() {
        super.onPause()
        getSharedPreferences("app_settings", Context.MODE_PRIVATE).edit()
            .putLong("last_exit_time", System.currentTimeMillis())
            .apply()
    }

    private fun getTimeoutMillis(timeoutStr: String): Long {
        return when (timeoutStr) {
            "5 seconds" -> 5_000L
            "15 seconds" -> 15_000L
            "30 seconds" -> 30_000L
            "1 minute" -> 60_000L
            "2 minute" -> 120_000L
            "5 minute" -> 300_000L
            "10 minute" -> 600_000L
            "30 minutes" -> 1_800_000L
        
            "keep unlocked until app closure" -> 3_600_000L
            else -> 30_000L
        }
    }

    private fun resetLockTimer() {
        lockHandler.removeCallbacksAndMessages(null)
        val timeoutStr = viewModel.inactivityTimeout

        val millis = getTimeoutMillis(timeoutStr)

        lockHandler.postDelayed({
            val now = System.currentTimeMillis()
            if (viewModel.appLockEnabled && (now - lastInteractionTime >= millis)) {
                com.openapps.fintrack.ai.AiSessionEvents.notifyLocked()
                isLockedState.value = true
            }
        }, millis)
    }

    private fun unlockDatabaseKey() {
        lifecycleScope.launch {
            com.openapps.fintrack.data.AppDatabase.retryAfterUnlock()
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.openapps.fintrack.data.AppDatabase.isRealDatabaseAvailable(this@MainActivity) }.getOrDefault(false)
            }
            if (ok) {
                viewModel.triggerRefresh()
                viewModel.reloadRecurring()
                val prefs = getSharedPreferences("app_settings", Context.MODE_PRIVATE)
                if (prefs.getBoolean("sms_catchup_after_unlock", false)) {
                    prefs.edit().remove("sms_catchup_after_unlock").apply()
                    runCatching { viewModel.processPendingSmsManually() }
                }
            } else {
                Toast.makeText(this@MainActivity, getString(R.string.msg_db_key_still_locked), Toast.LENGTH_LONG).show()
            }
        }
    }

    fun authenticateForKeyAccess(onSuccess: () -> Unit) {
        val auths = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auths) != BiometricManager.BIOMETRIC_SUCCESS) onSuccess()
        else authenticate(onSuccess)
    }

    fun authenticate(onSuccess: () -> Unit) {
        val executor = ContextCompat.getMainExecutor(this)
        val biometricManager = BiometricManager.from(this)
        
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or 
                             BiometricManager.Authenticators.DEVICE_CREDENTIAL
        
        val canAuth = biometricManager.canAuthenticate(authenticators)
        
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(
                applicationContext, 
                getString(R.string.msg_secure_unlock_unavailable), 
                Toast.LENGTH_LONG
            ).show()
            return 
        }

        val biometricPrompt = BiometricPrompt(this, executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED && 
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                        Toast.makeText(applicationContext, getString(R.string.label_auth_error_colon) + " $errString", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    Toast.makeText(applicationContext, getString(R.string.msg_auth_failed), Toast.LENGTH_SHORT).show()
                }
            })

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.title_fintrack_secure))
            .setSubtitle(getString(R.string.msg_confirm_identity))
            .setAllowedAuthenticators(authenticators)
            .build()

        try {
            activeBiometricPrompt = biometricPrompt
            biometricPrompt.authenticate(promptInfo)
        } catch (e: Exception) {
            com.openapps.fintrack.data.SafeLogger.e("MainActivity error", e)
            Toast.makeText(applicationContext, "Authentication error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
fun DatabaseKeyUnlockScreen(onUnlock: () -> Unit) {
    LaunchedEffect(Unit) { onUnlock() }
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.Lock, null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.title_db_key_locked), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(stringResource(R.string.msg_db_key_locked), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onUnlock) { Text(stringResource(R.string.btn_unlock_data)) }
        }
    }
}

@Composable
fun UnlockScreen(onUnlock: () -> Unit) {
    val context = LocalContext.current

    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(stringResource(R.string.title_fintrack_locked), style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))

        Text(stringResource(R.string.msg_confirm_identity_continue))
        Spacer(Modifier.height(16.dp))
        Button(onClick = { 
            (context as MainActivity).authenticate { onUnlock() }
        }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.btn_unlock))
        }
        
        LaunchedEffect(Unit) {
            (context as MainActivity).authenticate { onUnlock() }
        }
    }
}

@Composable
fun DecryptionScreen(isProcessing: Boolean, progress: Float, onDecrypt: (String) -> Unit) {
    var password by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Default.Lock, 
            null, 
            modifier = Modifier.size(64.dp), 
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.label_ultra_secure_mode), 
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.msg_db_encrypted_rest), 
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
        )
        Spacer(Modifier.height(24.dp))

        if (isProcessing) {
            CircularProgressIndicator(progress = progress, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.label_decrypting_val, (progress * 100).toInt()),
                color = MaterialTheme.colorScheme.onBackground
            )
        } else {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(stringResource(R.string.label_master_password)) },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { onDecrypt(password) }, 
                modifier = Modifier.fillMaxWidth(),
                enabled = password.isNotEmpty()
            ) {
                Text(stringResource(R.string.btn_decrypt_open))
            }
        }
    }
}

@Composable
fun FinTrackApp(
    viewModel: ExpenseViewModel, 
    startRoute: String = "home", 
    extras: Bundle? = null,
    onRequireAuth: (() -> Unit) -> Unit,
    isLocked: Boolean = false,
    onUnlock: () -> Unit = {}
) {
    val navController = rememberNavController()
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route
    
    val context = LocalContext.current
    val isSetupComplete = remember {
        context.getSharedPreferences("app_settings", Context.MODE_PRIVATE).getBoolean("setup_complete", false)
    }
    
    val initialRoute = if (isSetupComplete) startRoute else "setup"

    if (viewModel.showWhatIsNew) {
        AlertDialog(
            onDismissRequest = { viewModel.showWhatIsNew = false },
            title = { Text(stringResource(R.string.title_whats_new)) },
    
            text = {
                Box(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(viewModel.keyChanges)
                }
            },

            confirmButton = {
                Button(onClick = { viewModel.showWhatIsNew = false }) {
                    Text(stringResource(R.string.btn_ok))
                }
            }
        )
    }

    LaunchedEffect(extras) {
        
        val navigateTo = extras?.getString("navigate_to")?.takeIf { it == "add_transaction" || it == "settings" }
        if (navigateTo != null && isSetupComplete) {
            navController.navigate(navigateTo)
        }
    }

    Box(Modifier.fillMaxSize()) {
        NavHost(
            navController = navController, 
            startDestination = initialRoute,
            enterTransition = { fadeIn() + slideInHorizontally { it } },
            exitTransition = { fadeOut() + slideOutHorizontally { -it } },
            popEnterTransition = { fadeIn() + slideInHorizontally { -it } },
            popExitTransition = { fadeOut() + slideOutHorizontally { it } }
        ) {
            composable("setup") {
                SetupScreen(viewModel = viewModel, onComplete = {
                    navController.navigate("permissions") {
                        popUpTo("setup") { inclusive = true }
                    }
                })
            }
            composable("home") {
                HomeScreen(
                    viewModel = viewModel,
                    onNavigate = { route -> 
                        navController.navigate(route) {
                            launchSingleTop = true
                        }
                    }
                )
            }
            composable("sms_inbox") {
                SmsInboxScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onNavigate = { route -> navController.navigate(route) }
                )
            }
            composable("add_transaction") {
                AddTransactionScreen(
                    viewModel = viewModel, 
                    onBack = { navController.popBackStack() },
                    onNavigate = { navController.navigate(it) },
                    initialData = extras
                )
            }
            composable("add_transaction_template") {
                val bundle = Bundle().apply { putBoolean("template_mode", true) }
                AddTransactionScreen(
                    viewModel = viewModel, 
                    onBack = { navController.popBackStack() },
                    onNavigate = { navController.navigate(it) },
                    initialData = bundle
                )
            }
            composable("recurring") {
                RecurringScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onNavigate = { navController.navigate(it) }
                )
            }
            composable("templates") {
                TemplatesScreen(
                    viewModel = viewModel,
                    onNavigate = { route, _ -> navController.navigate(route) },
                    onBack = { navController.popBackStack() }
                )
            }
            composable("add_category") {
                AddCategoryScreen(
                    viewModel = viewModel, 
                    onNavigate = { route -> navController.navigate(route) },
                    onBack = { navController.popBackStack() }
                )
            }
            composable("payees") {
                PayeesScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable("manage_merchants") {
                ManageMerchantsScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable("manage_categories") {
                ManageCategoriesScreen(
                    viewModel = viewModel,
                    onEditCategory = { navController.navigate("add_category") },
                    onEditAccount = { navController.navigate("add_category") },
                    onBack = { navController.popBackStack() }
                )
            }
            composable("manage_heads") {
                ManageHeadsScreen(
                    viewModel = viewModel,
                    onEditMajor = { navController.navigate("add_head") },
                    onEditMinor = { navController.navigate("add_head") },
                    onBack = { navController.popBackStack() }
                )
            }
            composable("add_head") {
                AddHeadScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable("tags_main") {
                TagsMainScreen(
                    viewModel = viewModel,
                    onNavigate = { navController.navigate(it) },
                    onBack = { navController.popBackStack() }
                )
            }
            composable("add_tag") {
                AddTagScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable("manage_tags") {
                ManageTagsScreen(
                    viewModel = viewModel,
                    onEditTag = { navController.navigate("add_tag") },
                    onBack = { navController.popBackStack() }
                )
            }
            composable("summary_by_tags") {
                TagSummaryScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable("summary") {
                SummaryScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable("travel_planner") {
                TravelPlannerScreen(viewModel = viewModel, onBack = { navController.popBackStack() }, onNavigate = { navController.navigate(it) })
            }
            composable("credit_cards") {
                CreditCardDashboard(viewModel = viewModel, onBack = { navController.popBackStack() }, onNavigate = { navController.navigate(it) })
            }
            composable("subscriptions") {
                SubscriptionDashboard(viewModel = viewModel, onBack = { navController.popBackStack() }, onNavigate = { navController.navigate(it) })
            }
            composable("forecast") {
                ForecastScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable("investments") {
                InvestmentsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable("fixed_deposits") {
                FixedDepositsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable("settings") {
                SettingsScreen(viewModel = viewModel, onBack = { navController.popBackStack() }, onNavigate = { navController.navigate(it) }, onRequireAuth = onRequireAuth)
            }
            composable("permissions") {
                PermissionsScreen(onBack = { 
                    if (navController.previousBackStackEntry == null) {
                        navController.navigate("home") {
                            popUpTo("permissions") { inclusive = true }
                        }
                    } else {
                        navController.popBackStack()
                    }
                })
            }
            composable("database") {
                DatabaseScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable("contact") {
                ContactScreen(onBack = { navController.popBackStack() })
            }
            composable("performance") {
                PerformanceScreen(viewModel = viewModel, onBack = { navController.popBackStack() }, onNavigate = { navController.navigate(it) })
            }
            composable("import_statement") {
                ImportStatementScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onNavigate = { navController.navigate(it) }
                )
            }
            composable("budgets_main") {
                BudgetsMainScreen(
                    onNavigate = { navController.navigate(it) },
                    onBack = { navController.popBackStack() }
                )
            }
            composable("manage_budgets") {
                ManageBudgetsScreen(
                    viewModel = viewModel,
                    onEditBudget = { navController.navigate("add_budget") },
                    onBack = { navController.popBackStack() },
                    onNavigate = { navController.navigate(it) }
                )
            }
            composable("category_compare/{id}") { entry ->
                CategoryCompareScreen(
                    viewModel = viewModel,
                    categoryId = entry.arguments?.getString("id")?.toIntOrNull() ?: -1,
                    onBack = { navController.popBackStack() },
                    onNavigate = { navController.navigate(it) }
                )
            }
            composable("type_compare/{type}") { entry ->
                CategoryCompareScreen(
                    viewModel = viewModel,
                    categoryId = -1,
                    onBack = { navController.popBackStack() },
                    onNavigate = { navController.navigate(it) },
                    typeFilter = entry.arguments?.getString("type") ?: "expense"
                )
            }
            composable("budget_plan") {
                BudgetPlanScreen(viewModel = viewModel, onBack = { navController.popBackStack() }, onSuggest = { navController.navigate("budget_suggest") })
            }
            composable("budget_suggest") {
                BudgetSuggestScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable("add_budget") {
                AddBudgetScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable("budget_vs_actual") {
                BudgetComparisonScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable("notes") {
                NotesScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable("tutorial") {
                TutorialScreen(onBack = { navController.popBackStack() })
            }
            composable("rules") {
                RulesScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
            composable("goals") {
                GoalsScreen(viewModel = viewModel, onBack = { navController.popBackStack() }, onNavigate = { navController.navigate(it) })
            }
            composable("calculators") {
                CalculatorsScreen(viewModel = viewModel, onNavigate = { navController.navigate(it) })
            }
            composable("insights_config") {
                InsightsConfigScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable("ai_chat") {
                com.openapps.fintrack.ai.ui.AiChatScreen(onBack = { navController.popBackStack() })
            }
            composable("vehicles") {
                VehiclesScreen(viewModel = viewModel, onNavigate = { navController.navigate(it) }, onOpenDrawer = { navController.popBackStack() })
            }
        }
        
        if (isLocked) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                UnlockScreen(onUnlock = onUnlock)
            }
        }
    }
}
