package com.smartstudy.ai.domain.extraction

enum class StudyFileType(val mime: String) {
    PDF("application/pdf"),
    DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    PPTX("application/vnd.openxmlformats-officedocument.presentationml.presentation"),
    TEXT("text/plain"),
    JPEG("image/jpeg"),
    PNG("image/png"),
    WEBP("image/webp"),
}

sealed interface FileCheck {
    data class Accepted(val type: StudyFileType) : FileCheck
    data class Rejected(val reason: String) : FileCheck
}

/**
 * Decides a file's type from its first bytes, not its name, so a renamed file cannot slip
 * through. Old binary .doc/.ppt files are rejected with a clear message.
 */
object FileTypeDetector {
    const val MAX_BYTES = 25L * 1024 * 1024

    /** [head] is the first 4 KB or more; [zipEntryNames] is read only for zip files. */
    fun check(fileName: String, sizeBytes: Long, head: ByteArray, zipEntryNames: () -> List<String>): FileCheck {
        if (sizeBytes <= 0L) return FileCheck.Rejected("The file is empty.")
        if (sizeBytes > MAX_BYTES) return FileCheck.Rejected("Files must be 25 MB or smaller.")
        fun starts(vararg b: Int) = head.size >= b.size && b.indices.all { head[it] == b[it].toByte() }
        return when {
            starts(0x25, 0x50, 0x44, 0x46) -> FileCheck.Accepted(StudyFileType.PDF)
            starts(0xFF, 0xD8, 0xFF) -> FileCheck.Accepted(StudyFileType.JPEG)
            starts(0x89, 0x50, 0x4E, 0x47) -> FileCheck.Accepted(StudyFileType.PNG)
            starts(0x52, 0x49, 0x46, 0x46) && head.size >= 12 && String(head, 8, 4, Charsets.US_ASCII) == "WEBP" -> FileCheck.Accepted(StudyFileType.WEBP)
            starts(0xD0, 0xCF, 0x11, 0xE0) -> FileCheck.Rejected("Old .doc and .ppt files are not supported. Save it as .docx or .pptx and try again.")
            starts(0x50, 0x4B, 0x03, 0x04) -> {
                val names = runCatching(zipEntryNames).getOrDefault(emptyList())
                when {
                    "word/document.xml" in names -> FileCheck.Accepted(StudyFileType.DOCX)
                    names.any { it.startsWith("ppt/slides/") } -> FileCheck.Accepted(StudyFileType.PPTX)
                    else -> FileCheck.Rejected("This zip file is not a Word or PowerPoint document.")
                }
            }
            looksLikeText(head) -> FileCheck.Accepted(StudyFileType.TEXT)
            else -> FileCheck.Rejected("Unsupported file. Use PDF, Word (.docx), PowerPoint (.pptx), text, or a photo (JPG, PNG, WebP).")
        }.also { if (it is FileCheck.Accepted && fileName.isBlank()) return FileCheck.Rejected("The file has no name.") }
    }

    /** UTF-8 that decodes cleanly and has no NUL or other binary control bytes. */
    internal fun looksLikeText(head: ByteArray): Boolean {
        if (head.isEmpty()) return false
        if (head.any { it == 0.toByte() }) return false
        val controls = head.count { val v = it.toInt() and 0xFF; v < 0x09 || (v in 0x0E..0x1F) }
        if (controls > head.size / 50) return false
        val decoder = Charsets.UTF_8.newDecoder()
        // Cut the sample at a character boundary before decoding.
        var end = head.size
        while (end > 0 && (head[end - 1].toInt() and 0xC0) == 0x80) end--
        if (end > 0 && (head[end - 1].toInt() and 0x80) != 0) end--
        return runCatching { decoder.decode(java.nio.ByteBuffer.wrap(head, 0, end)) }.isSuccess
    }
}
