package com.smartstudy.ai.domain

import com.smartstudy.ai.domain.schedule.DayBand
import com.smartstudy.ai.domain.schedule.LearningDayPlanner
import com.smartstudy.ai.domain.schedule.LearningWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

class LearningDayPlannerTest {
    private val date = LocalDate.of(2026, 12, 15)

    @Test fun defaultWindowGivesTenSlotsInsideActiveHours() {
        val slots = LearningDayPlanner.plan(date, LearningWindow.DEFAULT)
        assertEquals(10, slots.size)
        slots.forEach {
            assertTrue(it.time.toLocalTime() >= LearningWindow.DEFAULT.activeStart)
            assertTrue(it.time.toLocalTime() < LearningWindow.DEFAULT.activeEnd)
        }
    }

    @Test fun slotsCoverMorningToEvening() {
        val bands = LearningDayPlanner.plan(date, LearningWindow.DEFAULT).map { it.band }.toSet()
        assertEquals(DayBand.entries.toSet(), bands)
    }

    @Test fun neverSchedulesInsideQuietHours() {
        val window = LearningWindow.DEFAULT.copy(quietStart = LocalTime.of(12, 0), quietEnd = LocalTime.of(14, 0))
        val slots = LearningDayPlanner.plan(date, window)
        assertEquals(10, slots.size)
        slots.forEach { assertFalse(LearningDayPlanner.isQuiet(it.time.toLocalTime(), window)) }
    }

    @Test fun quietHoursWrapPastMidnight() {
        val w = LearningWindow.DEFAULT
        assertTrue(LearningDayPlanner.isQuiet(LocalTime.of(23, 0), w))
        assertTrue(LearningDayPlanner.isQuiet(LocalTime.of(5, 0), w))
        assertFalse(LearningDayPlanner.isQuiet(LocalTime.of(12, 0), w))
    }

    @Test fun sixteenSlotsKeepMinimumGap() {
        val slots = LearningDayPlanner.plan(date, LearningWindow.DEFAULT.copy(interactionsPerDay = 16))
        assertEquals(16, slots.size)
        slots.zipWithNext().forEach { (a, b) ->
            assertTrue(Duration.between(a.time, b.time).toMinutes() >= LearningDayPlanner.MIN_GAP_MINUTES)
        }
    }

    @Test fun planIsStableForADayButVariesAcrossDays() {
        val a = LearningDayPlanner.plan(date, LearningWindow.DEFAULT).map { it.time.toLocalTime() }
        val b = LearningDayPlanner.plan(date, LearningWindow.DEFAULT).map { it.time.toLocalTime() }
        val c = LearningDayPlanner.plan(date.plusDays(1), LearningWindow.DEFAULT).map { it.time.toLocalTime() }
        assertEquals(a, b)
        assertTrue(a != c)
    }

    @Test fun shortWindowCapsSlotCount() {
        val tiny = LearningWindow(LocalTime.of(9, 0), LocalTime.of(10, 0), LocalTime.of(22, 0), LocalTime.of(6, 0), 10)
        assertEquals(3, LearningDayPlanner.plan(date, tiny).size)
    }
}
