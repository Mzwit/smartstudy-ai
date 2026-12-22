package com.smartstudy.ai.data.engage

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.entity.XpTransactionEntity
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.domain.engage.Chapter
import com.smartstudy.ai.domain.engage.Combos
import com.smartstudy.ai.domain.engage.Counter
import com.smartstudy.ai.domain.engage.Fact
import com.smartstudy.ai.domain.engage.Freezes
import com.smartstudy.ai.domain.engage.Games
import com.smartstudy.ai.domain.engage.Lessons
import com.smartstudy.ai.domain.engage.Quest
import com.smartstudy.ai.domain.engage.QuestKind
import com.smartstudy.ai.domain.engage.Quests
import com.smartstudy.ai.domain.model.CardKind
import com.smartstudy.ai.domain.progress.ProgressRules
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Moments worth celebrating. The app shell shows each one (pop-up, confetti, sound, vibration). */
sealed interface Celebration {
    data class Xp(val amount: Int, val label: String) : Celebration
    data class Combo(val inARow: Int, val bonusXp: Int) : Celebration
    data class QuestDone(val title: String, val emoji: String, val xp: Int) : Celebration
    data class AllQuestsDone(val bonusXp: Int) : Celebration
    data class LevelUp(val level: String) : Celebration
    data class Badge(val title: String) : Celebration
    data object ChallengeDone : Celebration
    data class LessonDone(val chapter: String) : Celebration
    data class FreezeEarned(val held: Int) : Celebration
    data class FreezeUsed(val left: Int) : Celebration
    data class GameOver(val game: String, val points: Int, val best: Boolean) : Celebration
}

/** One app-wide feed of celebrations; any screen or repository can post to it. */
object Celebrations {
    private val flow = MutableSharedFlow<Celebration>(extraBufferCapacity = 32)
    val events: SharedFlow<Celebration> = flow.asSharedFlow()
    fun post(c: Celebration) { flow.tryEmit(c) }
}

private val Context.engageStore: DataStore<Preferences> by preferencesDataStore(name = "engagement")

data class EngagePrefs(
    val sound: Boolean = true, val haptics: Boolean = true, val voiceRate: Float = 1f,
    val handsFree: Boolean = true, val lessonsPerDay: Int = Lessons.MIN_PER_DAY,
)

data class LessonPosition(val documentId: String, val part: Int)

