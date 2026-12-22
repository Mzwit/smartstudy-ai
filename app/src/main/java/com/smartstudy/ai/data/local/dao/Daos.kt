package com.smartstudy.ai.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.smartstudy.ai.data.local.entity.AcademicYearEntity
import com.smartstudy.ai.data.local.entity.AchievementEntity
import com.smartstudy.ai.data.local.entity.AnswerEvaluationEntity
import com.smartstudy.ai.data.local.entity.DailyChallengeEntity
import com.smartstudy.ai.data.local.entity.DailyChallengeItemEntity
import com.smartstudy.ai.data.local.entity.ExamPaperEntity
import com.smartstudy.ai.data.local.entity.ExamQuestionEntity
import com.smartstudy.ai.data.local.entity.FacultyEntity
import com.smartstudy.ai.data.local.entity.LearningCardEntity
import com.smartstudy.ai.data.local.entity.MarkingGuideEntity
import com.smartstudy.ai.data.local.entity.ModuleEntity
import com.smartstudy.ai.data.local.entity.PerformanceStatEntity
import com.smartstudy.ai.data.local.entity.ProgrammeEntity
import com.smartstudy.ai.data.local.entity.QuestionAttemptEntity
import com.smartstudy.ai.data.local.entity.RevisionScheduleEntity
import com.smartstudy.ai.data.local.entity.SemesterEntity
import com.smartstudy.ai.data.local.entity.TopicEntity
import com.smartstudy.ai.data.local.entity.UniversityEntity
import com.smartstudy.ai.data.local.entity.UserEntity
import com.smartstudy.ai.data.local.entity.UserPreferencesEntity
import com.smartstudy.ai.data.local.entity.XpTransactionEntity
import com.smartstudy.ai.domain.model.ChallengeItemStatus
import com.smartstudy.ai.domain.model.ContentOrigin
import com.smartstudy.ai.domain.model.MemoryStatus
import com.smartstudy.ai.domain.model.QuestionType
import com.smartstudy.ai.domain.model.ReviewItemType
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Upsert suspend fun upsertUser(user: UserEntity)
    @Upsert suspend fun upsertPreferences(prefs: UserPreferencesEntity)

    @Query("SELECT * FROM users WHERE id = :id")
    fun observeUser(id: String): Flow<UserEntity?>

    @Query("SELECT * FROM user_preferences WHERE userId = :userId")
    fun observePreferences(userId: String): Flow<UserPreferencesEntity?>

    @Query("SELECT * FROM user_preferences WHERE userId = :userId")
    suspend fun getPreferences(userId: String): UserPreferencesEntity?
}

data class ModuleStatsRow(
    @Embedded val module: ModuleEntity,
    val lectureCount: Int,
    val paperCount: Int,
    val cardCount: Int,
    val questionCount: Int,
    val masteredCount: Int,
    val trackedCount: Int,
    val sampleCardCount: Int,
)

data class AcademicPathRow(val semesterId: String, val programme: String, val year: String, val semester: String)

