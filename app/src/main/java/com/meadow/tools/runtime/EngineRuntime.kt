package com.meadow.tools.runtime

import com.meadow.tools.domain.AnswerPresentation
import com.meadow.tools.domain.EngineStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EngineUiState(
    val running: Boolean = false,
    val status: EngineStatus = EngineStatus.STOPPED,
    val answer: AnswerPresentation? = null,
    val note: String? = null
)

/** Process-wide observable state shared by EngineService, the workbench and the presenters. */
object EngineRuntime {
    private val _state = MutableStateFlow(EngineUiState())
    val state: StateFlow<EngineUiState> = _state.asStateFlow()

    private val _accessibilityConnected = MutableStateFlow(false)
    val accessibilityConnected: StateFlow<Boolean> = _accessibilityConnected.asStateFlow()

    fun update(transform: (EngineUiState) -> EngineUiState) {
        _state.value = transform(_state.value)
    }

    fun setAccessibilityConnected(connected: Boolean) {
        _accessibilityConnected.value = connected
    }
}