/** Small per-device store for quests, freezes, best scores and lesson progress. */
@Singleton
class EngagementStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val data get() = context.engageStore.data
    private fun counterKey(day: Long, c: Counter) = intPreferencesKey("c_${day}_${c.name}")
    private fun rewardedKey(day: Long) = stringSetPreferencesKey("rq_$day")
    private fun planKey(day: Long) = stringPreferencesKey("lp_$day")
    private val freezes = intPreferencesKey("freezes")
    private val frozen = stringSetPreferencesKey("frozen_days")
    private val earnedOn = stringSetPreferencesKey("freeze_earned_days")
    private val taught = stringSetPreferencesKey("taught")
    private val position = stringPreferencesKey("lesson_pos")
    private fun bestKey(game: String) = intPreferencesKey("best_$game")
    private object P {
        val sound = booleanPreferencesKey("sound"); val haptics = booleanPreferencesKey("haptics")
        val rate = floatPreferencesKey("voice_rate"); val handsFree = booleanPreferencesKey("hands_free")
        val perDay = intPreferencesKey("lessons_per_day")
    }

    val prefs: Flow<EngagePrefs> = data.map { p ->
        EngagePrefs(p[P.sound] ?: true, p[P.haptics] ?: true, p[P.rate] ?: 1f, p[P.handsFree] ?: true,
            maxOf(Lessons.MIN_PER_DAY, p[P.perDay] ?: Lessons.MIN_PER_DAY))
    }
    suspend fun setPrefs(t: (EngagePrefs) -> EngagePrefs) {
        val n = t(prefs.first())
        context.engageStore.edit { it[P.sound] = n.sound; it[P.haptics] = n.haptics; it[P.rate] = n.voiceRate.coerceIn(0.6f, 1.6f)
            it[P.handsFree] = n.handsFree; it[P.perDay] = n.lessonsPerDay.coerceIn(Lessons.MIN_PER_DAY, 6) }
    }

    fun counters(day: Long): Flow<Map<Counter, Int>> = data.map { p -> Counter.entries.associateWith { p[counterKey(day, it)] ?: 0 } }
    suspend fun add(day: Long, c: Counter, amount: Int) = context.engageStore.edit { it[counterKey(day, c)] = (it[counterKey(day, c)] ?: 0) + amount }
    suspend fun raise(day: Long, c: Counter, value: Int) = context.engageStore.edit { if ((it[counterKey(day, c)] ?: 0) < value) it[counterKey(day, c)] = value }
    fun rewarded(day: Long): Flow<Set<String>> = data.map { it[rewardedKey(day)] ?: emptySet() }
    suspend fun markRewarded(day: Long, id: String) = context.engageStore.edit { it[rewardedKey(day)] = (it[rewardedKey(day)] ?: emptySet()) + id }

    val freezesHeld: Flow<Int> = data.map { it[freezes] ?: 0 }
    val frozenDays: Flow<Set<Long>> = data.map { p -> (p[frozen] ?: emptySet()).mapNotNull { it.toLongOrNull() }.toSet() }
    suspend fun useFreeze(day: Long) = context.engageStore.edit { it[freezes] = ((it[freezes] ?: 0) - 1).coerceAtLeast(0); it[frozen] = (it[frozen] ?: emptySet()) + day.toString() }
    suspend fun earnFreeze(day: Long): Boolean {
        var earned = false
        context.engageStore.edit {
            val days = it[earnedOn] ?: emptySet()
            if (day.toString() !in days && (it[freezes] ?: 0) < Freezes.MAX) { it[freezes] = (it[freezes] ?: 0) + 1; it[earnedOn] = days + day.toString(); earned = true }
        }
        return earned
    }

    suspend fun best(game: String): Int = data.first()[bestKey(game)] ?: 0
    val bests: Flow<Map<String, Int>> = data.map { p -> GAME_IDS.associateWith { p[bestKey(it)] ?: 0 } }
    suspend fun setBest(game: String, points: Int) = context.engageStore.edit { if ((it[bestKey(game)] ?: 0) < points) it[bestKey(game)] = points }

    val taughtIds: Flow<Set<String>> = data.map { it[taught] ?: emptySet() }
    suspend fun markTaught(id: String) = context.engageStore.edit { it[taught] = (it[taught] ?: emptySet()) + id; it.remove(position) }
    fun plan(day: Long): Flow<List<String>?> = data.map { p -> p[planKey(day)]?.split(',')?.filter { it.isNotBlank() } }
    suspend fun setPlan(day: Long, ids: List<String>) = context.engageStore.edit { it[planKey(day)] = ids.joinToString(",") }
    val lessonPosition: Flow<LessonPosition?> = data.map { p -> p[position]?.split('|')?.takeIf { it.size == 2 }?.let { LessonPosition(it[0], it[1].toIntOrNull() ?: 0) } }
    suspend fun setPosition(id: String, part: Int) = context.engageStore.edit { it[position] = "$id|$part" }

    companion object { val GAME_IDS = listOf("speed", "match", "truefalse") }
}

data class TodayQuests(val quests: List<Quest>, val allDone: Boolean)

/**
 * Turns study activity into quest progress, XP and celebrations. Screens call it after the
 * existing repositories have saved the activity itself.
 */
