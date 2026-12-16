package com.smartstudy.ai.data.documents

import androidx.room.withTransaction
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.entity.DefinitionEntity
import com.smartstudy.ai.data.local.entity.DocumentEntity
import com.smartstudy.ai.data.local.entity.DocumentPageEntity
import com.smartstudy.ai.data.local.entity.ExamPaperEntity
import com.smartstudy.ai.data.local.entity.ExamQuestionEntity
import com.smartstudy.ai.data.local.entity.LearningCardEntity
import com.smartstudy.ai.data.local.entity.MarkingGuideEntity
import com.smartstudy.ai.data.local.entity.TopicEntity
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.data.remote.ApiClient
import com.smartstudy.ai.data.remote.ApiException
import com.smartstudy.ai.data.remote.ApiPage
import com.smartstudy.ai.data.remote.ExtractBody
import com.smartstudy.ai.data.remote.PaperBody
import com.smartstudy.ai.domain.evaluation.OfflineAnswerEvaluator
import com.smartstudy.ai.domain.extraction.ExtractedPage
import com.smartstudy.ai.domain.extraction.RuleBasedConceptExtractor
import com.smartstudy.ai.domain.model.CardKind
import com.smartstudy.ai.domain.model.ContentOrigin
import com.smartstudy.ai.domain.model.QuestionType
import com.smartstudy.ai.domain.papers.ParsedQuestion
import com.smartstudy.ai.domain.papers.PastPaperParser
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** "Lecture 3 · slide 12" style labels; slides for decks, pages otherwise. */
internal fun sourceLabel(doc: DocumentEntity, page: Int): String {
    val unit = if (doc.mimeType.endsWith("presentation")) "slide" else if (doc.mimeType.endsWith("document")) "section" else "page"
    return "${doc.fileName.substringBeforeLast('.')} · $unit $page"
}

private fun json(list: List<String>) = JSONArray(list).toString()

