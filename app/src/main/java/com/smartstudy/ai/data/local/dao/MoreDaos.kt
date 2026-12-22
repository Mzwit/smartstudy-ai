package com.smartstudy.ai.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.smartstudy.ai.data.local.entity.CodingSubmissionEntity
import com.smartstudy.ai.data.local.entity.DefinitionEntity
import com.smartstudy.ai.data.local.entity.DocumentEntity
import com.smartstudy.ai.data.local.entity.DocumentPageEntity
import com.smartstudy.ai.data.local.entity.ExamPaperEntity
import com.smartstudy.ai.data.local.entity.ExamQuestionEntity
import com.smartstudy.ai.data.local.entity.MarkingGuideEntity
import com.smartstudy.ai.data.local.entity.NotificationLogEntity
import com.smartstudy.ai.data.local.entity.TopicEntity
import com.smartstudy.ai.domain.model.DocumentStatus
import kotlinx.coroutines.flow.Flow

data class PageRow(val pageId: String, val documentId: String, val documentName: String, val pageNumber: Int, val text: String, val moduleId: String)

@Dao
interface DocumentDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(d: DocumentEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertPages(p: List<DocumentPageEntity>)

    @Query("SELECT * FROM documents WHERE moduleId = :moduleId AND deletedAt IS NULL ORDER BY uploadedAt DESC")
    fun observeForModule(moduleId: String): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun get(id: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE id = :id")
    fun observe(id: String): Flow<DocumentEntity?>

    @Query("SELECT COUNT(*) FROM documents WHERE moduleId = :moduleId AND sha256 = :sha AND deletedAt IS NULL")
    suspend fun countSha(moduleId: String, sha: String): Int

    @Query("UPDATE documents SET status = :status, errorMessage = :error, pageCount = :pages, updatedAt = :now, syncState = 'DIRTY' WHERE id = :id")
    suspend fun setStatus(id: String, status: DocumentStatus, error: String?, pages: Int, now: Long)

    @Query("SELECT * FROM document_pages WHERE documentId = :documentId ORDER BY pageNumber")
    suspend fun pages(documentId: String): List<DocumentPageEntity>

    @Query("SELECT * FROM document_pages WHERE documentId = :documentId ORDER BY pageNumber")
    fun observePages(documentId: String): Flow<List<DocumentPageEntity>>

    @Query(
        """
        SELECT p.id AS pageId, d.id AS documentId, d.fileName AS documentName, p.pageNumber AS pageNumber, p.text AS text, d.moduleId AS moduleId
        FROM document_pages p JOIN documents d ON d.id = p.documentId
        JOIN modules m ON m.id = d.moduleId AND m.deletedAt IS NULL
        WHERE d.deletedAt IS NULL AND d.category IN ('LECTURE_MATERIAL','STUDY_GUIDE','COURSE_OUTLINE','PERSONAL_NOTE','ASSIGNMENT')
          AND (:moduleId IS NULL OR d.moduleId = :moduleId)
        """,
    )
    suspend fun studyPages(moduleId: String?): List<PageRow>

    /** Lecture notes that can be taught as voice lessons, with their module. */
    @Query(
        """
        SELECT d.id AS id, d.moduleId AS moduleId, d.fileName AS name, m.code AS moduleCode, m.colorIndex AS colorIndex,
               m.createdAt AS moduleCreated, d.pageCount AS pageCount
        FROM documents d JOIN modules m ON m.id = d.moduleId AND m.deletedAt IS NULL
        WHERE d.deletedAt IS NULL AND d.category = 'LECTURE_MATERIAL' AND d.pageCount > 0
        """,
    )
    suspend fun lessonDocuments(): List<LessonDocRow>

    @Query("SELECT * FROM documents WHERE status IN ('PENDING','EXTRACTING') AND deletedAt IS NULL")
    suspend fun unfinished(): List<DocumentEntity>

    /** Hard delete: pages cascade; cards keep existing with their page link cleared. */
    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface ContentDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertTopic(t: TopicEntity): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertDefinitions(d: List<DefinitionEntity>)

    @Query("SELECT * FROM topics WHERE moduleId = :moduleId AND name = :name COLLATE NOCASE LIMIT 1")
    suspend fun topicByName(moduleId: String, name: String): TopicEntity?

    @Query("SELECT LOWER(question) FROM learning_cards WHERE moduleId = :moduleId")
    suspend fun cardQuestions(moduleId: String): List<String>

    @Query("SELECT LOWER(text) FROM exam_questions WHERE moduleId = :moduleId")
    suspend fun questionTexts(moduleId: String): List<String>

    @Query(
        """
        SELECT c.*, m.name AS moduleName, r.status AS status
        FROM learning_cards c JOIN modules m ON m.id = c.moduleId AND m.deletedAt IS NULL
        LEFT JOIN revision_schedules r ON r.itemType = 'LEARNING_CARD' AND r.itemId = c.id
        WHERE c.deletedAt IS NULL AND c.bookmarked = 1 ORDER BY c.updatedAt DESC
        """,
    )
    suspend fun bookmarkedCards(): List<CardRow>
}

data class PaperRow(@Embedded val paper: ExamPaperEntity, val questionCount: Int, val guideCount: Int)

data class QuestionBankRow(@Embedded val question: ExamQuestionEntity, val hasGuide: Boolean, val paperYear: Int?, val paperSession: String?)

@Dao
interface PaperDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertPaper(p: ExamPaperEntity): Long

    @Query("SELECT * FROM exam_papers WHERE moduleId = :moduleId AND year = :year AND session = :session LIMIT 1")
    suspend fun find(moduleId: String, year: Int, session: String): ExamPaperEntity?

    @Query(
        """
        SELECT p.*, (SELECT COUNT(*) FROM exam_questions q WHERE q.paperId = p.id) AS questionCount,
          (SELECT COUNT(*) FROM marking_guides g JOIN exam_questions q ON q.id = g.questionId WHERE q.paperId = p.id) AS guideCount
        FROM exam_papers p WHERE p.moduleId = :moduleId ORDER BY p.year DESC
        """,
    )
    fun observeForModule(moduleId: String): Flow<List<PaperRow>>

    @Query("SELECT * FROM exam_papers WHERE moduleId = :moduleId ORDER BY year DESC")
    suspend fun forModule(moduleId: String): List<ExamPaperEntity>

    @Query("SELECT * FROM exam_questions WHERE paperId = :paperId ORDER BY CAST(number AS INTEGER), subLabel")
    suspend fun questions(paperId: String): List<ExamQuestionEntity>

    @Query(
        """
        SELECT q.*, EXISTS(SELECT 1 FROM marking_guides g WHERE g.questionId = q.id) AS hasGuide, p.year AS paperYear, p.session AS paperSession
        FROM exam_questions q LEFT JOIN exam_papers p ON p.id = q.paperId
        WHERE q.moduleId = :moduleId ORDER BY p.year DESC, CAST(q.number AS INTEGER), q.subLabel
        """,
    )
    fun observeBank(moduleId: String): Flow<List<QuestionBankRow>>

    @Query("DELETE FROM marking_guides WHERE questionId = :questionId")
    suspend fun deleteGuide(questionId: String)

    @Insert suspend fun insertGuide(g: MarkingGuideEntity)

    /** One guide per question: a newer upload replaces the old answer. */
    @Transaction
    suspend fun replaceGuide(g: MarkingGuideEntity) {
        deleteGuide(g.questionId)
        insertGuide(g)
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertQuestion(q: ExamQuestionEntity): Long

    @Query("UPDATE exam_questions SET correctOptionIndex = :index, updatedAt = :now WHERE id = :id")
    suspend fun setCorrectOption(id: String, index: Int, now: Long)
}

@Dao
interface NotificationLogDao {
    /** Returns -1 when this slot was already handled (unique work name). */
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(e: NotificationLogEntity): Long

    @Query("SELECT COUNT(*) FROM notification_log WHERE shownAt >= :since")
    suspend fun shownSince(since: Long): Int

    @Query("UPDATE notification_log SET shownAt = :at, itemType = :itemType, itemId = :itemId WHERE workName = :workName")
    suspend fun markShown(workName: String, at: Long, itemType: String?, itemId: String?)

    @Query("UPDATE notification_log SET action = :action WHERE workName = :workName")
    suspend fun setAction(workName: String, action: String)

    @Query("DELETE FROM notification_log WHERE scheduledAt < :before")
    suspend fun prune(before: Long)
}

data class StruggleRow(val itemId: String, val question: String, val moduleName: String, val lapses: Int)
data class DayStatRow(val day: Long, val attempted: Int, val correct: Int, val cards: Int, val seconds: Long)

@Dao
interface InsightDao {
    @Query(
        """
        SELECT r.itemId AS itemId, c.question AS question, m.name AS moduleName, r.lapses AS lapses
        FROM revision_schedules r JOIN learning_cards c ON c.id = r.itemId JOIN modules m ON m.id = c.moduleId AND m.deletedAt IS NULL
        WHERE r.itemType = 'LEARNING_CARD' AND r.lapses >= 3 ORDER BY r.lapses DESC LIMIT :limit
        """,
    )
    suspend fun struggling(limit: Int): List<StruggleRow>

    @Query(
        "SELECT dateEpochDay AS day, SUM(attempted) AS attempted, SUM(correct) AS correct, SUM(cardsReviewed) AS cards, SUM(secondsSpent) AS seconds " +
            "FROM performance_stats WHERE userId = :userId AND dateEpochDay >= :fromDay AND (:moduleId IS NULL OR moduleId = :moduleId) GROUP BY dateEpochDay",
    )
    fun observeDayStats(userId: String, fromDay: Long, moduleId: String?): Flow<List<DayStatRow>>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM xp_transactions WHERE userId = :userId AND createdAt >= :since")
    suspend fun xpSince(userId: String, since: Long): Int

    @Query("SELECT COUNT(*) FROM revision_schedules r JOIN learning_cards c ON c.id = r.itemId WHERE r.itemType = 'LEARNING_CARD' AND r.status = 'MASTERED' AND c.kind = 'DEFINITION'")
    suspend fun definitionsMastered(): Int

    @Query(
        """
        SELECT COUNT(*) FROM question_attempts a JOIN answer_evaluations e ON e.attemptId = a.id JOIN exam_questions q ON q.id = a.questionId
        WHERE e.isCorrect = 1 AND q.type IN ('PROGRAMMING','CODE_DEBUGGING','CODE_COMPLETION','ALGORITHM_DESIGN','SQL_QUERY')
        """,
    )
    suspend fun codingCorrect(): Int

    @Query("SELECT COUNT(*) FROM question_attempts WHERE submittedAt IS NOT NULL")
    suspend fun answeredCount(): Int

    @Query("SELECT COUNT(*) FROM performance_stats WHERE userId = :userId AND dateEpochDay = :day AND (attempted + cardsReviewed) > 0")
    suspend fun activeOn(userId: String, day: Long): Int
}

@Dao
interface CodingDao {
    @Insert suspend fun insert(s: CodingSubmissionEntity)

    @Query("SELECT COUNT(*) FROM coding_submissions")
    suspend fun count(): Int
}

data class LessonDocRow(
    val id: String, val moduleId: String, val name: String, val moduleCode: String,
    val colorIndex: Int, val moduleCreated: Long, val pageCount: Int,
)
