package com.factoryaudit.ui.audit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.factoryaudit.data.export.createCsvShareIntent
import com.factoryaudit.data.local.entity.AuditAction
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.domain.export.CsvFormatter
import com.factoryaudit.domain.model.AuditDateRangePreset
import com.factoryaudit.domain.model.AuditLogFilter
import com.factoryaudit.ui.common.Formatters

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AuditLogScreen(
    onBack: () -> Unit,
    viewModel: AuditLogViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pagedLogs = viewModel.pagedLogs.collectAsLazyPagingItems()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    var showClientMenu by remember { mutableStateOf(false) }
    var showActionMenu by remember { mutableStateOf(false) }
    var showDateMenu by remember { mutableStateOf(false) }
    var showCustomDateRangePicker by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is AuditLogEvent.ShareCsv -> {
                    val chooser = createCsvShareIntent(
                        uri = event.uri,
                        subject = "Factory Audit Log (${event.fileName})",
                        chooserTitle = "Share Audit Log CSV",
                    )
                    runCatching { context.startActivity(chooser) }
                        .onFailure {
                            snackbarHostState.showSnackbar("No app available to share CSV file.")
                        }
                }
                is AuditLogEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(event.message)
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Audit Log",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = "Read-only system trail",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Navigate back to clients",
                        )
                    }
                },
                actions = {
                    if (uiState.isAdmin) {
                        TextButton(
                            onClick = viewModel::onExportCsv,
                            enabled = !uiState.isExporting,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            if (uiState.isExporting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Export CSV")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Combinable Filter Controls Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Client filter
                Box {
                    FilterChip(
                        selected = uiState.filter.clientName != null,
                        onClick = { showClientMenu = true },
                        label = {
                            Text(
                                text = uiState.filter.clientName ?: "Client",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Filter by client",
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    )
                    DropdownMenu(
                        expanded = showClientMenu,
                        onDismissRequest = { showClientMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("All clients") },
                            onClick = {
                                showClientMenu = false
                                viewModel.onClientFilterSelected(null)
                            },
                        )
                        uiState.availableClients.forEach { clientName ->
                            DropdownMenuItem(
                                text = { Text(clientName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = {
                                    showClientMenu = false
                                    viewModel.onClientFilterSelected(clientName)
                                },
                            )
                        }
                    }
                }

                // Action type filter
                Box {
                    FilterChip(
                        selected = uiState.filter.action != null,
                        onClick = { showActionMenu = true },
                        label = {
                            Text(
                                text = uiState.filter.action?.let { CsvFormatter.actionLabel(it) } ?: "Action",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Filter by action type",
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    )
                    DropdownMenu(
                        expanded = showActionMenu,
                        onDismissRequest = { showActionMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("All actions") },
                            onClick = {
                                showActionMenu = false
                                viewModel.onActionFilterSelected(null)
                            },
                        )
                        AuditAction.entries.forEach { action ->
                            DropdownMenuItem(
                                text = { Text(CsvFormatter.actionLabel(action)) },
                                onClick = {
                                    showActionMenu = false
                                    viewModel.onActionFilterSelected(action)
                                },
                            )
                        }
                    }
                }

                // Date range filter
                Box {
                    FilterChip(
                        selected = uiState.filter.datePreset != AuditDateRangePreset.ALL,
                        onClick = { showDateMenu = true },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.CalendarMonth,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = {
                            Text(
                                text = dateFilterLabel(uiState.filter),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Filter by date range",
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    )
                    DropdownMenu(
                        expanded = showDateMenu,
                        onDismissRequest = { showDateMenu = false },
                    ) {
                        listOf(
                            AuditDateRangePreset.ALL,
                            AuditDateRangePreset.TODAY,
                            AuditDateRangePreset.LAST_7_DAYS,
                            AuditDateRangePreset.LAST_30_DAYS,
                        ).forEach { preset ->
                            DropdownMenuItem(
                                text = { Text(preset.label) },
                                onClick = {
                                    showDateMenu = false
                                    viewModel.onDatePresetSelected(preset)
                                },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Custom date range…") },
                            onClick = {
                                showDateMenu = false
                                showCustomDateRangePicker = true
                            },
                        )
                    }
                }
            }

            // Active Filter Chips + Clear All
            if (uiState.filter.hasActiveFilters) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    uiState.filter.clientName?.let { client ->
                        InputChip(
                            selected = true,
                            onClick = { viewModel.onClientFilterSelected(null) },
                            label = { Text("Client: $client", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove client filter",
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                    uiState.filter.action?.let { action ->
                        InputChip(
                            selected = true,
                            onClick = { viewModel.onActionFilterSelected(null) },
                            label = { Text(CsvFormatter.actionLabel(action)) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove action filter",
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                    if (uiState.filter.datePreset != AuditDateRangePreset.ALL) {
                        InputChip(
                            selected = true,
                            onClick = { viewModel.onDatePresetSelected(AuditDateRangePreset.ALL) },
                            label = { Text(dateFilterLabel(uiState.filter)) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove date filter",
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                    TextButton(
                        onClick = viewModel::onClearAllFilters,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Clear all")
                    }
                }
            }

            // Read-only notice strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Immutable log — includes records from deleted clients",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider()

            AuditLogPagedBody(
                pagedLogs = pagedLogs,
                hasActiveFilters = uiState.filter.hasActiveFilters,
                onClearFilters = viewModel::onClearAllFilters,
            )
        }
    }

    if (showCustomDateRangePicker) {
        val pickerState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = uiState.filter.customStartMillis,
            initialSelectedEndDateMillis = uiState.filter.customEndMillis,
        )
        DatePickerDialog(
            onDismissRequest = { showCustomDateRangePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.onCustomDateRangeSelected(
                            startUtcMillis = pickerState.selectedStartDateMillis,
                            endUtcMillis = pickerState.selectedEndDateMillis,
                        )
                        showCustomDateRangePicker = false
                    },
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDateRangePicker = false }) {
                    Text("Cancel")
                }
            },
        ) {
            DateRangePicker(
                state = pickerState,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AuditLogPagedBody(
    pagedLogs: LazyPagingItems<AuditLogEntity>,
    hasActiveFilters: Boolean,
    onClearFilters: () -> Unit,
) {
    val refreshState = pagedLogs.loadState.refresh

    when {
        refreshState is LoadState.Loading && pagedLogs.itemCount == 0 -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = "Loading audit trail…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        refreshState is LoadState.Error && pagedLogs.itemCount == 0 -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        modifier = Modifier.size(44.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = "Unable to load audit log",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = refreshState.error.message ?: "An unexpected database error occurred.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = { pagedLogs.retry() },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("Retry")
                    }
                }
            }
        }
        refreshState is LoadState.NotLoading && pagedLogs.itemCount == 0 -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (hasActiveFilters) Icons.Default.FilterList else Icons.Default.History,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (hasActiveFilters) {
                            "No audit entries match these filters"
                        } else {
                            "No audit activity recorded yet"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (hasActiveFilters) {
                            "Try broadening your client, action, or date range criteria."
                        } else {
                            "Creating clients, editing records, or updating lot counts will appear here automatically."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (hasActiveFilters) {
                        OutlinedButton(
                            onClick = onClearFilters,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Clear all filters")
                        }
                    }
                }
            }
        }
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(
                    count = pagedLogs.itemCount,
                    key = pagedLogs.itemKey { it.id },
                ) { index ->
                    val entry = pagedLogs[index]
                    if (entry != null) {
                        AuditLogRowCard(entry = entry)
                    }
                }

                when (val appendState = pagedLogs.loadState.append) {
                    is LoadState.Loading -> {
                        item(key = "append_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                    is LoadState.Error -> {
                        item(key = "append_error") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = appendState.error.message ?: "Failed to load more entries.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { pagedLogs.retry() }) {
                                    Text("Retry")
                                }
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun AuditLogRowCard(entry: AuditLogEntity) {
    val actionColors = auditActionColors(entry.action)
    val timestampText = remember(entry.timestamp) { Formatters.formatDateTime(entry.timestamp) }
    val actionTitle = CsvFormatter.actionLabel(entry.action)
    val summaryDescription = buildString {
        append(entry.clientName)
        append(", ")
        append(actionTitle)
        if (!entry.oldValue.isNullOrBlank() || !entry.newValue.isNullOrBlank()) {
            append(", from ")
            append(entry.oldValue ?: "none")
            append(" to ")
            append(entry.newValue ?: "none")
        }
        append(", at ")
        append(timestampText)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = summaryDescription
            },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.clientName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = timestampText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = actionColors.first,
                ) {
                    Text(
                        text = actionTitle,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = actionColors.second,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            if (!entry.oldValue.isNullOrBlank() || !entry.newValue.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = entry.oldValue ?: "—",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "changed to",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = entry.newValue ?: "Deleted",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
            }

            if (!entry.note.isNullOrBlank()) {
                Text(
                    text = "Note: ${entry.note}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun auditActionColors(action: AuditAction): Pair<Color, Color> = when (action) {
    AuditAction.CLIENT_CREATED -> Color(0xFFDCFCE7) to Color(0xFF166534)
    AuditAction.CLIENT_EDITED -> Color(0xFFFEF3C7) to Color(0xFF92400E)
    AuditAction.LOTS_SENT_CHANGED -> Color(0xFFDBEAFE) to Color(0xFF1E40AF)
    AuditAction.LOTS_PROCESSED_CHANGED -> Color(0xFFE0E7FF) to Color(0xFF3730A3)
    AuditAction.CLIENT_DELETED -> Color(0xFFFEE2E2) to Color(0xFF991B1B)
}

private fun dateFilterLabel(filter: AuditLogFilter): String = when (filter.datePreset) {
    AuditDateRangePreset.ALL -> "Date range"
    AuditDateRangePreset.CUSTOM -> {
        val start = filter.customStartMillis?.let { Formatters.formatUtcDate(it) }
        val end = filter.customEndMillis?.let { Formatters.formatUtcDate(it) }
        when {
            start != null && end != null && start != end -> "$start – $end"
            start != null -> start
            end != null -> end
            else -> "Custom range"
        }
    }
    else -> filter.datePreset.label
}
