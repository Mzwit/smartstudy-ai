package com.smartstudy.ai.data.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// Field names are camelCase here and snake_case on the wire (see ApiClient's naming strategy).

@Serializable data class RegisterBody(val email: String, val password: String, val displayName: String)
@Serializable data class LoginBody(val email: String, val password: String)
@Serializable data class RefreshBody(val refreshToken: String)
@Serializable data class Tokens(val accessToken: String, val refreshToken: String, val expiresIn: Int)
@Serializable data class Me(
    val id: String, val email: String, val displayName: String, val friendCode: String,
    val leaderboardOptIn: Boolean, val trainingConsent: Boolean,
)
@Serializable data class MePatch(val displayName: String? = null, val leaderboardOptIn: Boolean? = null)

@Serializable data class ApiPage(val id: String, val number: Int, val text: String)
@Serializable data class ExtractBody(val documentName: String, val pages: List<ApiPage>)
@Serializable data class ApiCard(
    val kind: String, val question: String, val answer: String, val keyTerms: List<String> = emptyList(),
    val example: String? = null, val pageId: String? = null, val topic: String? = null, val origin: String,
)
@Serializable data class ApiQuestion(
    val type: String, val text: String, val marks: Int, val expectedAnswer: String, val keyTerms: List<String> = emptyList(),
    val options: List<String> = emptyList(), val correctOption: Int? = null, val language: String? = null,
    val pageId: String? = null, val origin: String = "AI_GENERATED",
)
@Serializable data class ApiTopic(val name: String, val pageId: String? = null)
@Serializable data class ExtractResult(
    val cards: List<ApiCard> = emptyList(), val questions: List<ApiQuestion> = emptyList(), val topics: List<ApiTopic> = emptyList(),
    val summary: String? = null, val provider: String = "", val notice: String? = null,
)

@Serializable data class PaperBody(val pages: List<ApiPage>, val guidePages: List<ApiPage>? = null)
@Serializable data class ApiPaperQuestion(
    val number: String, val subLabel: String = "", val text: String, val marks: Int? = null, val type: String,
    val difficulty: Int = 3, val language: String? = null, val options: List<String> = emptyList(), val correctOption: Int? = null,
    val pageNumber: Int? = null, val topic: String? = null, val guideAnswer: String? = null,
)
@Serializable data class PaperResult(
    val questions: List<ApiPaperQuestion>, val year: Int? = null, val session: String? = null,
    val provider: String = "", val notice: String? = null,
)

@Serializable data class MarkBody(
    val question: String, val type: String, val marks: Int, val answer: String = "", val expectedAnswer: String? = null,
    val rubric: List<String>? = null, val language: String? = null, val selectedOption: Int? = null, val correctOption: Int? = null,
    val runOutput: String? = null,
)
@Serializable data class RubricPoint(val point: String, val awarded: Double, val max: Double)
@Serializable data class MarkResult(
    val marksAwarded: Double, val marksAvailable: Int, val isCorrect: Boolean, val feedback: String,
    val rubricPoints: List<RubricPoint> = emptyList(), val misconceptions: List<String> = emptyList(),
    val improvedAnswer: String? = null, val similarQuestion: String? = null, val evaluator: String = "", val provisional: Boolean = false,
)

@Serializable data class ApiPassage(val pageId: String, val documentName: String, val pageNumber: Int, val text: String)
@Serializable data class ApiTurn(val role: String, val text: String)
@Serializable data class TutorBody(val message: String, val passages: List<ApiPassage>, val mode: String = "normal", val history: List<ApiTurn> = emptyList())
@Serializable data class TutorResult(
    val reply: String, val citations: List<String> = emptyList(), val supplementary: Boolean = false,
    val followUps: List<String> = emptyList(), val provider: String = "", val notice: String? = null,
)

@Serializable data class GenerateBody(val pages: List<ApiPage>, val types: List<String>, val count: Int, val language: String? = null)
@Serializable data class GenerateResult(val questions: List<ApiQuestion>, val provider: String = "", val notice: String? = null)

@Serializable data class RunBody(val language: String, val code: String, val stdin: String = "")
@Serializable data class RunResult(val compiled: Boolean, val stdout: String, val stderr: String, val exitCode: Int? = null, val timedOut: Boolean)

@Serializable data class AiStatus(val provider: String, val aiEnabled: Boolean)

@Serializable data class SyncRow(val table: String, val id: String, val updatedAt: Long, val deleted: Boolean = false, val data: JsonObject)
@Serializable data class PushBody(val rows: List<SyncRow>)
@Serializable data class PushResult(val accepted: Int, val ignoredOlder: Int, val rejectedTables: List<String>, val serverSeq: Long)
@Serializable data class PullResult(val rows: List<SyncRow>, val serverSeq: Long, val hasMore: Boolean)

@Serializable data class XpBody(val week: String, val xp: Int)
@Serializable data class FriendBody(val friendCode: String)
@Serializable data class FriendAdded(val displayName: String)
@Serializable data class LeaderEntry(val displayName: String, val xp: Int, val isYou: Boolean)
