package com.smartstudy.ai.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.smartstudy.ai.data.documents.ConceptAnalyzer
import com.smartstudy.ai.data.documents.PaperImporter
import com.smartstudy.ai.data.documents.TextExtractor
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.entity.DocumentPageEntity
import com.smartstudy.ai.domain.model.DocumentCategory
import com.smartstudy.ai.domain.model.DocumentStatus
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Clock
import java.util.UUID

/** Extracts text from an uploaded file, then builds cards (notes) or questions (papers, guides). */
@HiltWorker
class ProcessDocumentWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val db: SmartStudyDatabase,
    private val extractor: TextExtractor,
    private val concepts: ConceptAnalyzer,
    private val papers: PaperImporter,
    private val clock: Clock,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(DOC_ID) ?: return Result.failure()
        val doc = db.documentDao().get(id) ?: return Result.success()
        val dao = db.documentDao()
        return try {
            var pages = dao.pages(id)
            if (pages.isEmpty()) {
                dao.setStatus(id, DocumentStatus.EXTRACTING, null, 0, clock.millis())
                val extracted = extractor.extract(doc)
                dao.insertPages(extracted.map { DocumentPageEntity(UUID.randomUUID().toString(), id, it.page.number, it.page.text, it.ocrUsed) })
                pages = dao.pages(id)
                dao.setStatus(id, DocumentStatus.EXTRACTED, null, pages.size, clock.millis())
            }
            val note: String? = when (doc.category) {
                DocumentCategory.PAST_PAPER -> papers.importPaper(doc, pages, inputData.getInt(YEAR, -1).takeIf { it > 0 }, inputData.getString(SESSION))
                DocumentCategory.MARKING_GUIDE -> inputData.getString(GUIDE_FOR)?.let { paperId ->
                    val n = papers.attachGuide(doc, pages, paperId)
                    if (n == 0) "No answers could be matched to that paper's question numbers." else "Matched answers to $n questions."
                } ?: "Choose which paper this guide belongs to."
                DocumentCategory.ASSIGNMENT -> null
                else -> concepts.analyze(doc, pages, inputData.getBoolean(ALLOW_AI, true))
            }
            dao.setStatus(id, DocumentStatus.ANALYSED, note, pages.size, clock.millis())
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 2 && e is java.io.IOException) return Result.retry()
            dao.setStatus(id, DocumentStatus.FAILED, e.message ?: "Could not read this file", 0, clock.millis())
            Result.failure()
        }
    }

    companion object {
        const val DOC_ID = "doc_id"
        const val YEAR = "year"
        const val SESSION = "session"
        const val GUIDE_FOR = "guide_for"
        const val ALLOW_AI = "allow_ai"
    }
}
