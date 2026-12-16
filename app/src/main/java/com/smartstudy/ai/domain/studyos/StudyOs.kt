package com.smartstudy.ai.domain.studyos

import com.smartstudy.ai.domain.extraction.ExtractedPage
import com.smartstudy.ai.domain.model.DocumentCategory
import com.smartstudy.ai.domain.papers.ParsedQuestion
import com.smartstudy.ai.domain.papers.PastPaperParser
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/*
 * StudyOS (the student's passcode-protected study website) keeps its modules in one file,
 * data/content.bin: AES-256-GCM, 12-byte IV first, key from PBKDF2-HMAC-SHA256 of the
 * passcode with the salt and iteration count in data/salt.json. These types and functions
 * mirror that format so the app can unlock and import it on the phone. Nothing is sent anywhere.
 */

@Serializable
data class StudyOsSalt(val salt: String, val iter: Int, val check: String)

@Serializable
data class StudyOsContent(val modules: List<StudyOsModule> = emptyList(), val papers: List<StudyOsPaper> = emptyList())

@Serializable
data class StudyOsModule(val code: String, val title: String, val short: String? = null, val units: List<StudyOsUnit> = emptyList())

@Serializable
data class StudyOsUnit(
    val id: String,
    val num: Int = 0,
    val title: String,
    /** null for lecture notes; "slides", "answers" or "reference" otherwise. */
    val kind: String? = null,
    val label: String? = null,
    val source: String? = null,
    val pages: List<StudyOsPage> = emptyList(),
)

@Serializable
data class StudyOsPage(val n: Int = 0, val text: String = "")

@Serializable
data class StudyOsPaper(
    val id: String,
    val module: String,
    val title: String,
    val year: String? = null,
    val instr: String? = null,
    val text: String = "",
    val qs: List<StudyOsQuestion>? = null,
)

@Serializable
data class StudyOsQuestion(val n: Int, val title: String? = null, val parts: List<StudyOsPart> = emptyList())

@Serializable
data class StudyOsPart(val label: String, val text: String, val marks: Int? = null)

class WrongPasscodeException : Exception("That passcode does not open StudyOS. Use the same passcode as on the website.")

object StudyOs {
    const val DEFAULT_SITE = "https://mzwit.github.io/studyos/"
    private const val CHECK = "studyos-ok"
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** Same rule as the website: case, spaces, underscores and dash styles do not matter. */
    fun normalisePasscode(raw: String): String =
        raw.trim().lowercase().replace(Regex("[\\s_‐-―−]+"), "-")