@Singleton
class ConceptAnalyzer @Inject constructor(
    private val db: SmartStudyDatabase,
    private val api: ApiClient,
    private val settings: AppSettings,
    private val clock: Clock,
) {
    /** @return a note for the student when AI could not be used, else null. */
    suspend fun analyze(doc: DocumentEntity, pages: List<DocumentPageEntity>, allowAi: Boolean = true): String? {
        val byNumber = pages.associateBy { it.pageNumber }
        val now = clock.millis()
        val topicIds = HashMap<String, String>()
        suspend fun topic(name: String?): String? {
            if (name.isNullOrBlank()) return null
            return topicIds.getOrPut(name.lowercase()) {
                db.contentDao().topicByName(doc.moduleId, name)?.id ?: UUID.randomUUID().toString().also {
                    db.contentDao().insertTopic(TopicEntity(it, doc.moduleId, name.take(100), updatedAt = now))
                }
            }
        }

        // 1. Rules: always, on the device, no network.
        val r = RuleBasedConceptExtractor.extract(pages.map { ExtractedPage(it.pageNumber, it.text) })
        val existingCards = db.contentDao().cardQuestions(doc.moduleId).toMutableSet()
        val existingQs = db.contentDao().questionTexts(doc.moduleId).toMutableSet()
        db.withTransaction {
            r.topics.forEach { topic(it.name) }
            db.contentDao().insertDefinitions(r.definitions.mapNotNull { d ->
                val tId = topic(d.topic) ?: topic(doc.fileName.substringBeforeLast('.')) ?: return@mapNotNull null
                DefinitionEntity(UUID.randomUUID().toString(), tId, d.term.take(120), d.definition, byNumber[d.page]?.id, ContentOrigin.LECTURE_MATERIAL, now)
            })
            db.learningCardDao().insertAll(r.cards.filter { existingCards.add(it.question.lowercase()) }.map { c ->
                LearningCardEntity(UUID.randomUUID().toString(), doc.moduleId, topic(c.topic), c.kind, c.question, c.answer, c.example,
                    c.keyTerms.joinToString("|"), byNumber[c.page]?.id, sourceLabel(doc, c.page), ContentOrigin.LECTURE_MATERIAL,
                    createdAt = now, updatedAt = now)
            })
            insertQuestions(doc, r.questions.filter { existingQs.add(it.text.lowercase()) }.map { q ->
                NewQ(q.type, q.text, q.marks, q.expectedAnswer, q.keyTerms, q.options, q.correctOption, q.language,
                    byNumber[q.page]?.id, topic(q.topic), ContentOrigin.PRACTICE_FROM_NOTES)
            }, now)
        }

        // 2. AI, when signed in and allowed. Its output is labelled by the server (lecture vs AI wording).
        if (!allowAi || !settings.device.first().aiEnabled || !api.isSignedIn) return null
        val byId = pages.associateBy { it.id }
        return try {
            for (chunk in pages.chunked(40)) {
                val res = api.extract(ExtractBody(doc.fileName, chunk.map { ApiPage(it.id, it.pageNumber, it.text.take(20_000)) }))
                db.withTransaction {
                    db.learningCardDao().insertAll(res.cards.filter { existingCards.add(it.question.lowercase()) }.map { c ->
                        val page = c.pageId?.let(byId::get)
                        LearningCardEntity(UUID.randomUUID().toString(), doc.moduleId, topic(c.topic),
                            runCatching { CardKind.valueOf(c.kind) }.getOrDefault(CardKind.CONCEPT), c.question.take(500), c.answer,
                            c.example, c.keyTerms.joinToString("|"), page?.id, page?.let { sourceLabel(doc, it.pageNumber) },
                            if (c.origin == "LECTURE_MATERIAL") ContentOrigin.LECTURE_MATERIAL else ContentOrigin.AI_GENERATED,
                            createdAt = now, updatedAt = now)
                    })
                    insertQuestions(doc, res.questions.filter { existingQs.add(it.text.lowercase()) }.mapNotNull { q ->
                        val type = runCatching { QuestionType.valueOf(q.type) }.getOrNull() ?: return@mapNotNull null
                        NewQ(type, q.text, q.marks, q.expectedAnswer, q.keyTerms, q.options, q.correctOption, q.language,
                            q.pageId?.let(byId::get)?.id, null, ContentOrigin.AI_GENERATED)
                    }, now)
                }
                res.notice?.let { return it }
            }
            null
        } catch (e: ApiException) {
            if (e.offline) "Analysed on this phone. AI analysis runs next time you are online." else "AI analysis failed: ${e.message}"
        }
    }

    internal data class NewQ(
        val type: QuestionType, val text: String, val marks: Int, val expected: String, val keyTerms: List<String>,
        val options: List<String>, val correct: Int?, val language: String?, val pageId: String?, val topicId: String?, val origin: ContentOrigin,
    )

    private suspend fun insertQuestions(doc: DocumentEntity, qs: List<NewQ>, now: Long) {
        qs.forEachIndexed { i, q ->
            val id = UUID.randomUUID().toString()
            val ok = db.paperDao().insertQuestion(
                ExamQuestionEntity(id, null, doc.moduleId, q.topicId, "N${now % 100000}-$i", text = q.text.take(4000), marks = q.marks.coerceIn(1, 50),
                    type = q.type, difficulty = 2, programmingLanguage = q.language,
                    optionsJson = q.options.takeIf { it.size >= 2 }?.let(::json),
                    correctOptionIndex = q.correct?.takeIf { q.options.size >= 2 && it in q.options.indices },
                    origin = q.origin, createdAt = now, updatedAt = now),
            )
            if (ok != -1L) db.examDao().insertGuides(listOf(MarkingGuideEntity(UUID.randomUUID().toString(), id, doc.id, q.expected, json(q.keyTerms), q.origin, now)))
        }
    }
}

