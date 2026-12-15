package com.smartstudy.ai.domain.extraction

import com.smartstudy.ai.domain.model.CardKind
import com.smartstudy.ai.domain.model.QuestionType

data class ExtractedTopic(val name: String, val page: Int)
data class ExtractedDefinition(val term: String, val definition: String, val page: Int, val topic: String?)

data class ExtractedCard(
    val kind: CardKind,
    val question: String,
    val answer: String,
    val keyTerms: List<String>,
    val page: Int,
    val topic: String?,
    val example: String? = null,
)

data class ExtractedQuestion(
    val type: QuestionType,
    val text: String,
    val marks: Int,
    val expectedAnswer: String,
    val keyTerms: List<String>,
    val page: Int,
    val topic: String?,
    val options: List<String> = emptyList(),
    val correctOption: Int? = null,
    val language: String? = null,
)

data class ExtractionResult(
    val topics: List<ExtractedTopic>,
    val definitions: List<ExtractedDefinition>,
    val cards: List<ExtractedCard>,
    val questions: List<ExtractedQuestion>,
    val languages: Set<String>,
)

/**
 * Finds definitions, formulas, advantage/disadvantage lists and topics in lecture text with
 * plain rules, so cards work with no internet and no AI key. Answers are the lecturer's own
 * sentences, linked to their page; questions made from them are marked PRACTICE_FROM_NOTES.
 * The online AI extractor (backend) finds more, and its output is labelled AI-generated.
 */
object RuleBasedConceptExtractor {
    const val MAX_CARDS = 200

    private val PRONOUNS = setOf("it", "this", "that", "they", "there", "he", "she", "we", "you", "these", "those", "which", "what", "here", "i")
    private val STOP = setOf(
        "the", "and", "for", "that", "with", "from", "into", "are", "was", "were", "this", "its", "their", "which", "such",
        "can", "has", "have", "used", "uses", "use", "also", "other", "when", "where", "while", "each", "more", "most", "than",
        "being", "been", "they", "them", "only", "some", "many", "very", "between", "about", "allows",
    )

    private val IS_A = Regex("""^(?:(?:An?|The)\s+)?([A-Za-z][\w\-/() ]{1,50}?)\s+(is|are)\s+((?:an?|the|one|any|used|when|how|where|a set|the process)\b.{8,300})$""")
    private val REFERS = Regex("""^(?:(?:An?|The)\s+)?([A-Za-z][\w\-/() ]{1,50}?)\s+(refers to|means|is defined as|can be defined as|is known as|describes)\s+(.{8,300})$""", RegexOption.IGNORE_CASE)
    private val COLON = Regex("""^(?:[-•*▪●]\s*)?([A-Z][\w\-/() ]{1,40}?)\s*(?::|\s[–—-]\s)\s*(.{15,300})$""")
    private val FORMULA = Regex("""^([A-Za-z][\w ()]{0,30}?)\s*=\s*([^=;{}]{3,80})$""")
    private val BULLET = Regex("""^\s*(?:[-•*▪●]|\d+[.)])\s+(.+)$""")
    private val ADV = Regex("""\b(advantages?|benefits?|disadvantages?|limitations?|drawbacks?)\b""", RegexOption.IGNORE_CASE)

    private val LANGUAGE_SIGNS = linkedMapOf(
        "C++" to listOf("#include", "cout", "cin >>", "std::", "int main("),
        "Java" to listOf("public static void main", "System.out.print", "public class ", "private int "),
        "Python" to listOf("def ", "print(", "elif ", "import numpy", "self."),
        "JavaScript" to listOf("console.log", "function(", "=>", "let ", "document."),
        "Kotlin" to listOf("fun ", "val ", "println("),
        "SQL" to listOf("SELECT ", "INSERT INTO", "CREATE TABLE", "WHERE "),
    )

    fun extract(pages: List<ExtractedPage>): ExtractionResult {
        val topics = mutableListOf<ExtractedTopic>()
        val definitions = LinkedHashMap<String, ExtractedDefinition>()
        val cards = mutableListOf<ExtractedCard>()
        val languages = mutableSetOf<String>()
        var topic: String? = null

        for (page in pages) {
            val lines = page.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            headingOf(lines)?.let { if (it != topic) { topic = it; topics += ExtractedTopic(it, page.number) } }
            LANGUAGE_SIGNS.forEach { (lang, signs) -> if (signs.count { s -> page.text.contains(s) } >= 2) languages += lang }

            for (sentence in sentences(lines)) {
                definitionIn(sentence)?.let { (term, def) ->
                    val key = term.lowercase()
                    if (key !in definitions) definitions[key] = ExtractedDefinition(term, def, page.number, topic)
                }
                FORMULA.matchEntire(sentence)?.let { m ->
                    val lhs = m.groupValues[1].trim()
                    if (sentence.any { it in "+-*/^√Σ" } && lhs.split(' ').size <= 4) {
                        cards += ExtractedCard(CardKind.FORMULA, "What is the formula for $lhs?", sentence, listOf(lhs), page.number, topic)
                    }
                }
            }
            listCards(lines, page.number, topic)?.let { cards += it }
        }

        definitions.values.forEach { d ->
            cards += ExtractedCard(CardKind.DEFINITION, "What is ${d.term.withArticleless()}?", d.definition, keyTerms(d.definition, d.term), d.page, d.topic)
        }
        val trimmedCards = cards.distinctBy { it.question.lowercase() }.take(MAX_CARDS)
        return ExtractionResult(topics, definitions.values.toList(), trimmedCards, questionsFrom(definitions.values.toList()), languages)
    }

