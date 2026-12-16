package com.smartstudy.ai.data.documents

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.entity.DocumentEntity
import com.smartstudy.ai.domain.extraction.FileCheck
import com.smartstudy.ai.domain.extraction.FileTypeDetector
import com.smartstudy.ai.domain.extraction.StudyFileType
import com.smartstudy.ai.domain.model.DocumentCategory
import com.smartstudy.ai.work.ProcessDocumentWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.time.Clock
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Extra details for past papers and marking guides. */
data class PaperDetails(val year: Int? = null, val session: String? = null, val guideForPaperId: String? = null)

@Singleton
class DocumentImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: SmartStudyDatabase,
    private val clock: Clock,
) {
    private val dir = File(context.filesDir, "documents").apply { mkdirs() }

    /**
     * Validates the file by its bytes, copies it into private app storage (other apps cannot
     * read it), rejects duplicates by SHA-256, and queues text extraction and analysis.
     */
    suspend fun import(moduleId: String, uri: Uri, category: DocumentCategory, details: PaperDetails = PaperDetails()): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                var name = "document"
                var size = -1L
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        name = c.getString(0) ?: name
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
                val head = resolver.openInputStream(uri)?.use { s -> ByteArray(4096).let { b -> b.copyOf(s.read(b).coerceAtLeast(0)) } }
                    ?: error("Cannot open the file")
                val check = FileTypeDetector.check(name, if (size > 0) size else head.size.toLong(), head) {
                    resolver.openInputStream(uri)!!.use { s ->
                        ZipInputStream(s).use { z -> generateSequence { z.nextEntry?.name }.take(3000).toList() }
                    }
                }
                val type = when (check) {
                    is FileCheck.Rejected -> error(check.reason)
                    is FileCheck.Accepted -> check.type
                }

                val id = UUID.randomUUID().toString()
                val target = File(dir, "$id.${extension(type)}")
                val digest = MessageDigest.getInstance("SHA-256")
                var copied = 0L
                resolver.openInputStream(uri)!!.use { input ->
                    target.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val r = input.read(buf)
                            if (r < 0) break
                            copied += r
                            if (copied > FileTypeDetector.MAX_BYTES) { target.delete(); error("Files must be 25 MB or smaller.") }
                            digest.update(buf, 0, r)
                            out.write(buf, 0, r)
                        }
                    }
                }
                val sha = digest.digest().joinToString("") { "%02x".format(it) }
                if (db.documentDao().countSha(moduleId, sha) > 0) {
                    target.delete(); error("This file is already in this module.")
                }
                val now = clock.millis()
                db.documentDao().insert(
                    DocumentEntity(id = id, moduleId = moduleId, category = category, fileName = name.take(200), mimeType = type.mime,
                        sha256 = sha, sizeBytes = copied, localPath = target.absolutePath, uploadedAt = now, updatedAt = now),
                )
                enqueue(id, details)
                id
            }
        }

    /**
     * @param queue when set, documents in the same queue are analysed one after another
     *   (a bulk import must not hit the free AI tier with many requests at once).
     */
    fun enqueue(documentId: String, details: PaperDetails = PaperDetails(), allowAi: Boolean = true, queue: String? = null) {
        val data = Data.Builder().putString(ProcessDocumentWorker.DOC_ID, documentId)
            .putBoolean(ProcessDocumentWorker.ALLOW_AI, allowAi)
            .putInt(ProcessDocumentWorker.YEAR, details.year ?: -1)
            .putString(ProcessDocumentWorker.SESSION, details.session)
            .putString(ProcessDocumentWorker.GUIDE_FOR, details.guideForPaperId).build()
        val request = OneTimeWorkRequestBuilder<ProcessDocumentWorker>().setInputData(data).build()
        if (queue != null) WorkManager.getInstance(context).enqueueUniqueWork(queue, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        else WorkManager.getInstance(context).enqueueUniqueWork("doc-$documentId", ExistingWorkPolicy.KEEP, request)
    }

    suspend fun delete(documentId: String) = withContext(Dispatchers.IO) {
        db.documentDao().get(documentId)?.let { File(it.localPath).delete() }
        db.documentDao().delete(documentId)
    }

    private fun extension(t: StudyFileType) = when (t) {
        StudyFileType.PDF -> "pdf"; StudyFileType.DOCX -> "docx"; StudyFileType.PPTX -> "pptx"; StudyFileType.TEXT -> "txt"
        StudyFileType.JPEG -> "jpg"; StudyFileType.PNG -> "png"; StudyFileType.WEBP -> "webp"
    }
}
