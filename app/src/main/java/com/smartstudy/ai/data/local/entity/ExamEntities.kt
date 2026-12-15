package com.smartstudy.ai.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.ForeignKey.Companion.SET_NULL
import androidx.room.Index
import androidx.room.PrimaryKey
import com.smartstudy.ai.domain.model.ChallengeItemStatus
import com.smartstudy.ai.domain.model.ChallengeStatus
import com.smartstudy.ai.domain.model.ContentOrigin
import com.smartstudy.ai.domain.model.QuestionType
import com.smartstudy.ai.domain.model.SyncState

@Entity(
    tableName = "exam_papers",
    foreignKeys = [
        ForeignKey(ModuleEntity::class, ["id"], ["moduleId"], onDelete = CASCADE),
        ForeignKey(DocumentEntity::class, ["id"], ["documentId"], onDelete = SET_NULL),
    ],
    indices = [Index("moduleId"), Index("documentId"), Index(value = ["moduleId", "year", "session"], unique = true)],
)
data class ExamPaperEntity(
    @PrimaryKey val id: String,
    val moduleId: String,
    val documentId: String?,
    val year: Int,
    /** For example "November main", "Supplementary". */
    val session: String,
    val totalMarks: Int?,
    val updatedAt: Long,
    val syncState: SyncState = SyncState.LOCAL,
)

@Entity(
    tableName = "exam_questions",
    foreignKeys = [
        ForeignKey(ExamPaperEntity::class, ["id"], ["paperId"], onDelete = CASCADE),
        ForeignKey(ModuleEntity::class, ["id"], ["moduleId"], onDelete = CASCADE),
        ForeignKey(TopicEntity::class, ["id"], ["topicId"], onDelete = SET_NULL),
    ],
    indices = [
        Index("paperId"), Index("moduleId"), Index("topicId"), Index("type"),
        // One row per question part of a paper; AI practice questions have no paper.
        Index(value = ["paperId", "number", "subLabel"], unique = true),
    ],
)
data class ExamQuestionEntity(
    @PrimaryKey val id: String,
    /** Null for AI practice questions generated from lecture material. */
    val paperId: String?,
    val moduleId: String,
    val topicId: String?,
    val number: String,
    val subLabel: String = "",
    val text: String,
    val marks: Int,
    val type: QuestionType,
    /** 1 (easy) to 5 (hard). */
    val difficulty: Int = 3,
    val programmingLanguage: String? = null,
    /** JSON array of options for multiple choice / true-false. */
    val optionsJson: String? = null,
    val correctOptionIndex: Int? = null,
    val origin: ContentOrigin,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: SyncState = SyncState.LOCAL,
)

@Entity(
    tableName = "marking_guides",
    foreignKeys = [
        ForeignKey(ExamQuestionEntity::class, ["id"], ["questionId"], onDelete = CASCADE),
        ForeignKey(DocumentEntity::class, ["id"], ["documentId"], onDelete = SET_NULL),
    ],
    indices = [Index(value = ["questionId"], unique = true), Index("documentId")],
)
data class MarkingGuideEntity(
    @PrimaryKey val id: String,
    val questionId: String,
    val documentId: String?,
    val expectedAnswer: String,
    /** JSON list of {point, marks} rubric items. */
    val rubricJson: String?,
    val origin: ContentOrigin,
    val updatedAt: Long,
)

@Entity(
    tableName = "daily_challenges",
    foreignKeys = [ForeignKey(UserEntity::class, ["id"], ["userId"], onDelete = CASCADE)],
    indices = [Index(value = ["userId", "dateEpochDay"], unique = true)],
)
data class DailyChallengeEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val dateEpochDay: Long,
    /** Never below 10. */
    val targetCount: Int,
    val status: ChallengeStatus,
    val createdAt: Long,
    val completedAt: Long? = null,
)

@Entity(
    tableName = "daily_challenge_items",
    primaryKeys = ["challengeId", "questionId"],
    foreignKeys = [
        ForeignKey(DailyChallengeEntity::class, ["id"], ["challengeId"], onDelete = CASCADE),
        ForeignKey(ExamQuestionEntity::class, ["id"], ["questionId"], onDelete = CASCADE),
    ],
    indices = [Index("questionId"), Index(value = ["challengeId", "position"], unique = true)],
)
data class DailyChallengeItemEntity(
    val challengeId: String,
    val questionId: String,
    val position: Int,
    val status: ChallengeItemStatus = ChallengeItemStatus.PENDING,
)

@Entity(
    tableName = "question_attempts",
    foreignKeys = [
        ForeignKey(ExamQuestionEntity::class, ["id"], ["questionId"], onDelete = CASCADE),
        ForeignKey(DailyChallengeEntity::class, ["id"], ["challengeId"], onDelete = SET_NULL),
    ],
    indices = [Index("questionId"), Index("challengeId"), Index("submittedAt")],
)
data class QuestionAttemptEntity(
    @PrimaryKey val id: String,
    val questionId: String,
    val challengeId: String?,
    val answerText: String?,
    val selectedOptionIndex: Int?,
    val startedAt: Long,
    val submittedAt: Long?,
    val syncState: SyncState = SyncState.LOCAL,
)

@Entity(
    tableName = "answer_evaluations",
    foreignKeys = [ForeignKey(QuestionAttemptEntity::class, ["id"], ["attemptId"], onDelete = CASCADE)],
    indices = [Index(value = ["attemptId"], unique = true)],
)
data class AnswerEvaluationEntity(
    @PrimaryKey val id: String,
    val attemptId: String,
    val marksAwarded: Double,
    val marksAvailable: Int,
    val isCorrect: Boolean,
    val feedback: String,
    val improvedAnswer: String?,
    /** "device", "device-provisional", "ai:<provider>". */
    val evaluator: String,
    val createdAt: Long,
)

@Entity(
    tableName = "coding_submissions",
    foreignKeys = [ForeignKey(QuestionAttemptEntity::class, ["id"], ["attemptId"], onDelete = CASCADE)],
    indices = [Index(value = ["attemptId"], unique = true)],
)
data class CodingSubmissionEntity(
    @PrimaryKey val id: String,
    val attemptId: String,
    val language: String,
    val code: String,
    val compiled: Boolean?,
    val testsPassed: Int?,
    val testsTotal: Int?,
    val stdout: String?,
    val stderr: String?,
    val createdAt: Long,
)
