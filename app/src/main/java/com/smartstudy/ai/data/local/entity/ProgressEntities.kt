package com.smartstudy.ai.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.Index
import androidx.room.PrimaryKey
import com.smartstudy.ai.domain.model.MemoryStatus
import com.smartstudy.ai.domain.model.ReviewItemType

/**
 * One SM-2 state for any reviewable item (card, flashcard, exam question).
 * Polymorphic, so it has no FK; repositories delete it together with its item.
 */
@Entity(
    tableName = "revision_schedules",
    primaryKeys = ["itemType", "itemId"],
    indices = [Index("dueAt"), Index("moduleId"), Index("status")],
)
data class RevisionScheduleEntity(
    val itemType: ReviewItemType,
    val itemId: String,
    val moduleId: String,
    val easeFactor: Double,
    val intervalDays: Double,
    val repetitions: Int,
    val lapses: Int,
    val dueAt: Long,
    val lastReviewedAt: Long?,
    val lastLapseAt: Long?,
    val status: MemoryStatus,
)

@Entity(
    tableName = "learning_sessions",
    foreignKeys = [ForeignKey(UserEntity::class, ["id"], ["userId"], onDelete = CASCADE)],
    indices = [Index("userId"), Index("startedAt")],
)
data class LearningSessionEntity(
    @PrimaryKey val id: String,
    val userId: String,
    /** "home", "notification", "widget", "overlay", "challenge". */
    val entryPoint: String,
    val startedAt: Long,
    val endedAt: Long?,
    val itemsReviewed: Int,
    val itemsCorrect: Int,
)

@Entity(
    tableName = "study_goals",
    foreignKeys = [ForeignKey(UserEntity::class, ["id"], ["userId"], onDelete = CASCADE)],
    indices = [Index(value = ["userId", "period", "metric"], unique = true)],
)
data class StudyGoalEntity(
    @PrimaryKey val id: String,
    val userId: String,
    /** "DAILY" or "WEEKLY". */
    val period: String,
    /** "QUESTIONS", "CARDS", "MINUTES". */
    val metric: String,
    val target: Int,
    val updatedAt: Long,
)

@Entity(
    tableName = "notification_log",
    indices = [Index(value = ["workName"], unique = true), Index("scheduledAt")],
)
data class NotificationLogEntity(
    @PrimaryKey val id: String,
    /** Unique WorkManager name, prevents duplicate notifications for one slot. */
    val workName: String,
    val itemType: String?,
    val itemId: String?,
    val channelId: String,
    val scheduledAt: Long,
    val shownAt: Long?,
    /** "REVEALED", "RATED_GOOD", "DISMISSED", "SKIPPED_QUIET", ... */
    val action: String?,
)

@Entity(
    tableName = "achievements",
    foreignKeys = [ForeignKey(UserEntity::class, ["id"], ["userId"], onDelete = CASCADE)],
    indices = [Index(value = ["userId", "code"], unique = true)],
)
data class AchievementEntity(
    @PrimaryKey val id: String,
    val userId: String,
    /** For example FIRST_10_QUESTIONS, SEVEN_DAY_STREAK. */
    val code: String,
    val unlockedAt: Long,
)

@Entity(
    tableName = "xp_transactions",
    foreignKeys = [ForeignKey(UserEntity::class, ["id"], ["userId"], onDelete = CASCADE)],
    indices = [Index("userId"), Index("createdAt")],
)
data class XpTransactionEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val amount: Int,
    /** "CORRECT_ANSWER", "CHALLENGE_COMPLETE", "REVISION", "STREAK_BONUS", "TOPIC_MASTERED". */
    val reason: String,
    val referenceId: String?,
    val createdAt: Long,
)

@Entity(
    tableName = "performance_stats",
    primaryKeys = ["userId", "moduleId", "dateEpochDay"],
    foreignKeys = [
        ForeignKey(UserEntity::class, ["id"], ["userId"], onDelete = CASCADE),
        ForeignKey(ModuleEntity::class, ["id"], ["moduleId"], onDelete = CASCADE),
    ],
    indices = [Index("moduleId"), Index("dateEpochDay")],
)
data class PerformanceStatEntity(
    val userId: String,
    val moduleId: String,
    val dateEpochDay: Long,
    val attempted: Int,
    val correct: Int,
    val cardsReviewed: Int,
    val secondsSpent: Long,
)
