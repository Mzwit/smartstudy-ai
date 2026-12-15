package com.smartstudy.ai.domain.retrieval

import kotlin.math.ln

/** A chunk of one page, with enough to cite it. */
data class Passage(val pageId: String, val documentName: String, val pageNumber: Int, val text: String)

data class ScoredPassage(val passage: Passage, val score: Double)

/**
 * BM25 search over the student's own pages, on the device. The tutor sends only the top few
 * passages to the AI (cheaper, and private material beyond them never leaves the phone), and
 * each answer can cite the exact page. Offline, the same search shows the passages directly.
 */
class PassageRetriever(passages: List<Passage>, private val k1: Double = 1.4, private val b: Double = 0.75) {
    private val docs: List<Passage> = passages.flatMap { split(it) }
    private val tokens: List<List<String>> = docs.map { tokenize(it.text) }
    private val avgLen = tokens.map { it.size }.average().takeIf { !it.isNaN() && it > 0 } ?: 1.0
    private val df: Map<String, Int> = tokens.flatMap { it.toSet() }.groupingBy { it }.eachCount()

    fun search(query: String, limit: Int = 5): List<ScoredPassage> {
        val q = tokenize(query).distinct()
        if (q.isEmpty()) return emptyList()
        val n = docs.size.toDouble()
        return docs.indices.map { i ->
            val tf = tokens[i].groupingBy { it }.eachCount()
            val len = tokens[i].size
            val score = q.sumOf { term ->
                val f = tf[term] ?: return@sumOf 0.0
                val idf = ln(1 + (n - df.getValue(term) + 0.5) / (df.getValue(term) + 0.5))
                idf * (f * (k1 + 1)) / (f + k1 * (1 - b + b * len / avgLen))
            }
            ScoredPassage(docs[i], score)
        }.filter { it.score > 0 }.sortedByDescending { it.score }.distinctBy { it.passage.pageId to it.passage.text.take(40) }.take(limit)
    }

    companion object {
        const val CHUNK_CHARS = 700
        private val STOP = setOf(
            "the", "a", "an", "and", "or", "of", "to", "in", "on", "for", "is", "are", "was", "were", "be", "it", "its",
            "this", "that", "with", "as", "by", "at", "from", "what", "which", "how", "why", "when", "who", "do", "does",
            "can", "me", "my", "i", "you", "your", "explain", "tell", "about", "please", "give", "between",
        )

        fun tokenize(text: String): List<String> =
            text.lowercase().replace(Regex("[^a-z0-9+#]+"), " ").split(' ')
                .filter { it.length > 1 && it !in STOP }.map(::stem)

        private fun stem(w: String): String = when {
            w.length > 5 && w.endsWith("ing") -> w.dropLast(3)
            w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 4 && Regex("(s|x|z|ch|sh)es$").containsMatchIn(w) -> w.dropLast(2)
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
            w.length > 4 && w.endsWith("ed") -> w.dropLast(2)
            else -> w
        }

        /** Long pages are cut at paragraph or sentence ends so a citation points at the right part. */
        internal fun split(p: Passage): List<Passage> {
            if (p.text.length <= CHUNK_CHARS) return listOf(p)
            val parts = mutableListOf<String>()
            val sb = StringBuilder()
            for (piece in p.text.split(Regex("(?<=[.!?\\n])\\s+"))) {
                if (sb.length + piece.length > CHUNK_CHARS && sb.isNotEmpty()) { parts += sb.toString(); sb.clear() }
                sb.append(piece).append(' ')
            }
            if (sb.isNotBlank()) parts += sb.toString()
            return parts.map { p.copy(text = it.trim()) }
        }
    }
}
