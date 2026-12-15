package com.smartstudy.ai.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.domain.model.LearningSettings
import com.smartstudy.ai.domain.model.NewModule
import com.smartstudy.ai.domain.model.OnboardingInput
import com.smartstudy.ai.domain.repository.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalTime
import javax.inject.Inject

data class OnboardingState(
    val step: Int = 0,
    val name: String = "",
    val university: String = "",
    val faculty: String = "",
    val programme: String = "",
    val academicYear: String = "",
    val semester: String = "",
    val modules: List<NewModule> = emptyList(),
    val draftCode: String = "",
    val draftName: String = "",
    val draftProgramming: Boolean = false,
    val loadSample: Boolean = true,
    val settings: LearningSettings = LearningSettings(),
    val saving: Boolean = false,
    val error: String? = null,
) {
    val canContinue: Boolean get() = step != 0 || name.isNotBlank()
    val isLast: Boolean get() = step == STEP_COUNT - 1

    companion object { const val STEP_COUNT = 9 }
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(private val profiles: ProfileRepository) : ViewModel() {
    private val _state = MutableStateFlow(OnboardingState())
    val state: StateFlow<OnboardingState> = _state.asStateFlow()

    fun update(transform: (OnboardingState) -> OnboardingState) = _state.update { transform(it).copy(error = null) }
    fun updateSettings(transform: (LearningSettings) -> LearningSettings) = _state.update { it.copy(settings = transform(it.settings)) }

    fun addDraftModule() = _state.update { s ->
        val code = s.draftCode.trim().uppercase()
        when {
            code.isEmpty() || s.draftName.isBlank() -> s.copy(error = "Enter a code and a name")
            s.modules.any { it.code.equals(code, ignoreCase = true) } -> s.copy(error = "$code is already added")
            else -> s.copy(
                modules = s.modules + NewModule(code, s.draftName.trim(), s.draftProgramming),
                draftCode = "", draftName = "", draftProgramming = false, error = null,
            )
        }
    }

    fun removeModule(code: String) = _state.update { s -> s.copy(modules = s.modules.filterNot { it.code == code }) }

    fun back() = _state.update { it.copy(step = (it.step - 1).coerceAtLeast(0), error = null) }

    /** Continue or Skip: both move on; only step 1 (name) blocks. */
    fun next() {
        val s = _state.value
        if (!s.canContinue) { _state.update { it.copy(error = "Tell us what to call you") }; return }
        if (s.isLast) finish() else _state.update { it.copy(step = it.step + 1, error = null) }
    }

    fun shiftTime(which: TimeField, minutes: Long) = updateSettings { st ->
        fun LocalTime.shift() = plusMinutes(minutes)
        when (which) {
            TimeField.ACTIVE_START -> st.copy(activeStart = st.activeStart.shift().takeIf { it < st.activeEnd } ?: st.activeStart)
            TimeField.ACTIVE_END -> st.copy(activeEnd = st.activeEnd.shift().takeIf { it > st.activeStart } ?: st.activeEnd)
            TimeField.QUIET_START -> st.copy(quietStart = st.quietStart.shift())
            TimeField.QUIET_END -> st.copy(quietEnd = st.quietEnd.shift())
        }
    }

    private fun finish() {
        val s = _state.value
        // A half-typed module is kept rather than silently dropped.
        val modules = if (s.draftCode.isNotBlank() && s.draftName.isNotBlank())
            s.modules + NewModule(s.draftCode.trim().uppercase(), s.draftName.trim(), s.draftProgramming) else s.modules
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            runCatching {
                profiles.completeOnboarding(
                    OnboardingInput(s.name, s.university, s.faculty, s.programme, s.academicYear, s.semester,
                        modules, s.loadSample, s.settings),
                )
            }.onFailure { e -> _state.update { it.copy(saving = false, error = e.message ?: "Could not save. Try again.") } }
            // On success the root screen switches to the app as soon as the profile appears.
        }
    }
}

enum class TimeField { ACTIVE_START, ACTIVE_END, QUIET_START, QUIET_END }
