/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ui

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openapps.fintrack.R
import com.openapps.fintrack.data.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TravelPlannerScreen(
    viewModel: ExpenseViewModel,
    onBack: () -> Unit,
    onNavigate: ((String) -> Unit)? = null
) {
    val travelPlans by viewModel.travelPlans.collectAsState()
    var selectedPlanId by remember { mutableStateOf<Int?>(null) }
    var showCreateOrEditDialog by remember { mutableStateOf(false) }
    var editingPlanDetails by remember { mutableStateOf<TravelPlanWithDetails?>(null) }

    val selectedPlan = remember(travelPlans, selectedPlanId) {
        travelPlans.find { it.plan.id == selectedPlanId }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (selectedPlan != null) selectedPlan.plan.name else "Travel Planner"
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (selectedPlanId != null) selectedPlanId = null
                        else onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.btn_back))
                    }
                }
            )
        },
        floatingActionButton = {
            if (selectedPlanId == null) {
                FloatingActionButton(
                    onClick = {
                        editingPlanDetails = null
                        showCreateOrEditDialog = true
                    },
                    containerColor = MaterialTheme.colorScheme.primary
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Create Travel Plan")
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (selectedPlan == null) {
                TravelDashboardView(
                    travelPlans = travelPlans,
                    onSelectPlan = { selectedPlanId = it.plan.id },
                    onEditPlan = {
                        editingPlanDetails = it
                        showCreateOrEditDialog = true
                    },
                    onDeletePlan = { viewModel.deleteTravelPlan(it.plan.id) }
                )
            } else {
                TravelPlanDetailView(
                    planDetails = selectedPlan,
                    viewModel = viewModel,
                    onNavigate = onNavigate
                )
            }

            if (showCreateOrEditDialog) {
                CreateOrEditTravelPlanDialog(
                    editingPlan = editingPlanDetails,
                    viewModel = viewModel,
                    onDismiss = {
                        showCreateOrEditDialog = false
                        editingPlanDetails = null
                    },
                    onSaved = { newId ->
                        showCreateOrEditDialog = false
                        editingPlanDetails = null
                        selectedPlanId = newId.toInt()
                    }
                )
            }
        }
    }
}

@Composable
private fun TravelDashboardView(
    travelPlans: List<TravelPlanWithDetails>,
    onSelectPlan: (TravelPlanWithDetails) -> Unit,
    onEditPlan: (TravelPlanWithDetails) -> Unit,
    onDeletePlan: (TravelPlanWithDetails) -> Unit
) {
    if (travelPlans.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.FlightTakeoff, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(16.dp))
                Text("No travel plans created yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("Tap '+' below to plan your trip, checklist & expenses", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(travelPlans, key = { it.plan.id }) { item ->
                TravelPlanCard(
                    planDetails = item,
                    onClick = { onSelectPlan(item) },
                    onEdit = { onEditPlan(item) },
                    onDelete = { onDeletePlan(item) }
                )
            }
        }
    }
}

