package com.smartstudy.ai.data.repository

import android.content.Context
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.entity.AchievementEntity
import com.smartstudy.ai.data.local.entity.XpTransactionEntity
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.domain.progress.ProgressRules
import com.smartstudy.ai.domain.progress.XpRules
import com.smartstudy.ai.notifications.Channels
import com.smartstudy.ai.notifications.Notifier
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Stores newly earned achievements and the weekly streak bonus, and tells the student once. */
@Singleton
class AchievementRecorder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: SmartStudyDatabase,
    private val settings: AppSettings,
    private val clock: Clock,
) {
    suspend fun check() {
        val userId = settings.currentUserId.first() ?: return
        val insight = db.insightDao()
        val today = LocalDate.now(clock).toEpochDay()
        val days = db.progressDao().observeDays(userId, today - 60).first().filter { it.items > 0 }.map { it.day }.toSet()
        val streak = ProgressRules.currentStreak(days, today)
        val now = clock.millis()

        // Streak bonus once per completed week of streak; the fixed id makes a second insert fail harmlessly.
        if (streak > 0 && streak % 7 == 0) {
            runCatching {
                db.progressDao().insertXp(XpTransactionEntity("streak-$today-$userId", userId, XpRules.STREAK_BONUS_PER_WEEK, "STREAK_BONUS", null, now))
            }
        }

        val earned = ProgressRules.earnedAchievements(
            questionsAnswered = insight.answeredCount(),
            streak = streak,
            definitionsMastered = insight.definitionsMastered(),
            codingCorrect = insight.codingCorrect(),
            readiness = 0, // readiness achievement is checked by the Progress screen's live score
        )
        val have = db.progressDao().observeAchievementCodes(userId).first().toSet()
        for (a in earned.filter { it.name !in have }) {
            db.progressDao().insertAchievement(AchievementEntity(UUID.randomUUID().toString(), userId, a.name, now))
            Notifier.postSimple(context, Channels.PROGRESS, a.name.hashCode(), "Achievement unlocked: ${a.title}", "Nice work. Keep it going.", Notifier.OPEN_REVISION)
            com.smartstudy.ai.data.engage.Celebrations.post(com.smartstudy.ai.data.engage.Celebration.Badge(a.title))
        }
    }

    /** Called by the Progress screen when the live readiness score crosses 80%. */
    suspend fun recordExamReady() {
        val userId = settings.currentUserId.first() ?: return
        db.progressDao().insertAchievement(AchievementEntity(UUID.randomUUID().toString(), userId, "EXAMINATION_READY", clock.millis()))
    }
}
