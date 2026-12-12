package com.factoryaudit.ui.clients

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.repository.ClientRepository
import com.factoryaudit.domain.model.ClientMutationResult
import com.factoryaudit.domain.model.QualityLotDraft
import com.factoryaudit.domain.usecase.CreateClient
import com.factoryaudit.domain.usecase.UpdateClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class QualityRowUi(
    val rowKey: Int,
    val lrNumber: String = "",
    val qualityName: String = "",
    val lotsSentInput: String = "",
    val qualityNameError: String? = null,
    val lotsSentError: String? = null,
)

data class ClientFormUiState(
    val isEditing: Boolean = false,
    val clientId: String? = null,
    val firmName: String = "",
    val personName: String = "",
    val lrNumber: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val qualityRows: List<QualityRowUi> = listOf(QualityRowUi(rowKey = 0)),
    val firmNameError: String? = null,
    val personNameError: String? = null,
    val qualitiesError: String? = null,
    val bannerError: String? = null,
    val isLoadingExisting: Boolean = false,
    val isSaving: Boolean = false,
    val savedClientId: String? = null,
    val unauthorized: Boolean = false,
) {
    val totalLotsSentPreview: Int
        get() = qualityRows.sumOf { row ->
            val v = row.lotsSentInput.trim().toIntOrNull() ?: 0
            if (v > 0) v else 0
        }
}

