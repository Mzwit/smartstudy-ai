package com.smartstudy.ai.data.repository

import androidx.room.withTransaction
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.dao.ChallengeQuestionRow
import com.smartstudy.ai.data.local.entity.AnswerEvaluationEntity
import com.smartstudy.ai.data.local.entity.DailyChallengeEntity
import com.smartstudy.ai.data.local.entity.DailyChallengeItemEntity
import com.smartstudy.ai.data.local.entity.QuestionAttemptEntity
import com.smartstudy.ai.data.local.entity.CodingSubmissionEntity
import com.smartstudy.ai.data.local.entity.XpTransactionEntity
import com.smartstudy.ai.data.remote.ApiClient
import com.smartstudy.ai.domain.model.CodeRun
import com.smartstudy.ai.domain.model.ExternalMark
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.domain.challenge.CandidateQuestion
import com.smartstudy.ai.domain.challenge.DailyChallengeComposer
import com.smartstudy.ai.domain.evaluation.Evaluation
import com.smartstudy.ai.domain.evaluation.OfflineAnswerEvaluator
import com.smartstudy.ai.domain.model.ChallengeItemStatus
import com.smartstudy.ai.domain.model.ChallengeQuestion
import com.smartstudy.ai.domain.model.ChallengeStatus
import com.smartstudy.ai.domain.model.ContentOrigin
import com.smartstudy.ai.domain.model.QuestionType
import com.smartstudy.ai.domain.model.Rating
import com.smartstudy.ai.domain.model.ReviewItemType
import com.smartstudy.ai.domain.model.SelfMark
import com.smartstudy.ai.domain.model.TodayChallenge
import com.smartstudy.ai.domain.progress.XpRules
import com.smartstudy.ai.domain.repository.ChallengeRepository
import com.smartstudy.ai.domain.srs.SpacedRepetitionEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class ChallengeRepositoryImpl @Inject constructor(
    private val db: SmartStudyDatabase,
    private val settings: AppSettings,
    private val clock: Clock,
    private val api: ApiClient,
    private val achievements: AchievementRecorder,
) : ChallengeRepository {

    private val challengeDao = db.challengeDao()
    private val examDao = db.examDao()
    private val hierarchyDao = db.hierarchyDao()
    private val revisionDao = db.revisionDao()
    private val progressDao = db.progressDao()
    private val userDao = db.userDao()

    private fun today() = LocalDate.now(clock).toEpochDay()

    override suspend fun ensureTodayChallenge(): String = db.withTransaction {
        val userId = settings.requireUserId()
        val day = today()
        val now = clock.millis()
        val target = DailyChallengeComposer.effectiveTarget(userDao.getPreferences(userId)?.dailyQuestionTarget ?: 10)
        val existing = challengeDao.forDay(userId, day)
        val challengeId = existing?.id ?: UUID.randomUUID().toString().also {
            challengeDao.insertChallenge(DailyChallengeEntity(it, userId, day, target, ChallengeStatus.NOT_STARTED, now))
        }
        // Top up when the bank has grown since the challenge was made (e.g. a paper uploaded today).
        val current = challengeDao.currentQuestionIds(challengeId)
        val missing = target - current.size
        if (missing > 0) {
            val plan = DailyChallengeComposer.compose(
                candidates = examDao.candidates().map {
                    CandidateQuestion(it.id, it.type, it.origin, it.moduleId, it.dueAt, it.attempted)
                },
                userTarget = target,
                programmingHeavy = DailyChallengeComposer.isProgrammingHeavy(
                    hierarchyDao.countProgrammingModules(), hierarchyDao.countModules(),
                ),
                nowMillis = now,
                seed = day,
                exclude = current.toSet(),
            )
            val added = plan.questionIds.take(missing)
            if (added.isNotEmpty()) {
                challengeDao.insertItems(added.mapIndexed { i, q -> DailyChallengeItemEntity(challengeId, q, current.size + i) })
            }
        }
        challengeId
    }

    override fun observeTodayChallenge(): Flow<TodayChallenge?> = settings.currentUserId.flatMapLatest { userId ->
        if (userId == null) flowOf(null)
        else challengeDao.observeForDay(userId, today()).flatMapLatest { challenge ->
            if (challenge == null) flowOf(null)
            else challengeDao.observeQuestions(challenge.id).map { rows -> rows.toToday(challenge) }
        }
    }

    override suspend fun submitAnswer(
        challengeId: String,
        questionId: String,
        answerText: String?,
        selectedOption: Int?,
        selfMark: SelfMark?,
        startedAt: Long,
        external: ExternalMark?,
        codeRun: CodeRun?,
    ) {
        val q = examDao.getQuestion(questionId) ?: return
        val guide = challengeDao.guideFor(questionId)
        val userId = settings.requireUserId()
        val now = clock.millis()

        val auto: Evaluation = if (q.correctOptionIndex != null) {
            OfflineAnswerEvaluator.evaluateChoice(selectedOption, q.correctOptionIndex, q.marks)
        } else {
            OfflineAnswerEvaluator.evaluateText(answerText.orEmpty(), guide?.expectedAnswer.orEmpty(), guide.keyTerms(), q.marks)
        }
        // For typed answers the student confirms the provisional mark against the model answer.
        val final = if (external != null) Evaluation(
            marksAwarded = external.marksAwarded.coerceIn(0.0, q.marks.toDouble()), marksAvailable = q.marks,
            isCorrect = external.isCorrect, provisional = false, matchedTerms = emptyList(), missingTerms = emptyList(),
            feedback = external.feedback, evaluator = external.evaluator,
        ) else when (selfMark) {
            null -> auto
            SelfMark.CORRECT -> auto.copy(marksAwarded = q.marks.toDouble(), isCorrect = true, evaluator = "self")
            SelfMark.PARTLY -> auto.copy(marksAwarded = q.marks / 2.0, isCorrect = false, evaluator = "self")
            SelfMark.WRONG -> auto.copy(marksAwarded = 0.0, isCorrect = false, evaluator = "self")
        }
        val rating = when {
            final.isCorrect -> Rating.GOOD
            final.marksAwarded > 0 -> Rating.DIFFICULT
            else -> Rating.AGAIN // wrong answers come back soon (scheduled revision)
        }

        db.withTransaction {
            val attemptId = UUID.randomUUID().toString()
            examDao.insertAttempt(QuestionAttemptEntity(attemptId, questionId, challengeId, answerText, selectedOption, startedAt, now))
            examDao.insertEvaluation(
                AnswerEvaluationEntity(UUID.randomUUID().toString(), attemptId, final.marksAwarded, final.marksAvailable,
                    final.isCorrect, final.feedback, external?.improvedAnswer ?: guide?.expectedAnswer, final.evaluator, now),
            )
            codeRun?.let { r ->
                db.codingDao().insert(CodingSubmissionEntity(UUID.randomUUID().toString(), attemptId, r.language, r.code, r.compiled,
                    null, null, r.stdout?.take(10_000), r.stderr?.take(10_000), now))
            }
            challengeDao.setItemStatus(challengeId, questionId, ChallengeItemStatus.ANSWERED)
            challengeDao.markStarted(challengeId)

            val next = SpacedRepetitionEngine.review(revisionDao.get(ReviewItemType.EXAM_QUESTION, questionId).toState(), rating, now)
            revisionDao.upsert(next.toEntity(ReviewItemType.EXAM_QUESTION, questionId, q.moduleId, now))

            progressDao.addToStat(userId, q.moduleId, today(), attempted = 1, correct = if (final.isCorrect) 1 else 0,
                cards = 0, seconds = ((now - startedAt) / 1000).coerceIn(0, 3600))
            val xp = when {
                final.isCorrect -> XpRules.CORRECT_ANSWER
                final.marksAwarded > 0 -> XpRules.PARTLY_CORRECT_ANSWER
                else -> 0
            }
            if (xp > 0) progressDao.insertXp(XpTransactionEntity(UUID.randomUUID().toString(), userId, xp, "ANSWER", questionId, now))
            completeIfDone(challengeId, userId, now)
        }
        runCatching { achievements.check() }
    }

    override fun observeCatchUp(): Flow<List<ChallengeQuestion>> = settings.currentUserId.flatMapLatest { userId ->
        if (userId == null) flowOf(emptyList())
        else challengeDao.observeCatchUp(userId, today()).map { rows ->
            rows.mapIndexed { i, r ->
                val q = r.question
                ChallengeQuestion(
                    id = q.id, position = i, moduleName = r.moduleName, type = q.type, text = q.text, marks = q.marks,
                    sourceLabel = (if (q.origin == ContentOrigin.PAST_PAPER) listOfNotNull("Past paper", r.paperSession, r.paperYear?.toString(), "Q${q.number}${q.subLabel}").joinToString(" · ")
                        else if (q.origin == ContentOrigin.AI_GENERATED) "AI practice question" else "Practice from your notes") +
                        " · from " + java.time.LocalDate.ofEpochDay(r.dateEpochDay).format(java.time.format.DateTimeFormatter.ofPattern("d MMM")),
                    origin = q.origin, options = q.optionsJson?.let { parseList(it) } ?: emptyList(),
                    correctOptionIndex = q.correctOptionIndex, expectedAnswer = r.expectedAnswer,
                    keyTerms = r.rubricJson?.let { parseList(it) } ?: emptyList(), programmingLanguage = q.programmingLanguage,
                    status = ChallengeItemStatus.PENDING, challengeId = r.challengeId, difficulty = q.difficulty,
                )
            }
        }
    }

    override suspend fun generatePractice(): Result<Int> = runCatching {
        if (!api.isSignedIn) error("Sign in (Settings › Account) to create AI practice questions.")
        val pages = db.documentDao().studyPages(null)
        if (pages.isEmpty()) error("Upload lecture notes first; practice questions are made from them.")
        val programming = hierarchyDao.countProgrammingModules() > 0
        val types = buildList {
            addAll(listOf("DEFINITION", "EXPLAIN", "COMPARE", "MULTIPLE_CHOICE", "SCENARIO"))
            if (programming) addAll(listOf("PROGRAMMING", "CODE_DEBUGGING"))
        }
        val now = clock.millis()
        var added = 0
        // Spread across modules so one big module does not take over.
        for ((moduleId, modulePages) in pages.groupBy { it.moduleId }) {
            val sample = modulePages.shuffled(java.util.Random(now)).take(12)
            val res = api.generate(com.smartstudy.ai.data.remote.GenerateBody(
                sample.map { com.smartstudy.ai.data.remote.ApiPage(it.pageId, it.pageNumber, it.text.take(6000)) }, types, 6))
            db.withTransaction {
                res.questions.forEachIndexed { i, g ->
                    val type = runCatching { QuestionType.valueOf(g.type) }.getOrNull() ?: return@forEachIndexed
                    val id = UUID.randomUUID().toString()
                    val ok = db.paperDao().insertQuestion(com.smartstudy.ai.data.local.entity.ExamQuestionEntity(
                        id, null, moduleId, null, "AI${now % 100000}-$i", text = g.text.take(4000), marks = g.marks.coerceIn(1, 30), type = type,
                        programmingLanguage = g.language, optionsJson = g.options.takeIf { it.size >= 2 }?.let { JSONArray(it).toString() },
                        correctOptionIndex = g.correctOption?.takeIf { g.options.size >= 2 && it in g.options.indices },
                        origin = ContentOrigin.AI_GENERATED, createdAt = now, updatedAt = now))
                    if (ok != -1L) {
                        examDao.insertGuides(listOf(com.smartstudy.ai.data.local.entity.MarkingGuideEntity(UUID.randomUUID().toString(), id, null,
                            g.expectedAnswer, JSONArray(g.keyTerms).toString(), ContentOrigin.AI_GENERATED, now)))
                        added++
                    }
                }
            }
        }
        ensureTodayChallenge()
        added
    }

    override suspend fun skipQuestion(challengeId: String, questionId: String) {
        // Skipped questions stay unanswered; they never count as done.
        challengeDao.setItemStatus(challengeId, questionId, ChallengeItemStatus.SKIPPED)
    }

    private suspend fun completeIfDone(challengeId: String, userId: String, now: Long) {
        val remaining = challengeDao.unansweredCount(challengeId)
        val total = challengeDao.currentQuestionIds(challengeId).size
        if (remaining == 0 && total >= DailyChallengeComposer.MINIMUM_DAILY_QUESTIONS &&
            challengeDao.markCompleted(challengeId, now) > 0
        ) {
            progressDao.insertXp(
                XpTransactionEntity(UUID.randomUUID().toString(), userId, XpRules.DAILY_CHALLENGE_COMPLETE, "CHALLENGE_COMPLETE", challengeId, now),
            )
        }
    }

    private fun List<ChallengeQuestionRow>.toToday(challenge: DailyChallengeEntity): TodayChallenge {
        val questions = map { r ->
            val q = r.question
            ChallengeQuestion(
                id = q.id, position = r.position, moduleName = r.moduleName, type = q.type, text = q.text,
                marks = q.marks, sourceLabel = sourceLabel(r), origin = q.origin,
                options = q.optionsJson?.let { parseList(it) } ?: emptyList(),
                correctOptionIndex = q.correctOptionIndex, expectedAnswer = r.expectedAnswer,
                keyTerms = r.rubricJson?.let { parseList(it) } ?: emptyList(),
                programmingLanguage = q.programmingLanguage, status = r.itemStatus,
            )
        }
        val answered = filter { it.itemStatus == ChallengeItemStatus.ANSWERED }
        return TodayChallenge(
            challengeId = challenge.id,
            target = challenge.targetCount,
            questions = questions,
            answered = answered.size,
            correct = answered.count { it.isCorrect == true },
            marksAwarded = answered.sumOf { it.marksAwarded ?: 0.0 },
            marksAvailable = answered.sumOf { it.question.marks },
            shortfall = (challenge.targetCount - questions.size).coerceAtLeast(0),
        )
    }

    private fun sourceLabel(r: ChallengeQuestionRow): String = when (r.question.origin) {
        ContentOrigin.PAST_PAPER -> listOfNotNull("Past paper", r.paperSession, r.paperYear?.toString(),
            "Q${r.question.number}${r.question.subLabel}").joinToString(" · ")
        ContentOrigin.AI_GENERATED -> "AI practice question"
        ContentOrigin.SAMPLE -> "Sample question"
        else -> r.moduleCode
    }
}

private fun parseList(json: String): List<String> = runCatching {
    val a = JSONArray(json); List(a.length()) { a.getString(it) }
}.getOrDefault(emptyList())

private fun com.smartstudy.ai.data.local.entity.MarkingGuideEntity?.keyTerms(): List<String> =
    this?.rubricJson?.let(::parseList) ?: emptyList()

/** Question types answered by picking an option rather than typing. */
internal val QuestionType.isChoice get() = this == QuestionType.MULTIPLE_CHOICE || this == QuestionType.TRUE_FALSE
