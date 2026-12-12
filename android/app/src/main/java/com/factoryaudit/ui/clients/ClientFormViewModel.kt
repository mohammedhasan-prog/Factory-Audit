package com.factoryaudit.ui.clients

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.repository.ClientRepository
import com.factoryaudit.domain.model.ClientMutationResult
import com.factoryaudit.domain.usecase.CreateClient
import com.factoryaudit.domain.usecase.UpdateClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ClientFormUiState(
    val isEditing: Boolean = false,
    val clientId: String? = null,
    val firmName: String = "",
    val personName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val lotsSentInput: String = "0",
    val firmNameError: String? = null,
    val personNameError: String? = null,
    val lotsSentError: String? = null,
    val bannerError: String? = null,
    val isLoadingExisting: Boolean = false,
    val isSaving: Boolean = false,
    val savedClientId: String? = null,
    val unauthorized: Boolean = false,
)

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

    private val _uiState = MutableStateFlow(
        ClientFormUiState(
            isEditing = editingId != null,
            clientId = editingId,
            firmName = savedStateHandle.get<String>(KEY_FIRM_NAME).orEmpty(),
            personName = savedStateHandle.get<String>(KEY_PERSON_NAME).orEmpty(),
            createdAt = savedStateHandle.get<Long>(KEY_CREATED_AT) ?: clock(),
            lotsSentInput = savedStateHandle.get<String>(KEY_LOTS_SENT) ?: "0",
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
                    savedStateHandle[KEY_CREATED_AT] = existing.createdAt
                    _uiState.update {
                        it.copy(
                            firmName = existing.firmName,
                            personName = existing.personName,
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

    fun onCreatedAtChanged(epochMillis: Long) {
        savedStateHandle[KEY_CREATED_AT] = epochMillis
        savedStateHandle[KEY_HAS_DRAFT] = true
        _uiState.update { it.copy(createdAt = epochMillis) }
    }

    fun onLotsSentChanged(value: String) {
        savedStateHandle[KEY_LOTS_SENT] = value
        savedStateHandle[KEY_HAS_DRAFT] = true
        _uiState.update { it.copy(lotsSentInput = value, lotsSentError = null, bannerError = null) }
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
                    createdAt = state.createdAt,
                )
            } else {
                createClient(
                    firmName = state.firmName,
                    personName = state.personName,
                    createdAt = state.createdAt,
                    lotsSentInput = state.lotsSentInput,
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
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            firmNameError = result.errors.firmNameError,
                            personNameError = result.errors.personNameError,
                            lotsSentError = result.errors.lotsSentError,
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

    private fun clearDraftState() {
        savedStateHandle.remove<String>(KEY_FIRM_NAME)
        savedStateHandle.remove<String>(KEY_PERSON_NAME)
        savedStateHandle.remove<Long>(KEY_CREATED_AT)
        savedStateHandle.remove<String>(KEY_LOTS_SENT)
        savedStateHandle.remove<Boolean>(KEY_HAS_DRAFT)
    }

    companion object {
        private const val KEY_FIRM_NAME = "form_firm_name"
        private const val KEY_PERSON_NAME = "form_person_name"
        private const val KEY_CREATED_AT = "form_created_at"
        private const val KEY_LOTS_SENT = "form_lots_sent"
        private const val KEY_HAS_DRAFT = "form_has_draft"
    }
}
