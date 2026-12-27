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

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openapps.fintrack.R
import com.openapps.fintrack.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VehiclesScreen(
    viewModel: ExpenseViewModel,
    onNavigate: (String) -> Unit,
    onOpenDrawer: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val vehicles by viewModel.vehicles.collectAsState()
    val categories by viewModel.getEnabledCategoriesByType("expense").collectAsState(initial = emptyList())
    val allTransactionsDetailed by viewModel.transactionsDetailed.collectAsState(initial = emptyList())
    val allTransactions by viewModel.allTransactions.collectAsState(initial = emptyList())

    if (viewModel.selectedTransactionDetail != null) {
        BackHandler { viewModel.selectedTransactionDetail = null }
        AddTransactionScreen(
            viewModel = viewModel,
            onBack = { viewModel.selectedTransactionDetail = null },
            onNavigate = onNavigate
        )
        return
    }

    var selectedVehicle by remember { mutableStateOf<Vehicle?>(null) }
    var showAddVehicleDialog by remember { mutableStateOf(false) }
    var editingVehicle by remember { mutableStateOf<Vehicle?>(null) }

    var showAddActivityDialog by remember { mutableStateOf(false) }
    var editingActivity by remember { mutableStateOf<VehicleMaintenanceActivity?>(null) }

    BackHandler(enabled = selectedVehicle != null) {
        selectedVehicle = null
    }

    LaunchedEffect(vehicles, selectedVehicle?.id) {
        if (selectedVehicle != null) {
            selectedVehicle = vehicles.find { it.id == selectedVehicle?.id }
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        if (selectedVehicle == null) "Vehicle Tracker" else selectedVehicle!!.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    if (selectedVehicle != null) {
                        IconButton(onClick = { selectedVehicle = null }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                        }
                    } else {
                        IconButton(onClick = onOpenDrawer) {
                            Icon(Icons.Default.Menu, contentDescription = "Open Drawer")
                        }
                    }
                },
                actions = {
                    if (selectedVehicle != null) {
                        IconButton(onClick = {
                            editingVehicle = selectedVehicle
                            showAddVehicleDialog = true
                        }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Vehicle")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (selectedVehicle == null) {
                        editingVehicle = null
                        showAddVehicleDialog = true
                    } else {
                        editingActivity = null
                        showAddActivityDialog = true
                    }
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = if (selectedVehicle == null) "Add Vehicle" else "Add Maintenance Activity"
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (selectedVehicle == null) {
            
                if (vehicles.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Default.DirectionsCar,
                                contentDescription = null,
                                modifier = Modifier.size(64.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                            Spacer(Modifier.height(16.dp))
                            Text(
                                stringResource(R.string.vehicles_no_vehicles),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(vehicles) { vehicle ->
                            VehicleCard(
                                vehicle = vehicle,
                                onClick = { selectedVehicle = vehicle },
                                onEdit = {
                                    editingVehicle = vehicle
                                    showAddVehicleDialog = true
                                },
                                onDelete = {
                                    viewModel.deleteVehicle(vehicle.id)
                                }
                            )
                        }
                    }
                }
            } else {
            
                VehicleActivityDashboard(
                    vehicle = selectedVehicle!!,
                    viewModel = viewModel,
                    categories = categories,
                    allTransactionsDetailed = allTransactionsDetailed,
                    allTransactions = allTransactions,
                    showAddActivityDialog = showAddActivityDialog,
                    editingActivity = editingActivity,
                    onShowAddActivityDialogChange = { showAddActivityDialog = it },
                    onEditingActivityChange = { editingActivity = it },
                    onNavigate = onNavigate
                )
            }
        }

        if (showAddVehicleDialog) {
            AddVehicleDialog(
                editingVehicle = editingVehicle,
                categories = categories,
                onDismiss = { showAddVehicleDialog = false },
                onSave = { vehicleToSave, newCategoryName ->
                    if (!newCategoryName.isNullOrBlank()) {
                        viewModel.createCategoryAndReturnId(newCategoryName, "expense", "⛽") { catId ->
                            val updatedVehicle = vehicleToSave.copy(fuelCategoryId = catId)
                            viewModel.upsertVehicle(updatedVehicle)
                            showAddVehicleDialog = false
                        }
                    } else {
                        viewModel.upsertVehicle(vehicleToSave)
                        showAddVehicleDialog = false
                    }
                }
            )
        }
    }
}

@Composable
fun VehicleCard(
    vehicle: Vehicle,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.DirectionsCar,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        vehicle.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Divider()
            Spacer(Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("Current Odometer", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${String.format("%.1f", vehicle.currentOdometer)} KM", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                }
                Column {
                    Text("Reg Expiry Date", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(vehicle.regExpiryDate, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                }
                Column {
                    Text("RC No.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (!vehicle.regCertNo.isNullOrBlank()) vehicle.regCertNo else "N/A",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Vehicle") },
            text = { Text("Are you sure you want to delete '${vehicle.name}'? This action cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDelete()
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddVehicleDialog(
    editingVehicle: Vehicle?,
    categories: List<Category>,
    onDismiss: () -> Unit,
    onSave: (Vehicle, String?) -> Unit
) {
    var name by remember { mutableStateOf(editingVehicle?.name ?: "") }
    var estimatedMileage by remember { mutableStateOf(editingVehicle?.estimatedMileage?.toString() ?: "") }
    var regDate by remember { mutableStateOf(editingVehicle?.regDate ?: LocalDate.now().toString()) }
    var regExpiryDate by remember { mutableStateOf(editingVehicle?.regExpiryDate ?: LocalDate.now().plusYears(15).toString()) }
    var regCertNo by remember { mutableStateOf(editingVehicle?.regCertNo ?: "") }
    var chassisNo by remember { mutableStateOf(editingVehicle?.chassisNo ?: "") }
    var engineNo by remember { mutableStateOf(editingVehicle?.engineNo ?: "") }

    var selectedFuelCategoryId by remember { mutableStateOf<Int?>(editingVehicle?.fuelCategoryId) }
    var isCreatingNewCategory by remember { mutableStateOf(false) }
    var newCategoryName by remember { mutableStateOf("") }
    var categoryDropdownExpanded by remember { mutableStateOf(false) }

    var errorMessage by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (editingVehicle == null) "Add Vehicle" else "Edit Vehicle",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (errorMessage != null) {
                        Text(errorMessage!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }

                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it; errorMessage = null },
                        label = { Text("Vehicle Name *") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = estimatedMileage,
                        onValueChange = { estimatedMileage = it },
                        label = { Text("Estimated Mileage (km/l)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = regDate,
                        onValueChange = { regDate = it },
                        label = { Text("Registration Date (YYYY-MM-DD) *") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = regExpiryDate,
                        onValueChange = { regExpiryDate = it },
                        label = { Text("Regn Expiry Date (YYYY-MM-DD) *") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = regCertNo,
                        onValueChange = { regCertNo = it },
                        label = { Text("Regn Certification No. (Optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = chassisNo,
                        onValueChange = { chassisNo = it },
                        label = { Text("Chassis No. (Optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = engineNo,
                        onValueChange = { engineNo = it },
                        label = { Text("Engine No. (Optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        "Expense Category for Fuel",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )

                    if (!isCreatingNewCategory) {
                        ExposedDropdownMenuBox(
                            expanded = categoryDropdownExpanded,
                            onExpandedChange = { categoryDropdownExpanded = !categoryDropdownExpanded }
                        ) {
                            val selectedCatName = categories.find { it.id == selectedFuelCategoryId }?.name ?: "Select Fuel Expense Category"
                            OutlinedTextField(
                                value = selectedCatName,
                                onValueChange = {},
                                readOnly = true,
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryDropdownExpanded) },
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                            )

                            ExposedDropdownMenu(
                                expanded = categoryDropdownExpanded,
                                onDismissRequest = { categoryDropdownExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("+ Create New Fuel Category", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) },
                                    onClick = {
                                        categoryDropdownExpanded = false
                                        isCreatingNewCategory = true
                                        newCategoryName = "Fuel: ${name.ifBlank { "Vehicle" }}"
                                    }
                                )
                                Divider()
                                categories.forEach { cat ->
                                    DropdownMenuItem(
                                        text = { Text("${cat.icon ?: "📁"} ${cat.name}") },
                                        onClick = {
                                            selectedFuelCategoryId = cat.id
                                            categoryDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = newCategoryName,
                                onValueChange = { newCategoryName = it },
                                label = { Text("New Fuel Category Name") },
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { isCreatingNewCategory = false }) {
                                Icon(Icons.Default.Close, contentDescription = "Cancel new category")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Button(onClick = {
                        if (name.isBlank()) {
                            errorMessage = "Vehicle name is required"
                            return@Button
                        }
                        if (regDate.isBlank() || regExpiryDate.isBlank()) {
                            errorMessage = "Registration date and expiry date are required"
                            return@Button
                        }

                        val mileageVal = estimatedMileage.toDoubleOrNull() ?: 0.0
                        val vehicleToSave = Vehicle(
                            id = editingVehicle?.id ?: 0,
                            name = name.trim(),
                            estimatedMileage = mileageVal,
                            regDate = regDate.trim(),
                            regExpiryDate = regExpiryDate.trim(),
                            regCertNo = regCertNo.trim().ifBlank { null },
                            chassisNo = chassisNo.trim().ifBlank { null },
                            engineNo = engineNo.trim().ifBlank { null },
                            fuelCategoryId = if (isCreatingNewCategory) null else selectedFuelCategoryId,
                            currentOdometer = editingVehicle?.currentOdometer ?: 0.0,
                            fuelLeft = editingVehicle?.fuelLeft ?: 0.0,
                            lastRefuelOdometer = editingVehicle?.lastRefuelOdometer ?: 0.0,
                            estimatedRunCapability = editingVehicle?.estimatedRunCapability ?: 0.0,
                            mileage = if (editingVehicle != null && editingVehicle.mileage > 0) editingVehicle.mileage else mileageVal
                        )

                        onSave(vehicleToSave, if (isCreatingNewCategory && newCategoryName.isNotBlank()) newCategoryName.trim() else null)
                    }) {
                        Text("Save")
                    }
                }
            }
        }
    }
}

@Composable
fun VehicleActivityDashboard(
    vehicle: Vehicle,
    viewModel: ExpenseViewModel,
    categories: List<Category>,
    allTransactionsDetailed: List<TransactionWithLinesAndDetails>,
    allTransactions: List<TransactionWithDetails>,
    showAddActivityDialog: Boolean,
    editingActivity: VehicleMaintenanceActivity?,
    onShowAddActivityDialogChange: (Boolean) -> Unit,
    onEditingActivityChange: (VehicleMaintenanceActivity?) -> Unit,
    onNavigate: (String) -> Unit
) {
    val activitiesFlow = remember(vehicle.id) { viewModel.getMaintenanceActivitiesForVehicle(vehicle.id) }
    val activities by activitiesFlow.collectAsState(initial = emptyList())

    var showUpdateOdometerDialog by remember { mutableStateOf(false) }
    var showUpdateFuelDataDialog by remember { mutableStateOf(false) }
    var showRefuelHistory by remember { mutableStateOf(false) }

    if (showRefuelHistory) {
        BackHandler { showRefuelHistory = false }
        RefuelHistoryView(
            vehicle = vehicle,
            viewModel = viewModel,
            allTransactions = allTransactions,
            onBack = { showRefuelHistory = false }
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
        
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                vehicle.name,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )

                            Button(
                                onClick = { showUpdateOdometerDialog = true },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Update Odometer")
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("Reg Date", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(vehicle.regDate, style = MaterialTheme.typography.bodyMedium)
                            }
                            Column {
                                Text("Reg Expiry Date", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(vehicle.regExpiryDate, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Column {
                                Text("Current Odometer", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${String.format("%.1f", vehicle.currentOdometer)} KM", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("⛽ Fuel Status", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { showRefuelHistory = true },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Refuel History", style = MaterialTheme.typography.labelSmall)
                                }
                                IconButton(onClick = { showUpdateFuelDataDialog = true }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit Fuel Data", tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Divider()
                        Spacer(Modifier.height(8.dp))

                        val effMil = if (vehicle.mileage > 0) vehicle.mileage else vehicle.estimatedMileage
                        val fuelLastsAt = vehicle.currentOdometer + vehicle.estimatedRunCapability
                        val isFuelExhausted = vehicle.fuelLeft <= 0.0 || fuelLastsAt <= vehicle.currentOdometer

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text("Fuel Left", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${String.format("%.1f", vehicle.fuelLeft)} L", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                }
                                Column {
                                    Text("Mileage", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${String.format("%.1f", effMil)} km/l", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                }
                            }

                            Divider()

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text("Fuel Lasts At", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        "${String.format("%.1f", fuelLastsAt)} KM",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isFuelExhausted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Column {
                                    Text("Fuel Capability", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${String.format("%.1f", vehicle.estimatedRunCapability)} KM", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Maintenance Activities", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("${activities.size} Entries", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (activities.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f))
                    ) {
                        Box(modifier = Modifier.padding(24.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("No maintenance activities added for this vehicle.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                items(activities) { activity ->
                    MaintenanceActivityCard(
                        vehicle = vehicle,
                        activity = activity,
                        viewModel = viewModel,
                        allTransactionsDetailed = allTransactionsDetailed,
                        allTransactions = allTransactions,
                        onEdit = {
                            onEditingActivityChange(activity)
                            onShowAddActivityDialogChange(true)
                        },
                        onDelete = {
                            viewModel.deleteMaintenanceActivity(activity.id)
                        },
                        onNavigate = onNavigate
                    )
                }
            }
        }
    }

    if (showUpdateOdometerDialog) {
        var odoVal by remember { mutableStateOf(vehicle.currentOdometer.toString()) }
        AlertDialog(
            onDismissRequest = { showUpdateOdometerDialog = false },
            title = { Text("Update Current Odometer") },
            text = {
                OutlinedTextField(
                    value = odoVal,
                    onValueChange = { odoVal = it },
                    label = { Text("Current Odometer Value (KM)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val parsed = odoVal.toDoubleOrNull()
                    if (parsed != null) {
                        viewModel.updateVehicleOdometer(vehicle.id, parsed)
                    }
                    showUpdateOdometerDialog = false
                }) {
                    Text("Update")
                }
            },
            dismissButton = {
                TextButton(onClick = { showUpdateOdometerDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showUpdateFuelDataDialog) {
        var fuelLeft by remember { mutableStateOf(vehicle.fuelLeft.toString()) }
        var mileageVal by remember { mutableStateOf((if (vehicle.mileage > 0) vehicle.mileage else vehicle.estimatedMileage).toString()) }

        AlertDialog(
            onDismissRequest = { showUpdateFuelDataDialog = false },
            title = { Text("Update Fuel Details") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = fuelLeft, onValueChange = { fuelLeft = it }, label = { Text("Fuel Left (Liters)") }, singleLine = true, shape = RoundedCornerShape(12.dp))
                    OutlinedTextField(value = mileageVal, onValueChange = { mileageVal = it }, label = { Text("Mileage (km/l)") }, singleLine = true, shape = RoundedCornerShape(12.dp))
                }
            },
            confirmButton = {
                Button(onClick = {
                    val parsedFuelLeft = fuelLeft.toDoubleOrNull() ?: vehicle.fuelLeft
                    val parsedMileage = mileageVal.toDoubleOrNull() ?: vehicle.mileage
                    val computedRunCap = parsedFuelLeft * parsedMileage

                    viewModel.updateVehicleFuelData(
                        vehicle.id,
                        parsedFuelLeft,
                        vehicle.lastRefuelOdometer,
                        computedRunCap,
                        parsedMileage
                    )
                    showUpdateFuelDataDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showUpdateFuelDataDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showAddActivityDialog) {
        AddMaintenanceActivityDialog(
            vehicle = vehicle,
            editingActivity = editingActivity,
            viewModel = viewModel,
            allTransactionsDetailed = allTransactionsDetailed,
            onDismiss = { onShowAddActivityDialogChange(false) },
            onSave = { activityToSave, linkedTxns ->
                viewModel.upsertMaintenanceActivity(activityToSave, linkedTxns)
                onShowAddActivityDialogChange(false)
            }
        )
    }
}

@Composable
fun MaintenanceActivityCard(
    vehicle: Vehicle,
    activity: VehicleMaintenanceActivity,
    viewModel: ExpenseViewModel,
    allTransactionsDetailed: List<TransactionWithLinesAndDetails>,
    allTransactions: List<TransactionWithDetails>,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onNavigate: (String) -> Unit
) {
    var linkedTxns by remember { mutableStateOf<List<VehicleMaintenanceTransaction>>(emptyList()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(activity.id) {
        linkedTxns = viewModel.getMaintenanceTransactions(activity.id)
    }

    val matchedDetailed = remember(linkedTxns, allTransactionsDetailed) {
        val numbers = linkedTxns.map { it.transactionNumber }.toSet()
        allTransactionsDetailed.filter { it.header.transactionNumber in numbers }
    }

    val totalAmount = remember(matchedDetailed) {
        matchedDetailed.sumOf { detailed -> detailed.lines.sumOf { it.line.amount } }
    }

    val isExpired = remember(activity, vehicle.currentOdometer) {
        if (activity.isDirectlyUsageRelated) {
            if (activity.trackingType == "VEHICLE_RUN" && activity.computedValidOdometer != null) {
                vehicle.currentOdometer > activity.computedValidOdometer
            } else if (activity.trackingType == "PASSAGE_OF_TIME" && !activity.computedValidDate.isNullOrBlank()) {
                try {
                    val validDate = LocalDate.parse(activity.computedValidDate)
                    LocalDate.now().isAfter(validDate)
                } catch (e: Exception) { false }
            } else false
        } else false
    }

    val validTillText = remember(activity, vehicle.currentOdometer) {
        if (activity.isDirectlyUsageRelated) {
            if (activity.trackingType == "VEHICLE_RUN" && activity.computedValidOdometer != null) {
                val expiredTag = if (vehicle.currentOdometer > activity.computedValidOdometer) " • EXPIRED" else ""
                "Valid till: ${String.format("%.1f", activity.computedValidOdometer)} KM (Current Odo: ${String.format("%.1f", vehicle.currentOdometer)} KM$expiredTag)"
            } else if (activity.trackingType == "PASSAGE_OF_TIME" && !activity.computedValidDate.isNullOrBlank()) {
                val isDateExpired = try { LocalDate.parse(activity.computedValidDate).isBefore(LocalDate.now()) } catch (e: Exception) { false }
                val expiredTag = if (isDateExpired) " • EXPIRED" else ""
                "Valid till: ${activity.computedValidDate}$expiredTag"
            } else "Valid till: N/A"
        } else "Valid till: N/A"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    activity.activityName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Row {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Activity", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete Activity", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Date: ${activity.dateTime}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "Amount: ₹ ${String.format("%.2f", totalAmount)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.height(6.dp))

            Text(
                validTillText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = if (isExpired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
            )

            if (matchedDetailed.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Divider()
                Spacer(Modifier.height(8.dp))
                Text("Linked Transactions:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))

                matchedDetailed.forEach { detailed ->
                    val lineSummary = detailed.lines.mapNotNull { it.category?.name }.joinToString(", ").ifBlank { "Expense" }
                    val txnAmt = detailed.lines.sumOf { it.line.amount }
                    AssistChip(
                        onClick = {
                            val matchedDetail = allTransactions.find { 
                                it.transaction.transactionNumber == detailed.header.transactionNumber || 
                                it.transaction.id == detailed.header.id 
                            }
                            if (matchedDetail != null) {
                                viewModel.selectedTransactionDetail = matchedDetail
                            }
                        },
                        label = {
                            Text("${detailed.header.transactionNumber} • $lineSummary • ₹ ${String.format("%.2f", txnAmt)} (${detailed.header.date})")
                        },
                        leadingIcon = {
                            Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Activity") },
            text = { Text("Are you sure you want to delete '${activity.activityName}'?") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDelete()
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddMaintenanceActivityDialog(
    vehicle: Vehicle,
    editingActivity: VehicleMaintenanceActivity?,
    viewModel: ExpenseViewModel,
    allTransactionsDetailed: List<TransactionWithLinesAndDetails>,
    onDismiss: () -> Unit,
    onSave: (VehicleMaintenanceActivity, List<String>) -> Unit
) {
    var activityName by remember { mutableStateOf(editingActivity?.activityName ?: "") }
    var dateTime by remember { mutableStateOf(editingActivity?.dateTime ?: LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))) }
    var isDirectlyUsageRelated by remember { mutableStateOf(editingActivity?.isDirectlyUsageRelated ?: true) }
    var trackingType by remember { mutableStateOf(editingActivity?.trackingType ?: "VEHICLE_RUN") }

    var currentOdometerInput by remember { mutableStateOf(editingActivity?.currentOdometerAtMaintenance?.toString() ?: vehicle.currentOdometer.toString()) }
    var workKmsInput by remember { mutableStateOf(editingActivity?.workKms?.toString() ?: "") }
    var workMonthsInput by remember { mutableStateOf(editingActivity?.workMonths?.toString() ?: "") }

    var selectedTxnNumbers by remember { mutableStateOf<Set<String>>(emptySet()) }
    var txnDropdownExpanded by remember { mutableStateOf(false) }

    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(editingActivity?.id) {
        if (editingActivity != null) {
            val list = viewModel.getMaintenanceTransactions(editingActivity.id)
            selectedTxnNumbers = list.map { it.transactionNumber }.toSet()
        }
    }

    val relevantExpenseTxns = remember(allTransactionsDetailed) {
        val now = LocalDate.now()
        val startOfLastMonth = now.minusMonths(1).withDayOfMonth(1)
        allTransactionsDetailed.filter { detailed ->
            if (detailed.header.isDeleted == true) return@filter false
            val txnDate = try { LocalDate.parse(detailed.header.date) } catch (e: Exception) { null }
            if (txnDate != null && (txnDate.isAfter(startOfLastMonth) || txnDate.isEqual(startOfLastMonth))) {
                detailed.lines.any { it.category?.type == "expense" || it.line.categoryId != null }
            } else false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editingActivity == null) "Add Maintenance Activity" else "Edit Maintenance Activity") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (errorMessage != null) {
                    Text(errorMessage!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                OutlinedTextField(
                    value = activityName,
                    onValueChange = { activityName = it; errorMessage = null },
                    label = { Text("Activity Name (e.g. Engine Oil Change) *") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = dateTime,
                    onValueChange = { dateTime = it },
                    label = { Text("Date & Time (YYYY-MM-DD HH:mm)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Directly relates to vehicle usage?", style = MaterialTheme.typography.labelMedium)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = isDirectlyUsageRelated,
                        onClick = { isDirectlyUsageRelated = true },
                        label = { Text("Yes (e.g., Engine Oil Change)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilterChip(
                        selected = !isDirectlyUsageRelated,
                        onClick = { isDirectlyUsageRelated = false },
                        label = { Text("No (e.g., Mirror Replacement)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (isDirectlyUsageRelated) {
                    Text("Tracking Maintenance Based On:", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = trackingType == "VEHICLE_RUN",
                            onClick = { trackingType = "VEHICLE_RUN" },
                            label = { Text("a) Vehicle Run") }
                        )
                        FilterChip(
                            selected = trackingType == "PASSAGE_OF_TIME",
                            onClick = { trackingType = "PASSAGE_OF_TIME" },
                            label = { Text("b) Passage of Time") }
                        )
                    }

                    if (trackingType == "VEHICLE_RUN") {
                        OutlinedTextField(
                            value = currentOdometerInput,
                            onValueChange = { currentOdometerInput = it },
                            label = { Text("Current Odometer Value (KM)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = workKmsInput,
                            onValueChange = { workKmsInput = it },
                            label = { Text("No. of KMs this maintenance works") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        val curOdo = currentOdometerInput.toDoubleOrNull() ?: 0.0
                        val wKms = workKmsInput.toDoubleOrNull() ?: 0.0
                        val computedOdo = curOdo + wKms
                        Text(
                            "Computed Valid Odometer: ${String.format("%.1f", computedOdo)} KM",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (trackingType == "PASSAGE_OF_TIME") {
                        OutlinedTextField(
                            value = workMonthsInput,
                            onValueChange = { workMonthsInput = it },
                            label = { Text("No. of Months this maintenance works") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        val monthsVal = workMonthsInput.toIntOrNull() ?: 0
                        val computedDateStr = remember(dateTime, monthsVal) {
                            try {
                                val dt = LocalDate.parse(dateTime.take(10))
                                dt.plusMonths(monthsVal.toLong()).toString()
                            } catch (e: Exception) { "Invalid Date" }
                        }
                        Text(
                            "Computed Valid Until Date: $computedDateStr",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Divider()

                Text("Link Transaction(s) (This & Last Month Expenses)", style = MaterialTheme.typography.labelMedium)

                ExposedDropdownMenuBox(
                    expanded = txnDropdownExpanded,
                    onExpandedChange = { txnDropdownExpanded = !txnDropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = if (selectedTxnNumbers.isEmpty()) "Select Expense Transactions" else "${selectedTxnNumbers.size} transaction(s) selected",
                        onValueChange = {},
                        readOnly = true,
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = txnDropdownExpanded) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth()
                    )

                    ExposedDropdownMenu(
                        expanded = txnDropdownExpanded,
                        onDismissRequest = { txnDropdownExpanded = false }
                    ) {
                        if (relevantExpenseTxns.isEmpty()) {
                            DropdownMenuItem(
                                text = { Text("No expenses found in this/last month") },
                                onClick = { txnDropdownExpanded = false }
                            )
                        } else {
                            relevantExpenseTxns.forEach { detailed ->
                                val txnNum = detailed.header.transactionNumber
                                val isSelected = txnNum in selectedTxnNumbers
                                val catName = detailed.lines.mapNotNull { it.category?.name }.joinToString(", ").ifBlank { "Expense" }
                                val amount = detailed.lines.sumOf { it.line.amount }

                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Checkbox(checked = isSelected, onCheckedChange = null)
                                                Spacer(Modifier.width(8.dp))
                                                Text("$catName • ₹ ${String.format("%.2f", amount)}", fontWeight = FontWeight.Bold)
                                            }
                                            Text(
                                                "  $txnNum • ${detailed.header.date}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    },
                                    onClick = {
                                        selectedTxnNumbers = if (isSelected) {
                                            selectedTxnNumbers - txnNum
                                        } else {
                                            selectedTxnNumbers + txnNum
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (activityName.isBlank()) {
                    errorMessage = "Activity name is required"
                    return@Button
                }

                val curOdoVal = currentOdometerInput.toDoubleOrNull()
                val workKmsVal = workKmsInput.toDoubleOrNull()
                val compValidOdo = if (curOdoVal != null && workKmsVal != null) curOdoVal + workKmsVal else null

                val workMonthsVal = workMonthsInput.toIntOrNull()
                val compValidDate = if (workMonthsVal != null) {
                    try {
                        val dt = LocalDate.parse(dateTime.take(10))
                        dt.plusMonths(workMonthsVal.toLong()).toString()
                    } catch (e: Exception) { null }
                } else null

                val activityToSave = VehicleMaintenanceActivity(
                    id = editingActivity?.id ?: 0,
                    vehicleId = vehicle.id,
                    activityName = activityName.trim(),
                    dateTime = dateTime.trim(),
                    isDirectlyUsageRelated = isDirectlyUsageRelated,
                    trackingType = if (isDirectlyUsageRelated) trackingType else null,
                    currentOdometerAtMaintenance = if (isDirectlyUsageRelated && trackingType == "VEHICLE_RUN") curOdoVal else null,
                    workKms = if (isDirectlyUsageRelated && trackingType == "VEHICLE_RUN") workKmsVal else null,
                    computedValidOdometer = if (isDirectlyUsageRelated && trackingType == "VEHICLE_RUN") compValidOdo else null,
                    workMonths = if (isDirectlyUsageRelated && trackingType == "PASSAGE_OF_TIME") workMonthsVal else null,
                    computedValidDate = if (isDirectlyUsageRelated && trackingType == "PASSAGE_OF_TIME") compValidDate else null
                )

                onSave(activityToSave, selectedTxnNumbers.toList())
            }) {
                Text("Save Activity")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefuelHistoryView(
    vehicle: Vehicle,
    viewModel: ExpenseViewModel,
    allTransactions: List<TransactionWithDetails>,
    onBack: () -> Unit
) {
    val refuelTxns = remember(allTransactions, vehicle.fuelCategoryId) {
        allTransactions.filter { txn ->
            (vehicle.fuelCategoryId != null && txn.transaction.categoryId == vehicle.fuelCategoryId) ||
            (txn.transaction.fuelPricePerLiter != null && txn.transaction.fuelPricePerLiter > 0) ||
            (txn.transaction.odometerValue != null && txn.transaction.odometerValue > 0)
        }.sortedByDescending { it.transaction.date + " " + it.transaction.time }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Refuel History — ${vehicle.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { paddingValues ->
        if (refuelTxns.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                Text("No refuel transactions recorded for this vehicle.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            val totalSpent = refuelTxns.sumOf { it.transaction.amount }
            val totalLiters = refuelTxns.sumOf {
                val price = it.transaction.fuelPricePerLiter ?: 0.0
                if (price > 0.0) it.transaction.amount / price else 0.0
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(paddingValues).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("Total Spent", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("₹ ${String.format("%.2f", totalSpent)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            Column {
                                Text("Total Refueled", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${String.format("%.2f", totalLiters)} L", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            }
                            Column {
                                Text("Refuel Count", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${refuelTxns.size}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                item { MileageTrendCard(mileageSeries(refuelTxns), vehicle) }

                items(refuelTxns) { txn ->
                    val price = txn.transaction.fuelPricePerLiter ?: 0.0
                    val qty = if (price > 0.0) txn.transaction.amount / price else 0.0

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    "${txn.transaction.date} • ${txn.transaction.time}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "₹ ${String.format("%.2f", txn.transaction.amount)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text("Fuel Price", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(if (price > 0) "₹ ${String.format("%.2f", price)} / L" else "N/A", style = MaterialTheme.typography.bodyMedium)
                                }
                                Column {
                                    Text("Computed Quantity", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(if (qty > 0) "${String.format("%.2f", qty)} L" else "N/A", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                }
                                Column {
                                    Text("Odometer", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(if (txn.transaction.odometerValue != null) "${String.format("%.1f", txn.transaction.odometerValue)} KM" else "N/A", style = MaterialTheme.typography.bodyMedium)
                                }
                            }

                            Spacer(Modifier.height(2.dp))
                            AssistChip(
                                onClick = {
                                    viewModel.selectedTransactionDetail = txn
                                },
                                label = { Text("Txn #${txn.transaction.transactionNumber}") },
                                leadingIcon = { Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

internal data class MileagePoint(val date: String, val kmPerLitre: Double)

internal fun mileageSeries(refuels: List<TransactionWithDetails>): List<MileagePoint> {
    val withOdo = refuels.filter { (it.transaction.odometerValue ?: 0.0) > 0 && (it.transaction.fuelPricePerLiter ?: 0.0) > 0 }
        .sortedBy { it.transaction.date + " " + it.transaction.time }
    val out = ArrayList<MileagePoint>()
    for (i in 1 until withOdo.size) {
        val prev = withOdo[i - 1].transaction
        val cur = withOdo[i].transaction
        val km = (cur.odometerValue ?: 0.0) - (prev.odometerValue ?: 0.0)
        val litres = cur.amount / (cur.fuelPricePerLiter ?: 1.0)
        if (km <= 0 || litres <= 0) continue
        val kml = km / litres
        if (kml in 0.5..150.0) out.add(MileagePoint(cur.date.take(10), kml))
    }
    return out
}

@Composable
private fun MileageTrendCard(points: List<MileagePoint>, vehicle: Vehicle) {
    Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.vehicle_mileage_trend), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (points.size < 2) {
                Text(stringResource(R.string.vehicle_mileage_need_more), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            val avg = points.map { it.kmPerLitre }.average()
            val last = points.last().kmPerLitre
            val change = ((last - avg) / avg * 100).toInt()
            Text(
                stringResource(R.string.vehicle_mileage_summary, String.format("%.1f", last), String.format("%.1f", avg)) +
                    if (change != 0) " · " + (if (change > 0) "+" else "") + change + "%" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = if (change < -10) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(8.dp))
            val lineColor = MaterialTheme.colorScheme.primary
            val avgColor = MaterialTheme.colorScheme.outline
            val target = (if (vehicle.mileage > 0) vehicle.mileage else vehicle.estimatedMileage).takeIf { it > 0 }
            val targetColor = MaterialTheme.colorScheme.tertiary
            val lo = (points.minOf { it.kmPerLitre }.let { m -> target?.let { minOf(m, it) } ?: m }) * 0.9
            val hi = (points.maxOf { it.kmPerLitre }.let { m -> target?.let { maxOf(m, it) } ?: m }) * 1.1
            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                val span = (hi - lo).takeIf { it > 0 } ?: 1.0
                fun x(i: Int) = size.width * i / (points.size - 1).toFloat()
                fun y(v: Double) = (size.height * (1 - (v - lo) / span)).toFloat()
                drawLine(avgColor, androidx.compose.ui.geometry.Offset(0f, y(avg)), androidx.compose.ui.geometry.Offset(size.width, y(avg)),
                    strokeWidth = 1.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
                target?.let { t -> drawLine(targetColor, androidx.compose.ui.geometry.Offset(0f, y(t)), androidx.compose.ui.geometry.Offset(size.width, y(t)), strokeWidth = 1.dp.toPx()) }
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(x(0), y(points[0].kmPerLitre))
                    for (i in 1 until points.size) lineTo(x(i), y(points[i].kmPerLitre))
                }
                drawPath(path, lineColor, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
                points.indices.forEach { i -> drawCircle(lineColor, 3.dp.toPx(), androidx.compose.ui.geometry.Offset(x(i), y(points[i].kmPerLitre))) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(points.first().date, style = MaterialTheme.typography.labelSmall)
                Text(points.last().date, style = MaterialTheme.typography.labelSmall)
            }
            Text(
                stringResource(R.string.vehicle_mileage_legend) + (target?.let { " · " + stringResource(R.string.vehicle_mileage_expected, String.format("%.1f", it)) } ?: ""),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
