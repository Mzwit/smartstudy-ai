package com.smartstudy.ai.domain.papers

import com.smartstudy.ai.domain.extraction.ExtractedPage
import com.smartstudy.ai.domain.model.QuestionType

data class ParsedQuestion(
    /** "1", "2" ... */
    val number: String,
    /** "", "a", "a.i" ... */
    val subLabel: String,
    val text: String,
    val marks: Int?,
    val type: QuestionType,
    val difficulty: Int,
    val language: String?,
    val options: List<String>,
    val page: Int,
) {
    val key: String get() = if (subLabel.isEmpty()) number else "$number$subLabel"
}

data class PaperInfo(val year: Int?, val session: String?, val totalMarks: Int?)

data class ParsedPaper(val info: PaperInfo, val questions: List<ParsedQuestion>)

/**
 * Splits an exam paper (or its marking guide) into numbered questions and sub-questions,
 * reads mark allocations, and classifies each question into one of the 14 types.
 * Rules only; the backend AI parser refines this when online.
 */
object PastPaperParser {
    private val NUMBER_WORDS = listOf("ONE", "TWO", "THREE", "FOUR", "FIVE", "SIX", "SEVEN", "EIGHT", "NINE", "TEN")
    /** "QUESTION 2", "Question 2:", "QUESTION TWO {25}: ..." */
    private val QUESTION_HEAD = Regex(
        """^(?:QUESTION|Question)\s+(\d{1,2}|${NUMBER_WORDS.joinToString("|")}|${NUMBER_WORDS.joinToString("|") { it.lowercase().replaceFirstChar(Char::uppercase) }})\b\s*(?:\{\s*\d{1,3}\s*\})?[.:)]?\s*(.*)$""")
    private val NUMBERED = Regex("""^(\d{1,2})[.)]\s+(.+)$""")
    private val SUB = Regex("""^(?:\(([a-h])\)|([a-h])[.)]\s)\s*(.*)$""")
    private val ROMAN = Regex("""^(?:\((i{1,3}|iv|vi{0,3}|ix|x)\)|(i{1,3}|iv|vi{0,3}|ix|x)[.)]\s)\s*(.*)$""")
    private val MARKS = Regex("""[\[({]\s*(\d{1,3})\s*(?:marks?|mks?|pts?|points?)?\s*[\])}]|\b(\d{1,3})\s*marks?\b""", RegexOption.IGNORE_CASE)
    private val OPTION = Regex("""^\(?([A-Da-d])[.)]\s+(.{1,200})$""")
    private val WRITE_CODE = Regex("""\bwrite (?:an? )?(?:[\w+#]+ ){0,2}(?:program|function|method|class|code|script)\b""")
    private val YEAR = Regex("""\b(19[89]\d|20[0-4]\d)\b""")
    private val TOTAL = Regex("""(?:total|maximum)\s*(?:marks?)?\s*[:=]?\s*(\d{2,3})""", RegexOption.IGNORE_CASE)

    private val LANGUAGES = linkedMapOf(
        "C++" to listOf("c++", "cout", "cin", "#include", "std::"),
        "Java" to listOf("java", "system.out", "public static void", "public class"),
        "Python" to listOf("python", "def ", "print(", "elif"),
        "JavaScript" to listOf("javascript", "console.log", "=>"),
        "Kotlin" to listOf("kotlin", "fun ", "println("),
        "C#" to listOf("c#", "console.writeline"),
        "SQL" to listOf("sql", "select ", "insert into", "create table"),
        "PHP" to listOf("php", "<?php", "echo "),
    )

    fun parse(pages: List<ExtractedPage>): ParsedPaper {
        val all = pages.joinToString("\n") { it.text }
        val info = PaperInfo(
            year = YEAR.find(all.take(1500))?.value?.toInt(),
            session = session(all.take(1500)),
            totalMarks = TOTAL.find(all)?.groupValues?.get(1)?.toInt(),
        )
        return ParsedPaper(info, questions(pages))
    }

