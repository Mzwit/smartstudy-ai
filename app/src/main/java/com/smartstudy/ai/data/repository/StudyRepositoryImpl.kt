package com.smartstudy.ai.data.repository

import androidx.room.withTransaction
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.entity.ExamQuestionEntity
import com.smartstudy.ai.data.local.entity.LearningCardEntity
import com.smartstudy.ai.data.local.entity.MarkingGuideEntity
import com.smartstudy.ai.data.local.entity.ModuleEntity
import com.smartstudy.ai.data.local.entity.RevisionScheduleEntity
import com.smartstudy.ai.data.local.entity.TopicEntity
import com.smartstudy.ai.data.local.entity.XpTransactionEntity
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.data.sample.SampleContent
import com.smartstudy.ai.domain.model.AcademicPath
import com.smartstudy.ai.domain.model.ContentOrigin
import com.smartstudy.ai.domain.model.ModuleSummary
import com.smartstudy.ai.domain.model.NewModule
import com.smartstudy.ai.domain.model.Rating
import com.smartstudy.ai.domain.model.ReviewItemType
import com.smartstudy.ai.domain.model.StudyCard
import com.smartstudy.ai.domain.progress.ProgressRules
import com.smartstudy.ai.domain.progress.XpRules
import com.smartstudy.ai.domain.repository.StudyRepository
import com.smartstudy.ai.domain.srs.ReviewState
import com.smartstudy.ai.domain.srs.SpacedRepetitionEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StudyRepositoryImpl @Inject constructor(
    private val db: SmartStudyDatabase,
    private val settings: AppSettings,
    private val clock: Clock,
    private val achievements: AchievementRecorder,
) : StudyRepository {

    private val hierarchyDao = db.hierarchyDao()
    private val cardDao = db.learningCardDao()
    private val revisionDao = db.revisionDao()
    private val examDao = db.examDao()
    private val progressDao = db.progressDao()

    override fun observeModules(): Flow<List<ModuleSummary>> = hierarchyDao.observeModulesWithStats().map { rows ->
        rows.map { r ->
            ModuleSummary(
                id = r.module.id, code = r.module.code, name = r.module.name,
                isProgramming = r.module.isProgramming, colorIndex = r.module.colorIndex,
                lectureCount = r.lectureCount, paperCount = r.paperCount, cardCount = r.cardCount,
                questionCount = r.questionCount,
                masteredPercent = ProgressRules.percent(r.masteredCount, r.cardCount + r.questionCount),
                isSample = r.module.code == SampleContent.MODULE_CODE,
            )
        }
    }

    override fun observeAcademicPath(): Flow<AcademicPath?> = hierarchyDao.observeCurrentPath().map { row ->
        row?.let { AcademicPath(it.semesterId, it.programme, it.year, it.semester) }
    }

    override suspend fun addModule(module: NewModule): Result<Unit> = runCatching {
        val code = module.code.trim().uppercase()
        val name = module.name.trim()
        require(code.isNotEmpty() && name.isNotEmpty()) { "Enter a module code and name" }
        val semesterId = hierarchyDao.currentSemesterId() ?: error("Finish onboarding first")
        require(hierarchyDao.countModuleCode(semesterId, code) == 0) { "$code is already in this semester" }
        val now = clock.millis()
        hierarchyDao.insertModule(
            ModuleEntity(
                id = UUID.randomUUID().toString(), semesterId = semesterId, code = code, name = name,
                isProgramming = module.isProgramming, colorIndex = hierarchyDao.countModules() % 6,
                createdAt = now, updatedAt = now,
            ),
        )
    }

    override suspend fun renameModule(id: String, name: String) {
        if (name.isNotBlank()) hierarchyDao.renameModule(id, name.trim(), clock.millis())
    }

    override suspend fun deleteModule(id: String) = hierarchyDao.softDeleteModule(id, clock.millis())

    override fun observeDueCardCount(): Flow<Int> = cardDao.observeDueCount(clock.millis())

    override suspend fun dueCards(limit: Int): List<StudyCard> = cardDao.dueCards(clock.millis(), limit).map { it.toStudyCard() }

    override suspend fun card(id: String): StudyCard? {
        val c = cardDao.get(id) ?: return null
        val module = hierarchyDao.getModule(c.moduleId)
        val status = revisionDao.get(ReviewItemType.LEARNING_CARD, id)?.status ?: com.smartstudy.ai.domain.model.MemoryStatus.NEW
        return com.smartstudy.ai.data.local.dao.CardRow(c, module?.name.orEmpty(), status).toStudyCard()
    }

    override suspend fun bookmarkedCards(): List<StudyCard> = db.contentDao().bookmarkedCards().map { it.toStudyCard() }

    private fun com.smartstudy.ai.data.local.dao.CardRow.toStudyCard(): StudyCard {
        val r = this
        val c = r.card
        return StudyCard(
            id = c.id, moduleId = c.moduleId, moduleName = r.moduleName, kind = c.kind,
            question = c.question, answer = c.answer, example = c.example,
            keyTerms = c.keyTerms.split('|').map { it.trim() }.filter { it.isNotEmpty() },
            sourceLabel = c.sourceLabel, origin = c.origin, bookmarked = c.bookmarked,
            status = r.status ?: com.smartstudy.ai.domain.model.MemoryStatus.NEW,
        )
    }

    override suspend fun rateCard(cardId: String, rating: Rating, secondsSpent: Long) {
        val card = cardDao.get(cardId) ?: return
        val userId = settings.requireUserId()
        val now = clock.millis()
        db.withTransaction {
            val old = revisionDao.get(ReviewItemType.LEARNING_CARD, cardId)
            val next = SpacedRepetitionEngine.review(old.toState(), rating, now)
            revisionDao.upsert(next.toEntity(ReviewItemType.LEARNING_CARD, cardId, card.moduleId, now))
            progressDao.addToStat(userId, card.moduleId, today(), attempted = 0, correct = 0, cards = 1, seconds = secondsSpent)
            val xp = if (rating == Rating.AGAIN || rating == Rating.DIFFICULT) XpRules.DIFFICULT_CARD_REVISED else XpRules.CARD_REVIEWED
            progressDao.insertXp(XpTransactionEntity(UUID.randomUUID().toString(), userId, xp, "REVISION", cardId, now))
        }
        runCatching { achievements.check() }
    }

    override suspend fun setBookmarked(cardId: String, bookmarked: Boolean) =
        cardDao.setBookmarked(cardId, bookmarked, clock.millis())

    override suspend fun reportCard(cardId: String, note: String) =
        cardDao.report(cardId, note.ifBlank { "Reported as incorrect" }, clock.millis())

    override suspend fun loadSampleContent() {
        val semesterId = hierarchyDao.currentSemesterId() ?: return
        if (hierarchyDao.countModuleCode(semesterId, SampleContent.MODULE_CODE) > 0) return
        val now = clock.millis()
        val moduleId = UUID.randomUUID().toString()
        db.withTransaction {
            hierarchyDao.insertModule(
                ModuleEntity(moduleId, semesterId, SampleContent.MODULE_CODE, SampleContent.MODULE_NAME,
                    isProgramming = true, colorIndex = 5, createdAt = now, updatedAt = now),
            )
            val topicIds = SampleContent.topics.associateWith { UUID.randomUUID().toString() }
            hierarchyDao.insertTopics(topicIds.map { (name, id) -> TopicEntity(id, moduleId, name, updatedAt = now) })

            cardDao.insertAll(SampleContent.cards.map { s ->
                LearningCardEntity(
                    id = UUID.randomUUID().toString(), moduleId = moduleId, topicId = topicIds[s.topic],
                    kind = s.kind, question = s.question, answer = s.answer, example = s.example,
                    keyTerms = s.keyTerms.joinToString("|"), sourceLabel = "Sample content",
                    origin = ContentOrigin.SAMPLE, createdAt = now, updatedAt = now,
                )
            })

            val questions = SampleContent.questions.mapIndexed { i, s ->
                ExamQuestionEntity(
                    id = UUID.randomUUID().toString(), paperId = null, moduleId = moduleId, topicId = topicIds[s.topic],
                    number = "S${i + 1}", text = s.text, marks = s.marks, type = s.type,
                    programmingLanguage = s.language,
                    optionsJson = s.options.takeIf { it.isNotEmpty() }?.let { JSONArray(it).toString() },
                    correctOptionIndex = s.correctOption, origin = ContentOrigin.SAMPLE,
                    createdAt = now, updatedAt = now,
                )
            }
            examDao.insertQuestions(questions)
            examDao.insertGuides(questions.zip(SampleContent.questions).map { (q, s) ->
                MarkingGuideEntity(
                    id = UUID.randomUUID().toString(), questionId = q.id, documentId = null,
                    expectedAnswer = s.expectedAnswer,
                    rubricJson = JSONArray(s.keyTerms).toString(),
                    origin = ContentOrigin.SAMPLE, updatedAt = now,
                )
            })
        }
    }

    private fun today(): Long = LocalDate.now(clock).toEpochDay()
}

internal fun RevisionScheduleEntity?.toState(): ReviewState = if (this == null) ReviewState() else ReviewState(
    easeFactor = easeFactor, intervalDays = intervalDays, repetitions = repetitions, lapses = lapses,
    dueAtMillis = dueAt, lastReviewedAtMillis = lastReviewedAt, lastLapseAtMillis = lastLapseAt,
)

internal fun ReviewState.toEntity(type: ReviewItemType, itemId: String, moduleId: String, now: Long) = RevisionScheduleEntity(
    itemType = type, itemId = itemId, moduleId = moduleId, easeFactor = easeFactor, intervalDays = intervalDays,
    repetitions = repetitions, lapses = lapses, dueAt = dueAtMillis, lastReviewedAt = lastReviewedAtMillis,
    lastLapseAt = lastLapseAtMillis, status = SpacedRepetitionEngine.status(this, now),
)
