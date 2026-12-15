package com.smartstudy.ai.domain.progress

import kotlin.math.roundToInt

enum class StudyLevel(val title: String, val minXp: Int) {
    BEGINNER("Beginner", 0),
    LEARNER("Learner", 200),
    CONSISTENT_STUDENT("Consistent Student", 600),
    ADVANCED_LEARNER("Advanced Learner", 1500),
    KNOWLEDGE_MASTER("Knowledge Master", 3000),
}

/** XP awarded per event. Rewards favour real learning: revising hard items pays too. */
object XpRules {
    const val CORRECT_ANSWER = 10
    const val PARTLY_CORRECT_ANSWER = 5
    const val CARD_REVIEWED = 2
    const val DIFFICULT_CARD_REVISED = 4
    const val DAILY_CHALLENGE_COMPLETE = 50
    const val STREAK_BONUS_PER_WEEK = 25
}

/** Achievement codes and the plain-language names shown in the app. */
enum class Achievement(val title: String) {
    FIRST_10_QUESTIONS("First 10 Questions"),
    SEVEN_DAY_STREAK("Seven-Day Streak"),
    DEFINITION_MASTER("Definition Master"),
    CODING_WARRIOR("Coding Warrior"),
    HUNDRED_QUESTIONS("100 Questions Completed"),
    EXAMINATION_READY("Examination Ready"),
}

object ProgressRules {

    fun levelFor(totalXp: Int): StudyLevel =
        StudyLevel.entries.last { totalXp >= it.minXp }

    /**
     * Consecutive active days ending today, or ending yesterday if today has no activity
     * yet (so the streak does not look broken first thing in the morning).
     */
    fun currentStreak(activeDays: Set<Long>, todayEpochDay: Long): Int {
        var day = if (todayEpochDay in activeDays) todayEpochDay else todayEpochDay - 1
        var streak = 0
        while (day in activeDays) {
            streak++; day--
        }
        return streak
    }

    /**
     * Examination readiness 0..100: 50% answer accuracy, 30% share of tracked items
     * mastered, 20% coverage (share of the question bank attempted at least once).
     */
    fun readinessScore(attempted: Int, correct: Int, mastered: Int, tracked: Int, distinctAttempted: Int, bankSize: Int): Int {
        if (attempted == 0 && tracked == 0) return 0
        val accuracy = if (attempted == 0) 0.0 else correct.toDouble() / attempted
        val mastery = if (tracked == 0) 0.0 else mastered.toDouble() / tracked
        val coverage = if (bankSize == 0) 0.0 else distinctAttempted.toDouble() / bankSize
        return ((0.5 * accuracy + 0.3 * mastery + 0.2 * coverage) * 100).roundToInt().coerceIn(0, 100)
    }

    fun percent(part: Int, whole: Int): Int =
        if (whole == 0) 0 else (part * 100.0 / whole).roundToInt()

    /** Achievements earned by these totals; the caller stores the new ones. */
    fun earnedAchievements(
        questionsAnswered: Int,
        streak: Int,
        definitionsMastered: Int,
        codingCorrect: Int,
        readiness: Int,
    ): Set<Achievement> = buildSet {
        if (questionsAnswered >= 10) add(Achievement.FIRST_10_QUESTIONS)
        if (questionsAnswered >= 100) add(Achievement.HUNDRED_QUESTIONS)
        if (streak >= 7) add(Achievement.SEVEN_DAY_STREAK)
        if (definitionsMastered >= 25) add(Achievement.DEFINITION_MASTER)
        if (codingCorrect >= 10) add(Achievement.CODING_WARRIOR)
        if (readiness >= 80) add(Achievement.EXAMINATION_READY)
    }
}