@Singleton
class EngagementTracker @Inject constructor(
    private val db: SmartStudyDatabase,
    private val settings: AppSettings,
    private val store: EngagementStore,
    private val clock: Clock,
) {
    private val lock = Mutex()
    private fun today() = LocalDate.now(clock).toEpochDay()

    suspend fun cardReviewed(xp: Int) { Celebrations.post(Celebration.Xp(xp, "Card revised")); record(Counter.CARDS_REVIEWED, 1) }

    suspend fun answered(correct: Boolean, xp: Int, combo: Int) {
        if (xp > 0) Celebrations.post(Celebration.Xp(xp, if (correct) "Correct" else "Partly right"))
        record(Counter.QUESTIONS_ANSWERED, 1)
        if (correct) record(Counter.CORRECT_ANSWERS, 1)
        if (combo > 0) store.raise(today(), Counter.BEST_COMBO, combo)
        val bonus = Combos.bonusAt(combo)
        if (bonus > 0) { award(bonus, "COMBO", null); Celebrations.post(Celebration.Combo(combo, bonus)) }
        checkQuests()
    }

    suspend fun challengeCompleted() { Celebrations.post(Celebration.ChallengeDone); record(Counter.CHALLENGE_DONE, 1) }

    suspend fun gamePlayed(game: String, points: Int) {
        val best = points > store.best(game)
        store.setBest(game, points)
        award(Games.xpFor(points), "GAME", game)
        Celebrations.post(Celebration.GameOver(game, points, best && points > 0))
        store.add(today(), Counter.GAME_POINTS, points)
        record(Counter.GAMES_PLAYED, 1)
    }

    suspend fun lessonFinished(documentId: String, chapter: String) {
        if (documentId in store.taughtIds.first()) return
        store.markTaught(documentId)
        award(30, "LESSON", documentId)
        Celebrations.post(Celebration.LessonDone(chapter))
        record(Counter.LESSONS_DONE, 1)
    }

    private suspend fun record(c: Counter, amount: Int) {
        if (amount > 0) store.add(today(), c, amount)
        checkQuests()
    }

    /** Rewards quests completed since the last check, then the all-done bonus. */
    private suspend fun checkQuests() = lock.withLock {
        val day = today(); val q = questsFor(day)
        val rewarded = store.rewarded(day).first()
        for (quest in q.quests.filter { it.done && it.kind.name !in rewarded }) {
            store.markRewarded(day, quest.kind.name)
            award(Quests.XP_PER_QUEST, "QUEST", quest.kind.name)
            Celebrations.post(Celebration.QuestDone(quest.kind.title, quest.kind.emoji, Quests.XP_PER_QUEST))
        }
        if (q.allDone && "ALL" !in rewarded) {
            store.markRewarded(day, "ALL")
            award(Quests.XP_ALL_DONE_BONUS, "QUESTS_ALL", null)
            Celebrations.post(Celebration.AllQuestsDone(Quests.XP_ALL_DONE_BONUS))
        }
    }

    private suspend fun questsFor(day: Long): TodayQuests {
        val kinds = Quests.forDay(day, hasChapters())
        val quests = Quests.progress(kinds, store.counters(day).first())
        return TodayQuests(quests, quests.all { it.done })
    }

    fun observeQuests(): Flow<TodayQuests> {
        val day = today()
        return store.counters(day).map { counters ->
            val quests = Quests.progress(Quests.forDay(day, hasChapters()), counters)
            TodayQuests(quests, quests.all { it.done })
        }
    }

    private suspend fun hasChapters(): Boolean {
        val taught = store.taughtIds.first()
        return db.documentDao().lessonDocuments().any { it.id !in taught }
    }

    /** XP with a level-up check. */
    suspend fun award(amount: Int, reason: String, ref: String?) {
        if (amount <= 0) return
        val userId = settings.currentUserId.first() ?: return
        val dao = db.progressDao()
        val before = dao.observeTotalXp(userId).first()
        dao.insertXp(XpTransactionEntity(UUID.randomUUID().toString(), userId, amount, reason, ref, clock.millis()))
        val a = ProgressRules.levelFor(before); val b = ProgressRules.levelFor(before + amount)
        if (b != a) Celebrations.post(Celebration.LevelUp(b.title))
    }

    /** Once a day: use a freeze for a missed yesterday, and earn one at every 7-day streak. */
    suspend fun dailyCheck() = lock.withLock {
        val userId = settings.currentUserId.first() ?: return@withLock
        val day = today()
        val active = db.progressDao().observeDays(userId, day - 60).first().filter { it.items > 0 }.map { it.day }.toSet()
        val frozen = store.frozenDays.first()
        Freezes.dayToFreeze(active, frozen, day, store.freezesHeld.first())?.let {
            store.useFreeze(it); Celebrations.post(Celebration.FreezeUsed(store.freezesHeld.first()))
        }
        val streak = Freezes.streak(active, store.frozenDays.first(), day)
        if (day in active && Freezes.earnsFreeze(streak, store.freezesHeld.first()) && store.earnFreeze(day)) {
            Celebrations.post(Celebration.FreezeEarned(store.freezesHeld.first()))
        }
    }

    // ---- Games ----
    suspend fun facts(moduleId: String? = null): List<Fact> = db.learningCardDao().forGames(moduleId).mapNotNull { c ->
        val term = Games.termOf(c.question) ?: if (c.kind == CardKind.DEFINITION) c.question.trimEnd('?', '.') else null
        term?.let { Fact(c.id, it, c.answer, c.moduleId) }
    }

    // ---- Voice lessons ----
    suspend fun chapters(): List<Pair<Chapter, com.smartstudy.ai.data.local.dao.LessonDocRow>> {
        val docs = db.documentDao().lessonDocuments()
        val order = docs.map { it.moduleId to it.moduleCreated }.distinct().sortedBy { it.second }.mapIndexed { i, p -> p.first to i }.toMap()
        return docs.map { Chapter(it.id, it.moduleId, it.name, order[it.moduleId] ?: 0) to it }
    }

    /** Today's chapters (fixed once chosen), at least two. */
    suspend fun todaysPlan(): List<String> {
        val day = today()
        store.plan(day).first()?.takeIf { it.isNotEmpty() }?.let { return it }
        val perDay = store.prefs.first().lessonsPerDay
        val ids = Lessons.plan(chapters().map { it.first }, store.taughtIds.first(), perDay).map { it.id }
        if (ids.isNotEmpty()) store.setPlan(day, ids)
        return ids
    }

    suspend fun addChapterToday(): Boolean {
        val day = today(); val ids = todaysPlan()
        val next = Lessons.queue(chapters().map { it.first }, store.taughtIds.first()).firstOrNull { it.id !in ids } ?: return false
        store.setPlan(day, ids + next.id); return true
    }
}

