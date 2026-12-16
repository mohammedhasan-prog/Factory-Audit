package com.factoryaudit.ui.clients

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Factory
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pending
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.factoryaudit.data.export.createCsvShareIntent
import com.factoryaudit.data.export.createPdfShareIntent
import com.factoryaudit.data.local.entity.ClientEntity
import com.factoryaudit.data.local.entity.ClientQualityLotEntity
import com.factoryaudit.domain.model.ClientSort
import com.factoryaudit.domain.model.ClientStatus
import com.factoryaudit.domain.model.ClientSummary
import com.factoryaudit.domain.model.derivedStatus
import com.factoryaudit.domain.model.pendingLots
import com.factoryaudit.domain.model.progressFraction
import com.factoryaudit.ui.common.Formatters
import com.factoryaudit.ui.theme.LightOnWarningContainer
import com.factoryaudit.ui.theme.LightWarningContainer
import com.factoryaudit.ui.theme.StatusCompleted
import com.factoryaudit.ui.theme.StatusInProgress
import com.factoryaudit.ui.theme.StatusNotStarted

internal fun formatDisplayDate(epochMillis: Long): String =
    Formatters.formatDate(epochMillis)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientListScreen(
    onNavigateToAdminLogin: () -> Unit,
    onNavigateToAuditLog: () -> Unit,
    onNavigateToDetail: (String) -> Unit,
    onNavigateToAddClient: () -> Unit,
    onNavigateToChangePin: () -> Unit = {},
    viewModel: ClientListViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    var sortMenuExpanded by remember { mutableStateOf(false) }
    var adminMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ClientListEvent.ShareCsv -> {
                    val chooser = createCsvShareIntent(
                        uri = event.uri,
                        subject = "Factory Audit Clients (${event.fileName})",
                        chooserTitle = "Share Clients CSV",
                    )
                    runCatching { context.startActivity(chooser) }
                        .onFailure {
                            snackbarHostState.showSnackbar("No app available to share CSV file.")
                        }
                }
                is ClientListEvent.SharePdf -> {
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
                is ClientListEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(event.message)
                }
            }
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
                        Icon(Icons.Default.Factory, contentDescription = null)
                        Text(
                            text = "Factory Audit",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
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
                actions = {
                    IconButton(
                        onClick = onNavigateToAuditLog,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(Icons.Default.History, contentDescription = "Open Audit Log")
                    }
                    if (state.isAdmin) {
                        Box {
                            IconButton(
                                onClick = { adminMenuExpanded = true },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "Admin menu",
                                )
                            }
                            DropdownMenu(
                                expanded = adminMenuExpanded,
                                onDismissRequest = { adminMenuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Export Clients CSV") },
                                    leadingIcon = {
                                        Icon(Icons.Default.Download, contentDescription = null)
                                    },
                                    enabled = !state.isExporting,
                                    onClick = {
                                        adminMenuExpanded = false
                                        viewModel.onExportClientsCsv()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Change PIN") },
                                    leadingIcon = {
                                        Icon(Icons.Default.Key, contentDescription = null)
                                    },
                                    onClick = {
                                        adminMenuExpanded = false
                                        onNavigateToChangePin()
                                    },
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Logout") },
                                    leadingIcon = {
                                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                                    },
                                    onClick = {
                                        adminMenuExpanded = false
                                        viewModel.onRequestLogout()
                                    },
                                )
                            }
                        }
                    } else {
                        TextButton(
                            onClick = onNavigateToAdminLogin,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                            )
                            Text(
                                text = "Admin Login",
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            if (state.isAdmin) {
                ExtendedFloatingActionButton(
                    onClick = onNavigateToAddClient,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("Add client") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 16.dp,
                bottom = if (state.isAdmin) 88.dp else 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.errorMessage != null) {
                item(key = "error_banner") {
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
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            item(key = "summary_row") {
                SummaryDashboardRow(summary = state.summary)
            }

            item(key = "search_sort_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = viewModel::onSearchQueryChanged,
                        placeholder = { Text("Search firm, contact, or LR...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    )

                    Box {
                        OutlinedButton(
                            onClick = { sortMenuExpanded = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 52.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = "Sort clients",
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = state.sort.shortLabel(),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }

                        DropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false },
                        ) {
                            ClientSort.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.menuLabel()) },
                                    trailingIcon = if (option == state.sort) {
                                        { Icon(Icons.Default.Check, contentDescription = "Selected") }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        viewModel.onSortSelected(option)
                                        sortMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                }
            }

            when {
                state.isLoading -> {
                    item(key = "loading_state") {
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
                                    text = "Loading clients…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                state.isEmptyDatabase -> {
                    item(key = "empty_state") {
                        EmptyClientsCard(
                            isAdmin = state.isAdmin,
                            onAddClient = onNavigateToAddClient,
                        )
                    }
                }

                state.isNoSearchResults -> {
                    item(key = "no_results_state") {
                        NoResultsCard(
                            query = state.searchQuery,
                            onClearSearch = viewModel::onClearSearch,
                        )
                    }
                }

                else -> {
                    items(
                        items = state.clients,
                        key = { it.id },
                    ) { client ->
                        ClientListCard(
                            client = client,
                            qualityLots = state.qualitiesByClientId[client.id].orEmpty(),
                            isAdmin = state.isAdmin,
                            isExporting = state.isExporting,
                            onExportPdf = { viewModel.onExportClientPdf(client) },
                            onClick = { onNavigateToDetail(client.id) },
                        )
                    }
                }
            }
        }
    }

    if (state.showLogoutConfirmation) {
        AlertDialog(
            onDismissRequest = viewModel::onDismissLogout,
            icon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Logout,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = { Text("Log out of Admin mode?") },
            text = {
                Text(
                    "You will return to read-only viewer mode. You can log back in anytime with your admin PIN.",
                )
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::onDismissLogout,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Cancel")
                }
            },
            confirmButton = {
                Button(
                    onClick = viewModel::onConfirmLogout,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Logout")
                }
            },
        )
    }
}

@Composable
private fun SummaryDashboardRow(summary: ClientSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SummaryKpiCard(
                label = "Total Parties",
                value = Formatters.formatInt(summary.totalClients),
                valueColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            SummaryKpiCard(
                label = "Inward Than",
                value = Formatters.formatInt(summary.totalLotsSent),
                valueColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SummaryKpiCard(
                label = "Outward Than",
                value = Formatters.formatInt(summary.totalLotsProcessed),
                valueColor = StatusCompleted,
                modifier = Modifier.weight(1f),
            )
            SummaryKpiCard(
                label = "Balance Than",
                value = Formatters.formatInt(summary.totalLotsPending),
                valueColor = StatusInProgress,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SummaryKpiCard(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "$label: $value"
        },
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ClientListCard(
    client: ClientEntity,
    qualityLots: List<ClientQualityLotEntity>,
    isAdmin: Boolean,
    isExporting: Boolean,
    onExportPdf: () -> Unit,
    onClick: () -> Unit,
) {
    val status = client.derivedStatus
    val progressColor = when (status) {
        ClientStatus.COMPLETED -> StatusCompleted
        ClientStatus.IN_PROGRESS -> StatusInProgress
        ClientStatus.NOT_STARTED -> StatusNotStarted
    }
    val balanceLabel = if (client.lotsSent > 0 && client.pendingLots == 0) {
        "NIL"
    } else {
        Formatters.formatInt(client.pendingLots)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = client.firmName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = buildString {
                        append(client.personName)
                        append(" · ")
                        append(formatDisplayDate(client.createdAt))
                        if (client.lrNumber.isNotBlank()) {
                            append(" · LR ")
                            append(client.lrNumber)
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                ClientStatusChip(status = status)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Inward ${Formatters.formatInt(client.lotsSent)} · Outward ${Formatters.formatInt(client.lotsProcessed)} · Bal $balanceLabel",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                if (isAdmin) {
                    IconButton(
                        onClick = onExportPdf,
                        enabled = !isExporting,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PictureAsPdf,
                            contentDescription = "Download confirmation PDF for ${client.firmName}",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (qualityLots.isNotEmpty()) {
                val breakdownText = qualityLots.joinToString(" · ") { q ->
                    val bal = if (q.lotsSent > 0 && q.pendingLots == 0) "NIL" else "${Formatters.formatInt(q.pendingLots)} Than"
                    "${q.qualityName}: ${Formatters.formatInt(q.lotsProcessed)}/${Formatters.formatInt(q.lotsSent)} ($bal)"
                }
                Text(
                    text = breakdownText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            LinearProgressIndicator(
                progress = { client.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = progressColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}

@Composable
fun ClientStatusChip(status: ClientStatus) {
    val (label, color, icon) = when (status) {
        ClientStatus.COMPLETED -> Triple("Completed", StatusCompleted, Icons.Default.CheckCircle)
        ClientStatus.IN_PROGRESS -> Triple("In progress", StatusInProgress, Icons.Default.Pending)
        ClientStatus.NOT_STARTED -> Triple("Not started", StatusNotStarted, Icons.Default.Schedule)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun EmptyClientsCard(
    isAdmin: Boolean,
    onAddClient: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Inventory2,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp),
            )
            Text("No clients yet", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "Add your first factory client to start tracking lots sent and processed.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (isAdmin) {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onAddClient,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text("Add client", modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun NoResultsCard(
    query: String,
    onClearSearch: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.SearchOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(40.dp),
            )
            Text("No matching clients", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "No firms or contacts matched \"${query.trim()}\". Try another name or clear your search.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            OutlinedButton(
                onClick = onClearSearch,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("Clear search")
            }
        }
    }
}

private fun ClientSort.shortLabel(): String = when (this) {
    ClientSort.NAME_ASC -> "Name"
    ClientSort.NEWEST_FIRST -> "Newest"
    ClientSort.MOST_PENDING_FIRST -> "Pending"
}

private fun ClientSort.menuLabel(): String = when (this) {
    ClientSort.NAME_ASC -> "Name (A–Z)"
    ClientSort.NEWEST_FIRST -> "Newest first"
    ClientSort.MOST_PENDING_FIRST -> "Most pending first"
}
