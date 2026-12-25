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

import androidx.compose.ui.res.stringResource
import com.openapps.fintrack.R
import androidx.annotation.StringRes
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

data class PermissionInfo(
    val permissions: List<String>,
    @StringRes val name: Int,
    @StringRes val summary: Int,
    val runtime: Boolean,
    val details: List<Pair<Int, Int>> = emptyList()
) {
    val permission: String get() = permissions.first()
}

private val H_USED_FOR = R.string.perm_h_used_for
private val H_WHEN = R.string.perm_h_when
private val H_DATA = R.string.perm_h_data
private val H_LEAVES = R.string.perm_h_leaves
private val H_DENIED = R.string.perm_h_denied

internal fun runtimePermissionDisclosures(sdk: Int, needsLocalNetworkPrompt: Boolean): List<PermissionInfo> {
    val list = mutableListOf(
        PermissionInfo(
            permissions = listOf(Manifest.permission.RECEIVE_SMS),
            name = R.string.perm_sms_receive_name,
            summary = R.string.perm_sms_receive_summary,
            runtime = true,
            details = listOf(
                H_USED_FOR to R.string.perm_sms_receive_used,
                H_WHEN to R.string.perm_sms_receive_when,
                H_DATA to R.string.perm_sms_receive_data,
                H_LEAVES to R.string.perm_sms_receive_leaves,
                H_DENIED to R.string.perm_sms_receive_denied
            )
        ),
        PermissionInfo(
            permissions = listOf(Manifest.permission.READ_SMS),
            name = R.string.perm_sms_read_name,
            summary = R.string.perm_sms_read_summary,
            runtime = true,
            details = listOf(
                H_USED_FOR to R.string.perm_sms_read_used,
                H_WHEN to R.string.perm_sms_read_when,
                H_DATA to R.string.perm_sms_read_data,
                H_LEAVES to R.string.perm_sms_read_leaves,
                H_DENIED to R.string.perm_sms_read_denied
            )
        ),
        PermissionInfo(
            permissions = listOf(Manifest.permission.CAMERA),
            name = R.string.perm_camera_name,
            summary = R.string.perm_camera_summary,
            runtime = true,
            details = listOf(
                H_USED_FOR to R.string.perm_camera_used,
                H_WHEN to R.string.perm_camera_when,
                H_DATA to R.string.perm_camera_data,
                H_LEAVES to R.string.perm_camera_leaves,
                H_DENIED to R.string.perm_camera_denied
            )
        )
    )

    if (sdk >= Build.VERSION_CODES.TIRAMISU) list.add(notificationsDisclosure(runtime = true))
    if (needsLocalNetworkPrompt) list.add(localNetworkDisclosure(runtime = true))
    return list
}

private fun notificationsDisclosure(runtime: Boolean) = PermissionInfo(
    permissions = listOf("android.permission.POST_NOTIFICATIONS"),
    name = R.string.perm_notif_name,
    summary = R.string.perm_notif_summary,
    runtime = runtime,
    details = listOf(
        H_USED_FOR to R.string.perm_notif_used,
        H_DATA to R.string.perm_notif_data,
        H_LEAVES to R.string.perm_notif_leaves,
        H_DENIED to R.string.perm_notif_denied
    )
)

private fun localNetworkDisclosure(runtime: Boolean) = PermissionInfo(
    permissions = listOf(com.openapps.fintrack.data.ServerManager.LOCAL_NETWORK_PERMISSION),
    name = R.string.perm_localnet_name,
    summary = R.string.perm_localnet_summary,
    runtime = runtime,
    details = listOf(
        H_USED_FOR to R.string.perm_localnet_used,
        H_WHEN to R.string.perm_localnet_when,
        H_DATA to R.string.perm_localnet_data,
        H_LEAVES to R.string.perm_localnet_leaves,
        H_DENIED to if (runtime) R.string.perm_localnet_denied_runtime else R.string.perm_localnet_denied_auto
    )
)

