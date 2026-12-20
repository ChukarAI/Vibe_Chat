package com.vibelocal.app.ui.pals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vibelocal.app.AppContainer
import com.vibelocal.app.R
import com.vibelocal.app.VibeLocalApp
import com.vibelocal.app.core.ModelFile
import com.vibelocal.app.data.Pal
import com.vibelocal.app.data.PalStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PalsUiState(
    val pals: List<Pal> = emptyList(),
    /** Assistant new chats start with (AppPrefs.activeAssistantId). */
    val activeId: String? = null,
    val models: List<ModelFile> = emptyList(),
    val editing: Pal? = null,
)

class PalsViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(PalsUiState())
    val state: StateFlow<PalsUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val pals = container.pals.list()
            val active = pals.firstOrNull { it.id == container.prefs.activeAssistantId }
                ?: pals.firstOrNull()
            if (active != null && container.prefs.activeAssistantId != active.id) {
                container.prefs.activeAssistantId = active.id
            }
            _state.update {
                it.copy(
                    pals = pals,
                    activeId = active?.id,
                    models = container.repository.listModels(),
                )
            }
        }
    }

    /** Template for a new assistant: blank, or a roleplay partner. */
    enum class PalTemplate { ASSISTANT, ROLEPLAY }

    fun startCreate(template: PalTemplate = PalTemplate.ASSISTANT) {
        _state.update {
            it.copy(
                editing = Pal(
                    id = container.pals.newId(),
                    name = "",
                    description = "",
                    systemPrompt = when (template) {
                        PalTemplate.ASSISTANT -> ""
                        PalTemplate.ROLEPLAY -> ROLEPLAY_SYSTEM_PROMPT
                    },
                    defaultModelPath = null,
                    greeting = when (template) {
                        PalTemplate.ASSISTANT -> null
                        PalTemplate.ROLEPLAY -> container.appContext
                            .getString(R.string.pals_roleplay_greeting)
                    },
                    suggestedPrompts = when (template) {
                        PalTemplate.ASSISTANT -> emptyList()
                        PalTemplate.ROLEPLAY -> listOf(
                            R.string.pals_roleplay_prompt_pirate,
                            R.string.pals_roleplay_prompt_detective,
                            R.string.pals_roleplay_prompt_mentor,
                        ).map { container.appContext.getString(it) }
                    },
                    colorHex = PalStore.PALETTE.first(),
                ),
            )
        }
    }

    fun startEdit(pal: Pal) {
        _state.update { it.copy(editing = pal) }
    }

    fun cancelEdit() {
        _state.update { it.copy(editing = null) }
    }

    fun save(pal: Pal) {
        if (pal.name.isBlank()) return
        viewModelScope.launch {
            container.pals.save(pal)
            _state.update { it.copy(editing = null) }
            refresh()
        }
    }

    /** Makes [pal] the assistant new chats start with. */
    fun setActive(pal: Pal) {
        container.prefs.activeAssistantId = pal.id
        _state.update { it.copy(activeId = pal.id) }
    }

    /** Copies [pal] under a new id ("<name> copy"), same personality. */
    fun duplicate(pal: Pal, copyName: String) {
        viewModelScope.launch {
            container.pals.save(pal.copy(id = container.pals.newId(), name = copyName))
            refresh()
        }
    }

    fun delete(pal: Pal) {
        viewModelScope.launch {
            container.pals.delete(pal.id)
            if (container.prefs.activeAssistantId == pal.id) {
                container.prefs.activeAssistantId = null
            }
            refresh()
        }
    }

    companion object {
        /** Seeded system prompt for a roleplay partner. */
        const val ROLEPLAY_SYSTEM_PROMPT =
            "You are a roleplay partner. Stay in character as the character the user " +
                "describes, keep replies vivid and in the moment, and never break " +
                "character unless the user asks you to."
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as VibeLocalApp
                PalsViewModel(app.container)
            }
        }
    }
}
