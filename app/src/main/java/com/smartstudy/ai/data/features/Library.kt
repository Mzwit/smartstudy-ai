package com.smartstudy.ai.data.features

import android.net.Uri
import com.smartstudy.ai.data.documents.DocumentImporter
import com.smartstudy.ai.data.documents.PaperDetails
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.dao.PaperRow
import com.smartstudy.ai.data.local.dao.QuestionBankRow
import com.smartstudy.ai.data.local.entity.DocumentEntity
import com.smartstudy.ai.data.local.entity.DocumentPageEntity
import com.smartstudy.ai.data.local.entity.ModuleEntity
import com.smartstudy.ai.domain.model.DocumentCategory
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/** Everything the module screens need: files, pages, past papers and the question bank. */
@Singleton
class LibraryRepository @Inject constructor(
    private val db: SmartStudyDatabase,
    private val importer: DocumentImporter,
) {
    suspend fun module(id: String): ModuleEntity? = db.hierarchyDao().getModule(id)
    fun documents(moduleId: String): Flow<List<DocumentEntity>> = db.documentDao().observeForModule(moduleId)
    fun document(id: String): Flow<DocumentEntity?> = db.documentDao().observe(id)
    fun pages(documentId: String): Flow<List<DocumentPageEntity>> = db.documentDao().observePages(documentId)
    fun papers(moduleId: String): Flow<List<PaperRow>> = db.paperDao().observeForModule(moduleId)
    fun questionBank(moduleId: String): Flow<List<QuestionBankRow>> = db.paperDao().observeBank(moduleId)

    suspend fun upload(moduleId: String, uri: Uri, category: DocumentCategory, details: PaperDetails): Result<String> =
        importer.import(moduleId, uri, category, details)

    fun retry(documentId: String) = importer.enqueue(documentId)
    suspend fun delete(documentId: String) = importer.delete(documentId)

    /** Called at app start: documents left half-processed (e.g. phone restarted) resume. */
    suspend fun resumeUnfinished() = db.documentDao().unfinished().forEach { importer.enqueue(it.id) }
}
