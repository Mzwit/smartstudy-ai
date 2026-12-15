package com.smartstudy.ai.domain.evaluation

import kotlin.math.roundToInt

data class Evaluation(
    val marksAwarded: Double,
    val marksAvailable: Int,
    val isCorrect: Boolean,
    /** True when the mark is an estimate that AI or the student should confirm. */
    val provisional: Boolean,
    val matchedTerms: List<String>,
    val missingTerms: List<String>,
    val feedback: String,
    val evaluator: String,
)

/**
 * Marks answers with no network. Multiple choice is exact. Typed answers are compared with the
 * marking guide by key-term coverage, which is only an estimate: it is always flagged
 * provisional and the online AI marker (Phase 7) replaces it when available.
 */
object OfflineAnswerEvaluator {
    private val STOP_WORDS = setOf(
        "a", "an", "the", "is", "are", "of", "to", "and", "or", "in", "on", "for", "it", "its",
        "that", "this", "with", "by", "as", "be", "can", "from", "which", "their", "they", "at",
        "was", "were", "has", "have", "not", "but", "into", "other", "than", "then", "so", "such",
    )

    fun evaluateChoice(selected: Int?, correct: Int, marks: Int): Evaluation {
        val right = selected == correct
        return Evaluation(
            marksAwarded = if (right) marks.toDouble() else 0.0,
            marksAvailable = marks,
            isCorrect = right,
            provisional = false,
            matchedTerms = emptyList(),
            missingTerms = emptyList(),
            feedback = if (right) "Correct." else "Not quite. Look at the correct option and why it fits.",
            evaluator = "device",
        )
    }

    /**
     * @param keyTerms terms the marking guide expects; when empty they are taken from the
     * expected answer's content words.
     */
    fun evaluateText(answer: String, expectedAnswer: String, keyTerms: List<String>, marks: Int): Evaluation {
        val terms = keyTerms.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            .ifEmpty { contentWords(expectedAnswer).distinct().take(8) }
        val answerWords = contentWords(answer).toSet()
        val answerText = normalise(answer)
        val (matched, missing) = terms.partition { term ->
            if (' ' in term) answerText.contains(term) else stem(term) in answerWords.map(::stem)
        }
        val coverage = if (terms.isEmpty()) 0.0 else matched.size.toDouble() / terms.size
        // Round to the nearest half mark, as markers usually do.
        val awarded = ((coverage * marks) * 2).roundToInt() / 2.0
        val feedback = when {
            answer.isBlank() -> "No answer given."
            coverage >= 0.8 -> "Strong answer. It covers the key points."
            coverage >= 0.4 -> "Partly there. Add: ${missing.take(3).joinToString()}."
            else -> "This misses the main points. Compare with the model answer."
        }
        return Evaluation(awarded, marks, coverage >= 0.6, true, matched, missing, feedback, "device-provisional")
    }

    internal fun normalise(text: String): String =
        text.lowercase().replace(Regex("[^a-z0-9+#\\s]"), " ").replace(Regex("\\s+"), " ").trim()

    internal fun contentWords(text: String): List<String> =
        normalise(text).split(' ').filter { it.length > 2 && it !in STOP_WORDS }

    /** Tiny suffix stripper so "assigns" matches "assign" and "addresses" matches "address". */
    internal fun stem(word: String): String = when {
        word.length > 5 && word.endsWith("ing") -> word.dropLast(3)
        // "-es" is a plural ending only after s, x, z, ch, sh ("addresses", "boxes").
        word.length > 4 && Regex("(s|x|z|ch|sh)es$").containsMatchIn(word) -> word.dropLast(2)
        word.length > 3 && word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)
        word.length > 4 && word.endsWith("ed") -> word.dropLast(2)
        else -> word
    }
}