internal fun installTimeDisclosures(sdk: Int, needsLocalNetworkPrompt: Boolean): List<PermissionInfo> {
    val list = mutableListOf(
        PermissionInfo(
            permissions = listOf(Manifest.permission.INTERNET),
            name = R.string.perm_internet_name,
            summary = R.string.perm_internet_summary,
            runtime = false,
            details = listOf(
                R.string.perm_h_every_connection to R.string.perm_internet_connections,
                R.string.perm_h_ai to R.string.perm_internet_ai,
                H_DENIED to R.string.perm_internet_denied
            )
        ),
        PermissionInfo(
            permissions = listOf(Manifest.permission.ACCESS_NETWORK_STATE),
            name = R.string.perm_netstate_name,
            summary = R.string.perm_netstate_summary,
            runtime = false,
            details = listOf(
                H_USED_FOR to R.string.perm_netstate_used,
                H_LEAVES to R.string.perm_netstate_leaves
            )
        ),
        PermissionInfo(
            permissions = listOf(Manifest.permission.RECEIVE_BOOT_COMPLETED),
            name = R.string.perm_boot_name,
            summary = R.string.perm_boot_summary,
            runtime = false,
            details = listOf(
                H_USED_FOR to R.string.perm_boot_used,
                H_DATA to R.string.perm_boot_data,
                H_LEAVES to R.string.perm_no
            )
        ),
        PermissionInfo(
            permissions = listOf(
                Manifest.permission.FOREGROUND_SERVICE,
                "android.permission.FOREGROUND_SERVICE_DATA_SYNC"
            ),
            name = R.string.perm_fgs_name,
            summary = R.string.perm_fgs_summary,
            runtime = false,
            details = listOf(
                H_USED_FOR to R.string.perm_fgs_used,
                H_WHEN to R.string.perm_fgs_when,
                H_LEAVES to R.string.perm_fgs_leaves
            )
        )
    )

    if (sdk < Build.VERSION_CODES.TIRAMISU) list.add(notificationsDisclosure(runtime = false))
    if (!needsLocalNetworkPrompt) list.add(localNetworkDisclosure(runtime = false))

    list.add(
        PermissionInfo(
            permissions = listOf(
                "android.permission.USE_BIOMETRIC",
                "android.permission.USE_FINGERPRINT",
                "android.permission.WAKE_LOCK",
                "<app>.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
            ),
            name = R.string.perm_libs_name,
            summary = R.string.perm_libs_summary,
            runtime = false,
            details = listOf(
                R.string.perm_h_biometric to R.string.perm_libs_biometric,
                R.string.perm_h_wake_lock to R.string.perm_libs_wake,
                R.string.perm_h_internal_receiver to R.string.perm_libs_internal
            )
        )
    )
    return list
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
    val isSetupComplete = prefs.getBoolean("setup_complete", false)

    var refreshKey by remember { mutableIntStateOf(0) }
    val needsLocalNetwork = com.openapps.fintrack.data.ServerManager.needsLocalNetworkPermission()

    val runtimePermissions = remember(refreshKey) {
        runtimePermissionDisclosures(Build.VERSION.SDK_INT, needsLocalNetwork)
    }
    val installPermissions = remember { installTimeDisclosures(Build.VERSION.SDK_INT, needsLocalNetwork) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_app_permissions)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.btn_back))
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(R.string.msg_restricted_settings_note),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Text(
                    stringResource(R.string.perm_intro),
                    style = MaterialTheme.typography.bodyMedium
                )
                SectionHeader(stringResource(R.string.perm_section_runtime))
            }

            items(runtimePermissions, key = { "r" + it.name }) { info ->
                PermissionItem(info, context) { refreshKey++ }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }

            item {
                SectionHeader(stringResource(R.string.perm_section_install))
                Text(
                    stringResource(R.string.perm_section_install_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
                Spacer(Modifier.height(8.dp))
            }

            items(installPermissions, key = { "i" + it.name }) { info ->
                PermissionItem(info, context) {}
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }

            item {
                SectionHeader(stringResource(R.string.perm_section_not_requested))
                Text(stringResource(R.string.perm_not_requested), style = MaterialTheme.typography.bodySmall)

                Button(
                    onClick = {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                        context.startActivity(intent)
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                ) {
                    Text(stringResource(R.string.btn_open_system_settings))
                }

                if (isSetupComplete) {
                    TextButton(
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    ) {
                        Text(stringResource(R.string.btn_skip_continue))
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
    )
}

@Composable
fun PermissionItem(info: PermissionInfo, context: Context, onResult: () -> Unit) {
    var isGranted by remember(info.permission) {
        mutableStateOf(
            info.permissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        )
    }
    var expanded by rememberSaveable(info.name) { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            isGranted = true
        }
        onResult()
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(info.name), style = MaterialTheme.typography.titleMedium)
                Text(
                    info.permissions.joinToString("\n") { it.substringAfterLast('.') },
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = Color.Gray
                )
            }
            if (info.runtime) {
                Text(
                    if (isGranted) stringResource(R.string.label_granted) else stringResource(R.string.label_not_granted),
                    color = if (isGranted) Color(0xFF4CAF50) else Color.Red,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                Text(stringResource(R.string.perm_label_automatic), color = Color.Gray, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = stringResource(if (expanded) R.string.perm_cd_hide_details else R.string.perm_cd_show_details),
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        Text(stringResource(info.summary), style = MaterialTheme.typography.bodySmall)

        if (expanded && info.details.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            info.details.forEach { (heading, body) ->
                Text(
                    stringResource(heading),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Text(stringResource(body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (info.details.isNotEmpty()) {
            Text(
                stringResource(R.string.perm_full_details),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { expanded = true }.padding(top = 4.dp)
            )
        }

        if (info.runtime && !isGranted) {
            Button(onClick = { launcher.launch(info.permission) }, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.btn_enable))
            }
        }
    }
}
