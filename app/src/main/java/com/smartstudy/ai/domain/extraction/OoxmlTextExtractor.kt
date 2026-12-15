package com.smartstudy.ai.domain.extraction

import java.io.InputStream
import java.util.zip.ZipInputStream

/** One page of a PDF, one slide of a deck, or one section of a Word document (1-based). */
data class ExtractedPage(val number: Int, val text: String)

class ExtractionException(message: String) : Exception(message)

/**
 * Reads text from .docx and .pptx without Apache POI (which is too heavy for Android).
 * Both formats are zip files of XML; we scan the XML for paragraph and text-run tags.
 *
 * Safety: caps the number of entries and the bytes inflated, so a zip bomb fails fast.
 */
object OoxmlTextExtractor {
    const val MAX_ENTRIES = 2_000
    const val MAX_INFLATED_BYTES = 80L * 1024 * 1024
    /** Word has no fixed pages; text is cut into sections of about this size at paragraph ends. */
    const val WORD_SECTION_CHARS = 3_000

    private val SLIDE = Regex("""^ppt/slides/slide(\d+)\.xml$""")

    fun extractDocx(input: InputStream): List<ExtractedPage> {
        val xml = readEntries(input) { it == "word/document.xml" }["word/document.xml"]
            ?: throw ExtractionException("Not a Word document (word/document.xml missing)")
        val paragraphs = paragraphs(xml, paragraphTag = "w:p", textTag = "w:t", pageBreak = true)
        // Explicit page breaks win; otherwise group paragraphs into sections.
        val pages = mutableListOf<ExtractedPage>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotBlank()) pages += ExtractedPage(pages.size + 1, current.toString().trim())
            current.clear()
        }
        for (p in paragraphs) {
            if (p == PAGE_BREAK) { flush(); continue }
            if (current.length + p.length > WORD_SECTION_CHARS && current.isNotEmpty()) flush()
            if (p.isNotBlank()) current.append(p).append('\n')
        }
        flush()
        return pages
    }

    fun extractPptx(input: InputStream): List<ExtractedPage> {
        val slides = readEntries(input) { SLIDE.matches(it) }
        if (slides.isEmpty()) throw ExtractionException("Not a PowerPoint file (no slides found)")
        return slides.entries
            .sortedBy { SLIDE.find(it.key)!!.groupValues[1].toInt() }
            .map { (name, xml) ->
                val n = SLIDE.find(name)!!.groupValues[1].toInt()
                ExtractedPage(n, paragraphs(xml, "a:p", "a:t", pageBreak = false).filter { it.isNotBlank() }.joinToString("\n"))
            }
    }

    private fun readEntries(input: InputStream, wanted: (String) -> Boolean): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var entries = 0
        var inflated = 0L
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++entries > MAX_ENTRIES) throw ExtractionException("File has too many parts")
                if (entry.isDirectory || !wanted(entry.name)) continue
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val r = zip.read(chunk)
                    if (r < 0) break
                    inflated += r
                    if (inflated > MAX_INFLATED_BYTES) throw ExtractionException("File expands too much to open safely")
                    buf.write(chunk, 0, r)
                }
                out[entry.name] = buf.toString(Charsets.UTF_8.name())
            }
        }
        return out
    }

    internal const val PAGE_BREAK = "\u000C"
    private val TAG = Regex("""<(/?)([A-Za-z0-9_:]+)([^>]*?)(/?)>""")

    /** Paragraph texts in order; text runs inside a paragraph are concatenated. */
    internal fun paragraphs(xml: String, paragraphTag: String, textTag: String, pageBreak: Boolean): List<String> {
        val result = mutableListOf<String>()
        val para = StringBuilder()
        var inText = false
        var last = 0
        for (m in TAG.findAll(xml)) {
            if (inText) para.append(decode(xml.substring(last, m.range.first)))
            last = m.range.last + 1
            val closing = m.groupValues[1] == "/"
            val name = m.groupValues[2]
            val selfClosing = m.groupValues[4] == "/"
            when {
                name == textTag && !closing && !selfClosing -> inText = true
                name == textTag && closing -> inText = false
                name == "w:tab" || name == "a:tab" -> para.append(' ')
                name == "w:br" || name == "a:br" ->
                    if (pageBreak && m.groupValues[3].contains("type=\"page\"")) {
                        result += para.toString(); para.clear(); result += PAGE_BREAK
                    } else para.append('\n')
                name == paragraphTag && closing -> { result += para.toString(); para.clear() }
            }
        }
        if (para.isNotEmpty()) result += para.toString()
        return result
    }

    internal fun decode(s: String): String {
        if ('&' !in s) return s
        return Regex("""&(#x?[0-9A-Fa-f]+|amp|lt|gt|quot|apos);""").replace(s) { m ->
            when (val e = m.groupValues[1]) {
                "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
                else -> runCatching {
                    val code = if (e.startsWith("#x") || e.startsWith("#X")) e.substring(2).toInt(16) else e.substring(1).toInt()
                    String(Character.toChars(code))
                }.getOrDefault("")
            }
        }
    }
}
