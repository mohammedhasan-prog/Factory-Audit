package com.factoryaudit.ui.clients

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.data.local.entity.ClientEntity
import com.factoryaudit.data.local.entity.ClientQualityLotEntity
import com.factoryaudit.data.local.entity.LedgerEntryEntity
import com.factoryaudit.data.repository.ClientRepository
import com.factoryaudit.domain.model.ClientMutationResult
import com.factoryaudit.domain.model.ClientStatus
import com.factoryaudit.domain.model.ExportResult
import com.factoryaudit.domain.model.LotRules
import com.factoryaudit.domain.model.LotUpdateResult
import com.factoryaudit.domain.usecase.DeleteClient
import com.factoryaudit.domain.usecase.DeleteLedgerEntry
import com.factoryaudit.domain.usecase.ExportClientConfirmationPdf
import com.factoryaudit.domain.usecase.ObserveClientLedgerEntries
import com.factoryaudit.domain.usecase.ObserveClientQualityLots
import com.factoryaudit.domain.usecase.ObserveRecentClientLogs
import com.factoryaudit.domain.usecase.RecordInwardEntry
import com.factoryaudit.domain.usecase.RecordOutwardEntry
import com.factoryaudit.domain.usecase.UpdateInwardEntry
import com.factoryaudit.domain.usecase.UpdateOutwardEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class QualityLotDisplayItem(
    val entity: ClientQualityLotEntity,
    val displayedProcessed: Int,
    val displayedPending: Int,
    val displayedProgress: Float,
    val displayedStatus: ClientStatus,
)

data class InwardEntryDialogState(
    val editingEntryId: String? = null,
    val entryDate: Long,
    val lrNumber: String = "",
    val marka: String = "",
    val thanInput: String = "",
    val note: String = "",
    val showDeleteConfirm: Boolean = false,
    val error: String? = null,
    val isSaving: Boolean = false,
)

data class OutwardEntryDialogState(
    val editingEntryId: String? = null,
    val originalMarka: String = "",
    val originalThan: Int = 0,
    val entryDate: Long,
    val challanNumber: String = "",
    val marka: String = "",
    val thanInput: String = "",
    val note: String = "",
    val showDeleteConfirm: Boolean = false,
    val error: String? = null,
    val isSaving: Boolean = false,
)

data class ClientDetailUiState(
    val client: ClientEntity? = null,
    val qualityLots: List<QualityLotDisplayItem> = emptyList(),
    val ledgerEntries: List<LedgerEntryEntity> = emptyList(),
    val selectedMarkaFilter: String? = null,
    val displayedProcessed: Int = 0,
    val displayedPending: Int = 0,
    val displayedProgress: Float = 0f,
    val displayedStatus: ClientStatus = ClientStatus.NOT_STARTED,
    val recentLogs: List<AuditLogEntity> = emptyList(),
    val isAdmin: Boolean = false,
    val isLoading: Boolean = true,
    val showDeleteConfirmation: Boolean = false,
    val inwardDialog: InwardEntryDialogState? = null,
    val outwardDialog: OutwardEntryDialogState? = null,
    val isExportingPdf: Boolean = false,
    val errorMessage: String? = null,
    val deleted: Boolean = false,
)

sealed interface ClientDetailEvent {
    data class SharePdf(val uri: Uri, val fileName: String, val firmName: String) : ClientDetailEvent
    data class ShowMessage(val message: String) : ClientDetailEvent
}

private data class LocalInteractionState(
    val selectedMarkaFilter: String? = null,
    val showDeleteConfirmation: Boolean = false,
    val inwardDialog: InwardEntryDialogState? = null,
    val outwardDialog: OutwardEntryDialogState? = null,
    val isExportingPdf: Boolean = false,
    val errorMessage: String? = null,
    val deleted: Boolean = false,
)

