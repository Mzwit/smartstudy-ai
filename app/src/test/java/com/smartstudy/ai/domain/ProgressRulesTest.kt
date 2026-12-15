package com.smartstudy.ai.domain

import com.smartstudy.ai.domain.progress.Achievement
import com.smartstudy.ai.domain.progress.ProgressRules
import com.smartstudy.ai.domain.progress.StudyLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressRulesTest {
    @Test fun levelsFollowXpThresholds() {
        assertEquals(StudyLevel.BEGINNER, ProgressRules.levelFor(0))
        assertEquals(StudyLevel.LEARNER, ProgressRules.levelFor(200))
        assertEquals(StudyLevel.CONSISTENT_STUDENT, ProgressRules.levelFor(1499))
        assertEquals(StudyLevel.KNOWLEDGE_MASTER, ProgressRules.levelFor(10_000))
    }

    @Test fun streakCountsBackFromToday() {
        assertEquals(3, ProgressRules.currentStreak(setOf(10L, 9L, 8L, 5L), 10))
    }

    @Test fun streakSurvivesUntilTodaysFirstSession() {
        assertEquals(2, ProgressRules.currentStreak(setOf(9L, 8L), 10))
    }

    @Test fun missedYesterdayBreaksStreak() {
        assertEquals(0, ProgressRules.currentStreak(setOf(8L, 7L), 10))
    }

    @Test fun readinessWeightsAccuracyMasteryCoverage() {
        // 80% accuracy, 50% mastery, 25% coverage -> 40 + 15 + 5 = 60
        assertEquals(60, ProgressRules.readinessScore(10, 8, 5, 10, 5, 20))
        assertEquals(0, ProgressRules.readinessScore(0, 0, 0, 0, 0, 0))
    }

    @Test fun achievementsUnlockAtThresholds() {
        val earned = ProgressRules.earnedAchievements(12, 7, 0, 0, 50)
        assertTrue(Achievement.FIRST_10_QUESTIONS in earned)
        assertTrue(Achievement.SEVEN_DAY_STREAK in earned)
        assertEquals(2, earned.size)
    }
}
