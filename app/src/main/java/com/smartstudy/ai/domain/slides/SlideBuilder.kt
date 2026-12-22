package com.smartstudy.ai.domain.slides

/**
 * Turns long notes into presentation-style slides: one heading, a few short bullet points and
 * the key terms. Runs on the phone, from the notes alone; nothing is invented.
 */
data class Slide(
    val title: String,
    val bullets: List<String>,
    val terms: List<String>,
    val page: Int,
    val part: Int = 1,
    val parts: Int = 1,
)

object SlideBuilder {
    const val MAX_BULLETS = 5
    const val MAX_WORDS = 20
    private const val MAX_SLIDES_PER_SECTION = 3

    private val BULLET = Regex("""^\s*(?:[-•*▪●◦➢►✓]|\d{1,2}[.)]|[a-z][.)]|\([a-z0-9]{1,3}\))\s+(.+)$""")
    private val NUMBERED_HEADING = Regex("""^(?:\d{1,2}(?:\.\d{1,2}){0,3}\.?|[IVX]{1,4}\.|Unit \d+[:.]?|Chapter \d+[:.]?|Section \d+[:.]?)\s+(.{2,70})$""", RegexOption.IGNORE_CASE)
    private val DEFINITION = Regex("""^(?:(?:an?|the)\s+)?([A-Za-z][\w\-/() ]{1,45}?)\s+(?:is|are|refers to|means|is defined as|can be defined as|is known as|describes)\s+(.{8,})$""", RegexOption.IGNORE_CASE)
    private val COLON_TERM = Regex("""^([A-Z][\w\-/() ]{1,40}?)\s*[:–—-]\s+(.{12,})$""")
    private val LECTURE_LINE = Regex("""^(?:Lecture|Unit|Chapter|Topic|Week|Module)\s+\d{1,2}\s*[:.\-–]\s*(.{3,70})$""", RegexOption.IGNORE_CASE)
    private val BAD_TERM = Regex("""\b(that|which|who|being|called|where|when|this|these|those)\b|^(lecture|unit|chapter|page|topic|week|module|figure|table)\b|^\d""", RegexOption.IGNORE_CASE)
    private val PRONOUNS = setOf("it", "this", "that", "they", "there", "these", "those", "which", "what", "here", "we", "you", "he", "she")
    private val FILLER = Regex("""^(?:however|therefore|thus|also|furthermore|moreover|in addition|for example|for instance|in other words|basically|note that|it is important to note that|it should be noted that)[,:]?\s+""", RegexOption.IGNORE_CASE)
    private val NOISE = Regex("""^(?:page \d+( of \d+)?|\d+|copyright.*|©.*|www\..*|https?://\S+|slide \d+)$""", RegexOption.IGNORE_CASE)
    private val SIGNAL = Regex("""\b(advantages?|disadvantages?|benefits?|types?|features?|characteristics|steps?|stages?|phases?|components?|layers?|functions?|purpose|role|example|difference|consists of|includes?|such as)\b""", RegexOption.IGNORE_CASE)

    /** Slides for a document. [pages] are (page number, text) in reading order. */
    fun build(pages: List<Pair<Int, String>>, fallbackTitle: String = "Notes"): List<Slide> {
        val sections = sections(pages, fallbackTitle)
        return sections.flatMap { slidesFor(it) }.ifEmpty {
            pages.filter { it.second.isNotBlank() }.map { (n, t) -> Slide("$fallbackTitle · page $n", listOf(shorten(t.trim().lines().first())), emptyList(), n) }
        }
    }

    private class Section(val title: String, val page: Int) {
        val lines = mutableListOf<Pair<String, Boolean>>() // text, was a bullet in the notes
    }

    private fun sections(pages: List<Pair<Int, String>>, fallbackTitle: String): List<Section> {
        val out = mutableListOf<Section>()
        var cur: Section? = null
        var paragraph = StringBuilder(); var paragraphPage = 0
        fun flush() {
            if (paragraph.isNotBlank()) { (cur ?: Section(fallbackTitle, paragraphPage).also { cur = it; out += it }).lines += paragraph.toString().trim() to false }
            paragraph = StringBuilder()
        }
        for ((page, text) in pages) {
            val lines = text.lines().map { it.trim() }
            for ((i, line) in lines.withIndex()) {
                if (line.isEmpty()) { flush(); continue }
                if (NOISE.matches(line)) continue
                val next = lines.drop(i + 1).firstOrNull { it.isNotEmpty() }
                val standsAlone = i == 0 || lines[i - 1].isEmpty()
                val heading = headingOf(line, next, standsAlone)
                val bullet = BULLET.find(line)?.groupValues?.get(1)
                when {
                    heading != null -> { flush(); cur = Section(heading, page).also { out += it } }
                    bullet != null -> { flush(); (cur ?: Section(fallbackTitle, page).also { cur = it; out += it }).lines += bullet to true }
                    else -> {
                        if (paragraph.isEmpty()) paragraphPage = page
                        // A line that ends a sentence closes the paragraph; wrapped lines are joined.
                        paragraph.append(if (paragraph.isEmpty()) line else " $line")
                        if (line.endsWith(".") && line.length < 60) flush()
                    }
                }
            }
            flush()
        }
        return out.filter { it.lines.isNotEmpty() }
    }