@Singleton
class PaperImporter @Inject constructor(
    private val db: SmartStudyDatabase,
    private val api: ApiClient,
    private val settings: AppSettings,
    private val clock: Clock,
) {
    private suspend fun useAi() = settings.device.first().aiEnabled && api.isSignedIn

    /** Builds the question bank from a past paper. Returns a note when AI was not used. */
    suspend fun importPaper(doc: DocumentEntity, pages: List<DocumentPageEntity>, year: Int?, session: String?): String? {
        val extracted = pages.map { ExtractedPage(it.pageNumber, it.text) }
        val rules = PastPaperParser.parse(extracted)
        var note: String? = null
        val parsed: List<ParsedQuestion> = if (useAi()) {
            try {
                val res = api.parsePaper(PaperBody(pages.map { ApiPage(it.id, it.pageNumber, it.text.take(20_000)) }))
                note = res.notice
                res.questions.mapNotNull { q ->
                    val type = runCatching { QuestionType.valueOf(q.type) }.getOrNull() ?: return@mapNotNull null
                    ParsedQuestion(q.number, q.subLabel, q.text, q.marks, type, q.difficulty, q.language, q.options, q.pageNumber ?: 1)
                }.ifEmpty { rules.questions }
            } catch (e: ApiException) {
                note = "Read on this phone; AI reading was not available."; rules.questions
            }
        } else rules.questions
        if (parsed.isEmpty()) error("No numbered questions were found. Check that this is an exam paper.")

        val now = clock.millis()
        val y = year ?: rules.info.year ?: LocalDate.now(clock).year
        var s = session?.takeIf { it.isNotBlank() } ?: rules.info.session ?: "Main"
        var n = 2
        while (db.paperDao().find(doc.moduleId, y, s) != null) s = "${s.substringBefore(" (")} (${n++})"
        val paperId = UUID.randomUUID().toString()
        db.withTransaction {
            db.paperDao().insertPaper(ExamPaperEntity(paperId, doc.moduleId, doc.id, y, s, rules.info.totalMarks, now))
            parsed.distinctBy { it.key }.forEach { q ->
                db.paperDao().insertQuestion(
                    ExamQuestionEntity(UUID.randomUUID().toString(), paperId, doc.moduleId, null, q.number, q.subLabel, q.text.take(6000),
                        marks = q.marks ?: defaultMarks(q.type), type = q.type, difficulty = q.difficulty, programmingLanguage = q.language,
                        optionsJson = q.options.takeIf { it.size >= 2 }?.let(::json), origin = ContentOrigin.PAST_PAPER,
                        createdAt = now, updatedAt = now),
                )
            }
        }
        return note
    }

    /** Matches a marking guide to an existing paper's questions; returns how many were matched. */
    suspend fun attachGuide(doc: DocumentEntity, pages: List<DocumentPageEntity>, paperId: String): Int {
        val questions = db.paperDao().questions(paperId)
        if (questions.isEmpty()) error("That paper has no questions yet")
        val keyed = questions.associateBy { it.number + it.subLabel }
        val answers: Map<String, String> = run {
            if (useAi()) {
                val paperPages = db.paperDao().forModule(doc.moduleId).firstOrNull { it.id == paperId }?.documentId
                    ?.let { db.documentDao().pages(it) }.orEmpty()
                runCatching {
                    api.parsePaper(PaperBody(paperPages.map { ApiPage(it.id, it.pageNumber, it.text.take(20_000)) },
                        pages.map { ApiPage(it.id, it.pageNumber, it.text.take(20_000)) }))
                }.getOrNull()?.questions?.mapNotNull { q -> q.guideAnswer?.let { (q.number + q.subLabel) to it } }?.toMap()
                    ?.takeIf { it.isNotEmpty() }?.let { return@run it }
            }
            val guide = PastPaperParser.parse(pages.map { ExtractedPage(it.pageNumber, it.text) }).questions
            val asParsed = questions.map { ParsedQuestion(it.number, it.subLabel, it.text, it.marks, it.type, it.difficulty, null, emptyList(), 1) }
            PastPaperParser.matchGuide(asParsed, guide)
        }
        val now = clock.millis()
        var matched = 0
        db.withTransaction {
            for ((key, answer) in answers) {
                val q = keyed[key] ?: continue
                val terms = OfflineAnswerEvaluator.contentWords(answer).groupingBy { it }.eachCount()
                    .entries.sortedByDescending { it.value * 10 + it.key.length }.take(6).map { it.key }
                db.paperDao().replaceGuide(MarkingGuideEntity(UUID.randomUUID().toString(), q.id, doc.id, answer, json(terms), ContentOrigin.PAST_PAPER, now))
                // A multiple-choice guide answer such as "C" or "C. Compilation" sets the correct option.
                val opts = q.optionsJson?.let { JSONArray(it) }
                if (opts != null) {
                    val letter = Regex("""^\(?([A-Da-d])[.)\s]""").find(answer.trim() + " ")?.groupValues?.get(1)?.uppercase()?.first()
                    val idx = letter?.let { it - 'A' } ?: (0 until opts.length()).firstOrNull { answer.contains(opts.getString(it), ignoreCase = true) }
                    if (idx != null && idx in 0 until opts.length()) db.paperDao().setCorrectOption(q.id, idx, now)
                }
                matched++
            }
        }
        return matched
    }

    private fun defaultMarks(t: QuestionType) = when (t) {
        QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE -> 1
        QuestionType.DEFINITION -> 2
        QuestionType.PROGRAMMING, QuestionType.ALGORITHM_DESIGN, QuestionType.SCENARIO -> 10
        else -> 4
    }
}
