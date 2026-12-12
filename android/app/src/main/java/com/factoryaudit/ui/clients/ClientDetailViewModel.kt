package com.factoryaudit.ui.clients

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.data.local.entity.ClientEntity
import com.factoryaudit.data.repository.ClientRepository
import com.factoryaudit.domain.model.ClientMutationResult
import com.factoryaudit.domain.model.ClientStatus
import com.factoryaudit.domain.model.LotRules
import com.factoryaudit.domain.model.LotUpdateResult
import com.factoryaudit.domain.usecase.AdjustLotsProcessed
import com.factoryaudit.domain.usecase.DeleteClient
import com.factoryaudit.domain.usecase.ObserveRecentClientLogs
import com.factoryaudit.domain.usecase.SetLotsProcessed
import com.factoryaudit.domain.usecase.SetLotsSent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LotEditTarget {
    PROCESSED,
    SENT,
}

data class UpdateLotsSheetState(
    val target: LotEditTarget = LotEditTarget.PROCESSED,
    val inputText: String = "",
    val note: String = "",
    val validationError: String? = null,
    val previewPending: Int = 0,
    val previewStatus: ClientStatus = ClientStatus.NOT_STARTED,
    val canConfirm: Boolean = false,
)

data class ClientDetailUiState(
    val client: ClientEntity? = null,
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
    val isEditingInlineProcessed: Boolean = false,
    val inlineProcessedInput: String = "",
    val inlineProcessedError: String? = null,
    val errorMessage: String? = null,
    val deleted: Boolean = false,
)

private data class LocalInteractionState(
    val pendingDelta: Int = 0,
    val showDeleteConfirmation: Boolean = false,
    val updateLotsSheet: UpdateLotsSheetState? = null,
    val isEditingInlineProcessed: Boolean = false,
    val inlineProcessedInput: String = "",
    val inlineProcessedError: String? = null,
    val errorMessage: String? = null,
    val deleted: Boolean = false,
)

