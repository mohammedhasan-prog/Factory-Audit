package com.factoryaudit.ui.clients

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.CircularProgressIndicator
import com.factoryaudit.data.local.entity.AuditAction
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.domain.model.ClientStatus
import com.factoryaudit.ui.common.Formatters
import com.factoryaudit.ui.theme.LightOnWarningContainer
import com.factoryaudit.ui.theme.LightWarningContainer
import com.factoryaudit.ui.theme.StatusCompleted
import com.factoryaudit.ui.theme.StatusInProgress
import com.factoryaudit.ui.theme.StatusNotStarted
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private fun formatCompactDateTime(epochMillis: Long): String =
    Formatters.formatDateTime(epochMillis)

private fun formatAuditRowTitle(log: AuditLogEntity): String = when (log.action) {
    AuditAction.LOTS_PROCESSED_CHANGED ->
        "Processed ${log.oldValue ?: "?"} → ${log.newValue ?: "?"}"
    AuditAction.LOTS_SENT_CHANGED ->
        "Sent ${log.oldValue ?: "?"} → ${log.newValue ?: "?"}"
    AuditAction.CLIENT_CREATED ->
        "Created with ${log.newValue ?: "0"} lots sent"
    AuditAction.CLIENT_EDITED ->
        "Edited ${log.oldValue ?: ""} → ${log.newValue ?: ""}".trim()
    AuditAction.CLIENT_DELETED ->
        "Client removed (${log.oldValue ?: ""})".trim()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientDetailScreen(
    onBack: () -> Unit,
    onEditClient: (String) -> Unit,
    viewModel: ClientDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state.deleted) {
        if (state.deleted) {
            onBack()
        }
    }

    // Ensure any pending debounced +/- taps are persisted if the user leaves the screen
    DisposableEffect(Unit) {
        onDispose {
            viewModel.flushPendingChanges()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Client Detail")
                        if (state.isAdmin) {
                            Surface(
                                color = LightWarningContainer,
                                contentColor = LightOnWarningContainer,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = "Admin",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            viewModel.flushPendingChanges()
                            onBack()
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    val client = state.client
                    if (state.isAdmin && client != null) {
                        IconButton(
                            onClick = {
                                viewModel.flushPendingChanges()
                                onEditClient(client.id)
                            },
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit client")
                        }
                        IconButton(onClick = viewModel::onRequestDelete) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete client")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.errorMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null)
                        Text(
                            text = state.errorMessage ?: "",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }

            val client = state.client
            if (client == null && state.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = "Loading client details…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (client == null) {
                Text(
                    text = "Client record not found.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val status = state.displayedStatus
                val percent = (state.displayedProgress * 100f).roundToInt()
                val progressColor = when (status) {
                    ClientStatus.COMPLETED -> StatusCompleted
                    ClientStatus.IN_PROGRESS -> StatusInProgress
                    ClientStatus.NOT_STARTED -> StatusNotStarted
                }

                // 1. Header & Metadata Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = client.firmName,
                                    style = MaterialTheme.typography.headlineMedium,
                                )
                                Text(
                                    text = "${client.personName} · Created ${formatDisplayDate(client.createdAt)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            ClientStatusChip(status = status)
                        }
                    }
                }

                // 2. Circular Progress Ring + 3 Stat Blocks (All Users)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        CircularLotProgress(
                            progress = state.displayedProgress,
                            processed = state.displayedProcessed,
                            sent = client.lotsSent,
                            percent = percent,
                            activeColor = progressColor,
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DetailStatBlock(
                                label = "Sent",
                                value = Formatters.formatInt(client.lotsSent),
                                color = MaterialTheme.colorScheme.primary,
                                onClick = if (state.isAdmin) {
                                    { viewModel.onOpenUpdateLotsSheet(LotEditTarget.SENT) }
                                } else {
                                    null
                                },
                                modifier = Modifier.weight(1f),
                            )
                            DetailStatBlock(
                                label = "Processed",
                                value = Formatters.formatInt(state.displayedProcessed),
                                color = StatusCompleted,
                                modifier = Modifier.weight(1f),
                            )
                            DetailStatBlock(
                                label = "Pending",
                                value = Formatters.formatInt(state.displayedPending),
                                color = StatusInProgress,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // 3. Admin-Only Lots Processed Control Card
                if (state.isAdmin) {
                    AdminLotStepperCard(
                        displayedProcessed = state.displayedProcessed,
                        lotsSent = client.lotsSent,
                        isEditingInline = state.isEditingInlineProcessed,
                        inlineInput = state.inlineProcessedInput,
                        inlineError = state.inlineProcessedError,
                        onStep = viewModel::onStepProcessed,
                        onStartInlineEdit = viewModel::onStartInlineProcessedEdit,
                        onInlineInputChanged = viewModel::onInlineProcessedInputChanged,
                        onCommitInlineEdit = viewModel::onCommitInlineProcessed,
                        onCancelInlineEdit = viewModel::onCancelInlineProcessed,
                        onOpenUpdateSheet = { viewModel.onOpenUpdateLotsSheet(LotEditTarget.PROCESSED) },
                    )
                }

                // 4. Recent Lot Changes (Last 10 entries, visible to all users)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Recent lot changes",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        if (state.recentLogs.isEmpty()) {
                            Text(
                                text = "No changes logged for this client yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        } else {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                state.recentLogs.forEachIndexed { index, log ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = formatAuditRowTitle(log),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        val detailLine = buildString {
                                            if (!log.note.isNullOrBlank()) {
                                                append(log.note)
                                                append(" · ")
                                            }
                                            append(formatCompactDateTime(log.timestamp))
                                        }
                                        Text(
                                            text = detailLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (index < state.recentLogs.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Update Lots Modal Bottom Sheet (Admin only)
    val activeClient = state.client
    val activeSheet = state.updateLotsSheet
    if (state.isAdmin && activeClient != null && activeSheet != null) {
        UpdateLotsBottomSheet(
            client = activeClient,
            sheetState = activeSheet,
            onTargetChanged = viewModel::onSheetTargetChanged,
            onInputChanged = viewModel::onSheetInputChanged,
            onStep = viewModel::onSheetStep,
            onNoteChanged = viewModel::onSheetNoteChanged,
            onDismiss = viewModel::onDismissUpdateLotsSheet,
            onConfirm = viewModel::onConfirmUpdateLotsSheet,
        )
    }

    // Delete Confirmation Dialog (Admin only)
    if (state.showDeleteConfirmation && activeClient != null) {
        AlertDialog(
            onDismissRequest = viewModel::onDismissDelete,
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("Delete ${activeClient.firmName}?") },
            text = {
                Text(
                    "This removes the client and its ${activeClient.lotsSent} lot records from active tracking. The deletion will still be recorded in the Audit Log.",
                )
            },
            dismissButton = {
                TextButton(onClick = viewModel::onDismissDelete) {
                    Text("Cancel")
                }
            },
            confirmButton = {
                Button(
                    onClick = viewModel::onConfirmDelete,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Delete")
                }
            },
        )
    }
}

@Composable
private fun CircularLotProgress(
    progress: Float,
    processed: Int,
    sent: Int,
    percent: Int,
    activeColor: Color,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    Box(
        modifier = Modifier.size(160.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 12.dp.toPx()
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(strokePx / 2f, strokePx / 2f)

            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            drawArc(
                color = activeColor,
                startAngle = -90f,
                sweepAngle = 360f * progress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "${Formatters.formatInt(processed)} / ${Formatters.formatInt(sent)}",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "$percent% processed",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AdminLotStepperCard(
    displayedProcessed: Int,
    lotsSent: Int,
    isEditingInline: Boolean,
    inlineInput: String,
    inlineError: String?,
    onStep: (Int) -> Unit,
    onStartInlineEdit: () -> Unit,
    onInlineInputChanged: (String) -> Unit,
    onCommitInlineEdit: () -> Unit,
    onCancelInlineEdit: () -> Unit,
    onOpenUpdateSheet: () -> Unit,
) {
    val canDecrement = displayedProcessed > 0
    val canIncrement = displayedProcessed < lotsSent

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Lots processed",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Max $lotsSent",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (isEditingInline) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = inlineInput,
                        onValueChange = onInlineInputChanged,
                        singleLine = true,
                        isError = inlineError != null,
                        textStyle = MaterialTheme.typography.headlineSmall.copy(
                            textAlign = TextAlign.Center,
                        ),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { onCommitInlineEdit() }),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onCommitInlineEdit,
                        enabled = inlineError == null,
                    ) {
                        Icon(Icons.Default.Check, contentDescription = "Apply processed lots")
                    }
                    IconButton(onClick = onCancelInlineEdit) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel")
                    }
                }
                if (inlineError != null) {
                    Text(
                        text = inlineError,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RepeatingStepperButton(
                        icon = Icons.Default.Remove,
                        contentDescription = "Decrease lots processed",
                        enabled = canDecrement,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onStep = { onStep(-1) },
                    )

                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                            .clickable(onClick = onStartInlineEdit),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = displayedProcessed.toString(),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    RepeatingStepperButton(
                        icon = Icons.Default.Add,
                        contentDescription = "Increase lots processed",
                        enabled = canIncrement,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onStep = { onStep(1) },
                    )
                }
            }

            Button(
                onClick = onOpenUpdateSheet,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Icon(Icons.Default.EditNote, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Update lots")
            }
        }
    }
}

/**
 * Tactile 56dp stepper button supporting both single tap and long-press continuous repeat.
 */
@Composable
private fun RepeatingStepperButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    containerColor: Color,
    contentColor: Color,
    onStep: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnStep by rememberUpdatedState(onStep)
    val currentEnabled by rememberUpdatedState(enabled)
    val scope = rememberCoroutineScope()

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (enabled) containerColor else containerColor.copy(alpha = 0.4f),
        contentColor = if (enabled) contentColor else contentColor.copy(alpha = 0.4f),
        modifier = modifier
            .size(56.dp)
            .semantics {
                this.role = Role.Button
                this.contentDescription = contentDescription
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    if (!currentEnabled) return@awaitEachGesture
                    currentOnStep()
                    val repeatJob = scope.launch {
                        delay(400L)
                        while (currentEnabled) {
                            currentOnStep()
                            delay(120L)
                        }
                    }
                    waitForUpOrCancellation()
                    repeatJob.cancel()
                }
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(imageVector = icon, contentDescription = null)
        }
    }
}

@Composable
private fun DetailStatBlock(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        modifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = color,
            )
        }
    }
}
