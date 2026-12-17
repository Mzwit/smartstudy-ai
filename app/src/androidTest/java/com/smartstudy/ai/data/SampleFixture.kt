package com.smartstudy.ai.data

import androidx.room.withTransaction
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.entity.ExamQuestionEntity
import com.smartstudy.ai.data.local.entity.LearningCardEntity
import com.smartstudy.ai.data.local.entity.MarkingGuideEntity
import com.smartstudy.ai.data.local.entity.ModuleEntity
import com.smartstudy.ai.data.local.entity.TopicEntity
import com.smartstudy.ai.domain.model.ContentOrigin
import org.json.JSONArray
import java.time.Clock
import java.util.UUID

/** Test data only: the module that older app versions added as a sample (code SAMPLE). The app no longer ships it. */
suspend fun seedSampleModule(db: SmartStudyDatabase, clock: Clock) {
    val hierarchy = db.hierarchyDao(); val cards = db.learningCardDao(); val exams = db.examDao()
    val semesterId = hierarchy.currentSemesterId() ?: error("onboard first")
    val now = clock.millis(); val moduleId = UUID.randomUUID().toString()
    db.withTransaction {
        hierarchy.insertModule(ModuleEntity(moduleId, semesterId, SampleContent.MODULE_CODE, SampleContent.MODULE_NAME,
            isProgramming = true, colorIndex = 5, createdAt = now, updatedAt = now))
        val topicIds = SampleContent.topics.associateWith { UUID.randomUUID().toString() }
        hierarchy.insertTopics(topicIds.map { (name, id) -> TopicEntity(id, moduleId, name, updatedAt = now) })
        cards.insertAll(SampleContent.cards.map { s ->
            LearningCardEntity(id = UUID.randomUUID().toString(), moduleId = moduleId, topicId = topicIds[s.topic],
                kind = s.kind, question = s.question, answer = s.answer, example = s.example,
                keyTerms = s.keyTerms.joinToString("|"), sourceLabel = "Sample content",
                origin = ContentOrigin.SAMPLE, createdAt = now, updatedAt = now)
        })
        val questions = SampleContent.questions.mapIndexed { i, s ->
            ExamQuestionEntity(id = UUID.randomUUID().toString(), paperId = null, moduleId = moduleId, topicId = topicIds[s.topic],
                number = "S${i + 1}", text = s.text, marks = s.marks, type = s.type, programmingLanguage = s.language,
                optionsJson = s.options.takeIf { it.isNotEmpty() }?.let { JSONArray(it).toString() },
                correctOptionIndex = s.correctOption, origin = ContentOrigin.SAMPLE, createdAt = now, updatedAt = now)
        }
        exams.insertQuestions(questions)
        exams.insertGuides(questions.zip(SampleContent.questions).map { (q, s) ->
            MarkingGuideEntity(id = UUID.randomUUID().toString(), questionId = q.id, documentId = null,
                expectedAnswer = s.expectedAnswer, rubricJson = JSONArray(s.keyTerms).toString(),
                origin = ContentOrigin.SAMPLE, updatedAt = now)
        })
    }
}
