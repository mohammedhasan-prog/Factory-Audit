package com.factoryaudit.ui.audit

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.local.entity.AuditAction
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.data.repository.AuditRepository
import com.factoryaudit.domain.model.AuditDateRangePreset
import com.factoryaudit.domain.model.AuditLogFilter
import com.factoryaudit.domain.model.ExportResult
import com.factoryaudit.domain.usecase.ExportAuditLogCsv
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AuditLogUiState(
    val filter: AuditLogFilter = AuditLogFilter(),
    val availableClients: List<String> = emptyList(),
    val isAdmin: Boolean = false,
    val isExporting: Boolean = false,
)

sealed interface AuditLogEvent {
    data class ShareCsv(val uri: Uri, val fileName: String) : AuditLogEvent
    data class ShowMessage(val message: String) : AuditLogEvent
}

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class AuditLogViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val auditRepository: AuditRepository,
    private val adminAuthRepository: AdminAuthRepository,
    private val exportAuditLogCsv: ExportAuditLogCsv,
) : ViewModel() {

    private val filterFlow = MutableStateFlow(readFilterFromSavedState(savedStateHandle))
    private val isExportingFlow = MutableStateFlow(false)

    private val _events = MutableSharedFlow<AuditLogEvent>()
    val events: SharedFlow<AuditLogEvent> = _events.asSharedFlow()

    val pagedLogs: Flow<PagingData<AuditLogEntity>> = filterFlow
        .flatMapLatest { filter ->
            auditRepository.observePagedLogs(filter = filter, pageSize = PAGE_SIZE)
        }
        .cachedIn(viewModelScope)

    val uiState: StateFlow<AuditLogUiState> = combine(
        filterFlow,
        auditRepository.observeAuditClientNames(),
        adminAuthRepository.isAdmin,
        isExportingFlow,
    ) { filter, clients, isAdmin, isExporting ->
        AuditLogUiState(
            filter = filter,
            availableClients = clients,
            isAdmin = isAdmin,
            isExporting = isExporting,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AuditLogUiState(
            filter = filterFlow.value,
            isAdmin = adminAuthRepository.isAdmin.value,
        ),
    )

    fun onClientFilterSelected(clientName: String?) {
        val cleaned = clientName?.trim()?.takeIf { it.isNotEmpty() }
        updateFilter { it.copy(clientName = cleaned) }
    }

    fun onActionFilterSelected(action: AuditAction?) {
        updateFilter { it.copy(action = action) }
    }

    fun onDatePresetSelected(preset: AuditDateRangePreset) {
        updateFilter {
            if (preset == AuditDateRangePreset.CUSTOM) {
                it.copy(datePreset = preset)
            } else {
                it.copy(
                    datePreset = preset,
                    customStartMillis = null,
                    customEndMillis = null,
                )
            }
        }
    }

    fun onCustomDateRangeSelected(startUtcMillis: Long?, endUtcMillis: Long?) {
        if (startUtcMillis == null && endUtcMillis == null) {
            onDatePresetSelected(AuditDateRangePreset.ALL)
            return
        }
        val normalizedStart = startUtcMillis ?: endUtcMillis
        val normalizedEnd = endUtcMillis ?: startUtcMillis
        updateFilter {
            it.copy(
                datePreset = AuditDateRangePreset.CUSTOM,
                customStartMillis = normalizedStart,
                customEndMillis = normalizedEnd,
            )
        }
    }

    fun onClearAllFilters() {
        updateFilter { AuditLogFilter() }
    }

    fun onExportCsv() {
        if (!adminAuthRepository.isAdmin.value) {
            viewModelScope.launch {
                _events.emit(AuditLogEvent.ShowMessage("Admin login is required to export CSV."))
            }
            return
        }
        if (isExportingFlow.value) return

        viewModelScope.launch {
            isExportingFlow.value = true
            try {
                when (val result = exportAuditLogCsv(filterFlow.value)) {
                    is ExportResult.Success -> {
                        _events.emit(AuditLogEvent.ShareCsv(result.uri, result.fileName))
                    }
                    is ExportResult.Unauthorized -> {
                        _events.emit(AuditLogEvent.ShowMessage(result.message))
                    }
                    is ExportResult.Empty -> {
                        _events.emit(AuditLogEvent.ShowMessage(result.message))
                    }
                    is ExportResult.Failure -> {
                        _events.emit(AuditLogEvent.ShowMessage(result.message))
                    }
                }
            } finally {
                isExportingFlow.value = false
            }
        }
    }

    private fun updateFilter(transform: (AuditLogFilter) -> AuditLogFilter) {
        val next = transform(filterFlow.value)
        filterFlow.value = next
        writeFilterToSavedState(savedStateHandle, next)
    }

    companion object {
        private const val PAGE_SIZE = 30
        private const val KEY_CLIENT = "audit_filter_client"
        private const val KEY_ACTION = "audit_filter_action"
        private const val KEY_DATE_PRESET = "audit_filter_date_preset"
        private const val KEY_CUSTOM_START = "audit_filter_custom_start"
        private const val KEY_CUSTOM_END = "audit_filter_custom_end"

        private fun readFilterFromSavedState(handle: SavedStateHandle): AuditLogFilter {
            val client = handle.get<String>(KEY_CLIENT)?.takeIf { it.isNotBlank() }
            val action = handle.get<String>(KEY_ACTION)?.let { runCatching { AuditAction.valueOf(it) }.getOrNull() }
            val preset = handle.get<String>(KEY_DATE_PRESET)
                ?.let { runCatching { AuditDateRangePreset.valueOf(it) }.getOrNull() }
                ?: AuditDateRangePreset.ALL
            val customStart = handle.get<Long>(KEY_CUSTOM_START)
            val customEnd = handle.get<Long>(KEY_CUSTOM_END)
            return AuditLogFilter(
                clientName = client,
                action = action,
                datePreset = preset,
                customStartMillis = customStart,
                customEndMillis = customEnd,
            )
        }

        private fun writeFilterToSavedState(handle: SavedStateHandle, filter: AuditLogFilter) {
            handle[KEY_CLIENT] = filter.clientName
            handle[KEY_ACTION] = filter.action?.name
            handle[KEY_DATE_PRESET] = filter.datePreset.name
            handle[KEY_CUSTOM_START] = filter.customStartMillis
            handle[KEY_CUSTOM_END] = filter.customEndMillis
        }
    }
}