    private fun session(header: String): String? {
        val h = header.lowercase()
        return when {
            "supplementary" in h || "supp" in h -> "Supplementary"
            "re-sit" in h || "resit" in h -> "Re-sit"
            "may/june" in h || "may / june" in h -> "May/June"
            "oct/nov" in h || "october/november" in h -> "Oct/Nov"
            "november" in h -> "November"
            "june" in h -> "June"
            "december" in h -> "December"
            "main" in h || "final" in h -> "Main"
            else -> null
        }
    }

    private data class Block(var number: String, var sub: String, val text: StringBuilder, var page: Int)

    private fun questions(pages: List<ExtractedPage>): List<ParsedQuestion> {
        val blocks = mutableListOf<Block>()
        var number: String? = null
        var letter = ""
        var current: Block? = null

        fun start(n: String, sub: String, firstLine: String, page: Int) {
            current = Block(n, sub, StringBuilder(firstLine), page).also { blocks += it }
        }

        for (page in pages) {
            for (raw in page.text.lines()) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                val head = QUESTION_HEAD.matchEntire(line) ?: NUMBERED.matchEntire(line)?.takeIf { looksLikeQuestionStart(it.groupValues[2]) }
                val sub = SUB.matchEntire(line)
                val roman = ROMAN.matchEntire(line)
                when {
                    head != null -> {
                        number = questionNumber(head.groupValues[1]); letter = ""
                        start(number!!, "", head.groupValues[2], page.number)
                    }
                    number != null && roman != null && letter.isNotEmpty() ->
                        start(number!!, "$letter.${roman.groupValues[1].ifEmpty { roman.groupValues[2] }}", roman.groupValues[3], page.number)
                    number != null && sub != null && !isOptionLine(line, current) -> {
                        letter = sub.groupValues[1].ifEmpty { sub.groupValues[2] }.lowercase()
                        start(number!!, letter, sub.groupValues[3], page.number)
                    }
                    else -> current?.text?.append('\n')?.append(line)
                }
            }
        }
        // A heading block with only an instruction ("Answer all parts") is kept as context for its parts.
        val byNumber = blocks.groupBy { it.number }
        return blocks.mapNotNull { b ->
            val siblings = byNumber.getValue(b.number)
            val isStemOnly = b.sub.isEmpty() && siblings.size > 1 && MARKS.find(b.text) == null
            if (isStemOnly) return@mapNotNull null
            val stem = if (b.sub.isNotEmpty()) siblings.firstOrNull { it.sub.isEmpty() }?.text?.toString()?.trim().orEmpty() else ""
            build(b, stem)
        }
    }

    private fun questionNumber(raw: String): String =
        raw.toIntOrNull()?.toString() ?: (NUMBER_WORDS.indexOf(raw.uppercase()) + 1).toString()

    private fun looksLikeQuestionStart(rest: String): Boolean = rest.length > 10 && rest.first().isUpperCase()

    /** "a) option" lines under a multiple-choice stem are options, not sub-questions. */
    private fun isOptionLine(line: String, current: Block?): Boolean {
        if (OPTION.matchEntire(line) == null) return false
        val t = current?.text?.toString()?.lowercase()?.trim() ?: return false
        return "which of the following" in t || "choose" in t || "select the" in t ||
            (t.endsWith("?") && MARKS.find(t) == null && line.length < 80)
    }

    private fun build(b: Block, stem: String): ParsedQuestion {
        val full = b.text.toString().trim()
        val marks = MARKS.findAll(full).lastOrNull()?.let { (it.groupValues[1].ifEmpty { it.groupValues[2] }).toIntOrNull() }
        val options = full.lines().mapNotNull { OPTION.matchEntire(it.trim())?.groupValues?.get(2) }
        // Option lines move into [options]; a guide answer that is only an option ("C. Compilation") stays as text.
        val text = full.replace(MARKS, "").lines().filter { OPTION.matchEntire(it.trim()) == null }.joinToString("\n").trim()
            .ifBlank { full.replace(MARKS, "").trim() }
        val context = (stem + "\n" + full).lowercase()
        return ParsedQuestion(
            number = b.number, subLabel = b.sub,
            text = if (stem.isNotEmpty() && stem.length < 400) "$stem\n$text".trim() else text,
            marks = marks, type = classify(full, context, options), difficulty = difficulty(marks),
            language = language(context), options = if (options.size >= 2) options else emptyList(), page = b.page,
        )
    }

    internal fun classify(text: String, context: String, options: List<String>): QuestionType {
        val t = text.lowercase()
        fun has(vararg w: String) = w.any { it in t }
        return when {
            has("true or false", "true/false", "state whether") -> QuestionType.TRUE_FALSE
            options.size >= 3 || has("which of the following") -> QuestionType.MULTIPLE_CHOICE
            has("debug", "find the error", "identify the error", "identify the bug", "correct the following code", "errors in the following") -> QuestionType.CODE_DEBUGGING
            has("complete the following code", "complete the code", "fill in the missing", "fill in the blank") -> QuestionType.CODE_COMPLETION
            has("sql", "query to", "write a query") -> QuestionType.SQL_QUERY
            WRITE_CODE.containsMatchIn(t) || has("implement a", "code segment", "program that") -> QuestionType.PROGRAMMING
            has("algorithm", "pseudocode", "pseudo-code", "flowchart") -> QuestionType.ALGORITHM_DESIGN
            has("subnet", "configure", "ip address", "vlan", "router", "routing table", "cidr") -> QuestionType.NETWORK_CONFIGURATION
            has("calculate", "compute", "solve the", "solve for", "determine the value", "how many") -> QuestionType.MATHEMATICAL
            has("compare", "differentiate", "distinguish", "difference between", "contrast", " versus ", " vs ") -> QuestionType.COMPARE
            has("scenario", "case study", "you have been", "you are a") ||
                (has("company", "organisation", "organization", "business", "client", "school", "hospital", "bank") &&
                    has("wants", "needs", "plans to", "would like", "has asked", "you would", "is looking")) -> QuestionType.SCENARIO
            has("define", "what is meant by", "what is a ", "what is an ", "meaning of") -> QuestionType.DEFINITION
            has("explain", "describe", "discuss", "why ", "how does", "justify", "evaluate") -> QuestionType.EXPLAIN
            else -> if (context.contains("scenario") || context.contains("case study")) QuestionType.SCENARIO else QuestionType.SHORT_ANSWER
        }
    }

    internal fun language(context: String): String? =
        LANGUAGES.entries.maxByOrNull { (_, signs) -> signs.count { it in context } }
            ?.takeIf { (_, signs) -> signs.any { it in context } }?.key

    internal fun difficulty(marks: Int?): Int = when {
        marks == null -> 3
        marks <= 2 -> 1
        marks <= 5 -> 2
        marks <= 10 -> 3
        marks <= 15 -> 4
        else -> 5
    }

    /**
     * Pairs each question with its marking-guide answer: exact number+part first, then the
     * whole-question answer when the guide does not split by part.
     */
    fun matchGuide(questions: List<ParsedQuestion>, guide: List<ParsedQuestion>): Map<String, String> {
        val byKey = guide.associateBy { it.key }
        val byNumber = guide.groupBy { it.number }
        return questions.mapNotNull { q ->
            val answer = byKey[q.key]?.text
                ?: byKey["${q.number}${q.subLabel.substringBefore('.')}"]?.text
                ?: byNumber[q.number]?.takeIf { q.subLabel.isEmpty() }?.joinToString("\n") { it.text }
            answer?.takeIf { it.isNotBlank() }?.let { q.key to it }
        }.toMap()
    }
}
