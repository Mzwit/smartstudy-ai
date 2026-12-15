package com.smartstudy.ai.domain.schedule

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.random.Random

/** Student-configurable window for learning notifications. */
data class LearningWindow(
    val activeStart: LocalTime,
    val activeEnd: LocalTime,
    val quietStart: LocalTime,
    val quietEnd: LocalTime,
    val interactionsPerDay: Int,
) {
    init {
        require(activeStart < activeEnd) { "Active hours must start before they end" }
        require(interactionsPerDay in MIN_PER_DAY..MAX_PER_DAY) { "Between $MIN_PER_DAY and $MAX_PER_DAY a day" }
    }

    companion object {
        const val MIN_PER_DAY = 1
        const val MAX_PER_DAY = 16
        val DEFAULT = LearningWindow(
            activeStart = LocalTime.of(7, 0),
            activeEnd = LocalTime.of(21, 30),
            quietStart = LocalTime.of(22, 0),
            quietEnd = LocalTime.of(6, 30),
            interactionsPerDay = 10,
        )
    }
}

enum class DayBand { MORNING, MIDDAY, AFTERNOON, EVENING }

data class LearningSlot(val time: LocalDateTime, val band: DayBand)

/**
 * Spreads the day's learning moments evenly over the allowed minutes (active hours minus
 * quiet hours, which may wrap past midnight), with a small seeded jitter so cards do not
 * arrive at the same minute every day. WorkManager may still deliver them later than planned.
 */
object LearningDayPlanner {
    const val MIN_GAP_MINUTES = 20
    private const val MAX_JITTER_MINUTES = 20

    fun plan(date: LocalDate, window: LearningWindow, seed: Long = date.toEpochDay()): List<LearningSlot> {
        val allowed = allowedMinutes(window)
        if (allowed.isEmpty()) return emptyList()
        val count = minOf(window.interactionsPerDay, maxSlots(allowed.size))
        val segment = allowed.size.toDouble() / count
        // Neighbouring centres are `segment` apart; keeping jitter under (segment - gap) / 2
        // guarantees no two picks land closer than MIN_GAP_MINUTES, so none are dropped.
        val jitterRange = minOf(MAX_JITTER_MINUTES, ((segment - MIN_GAP_MINUTES) / 2).toInt()).coerceAtLeast(0)
        val random = Random(seed)

        val picked = ArrayList<Int>()
        for (i in 0 until count) {
            val centre = ((i + 0.5) * segment).toInt()
            val jitter = if (jitterRange > 0) random.nextInt(-jitterRange, jitterRange + 1) else 0
            val index = (centre + jitter).coerceIn(0, allowed.lastIndex)
            val minute = allowed[index]
            if (picked.none { kotlin.math.abs(it - minute) < MIN_GAP_MINUTES }) picked += minute
        }
        return picked.sorted().map { m ->
            val time = LocalTime.of(m / 60, m % 60)
            LearningSlot(LocalDateTime.of(date, time), bandOf(time))
        }
    }

    /** Minutes of the day (0..1439) inside active hours and outside quiet hours. */
    fun allowedMinutes(window: LearningWindow): List<Int> {
        val start = window.activeStart.toSecondOfDay() / 60
        val end = window.activeEnd.toSecondOfDay() / 60
        return (start until end).filterNot { isQuiet(it, window) }
    }

    fun isQuiet(minuteOfDay: Int, window: LearningWindow): Boolean {
        val qs = window.quietStart.toSecondOfDay() / 60
        val qe = window.quietEnd.toSecondOfDay() / 60
        return when {
            qs == qe -> false
            qs < qe -> minuteOfDay in qs until qe
            else -> minuteOfDay >= qs || minuteOfDay < qe // wraps midnight
        }
    }

    fun isQuiet(time: LocalTime, window: LearningWindow): Boolean =
        isQuiet(time.toSecondOfDay() / 60, window)

    fun bandOf(time: LocalTime): DayBand = when {
        time.hour < 11 -> DayBand.MORNING
        time.hour < 14 -> DayBand.MIDDAY
        time.hour < 18 -> DayBand.AFTERNOON
        else -> DayBand.EVENING
    }

    private fun maxSlots(allowedMinutes: Int) = maxOf(1, allowedMinutes / MIN_GAP_MINUTES)
}
