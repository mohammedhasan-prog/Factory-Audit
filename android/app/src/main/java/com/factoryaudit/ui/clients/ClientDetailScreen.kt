package com.factoryaudit.ui.clients

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.factoryaudit.data.export.createPdfShareIntent
import com.factoryaudit.data.local.entity.AuditAction
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.data.local.entity.LedgerEntryEntity
import com.factoryaudit.data.local.entity.LedgerEntryType
import com.factoryaudit.domain.model.ClientStatus
import com.factoryaudit.ui.common.Formatters
import com.factoryaudit.ui.theme.LightOnWarningContainer
import com.factoryaudit.ui.theme.LightWarningContainer
import com.factoryaudit.ui.theme.StatusCompleted
import com.factoryaudit.ui.theme.StatusInProgress
import com.factoryaudit.ui.theme.StatusNotStarted
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val REGISTER_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d.M.yy", Locale.US)

private fun formatRegisterDate(epochMillis: Long): String =
    REGISTER_DATE_FORMATTER.format(
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()),
    )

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
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(state.deleted) {
        if (state.deleted) {
            onBack()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ClientDetailEvent.SharePdf -> {
                    val chooser = createPdfShareIntent(
                        uri = event.uri,
                        firmName = event.firmName,
                        fileName = event.fileName,
                    )
                    runCatching { context.startActivity(chooser) }
                        .onSuccess {
                            snackbarHostState.showSnackbar("Saved ${event.fileName} to Downloads.")
                        }
                        .onFailure {
                            snackbarHostState.showSnackbar("Saved ${event.fileName} to Downloads.")
                        }
                }
                is ClientDetailEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(event.message)
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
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
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    val client = state.client
                    if (state.isAdmin && client != null) {
                        IconButton(
                            onClick = viewModel::onExportConfirmationPdf,
                            enabled = !state.isExportingPdf,
                        ) {
                            Icon(
                                imageVector = Icons.Default.PictureAsPdf,
                                contentDescription = "Download confirmation PDF",
                            )
                        }
                        IconButton(onClick = { onEditClient(client.id) }) {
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
                                if (client.lrNumber.isNotBlank()) {
                                    Text(
                                        text = "LR No: ${client.lrNumber}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            ClientStatusChip(status = status)
                        }
                    }
                }

                // 2. Overall Circular Progress Ring + Total Stat Blocks (All Users)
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

                        val isNilBalance = client.lotsSent > 0 && state.displayedPending == 0
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DetailStatBlock(
                                label = "Inward Than",
                                value = Formatters.formatInt(client.lotsSent),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            DetailStatBlock(
                                label = "Outward Than",
                                value = Formatters.formatInt(state.displayedProcessed),
                                color = StatusCompleted,
                                modifier = Modifier.weight(1f),
                            )
                            DetailStatBlock(
                                label = "Balance",
                                value = if (isNilBalance) "NIL" else Formatters.formatInt(state.displayedPending),
                                color = if (isNilBalance) StatusCompleted else StatusInProgress,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // 2b. Admin Quick Ledger Actions (+ Inward LR / + Outward Challan)
                if (state.isAdmin) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { viewModel.onOpenInwardDialog() },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowDownward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Inward (LR)")
                        }
                        FilledTonalButton(
                            onClick = { viewModel.onOpenOutwardDialog() },
                            enabled = state.displayedPending > 0,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = StatusCompleted.copy(alpha = 0.14f),
                                contentColor = StatusCompleted,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowUpward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Outward (CH)")
                        }
                    }
                }

                // 2c. Party Register (Two-Column Khata View: Inward LR | Outward Challan + Running BAL.)
                PartyRegisterCard(
                    ledgerEntries = state.ledgerEntries,
                    qualityLots = state.qualityLots,
                    selectedMarkaFilter = state.selectedMarkaFilter,
                    isAdmin = state.isAdmin,
                    onSelectMarkaFilter = viewModel::onSelectMarkaFilter,
                    onEditInward = viewModel::onOpenEditInwardDialog,
                    onEditOutward = viewModel::onOpenEditOutwardDialog,
                )

                // 3. Marka / Quality-Wise Stock Summary (Computed strictly from Khata ledger)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Marka / Quality Stock (${state.qualityLots.size})",
                        style = MaterialTheme.typography.titleMedium,
                    )

                    if (state.qualityLots.isEmpty()) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        ) {
                            Text(
                                text = "No Marka stock recorded yet. Record an Inward (LR) entry above to open a Marka.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    } else {
                        state.qualityLots.forEach { item ->
                            QualityLotCard(
                                item = item,
                                isAdmin = state.isAdmin,
                                onQuickInward = { viewModel.onOpenInwardDialog(prefillMarka = item.entity.qualityName) },
                                onQuickOutward = { viewModel.onOpenOutwardDialog(prefillMarka = item.entity.qualityName) },
                            )
                        }
                    }

                    if (state.isAdmin) {
                        OutlinedButton(
                            onClick = viewModel::onExportConfirmationPdf,
                            enabled = !state.isExportingPdf,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (state.isExportingPdf) "Preparing PDF…" else "Client confirmation PDF")
                        }
                    }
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

    // Add / Edit Inward (LR) Entry Dialog (Admin only)
    val inwardDialog = state.inwardDialog
    if (state.isAdmin && inwardDialog != null) {
        InwardEntryDialog(
            dialog = inwardDialog,
            existingMarkas = state.qualityLots.map { it.entity.qualityName },
            onDateChanged = viewModel::onInwardDateChanged,
            onLrChanged = viewModel::onInwardLrChanged,
            onApplyOpeningStock = viewModel::onInwardApplyOpeningStock,
            onMarkaChanged = viewModel::onInwardMarkaChanged,
            onThanChanged = viewModel::onInwardThanChanged,
            onNoteChanged = viewModel::onInwardNoteChanged,
            onRequestDelete = viewModel::onRequestDeleteInwardEntry,
            onDismissDelete = viewModel::onDismissDeleteInwardEntry,
            onConfirmDelete = viewModel::onConfirmDeleteInwardEntry,
            onDismiss = viewModel::onDismissInwardDialog,
            onConfirm = viewModel::onConfirmInwardEntry,
        )
    }

    // Add / Edit Outward (Challan) Entry Dialog (Admin only)
    val outwardDialog = state.outwardDialog
    if (state.isAdmin && outwardDialog != null) {
        OutwardEntryDialog(
            dialog = outwardDialog,
            qualityLots = state.qualityLots,
            onDateChanged = viewModel::onOutwardDateChanged,
            onChallanChanged = viewModel::onOutwardChallanChanged,
            onMarkaChanged = viewModel::onOutwardMarkaChanged,
            onThanChanged = viewModel::onOutwardThanChanged,
            onNoteChanged = viewModel::onOutwardNoteChanged,
            onRequestDelete = viewModel::onRequestDeleteOutwardEntry,
            onDismissDelete = viewModel::onDismissDeleteOutwardEntry,
            onConfirmDelete = viewModel::onConfirmDeleteOutwardEntry,
            onDismiss = viewModel::onDismissOutwardDialog,
            onConfirm = viewModel::onConfirmOutwardEntry,
        )
    }

    // Client Delete Confirmation Dialog (Admin only)
    val activeClient = state.client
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
private fun PartyRegisterCard(
    ledgerEntries: List<LedgerEntryEntity>,
    qualityLots: List<QualityLotDisplayItem>,
    selectedMarkaFilter: String?,
    isAdmin: Boolean,
    onSelectMarkaFilter: (String?) -> Unit,
    onEditInward: (LedgerEntryEntity) -> Unit,
    onEditOutward: (LedgerEntryEntity) -> Unit,
) {
    val allMarkas = remember(ledgerEntries, qualityLots) {
        linkedSetOf<String>().apply {
            qualityLots.forEach { add(it.entity.qualityName) }
            ledgerEntries.forEach { if (it.marka.isNotBlank()) add(it.marka) }
        }.toList()
    }

    val filteredEntries = remember(ledgerEntries, selectedMarkaFilter) {
        if (selectedMarkaFilter == null) {
            ledgerEntries
        } else {
            ledgerEntries.filter { it.marka.equals(selectedMarkaFilter, ignoreCase = true) }
        }
    }

    val runningBalanceByOutwardId = remember(filteredEntries) {
        val sorted = filteredEntries.sortedWith(
            compareBy<LedgerEntryEntity> { it.entryDate }
                .thenBy { if (it.entryType == LedgerEntryType.INWARD) 0 else 1 }
                .thenBy { it.createdAt },
        )
        val result = mutableMapOf<String, Int>()
        var bal = 0
        sorted.forEach { entry ->
            if (entry.entryType == LedgerEntryType.INWARD) {
                bal += entry.than
            } else {
                bal -= entry.than
                result[entry.id] = bal.coerceAtLeast(0)
            }
        }
        result
    }

    val inwardRows = remember(filteredEntries) {
        filteredEntries
            .filter { it.entryType == LedgerEntryType.INWARD }
            .sortedWith(compareBy<LedgerEntryEntity> { it.entryDate }.thenBy { it.createdAt })
    }
    val outwardRows = remember(filteredEntries) {
        filteredEntries
            .filter { it.entryType == LedgerEntryType.OUTWARD }
            .sortedWith(compareBy<LedgerEntryEntity> { it.entryDate }.thenBy { it.createdAt })
    }

    val totalInward = inwardRows.sumOf { it.than }
    val totalOutward = outwardRows.sumOf { it.than }
    val closingBalance = (totalInward - totalOutward).coerceAtLeast(0)
    val isNil = totalInward > 0 && closingBalance == 0

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Party Register (Khata)",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (isAdmin && (inwardRows.isNotEmpty() || outwardRows.isNotEmpty())) {
                    Text(
                        text = "Tap any L.R. or Challan row to edit or delete",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = "${inwardRows.size} In · ${outwardRows.size} Out",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (allMarkas.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedMarkaFilter == null,
                    onClick = { onSelectMarkaFilter(null) },
                    label = { Text("All Markas") },
                )
                allMarkas.forEach { marka ->
                    FilterChip(
                        selected = selectedMarkaFilter.equals(marka, ignoreCase = true),
                        onClick = { onSelectMarkaFilter(marka) },
                        label = { Text(marka) },
                    )
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            if (inwardRows.isEmpty() && outwardRows.isEmpty()) {
                Text(
                    text = "No register entries yet. Tap Inward (LR) to log incoming stock.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                val dividerColor = MaterialTheme.colorScheme.outlineVariant
                val primaryColor = MaterialTheme.colorScheme.primary
                val rowCount = maxOf(inwardRows.size, outwardRows.size)
                val inwardWidth = 280.dp
                val outwardWidth = 324.dp
                val totalWidth = 605.dp

                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        // Top split banners
                        Row(
                            modifier = Modifier
                                .width(totalWidth)
                                .height(IntrinsicSize.Min),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(inwardWidth)
                                    .background(primaryColor)
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "INWARD (L.R. / MAAL AAYA)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(Color.White.copy(alpha = 0.4f)),
                            )
                            Box(
                                modifier = Modifier
                                    .width(outwardWidth)
                                    .background(Color(0xFF0F4C5C))
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "OUTWARD (CHALLAN DISPATCH)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                            }
                        }

                        // Column headers
                        Row(
                            modifier = Modifier
                                .width(totalWidth)
                                .height(IntrinsicSize.Min)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            LedgerHalfHeader(
                                refHeader = "L.R. NO.",
                                showBalanceColumn = false,
                                modifier = Modifier.width(inwardWidth),
                            )
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(primaryColor.copy(alpha = 0.5f)),
                            )
                            LedgerHalfHeader(
                                refHeader = "CH. NO.",
                                showBalanceColumn = true,
                                modifier = Modifier.width(outwardWidth),
                            )
                        }
                        HorizontalDivider(
                            modifier = Modifier.width(totalWidth),
                            color = dividerColor,
                        )

                        // Paired Rows
                        for (i in 0 until rowCount) {
                            val inEntry = inwardRows.getOrNull(i)
                            val outEntry = outwardRows.getOrNull(i)
                            val rowBg = if (i % 2 == 1) {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            } else {
                                Color.Transparent
                            }

                            Row(
                                modifier = Modifier
                                    .width(totalWidth)
                                    .height(IntrinsicSize.Min)
                                    .background(rowBg),
                            ) {
                                LedgerHalfRow(
                                    entry = inEntry,
                                    thanColor = primaryColor,
                                    showBalanceColumn = false,
                                    balanceValue = null,
                                    onClick = if (isAdmin && inEntry != null) {
                                        { onEditInward(inEntry) }
                                    } else {
                                        null
                                    },
                                    modifier = Modifier.width(inwardWidth),
                                )
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .fillMaxHeight()
                                        .background(primaryColor.copy(alpha = 0.45f)),
                                )
                                LedgerHalfRow(
                                    entry = outEntry,
                                    thanColor = StatusCompleted,
                                    showBalanceColumn = true,
                                    balanceValue = outEntry?.let { runningBalanceByOutwardId[it.id] ?: 0 },
                                    onClick = if (isAdmin && outEntry != null) {
                                        { onEditOutward(outEntry) }
                                    } else {
                                        null
                                    },
                                    modifier = Modifier.width(outwardWidth),
                                )
                            }
                            HorizontalDivider(
                                modifier = Modifier.width(totalWidth),
                                color = dividerColor.copy(alpha = 0.6f),
                            )
                        }

                        // Totals Row
                        Row(
                            modifier = Modifier
                                .width(totalWidth)
                                .height(IntrinsicSize.Min)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            Row(
                                modifier = Modifier
                                    .width(inwardWidth)
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Total Inward",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryColor,
                                )
                                Text(
                                    text = "${Formatters.formatInt(totalInward)} Than",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryColor,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(primaryColor.copy(alpha = 0.5f)),
                            )
                            Row(
                                modifier = Modifier
                                    .width(outwardWidth)
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Total Outward",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = StatusCompleted,
                                )
                                Text(
                                    text = "${Formatters.formatInt(totalOutward)} Than",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = StatusCompleted,
                                )
                            }
                        }
                    }

                    // Closing Balance Footer (full width, always visible without scrolling)
                    HorizontalDivider(color = dividerColor)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (isNil) {
                                    StatusCompleted.copy(alpha = 0.12f)
                                } else {
                                    StatusInProgress.copy(alpha = 0.12f)
                                },
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (selectedMarkaFilter != null) {
                                "Closing Balance ($selectedMarkaFilter)"
                            } else {
                                "Closing Balance"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isNil) StatusCompleted else StatusInProgress,
                        ) {
                            Text(
                                text = if (isNil) "NIL" else "${Formatters.formatInt(closingBalance)} Than",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LedgerHalfHeader(
    refHeader: String,
    showBalanceColumn: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "DATE",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(56.dp),
        )
        Text(
            text = refHeader,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "MARKA",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(54.dp),
        )
        Text(
            text = "THAN",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.width(42.dp),
        )
        if (showBalanceColumn) {
            Text(
                text = "BAL.",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.width(44.dp),
            )
        }
    }
}

