package com.smartstudy.ai.data.repository

import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.dao.DayRow
import com.smartstudy.ai.data.local.dao.ModuleAccuracyRow
import com.smartstudy.ai.data.local.dao.TopicAccuracyRow
import com.smartstudy.ai.data.local.dao.TotalsRow
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.domain.model.DayActivity
import com.smartstudy.ai.domain.model.ModuleProgress
import com.smartstudy.ai.domain.model.ProgressSummary
import com.smartstudy.ai.domain.model.WeakTopic
import com.smartstudy.ai.domain.progress.Achievement
import com.smartstudy.ai.domain.progress.ProgressRules
import com.smartstudy.ai.domain.progress.StudyLevel
import com.smartstudy.ai.domain.repository.ProgressRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class ProgressRepositoryImpl @Inject constructor(
    private val db: SmartStudyDatabase,
    private val settings: AppSettings,
    private val clock: Clock,
    private val engage: com.smartstudy.ai.data.engage.EngagementStore,
) : ProgressRepository {

    private data class Activity(val totals: TotalsRow, val days: List<DayRow>, val modules: List<ModuleAccuracyRow>, val xp: Int)
    private data class Memory(val mastered: Int, val tracked: Int, val bank: Int, val distinct: Int, val weak: List<TopicAccuracyRow>)

    override fun observeSummary(): Flow<ProgressSummary> = settings.currentUserId.flatMapLatest { userId ->
        if (userId == null) return@flatMapLatest flowOf(empty())
        val today = LocalDate.now(clock).toEpochDay()
        val p = db.progressDao()
        val activity = combine(
            p.observeTotals(userId), p.observeDays(userId, today - 400), p.observeModuleAccuracy(userId), p.observeTotalXp(userId),
        ) { t, d, m, x -> Activity(t, d, m, x) }
        val weekAgoMillis = clock.millis() - 7L * 24 * 60 * 60 * 1000
        val memory = combine(
            db.revisionDao().observeMasteredCount(), db.revisionDao().observeTrackedCount(),
            db.examDao().observeBankSize(), db.examDao().observeDistinctAttempted(),
            db.challengeDao().observeTopicAccuracy(weekAgoMillis, 3),
        ) { mastered, tracked, bank, distinct, weak -> Memory(mastered, tracked, bank, distinct, weak) }

        combine(activity, memory, p.observeAchievementCodes(userId), engage.frozenDays) { a, m, stored, frozen ->
            val activeDays = a.days.filter { it.items > 0 }.map { it.day }.toSet()
            val streak = com.smartstudy.ai.domain.engage.Freezes.streak(activeDays, frozen, today)
            val readiness = ProgressRules.readinessScore(a.totals.attempted, a.totals.correct, m.mastered, m.tracked, m.distinct, m.bank)
            val earned = ProgressRules.earnedAchievements(a.totals.attempted, streak, 0, 0, readiness)
            val storedSet = stored.mapNotNull { code -> Achievement.entries.firstOrNull { it.name == code } }.toSet()
            ProgressSummary(
                questionsAttempted = a.totals.attempted,
                questionsCorrect = a.totals.correct,
                accuracyPercent = ProgressRules.percent(a.totals.correct, a.totals.attempted),
                streakDays = streak,
                secondsStudied = a.totals.seconds,
                itemsMastered = m.mastered,
                itemsTracked = m.tracked,
                readinessPercent = readiness,
                totalXp = a.xp,
                level = ProgressRules.levelFor(a.xp),
                modules = a.modules.map { ModuleProgress(it.name, ProgressRules.percent(it.correct, it.attempted), it.attempted, it.moduleId) },
                week = (6 downTo 0).map { back ->
                    val day = today - back
                    DayActivity(day, a.days.firstOrNull { it.day == day }?.items ?: 0)
                },
                unlocked = earned + storedSet,
                weakTopics = m.weak
                    .map { WeakTopic(it.topic, it.moduleCode, ProgressRules.percent(it.correct, it.attempted)) }
                    .filter { it.accuracyPercent < 70 },
            )
        }
    }

    private fun empty() = ProgressSummary(0, 0, 0, 0, 0, 0, 0, 0, 0, StudyLevel.BEGINNER, emptyList(), emptyList(), emptySet(), emptyList())
}
