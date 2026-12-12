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
import com.factoryaudit.domain.usecase.AddQualityLot
import com.factoryaudit.domain.usecase.AdjustLotsProcessed
import com.factoryaudit.domain.usecase.AdjustQualityLotsProcessed
import com.factoryaudit.domain.usecase.DeleteClient
import com.factoryaudit.domain.usecase.ExportClientConfirmationPdf
import com.factoryaudit.domain.usecase.ObserveClientLedgerEntries
import com.factoryaudit.domain.usecase.ObserveClientQualityLots
import com.factoryaudit.domain.usecase.ObserveRecentClientLogs
import com.factoryaudit.domain.usecase.RecordInwardEntry
import com.factoryaudit.domain.usecase.RecordOutwardEntry
import com.factoryaudit.domain.usecase.SetLotsProcessed
import com.factoryaudit.domain.usecase.SetLotsSent
import com.factoryaudit.domain.usecase.SetQualityLotsProcessed
import com.factoryaudit.domain.usecase.SetQualityLotsSent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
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

enum class LotEditTarget {
    PROCESSED,
    SENT,
}

data class QualityLotDisplayItem(
    val entity: ClientQualityLotEntity,
    val displayedProcessed: Int,
    val displayedPending: Int,
    val displayedProgress: Float,
    val displayedStatus: ClientStatus,
)

data class UpdateLotsSheetState(
    val qualityLotId: String? = null,
    val qualityName: String? = null,
    val baseLotsSent: Int = 0,
    val baseLotsProcessed: Int = 0,
    val target: LotEditTarget = LotEditTarget.PROCESSED,
    val inputText: String = "",
    val note: String = "",
    val validationError: String? = null,
    val previewPending: Int = 0,
    val previewStatus: ClientStatus = ClientStatus.NOT_STARTED,
    val canConfirm: Boolean = false,
)

data class AddQualityDialogState(
    val qualityName: String = "",
    val lotsSentInput: String = "",
    val note: String = "",
    val error: String? = null,
    val isSaving: Boolean = false,
)

data class InwardEntryDialogState(
    val entryDate: Long,
    val lrNumber: String = "",
    val balesInput: String = "",
    val thanPerBaleInput: String = "",
    val marka: String = "",
    val thanInput: String = "",
    val note: String = "",
    val error: String? = null,
    val isSaving: Boolean = false,
)