@Composable
private fun LedgerHalfRow(
    entry: LedgerEntryEntity?,
    thanColor: Color,
    showBalanceColumn: Boolean,
    balanceValue: Int?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val rowModifier = if (entry != null && onClick != null) {
        modifier
            .defaultMinSize(minHeight = 44.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp)
    } else {
        modifier
            .defaultMinSize(minHeight = 44.dp)
            .padding(horizontal = 6.dp, vertical = 8.dp)
    }

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (entry != null) {
            Text(
                text = formatRegisterDate(entry.entryDate),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.width(56.dp),
            )
            Text(
                text = entry.refNumber.ifBlank { "—" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp),
            )
            Text(
                text = entry.marka,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(54.dp),
            )
            Text(
                text = Formatters.formatInt(entry.than),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = thanColor,
                textAlign = TextAlign.End,
                modifier = Modifier.width(42.dp),
            )
            if (showBalanceColumn) {
                val bal = balanceValue ?: 0
                Text(
                    text = if (bal == 0) "NIL" else Formatters.formatInt(bal),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (bal == 0) StatusCompleted else StatusInProgress,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(44.dp),
                )
            }
        } else {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InwardEntryDialog(
    dialog: InwardEntryDialogState,
    existingMarkas: List<String>,
    onDateChanged: (Long) -> Unit,
    onLrChanged: (String) -> Unit,
    onApplyOpeningStock: () -> Unit,
    onMarkaChanged: (String) -> Unit,
    onThanChanged: (String) -> Unit,
    onNoteChanged: (String) -> Unit,
    onRequestDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    var showDatePicker by remember { mutableStateOf(false) }
    val isEditing = dialog.editingEntryId != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (isEditing) "Edit Inward (L.R.)" else "Add Inward (L.R. / Maal Aaya)")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (dialog.error != null) {
                    Text(
                        text = dialog.error,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                if (dialog.showDeleteConfirm) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Delete this inward L.R. entry from the Party Register?",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(onClick = onDismissDelete) { Text("Keep") }
                                Button(
                                    onClick = onConfirmDelete,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError,
                                    ),
                                ) {
                                    Text("Confirm Delete")
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = formatDisplayDate(dialog.entryDate),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Date") },
                    leadingIcon = { Icon(Icons.Default.CalendarToday, contentDescription = null) },
                    trailingIcon = {
                        TextButton(onClick = { showDatePicker = true }) { Text("Change") }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = dialog.lrNumber,
                    onValueChange = onLrChanged,
                    label = { Text("L.R. No. / Opening stock") },
                    placeholder = { Text("e.g. 389444 or Opening stock") },
                    trailingIcon = {
                        TextButton(onClick = onApplyOpeningStock) { Text("Op.") }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (existingMarkas.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        existingMarkas.forEach { marka ->
                            FilterChip(
                                selected = dialog.marka.equals(marka, ignoreCase = true),
                                onClick = { onMarkaChanged(marka) },
                                label = { Text(marka) },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    OutlinedTextField(
                        value = dialog.marka,
                        onValueChange = onMarkaChanged,
                        label = { Text("Marka / Quality *") },
                        placeholder = { Text("e.g. CEP, Ali") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )

                    OutlinedTextField(
                        value = dialog.thanInput,
                        onValueChange = onThanChanged,
                        label = { Text("Than *") },
                        placeholder = { Text("96") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.width(110.dp),
                    )
                }

                OutlinedTextField(
                    value = dialog.note,
                    onValueChange = onNoteChanged,
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (isEditing && !dialog.showDeleteConfirm) {
                    TextButton(
                        onClick = onRequestDelete,
                        enabled = !dialog.isSaving,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Delete this L.R. entry")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !dialog.isSaving,
            ) {
                Text(if (isEditing) "Save Changes" else "Save Inward")
            }
        },
    )

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = dialog.entryDate)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let(onDateChanged)
                        showDatePicker = false
                    },
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OutwardEntryDialog(
    dialog: OutwardEntryDialogState,
    qualityLots: List<QualityLotDisplayItem>,
    onDateChanged: (Long) -> Unit,
    onChallanChanged: (String) -> Unit,
    onMarkaChanged: (String) -> Unit,
    onThanChanged: (String) -> Unit,
    onNoteChanged: (String) -> Unit,
    onRequestDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    var showDatePicker by remember { mutableStateOf(false) }
    val isEditing = dialog.editingEntryId != null
    val selectedQuality = qualityLots.firstOrNull {
        it.entity.qualityName.equals(dialog.marka.trim(), ignoreCase = true)
    }
    val baseBal = selectedQuality?.displayedPending ?: 0
    val editOffset = if (
        isEditing &&
        selectedQuality != null &&
        selectedQuality.entity.qualityName.equals(dialog.originalMarka, ignoreCase = true)
    ) {
        dialog.originalThan
    } else {
        0
    }
    val availableBal = baseBal + editOffset
    val enteredThan = dialog.thanInput.trim().toIntOrNull() ?: 0
    val remainingPreview = (availableBal - enteredThan).coerceAtLeast(0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (isEditing) "Edit Outward (Challan)" else "Add Outward (Challan Dispatch)")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (dialog.error != null) {
                    Text(
                        text = dialog.error,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                if (dialog.showDeleteConfirm) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Delete this outward Challan from the Party Register?",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(onClick = onDismissDelete) { Text("Keep") }
                                Button(
                                    onClick = onConfirmDelete,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError,
                                    ),
                                ) {
                                    Text("Confirm Delete")
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = formatDisplayDate(dialog.entryDate),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Challan Date") },
                    leadingIcon = { Icon(Icons.Default.CalendarToday, contentDescription = null) },
                    trailingIcon = {
                        TextButton(onClick = { showDatePicker = true }) { Text("Change") }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = dialog.challanNumber,
                    onValueChange = onChallanChanged,
                    label = { Text("Challan No. (CH. NO.) *") },
                    placeholder = { Text("e.g. 952, 1047") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (qualityLots.isNotEmpty()) {
                    Text(
                        text = "Select Marka / Quality *",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        qualityLots.forEach { item ->
                            val effectiveChipBal = item.displayedPending + if (
                                isEditing && item.entity.qualityName.equals(dialog.originalMarka, ignoreCase = true)
                            ) {
                                dialog.originalThan
                            } else {
                                0
                            }
                            val balText = if (item.entity.lotsSent > 0 && effectiveChipBal == 0) {
                                "NIL"
                            } else {
                                "$effectiveChipBal Than"
                            }
                            FilterChip(
                                selected = dialog.marka.equals(item.entity.qualityName, ignoreCase = true),
                                onClick = { onMarkaChanged(item.entity.qualityName) },
                                label = { Text("${item.entity.qualityName} ($balText)") },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = dialog.thanInput,
                    onValueChange = onThanChanged,
                    label = { Text("Than Dispatched *") },
                    placeholder = { Text("Available: $availableBal") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (selectedQuality != null && enteredThan > 0 && enteredThan <= availableBal) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (remainingPreview == 0) {
                            StatusCompleted.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (remainingPreview == 0) {
                                "${selectedQuality.entity.qualityName} balance after dispatch: NIL"
                            } else {
                                "${selectedQuality.entity.qualityName} remaining balance: ${Formatters.formatInt(remainingPreview)} Than"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (remainingPreview == 0) StatusCompleted else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }

                OutlinedTextField(
                    value = dialog.note,
                    onValueChange = onNoteChanged,
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (isEditing && !dialog.showDeleteConfirm) {
                    TextButton(
                        onClick = onRequestDelete,
                        enabled = !dialog.isSaving,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Delete this Challan")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !dialog.isSaving,
            ) {
                Text(if (isEditing) "Save Changes" else "Save Outward")
            }
        },
    )

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = dialog.entryDate)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let(onDateChanged)
                        showDatePicker = false
                    },
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
private fun QualityLotCard(
    item: QualityLotDisplayItem,
    isAdmin: Boolean,
    onQuickInward: () -> Unit,
    onQuickOutward: () -> Unit,
) {
    val q = item.entity
    val progressColor = when (item.displayedStatus) {
        ClientStatus.COMPLETED -> StatusCompleted
        ClientStatus.IN_PROGRESS -> StatusInProgress
        ClientStatus.NOT_STARTED -> StatusNotStarted
    }
    val isNil = q.lotsSent > 0 && item.displayedPending == 0
    val balText = if (isNil) "NIL" else Formatters.formatInt(item.displayedPending)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = q.qualityName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                )
                ClientStatusChip(status = item.displayedStatus)
            }

            Text(
                text = "Inward ${Formatters.formatInt(q.lotsSent)} · Outward ${Formatters.formatInt(item.displayedProcessed)} · Balance $balText",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            LinearProgressIndicator(
                progress = { item.displayedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = progressColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )

            if (isAdmin) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onQuickInward,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 44.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowDownward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Inward")
                    }
                    FilledTonalButton(
                        onClick = onQuickOutward,
                        enabled = item.displayedPending > 0,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = StatusCompleted.copy(alpha = 0.14f),
                            contentColor = StatusCompleted,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 44.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowUpward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Outward")
                    }
                }
            }
        }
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
                text = "$percent% dispatched",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