    fun deriveKey(passcode: String, salt: StudyOsSalt): ByteArray {
        val spec = PBEKeySpec(normalisePasscode(passcode).toCharArray(), Base64.getDecoder().decode(salt.salt), salt.iter, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    fun decrypt(key: ByteArray, blob: ByteArray): ByteArray {
        require(blob.size > 28) { "The StudyOS file is damaged" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, blob, 0, 12))
        return cipher.doFinal(blob, 12, blob.size - 12)
    }

    fun parseSalt(text: String): StudyOsSalt = json.decodeFromString(text)

    /** Unlocks StudyOS content. Throws [WrongPasscodeException] when the passcode does not match. */
    fun open(salt: StudyOsSalt, content: ByteArray, passcode: String): StudyOsContent {
        val key = deriveKey(passcode, salt)
        val ok = try {
            String(decrypt(key, Base64.getDecoder().decode(salt.check))) == CHECK
        } catch (e: AEADBadTagException) {
            false
        }
        if (!ok) throw WrongPasscodeException()
        return json.decodeFromString(String(decrypt(key, content), Charsets.UTF_8))
    }

    // ---- Mapping into SmartStudy's own structure ----

    /** Lecture notes and slides get AI analysis; reference textbooks are read with rules only (they are long). */
    fun useAi(unit: StudyOsUnit): Boolean = unit.kind != "reference"

    fun category(unit: StudyOsUnit): DocumentCategory = when {
        unit.kind == "answers" || unit.kind == "reference" -> DocumentCategory.STUDY_GUIDE
        unit.num == 0 && unit.title.contains("overview", ignoreCase = true) -> DocumentCategory.COURSE_OUTLINE
        else -> DocumentCategory.LECTURE_MATERIAL
    }

    /** Becomes the source label on cards: "CSC411 Unit 3 - Network Programming · page 4". */
    fun documentName(module: StudyOsModule, unit: StudyOsUnit): String {
        val label = unit.label ?: when {
            unit.num == 0 -> "Overview"
            unit.kind == "slides" -> "Unit ${unit.num} slides"
            else -> "Unit ${unit.num}"
        }
        val title = unit.title.removeSuffix(" (lecture slides)")
        return "${module.code} $label - $title".replace(Regex("[\\\\/:*?\"<>|]"), " ").take(150) + ".txt"
    }

    /** Pages with text, numbered 1.. in reading order. */
    fun pages(unit: StudyOsUnit): List<ExtractedPage> =
        unit.pages.filter { it.text.isNotBlank() }.mapIndexed { i, p -> ExtractedPage(i + 1, p.text.trim()) }

    fun isProgramming(module: StudyOsModule): Boolean =
        module.title.contains("programming", ignoreCase = true) || module.title.contains("software", ignoreCase = true)

    /** Exam year: a year written in the title ("January 2025"), else the academic year's end ("2024/25" -> 2025). */
    fun paperYear(paper: StudyOsPaper, fallback: Int): Int {
        Regex("""\b(20\d\d)\b""").find(paper.title)?.let { return it.value.toInt() }
        val y = paper.year ?: return fallback
        Regex("""^(20\d\d)\s*/\s*(\d\d)$""").find(y.trim())?.let { m -> return (m.groupValues[1].take(2) + m.groupValues[2]).toInt() }
        return Regex("""\b(20\d\d)\b""").find(y)?.value?.toInt() ?: fallback
    }

    /** "Main Examination — January 2025" -> "Main Examination"; tests keep their full name. */
    fun paperSession(paper: StudyOsPaper): String {
        val head = paper.title.split(" — ", " - ").first().trim()
        return (if (head.startsWith("Test", ignoreCase = true)) paper.title.trim() else head).take(60)
    }

    fun totalMarks(paper: StudyOsPaper): Int? =
        paper.instr?.let { Regex("""(\d{2,3})\s*marks""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)?.toInt() }
            ?.takeIf { paper.instr?.contains("each", ignoreCase = true) != true }
            ?: paper.qs?.sumOf { q -> q.parts.sumOf { it.marks ?: 0 } }?.takeIf { it > 0 }

    /**
     * Questions for the bank. StudyOS's checked question list is used when it has one;
     * otherwise the paper's text is read by the app's own past-paper parser.
     */
    fun questions(paper: StudyOsPaper): List<ParsedQuestion> {
        val qs = paper.qs
        if (qs.isNullOrEmpty()) return PastPaperParser.parse(listOf(ExtractedPage(1, paper.text))).questions
        return qs.flatMap { q ->
            q.parts.filter { it.text.isNotBlank() }.map { part ->
                val context = "${q.title.orEmpty()}\n${part.text}".lowercase()
                // "1a" under question 1 -> "a"; "1.2" -> "2"; a bare "1" -> ""; other labels stay as written.
                val sub = part.label.trim().replace(Regex("^${q.n}(?=[.)a-z]|$)"), "").trim('.', ')', ' ')
                ParsedQuestion(
                    number = q.n.toString(), subLabel = sub, text = part.text.trim(), marks = part.marks,
                    type = PastPaperParser.classify(part.text, context, emptyList()),
                    difficulty = PastPaperParser.difficulty(part.marks), language = PastPaperParser.language(context),
                    options = emptyList(), page = 1,
                )
            }
        }.distinctBy { it.key }
    }
}
