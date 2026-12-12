package com.factoryaudit.ui.clients

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.local.entity.ClientEntity
import com.factoryaudit.data.local.entity.ClientQualityLotEntity
import com.factoryaudit.data.repository.ClientRepository
import com.factoryaudit.domain.model.ClientSort
import com.factoryaudit.domain.model.ClientSummary
import com.factoryaudit.domain.model.ExportResult
import com.factoryaudit.domain.usecase.ExportClientConfirmationPdf
import com.factoryaudit.domain.usecase.ExportClientsCsv
import com.factoryaudit.domain.usecase.ObserveClientSummary
import com.factoryaudit.domain.usecase.ObserveClients
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ClientListUiState(
    val clients: List<ClientEntity> = emptyList(),
    val qualitiesByClientId: Map<String, List<ClientQualityLotEntity>> = emptyMap(),
    val summary: ClientSummary = ClientSummary(),
    val searchQuery: String = "",
    val sort: ClientSort = ClientSort.NAME_ASC,
    val isAdmin: Boolean = false,
    val isLoading: Boolean = true,
    val isExporting: Boolean = false,
    val showLogoutConfirmation: Boolean = false,
    val errorMessage: String? = null,
) {
    val isEmptyDatabase: Boolean get() = !isLoading && errorMessage == null && summary.totalClients == 0
    val isNoSearchResults: Boolean
        get() = !isLoading && errorMessage == null && summary.totalClients > 0 && clients.isEmpty() && searchQuery.isNotBlank()
}

sealed interface ClientListEvent {
    data class ShareCsv(val uri: Uri, val fileName: String) : ClientListEvent
    data class SharePdf(val uri: Uri, val fileName: String, val firmName: String) : ClientListEvent
    data class ShowMessage(val message: String) : ClientListEvent
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class ClientListViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val observeClients: ObserveClients,
    observeClientSummary: ObserveClientSummary,
    clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
    private val exportClientsCsv: ExportClientsCsv,
    private val exportClientConfirmationPdf: ExportClientConfirmationPdf,
) : ViewModel() {

    private val _searchQuery = MutableStateFlow(savedStateHandle.get<String>(KEY_SEARCH_QUERY).orEmpty())
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _sort = MutableStateFlow(
        savedStateHandle.get<String>(KEY_SORT)
            ?.let { runCatching { ClientSort.valueOf(it) }.getOrNull() }
            ?: ClientSort.NAME_ASC,
    )
    val sort: StateFlow<ClientSort> = _sort.asStateFlow()

    private val _showLogoutConfirmation = MutableStateFlow(false)
    private val _isExporting = MutableStateFlow(false)
    private val _errorMessage = MutableStateFlow<String?>(null)

    private val _events = MutableSharedFlow<ClientListEvent>()
    val events: SharedFlow<ClientListEvent> = _events.asSharedFlow()

    private val filteredClientsFlow = combine(
        _searchQuery.debounce(250L).distinctUntilChanged(),
        _sort,
    ) { query, sortOrder -> query to sortOrder }
        .flatMapLatest { (query, sortOrder) ->
            observeClients(query = query, sort = sortOrder)
                .catch { throwable ->
                    _errorMessage.value = throwable.message ?: "Unable to load client list."
                    emit(emptyList())
                }
        }

    private val summaryFlow = observeClientSummary()
        .catch { throwable ->
            _errorMessage.value = throwable.message ?: "Unable to load dashboard summary."
            emit(ClientSummary())
        }

    private val qualitiesFlow = clientRepository.observeAllQualityLots()
        .catch { emit(emptyList()) }

    private val baseDataFlow = combine(
        filteredClientsFlow,
        summaryFlow,
        _searchQuery,
        _sort,
        adminAuthRepository.isAdmin,
    ) { clients, summary, query, sortOrder, isAdmin ->
        ClientListUiState(
            clients = clients,
            summary = summary,
            searchQuery = query,
            sort = sortOrder,
            isAdmin = isAdmin,
            isLoading = false,
        )
    }

    val uiState: StateFlow<ClientListUiState> = combine(
        baseDataFlow,
        qualitiesFlow,
        _showLogoutConfirmation,
        _isExporting,
        _errorMessage,
    ) { base, qualities, showLogout, isExporting, errorMessage ->
        base.copy(
            qualitiesByClientId = qualities.groupBy { it.clientId },
            showLogoutConfirmation = showLogout,
            isExporting = isExporting,
            errorMessage = errorMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ClientListUiState(
            searchQuery = _searchQuery.value,
            sort = _sort.value,
            isAdmin = adminAuthRepository.isAdmin.value,
        ),
    )

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
        savedStateHandle[KEY_SEARCH_QUERY] = query
    }

    fun onClearSearch() {
        _searchQuery.value = ""
        savedStateHandle[KEY_SEARCH_QUERY] = ""
    }

    fun onSortSelected(sort: ClientSort) {
        _sort.value = sort
        savedStateHandle[KEY_SORT] = sort.name
    }

    fun onRequestLogout() {
        if (!adminAuthRepository.isAdmin.value) return
        _showLogoutConfirmation.value = true
    }

    fun onDismissLogout() {
        _showLogoutConfirmation.value = false
    }

    fun onConfirmLogout() {
        _showLogoutConfirmation.value = false
        adminAuthRepository.logout()
    }

    fun logout() {
        _showLogoutConfirmation.value = false
        adminAuthRepository.logout()
    }

    fun onExportClientsCsv() {
        if (!adminAuthRepository.isAdmin.value) {
            viewModelScope.launch {
                _events.emit(ClientListEvent.ShowMessage("Admin login is required to export CSV."))
            }
            return
        }
        if (_isExporting.value) return

        viewModelScope.launch {
            _isExporting.value = true
            try {
                when (val result = exportClientsCsv()) {
                    is ExportResult.Success -> {
                        _events.emit(ClientListEvent.ShareCsv(result.uri, result.fileName))
                    }
                    is ExportResult.Unauthorized -> {
                        _events.emit(ClientListEvent.ShowMessage(result.message))
                    }
                    is ExportResult.Empty -> {
                        _events.emit(ClientListEvent.ShowMessage(result.message))
                    }
                    is ExportResult.Failure -> {
                        _events.emit(ClientListEvent.ShowMessage(result.message))
                    }
                }
            } finally {
                _isExporting.value = false
            }
        }
    }

    fun onExportClientPdf(client: ClientEntity) {
        if (!adminAuthRepository.isAdmin.value) {
            viewModelScope.launch {
                _events.emit(
                    ClientListEvent.ShowMessage("Admin login is required to export client confirmation PDF."),
                )
            }
            return
        }
        if (_isExporting.value) return

        viewModelScope.launch {
            _isExporting.value = true
            try {
                when (val result = exportClientConfirmationPdf(client.id)) {
                    is ExportResult.Success -> {
                        _events.emit(
                            ClientListEvent.SharePdf(
                                uri = result.uri,
                                fileName = result.fileName,
                                firmName = client.firmName,
                            ),
                        )
                    }
                    is ExportResult.Unauthorized -> {
                        _events.emit(ClientListEvent.ShowMessage(result.message))
                    }
                    is ExportResult.Empty -> {
                        _events.emit(ClientListEvent.ShowMessage(result.message))
                    }
                    is ExportResult.Failure -> {
                        _events.emit(ClientListEvent.ShowMessage(result.message))
                    }
                }
            } finally {
                _isExporting.value = false
            }
        }
    }

    companion object {
        private const val KEY_SEARCH_QUERY = "client_list_search_query"
        private const val KEY_SORT = "client_list_sort"
    }
}
