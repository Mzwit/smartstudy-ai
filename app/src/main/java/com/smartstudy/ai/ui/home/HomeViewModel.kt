package com.smartstudy.ai.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.domain.model.LearningSettings
import com.smartstudy.ai.domain.model.ModuleSummary
import com.smartstudy.ai.domain.model.ProgressSummary
import com.smartstudy.ai.domain.model.TodayChallenge
import com.smartstudy.ai.domain.model.UserProfile
import com.smartstudy.ai.domain.repository.ChallengeRepository
import com.smartstudy.ai.domain.repository.ProfileRepository
import com.smartstudy.ai.domain.repository.ProgressRepository
import com.smartstudy.ai.domain.repository.StudyRepository
import com.smartstudy.ai.domain.schedule.LearningDayPlanner
import com.smartstudy.ai.domain.schedule.LearningWindow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import javax.inject.Inject

data class HomeState(
    val loading: Boolean = true,
    val name: String = "",
    val greeting: String = "Hello",
    val today: LocalDate = LocalDate.now(),
    val challenge: TodayChallenge? = null,
    val dueCards: Int = 0,
    val nextCardTime: LocalTime? = null,
    val recentModules: List<ModuleSummary> = emptyList(),
    val progress: ProgressSummary? = null,
    val catchUp: Int = 0,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    profiles: ProfileRepository,
    study: StudyRepository,
    private val challenges: ChallengeRepository,
    progress: ProgressRepository,
    private val clock: Clock,
) : ViewModel() {

    init {
        // Build (or top up) today's challenge so Home shows real progress.
        viewModelScope.launch { runCatching { challenges.ensureTodayChallenge() } }
    }

    private val head = combine(profiles.observeProfile(), profiles.observeSettings(), study.observeDueCardCount()) { p, s, d -> Triple(p, s, d) }

    val state: StateFlow<HomeState> = combine(
        head, challenges.observeTodayChallenge(), study.observeModules(), progress.observeSummary(), challenges.observeCatchUp(),
    ) { (profile, settings, due), challenge, modules, summary, catchUp ->
        build(profile, settings, due, challenge, modules, summary).copy(catchUp = catchUp.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    private fun build(
        profile: UserProfile?, settings: LearningSettings, due: Int, challenge: TodayChallenge?,
        modules: List<ModuleSummary>, summary: ProgressSummary,
    ): HomeState {
        val now = LocalDateTime.now(clock)
        return HomeState(
            loading = false,
            name = profile?.displayName.orEmpty(),
            greeting = when (now.hour) { in 5..11 -> "Good morning"; in 12..17 -> "Good afternoon"; else -> "Good evening" },
            today = now.toLocalDate(),
            challenge = challenge,
            dueCards = due,
            nextCardTime = nextSlot(settings, now),
            recentModules = modules.take(3),
            progress = summary,
        )
    }

    /** The next planned learning moment today (or tomorrow's first). */
    private fun nextSlot(s: LearningSettings, now: LocalDateTime): LocalTime? = runCatching {
        val window = LearningWindow(s.activeStart, s.activeEnd, s.quietStart, s.quietEnd, s.notificationsPerDay)
        val todaySlots = LearningDayPlanner.plan(now.toLocalDate(), window)
        (todaySlots.firstOrNull { it.time.isAfter(now) } ?: LearningDayPlanner.plan(now.toLocalDate().plusDays(1), window).firstOrNull())
            ?.time?.toLocalTime()
    }.getOrNull()
}