@HiltViewModel
class ClientFormViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
    private val createClient: CreateClient,
    private val updateClient: UpdateClient,
    clock: () -> Long,
) : ViewModel() {

    private val editingId: String? = savedStateHandle["id"]
    private val hasRestoredDraft: Boolean = savedStateHandle.get<Boolean>(KEY_HAS_DRAFT) == true
    private var nextRowKey: Int = 1

    private val initialQualityRows: List<QualityRowUi> = run {
        val savedNames = savedStateHandle.get<ArrayList<String>>(KEY_QUALITY_NAMES)
        val savedCounts = savedStateHandle.get<ArrayList<String>>(KEY_QUALITY_COUNTS)
        val savedLrs = savedStateHandle.get<ArrayList<String>>(KEY_QUALITY_LRS)
        if (!savedNames.isNullOrEmpty() && savedCounts != null && savedNames.size == savedCounts.size) {
            nextRowKey = savedNames.size
            savedNames.indices.map { idx ->
                QualityRowUi(
                    rowKey = idx,
                    lrNumber = savedLrs?.getOrNull(idx).orEmpty(),
                    qualityName = savedNames[idx],
                    lotsSentInput = savedCounts[idx],
                )
            }
        } else {
            nextRowKey = 1
            listOf(QualityRowUi(rowKey = 0, lrNumber = "", qualityName = "", lotsSentInput = ""))
        }
    }

    private val _uiState = MutableStateFlow(
        ClientFormUiState(
            isEditing = editingId != null,
            clientId = editingId,
            firmName = savedStateHandle.get<String>(KEY_FIRM_NAME).orEmpty(),
            personName = savedStateHandle.get<String>(KEY_PERSON_NAME).orEmpty(),
            lrNumber = savedStateHandle.get<String>(KEY_LR_NUMBER).orEmpty(),
            createdAt = savedStateHandle.get<Long>(KEY_CREATED_AT) ?: clock(),
            qualityRows = initialQualityRows,
            isLoadingExisting = editingId != null && !hasRestoredDraft,
            unauthorized = !adminAuthRepository.isAdmin.value,
        ),
    )
    val uiState: StateFlow<ClientFormUiState> = _uiState.asStateFlow()

    init {
        if (editingId != null && !hasRestoredDraft) {
            viewModelScope.launch {
                val existing = clientRepository.getClientById(editingId)
                if (existing != null) {
                    savedStateHandle[KEY_FIRM_NAME] = existing.firmName
                    savedStateHandle[KEY_PERSON_NAME] = existing.personName
                    savedStateHandle[KEY_LR_NUMBER] = existing.lrNumber
                    savedStateHandle[KEY_CREATED_AT] = existing.createdAt
                    _uiState.update {
                        it.copy(
                            firmName = existing.firmName,
                            personName = existing.personName,
                            lrNumber = existing.lrNumber,
                            createdAt = existing.createdAt,
                            isLoadingExisting = false,
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isLoadingExisting = false,
                            bannerError = "Client could not be found.",
                        )
                    }
                }
            }
        }
    }

    fun onFirmNameChanged(value: String) {
        savedStateHandle[KEY_FIRM_NAME] = value
        savedStateHandle[KEY_HAS_DRAFT] = true
        _uiState.update { it.copy(firmName = value, firmNameError = null, bannerError = null) }
    }

    fun onPersonNameChanged(value: String) {
        savedStateHandle[KEY_PERSON_NAME] = value
        savedStateHandle[KEY_HAS_DRAFT] = true
        _uiState.update { it.copy(personName = value, personNameError = null, bannerError = null) }
    }

    fun onLrNumberChanged(value: String) {
        savedStateHandle[KEY_LR_NUMBER] = value
        savedStateHandle[KEY_HAS_DRAFT] = true
        _uiState.update { it.copy(lrNumber = value, bannerError = null) }
    }

    fun onCreatedAtChanged(epochMillis: Long) {
        savedStateHandle[KEY_CREATED_AT] = epochMillis
        savedStateHandle[KEY_HAS_DRAFT] = true
        _uiState.update { it.copy(createdAt = epochMillis) }
    }

    fun onQualityLrChanged(index: Int, value: String) {
        _uiState.update { state ->
            if (index !in state.qualityRows.indices) return@update state
            val updated = state.qualityRows.toMutableList()
            updated[index] = updated[index].copy(lrNumber = value)
            saveQualityDraft(updated)
            state.copy(qualityRows = updated, bannerError = null)
        }
    }

    fun onApplyOpeningStock(index: Int) {
        onQualityLrChanged(index, "Opening stock")
    }

    fun onQualityNameChanged(index: Int, value: String) {
        _uiState.update { state ->
            if (index !in state.qualityRows.indices) return@update state
            val updated = state.qualityRows.toMutableList()
            updated[index] = updated[index].copy(qualityName = value, qualityNameError = null)
            saveQualityDraft(updated)
            state.copy(qualityRows = updated, qualitiesError = null, bannerError = null)
        }
    }

    fun onQualityLotsSentChanged(index: Int, value: String) {
        _uiState.update { state ->
            if (index !in state.qualityRows.indices) return@update state
            val updated = state.qualityRows.toMutableList()
            updated[index] = updated[index].copy(lotsSentInput = value, lotsSentError = null)
            saveQualityDraft(updated)
            state.copy(qualityRows = updated, qualitiesError = null, bannerError = null)
        }
    }

    fun onAddQualityRow() {
        _uiState.update { state ->
            val updated = state.qualityRows + QualityRowUi(rowKey = nextRowKey++)
            saveQualityDraft(updated)
            state.copy(qualityRows = updated, qualitiesError = null)
        }
    }

    fun onRemoveQualityRow(index: Int) {
        _uiState.update { state ->
            if (state.qualityRows.size <= 1 || index !in state.qualityRows.indices) return@update state
            val updated = state.qualityRows.toMutableList().apply { removeAt(index) }
            saveQualityDraft(updated)
            state.copy(qualityRows = updated, qualitiesError = null)
        }
    }

    fun onSave() {
        val state = _uiState.value
        if (state.isSaving || state.isLoadingExisting) return

        if (!adminAuthRepository.isAdmin.value) {
            _uiState.update {
                it.copy(
                    unauthorized = true,
                    bannerError = "Admin login is required to save clients.",
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, bannerError = null) }
            val result = if (state.isEditing && state.clientId != null) {
                updateClient(
                    clientId = state.clientId,
                    firmName = state.firmName,
                    personName = state.personName,
                    lrNumber = state.lrNumber,
                    createdAt = state.createdAt,
                )
            } else {
                createClient(
                    firmName = state.firmName,
                    personName = state.personName,
                    lrNumber = state.lrNumber,
                    createdAt = state.createdAt,
                    qualityLots = state.qualityRows.map { row ->
                        QualityLotDraft(
                            qualityName = row.qualityName,
                            lotsSentInput = row.lotsSentInput,
                            lrNumber = row.lrNumber,
                        )
                    },
                )
            }

            when (result) {
                is ClientMutationResult.Success -> {
                    clearDraftState()
                    _uiState.update {
                        it.copy(isSaving = false, savedClientId = result.value.id)
                    }
                }

                is ClientMutationResult.ValidationFailed -> {
                    _uiState.update { current ->
                        val updatedRows = current.qualityRows.mapIndexed { idx, row ->
                            val rowErr = result.errors.qualityRowErrors[idx]
                            row.copy(
                                qualityNameError = rowErr?.qualityNameError,
                                lotsSentError = rowErr?.lotsSentError,
                            )
                        }
                        current.copy(
                            isSaving = false,
                            firmNameError = result.errors.firmNameError,
                            personNameError = result.errors.personNameError,
                            qualitiesError = result.errors.qualitiesGeneralError,
                            qualityRows = updatedRows,
                            bannerError = result.errors.duplicateError,
                        )
                    }
                }

                is ClientMutationResult.Unauthorized -> {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            unauthorized = true,
                            bannerError = result.message,
                        )
                    }
                }

                is ClientMutationResult.NotFound -> {
                    _uiState.update {
                        it.copy(isSaving = false, bannerError = result.message)
                    }
                }
            }
        }
    }

    private fun saveQualityDraft(rows: List<QualityRowUi>) {
        savedStateHandle[KEY_QUALITY_NAMES] = ArrayList(rows.map { it.qualityName })
        savedStateHandle[KEY_QUALITY_COUNTS] = ArrayList(rows.map { it.lotsSentInput })
        savedStateHandle[KEY_QUALITY_LRS] = ArrayList(rows.map { it.lrNumber })
        savedStateHandle[KEY_HAS_DRAFT] = true
    }

    private fun clearDraftState() {
        savedStateHandle.remove<String>(KEY_FIRM_NAME)
        savedStateHandle.remove<String>(KEY_PERSON_NAME)
        savedStateHandle.remove<String>(KEY_LR_NUMBER)
        savedStateHandle.remove<Long>(KEY_CREATED_AT)
        savedStateHandle.remove<ArrayList<String>>(KEY_QUALITY_NAMES)
        savedStateHandle.remove<ArrayList<String>>(KEY_QUALITY_COUNTS)
        savedStateHandle.remove<ArrayList<String>>(KEY_QUALITY_LRS)
        savedStateHandle.remove<Boolean>(KEY_HAS_DRAFT)
    }

    companion object {
        private const val KEY_FIRM_NAME = "form_firm_name"
        private const val KEY_PERSON_NAME = "form_person_name"
        private const val KEY_LR_NUMBER = "form_lr_number"
        private const val KEY_CREATED_AT = "form_created_at"
        private const val KEY_QUALITY_NAMES = "form_quality_names"
        private const val KEY_QUALITY_COUNTS = "form_quality_counts"
        private const val KEY_QUALITY_LRS = "form_quality_lrs"
        private const val KEY_HAS_DRAFT = "form_has_draft"
    }
}
