package com.smartstudy.ai.work

import android.content.Context
import android.provider.Settings
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.entity.NotificationLogEntity
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.domain.model.ChallengeItemStatus
import com.smartstudy.ai.domain.repository.ChallengeRepository
import com.smartstudy.ai.domain.repository.ProfileRepository
import com.smartstudy.ai.domain.repository.ProgressRepository
import com.smartstudy.ai.domain.repository.StudyRepository
import com.smartstudy.ai.domain.schedule.LearningDayPlanner
import com.smartstudy.ai.domain.schedule.LearningWindow
import com.smartstudy.ai.notifications.Channels
import com.smartstudy.ai.notifications.FloatingCard
import com.smartstudy.ai.notifications.Notifier
import com.smartstudy.ai.widget.WidgetUpdater
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit

object Scheduler {
    /** Safe to call often (app start, boot, time-zone change, settings change). */
    fun start(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork("plan-day", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<PlanDayWorker>(24, TimeUnit.HOURS).build())
        replan(context)
        wm.enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build()).build())
    }

    fun replan(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork("plan-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<PlanDayWorker>().build())
    }

    fun syncNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork("sync-now", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    fun cancelAll(context: Context) = WorkManager.getInstance(context).cancelAllWork()
}

/**
 * Plans today's learning moments. WorkManager runs each one *around* its time (Android may
 * delay it to save battery); the app never promises an exact minute.
 */
@HiltWorker
class PlanDayWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val profiles: ProfileRepository,
    private val settings: AppSettings,
    private val clock: Clock,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (settings.currentUserId.first() == null) return Result.success()
        Channels.create(context)
        val s = profiles.observeSettings().first()
        val window = runCatching { LearningWindow(s.activeStart, s.activeEnd, s.quietStart, s.quietEnd, s.notificationsPerDay) }.getOrNull()
            ?: return Result.success()
        val now = LocalDateTime.now(clock)
        val wm = WorkManager.getInstance(context)
        for (day in listOf(now.toLocalDate(), now.toLocalDate().plusDays(1))) {
            val slots = LearningDayPlanner.plan(day, window)
            slots.forEachIndexed { i, slot -> schedule(wm, "card-$day-$i", LearningMomentWorker.CARD, slot.time, now) }
            // Challenge announcement at the first slot from 08:00; streak nudge an hour before the window ends.
            slots.firstOrNull { it.time.toLocalTime() >= LocalTime.of(8, 0) }?.let {
                schedule(wm, "challenge-$day", LearningMomentWorker.CHALLENGE, it.time.minusMinutes(5), now)
            }
            if (settings.device.first().streakReminders) {
                val t = LocalDateTime.of(day, s.activeEnd.minusHours(1))
                if (!LearningDayPlanner.isQuiet(t.toLocalTime(), window)) schedule(wm, "streak-$day", LearningMomentWorker.STREAK, t, now)
            }
        }
        com.smartstudy.ai.widget.WidgetUpdater.update(context)
        return Result.success()
    }

    private fun schedule(wm: WorkManager, name: String, kind: String, at: LocalDateTime, now: LocalDateTime) {
        if (!at.isAfter(now)) return
        val delay = Duration.between(now, at).toMillis()
        wm.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<LearningMomentWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setInputData(Data.Builder().putString(LearningMomentWorker.KIND, kind).putString(LearningMomentWorker.NAME, name)
                    .putLong(LearningMomentWorker.AT, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()).build())
                .build())
    }
}

@HiltWorker
class LearningMomentWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val db: SmartStudyDatabase,
    private val study: StudyRepository,
    private val challenges: ChallengeRepository,
    private val progress: ProgressRepository,
    private val profiles: ProfileRepository,
    private val settings: AppSettings,
    private val clock: Clock,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (settings.currentUserId.first() == null) return Result.success()
        val kind = inputData.getString(KIND) ?: return Result.success()
        val name = inputData.getString(NAME) ?: return Result.success()
        val log = db.notificationLogDao()
        // Unique work name = one notification per planned slot, even if WorkManager runs it twice.
        if (log.insert(NotificationLogEntity(UUID.randomUUID().toString(), name, null, null, kind, inputData.getLong(AT, clock.millis()), null, null)) == -1L) {
            return Result.success()
        }
        val s = profiles.observeSettings().first()
        val window = LearningWindow(s.activeStart, s.activeEnd, s.quietStart, s.quietEnd, s.notificationsPerDay)
        val now = LocalTime.now(clock)
        if (LearningDayPlanner.isQuiet(now, window) || now !in s.activeStart..s.activeEnd) {
            log.setAction(name, "SKIPPED_QUIET"); return Result.success()
        }
        if (Notifier.shouldStayQuiet(context)) {
            // Busy (call, meeting, Do Not Disturb): try once more in 20 minutes, then let it go.
            if (!name.endsWith("-later")) {
                WorkManager.getInstance(context).enqueueUniqueWork("$name-later", ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<LearningMomentWorker>().setInitialDelay(20, TimeUnit.MINUTES)
                        .setInputData(Data.Builder().putString(KIND, kind).putString(NAME, "$name-later").putLong(AT, clock.millis()).build()).build())
            }
            log.setAction(name, "DEFERRED_BUSY"); return Result.success()
        }
        val startOfDay = LocalDate.now(clock).atStartOfDay(clock.zone).toInstant().toEpochMilli()
        if (kind == CARD && log.shownSince(startOfDay) >= s.notificationsPerDay + 2) { log.setAction(name, "SKIPPED_CAP"); return Result.success() }

        val notifId = name.hashCode()
        when (kind) {
            CARD -> {
                val card = study.dueCards(1).firstOrNull()
                if (card == null) { log.setAction(name, "NOTHING_DUE"); return Result.success() }
                val floating = s.floatingCardsEnabled && Settings.canDrawOverlays(context)
                if (floating) FloatingCard.show(context, card) else Notifier.postCardQuestion(context, card, notifId)
                log.markShown(name, clock.millis(), "LEARNING_CARD", card.id)
            }
            CHALLENGE -> {
                runCatching { challenges.ensureTodayChallenge() }
                val today = challenges.observeTodayChallenge().first()
                val left = today?.questions?.count { it.status != ChallengeItemStatus.ANSWERED } ?: 0
                if (left > 0) {
                    Notifier.postSimple(context, Channels.CHALLENGE, notifId, "Your daily challenge is waiting",
                        "$left questions, about ${left * 90 / 60} minutes. One at a time.", Notifier.OPEN_CHALLENGE)
                    log.markShown(name, clock.millis(), "CHALLENGE", today?.challengeId)
                }
            }
            STREAK -> {
                val summary = progress.observeSummary().first()
                val userId = settings.requireUserId()
                if (db.insightDao().activeOn(userId, LocalDate.now(clock).toEpochDay()) == 0) {
                    val text = if (summary.streakDays > 0) "Your ${summary.streakDays}-day streak is still alive. One card takes a minute."
                    else "You have five minutes. Let's learn something new."
                    Notifier.postSimple(context, Channels.STREAK, notifId, "Quick study break?", text, Notifier.OPEN_REVISION)
                    log.markShown(name, clock.millis(), "STREAK", null)
                }
            }
        }
        return Result.success()
    }

    companion object {
        const val KIND = "kind"; const val NAME = "name"; const val AT = "at"
        const val CARD = "CARD"; const val CHALLENGE = "CHALLENGE"; const val STREAK = "STREAK"
    }
}