/** Short sounds and vibrations, switched off in Settings. Uses the system tone generator: no audio files. */
@Singleton
class Juice @Inject constructor(@ApplicationContext private val context: Context, private val store: EngagementStore) {
    private val tones by lazy { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60) }.getOrNull() }
    private val vibrator: Vibrator? by lazy { findVibrator() }

    @Suppress("DEPRECATION")
    private fun findVibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        else context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    enum class Kind { TAP, GOOD, BAD, BIG }

    suspend fun play(kind: Kind) {
        val p = store.prefs.first()
        if (p.sound) runCatching {
            when (kind) {
                Kind.TAP -> tones?.startTone(ToneGenerator.TONE_PROP_BEEP, 40)
                Kind.GOOD -> tones?.startTone(ToneGenerator.TONE_PROP_ACK, 120)
                Kind.BAD -> tones?.startTone(ToneGenerator.TONE_PROP_NACK, 160)
                Kind.BIG -> tones?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 300)
            }
        }
        if (p.haptics) runCatching {
            val v = vibrator ?: return@runCatching
            val effect = when (kind) {
                Kind.TAP -> VibrationEffect.createOneShot(15, VibrationEffect.DEFAULT_AMPLITUDE)
                Kind.GOOD -> VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE)
                Kind.BAD -> VibrationEffect.createWaveform(longArrayOf(0, 40, 60, 40), -1)
                Kind.BIG -> VibrationEffect.createWaveform(longArrayOf(0, 60, 80, 60, 80, 120), -1)
            }
            v.vibrate(effect)
        }
    }
}
