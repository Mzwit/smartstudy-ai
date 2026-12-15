package com.smartstudy.ai.domain.srs

import com.smartstudy.ai.domain.model.MemoryStatus
import com.smartstudy.ai.domain.model.Rating
import kotlin.math.max
import kotlin.math.roundToLong

/** Memory state of one card, flashcard or question. Times are epoch milliseconds. */
data class ReviewState(
    val easeFactor: Double = SpacedRepetitionEngine.DEFAULT_EASE,
    val intervalDays: Double = 0.0,
    val repetitions: Int = 0,
    val lapses: Int = 0,
    val dueAtMillis: Long = 0L,
    val lastReviewedAtMillis: Long? = null,
    val lastLapseAtMillis: Long? = null,
)

/**
 * SM-2 variant with four buttons.
 *
 * - Again: repetitions reset, lapse counted, item returns in 10 minutes, ease -0.20.
 * - Difficult: interval grows slowly (x1.2, at least +1 day), ease -0.15.
 * - Good: classic SM-2 steps (1 day, 6 days, then interval x ease).
 * - Easy: Good's interval with a 1.3 bonus (4 days on first sight), ease +0.15.
 *
 * Ease never drops below 1.3. Pure Kotlin so it runs offline and in JVM tests.
 */
object SpacedRepetitionEngine {
    const val DEFAULT_EASE = 2.5
    const val MIN_EASE = 1.3
    const val MASTERED_INTERVAL_DAYS = 21.0
    const val RELEARN_DELAY_MILLIS = 10 * 60 * 1000L
    const val LAPSES_BEFORE_SIMPLER_EXPLANATION = 3
    private const val DAY_MILLIS = 24 * 60 * 60 * 1000L
    private const val RECENT_LAPSE_WINDOW_MILLIS = 7 * DAY_MILLIS
    private const val EASY_BONUS = 1.3
    private const val HARD_FACTOR = 1.2

    fun review(state: ReviewState, rating: Rating, nowMillis: Long): ReviewState {
        if (rating == Rating.AGAIN) {
            return state.copy(
                easeFactor = max(MIN_EASE, state.easeFactor - 0.20),
                intervalDays = 0.0,
                repetitions = 0,
                lapses = state.lapses + 1,
                dueAtMillis = nowMillis + RELEARN_DELAY_MILLIS,
                lastReviewedAtMillis = nowMillis,
                lastLapseAtMillis = nowMillis,
            )
        }

        val ease = when (rating) {
            Rating.DIFFICULT -> max(MIN_EASE, state.easeFactor - 0.15)
            Rating.EASY -> state.easeFactor + 0.15
            else -> state.easeFactor
        }
        val goodInterval = when (state.repetitions) {
            0 -> 1.0
            1 -> 6.0
            else -> state.intervalDays * state.easeFactor
        }
        val interval = when (rating) {
            Rating.DIFFICULT ->
                if (state.repetitions == 0) 1.0
                else max(state.intervalDays * HARD_FACTOR, state.intervalDays + 1.0)
            Rating.GOOD -> goodInterval
            Rating.EASY -> if (state.repetitions == 0) 4.0 else goodInterval * EASY_BONUS
            Rating.AGAIN -> error("handled above")
        }
        return state.copy(
            easeFactor = ease,
            intervalDays = interval,
            repetitions = state.repetitions + 1,
            dueAtMillis = nowMillis + (interval * DAY_MILLIS).roundToLong(),
            lastReviewedAtMillis = nowMillis,
        )
    }

    fun status(state: ReviewState, nowMillis: Long): MemoryStatus {
        val lastLapse = state.lastLapseAtMillis
        return when {
            state.lastReviewedAtMillis == null -> MemoryStatus.NEW
            lastLapse != null && nowMillis - lastLapse < RECENT_LAPSE_WINDOW_MILLIS -> MemoryStatus.NEEDS_REVISION
            state.repetitions < 2 -> MemoryStatus.LEARNING
            state.intervalDays < MASTERED_INTERVAL_DAYS -> MemoryStatus.UNDERSTOOD
            else -> MemoryStatus.MASTERED
        }
    }

    fun isDue(state: ReviewState, nowMillis: Long): Boolean = state.dueAtMillis <= nowMillis

    /** True when the tutor should re-explain the concept with simpler examples. */
    fun needsSimplerExplanation(state: ReviewState): Boolean =
        state.lapses >= LAPSES_BEFORE_SIMPLER_EXPLANATION
}