@Composable
private fun TravelPlanCard(
    planDetails: TravelPlanWithDetails,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val plan = planDetails.plan
    val totalExpense = planDetails.expenses.sumOf { it.amount }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(plan.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (plan.isSettled) Color(0xFF2E7D32).copy(alpha = 0.15f) else MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = if (plan.isSettled) "Settled" else "Active",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (plan.isSettled) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text("${plan.startDate} to ${plan.endDate}", style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(4.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Place, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(6.dp))
                val routeText = if (plan.isRoundTrip) "${plan.sourceName} ⇆ ${plan.destinationName}" else "${plan.sourceName} → ${plan.destinationName}"
                Text(routeText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f))
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Group, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.width(4.dp))
                    Text(plan.participants, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Total: ₹${String.format(Locale.US, "%.2f", totalExpense)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Plan", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete Plan", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateOrEditTravelPlanDialog(
    editingPlan: TravelPlanWithDetails? = null,
    viewModel: ExpenseViewModel,
    onDismiss: () -> Unit,
    onSaved: (Long) -> Unit
) {
    val existingPlan = editingPlan?.plan

    var name by remember(editingPlan) { mutableStateOf(existingPlan?.name ?: "") }
    var startDate by remember(editingPlan) { mutableStateOf(existingPlan?.startDate ?: LocalDate.now().toString()) }
    var endDate by remember(editingPlan) { mutableStateOf(existingPlan?.endDate ?: LocalDate.now().plusDays(3).toString()) }
    var sourceName by remember(editingPlan) { mutableStateOf(existingPlan?.sourceName ?: "") }
    var sourceDate by remember(editingPlan) { mutableStateOf(existingPlan?.sourceDate ?: LocalDate.now().toString()) }
    var destinationName by remember(editingPlan) { mutableStateOf(existingPlan?.destinationName ?: "") }
    var destinationDate by remember(editingPlan) { mutableStateOf(existingPlan?.destinationDate ?: LocalDate.now().plusDays(3).toString()) }
    var participants by remember(editingPlan) { mutableStateOf(existingPlan?.participants ?: "Self, Participant A, Participant B") }
    var isRoundTrip by remember(editingPlan) { mutableStateOf(existingPlan?.isRoundTrip ?: false) }
    var trackFuelAndOdometer by remember(editingPlan) { mutableStateOf(existingPlan?.trackFuelAndOdometer ?: false) }
    var avgMileage by remember(editingPlan) { mutableStateOf(if ((existingPlan?.avgMileage ?: 0.0) > 0) existingPlan!!.avgMileage.toString() else "") }
    var startOdometer by remember(editingPlan) { mutableStateOf(if ((existingPlan?.startOdometer ?: 0.0) > 0) existingPlan!!.startOdometer.toString() else "") }

    val waypoints = remember(editingPlan) {
        val list = mutableStateListOf<Pair<String, String>>()
        if (editingPlan != null) {
            editingPlan.points.filter { !it.isReturnLeg }.forEach { pt ->
                list.add(pt.pointName to pt.pointDate)
            }
        }
        list
    }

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
                        text = if (editingPlan != null) "Edit Travel Plan" else "Create Travel Plan",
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
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Trip Name (e.g., Goa Vacation)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DatePickerField(
                            value = startDate,
                            label = "Start Date",
                            onDateSelected = { startDate = it },
                            modifier = Modifier.weight(1f)
                        )
                        DatePickerField(
                            value = endDate,
                            label = "End Date",
                            onDateSelected = { endDate = it },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Text("Source & Destination", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = sourceName,
                            onValueChange = { sourceName = it },
                            label = { Text("Source Location") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        DatePickerField(
                            value = sourceDate,
                            label = "Source Date",
                            onDateSelected = { sourceDate = it },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = destinationName,
                            onValueChange = { destinationName = it },
                            label = { Text("Destination") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        DatePickerField(
                            value = destinationDate,
                            label = "Dest Date",
                            onDateSelected = { destinationDate = it },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Text("Waypoints / Intermediate Points", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    waypoints.forEachIndexed { idx, pt ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = pt.first,
                                onValueChange = { waypoints[idx] = it to pt.second },
                                label = { Text("Point #${idx + 1}") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            DatePickerField(
                                value = pt.second,
                                label = "Date",
                                onDateSelected = { waypoints[idx] = pt.first to it },
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { waypoints.removeAt(idx) }) {
                                Icon(Icons.Default.RemoveCircle, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    TextButton(onClick = { waypoints.add("" to startDate) }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Add Waypoint")
                    }

                    OutlinedTextField(
                        value = participants,
                        onValueChange = { participants = it },
                        label = { Text("Participants (comma separated)") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isRoundTrip, onCheckedChange = { isRoundTrip = it })
                        Text("Round Trip (Source ⇆ Destination)")
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = trackFuelAndOdometer, onCheckedChange = { trackFuelAndOdometer = it })
                        Text("Track Vehicle Fuel & Odometer")
                    }

                    if (trackFuelAndOdometer) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = avgMileage,
                                onValueChange = { avgMileage = it },
                                label = { Text("Avg Mileage (km/L)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = startOdometer,
                                onValueChange = { startOdometer = it },
                                label = { Text("Start Odometer") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = name.isNotBlank() && sourceName.isNotBlank() && destinationName.isNotBlank(),
                        onClick = {
                            val formattedParticipants = participants.split(",")
                                .map { it.trim() }
                                .filter { it.isNotBlank() }
                                .toMutableList()
                            if (!formattedParticipants.any { it.equals("Self", ignoreCase = true) }) {
                                formattedParticipants.add(0, "Self")
                            }

                            val pointsList = mutableListOf<TravelPointEntity>()
                            waypoints.forEachIndexed { idx, p ->
                                if (p.first.isNotBlank()) {
                                    pointsList.add(TravelPointEntity(planId = existingPlan?.id ?: 0, pointName = p.first, pointDate = p.second, sequenceOrder = idx, isReturnLeg = false))
                                }
                            }

                            if (isRoundTrip) {
                                waypoints.reversed().forEachIndexed { idx, p ->
                                    if (p.first.isNotBlank()) {
                                        pointsList.add(TravelPointEntity(planId = existingPlan?.id ?: 0, pointName = p.first, pointDate = p.second, sequenceOrder = pointsList.size, isReturnLeg = true))
                                    }
                                }
                            }

                            viewModel.upsertTravelPlan(
                                id = existingPlan?.id ?: 0,
                                name = name,
                                startDate = startDate,
                                endDate = endDate,
                                sourceName = sourceName,
                                sourceDate = sourceDate,
                                destinationName = destinationName,
                                destinationDate = destinationDate,
                                participants = formattedParticipants.joinToString(", "),
                                isRoundTrip = isRoundTrip,
                                trackFuelAndOdometer = trackFuelAndOdometer,
                                avgMileage = avgMileage.toDoubleOrNull() ?: 0.0,
                                startOdometer = startOdometer.toDoubleOrNull() ?: 0.0,
                                points = pointsList,
                                onComplete = onSaved
                            )
                        }
                    ) {
                        Text(if (editingPlan != null) "Save Changes" else "Create Plan")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TravelPlanDetailView(
    planDetails: TravelPlanWithDetails,
    viewModel: ExpenseViewModel,
    onNavigate: ((String) -> Unit)? = null
) {
    var selectedTab by remember { mutableStateOf(0) }
    var selectedPointForExpense by remember { mutableStateOf<TravelPointEntity?>(null) }
    var showAddExpenseDialog by remember { mutableStateOf(false) }
    var showSettlementSummaryDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Expenses & Route") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Checklist") })
        }

        when (selectedTab) {
            0 -> TravelExpensesTab(
                planDetails = planDetails,
                viewModel = viewModel,
                onAddExpenseForPoint = { pt ->
                    selectedPointForExpense = pt
                    showAddExpenseDialog = true
                },
                onShowSettlement = { showSettlementSummaryDialog = true }
            )
            1 -> TravelChecklistTab(
                planDetails = planDetails,
                viewModel = viewModel
            )
        }

        if (showAddExpenseDialog) {
            AddTravelExpenseDialog(
                planDetails = planDetails,
                selectedPoint = selectedPointForExpense,
                viewModel = viewModel,
                onDismiss = { showAddExpenseDialog = false },
                onNavigate = onNavigate
            )
        }

        if (showSettlementSummaryDialog) {
            TravelSettlementDialog(
                planDetails = planDetails,
                viewModel = viewModel,
                onDismiss = { showSettlementSummaryDialog = false }
            )
        }
    }
}

@Composable
private fun TravelChecklistTab(
    planDetails: TravelPlanWithDetails,
    viewModel: ExpenseViewModel
) {
    val plan = planDetails.plan
    val participants = remember(plan.participants) {
        plan.participants.split(",").map { it.trim() }.filter { it.isNotBlank() }
    }

    var newItemText by remember { mutableStateOf("") }
    var selectedParticipant by remember { mutableStateOf(participants.firstOrNull() ?: "Self") }
    var participantExpanded by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("Add Checklist Item", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newItemText,
                        onValueChange = { newItemText = it },
                        label = { Text("Item (e.g. Pack Passports)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )

                    Box {
                        OutlinedButton(onClick = { participantExpanded = true }) {
                            Text(selectedParticipant)
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(expanded = participantExpanded, onDismissRequest = { participantExpanded = false }) {
                            participants.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text(p) },
                                    onClick = {
                                        selectedParticipant = p
                                        participantExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            if (newItemText.isNotBlank()) {
                                viewModel.addTravelChecklistItem(plan.id, newItemText, selectedParticipant)
                                newItemText = ""
                            }
                        },
                        modifier = Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Item", tint = Color.White)
                    }
                }
            }
        }

        if (planDetails.checklistItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No checklist items added.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(planDetails.checklistItems, key = { it.id }) { item ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(12.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Checkbox(
                                    checked = item.isCompleted,
                                    onCheckedChange = { viewModel.toggleTravelChecklistItem(item) }
                                )
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = item.itemText,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            textDecoration = if (item.isCompleted) TextDecoration.LineThrough else TextDecoration.None
                                        ),
                                        fontWeight = if (item.isCompleted) FontWeight.Normal else FontWeight.SemiBold,
                                        color = if (item.isCompleted) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text("Responsible: ${item.responsibleParticipant}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            IconButton(onClick = { viewModel.deleteTravelChecklistItem(item.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TravelExpensesTab(
    planDetails: TravelPlanWithDetails,
    viewModel: ExpenseViewModel,
    onAddExpenseForPoint: (TravelPointEntity?) -> Unit,
    onShowSettlement: () -> Unit
) {
    val plan = planDetails.plan
    val context = LocalContext.current
    var endOdometerInput by remember(plan.endOdometer) { mutableStateOf(if (plan.endOdometer > 0) plan.endOdometer.toString() else "") }

    var showInsertPointDialog by remember { mutableStateOf(false) }
    var insertAfterIndex by remember { mutableStateOf(0) }
    var newPointName by remember { mutableStateOf("") }
    var newPointDate by remember { mutableStateOf(LocalDate.now().toString()) }

    val routeNodes = remember(planDetails) {
        val list = mutableListOf<TravelPointEntity>()
        list.add(TravelPointEntity(planId = plan.id, pointName = plan.sourceName, pointDate = plan.sourceDate, sequenceOrder = 0, isReturnLeg = false))
        list.addAll(planDetails.points.filter { !it.isReturnLeg })
        list.add(TravelPointEntity(planId = plan.id, pointName = plan.destinationName, pointDate = plan.destinationDate, sequenceOrder = 100, isReturnLeg = false))
        if (plan.isRoundTrip) {
            list.addAll(planDetails.points.filter { it.isReturnLeg })
            list.add(TravelPointEntity(planId = plan.id, pointName = plan.sourceName, pointDate = plan.endDate, sequenceOrder = 200, isReturnLeg = true))
        }
        list
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        TravelDailyBudgetCard(planDetails, viewModel)
        Spacer(Modifier.height(16.dp))

        Text("Travel Route & Expense Nodes", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                routeNodes.forEachIndexed { idx, node ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (node.isReturnLeg) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (idx == 0 || idx == routeNodes.lastIndex) Icons.Default.Place else Icons.Default.Navigation,
                                    contentDescription = null,
                                    tint = if (node.isReturnLeg) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(node.pointName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(node.pointDate, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        Button(
                            onClick = { onAddExpenseForPoint(node) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Expense", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    if (idx < routeNodes.lastIndex) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(start = 17.dp)
                                    .width(2.dp)
                                    .height(20.dp)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
                                    .border(1.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                    .clickable {
                                        insertAfterIndex = idx
                                        newPointName = ""
                                        newPointDate = node.pointDate
                                        showInsertPointDialog = true
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Add Point In Between",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Add Point In Between",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable {
                                    insertAfterIndex = idx
                                    newPointName = ""
                                    newPointDate = node.pointDate
                                    showInsertPointDialog = true
                                }
                            )
                        }
                    }
                }
            }
        }

        if (plan.trackFuelAndOdometer) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = endOdometerInput,
                    onValueChange = { endOdometerInput = it },
                    label = { Text("Trip End Odometer Reading") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Button(onClick = {
                    val odo = endOdometerInput.toDoubleOrNull()
                    if (odo != null) {
                        viewModel.updateTravelPlanOdometerEnd(plan.id, odo)
                        showMessage(context, "End Odometer Updated")
                    }
                }) {
                    Text("Save Odo")
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Text("Logged Expenses (${planDetails.expenses.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

        Spacer(Modifier.height(8.dp))

        if (planDetails.expenses.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("No travel expenses added yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                planDetails.expenses.forEach { exp ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(12.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(exp.broadCategory, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.width(6.dp))
                                    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                        Text("Paid by ${exp.paidBy}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                    }
                                }
                                if (!exp.notes.isNullOrBlank()) Text(exp.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${exp.date} ${exp.time}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("₹${String.format(Locale.US, "%.2f", exp.amount)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                IconButton(onClick = { viewModel.deleteTravelExpense(exp.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Button(
            onClick = onShowSettlement,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Default.Calculate, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Settlement & Summary", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }

    if (showInsertPointDialog) {
        AlertDialog(
            onDismissRequest = { showInsertPointDialog = false },
            title = { Text("Insert Travel Point", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Add a new waypoint in between the selected travel leg:", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = newPointName,
                        onValueChange = { newPointName = it },
                        label = { Text("Point Name (e.g. Matheran Halt)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    DatePickerField(
                        value = newPointDate,
                        label = "Date",
                        onDateSelected = { newPointDate = it },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = newPointName.isNotBlank(),
                    onClick = {
                        val existingWaypoints = planDetails.points.filter { !it.isReturnLeg }.map { it.pointName to it.pointDate }.toMutableList()
                        val insertPos = (insertAfterIndex).coerceIn(0, existingWaypoints.size)
                        existingWaypoints.add(insertPos, newPointName to newPointDate)

                        val updatedPointsList = mutableListOf<TravelPointEntity>()
                        existingWaypoints.forEachIndexed { idx, p ->
                            updatedPointsList.add(TravelPointEntity(planId = plan.id, pointName = p.first, pointDate = p.second, sequenceOrder = idx, isReturnLeg = false))
                        }
                        if (plan.isRoundTrip) {
                            existingWaypoints.reversed().forEachIndexed { idx, p ->
                                updatedPointsList.add(TravelPointEntity(planId = plan.id, pointName = p.first, pointDate = p.second, sequenceOrder = updatedPointsList.size, isReturnLeg = true))
                            }
                        }

                        viewModel.upsertTravelPlan(
                            id = plan.id,
                            name = plan.name,
                            startDate = plan.startDate,
                            endDate = plan.endDate,
                            sourceName = plan.sourceName,
                            sourceDate = plan.sourceDate,
                            destinationName = plan.destinationName,
                            destinationDate = plan.destinationDate,
                            participants = plan.participants,
                            isRoundTrip = plan.isRoundTrip,
                            trackFuelAndOdometer = plan.trackFuelAndOdometer,
                            avgMileage = plan.avgMileage,
                            startOdometer = plan.startOdometer,
                            points = updatedPointsList
                        )
                        showInsertPointDialog = false
                    }
                ) {
                    Text("Insert Point")
                }
            },
            dismissButton = {
                TextButton(onClick = { showInsertPointDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun AddTravelExpenseDialog(
    planDetails: TravelPlanWithDetails,
    selectedPoint: TravelPointEntity?,
    viewModel: ExpenseViewModel,
    onDismiss: () -> Unit,
    onNavigate: ((String) -> Unit)? = null
) {
    val plan = planDetails.plan
    val context = LocalContext.current
    val participants = remember(plan.participants) {
        plan.participants.split(",").map { it.trim() }.filter { it.isNotBlank() }
    }
    val categories by viewModel.getAllCategories().collectAsState(initial = emptyList())
    val accounts by viewModel.getAllAccounts().collectAsState(initial = emptyList())

    var date by remember { mutableStateOf(selectedPoint?.pointDate ?: LocalDate.now().toString()) }
    var time by remember { mutableStateOf(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))) }
    var broadCategory by remember { mutableStateOf("Travel") }
    var broadExpanded by remember { mutableStateOf(false) }

    var selectedMinorCategory by remember { mutableStateOf<Category?>(null) }
    var categoryExpanded by remember { mutableStateOf(false) }

    var amountInput by remember { mutableStateOf("") }
    var paidBy by remember { mutableStateOf(participants.firstOrNull() ?: "Self") }
    var paidByExpanded by remember { mutableStateOf(false) }

    var notes by remember { mutableStateOf("") }

    var selectedAccount by remember { mutableStateOf<Account?>(accounts.firstOrNull()) }
    var accountExpanded by remember { mutableStateOf(false) }
    var merchantName by remember { mutableStateOf("") }
    var isDiscretionary by remember { mutableStateOf(false) }
    var negotiationAmount by remember { mutableStateOf("") }

    var travelLegSource by remember { mutableStateOf(plan.sourceName) }
    var travelLegDestination by remember { mutableStateOf(plan.destinationName) }

    var odometerReading by remember { mutableStateOf("") }
    var fuelPricePerLiter by remember { mutableStateOf("") }

    val broadCategories = listOf("Hotel Stay", "Travel", "Food", "Fuel Cost", "Entertainment", "Adventures", "Others")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Expense (${selectedPoint?.pointName ?: "Trip"})") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DatePickerField(
                        value = date,
                        label = "Date",
                        onDateSelected = { date = it },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(value = time, onValueChange = { time = it }, label = { Text("Time") }, modifier = Modifier.weight(1f), singleLine = true)
                }

                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { broadExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Broad Category: $broadCategory")
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(expanded = broadExpanded, onDismissRequest = { broadExpanded = false }) {
                        broadCategories.forEach { c ->
                            DropdownMenuItem(text = { Text(c) }, onClick = { broadCategory = c; broadExpanded = false })
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { categoryExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(selectedMinorCategory?.name ?: "Select DB Minor Category")
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(expanded = categoryExpanded, onDismissRequest = { categoryExpanded = false }) {
                        categories.forEach { c ->
                            DropdownMenuItem(text = { Text("${c.name} (${c.type})") }, onClick = { selectedMinorCategory = c; categoryExpanded = false })
                        }
                    }
                }

                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it },
                    label = { Text("Amount (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { paidByExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Paid By: $paidBy")
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(expanded = paidByExpanded, onDismissRequest = { paidByExpanded = false }) {
                        participants.forEach { p ->
                            DropdownMenuItem(text = { Text(p) }, onClick = { paidBy = p; paidByExpanded = false })
                        }
                    }
                }

                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth())

                if (paidBy.equals("Self", ignoreCase = true)) {
                    Text("Self Payment Details", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { accountExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(selectedAccount?.name ?: "Select Payment Account")
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(expanded = accountExpanded, onDismissRequest = { accountExpanded = false }) {
                            accounts.forEach { a ->
                                DropdownMenuItem(text = { Text(a.name) }, onClick = { selectedAccount = a; accountExpanded = false })
                            }
                        }
                    }

                    OutlinedTextField(value = merchantName, onValueChange = { merchantName = it }, label = { Text("Merchant Name") }, modifier = Modifier.fillMaxWidth())

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isDiscretionary, onCheckedChange = { isDiscretionary = it })
                        Text("Discretionary Spending")
                    }
                }

                if (broadCategory == "Travel") {
                    Text("Travel Leg Details", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = travelLegSource, onValueChange = { travelLegSource = it }, label = { Text("Leg Source") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = travelLegDestination, onValueChange = { travelLegDestination = it }, label = { Text("Leg Destination") }, modifier = Modifier.weight(1f))
                    }
                }

                if (broadCategory == "Fuel Cost") {
                    Text("Fuel & Odometer Details", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = odometerReading, onValueChange = { odometerReading = it }, label = { Text("Odometer") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = fuelPricePerLiter, onValueChange = { fuelPricePerLiter = it }, label = { Text("Fuel Price / L") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = amountInput.toDoubleOrNull() != null && amountInput.toDouble() > 0,
                onClick = {
                    val amt = amountInput.toDoubleOrNull() ?: 0.0
                    viewModel.addTravelExpense(
                        planId = plan.id,
                        pointId = selectedPoint?.id,
                        date = date,
                        time = time,
                        broadCategory = broadCategory,
                        minorCategoryId = selectedMinorCategory?.id,
                        amount = amt,
                        paidBy = paidBy,
                        notes = notes.ifBlank { null },
                        accountId = selectedAccount?.id,
                        merchantName = merchantName.ifBlank { null },
                        isDiscretionary = isDiscretionary,
                        negotiationAmountOriginal = negotiationAmount.toDoubleOrNull(),
                        tags = null,
                        travelLegSource = travelLegSource.ifBlank { null },
                        travelLegDestination = travelLegDestination.ifBlank { null },
                        odometerReading = odometerReading.toDoubleOrNull(),
                        fuelPricePerLiter = fuelPricePerLiter.toDoubleOrNull()
                    )
                    showMessage(context, "Travel Expense Added")
                    onDismiss()
                }
            ) {
                Text("Add Expense")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun TravelSettlementDialog(
    planDetails: TravelPlanWithDetails,
    viewModel: ExpenseViewModel,
    onDismiss: () -> Unit
) {
    val plan = planDetails.plan
    val context = LocalContext.current
    val accounts by viewModel.getAllAccounts().collectAsState(initial = emptyList())
    val summary = remember(planDetails) { viewModel.calculateTravelSettlement(planDetails) }

    val otherParticipants = remember(plan.participants) {
        plan.participants.split(",").map { it.trim() }.filter { it.isNotBlank() && !it.equals("Self", ignoreCase = true) }
    }

    val participantAccountMappings = remember { mutableStateMapOf<String, Int>() }
    var isReviewingSettlement by remember { mutableStateOf(false) }

    LaunchedEffect(accounts) {
        if (accounts.isNotEmpty()) {
            otherParticipants.forEach { p ->
                if (!participantAccountMappings.containsKey(p)) {
                    participantAccountMappings[p] = accounts.first().id
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Trip Summary & Settlement", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!isReviewingSettlement) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Total Trip Expense", style = MaterialTheme.typography.labelMedium)
                            Text("₹${String.format(Locale.US, "%.2f", summary.totalExpense)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    Text("Expense Breakdown by Category", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    summary.categoryTotals.forEach { (cat, amt) ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(cat, style = MaterialTheme.typography.bodyMedium)
                            Text("₹${String.format(Locale.US, "%.2f", amt)}", fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text("Per-Person Shares", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    summary.participantShares.forEach { (p, share) ->
                        val paid = summary.participantPaidTotals[p] ?: 0.0
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("$p (Paid ₹${String.format(Locale.US, "%.0f", paid)})", style = MaterialTheme.typography.bodyMedium)
                            Text("Share: ₹${String.format(Locale.US, "%.2f", share)}", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text("Who Settles to Whom", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (summary.settlements.isEmpty()) {
                        Text("All expenses are evenly settled!", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF2E7D32))
                    } else {
                        summary.settlements.forEach { s ->
                            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))) {
                                Row(modifier = Modifier.padding(10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("${s.fromParticipant} ➔ ${s.toParticipant}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                    Text("₹${String.format(Locale.US, "%.2f", s.amount)}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }

                    if (plan.trackFuelAndOdometer) {
                        Spacer(Modifier.height(4.dp))
                        Text("Vehicle & Fuel Analytics", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Total KM Run: ${String.format(Locale.US, "%.1f", summary.totalKmRun)} KM")
                                Text("Total Fuel Refill: ₹${String.format(Locale.US, "%.2f", summary.totalFuelAmount)}")
                                Text("Avg Fuel Price: ₹${String.format(Locale.US, "%.2f", summary.avgFuelPrice)} / L")
                                Text("Approx Fuel Qty Left: ${String.format(Locale.US, "%.2f", summary.approxFuelQtyLeft)} L")
                            }
                        }
                    }
                } else {
                    Text("Map Settlement Accounts for Participants", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("Select which database account each participant's settlement is recorded to:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    otherParticipants.forEach { p ->
                        var accExpanded by remember { mutableStateOf(false) }
                        val selectedAccId = participantAccountMappings[p]
                        val selectedAcc = accounts.find { it.id == selectedAccId }

                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text("Participant: $p", fontWeight = FontWeight.Bold)
                            Box(modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(onClick = { accExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text(selectedAcc?.name ?: "Select Account")
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                                }
                                DropdownMenu(expanded = accExpanded, onDismissRequest = { accExpanded = false }) {
                                    accounts.forEach { a ->
                                        DropdownMenuItem(text = { Text(a.name) }, onClick = { participantAccountMappings[p] = a.id; accExpanded = false })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!isReviewingSettlement) {
                Button(onClick = { isReviewingSettlement = true }) {
                    Text("Review & Record to Main DB")
                }
            } else {
                Button(
                    onClick = {
                        viewModel.finalizeTravelSettlement(
                            planId = plan.id,
                            participantAccountMappings = participantAccountMappings,
                            onComplete = {
                                showMessage(context, "Settlement finalized and booked to main DB")
                                onDismiss()
                            }
                        )
                    }
                ) {
                    Text("Confirm Settlement Booking")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

private fun showCalendarDatePicker(
    context: android.content.Context,
    initialDateStr: String,
    onDateSelected: (String) -> Unit
) {
    val dateParts = try {
        val parts = initialDateStr.split("-")
        if (parts.size == 3) Triple(parts[0].toInt(), parts[1].toInt() - 1, parts[2].toInt())
        else null
    } catch (e: Exception) { null }

    val today = LocalDate.now()
    val y = dateParts?.first ?: today.year
    val m = dateParts?.second ?: (today.monthValue - 1)
    val d = dateParts?.third ?: today.dayOfMonth

    FinDatePickerDialog(context, { _, year, month, dayOfMonth ->
        onDateSelected(String.format(Locale.US, "%d-%02d-%02d", year, month + 1, dayOfMonth))
    }, y, m, d).show()
}

@Composable
private fun DatePickerField(
    value: String,
    label: String,
    onDateSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Box(
        modifier = modifier.clickable {
            showCalendarDatePicker(context, value, onDateSelected)
        }
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            label = { Text(label) },
            readOnly = true,
            enabled = false,
            trailingIcon = {
                Icon(
                    imageVector = Icons.Default.DateRange,
                    contentDescription = "Select Date",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        showCalendarDatePicker(context, value, onDateSelected)
                    }
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                disabledTextColor = MaterialTheme.colorScheme.onSurface,
                disabledBorderColor = MaterialTheme.colorScheme.outline,
                disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledTrailingIconColor = MaterialTheme.colorScheme.primary
            ),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun TravelDailyBudgetCard(planDetails: TravelPlanWithDetails, viewModel: ExpenseViewModel) {
    val plan = planDetails.plan
    val start = try { LocalDate.parse(plan.startDate.take(10)) } catch (e: Exception) { return }
    val end = try { LocalDate.parse(plan.endDate.take(10)) } catch (e: Exception) { return }
    if (end.isBefore(start)) return
    val days = java.time.temporal.ChronoUnit.DAYS.between(start, end).toInt() + 1
    var budget by remember(plan.id) { mutableStateOf(viewModel.prefs.getFloat("travel_budget_${plan.id}", 0f).toDouble()) }
    var editing by remember { mutableStateOf(false) }
    var input by remember(plan.id) { mutableStateOf(if (budget > 0) plainNumber(budget) else "") }
    val spentByDay = planDetails.expenses.groupBy { it.date.take(10) }.mapValues { e -> e.value.sumOf { it.amount } }
    val spent = planDetails.expenses.sumOf { it.amount }
    val perDay = if (budget > 0) budget / days else 0.0
    val today = LocalDate.now()

    Card(shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.travel_daily_budget), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { editing = !editing }) { Text(stringResource(if (budget > 0) R.string.travel_budget_change else R.string.travel_budget_set)) }
            }
            if (editing) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = input, onValueChange = { input = it }, singleLine = true,
                        label = { Text(stringResource(R.string.travel_budget_total)) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        budget = input.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                        viewModel.prefs.edit().putFloat("travel_budget_${plan.id}", budget.toFloat()).apply()
                        editing = false
                    }) { Text(stringResource(R.string.btn_save)) }
                }
            }
            if (budget <= 0) {
                Text(stringResource(R.string.travel_budget_hint, days), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            Text(
                stringResource(R.string.travel_budget_summary, viewModel.formatAmount(perDay), days, viewModel.formatAmount(spent), viewModel.formatAmount(budget)),
                style = MaterialTheme.typography.bodyMedium
            )
            if (!today.isBefore(start) && !today.isAfter(end)) {
                val daysLeft = java.time.temporal.ChronoUnit.DAYS.between(today, end).toInt() + 1
                val left = budget - spent
                Text(
                    if (left > 0) stringResource(R.string.travel_budget_left_per_day, viewModel.formatAmount(left / daysLeft), daysLeft)
                    else stringResource(R.string.travel_budget_over, viewModel.formatAmount(-left)),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (left > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(8.dp))
            val maxV = maxOf(perDay, spentByDay.values.maxOrNull() ?: 0.0).takeIf { it > 0 } ?: 1.0
            Row(Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                for (i in 0 until days.coerceAtMost(31)) {
                    val d = start.plusDays(i.toLong())
                    val v = spentByDay[d.toString()] ?: 0.0
                    val over = v > perDay
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().fillMaxHeight((v / maxV).toFloat().coerceIn(0f, 1f))
                            .background(if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)))
                        Box(Modifier.fillMaxWidth().fillMaxHeight((perDay / maxV).toFloat().coerceIn(0f, 1f)), contentAlignment = Alignment.TopCenter) {
                            Box(Modifier.fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.onSurface))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(start.format(java.time.format.DateTimeFormatter.ofPattern("dd MMM")), style = MaterialTheme.typography.labelSmall)
                Text(end.format(java.time.format.DateTimeFormatter.ofPattern("dd MMM")), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