data class OutwardEntryDialogState(
    val entryDate: Long,
    val challanNumber: String = "",
    val marka: String = "",
    val thanInput: String = "",
    val note: String = "",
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
    val hasPendingDebouncedDelta: Boolean = false,
    val recentLogs: List<AuditLogEntity> = emptyList(),
    val isAdmin: Boolean = false,
    val isLoading: Boolean = true,
    val showDeleteConfirmation: Boolean = false,
    val updateLotsSheet: UpdateLotsSheetState? = null,
    val addQualityDialog: AddQualityDialogState? = null,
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
    val pendingDelta: Int = 0,
    val pendingQualityDeltas: Map<String, Int> = emptyMap(),
    val selectedMarkaFilter: String? = null,
    val showDeleteConfirmation: Boolean = false,
    val updateLotsSheet: UpdateLotsSheetState? = null,
    val addQualityDialog: AddQualityDialogState? = null,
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
    private val setLotsProcessed: SetLotsProcessed,
    private val adjustLotsProcessed: AdjustLotsProcessed,
    private val setLotsSent: SetLotsSent,
    private val setQualityLotsProcessed: SetQualityLotsProcessed,
    private val adjustQualityLotsProcessed: AdjustQualityLotsProcessed,
    private val setQualityLotsSent: SetQualityLotsSent,
    private val addQualityLot: AddQualityLot,
    private val recordInwardEntry: RecordInwardEntry,
    private val recordOutwardEntry: RecordOutwardEntry,
    private val exportClientConfirmationPdf: ExportClientConfirmationPdf,
    private val clock: () -> Long,
) : ViewModel() {

    private val clientId: String = checkNotNull(savedStateHandle["id"])

    private val _local = MutableStateFlow(LocalInteractionState())
    private val _events = MutableSharedFlow<ClientDetailEvent>()
    val events: SharedFlow<ClientDetailEvent> = _events.asSharedFlow()

    private var latestClient: ClientEntity? = null
    private var latestQualities: List<ClientQualityLotEntity> = emptyList()
    private var debounceFlushJob: Job? = null
    private val qualityDebounceJobs = mutableMapOf<String, Job>()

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
            val qDelta = local.pendingQualityDeltas[q.id] ?: 0
            val qProcessed = (q.lotsProcessed + qDelta).coerceIn(0, q.lotsSent)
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
            client != null -> (client.lotsProcessed + local.pendingDelta).coerceIn(0, client.lotsSent)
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
            hasPendingDebouncedDelta = local.pendingDelta != 0 || local.pendingQualityDeltas.values.any { it != 0 },
            recentLogs = recentLogs,
            isAdmin = isAdmin,
            isLoading = false,
            showDeleteConfirmation = local.showDeleteConfirmation,
            updateLotsSheet = local.updateLotsSheet,
            addQualityDialog = local.addQualityDialog,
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

    // --- Party Register: Marka Filter + Inward (LR) & Outward (Challan) Dialogs ---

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
        _local.value = _local.value.copy(inwardDialog = current.copy(lrNumber = "Opening stock", error = null))
    }

    fun onInwardBalesChanged(value: String) {
        val current = _local.value.inwardDialog ?: return
        val bales = value.trim().toIntOrNull()
        val perBale = current.thanPerBaleInput.trim().toIntOrNull()
        val computedThan = if (bales != null && bales > 0 && perBale != null && perBale > 0) {
            (bales * perBale).toString()
        } else {
            current.thanInput
        }
        _local.value = _local.value.copy(
            inwardDialog = current.copy(
                balesInput = value,
                thanInput = computedThan,
                error = null,
            ),
        )
    }

    fun onInwardThanPerBaleChanged(value: String) {
        val current = _local.value.inwardDialog ?: return
        val bales = current.balesInput.trim().toIntOrNull()
        val perBale = value.trim().toIntOrNull()
        val computedThan = if (bales != null && bales > 0 && perBale != null && perBale > 0) {
            (bales * perBale).toString()
        } else {
            current.thanInput
        }
        _local.value = _local.value.copy(
            inwardDialog = current.copy(
                thanPerBaleInput = value,
                thanInput = computedThan,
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

    fun onDismissInwardDialog() {
        _local.value = _local.value.copy(inwardDialog = null)
    }

    fun onConfirmInwardEntry() {
        val dialog = _local.value.inwardDialog ?: return
        if (dialog.isSaving) return

        val cleanMarka = dialog.marka.trim()
        val parsedThan = dialog.thanInput.trim().toIntOrNull()
        val rawLr = dialog.lrNumber.trim()
        val bales = dialog.balesInput.trim().toIntOrNull()
        val formattedLr = when {
            rawLr.isEmpty() -> "Opening stock"
            bales != null && bales > 0 && !rawLr.contains("x", ignoreCase = true) && !rawLr.equals("Opening stock", ignoreCase = true) ->
                "$rawLr x $bales"
            else -> rawLr
        }

        val error = when {
            cleanMarka.isEmpty() -> "Marka / Quality is required."
            parsedThan == null || parsedThan <= 0 -> "Enter Than count greater than 0."
            else -> null
        }
        if (error != null) {
            _local.value = _local.value.copy(inwardDialog = dialog.copy(error = error))
            return
        }

        viewModelScope.launch {
            _local.value = _local.value.copy(inwardDialog = dialog.copy(isSaving = true, error = null))
            flushAllPendingDeltasSuspend()
            val result = recordInwardEntry(
                clientId = clientId,
                entryDate = dialog.entryDate,
                lrNumber = formattedLr,
                marka = cleanMarka,
                than = parsedThan!!,
                note = dialog.note.trim().takeIf { it.isNotEmpty() },
            )
            when (result) {
                is LotUpdateResult.Success -> {
                    _local.value = _local.value.copy(inwardDialog = null, errorMessage = null)
                    _events.emit(ClientDetailEvent.ShowMessage("Added +$parsedThan Than ($cleanMarka) inward."))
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
        val availableBalance = matchingQuality?.let { (it.lotsSent - it.lotsProcessed).coerceAtLeast(0) } ?: 0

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

        viewModelScope.launch {
            _local.value = _local.value.copy(outwardDialog = dialog.copy(isSaving = true, error = null))
            flushAllPendingDeltasSuspend()
            val result = recordOutwardEntry(
                clientId = clientId,
                entryDate = dialog.entryDate,
                challanNumber = cleanChallan,
                marka = matchingQuality!!.qualityName,
                than = parsedThan!!,
                note = dialog.note.trim().takeIf { it.isNotEmpty() },
            )
            when (result) {
                is LotUpdateResult.Success -> {
                    _local.value = _local.value.copy(outwardDialog = null, errorMessage = null)
                    _events.emit(
                        ClientDetailEvent.ShowMessage(
                            "Dispatched $parsedThan Than (${matchingQuality.qualityName}, CH #$cleanChallan).",
                        ),
                    )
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

    // --- Quality-wise rapid -1 / +1 stepper (1.5s debounced per quality) ---

    fun onStepQualityProcessed(qualityLotId: String, delta: Int) {
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(errorMessage = "Admin login is required to update lots.")
            return
        }
        val quality = latestQualities.firstOrNull { it.id == qualityLotId } ?: return
        val currentDelta = _local.value.pendingQualityDeltas[qualityLotId] ?: 0
        val currentDisplayed = (quality.lotsProcessed + currentDelta).coerceIn(0, quality.lotsSent)
        val nextDisplayed = currentDisplayed + delta

        val violation = LotRules.validateLotsProcessed(
            newValue = nextDisplayed,
            currentLotsSent = quality.lotsSent,
        )
        if (violation != null) return

        val newPendingDelta = nextDisplayed - quality.lotsProcessed
        val updatedMap = _local.value.pendingQualityDeltas.toMutableMap()
        if (newPendingDelta == 0) {
            updatedMap.remove(qualityLotId)
        } else {
            updatedMap[qualityLotId] = newPendingDelta
        }
        _local.value = _local.value.copy(
            pendingQualityDeltas = updatedMap,
            errorMessage = null,
        )

        qualityDebounceJobs.remove(qualityLotId)?.cancel()
        if (newPendingDelta != 0) {
            qualityDebounceJobs[qualityLotId] = viewModelScope.launch {
                delay(DEBOUNCE_WINDOW_MS)
                flushQualityDelta(qualityLotId)
            }
        }
    }

    fun onStepProcessed(delta: Int) {
        if (latestQualities.size == 1) {
            onStepQualityProcessed(latestQualities.first().id, delta)
            return
        }
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(errorMessage = "Admin login is required to update lots.")
            return
        }
        val client = latestClient ?: return
        val currentDisplayed = (client.lotsProcessed + _local.value.pendingDelta)
            .coerceIn(0, client.lotsSent)
        val nextDisplayed = currentDisplayed + delta

        val violation = LotRules.validateLotsProcessed(
            newValue = nextDisplayed,
            currentLotsSent = client.lotsSent,
        )
        if (violation != null) return

        val newPendingDelta = nextDisplayed - client.lotsProcessed
        _local.value = _local.value.copy(pendingDelta = newPendingDelta, errorMessage = null)

        debounceFlushJob?.cancel()
        if (newPendingDelta != 0) {
            debounceFlushJob = viewModelScope.launch {
                delay(DEBOUNCE_WINDOW_MS)
                flushPendingLegacyDelta()
            }
        }
    }

    fun flushPendingChanges() {
        debounceFlushJob?.cancel()
        debounceFlushJob = null
        val pendingQualityIds = _local.value.pendingQualityDeltas.keys.toList()
        pendingQualityIds.forEach { id -> qualityDebounceJobs.remove(id)?.cancel() }

        if (_local.value.pendingDelta == 0 && pendingQualityIds.isEmpty()) return

        viewModelScope.launch(
            context = NonCancellable,
            start = CoroutineStart.UNDISPATCHED,
        ) {
            flushAllPendingDeltasSuspend()
        }
    }

    private suspend fun flushAllPendingDeltasSuspend() {
        val pendingQualityIds = _local.value.pendingQualityDeltas.keys.toList()
        for (qId in pendingQualityIds) {
            qualityDebounceJobs.remove(qId)?.cancel()
            flushQualityDelta(qId)
        }
        if (_local.value.pendingDelta != 0) {
            flushPendingLegacyDelta()
        }
    }

    private suspend fun flushQualityDelta(qualityLotId: String) {
        val deltaToCommit = _local.value.pendingQualityDeltas[qualityLotId] ?: 0
        if (deltaToCommit == 0) return

        val updatedMap = _local.value.pendingQualityDeltas.toMutableMap().apply {
            remove(qualityLotId)
        }
        _local.value = _local.value.copy(pendingQualityDeltas = updatedMap)

        when (
            val result = adjustQualityLotsProcessed(
                clientId = clientId,
                qualityLotId = qualityLotId,
                delta = deltaToCommit,
                note = null,
            )
        ) {
            is LotUpdateResult.Success -> _local.value = _local.value.copy(errorMessage = null)
            is LotUpdateResult.RuleViolation -> _local.value = _local.value.copy(errorMessage = result.message)
            is LotUpdateResult.Unauthorized -> _local.value = _local.value.copy(errorMessage = result.message)
            is LotUpdateResult.NotFound -> _local.value = _local.value.copy(errorMessage = result.message)
        }
    }

    private suspend fun flushPendingLegacyDelta() {
        val deltaToCommit = _local.value.pendingDelta
        if (deltaToCommit == 0) return
        _local.value = _local.value.copy(pendingDelta = 0)

        when (val result = adjustLotsProcessed(clientId = clientId, delta = deltaToCommit, note = null)) {
            is LotUpdateResult.Success -> _local.value = _local.value.copy(errorMessage = null)
            is LotUpdateResult.RuleViolation -> _local.value = _local.value.copy(errorMessage = result.message)
            is LotUpdateResult.Unauthorized -> _local.value = _local.value.copy(errorMessage = result.message)
            is LotUpdateResult.NotFound -> _local.value = _local.value.copy(errorMessage = result.message)
        }
    }

    // --- Update Lots Bottom Sheet (scoped to a quality lot or legacy single client) ---

    fun onOpenUpdateQualityLotsSheet(
        qualityLotId: String,
        initialTarget: LotEditTarget = LotEditTarget.PROCESSED,
    ) {
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(errorMessage = "Admin login is required to update lots.")
            return
        }
        val quality = latestQualities.firstOrNull { it.id == qualityLotId } ?: return
        qualityDebounceJobs.remove(qualityLotId)?.cancel()
        val delta = _local.value.pendingQualityDeltas[qualityLotId] ?: 0
        val displayedProcessed = (quality.lotsProcessed + delta).coerceIn(0, quality.lotsSent)
        val initialInput = when (initialTarget) {
            LotEditTarget.PROCESSED -> displayedProcessed.toString()
            LotEditTarget.SENT -> quality.lotsSent.toString()
        }

        _local.value = _local.value.copy(
            errorMessage = null,
            updateLotsSheet = buildSheetState(
                qualityLotId = quality.id,
                qualityName = quality.qualityName,
                baseSent = quality.lotsSent,
                baseProcessed = displayedProcessed,
                target = initialTarget,
                inputText = initialInput,
                note = "",
            ),
        )
    }

    fun onOpenUpdateLotsSheet(initialTarget: LotEditTarget = LotEditTarget.PROCESSED) {
        if (latestQualities.isNotEmpty()) {
            onOpenUpdateQualityLotsSheet(latestQualities.first().id, initialTarget)
            return
        }
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(errorMessage = "Admin login is required to update lots.")
            return
        }
        val client = latestClient ?: return
        debounceFlushJob?.cancel()
        debounceFlushJob = null
        val displayedProcessed = (client.lotsProcessed + _local.value.pendingDelta)
            .coerceIn(0, client.lotsSent)
        val initialInput = when (initialTarget) {
            LotEditTarget.PROCESSED -> displayedProcessed.toString()
            LotEditTarget.SENT -> client.lotsSent.toString()
        }
        _local.value = _local.value.copy(
            errorMessage = null,
            updateLotsSheet = buildSheetState(
                qualityLotId = null,
                qualityName = null,
                baseSent = client.lotsSent,
                baseProcessed = displayedProcessed,
                target = initialTarget,
                inputText = initialInput,
                note = "",
            ),
        )
    }

    fun onSheetTargetChanged(target: LotEditTarget) {
        val currentSheet = _local.value.updateLotsSheet ?: return
        val resetInput = when (target) {
            LotEditTarget.PROCESSED -> currentSheet.baseLotsProcessed.toString()
            LotEditTarget.SENT -> currentSheet.baseLotsSent.toString()
        }
        _local.value = _local.value.copy(
            updateLotsSheet = buildSheetState(
                qualityLotId = currentSheet.qualityLotId,
                qualityName = currentSheet.qualityName,
                baseSent = currentSheet.baseLotsSent,
                baseProcessed = currentSheet.baseLotsProcessed,
                target = target,
                inputText = resetInput,
                note = currentSheet.note,
            ),
        )
    }

    fun onSheetInputChanged(raw: String) {
        val currentSheet = _local.value.updateLotsSheet ?: return
        _local.value = _local.value.copy(
            updateLotsSheet = buildSheetState(
                qualityLotId = currentSheet.qualityLotId,
                qualityName = currentSheet.qualityName,
                baseSent = currentSheet.baseLotsSent,
                baseProcessed = currentSheet.baseLotsProcessed,
                target = currentSheet.target,
                inputText = raw,
                note = currentSheet.note,
            ),
        )
    }

    fun onSheetStep(delta: Int) {
        val currentSheet = _local.value.updateLotsSheet ?: return
        val current = currentSheet.inputText.trim().toIntOrNull()
            ?: when (currentSheet.target) {
                LotEditTarget.PROCESSED -> currentSheet.baseLotsProcessed
                LotEditTarget.SENT -> currentSheet.baseLotsSent
            }
        val next = when (currentSheet.target) {
            LotEditTarget.PROCESSED -> (current + delta).coerceIn(0, currentSheet.baseLotsSent)
            LotEditTarget.SENT -> (current + delta).coerceAtLeast(currentSheet.baseLotsProcessed)
        }
        onSheetInputChanged(next.toString())
    }

    fun onSheetNoteChanged(note: String) {
        val currentSheet = _local.value.updateLotsSheet ?: return
        _local.value = _local.value.copy(updateLotsSheet = currentSheet.copy(note = note))
    }

    fun onDismissUpdateLotsSheet() {
        _local.value = _local.value.copy(updateLotsSheet = null)
        flushPendingChanges()
    }

    fun onConfirmUpdateLotsSheet() {
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(
                updateLotsSheet = null,
                errorMessage = "Admin login is required to update lots.",
            )
            return
        }
        val sheet = _local.value.updateLotsSheet ?: return
        val recomputed = buildSheetState(
            qualityLotId = sheet.qualityLotId,
            qualityName = sheet.qualityName,
            baseSent = sheet.baseLotsSent,
            baseProcessed = sheet.baseLotsProcessed,
            target = sheet.target,
            inputText = sheet.inputText,
            note = sheet.note,
        )
        if (!recomputed.canConfirm) {
            _local.value = _local.value.copy(updateLotsSheet = recomputed)
            return
        }

        val targetValue = sheet.inputText.trim().toInt()
        val cleanNote = sheet.note.trim().takeIf { it.isNotEmpty() }

        viewModelScope.launch {
            val qId = sheet.qualityLotId
            val result = if (qId != null) {
                val queuedDelta = _local.value.pendingQualityDeltas[qId] ?: 0
                qualityDebounceJobs.remove(qId)?.cancel()
                _local.value = _local.value.copy(
                    pendingQualityDeltas = _local.value.pendingQualityDeltas - qId,
                )
                if (sheet.target == LotEditTarget.SENT && queuedDelta != 0) {
                    adjustQualityLotsProcessed(clientId = clientId, qualityLotId = qId, delta = queuedDelta, note = null)
                }
                when (sheet.target) {
                    LotEditTarget.PROCESSED -> setQualityLotsProcessed(
                        clientId = clientId,
                        qualityLotId = qId,
                        newValue = targetValue,
                        note = cleanNote,
                    )
                    LotEditTarget.SENT -> setQualityLotsSent(
                        clientId = clientId,
                        qualityLotId = qId,
                        newValue = targetValue,
                        note = cleanNote,
                    )
                }
            } else {
                val queuedDelta = _local.value.pendingDelta
                debounceFlushJob?.cancel()
                debounceFlushJob = null
                _local.value = _local.value.copy(pendingDelta = 0)
                if (sheet.target == LotEditTarget.SENT && queuedDelta != 0) {
                    adjustLotsProcessed(clientId = clientId, delta = queuedDelta, note = null)
                }
                when (sheet.target) {
                    LotEditTarget.PROCESSED -> setLotsProcessed(clientId = clientId, newValue = targetValue, note = cleanNote)
                    LotEditTarget.SENT -> setLotsSent(clientId = clientId, newValue = targetValue, note = cleanNote)
                }
            }

            when (result) {
                is LotUpdateResult.Success -> {
                    _local.value = _local.value.copy(updateLotsSheet = null, errorMessage = null)
                }
                is LotUpdateResult.RuleViolation -> {
                    _local.value = _local.value.copy(
                        updateLotsSheet = recomputed.copy(validationError = result.message, canConfirm = false),
                    )
                }
                is LotUpdateResult.Unauthorized -> {
                    _local.value = _local.value.copy(updateLotsSheet = null, errorMessage = result.message)
                }
                is LotUpdateResult.NotFound -> {
                    _local.value = _local.value.copy(updateLotsSheet = null, errorMessage = result.message)
                }
            }
        }
    }

    // --- Add Quality Lot Dialog (Admin only) ---

    fun onOpenAddQualityDialog() {
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(errorMessage = "Admin login is required to add quality lots.")
            return
        }
        _local.value = _local.value.copy(
            addQualityDialog = AddQualityDialogState(),
            errorMessage = null,
        )
    }

    fun onAddQualityNameChanged(value: String) {
        val current = _local.value.addQualityDialog ?: return
        _local.value = _local.value.copy(addQualityDialog = current.copy(qualityName = value, error = null))
    }

    fun onAddQualityLotsSentChanged(value: String) {
        val current = _local.value.addQualityDialog ?: return
        _local.value = _local.value.copy(addQualityDialog = current.copy(lotsSentInput = value, error = null))
    }

    fun onAddQualityNoteChanged(value: String) {
        val current = _local.value.addQualityDialog ?: return
        _local.value = _local.value.copy(addQualityDialog = current.copy(note = value))
    }

    fun onDismissAddQualityDialog() {
        _local.value = _local.value.copy(addQualityDialog = null)
    }

    fun onConfirmAddQuality() {
        val dialog = _local.value.addQualityDialog ?: return
        if (dialog.isSaving) return

        val cleanName = dialog.qualityName.trim()
        val parsedSent = dialog.lotsSentInput.trim().toIntOrNull()
        val error = when {
            cleanName.isEmpty() -> "Quality name is required."
            parsedSent == null || parsedSent < 0 -> "Enter a whole number of lots (0 or greater)."
            else -> null
        }
        if (error != null) {
            _local.value = _local.value.copy(addQualityDialog = dialog.copy(error = error))
            return
        }

        viewModelScope.launch {
            _local.value = _local.value.copy(addQualityDialog = dialog.copy(isSaving = true, error = null))
            val result = addQualityLot(
                clientId = clientId,
                qualityName = cleanName,
                lotsSent = parsedSent!!,
                note = dialog.note.trim().takeIf { it.isNotEmpty() },
            )
            when (result) {
                is LotUpdateResult.Success -> {
                    _local.value = _local.value.copy(addQualityDialog = null, errorMessage = null)
                }
                is LotUpdateResult.RuleViolation -> {
                    _local.value = _local.value.copy(
                        addQualityDialog = dialog.copy(isSaving = false, error = result.message),
                    )
                }
                is LotUpdateResult.Unauthorized -> {
                    _local.value = _local.value.copy(addQualityDialog = null, errorMessage = result.message)
                }
                is LotUpdateResult.NotFound -> {
                    _local.value = _local.value.copy(addQualityDialog = null, errorMessage = result.message)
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
                flushAllPendingDeltasSuspend()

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
        debounceFlushJob?.cancel()
        debounceFlushJob = null
        qualityDebounceJobs.values.forEach { it.cancel() }
        qualityDebounceJobs.clear()
        _local.value = _local.value.copy(pendingDelta = 0, pendingQualityDeltas = emptyMap())

        viewModelScope.launch {
            when (val result = deleteClient(clientId)) {
                is ClientMutationResult.Success -> _local.value = _local.value.copy(deleted = true)
                is ClientMutationResult.Unauthorized -> _local.value = _local.value.copy(errorMessage = result.message)
                is ClientMutationResult.NotFound -> _local.value = _local.value.copy(errorMessage = result.message)
                is ClientMutationResult.ValidationFailed -> _local.value = _local.value.copy(errorMessage = "Unable to delete client.")
            }
        }
    }

    private fun buildSheetState(
        qualityLotId: String?,
        qualityName: String?,
        baseSent: Int,
        baseProcessed: Int,
        target: LotEditTarget,
        inputText: String,
        note: String,
    ): UpdateLotsSheetState {
        val trimmed = inputText.trim()
        val parsed = trimmed.toIntOrNull()
        val error = when {
            trimmed.isEmpty() || parsed == null -> "Enter a valid whole number."
            target == LotEditTarget.PROCESSED -> LotRules.validateLotsProcessed(parsed, baseSent)?.message
            else -> LotRules.validateLotsSent(parsed, baseProcessed)?.message
        }

        val effectiveSent = if (target == LotEditTarget.SENT) (parsed ?: baseSent) else baseSent
        val effectiveProcessed = if (target == LotEditTarget.PROCESSED) (parsed ?: baseProcessed) else baseProcessed

        return UpdateLotsSheetState(
            qualityLotId = qualityLotId,
            qualityName = qualityName,
            baseLotsSent = baseSent,
            baseLotsProcessed = baseProcessed,
            target = target,
            inputText = inputText,
            note = note,
            validationError = error,
            previewPending = LotRules.computePending(effectiveSent, effectiveProcessed),
            previewStatus = LotRules.computeStatus(effectiveSent, effectiveProcessed),
            canConfirm = error == null && parsed != null,
        )
    }

    companion object {
        const val DEBOUNCE_WINDOW_MS = 1_500L
        const val RECENT_LOGS_LIMIT = 10
    }
}
