package com.smartstudy.ai.data.documents

import android.content.Context
import androidx.room.withTransaction
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.entity.DocumentEntity
import com.smartstudy.ai.data.local.entity.DocumentPageEntity
import com.smartstudy.ai.data.local.entity.ExamPaperEntity
import com.smartstudy.ai.data.local.entity.ExamQuestionEntity
import com.smartstudy.ai.data.local.entity.ModuleEntity
import com.smartstudy.ai.domain.model.ContentOrigin
import com.smartstudy.ai.domain.model.DocumentStatus
import com.smartstudy.ai.domain.model.QuestionType
import com.smartstudy.ai.domain.studyos.StudyOs
import com.smartstudy.ai.domain.studyos.StudyOsContent
import com.smartstudy.ai.domain.studyos.StudyOsModule
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class StudyOsImportResult(
    val modules: List<String>,
    val newDocuments: Int,
    val newPapers: Int,
    val newQuestions: Int,
    val skipped: Int,
) {
    val summary: String
        get() = buildString {
            append("Imported ${modules.joinToString(", ")}: ")
            append("$newDocuments units of notes and $newPapers past papers ($newQuestions questions).")
            if (skipped > 0) append(" $skipped items were already here and were left as they were.")
            if (newDocuments > 0) append(" Flashcards and practice questions are being built from the notes in the background.")
        }
}

/**
 * Brings the student's StudyOS modules into the app: downloads the encrypted content file,
 * unlocks it on the phone with their StudyOS passcode, and stores each unit as an already-read
 * document (so the normal analysis builds cards and questions) and each past paper in the
 * question bank. Running it again adds only what is new.
 */
@Singleton
class StudyOsImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: SmartStudyDatabase,
    private val documents: DocumentImporter,
    private val clock: Clock,
) {
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val dir = File(context.filesDir, "documents").apply { mkdirs() }

    suspend fun import(passcode: String, site: String = StudyOs.DEFAULT_SITE, progress: (String) -> Unit = {}): Result<StudyOsImportResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(passcode.isNotBlank()) { "Enter your StudyOS passcode" }
                val base = site.trim().ifEmpty { StudyOs.DEFAULT_SITE }.let { if (it.endsWith("/")) it else "$it/" }
                require(base.startsWith("https://")) { "The StudyOS address must start with https://" }
                val semesterId = db.hierarchyDao().currentSemesterId() ?: error("Finish setting up the app first")

                progress("Downloading from StudyOS…")
                val salt = StudyOs.parseSalt(String(get(base + "data/salt.json"), Charsets.UTF_8))
                val blob = get(base + "data/content.bin")
                progress("Unlocking with your passcode…")
                val content = withContext(Dispatchers.Default) { StudyOs.open(salt, blob, passcode) }
                save(content, semesterId, progress)
            }
        }

    private fun get(url: String): ByteArray {
        val response = try {
            http.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build()).execute()
        } catch (e: IOException) {
            throw IOException("Could not reach StudyOS. Check your internet connection.", e)
        }
        response.use {
            if (!it.isSuccessful) throw IOException("StudyOS answered ${it.code} for ${url.substringAfterLast('/')}")
            return it.body?.bytes() ?: throw IOException("StudyOS sent an empty file")
        }
    }

    private suspend fun save(content: StudyOsContent, semesterId: String, progress: (String) -> Unit): StudyOsImportResult {
        val now = clock.millis()
        val queue = "studyos-import"
        var docs = 0; var papers = 0; var questions = 0; var skipped = 0
        val moduleIds = HashMap<String, String>()

        for (m in content.modules) {
            progress("Adding ${m.code} ${m.title}…")
            val moduleId = module(m, semesterId, now).also { moduleIds[m.code.uppercase()] = it }
            for (unit in m.units) {
                val pages = StudyOs.pages(unit)
                if (pages.isEmpty()) continue
                val text = pages.joinToString("\n\n\u000C") { it.text }
                val sha = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
                if (db.documentDao().countSha(moduleId, sha) > 0) { skipped++; continue }
                val id = UUID.randomUUID().toString()
                val file = File(dir, "$id.txt").apply { writeText(text) }
                db.withTransaction {
                    db.documentDao().insert(
                        DocumentEntity(id = id, moduleId = moduleId, category = StudyOs.category(unit),
                            fileName = StudyOs.documentName(m, unit), mimeType = "text/plain", sha256 = sha,
                            sizeBytes = file.length(), localPath = file.absolutePath, pageCount = pages.size,
                            status = DocumentStatus.EXTRACTED, uploadedAt = now, updatedAt = now),
                    )
                    db.documentDao().insertPages(pages.map { DocumentPageEntity(UUID.randomUUID().toString(), id, it.number, it.text) })
                }
                documents.enqueue(id, allowAi = StudyOs.useAi(unit), queue = queue)
                docs++
            }
        }

        progress("Adding past papers…")
        val year = LocalDate.now(clock).year
        for (p in content.papers) {
            val moduleId = moduleIds[p.module.uppercase()] ?: continue
            val y = StudyOs.paperYear(p, year)
            val session = StudyOs.paperSession(p)
            if (db.paperDao().find(moduleId, y, session) != null) { skipped++; continue }
            val parsed = StudyOs.questions(p)
            if (parsed.isEmpty()) continue
            val paperId = UUID.randomUUID().toString()
            db.withTransaction {
                db.paperDao().insertPaper(ExamPaperEntity(paperId, moduleId, null, y, session, StudyOs.totalMarks(p), now))
                for (q in parsed) {
                    val ok = db.paperDao().insertQuestion(
                        ExamQuestionEntity(UUID.randomUUID().toString(), paperId, moduleId, null, q.number, q.subLabel, q.text.take(6000),
                            marks = q.marks ?: defaultMarks(q.type), type = q.type, difficulty = q.difficulty,
                            programmingLanguage = q.language, origin = ContentOrigin.PAST_PAPER, createdAt = now, updatedAt = now),
                    )
                    if (ok != -1L) questions++
                }
            }
            papers++
        }
        return StudyOsImportResult(content.modules.map { it.code }, docs, papers, questions, skipped)
    }

    /** Uses the module with the same code in the current semester, bringing it back if it was deleted. */
    private suspend fun module(m: StudyOsModule, semesterId: String, now: Long): String {
        val dao = db.hierarchyDao()
        dao.moduleByCode(semesterId, m.code)?.let { existing ->
            if (existing.deletedAt != null) dao.restoreModule(existing.id, now)
            return existing.id
        }
        val id = UUID.randomUUID().toString()
        dao.insertModule(
            ModuleEntity(id = id, semesterId = semesterId, code = m.code.uppercase().take(20), name = m.title.take(120),
                isProgramming = StudyOs.isProgramming(m), colorIndex = dao.countModules() % 6, createdAt = now, updatedAt = now),
        )
        return id
    }

    private fun defaultMarks(t: QuestionType) = when (t) {
        QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE -> 1
        QuestionType.DEFINITION -> 2
        QuestionType.PROGRAMMING, QuestionType.ALGORITHM_DESIGN, QuestionType.SCENARIO -> 10
        else -> 4
    }
}
