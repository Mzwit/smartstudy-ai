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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import javax.inject.Inject

data class HomeExtras(
    val quests: List<com.smartstudy.ai.domain.engage.Quest> = emptyList(),
    val questsAllDone: Boolean = false,
    val freezes: Int = 0,
    val lessonsDone: Int = 0,
    val lessonsPlanned: Int = 0,
    val gameTerms: Int = 0,
)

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
    private val tracker: com.smartstudy.ai.data.engage.EngagementTracker,
    private val engage: com.smartstudy.ai.data.engage.EngagementStore,
) : ViewModel() {

    private val lessonsToday = kotlinx.coroutines.flow.MutableStateFlow(0 to 0)
    private val gameTerms = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Quests, streak freezes, voice lessons and games for the Home cards. */
    val extras: StateFlow<HomeExtras> = combine(tracker.observeQuests(), engage.freezesHeld, lessonsToday, gameTerms) { q, f, l, g ->
        HomeExtras(q.quests, q.allDone, f, l.first, l.second, g)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeExtras())

    fun refreshExtras() = viewModelScope.launch {
        runCatching { tracker.dailyCheck() }
        runCatching {
            val plan = tracker.todaysPlan(); val taught = engage.taughtIds.first()
            lessonsToday.value = plan.count { it in taught } to plan.size
            gameTerms.value = com.smartstudy.ai.domain.engage.Games.playable(tracker.facts()).size
        }
    }

    init {
        refreshExtras()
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