    /** Short first line without a full stop reads as a slide or section title. */
    private fun headingOf(lines: List<String>): String? = lines.firstOrNull()?.takeIf { l ->
        l.length in 3..60 && !l.endsWith('.') && l.count { it.isLetter() } >= 3 && BULLET.matchEntire(l) == null &&
            l.split(' ').size <= 8 && !l.contains('=')
    }?.trimEnd(':')

    private fun sentences(lines: List<String>): List<String> = lines.flatMap { line ->
        val body = BULLET.matchEntire(line)?.groupValues?.get(1) ?: line
        body.split(Regex("""(?<=[.!?])\s+(?=[A-Z])""")).map { it.trim() }
    }.filter { it.length >= 8 }

    internal fun definitionIn(sentence: String): Pair<String, String>? {
        val s = sentence.trim()
        val m = REFERS.matchEntire(s) ?: IS_A.matchEntire(s)
        if (m != null) {
            val term = m.groupValues[1].trim()
            if (!goodTerm(term)) return null
            return term to s.ensureFullStop()
        }
        COLON.matchEntire(s)?.let { c ->
            val term = c.groupValues[1].trim()
            val def = c.groupValues[2].trim()
            if (goodTerm(term) && def.split(' ').size >= 4) return term to "$term: ${def.ensureFullStop()}"
        }
        return null
    }

    private fun goodTerm(term: String): Boolean {
        val words = term.split(Regex("\\s+"))
        return words.size in 1..6 && words.first().lowercase() !in PRONOUNS &&
            term.count { it.isDigit() } <= 2 && term.any { it.isLetter() }
    }

    /** "Advantages of X" followed by bullets becomes one card. */
    private fun listCards(lines: List<String>, page: Int, topic: String?): List<ExtractedCard>? {
        val out = mutableListOf<ExtractedCard>()
        lines.forEachIndexed { i, line ->
            val kind = ADV.find(line)?.value?.lowercase() ?: return@forEachIndexed
            if (BULLET.matchEntire(line) != null || line.length > 80) return@forEachIndexed
            val items = lines.drop(i + 1).takeWhile { BULLET.matchEntire(it) != null }.map { BULLET.matchEntire(it)!!.groupValues[1] }.take(6)
            if (items.size >= 2) {
                val subject = line.substringAfter(" of ", topic ?: "this topic").trimEnd(':', '.')
                val label = if (kind.startsWith("dis") || kind.startsWith("lim") || kind.startsWith("draw")) "disadvantages" else "advantages"
                out += ExtractedCard(CardKind.ADVANTAGES, "Name the $label of $subject.", items.joinToString("\n") { "• $it" },
                    items.map { it.split(' ').take(3).joinToString(" ") }, page, topic)
            }
        }
        return out.takeIf { it.isNotEmpty() }
    }

    private fun questionsFrom(defs: List<ExtractedDefinition>): List<ExtractedQuestion> {
        val qs = defs.map { d ->
            ExtractedQuestion(QuestionType.DEFINITION, "Define ${d.term.withArticleless()}.", 2, d.definition,
                keyTerms(d.definition, d.term), d.page, d.topic)
        }.toMutableList()
        // With four or more definitions, build "which term" multiple-choice questions.
        if (defs.size >= 4) {
            defs.forEachIndexed { i, d ->
                val distractors = (1..defs.size).map { defs[(i + it * 7) % defs.size] }.filter { it.term != d.term }.distinctBy { it.term }.take(3)
                if (distractors.size == 3) {
                    val options = (distractors.map { it.term } + d.term).sortedBy { (it.hashCode() xor d.term.hashCode()) }
                    val clue = d.definition.replace(Regex(Regex.escape(d.term), RegexOption.IGNORE_CASE), "______")
                    qs += ExtractedQuestion(QuestionType.MULTIPLE_CHOICE, "Which term matches this description? \"$clue\"", 1,
                        d.term, emptyList(), d.page, d.topic, options, options.indexOf(d.term))
                }
            }
        }
        return qs
    }

    internal fun keyTerms(definition: String, term: String): List<String> {
        val termWords = term.lowercase().split(' ').toSet()
        return definition.lowercase().replace(Regex("[^a-z0-9\\s-]"), " ").split(Regex("\\s+"))
            .filter { it.length >= 5 && it !in STOP && it !in termWords }
            .distinct().sortedByDescending { it.length }.take(3)
    }

    private fun String.ensureFullStop() = if (endsWith('.') || endsWith('!') || endsWith('?')) this else "$this."
    private fun String.withArticleless() = replaceFirst(Regex("^(?:An?|The)\\s+", RegexOption.IGNORE_CASE), "").let {
        if (it.length > 1 && it[1].isLowerCase()) it.replaceFirstChar { c -> c.lowercase() } else it
    }
}
