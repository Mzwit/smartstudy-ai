package com.smartstudy.ai.data.features

import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.data.remote.ApiClient
import com.smartstudy.ai.data.remote.ApiException
import com.smartstudy.ai.data.remote.ApiPassage
import com.smartstudy.ai.data.remote.ApiTurn
import com.smartstudy.ai.data.remote.TutorBody
import com.smartstudy.ai.domain.retrieval.Passage
import com.smartstudy.ai.domain.retrieval.PassageRetriever
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

data class Citation(val pageId: String, val documentId: String, val label: String)

data class TutorReply(
    val text: String,
    val citations: List<Citation>,
    /** The reply includes explanation that is not in the student's notes. */
    val supplementary: Boolean,
    val followUps: List<String>,
    val online: Boolean,
    val notice: String?,
)

enum class TutorMode(val api: String, val label: String) {
    NORMAL("normal", "Explain"), SIMPLER("simpler", "Simpler please"), EXAMPLE("example", "Give an example"),
    TEST_ME("test_me", "Test me"), FIVE_MINUTES("five_minutes", "Teach me in 5 minutes"), WHY_WRONG("why_wrong", "Why was I wrong?"),
}

/**
 * Finds the passages in the student's own notes that answer the question (on the phone), and
 * only sends those to the AI. Offline, it shows the passages themselves, clearly labelled.
 */
@Singleton
class TutorService @Inject constructor(
    private val db: SmartStudyDatabase,
    private val api: ApiClient,
    private val settings: AppSettings,
) {
    private var cache: Pair<String?, PassageRetriever>? = null
    private var docIds: Map<String, String> = emptyMap()

    private suspend fun retriever(moduleId: String?): PassageRetriever {
        cache?.let { if (it.first == moduleId) return it.second }
        val pages = db.documentDao().studyPages(moduleId)
        docIds = pages.associate { it.pageId to it.documentId }
        return PassageRetriever(pages.map { Passage(it.pageId, it.documentName.substringBeforeLast('.'), it.pageNumber, it.text) })
            .also { cache = moduleId to it }
    }

    fun invalidate() { cache = null }

    suspend fun ask(message: String, mode: TutorMode, history: List<Pair<Boolean, String>>, moduleId: String?): TutorReply {
        val hits = retriever(moduleId).search(message + " " + history.takeLast(2).joinToString(" ") { it.second }, 5)
        fun cite(ids: List<String>) = ids.mapNotNull { id ->
            hits.firstOrNull { it.passage.pageId == id }?.passage?.let { Citation(id, docIds[id].orEmpty(), "${it.documentName} · p${it.pageNumber}") }
        }.distinctBy { it.pageId }
        val canUseAi = settings.device.first().aiEnabled && api.isSignedIn
        if (canUseAi) {
            try {
                val r = api.tutor(TutorBody(
                    message, hits.map { ApiPassage(it.passage.pageId, it.passage.documentName, it.passage.pageNumber, it.passage.text) },
                    mode.api, history.takeLast(10).map { ApiTurn(if (it.first) "student" else "tutor", it.second.take(3500)) },
                ))
                val clean = r.reply.replace(Regex("""\s*\[p:[^\]]+]"""), "")
                return TutorReply(clean, cite(r.citations), r.supplementary, r.followUps, online = true, notice = r.notice)
            } catch (e: ApiException) {
                if (!e.offline) return offline(hits.map { it.passage }, ::cite, "The tutor could not answer: ${e.message}")
            }
        }
        return offline(hits.map { it.passage }, ::cite, if (canUseAi) "You're offline, so here is what your notes say." else
            "AI tutor is off or you're not signed in. Here is what your notes say.")
    }

    private fun offline(passages: List<Passage>, cite: (List<String>) -> List<Citation>, notice: String): TutorReply {
        if (passages.isEmpty()) return TutorReply("I couldn't find this in your notes yet. Upload the lecture that covers it.", emptyList(), false, emptyList(), false, notice)
        val top = passages.take(3)
        return TutorReply(top.joinToString("\n\n") { "“${it.text.trim().take(500)}”" }, cite(top.map { it.pageId }), false, emptyList(), false, notice)
    }
}
