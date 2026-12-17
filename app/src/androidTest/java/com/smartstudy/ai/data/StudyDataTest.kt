package com.smartstudy.ai.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.documents.PaperImporter
import com.smartstudy.ai.data.local.entity.DocumentEntity
import com.smartstudy.ai.data.local.entity.DocumentPageEntity
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.data.remote.ApiClient
import com.smartstudy.ai.data.repository.AchievementRecorder
import com.smartstudy.ai.data.security.SecureStore
import com.smartstudy.ai.domain.model.DocumentCategory
import com.smartstudy.ai.domain.model.QuestionType
import com.smartstudy.ai.data.repository.ChallengeRepositoryImpl
import com.smartstudy.ai.data.repository.ProfileRepositoryImpl
import com.smartstudy.ai.data.repository.StudyRepositoryImpl
import com.smartstudy.ai.domain.model.LearningSettings
import com.smartstudy.ai.domain.model.NewModule
import com.smartstudy.ai.domain.model.OnboardingInput
import com.smartstudy.ai.domain.model.Rating
import com.smartstudy.ai.domain.model.SelfMark
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** Runs the real repositories against an in-memory database. */
@RunWith(AndroidJUnit4::class)
class StudyDataTest {
    private lateinit var db: SmartStudyDatabase
    private lateinit var study: StudyRepositoryImpl
    private lateinit var profiles: ProfileRepositoryImpl
    private lateinit var challenges: ChallengeRepositoryImpl
    private lateinit var papers: PaperImporter
    private val clock = Clock.fixed(Instant.parse("2026-12-15T08:00:00Z"), ZoneId.of("Africa/Mbabane"))

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, SmartStudyDatabase::class.java).allowMainThreadQueries().build()
        val settings = AppSettings(context)
        val achievements = AchievementRecorder(context, db, settings, clock)
        val api = ApiClient(settings, SecureStore(context))
        api.signOut() // tests run offline, rules only
        study = StudyRepositoryImpl(db, settings, clock, achievements)
        profiles = ProfileRepositoryImpl(db, settings, study, clock)
        challenges = ChallengeRepositoryImpl(db, settings, clock, api, achievements)
        papers = PaperImporter(db, api, settings, clock)
    }

    @After fun tearDown() = db.close()

    private suspend fun onboard(sample: Boolean) {
        profiles.completeOnboarding(OnboardingInput("Test", "Uni", "Faculty", "BSc IT", "Year 4", "Semester 1",
            listOf(NewModule("PRM 212", "Project Management", false)), LearningSettings()))
        if (sample) seedSampleModule(db, clock)
    }

    @Test fun sampleModuleFromOlderVersionsIsRemoved() = runTest {
        onboard(sample = true)
        study.removeSampleModules()
        assertEquals(listOf("PRM 212"), study.observeModules().first().map { it.code })
    }

    @Test fun onboardingCreatesHierarchyAndModules() = runTest {
        onboard(sample = false)
        val modules = study.observeModules().first()
        assertEquals(listOf("PRM 212"), modules.map { it.code })
        assertEquals("BSc IT", study.observeAcademicPath().filterNotNull().first().programme)
    }

    @Test fun duplicateModuleCodeIsRejected() = runTest {
        onboard(sample = false)
        assertTrue(study.addModule(NewModule("prm 212", "Again", false)).isFailure)
    }

    @Test fun dailyChallengeHasAtLeastTenQuestions() = runTest {
        onboard(sample = true)
        challenges.ensureTodayChallenge()
        val today = challenges.observeTodayChallenge().filterNotNull().first()
        assertTrue(today.target >= 10)
        assertEquals(10, today.questions.size)
        assertEquals(0, today.shortfall)
    }

    @Test fun emptyBankReportsShortfallNotSmallerTarget() = runTest {
        onboard(sample = false)
        challenges.ensureTodayChallenge()
        val today = challenges.observeTodayChallenge().filterNotNull().first()
        assertEquals(10, today.target)
        assertEquals(10, today.shortfall)
    }

    @Test fun wrongAnswerIsScheduledForRevision() = runTest {
        onboard(sample = true)
        val id = challenges.ensureTodayChallenge()
        val q = challenges.observeTodayChallenge().filterNotNull().first().questions.first { it.correctOptionIndex == null }
        challenges.submitAnswer(id, q.id, "no idea", null, SelfMark.WRONG, clock.millis())
        val schedule = db.revisionDao().get(com.smartstudy.ai.domain.model.ReviewItemType.EXAM_QUESTION, q.id)!!
        assertEquals(1, schedule.lapses)
        assertTrue(schedule.dueAt <= clock.millis() + 10 * 60 * 1000)
    }

    @Test fun ratingACardRemovesItFromDueList() = runTest {
        onboard(sample = true)
        val before = study.dueCards(50)
        study.rateCard(before.first().id, Rating.GOOD, 5)
        val after = study.dueCards(50)
        assertEquals(before.size - 1, after.size)
    }

    private suspend fun addDoc(moduleId: String, category: DocumentCategory, text: String): Pair<DocumentEntity, List<DocumentPageEntity>> {
        val id = java.util.UUID.randomUUID().toString()
        val doc = DocumentEntity(id, moduleId, category, "$category.txt", "text/plain", id, 10, "/dev/null", uploadedAt = 1, updatedAt = 1)
        db.documentDao().insert(doc)
        db.documentDao().insertPages(listOf(DocumentPageEntity(java.util.UUID.randomUUID().toString(), id, 1, text)))
        return doc to db.documentDao().pages(id)
    }

    @Test fun pastPaperBecomesQuestionBankWithGuide() = runTest {
        onboard(sample = false)
        val moduleId = study.observeModules().first().first().id
        val (paperDoc, paperPages) = addDoc(moduleId, DocumentCategory.PAST_PAPER, """
            Final Examination November 2024
            QUESTION 1
            (a) Define a project. [2 marks]
            (b) Compare Waterfall and Agile. [6 marks]
            QUESTION 2
            Which of the following is a project constraint? [1 mark]
            A. Scope
            B. Colour
            C. Font
            D. Music
        """.trimIndent())
        papers.importPaper(paperDoc, paperPages, null, null)
        val paper = db.paperDao().forModule(moduleId).single()
        assertEquals(2024, paper.year)
        val qs = db.paperDao().questions(paper.id)
        assertEquals(listOf(QuestionType.DEFINITION, QuestionType.COMPARE, QuestionType.MULTIPLE_CHOICE), qs.map { it.type })

        val (guideDoc, guidePages) = addDoc(moduleId, DocumentCategory.MARKING_GUIDE, """
            QUESTION 1
            (a) A temporary endeavour undertaken to create a unique product or result.
            (b) Waterfall is sequential; Agile is iterative with frequent feedback.
            QUESTION 2
            A. Scope
        """.trimIndent())
        assertEquals(3, papers.attachGuide(guideDoc, guidePages, paper.id))
        assertEquals(0, db.paperDao().questions(paper.id).first { it.type == QuestionType.MULTIPLE_CHOICE }.correctOptionIndex)
    }

    @Test fun unansweredQuestionsFromYesterdayAppearInCatchUp() = runTest {
        onboard(sample = true)
        val yesterdayClock = Clock.offset(clock, java.time.Duration.ofDays(-1))
        val settings = AppSettings(ApplicationProvider.getApplicationContext())
        val old = ChallengeRepositoryImpl(db, settings, yesterdayClock, ApiClient(settings, SecureStore(ApplicationProvider.getApplicationContext())),
            AchievementRecorder(ApplicationProvider.getApplicationContext(), db, settings, yesterdayClock))
        old.ensureTodayChallenge()
        val catchUp = challenges.observeCatchUp().first()
        assertEquals(10, catchUp.size)
        assertTrue(catchUp.all { it.challengeId != null })
    }
}
