package com.smartstudy.ai.domain.model

import com.smartstudy.ai.domain.progress.Achievement
import com.smartstudy.ai.domain.progress.StudyLevel
import java.time.LocalTime

data class UserProfile(val id: String, val displayName: String)

data class LearningSettings(
    val notificationsPerDay: Int = 10,
    val activeStart: LocalTime = LocalTime.of(7, 0),
    val activeEnd: LocalTime = LocalTime.of(21, 30),
    val quietStart: LocalTime = LocalTime.of(22, 0),
    val quietEnd: LocalTime = LocalTime.of(6, 30),
    val dailyQuestionTarget: Int = 10,
    val floatingCardsEnabled: Boolean = false,
)

data class NewModule(val code: String, val name: String, val isProgramming: Boolean)

/** Everything onboarding collects; only [displayName] is required. */
data class OnboardingInput(
    val displayName: String,
    val university: String,
    val faculty: String,
    val programme: String,
    val academicYear: String,
    val semester: String,
    val modules: List<NewModule>,
    val loadSampleContent: Boolean,
    val settings: LearningSettings,
)

data class AcademicPath(val semesterId: String, val programme: String, val year: String, val semester: String)

data class ModuleSummary(
    val id: String,
    val code: String,
    val name: String,
    val isProgramming: Boolean,
    val colorIndex: Int,
    val lectureCount: Int,
    val paperCount: Int,
    val cardCount: Int,
    val questionCount: Int,
    val masteredPercent: Int,
    val isSample: Boolean,
)

data class StudyCard(
    val id: String,
    val moduleId: String,
    val moduleName: String,
    val kind: CardKind,
    val question: String,
    val answer: String,
    val example: String?,
    val keyTerms: List<String>,
    val sourceLabel: String?,
    val origin: ContentOrigin,
    val bookmarked: Boolean,
    val status: MemoryStatus,
)

data class ChallengeQuestion(
    val id: String,
    val position: Int,
    val moduleName: String,
    val type: QuestionType,
    val text: String,
    val marks: Int,
    val sourceLabel: String,
    val origin: ContentOrigin,
    val options: List<String>,
    val correctOptionIndex: Int?,
    val expectedAnswer: String?,
    val keyTerms: List<String>,
    val programmingLanguage: String?,
    val status: ChallengeItemStatus,
    /** Set for catch-up questions, which belong to an earlier day's challenge. */
    val challengeId: String? = null,
    val difficulty: Int = 3,
)

data class TodayChallenge(
    val challengeId: String,
    val target: Int,
    val questions: List<ChallengeQuestion>,
    val answered: Int,
    val correct: Int,
    val marksAwarded: Double,
    val marksAvailable: Int,
    /** Questions still missing from the bank to reach [target]; shown, never hidden. */
    val shortfall: Int,
)

/** A mark from the online examiner (AI) to store instead of the on-device estimate. */
data class ExternalMark(
    val marksAwarded: Double,
    val isCorrect: Boolean,
    val feedback: String,
    val improvedAnswer: String?,
    val evaluator: String,
)

/** Result of running code in the server sandbox, saved with the attempt. */
data class CodeRun(val language: String, val code: String, val compiled: Boolean?, val stdout: String?, val stderr: String?)

/** How the student judged their own answer after seeing the model answer. */
enum class SelfMark { CORRECT, PARTLY, WRONG }

data class WeakTopic(val name: String, val moduleCode: String, val accuracyPercent: Int)

data class DayActivity(val epochDay: Long, val itemsDone: Int)

data class ModuleProgress(val name: String, val accuracyPercent: Int, val attempted: Int, val moduleId: String = "")

data class ProgressSummary(
    val questionsAttempted: Int,
    val questionsCorrect: Int,
    val accuracyPercent: Int,
    val streakDays: Int,
    val secondsStudied: Long,
    val itemsMastered: Int,
    val itemsTracked: Int,
    val readinessPercent: Int,
    val totalXp: Int,
    val level: StudyLevel,
    val modules: List<ModuleProgress>,
    val week: List<DayActivity>,
    val unlocked: Set<Achievement>,
    val weakTopics: List<WeakTopic>,
)