@Dao
interface HierarchyDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertUniversity(e: UniversityEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertFaculty(e: FacultyEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertProgramme(e: ProgrammeEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertAcademicYear(e: AcademicYearEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertSemester(e: SemesterEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertModule(e: ModuleEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertTopics(e: List<TopicEntity>)

    @Query(
        """
        SELECT m.*,
          (SELECT COUNT(*) FROM documents d WHERE d.moduleId = m.id AND d.deletedAt IS NULL AND d.category = 'LECTURE_MATERIAL') AS lectureCount,
          (SELECT COUNT(*) FROM exam_papers p WHERE p.moduleId = m.id) AS paperCount,
          (SELECT COUNT(*) FROM learning_cards c WHERE c.moduleId = m.id AND c.deletedAt IS NULL) AS cardCount,
          (SELECT COUNT(*) FROM exam_questions q WHERE q.moduleId = m.id) AS questionCount,
          (SELECT COUNT(*) FROM revision_schedules r WHERE r.moduleId = m.id AND r.status = 'MASTERED') AS masteredCount,
          (SELECT COUNT(*) FROM revision_schedules r WHERE r.moduleId = m.id) AS trackedCount,
          (SELECT COUNT(*) FROM learning_cards c WHERE c.moduleId = m.id AND c.origin = 'SAMPLE') AS sampleCardCount
        FROM modules m WHERE m.deletedAt IS NULL ORDER BY m.updatedAt DESC
        """,
    )
    fun observeModulesWithStats(): Flow<List<ModuleStatsRow>>

    @Query(
        """
        SELECT s.id AS semesterId, p.name AS programme, y.label AS year, s.label AS semester
        FROM semesters s
        JOIN academic_years y ON y.id = s.academicYearId
        JOIN programmes p ON p.id = y.programmeId
        WHERE s.deletedAt IS NULL ORDER BY s.updatedAt DESC LIMIT 1
        """,
    )
    fun observeCurrentPath(): Flow<AcademicPathRow?>

    @Query("SELECT id FROM semesters WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1")
    suspend fun currentSemesterId(): String?

    @Query("SELECT * FROM modules WHERE id = :id")
    suspend fun getModule(id: String): ModuleEntity?

    @Query("SELECT COUNT(*) FROM modules WHERE semesterId = :semesterId AND code = :code COLLATE NOCASE AND deletedAt IS NULL")
    suspend fun countModuleCode(semesterId: String, code: String): Int

    @Query("SELECT COUNT(*) FROM modules WHERE deletedAt IS NULL")
    suspend fun countModules(): Int

    @Query("UPDATE modules SET deletedAt = :now, updatedAt = :now, syncState = 'DIRTY' WHERE code = :code AND deletedAt IS NULL")
    suspend fun softDeleteModuleCode(code: String, now: Long)

    /** Includes deleted modules: the (semester, code) pair is unique either way. */
    @Query("SELECT * FROM modules WHERE semesterId = :semesterId AND code = :code COLLATE NOCASE LIMIT 1")
    suspend fun moduleByCode(semesterId: String, code: String): ModuleEntity?

    @Query("UPDATE modules SET deletedAt = NULL, updatedAt = :now, syncState = 'DIRTY' WHERE id = :id")
    suspend fun restoreModule(id: String, now: Long)

    @Query("SELECT COUNT(*) FROM modules WHERE deletedAt IS NULL AND isProgramming = 1")
    suspend fun countProgrammingModules(): Int

    @Query("UPDATE modules SET name = :name, updatedAt = :now, syncState = 'DIRTY' WHERE id = :id")
    suspend fun renameModule(id: String, name: String, now: Long)

    /** Soft delete so a later sync can propagate it; children stay until the hard purge. */
    @Query("UPDATE modules SET deletedAt = :now, updatedAt = :now, syncState = 'DIRTY' WHERE id = :id")
    suspend fun softDeleteModule(id: String, now: Long)
}

data class CardRow(
    @Embedded val card: LearningCardEntity,
    val moduleName: String,
    val status: MemoryStatus?,
)

@Dao
interface LearningCardDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(cards: List<LearningCardEntity>): List<Long>

    /** Due cards first (oldest due first), then never-seen cards. */
    @Query(
        """
        SELECT c.*, m.name AS moduleName, r.status AS status
        FROM learning_cards c
        JOIN modules m ON m.id = c.moduleId AND m.deletedAt IS NULL
        LEFT JOIN revision_schedules r ON r.itemType = 'LEARNING_CARD' AND r.itemId = c.id
        WHERE c.deletedAt IS NULL AND c.reportedIncorrect = 0 AND (r.itemId IS NULL OR r.dueAt <= :now)
        ORDER BY CASE WHEN r.itemId IS NULL THEN 1 ELSE 0 END, r.dueAt
        LIMIT :limit
        """,
    )
    suspend fun dueCards(now: Long, limit: Int): List<CardRow>

    /** Cards for quick games, from modules that still exist, in random order. */
    @Query(
        """
        SELECT c.* FROM learning_cards c JOIN modules m ON m.id = c.moduleId AND m.deletedAt IS NULL
        WHERE c.deletedAt IS NULL AND c.reportedIncorrect = 0 AND (:moduleId IS NULL OR c.moduleId = :moduleId)
        ORDER BY RANDOM() LIMIT 400
        """,
    )
    suspend fun forGames(moduleId: String?): List<LearningCardEntity>

    @Query(
        """
        SELECT COUNT(*) FROM learning_cards c
        JOIN modules m ON m.id = c.moduleId AND m.deletedAt IS NULL
        LEFT JOIN revision_schedules r ON r.itemType = 'LEARNING_CARD' AND r.itemId = c.id
        WHERE c.deletedAt IS NULL AND c.reportedIncorrect = 0 AND (r.itemId IS NULL OR r.dueAt <= :now)
        """,
    )
    fun observeDueCount(now: Long): Flow<Int>

    @Query("SELECT * FROM learning_cards WHERE id = :id")
    suspend fun get(id: String): LearningCardEntity?

    @Query("UPDATE learning_cards SET bookmarked = :bookmarked, updatedAt = :now, syncState = 'DIRTY' WHERE id = :id")
    suspend fun setBookmarked(id: String, bookmarked: Boolean, now: Long)

    @Query("UPDATE learning_cards SET reportedIncorrect = 1, reportNote = :note, updatedAt = :now, syncState = 'DIRTY' WHERE id = :id")
    suspend fun report(id: String, note: String, now: Long)
}

@Dao
interface RevisionDao {
    @Query("SELECT * FROM revision_schedules WHERE itemType = :type AND itemId = :id")
    suspend fun get(type: ReviewItemType, id: String): RevisionScheduleEntity?

    @Upsert suspend fun upsert(schedule: RevisionScheduleEntity)

    @Query("SELECT COUNT(*) FROM revision_schedules WHERE status = 'MASTERED'")
    fun observeMasteredCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM revision_schedules")
    fun observeTrackedCount(): Flow<Int>
}

data class QuestionCandidateRow(
    val id: String,
    val type: QuestionType,
    val origin: ContentOrigin,
    val moduleId: String,
    val dueAt: Long?,
    val attempted: Boolean,
)

data class ChallengeQuestionRow(
    @Embedded val question: ExamQuestionEntity,
    val position: Int,
    val itemStatus: ChallengeItemStatus,
    val moduleName: String,
    val moduleCode: String,
    val paperYear: Int?,
    val paperSession: String?,
    val expectedAnswer: String?,
    val rubricJson: String?,
    val marksAwarded: Double?,
    val isCorrect: Boolean?,
)

@Dao
interface ExamDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertPapers(p: List<ExamPaperEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertQuestions(q: List<ExamQuestionEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertGuides(g: List<MarkingGuideEntity>)
    @Insert suspend fun insertAttempt(a: QuestionAttemptEntity)
    @Insert suspend fun insertEvaluation(e: AnswerEvaluationEntity)

    @Query(
        """
        SELECT q.id, q.type, q.origin, q.moduleId, r.dueAt AS dueAt,
          EXISTS(SELECT 1 FROM question_attempts a WHERE a.questionId = q.id AND a.submittedAt IS NOT NULL) AS attempted
        FROM exam_questions q
        JOIN modules m ON m.id = q.moduleId AND m.deletedAt IS NULL
        LEFT JOIN revision_schedules r ON r.itemType = 'EXAM_QUESTION' AND r.itemId = q.id
        """,
    )
    suspend fun candidates(): List<QuestionCandidateRow>

    @Query("SELECT * FROM exam_questions WHERE id = :id")
    suspend fun getQuestion(id: String): ExamQuestionEntity?

    @Query("SELECT COUNT(*) FROM exam_questions q JOIN modules m ON m.id = q.moduleId AND m.deletedAt IS NULL")
    fun observeBankSize(): Flow<Int>

    @Query("SELECT COUNT(DISTINCT questionId) FROM question_attempts WHERE submittedAt IS NOT NULL")
    fun observeDistinctAttempted(): Flow<Int>
}

data class CatchUpRow(
    @Embedded val question: ExamQuestionEntity,
    val challengeId: String,
    val dateEpochDay: Long,
    val moduleName: String,
    val moduleCode: String,
    val paperYear: Int?,
    val paperSession: String?,
    val expectedAnswer: String?,
    val rubricJson: String?,
)

data class TopicAccuracyRow(val topic: String, val moduleCode: String, val attempted: Int, val correct: Int)

@Dao
interface ChallengeDao {
    @Insert suspend fun insertChallenge(c: DailyChallengeEntity)
    @Insert suspend fun insertItems(items: List<DailyChallengeItemEntity>)

    @Query("SELECT * FROM daily_challenges WHERE userId = :userId AND dateEpochDay = :day")
    suspend fun forDay(userId: String, day: Long): DailyChallengeEntity?

    @Query("SELECT * FROM daily_challenges WHERE userId = :userId AND dateEpochDay = :day")
    fun observeForDay(userId: String, day: Long): Flow<DailyChallengeEntity?>

    @Query(
        """
        SELECT q.*, i.position AS position, i.status AS itemStatus, m.name AS moduleName, m.code AS moduleCode,
          p.year AS paperYear, p.session AS paperSession, g.expectedAnswer AS expectedAnswer, g.rubricJson AS rubricJson,
          (SELECT e.marksAwarded FROM question_attempts a JOIN answer_evaluations e ON e.attemptId = a.id
             WHERE a.questionId = q.id AND a.challengeId = i.challengeId ORDER BY a.submittedAt DESC LIMIT 1) AS marksAwarded,
          (SELECT e.isCorrect FROM question_attempts a JOIN answer_evaluations e ON e.attemptId = a.id
             WHERE a.questionId = q.id AND a.challengeId = i.challengeId ORDER BY a.submittedAt DESC LIMIT 1) AS isCorrect
        FROM daily_challenge_items i
        JOIN exam_questions q ON q.id = i.questionId
        JOIN modules m ON m.id = q.moduleId
        LEFT JOIN exam_papers p ON p.id = q.paperId
        LEFT JOIN marking_guides g ON g.questionId = q.id
        WHERE i.challengeId = :challengeId
        ORDER BY i.position
        """,
    )
    fun observeQuestions(challengeId: String): Flow<List<ChallengeQuestionRow>>

    /** Unanswered questions from earlier days (last 14), oldest first. They stay unanswered until answered. */
    @Query(
        """
        SELECT q.*, c.id AS challengeId, c.dateEpochDay AS dateEpochDay, m.name AS moduleName, m.code AS moduleCode,
          p.year AS paperYear, p.session AS paperSession, g.expectedAnswer AS expectedAnswer, g.rubricJson AS rubricJson
        FROM daily_challenge_items i
        JOIN daily_challenges c ON c.id = i.challengeId
        JOIN exam_questions q ON q.id = i.questionId
        JOIN modules m ON m.id = q.moduleId AND m.deletedAt IS NULL
        LEFT JOIN exam_papers p ON p.id = q.paperId
        LEFT JOIN marking_guides g ON g.questionId = q.id
        WHERE c.userId = :userId AND c.dateEpochDay < :today AND c.dateEpochDay >= :today - 14 AND i.status != 'ANSWERED'
        ORDER BY c.dateEpochDay, i.position
        """,
    )
    fun observeCatchUp(userId: String, today: Long): Flow<List<CatchUpRow>>

    @Query("UPDATE daily_challenge_items SET status = :status WHERE challengeId = :challengeId AND questionId = :questionId")
    suspend fun setItemStatus(challengeId: String, questionId: String, status: ChallengeItemStatus)

    /** Pending and skipped both count: a skipped question is never treated as done. */
    @Query("SELECT COUNT(*) FROM daily_challenge_items WHERE challengeId = :challengeId AND status != 'ANSWERED'")
    suspend fun unansweredCount(challengeId: String): Int

    @Query("SELECT questionId FROM daily_challenge_items WHERE challengeId = :challengeId ORDER BY position")
    suspend fun currentQuestionIds(challengeId: String): List<String>

    @Query("SELECT * FROM marking_guides WHERE questionId = :questionId")
    suspend fun guideFor(questionId: String): MarkingGuideEntity?

    @Query("UPDATE daily_challenges SET status = 'COMPLETED', completedAt = :now WHERE id = :id AND completedAt IS NULL")
    suspend fun markCompleted(id: String, now: Long): Int

    @Query("UPDATE daily_challenges SET status = 'IN_PROGRESS' WHERE id = :id AND status = 'NOT_STARTED'")
    suspend fun markStarted(id: String)

    @Query(
        """
        SELECT t.name AS topic, m.code AS moduleCode, COUNT(*) AS attempted, SUM(CASE WHEN e.isCorrect THEN 1 ELSE 0 END) AS correct
        FROM question_attempts a
        JOIN answer_evaluations e ON e.attemptId = a.id
        JOIN exam_questions q ON q.id = a.questionId
        JOIN topics t ON t.id = q.topicId
        JOIN modules m ON m.id = q.moduleId AND m.deletedAt IS NULL
        WHERE a.submittedAt >= :since
        GROUP BY t.id HAVING COUNT(*) >= 1
        ORDER BY CAST(SUM(CASE WHEN e.isCorrect THEN 1 ELSE 0 END) AS REAL) / COUNT(*) ASC
        LIMIT :limit
        """,
    )
    fun observeTopicAccuracy(since: Long, limit: Int): Flow<List<TopicAccuracyRow>>
}

data class ModuleAccuracyRow(val moduleId: String, val name: String, val attempted: Int, val correct: Int)
data class DayRow(val day: Long, val items: Int)
data class TotalsRow(val attempted: Int, val correct: Int, val seconds: Long)

@Dao
interface ProgressDao {
    @Insert suspend fun insertXp(x: XpTransactionEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAchievement(a: AchievementEntity)

    @Query("SELECT COALESCE(SUM(amount), 0) FROM xp_transactions WHERE userId = :userId")
    fun observeTotalXp(userId: String): Flow<Int>

    @Query("SELECT code FROM achievements WHERE userId = :userId")
    fun observeAchievementCodes(userId: String): Flow<List<String>>

    @Query("SELECT * FROM performance_stats WHERE userId = :userId AND moduleId = :moduleId AND dateEpochDay = :day")
    suspend fun getStat(userId: String, moduleId: String, day: Long): PerformanceStatEntity?

    @Upsert suspend fun upsertStat(s: PerformanceStatEntity)

    /** Adds to today's per-module counters (read-modify-write in one transaction). */
    @Transaction
    suspend fun addToStat(userId: String, moduleId: String, day: Long, attempted: Int, correct: Int, cards: Int, seconds: Long) {
        val old = getStat(userId, moduleId, day)
        upsertStat(
            PerformanceStatEntity(
                userId = userId, moduleId = moduleId, dateEpochDay = day,
                attempted = (old?.attempted ?: 0) + attempted,
                correct = (old?.correct ?: 0) + correct,
                cardsReviewed = (old?.cardsReviewed ?: 0) + cards,
                secondsSpent = (old?.secondsSpent ?: 0) + seconds,
            ),
        )
    }

    @Query(
        "SELECT COALESCE(SUM(attempted), 0) AS attempted, COALESCE(SUM(correct), 0) AS correct, " +
            "COALESCE(SUM(secondsSpent), 0) AS seconds FROM performance_stats WHERE userId = :userId",
    )
    fun observeTotals(userId: String): Flow<TotalsRow>

    @Query(
        "SELECT dateEpochDay AS day, SUM(attempted + cardsReviewed) AS items FROM performance_stats " +
            "WHERE userId = :userId AND dateEpochDay >= :fromDay GROUP BY dateEpochDay",
    )
    fun observeDays(userId: String, fromDay: Long): Flow<List<DayRow>>

    @Query(
        """
        SELECT m.id AS moduleId, m.name AS name, SUM(s.attempted) AS attempted, SUM(s.correct) AS correct
        FROM performance_stats s JOIN modules m ON m.id = s.moduleId AND m.deletedAt IS NULL
        WHERE s.userId = :userId GROUP BY s.moduleId HAVING SUM(s.attempted) > 0
        ORDER BY CAST(SUM(s.correct) AS REAL) / SUM(s.attempted) DESC
        """,
    )
    fun observeModuleAccuracy(userId: String): Flow<List<ModuleAccuracyRow>>
}