    /** A heading: short, no full stop, mostly words, or numbered like "2.1 Sockets". */
    internal fun headingOf(line: String, next: String?, standsAlone: Boolean = false): String? {
        if (LECTURE_LINE.matches(line)) return clean(line.trimEnd(':', '.'))
        NUMBERED_HEADING.matchEntire(line)?.let { m ->
            val t = m.groupValues[1].trim().trimEnd(':')
            if (!t.endsWith(".") && t.split(' ').size <= 10) return clean(t)
        }
        val words = line.split(Regex("\\s+"))
        if (line.length !in 3..70 || words.size > 9 || line.endsWith(".") || line.endsWith(",") || line.endsWith(";")) return null
        if (BULLET.matches(line) || line.count { it.isLetter() } < line.length * 0.6) return null
        if (words.first().lowercase() in PRONOUNS) return null
        val titleish = line.endsWith(":") || line == line.uppercase() || words.count { it.firstOrNull()?.isUpperCase() == true } >= (words.size + 1) / 2
        // A short line followed by more text reads as a heading even in sentence case.
        val followed = next != null && (next.length > line.length || BULLET.matches(next))
        val beforeBullets = next != null && BULLET.matches(next) && words.size <= 8
        // A few words on their own line ("Example", "Advantages of inheritance") above more text.
        val shortLabel = standsAlone && followed && words.size <= 5 && line.first().isUpperCase() && line.last().isLetterOrDigit()
        return if ((titleish || line.endsWith(":") || beforeBullets || shortLabel) && followed) clean(line.trimEnd(':')) else null
    }

    private fun clean(t: String): String {
        val s = t.trim()
        return if (s.length > 3 && s == s.uppercase() && s.any { it.isLetter() }) s.lowercase().split(' ').joinToString(" ") { w ->
            if (w.length <= 3 && w in setOf("and", "of", "the", "in", "to", "for", "a", "an", "on", "or", "vs")) w else w.replaceFirstChar(Char::uppercase)
        }.replaceFirstChar(Char::uppercase) else s
    }

    private fun slidesFor(section: Section): List<Slide> {
        data class Point(val text: String, val score: Int, val order: Int)
        val terms = mutableListOf<String>()
        val points = mutableListOf<Point>()
        var order = 0
        for ((text, wasBullet) in section.lines) {
            val sentences = if (wasBullet) listOf(text) else sentencesOf(text)
            for (s in sentences) {
                val d = DEFINITION.find(s) ?: COLON_TERM.find(s)
                var score = if (wasBullet) 3 else 1
                if (d != null) {
                    val term = d.groupValues[1].trim()
                    if (term.split(' ').size <= 5 && term.lowercase().split(' ').first() !in PRONOUNS && !BAD_TERM.containsMatchIn(term)) { terms += term; score += 3 }
                }
                if (SIGNAL.containsMatchIn(s)) score += 1
                if (order == 0) score += 1
                if (s.split(' ').size < 4) score -= 2
                points += Point(shorten(s), score, order++)
            }
        }
        val unique = points.filter { it.text.length >= 8 }.distinctBy { it.text.lowercase().take(40) }
        // Keep the strongest points, then show them in the notes' own order.
        val kept = unique.sortedByDescending { it.score }.take(MAX_BULLETS * MAX_SLIDES_PER_SECTION).sortedBy { it.order }.map { it.text }
        val chunks = kept.chunked(MAX_BULLETS).let { c ->
            // Avoid a last slide with a single lonely bullet.
            if (c.size > 1 && c.last().size == 1) c.dropLast(2) + listOf(c[c.size - 2].dropLast(1), listOf(c[c.size - 2].last()) + c.last()) else c
        }
        val keyTerms = terms.distinctBy { it.lowercase() }.take(6)
        return chunks.mapIndexed { i, b ->
            Slide(section.title, b, if (i == 0) keyTerms else emptyList(), section.page, i + 1, chunks.size)
        }
    }

    internal fun sentencesOf(text: String): List<String> =
        text.split(Regex("(?<=[.!?])\\s+(?=[A-Z(\"'])")).map { it.trim() }.filter { it.isNotEmpty() }

    /** Short, bullet-sized wording: drop lead-in words and asides, cut at a clause, at most [MAX_WORDS] words. */
    internal fun shorten(sentence: String): String {
        var s = sentence.trim().replace(Regex("\\s+"), " ")
        s = FILLER.replace(s, "").replaceFirstChar(Char::uppercase)
        s = s.replace(Regex("\\s*\\([^)]{25,}\\)"), "")           // long asides in brackets
        val words = s.split(' ')
        if (words.size > MAX_WORDS) {
            val cut = Regex("[;:]| - | – |, (?:which|where|and|but|so that|because|enabling|allowing|making|while|whereas|as well as) | \\(").findAll(s)
                .map { it.range.first }.lastOrNull { s.substring(0, it).split(' ').size in 6..MAX_WORDS }
            s = if (cut != null) s.substring(0, cut)
            else words.take(MAX_WORDS).joinToString(" ").trimEnd(',', ';', ':') + "…"
        }
        return s.trim().trimEnd(';', ',', ':').let { if (it.endsWith("…")) it else it.removeSuffix(".") }
    }

    /** Slides whose source page falls on any of [pageNumbers] (a lesson part). */
    fun forPages(slides: List<Slide>, pageNumbers: Collection<Int>): List<Slide> {
        val set = pageNumbers.toSet()
        return slides.filter { it.page in set }.ifEmpty {
            val first = set.minOrNull() ?: return emptyList()
            slides.lastOrNull { it.page <= first }?.let { listOf(it) } ?: emptyList()
        }
    }
}