@HiltViewModel
class ClientDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    clientRepository: ClientRepository,
    observeRecentClientLogs: ObserveRecentClientLogs,
    private val adminAuthRepository: AdminAuthRepository,
    private val deleteClient: DeleteClient,
    private val setLotsProcessed: SetLotsProcessed,
    private val adjustLotsProcessed: AdjustLotsProcessed,
    private val setLotsSent: SetLotsSent,
) : ViewModel() {

    private val clientId: String = checkNotNull(savedStateHandle["id"])

    private val _local = MutableStateFlow(LocalInteractionState())
    private var latestClient: ClientEntity? = null
    private var debounceFlushJob: Job? = null

    val uiState: StateFlow<ClientDetailUiState> = combine(
        clientRepository.observeClientById(clientId),
        observeRecentClientLogs(clientId, RECENT_LOGS_LIMIT),
        adminAuthRepository.isAdmin,
        _local,
    ) { client, recentLogs, isAdmin, local ->
        latestClient = client

        val displayedProcessed = if (client != null) {
            (client.lotsProcessed + local.pendingDelta).coerceIn(0, client.lotsSent)
        } else {
            0
        }
        val lotsSent = client?.lotsSent ?: 0
        val displayedPending = LotRules.computePending(lotsSent, displayedProcessed)
        val displayedProgress = LotRules.computeProgress(lotsSent, displayedProcessed)
        val displayedStatus = LotRules.computeStatus(lotsSent, displayedProcessed)

        ClientDetailUiState(
            client = client,
            displayedProcessed = displayedProcessed,
            displayedPending = displayedPending,
            displayedProgress = displayedProgress,
            displayedStatus = displayedStatus,
            hasPendingDebouncedDelta = local.pendingDelta != 0,
            recentLogs = recentLogs,
            isAdmin = isAdmin,
            isLoading = false,
            showDeleteConfirmation = local.showDeleteConfirmation,
            updateLotsSheet = local.updateLotsSheet,
            isEditingInlineProcessed = local.isEditingInlineProcessed,
            inlineProcessedInput = local.inlineProcessedInput,
            inlineProcessedError = local.inlineProcessedError,
            errorMessage = local.errorMessage,
            deleted = local.deleted,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ClientDetailUiState(isAdmin = adminAuthRepository.isAdmin.value),
    )

    /**
     * Rapid -1 / +1 stepper action (single tap or long-press repeat).
     * Optimistically updates UI immediately and debounces commits into a single
     * concurrency-safe delta transaction after [DEBOUNCE_WINDOW_MS].
     */
    fun onStepProcessed(delta: Int) {
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(
                errorMessage = "Admin login is required to update lots.",
            )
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
        if (violation != null) {
            return
        }

        val newPendingDelta = nextDisplayed - client.lotsProcessed
        _local.value = _local.value.copy(
            pendingDelta = newPendingDelta,
            isEditingInlineProcessed = false,
            inlineProcessedError = null,
            errorMessage = null,
        )

        debounceFlushJob?.cancel()
        if (newPendingDelta != 0) {
            debounceFlushJob = viewModelScope.launch {
                delay(DEBOUNCE_WINDOW_MS)
                flushPendingDelta()
            }
        }
    }

    /**
     * Immediately flushes any pending debounced +/- delta into a single Room transaction.
     * Safe to invoke before leaving the screen so rapid taps are never lost.
     */
    fun flushPendingChanges() {
        debounceFlushJob?.cancel()
        debounceFlushJob = null
        if (_local.value.pendingDelta == 0) return
        viewModelScope.launch(
            context = NonCancellable,
            start = CoroutineStart.UNDISPATCHED,
        ) {
            flushPendingDelta()
        }
    }

    private suspend fun flushPendingDelta() {
        val deltaToCommit = _local.value.pendingDelta
        if (deltaToCommit == 0) return

        _local.value = _local.value.copy(pendingDelta = 0)

        when (val result = adjustLotsProcessed(clientId = clientId, delta = deltaToCommit, note = null)) {
            is LotUpdateResult.Success -> {
                _local.value = _local.value.copy(errorMessage = null)
            }
            is LotUpdateResult.RuleViolation -> {
                _local.value = _local.value.copy(errorMessage = result.message)
            }
            is LotUpdateResult.Unauthorized -> {
                _local.value = _local.value.copy(errorMessage = result.message)
            }
            is LotUpdateResult.NotFound -> {
                _local.value = _local.value.copy(errorMessage = result.message)
            }
        }
    }

    // --- Tap-to-type exact processed value ---

    fun onStartInlineProcessedEdit() {
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(
                errorMessage = "Admin login is required to update lots.",
            )
            return
        }
        val client = latestClient ?: return
        debounceFlushJob?.cancel()
        debounceFlushJob = null
        val displayed = (client.lotsProcessed + _local.value.pendingDelta)
            .coerceIn(0, client.lotsSent)
        _local.value = _local.value.copy(
            isEditingInlineProcessed = true,
            inlineProcessedInput = displayed.toString(),
            inlineProcessedError = null,
            errorMessage = null,
        )
    }

    fun onInlineProcessedInputChanged(raw: String) {
        val client = latestClient ?: return
        val error = validateInlineProcessed(raw, client.lotsSent)
        _local.value = _local.value.copy(
            inlineProcessedInput = raw,
            inlineProcessedError = error,
        )
    }

    fun onCommitInlineProcessed() {
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(
                isEditingInlineProcessed = false,
                errorMessage = "Admin login is required to update lots.",
            )
            return
        }
        val client = latestClient ?: return
        val raw = _local.value.inlineProcessedInput
        val error = validateInlineProcessed(raw, client.lotsSent)
        if (error != null) {
            _local.value = _local.value.copy(inlineProcessedError = error)
            return
        }
        val targetValue = raw.trim().toInt()
        debounceFlushJob?.cancel()
        debounceFlushJob = null
        _local.value = _local.value.copy(
            pendingDelta = 0,
            isEditingInlineProcessed = false,
            inlineProcessedError = null,
            errorMessage = null,
        )

        viewModelScope.launch {
            when (val result = setLotsProcessed(clientId = clientId, newValue = targetValue, note = null)) {
                is LotUpdateResult.Success -> Unit
                is LotUpdateResult.RuleViolation -> {
                    _local.value = _local.value.copy(errorMessage = result.message)
                }
                is LotUpdateResult.Unauthorized -> {
                    _local.value = _local.value.copy(errorMessage = result.message)
                }
                is LotUpdateResult.NotFound -> {
                    _local.value = _local.value.copy(errorMessage = result.message)
                }
            }
        }
    }

    fun onCancelInlineProcessed() {
        _local.value = _local.value.copy(
            isEditingInlineProcessed = false,
            inlineProcessedError = null,
        )
        if (_local.value.pendingDelta != 0) {
            flushPendingChanges()
        }
    }

    // --- Update Lots Bottom Sheet ---

    fun onOpenUpdateLotsSheet(initialTarget: LotEditTarget = LotEditTarget.PROCESSED) {
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(
                errorMessage = "Admin login is required to update lots.",
            )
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
            isEditingInlineProcessed = false,
            inlineProcessedError = null,
            errorMessage = null,
            updateLotsSheet = buildSheetState(
                client = client,
                target = initialTarget,
                inputText = initialInput,
                note = "",
            ),
        )
    }

    fun onSheetTargetChanged(target: LotEditTarget) {
        val client = latestClient ?: return
        val currentSheet = _local.value.updateLotsSheet ?: return
        val displayedProcessed = (client.lotsProcessed + _local.value.pendingDelta)
            .coerceIn(0, client.lotsSent)
        val resetInput = when (target) {
            LotEditTarget.PROCESSED -> displayedProcessed.toString()
            LotEditTarget.SENT -> client.lotsSent.toString()
        }
        _local.value = _local.value.copy(
            updateLotsSheet = buildSheetState(
                client = client,
                target = target,
                inputText = resetInput,
                note = currentSheet.note,
            ),
        )
    }

    fun onSheetInputChanged(raw: String) {
        val client = latestClient ?: return
        val currentSheet = _local.value.updateLotsSheet ?: return
        _local.value = _local.value.copy(
            updateLotsSheet = buildSheetState(
                client = client,
                target = currentSheet.target,
                inputText = raw,
                note = currentSheet.note,
            ),
        )
    }

    fun onSheetStep(delta: Int) {
        val client = latestClient ?: return
        val currentSheet = _local.value.updateLotsSheet ?: return
        val current = currentSheet.inputText.trim().toIntOrNull()
            ?: when (currentSheet.target) {
                LotEditTarget.PROCESSED -> client.lotsProcessed
                LotEditTarget.SENT -> client.lotsSent
            }
        val next = when (currentSheet.target) {
            LotEditTarget.PROCESSED -> (current + delta).coerceIn(0, client.lotsSent)
            LotEditTarget.SENT -> (current + delta).coerceAtLeast(client.lotsProcessed)
        }
        onSheetInputChanged(next.toString())
    }

    fun onSheetNoteChanged(note: String) {
        val currentSheet = _local.value.updateLotsSheet ?: return
        _local.value = _local.value.copy(
            updateLotsSheet = currentSheet.copy(note = note),
        )
    }

    fun onDismissUpdateLotsSheet() {
        _local.value = _local.value.copy(updateLotsSheet = null)
        if (_local.value.pendingDelta != 0) {
            flushPendingChanges()
        }
    }

    fun onConfirmUpdateLotsSheet() {
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(
                updateLotsSheet = null,
                errorMessage = "Admin login is required to update lots.",
            )
            return
        }
        val client = latestClient ?: return
        val sheet = _local.value.updateLotsSheet ?: return
        val recomputed = buildSheetState(
            client = client,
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
        val pendingDeltaBeforeSheet = _local.value.pendingDelta
        debounceFlushJob?.cancel()
        debounceFlushJob = null
        _local.value = _local.value.copy(pendingDelta = 0)

        viewModelScope.launch {
            // If user changed SENT while having an un-flushed processed delta, flush processed first
            if (sheet.target == LotEditTarget.SENT && pendingDeltaBeforeSheet != 0) {
                adjustLotsProcessed(clientId = clientId, delta = pendingDeltaBeforeSheet, note = null)
            }

            val result = when (sheet.target) {
                LotEditTarget.PROCESSED -> setLotsProcessed(
                    clientId = clientId,
                    newValue = targetValue,
                    note = cleanNote,
                )
                LotEditTarget.SENT -> setLotsSent(
                    clientId = clientId,
                    newValue = targetValue,
                    note = cleanNote,
                )
            }

            when (result) {
                is LotUpdateResult.Success -> {
                    _local.value = _local.value.copy(
                        updateLotsSheet = null,
                        errorMessage = null,
                    )
                }
                is LotUpdateResult.RuleViolation -> {
                    _local.value = _local.value.copy(
                        updateLotsSheet = recomputed.copy(
                            validationError = result.message,
                            canConfirm = false,
                        ),
                    )
                }
                is LotUpdateResult.Unauthorized -> {
                    _local.value = _local.value.copy(
                        updateLotsSheet = null,
                        errorMessage = result.message,
                    )
                }
                is LotUpdateResult.NotFound -> {
                    _local.value = _local.value.copy(
                        updateLotsSheet = null,
                        errorMessage = result.message,
                    )
                }
            }
        }
    }

    // --- Delete flow ---

    fun onRequestDelete() {
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(
                errorMessage = "Admin login is required to delete clients.",
            )
            return
        }
        _local.value = _local.value.copy(
            errorMessage = null,
            showDeleteConfirmation = true,
        )
    }

    fun onDismissDelete() {
        _local.value = _local.value.copy(showDeleteConfirmation = false)
    }

    fun onConfirmDelete() {
        _local.value = _local.value.copy(showDeleteConfirmation = false)
        if (!adminAuthRepository.isAdmin.value) {
            _local.value = _local.value.copy(
                errorMessage = "Admin login is required to delete clients.",
            )
            return
        }
        debounceFlushJob?.cancel()
        debounceFlushJob = null
        _local.value = _local.value.copy(pendingDelta = 0)

        viewModelScope.launch {
            when (val result = deleteClient(clientId)) {
                is ClientMutationResult.Success -> {
                    _local.value = _local.value.copy(deleted = true)
                }
                is ClientMutationResult.Unauthorized -> {
                    _local.value = _local.value.copy(errorMessage = result.message)
                }
                is ClientMutationResult.NotFound -> {
                    _local.value = _local.value.copy(errorMessage = result.message)
                }
                is ClientMutationResult.ValidationFailed -> {
                    _local.value = _local.value.copy(errorMessage = "Unable to delete client.")
                }
            }
        }
    }

    private fun validateInlineProcessed(raw: String, currentLotsSent: Int): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "Enter a whole number."
        val parsed = trimmed.toIntOrNull() ?: return "Enter a valid whole number."
        return LotRules.validateLotsProcessed(parsed, currentLotsSent)?.message
    }

    private fun buildSheetState(
        client: ClientEntity,
        target: LotEditTarget,
        inputText: String,
        note: String,
    ): UpdateLotsSheetState {
        val trimmed = inputText.trim()
        val parsed = trimmed.toIntOrNull()
        val error = when {
            trimmed.isEmpty() || parsed == null -> "Enter a valid whole number."
            target == LotEditTarget.PROCESSED ->
                LotRules.validateLotsProcessed(parsed, client.lotsSent)?.message
            else ->
                LotRules.validateLotsSent(parsed, client.lotsProcessed)?.message
        }

        val effectiveSent = if (target == LotEditTarget.SENT) (parsed ?: client.lotsSent) else client.lotsSent
        val effectiveProcessed = if (target == LotEditTarget.PROCESSED) (parsed ?: client.lotsProcessed) else client.lotsProcessed

        return UpdateLotsSheetState(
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