@HiltViewModel
class ClientDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    clientRepository: ClientRepository,
    observeClientQualityLots: ObserveClientQualityLots,
    observeClientLedgerEntries: ObserveClientLedgerEntries,
    observeRecentClientLogs: ObserveRecentClientLogs,
    private val adminAuthRepository: AdminAuthRepository,
    private val deleteClient: DeleteClient,
    private val recordInwardEntry: RecordInwardEntry,
    private val updateInwardEntry: UpdateInwardEntry,
    private val recordOutwardEntry: RecordOutwardEntry,
    private val updateOutwardEntry: UpdateOutwardEntry,
    private val deleteLedgerEntry: DeleteLedgerEntry,
    private val exportClientConfirmationPdf: ExportClientConfirmationPdf,
    private val clock: () -> Long,
) : ViewModel() {

    private val clientId: String = checkNotNull(savedStateHandle["id"])

    private val _local = MutableStateFlow(LocalInteractionState())
    private val _events = MutableSharedFlow<ClientDetailEvent>()
    val events: SharedFlow<ClientDetailEvent> = _events.asSharedFlow()

    private var latestClient: ClientEntity? = null
    private var latestQualities: List<ClientQualityLotEntity> = emptyList()

    private val coreDataFlow = combine(
        clientRepository.observeClientById(clientId),
        observeClientQualityLots(clientId),
        observeClientLedgerEntries(clientId),
        ::Triple,
    )

    val uiState: StateFlow<ClientDetailUiState> = combine(
        coreDataFlow,
        observeRecentClientLogs(clientId, RECENT_LOGS_LIMIT),
        adminAuthRepository.isAdmin,
        _local,
    ) { core, recentLogs, isAdmin, local ->
        val (client, qualityLots, ledgerEntries) = core
        latestClient = client
        latestQualities = qualityLots

        val displayQualities = qualityLots.map { q ->
            val qProcessed = q.lotsProcessed.coerceIn(0, q.lotsSent)
            QualityLotDisplayItem(
                entity = q,
                displayedProcessed = qProcessed,
                displayedPending = LotRules.computePending(q.lotsSent, qProcessed),
                displayedProgress = LotRules.computeProgress(q.lotsSent, qProcessed),
                displayedStatus = LotRules.computeStatus(q.lotsSent, qProcessed),
            )
        }

        val lotsSent = client?.lotsSent ?: 0
        val displayedProcessed = when {
            displayQualities.isNotEmpty() -> displayQualities.sumOf { it.displayedProcessed }
            client != null -> client.lotsProcessed.coerceIn(0, client.lotsSent)
            else -> 0
        }
        val displayedPending = LotRules.computePending(lotsSent, displayedProcessed)
        val displayedProgress = LotRules.computeProgress(lotsSent, displayedProcessed)
        val displayedStatus = LotRules.computeStatus(lotsSent, displayedProcessed)

        ClientDetailUiState(
            client = client,
            qualityLots = displayQualities,
            ledgerEntries = ledgerEntries,
            selectedMarkaFilter = local.selectedMarkaFilter,
            displayedProcessed = displayedProcessed,
            displayedPending = displayedPending,
            displayedProgress = displayedProgress,
            displayedStatus = displayedStatus,
            recentLogs = recentLogs,
            isAdmin = isAdmin,
            isLoading = false,
            showDeleteConfirmation = local.showDeleteConfirmation,
            inwardDialog = local.inwardDialog,
            outwardDialog = local.outwardDialog,
            isExportingPdf = local.isExportingPdf,
            errorMessage = local.errorMessage,
            deleted = local.deleted,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ClientDetailUiState(isAdmin = adminAuthRepository.isAdmin.value),
    )

    // --- Party Register: Marka Filter + Inward (LR) & Outward (Challan) Add / Edit / Delete ---

    fun onSelectMarkaFilter(marka: String?) {
        _local.value = _local.value.copy(selectedMarkaFilter = marka)
    }

    fun onOpenInwardDialog(prefillMarka: String? = null) {
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(errorMessage = "Admin login is required to record inward entries.")
            return
        }
        val defaultMarka = prefillMarka
            ?: _local.value.selectedMarkaFilter
            ?: latestQualities.firstOrNull()?.qualityName.orEmpty()
        _local.value = _local.value.copy(
            inwardDialog = InwardEntryDialogState(
                entryDate = clock(),
                marka = defaultMarka,
            ),
            errorMessage = null,
        )
    }

    fun onOpenEditInwardDialog(entry: LedgerEntryEntity) {
        if (!adminAuthRepository.isAdmin.value) return
        _local.value = _local.value.copy(
            inwardDialog = InwardEntryDialogState(
                editingEntryId = entry.id,
                entryDate = entry.entryDate,
                lrNumber = entry.refNumber.trim(),
                marka = entry.marka,
                thanInput = entry.than.toString(),
                note = entry.note.orEmpty(),
            ),
            errorMessage = null,
        )
    }

    fun onInwardDateChanged(epochMillis: Long) {
        val current = _local.value.inwardDialog ?: return
        _local.value = _local.value.copy(inwardDialog = current.copy(entryDate = epochMillis))
    }

    fun onInwardLrChanged(value: String) {
        val current = _local.value.inwardDialog ?: return
        _local.value = _local.value.copy(inwardDialog = current.copy(lrNumber = value, error = null))
    }

    fun onInwardApplyOpeningStock() {
        val current = _local.value.inwardDialog ?: return
        _local.value = _local.value.copy(
            inwardDialog = current.copy(
                lrNumber = "Opening stock",
                error = null,
            ),
        )
    }

    fun onInwardMarkaChanged(value: String) {
        val current = _local.value.inwardDialog ?: return
        _local.value = _local.value.copy(inwardDialog = current.copy(marka = value, error = null))
    }

    fun onInwardThanChanged(value: String) {
        val current = _local.value.inwardDialog ?: return
        _local.value = _local.value.copy(inwardDialog = current.copy(thanInput = value, error = null))
    }

    fun onInwardNoteChanged(value: String) {
        val current = _local.value.inwardDialog ?: return
        _local.value = _local.value.copy(inwardDialog = current.copy(note = value))
    }

    fun onRequestDeleteInwardEntry() {
        val current = _local.value.inwardDialog ?: return
        if (current.editingEntryId == null || current.isSaving) return
        _local.value = _local.value.copy(inwardDialog = current.copy(showDeleteConfirm = true, error = null))
    }

    fun onDismissDeleteInwardEntry() {
        val current = _local.value.inwardDialog ?: return
        _local.value = _local.value.copy(inwardDialog = current.copy(showDeleteConfirm = false))
    }

    fun onConfirmDeleteInwardEntry() {
        val dialog = _local.value.inwardDialog ?: return
        val entryId = dialog.editingEntryId ?: return
        if (dialog.isSaving) return

        viewModelScope.launch {
            _local.value = _local.value.copy(
                inwardDialog = dialog.copy(isSaving = true, showDeleteConfirm = false, error = null),
            )
            when (val result = deleteLedgerEntry(clientId = clientId, entryId = entryId)) {
                is LotUpdateResult.Success -> {
                    _local.value = _local.value.copy(inwardDialog = null, errorMessage = null)
                    _events.emit(ClientDetailEvent.ShowMessage("Inward entry removed from register."))
                }
                is LotUpdateResult.RuleViolation -> {
                    _local.value = _local.value.copy(
                        inwardDialog = dialog.copy(isSaving = false, showDeleteConfirm = false, error = result.message),
                    )
                }
                is LotUpdateResult.Unauthorized -> {
                    _local.value = _local.value.copy(inwardDialog = null, errorMessage = result.message)
                }
                is LotUpdateResult.NotFound -> {
                    _local.value = _local.value.copy(inwardDialog = null, errorMessage = result.message)
                }
            }
        }
    }

    fun onDismissInwardDialog() {
        _local.value = _local.value.copy(inwardDialog = null)
    }

    fun onConfirmInwardEntry() {
        val dialog = _local.value.inwardDialog ?: return
        if (dialog.isSaving) return

        val cleanMarka = dialog.marka.trim()
        val parsedThan = dialog.thanInput.trim().toIntOrNull()
        val formattedLr = dialog.lrNumber.trim().ifEmpty { "Opening stock" }

        val error = when {
            cleanMarka.isEmpty() -> "Marka / Quality is required."
            parsedThan == null || parsedThan <= 0 -> "Enter Than count greater than 0."
            else -> null
        }
        if (error != null) {
            _local.value = _local.value.copy(inwardDialog = dialog.copy(error = error))
            return
        }

        val cleanNote = dialog.note.trim().takeIf { it.isNotEmpty() }
        val editingId = dialog.editingEntryId
        viewModelScope.launch {
            _local.value = _local.value.copy(inwardDialog = dialog.copy(isSaving = true, error = null))
            val result = if (editingId != null) {
                updateInwardEntry(
                    clientId = clientId,
                    entryId = editingId,
                    entryDate = dialog.entryDate,
                    lrNumber = formattedLr,
                    marka = cleanMarka,
                    than = parsedThan!!,
                    note = cleanNote,
                )
            } else {
                recordInwardEntry(
                    clientId = clientId,
                    entryDate = dialog.entryDate,
                    lrNumber = formattedLr,
                    marka = cleanMarka,
                    than = parsedThan!!,
                    note = cleanNote,
                )
            }
            when (result) {
                is LotUpdateResult.Success -> {
                    _local.value = _local.value.copy(inwardDialog = null, errorMessage = null)
                    val msg = if (editingId != null) {
                        "Updated inward entry ($cleanMarka · $parsedThan Than)."
                    } else {
                        "Added +$parsedThan Than ($cleanMarka) inward."
                    }
                    _events.emit(ClientDetailEvent.ShowMessage(msg))
                }
                is LotUpdateResult.RuleViolation -> {
                    _local.value = _local.value.copy(inwardDialog = dialog.copy(isSaving = false, error = result.message))
                }
                is LotUpdateResult.Unauthorized -> {
                    _local.value = _local.value.copy(inwardDialog = null, errorMessage = result.message)
                }
                is LotUpdateResult.NotFound -> {
                    _local.value = _local.value.copy(inwardDialog = null, errorMessage = result.message)
                }
            }
        }
    }

    fun onOpenOutwardDialog(prefillMarka: String? = null) {
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(errorMessage = "Admin login is required to record outward challans.")
            return
        }
        val defaultMarka = prefillMarka
            ?: _local.value.selectedMarkaFilter
            ?: latestQualities.firstOrNull { (it.lotsSent - it.lotsProcessed) > 0 }?.qualityName
            ?: latestQualities.firstOrNull()?.qualityName.orEmpty()
        _local.value = _local.value.copy(
            outwardDialog = OutwardEntryDialogState(
                entryDate = clock(),
                marka = defaultMarka,
            ),
            errorMessage = null,
        )
    }

    fun onOpenEditOutwardDialog(entry: LedgerEntryEntity) {
        if (!adminAuthRepository.isAdmin.value) return
        _local.value = _local.value.copy(
            outwardDialog = OutwardEntryDialogState(
                editingEntryId = entry.id,
                originalMarka = entry.marka,
                originalThan = entry.than,
                entryDate = entry.entryDate,
                challanNumber = entry.refNumber,
                marka = entry.marka,
                thanInput = entry.than.toString(),
                note = entry.note.orEmpty(),
            ),
            errorMessage = null,
        )
    }

    fun onOutwardDateChanged(epochMillis: Long) {
        val current = _local.value.outwardDialog ?: return
        _local.value = _local.value.copy(outwardDialog = current.copy(entryDate = epochMillis))
    }

    fun onOutwardChallanChanged(value: String) {
        val current = _local.value.outwardDialog ?: return
        _local.value = _local.value.copy(outwardDialog = current.copy(challanNumber = value, error = null))
    }

    fun onOutwardMarkaChanged(value: String) {
        val current = _local.value.outwardDialog ?: return
        _local.value = _local.value.copy(outwardDialog = current.copy(marka = value, error = null))
    }

    fun onOutwardThanChanged(value: String) {
        val current = _local.value.outwardDialog ?: return
        _local.value = _local.value.copy(outwardDialog = current.copy(thanInput = value, error = null))
    }

    fun onOutwardNoteChanged(value: String) {
        val current = _local.value.outwardDialog ?: return
        _local.value = _local.value.copy(outwardDialog = current.copy(note = value))
    }

    fun onRequestDeleteOutwardEntry() {
        val current = _local.value.outwardDialog ?: return
        if (current.editingEntryId == null || current.isSaving) return
        _local.value = _local.value.copy(outwardDialog = current.copy(showDeleteConfirm = true, error = null))
    }

    fun onDismissDeleteOutwardEntry() {
        val current = _local.value.outwardDialog ?: return
        _local.value = _local.value.copy(outwardDialog = current.copy(showDeleteConfirm = false))
    }

    fun onConfirmDeleteOutwardEntry() {
        val dialog = _local.value.outwardDialog ?: return
        val entryId = dialog.editingEntryId ?: return
        if (dialog.isSaving) return

        viewModelScope.launch {
            _local.value = _local.value.copy(
                outwardDialog = dialog.copy(isSaving = true, showDeleteConfirm = false, error = null),
            )
            when (val result = deleteLedgerEntry(clientId = clientId, entryId = entryId)) {
                is LotUpdateResult.Success -> {
                    _local.value = _local.value.copy(outwardDialog = null, errorMessage = null)
                    _events.emit(ClientDetailEvent.ShowMessage("Outward challan removed from register."))
                }
                is LotUpdateResult.RuleViolation -> {
                    _local.value = _local.value.copy(
                        outwardDialog = dialog.copy(isSaving = false, showDeleteConfirm = false, error = result.message),
                    )
                }
                is LotUpdateResult.Unauthorized -> {
                    _local.value = _local.value.copy(outwardDialog = null, errorMessage = result.message)
                }
                is LotUpdateResult.NotFound -> {
                    _local.value = _local.value.copy(outwardDialog = null, errorMessage = result.message)
                }
            }
        }
    }

    fun onDismissOutwardDialog() {
        _local.value = _local.value.copy(outwardDialog = null)
    }

    fun onConfirmOutwardEntry() {
        val dialog = _local.value.outwardDialog ?: return
        if (dialog.isSaving) return

        val cleanChallan = dialog.challanNumber.trim()
        val cleanMarka = dialog.marka.trim()
        val parsedThan = dialog.thanInput.trim().toIntOrNull()
        val matchingQuality = latestQualities.firstOrNull {
            it.qualityName.equals(cleanMarka, ignoreCase = true)
        }
        val baseBalance = matchingQuality?.let { (it.lotsSent - it.lotsProcessed).coerceAtLeast(0) } ?: 0
        val sameMarkaEditOffset = if (
            dialog.editingEntryId != null &&
            matchingQuality != null &&
            matchingQuality.qualityName.equals(dialog.originalMarka, ignoreCase = true)
        ) {
            dialog.originalThan
        } else {
            0
        }
        val availableBalance = baseBalance + sameMarkaEditOffset

        val error = when {
            cleanChallan.isEmpty() -> "Challan No. (CH. NO.) is required."
            cleanMarka.isEmpty() -> "Select a Marka / Quality."
            matchingQuality == null -> "No inward stock found for Marka \"$cleanMarka\"."
            parsedThan == null || parsedThan <= 0 -> "Enter Than dispatched greater than 0."
            parsedThan > availableBalance -> "Cannot dispatch $parsedThan Than; only $availableBalance Than available for $cleanMarka."
            else -> null
        }
        if (error != null) {
            _local.value = _local.value.copy(outwardDialog = dialog.copy(error = error))
            return
        }

        val cleanNote = dialog.note.trim().takeIf { it.isNotEmpty() }
        val editingId = dialog.editingEntryId
        viewModelScope.launch {
            _local.value = _local.value.copy(outwardDialog = dialog.copy(isSaving = true, error = null))
            val result = if (editingId != null) {
                updateOutwardEntry(
                    clientId = clientId,
                    entryId = editingId,
                    entryDate = dialog.entryDate,
                    challanNumber = cleanChallan,
                    marka = matchingQuality!!.qualityName,
                    than = parsedThan!!,
                    note = cleanNote,
                )
            } else {
                recordOutwardEntry(
                    clientId = clientId,
                    entryDate = dialog.entryDate,
                    challanNumber = cleanChallan,
                    marka = matchingQuality!!.qualityName,
                    than = parsedThan!!,
                    note = cleanNote,
                )
            }
            when (result) {
                is LotUpdateResult.Success -> {
                    _local.value = _local.value.copy(outwardDialog = null, errorMessage = null)
                    val msg = if (editingId != null) {
                        "Updated outward CH #$cleanChallan (${matchingQuality.qualityName} · $parsedThan Than)."
                    } else {
                        "Dispatched $parsedThan Than (${matchingQuality.qualityName}, CH #$cleanChallan)."
                    }
                    _events.emit(ClientDetailEvent.ShowMessage(msg))
                }
                is LotUpdateResult.RuleViolation -> {
                    _local.value = _local.value.copy(outwardDialog = dialog.copy(isSaving = false, error = result.message))
                }
                is LotUpdateResult.Unauthorized -> {
                    _local.value = _local.value.copy(outwardDialog = null, errorMessage = result.message)
                }
                is LotUpdateResult.NotFound -> {
                    _local.value = _local.value.copy(outwardDialog = null, errorMessage = result.message)
                }
            }
        }
    }

    // --- Export Client Confirmation PDF (Admin only) ---

    fun onExportConfirmationPdf() {
        if (!adminAuthRepository.isAdmin.value) {
            viewModelScope.launch {
                _events.emit(
                    ClientDetailEvent.ShowMessage("Admin login is required to export client confirmation PDF."),
                )
            }
            return
        }
        if (_local.value.isExportingPdf) return
        val firmName = latestClient?.firmName ?: "Client"

        viewModelScope.launch {
            _local.value = _local.value.copy(isExportingPdf = true, errorMessage = null)
            try {
                when (val result = exportClientConfirmationPdf(clientId)) {
                    is ExportResult.Success -> {
                        _events.emit(
                            ClientDetailEvent.SharePdf(
                                uri = result.uri,
                                fileName = result.fileName,
                                firmName = latestClient?.firmName ?: firmName,
                            ),
                        )
                    }
                    is ExportResult.Unauthorized -> _events.emit(ClientDetailEvent.ShowMessage(result.message))
                    is ExportResult.Empty -> _events.emit(ClientDetailEvent.ShowMessage(result.message))
                    is ExportResult.Failure -> _events.emit(ClientDetailEvent.ShowMessage(result.message))
                }
            } finally {
                _local.value = _local.value.copy(isExportingPdf = false)
            }
        }
    }

    // --- Delete flow ---

    fun onRequestDelete() {
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(errorMessage = "Admin login is required to delete clients.")
            return
        }
        _local.value = _local.value.copy(errorMessage = null, showDeleteConfirmation = true)
    }

    fun onDismissDelete() {
        _local.value = _local.value.copy(showDeleteConfirmation = false)
    }

    fun onConfirmDelete() {
        _local.value = _local.value.copy(showDeleteConfirmation = false)
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(errorMessage = "Admin login is required to delete clients.")
            return
        }

        viewModelScope.launch {
            when (val result = deleteClient(clientId)) {
                is ClientMutationResult.Success -> _local.value = _local.value.copy(deleted = true)
                is ClientMutationResult.Unauthorized -> _local.value = _local.value.copy(errorMessage = result.message)
                is ClientMutationResult.NotFound -> _local.value = _local.value.copy(errorMessage = result.message)
                is ClientMutationResult.ValidationFailed -> _local.value = _local.value.copy(errorMessage = "Unable to delete client.")
            }
        }
    }

    companion object {
        const val RECENT_LOGS_LIMIT = 10
    }
}
