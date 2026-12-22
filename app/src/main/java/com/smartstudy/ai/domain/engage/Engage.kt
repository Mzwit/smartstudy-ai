package com.smartstudy.ai.domain.engage

import kotlin.random.Random

/*
 * Engagement rules: daily quests, streak freezes, quick games and voice-lesson planning.
 * Plain Kotlin with no Android types, so every rule is unit tested.
 */

// ---------------- Daily quests ----------------

/** What the app counts during a day. Quests are built on these counters. */
enum class Counter { CARDS_REVIEWED, QUESTIONS_ANSWERED, CORRECT_ANSWERS, CHALLENGE_DONE, GAMES_PLAYED, GAME_POINTS, LESSONS_DONE, BEST_COMBO }

enum class QuestKind(val counter: Counter, val target: Int, val title: String, val emoji: String) {
    REVIEW_CARDS(Counter.CARDS_REVIEWED, 15, "Revise 15 cards", "🃏"),
    REVIEW_MORE(Counter.CARDS_REVIEWED, 30, "Revise 30 cards", "🃏"),
    ANSWER_QUESTIONS(Counter.QUESTIONS_ANSWERED, 10, "Answer 10 questions", "✍️"),
    CORRECT_FIVE(Counter.CORRECT_ANSWERS, 5, "Get 5 answers right", "✅"),
    FINISH_CHALLENGE(Counter.CHALLENGE_DONE, 1, "Finish today's challenge", "🎯"),
    PLAY_GAME(Counter.GAMES_PLAYED, 2, "Play 2 quick games", "🎮"),
    SCORE_POINTS(Counter.GAME_POINTS, 15, "Score 15 points in games", "⚡"),
    VOICE_LESSON(Counter.LESSONS_DONE, 1, "Finish a voice lesson", "🎧"),
    TWO_LESSONS(Counter.LESSONS_DONE, 2, "Finish 2 voice lessons", "🎧"),
    COMBO_FIVE(Counter.BEST_COMBO, 5, "Get 5 right in a row", "🔥"),
}

data class Quest(val kind: QuestKind, val progress: Int) {
    val done get() = progress >= kind.target
    val fraction get() = (progress.toFloat() / kind.target).coerceIn(0f, 1f)
}

object Quests {
    const val XP_PER_QUEST = 20
    const val XP_ALL_DONE_BONUS = 30
    private val LEARN = listOf(QuestKind.FINISH_CHALLENGE, QuestKind.ANSWER_QUESTIONS, QuestKind.CORRECT_FIVE)
    private val REVISE = listOf(QuestKind.REVIEW_CARDS, QuestKind.REVIEW_MORE)
    private val FUN = listOf(QuestKind.PLAY_GAME, QuestKind.SCORE_POINTS, QuestKind.COMBO_FIVE, QuestKind.VOICE_LESSON, QuestKind.TWO_LESSONS)

    /**
     * Three quests for the day: one learning, one revision, one fun. The same day always gives
     * the same quests. Voice-lesson quests appear only when there are chapters to teach.
     */
    fun forDay(epochDay: Long, hasChapters: Boolean): List<QuestKind> {
        val r = Random(epochDay * 7919 + 17)
        val fun_ = FUN.filter { hasChapters || it.counter != Counter.LESSONS_DONE }
        return listOf(LEARN[r.nextInt(LEARN.size)], REVISE[r.nextInt(REVISE.size)], fun_[r.nextInt(fun_.size)])
    }

    fun progress(kinds: List<QuestKind>, counters: Map<Counter, Int>): List<Quest> =
        kinds.map { Quest(it, counters[it.counter] ?: 0) }

    /** Quests that have just been completed and not yet rewarded. */
    fun newlyDone(quests: List<Quest>, rewarded: Set<QuestKind>): List<Quest> = quests.filter { it.done && it.kind !in rewarded }
}

// ---------------- Streak freezes ----------------

object Freezes {
    const val MAX = 2
    const val EARN_EVERY_DAYS = 7

    /** Streak counting frozen days as kept: consecutive days ending today (or yesterday). */
    fun streak(activeDays: Set<Long>, frozenDays: Set<Long>, today: Long): Int {
        // Frozen days keep the streak alive but do not add to it.
        val kept = activeDays + frozenDays
        var day = if (today in kept) today else today - 1
        var n = 0
        while (day in kept) { if (day in activeDays) n++; day-- }
        return n
    }

    /**
     * When yesterday was missed but the day before keeps a streak alive, a freeze covers
     * yesterday. Returns the day to freeze, or null. Only one missed day can be bridged.
     */
    fun dayToFreeze(activeDays: Set<Long>, frozenDays: Set<Long>, today: Long, freezesLeft: Int): Long? {
        val yesterday = today - 1
        if (freezesLeft <= 0 || yesterday in activeDays || yesterday in frozenDays) return null
        val before = today - 2
        return if (before in activeDays || before in frozenDays) yesterday else null
    }

    /** A freeze is earned each time the streak reaches a multiple of 7, up to [MAX] held. */
    fun earnsFreeze(streak: Int, held: Int): Boolean = streak > 0 && streak % EARN_EVERY_DAYS == 0 && held < MAX
}

// ---------------- Combos ----------------

object Combos {
    /** Bonus XP at 3, 5 and 10 correct answers in a row. */
    fun bonusAt(streak: Int): Int = when (streak) { 3 -> 5; 5 -> 10; 10 -> 25; else -> 0 }
}

// ---------------- Quick games ----------------

/** A fact to play with: a term and its meaning, taken from the student's own cards. */
data class Fact(val id: String, val term: String, val meaning: String, val module: String = "")

data class SpeedQuestion(val fact: Fact, val prompt: String, val options: List<String>, val correct: Int)
data class TrueFalseItem(val term: String, val meaning: String, val isTrue: Boolean, val truth: String)
data class MatchRound(val facts: List<Fact>, val meaningsOrder: List<Int>)

object Games {
    const val SPEED_SECONDS = 60
    const val BLITZ_SECONDS = 45
    const val MATCH_PAIRS = 5

    private val QUESTION = Regex("""^(?:what (?:is|are|does)|define|explain|describe)\s+(?:an?\s+|the\s+)?(.+?)\??$""", RegexOption.IGNORE_CASE)

    /** The term a card asks about: "What is a socket?" -> "socket". Null when the card is not term-shaped. */
    fun termOf(question: String): String? {
        val m = QUESTION.find(question.trim()) ?: return null
        val t = m.groupValues[1].trim().trimEnd('.', '?', ':')
        return t.takeIf { it.length in 2..60 && it.split(' ').size <= 6 && !it.contains(" of ") }
    }

    /** Shortens a meaning for a game screen and hides the term inside it. */
    fun clue(fact: Fact, maxLength: Int = 180): String {
        var m = fact.meaning.trim().removePrefix("${fact.term}:").trim()
        m = m.replace(Regex("(?i)\\b" + Regex.escape(fact.term) + "\\b"), "____")
        val cut = m.indexOf(". ").takeIf { it in 30..maxLength }
        return (if (cut != null) m.substring(0, cut + 1) else m).let { if (it.length > maxLength) it.take(maxLength).substringBeforeLast(' ') + "…" else it }
    }

    /** Facts that make fair game items: distinct terms with real meanings. */
    fun playable(facts: List<Fact>): List<Fact> =
        facts.filter { it.term.isNotBlank() && it.meaning.length >= 15 }.distinctBy { it.term.lowercase() }

    fun canPlay(facts: List<Fact>) = playable(facts).size >= 4

    /** Endless speed-round questions: a clue and four terms to choose from. */
    fun speedRound(facts: List<Fact>, count: Int, seed: Long): List<SpeedQuestion> {
        val pool = playable(facts); if (pool.size < 4) return emptyList()
        val r = Random(seed)
        return List(count) { i ->
            val fact = pool[(i + r.nextInt(pool.size)) % pool.size]
            val others = pool.filter { it.term != fact.term }.shuffled(r).take(3).map { it.term }
            val options = (others + fact.term).shuffled(r)
            SpeedQuestion(fact, clue(fact), options, options.indexOf(fact.term))
        }
    }

    /** True/false statements: half pair a term with its own meaning, half with another term's. */
    fun trueFalse(facts: List<Fact>, count: Int, seed: Long): List<TrueFalseItem> {
        val pool = playable(facts); if (pool.size < 4) return emptyList()
        val r = Random(seed)
        return List(count) {
            val fact = pool[r.nextInt(pool.size)]
            val truthful = r.nextBoolean()
            val shown = if (truthful) fact else pool.filter { it.term != fact.term }.random(r)
            TrueFalseItem(fact.term, clue(shown), truthful, clue(fact))
        }
    }

    /** Five terms and their meanings, the meanings in a shuffled order. */
    fun matchRound(facts: List<Fact>, seed: Long): MatchRound? {
        val pool = playable(facts); if (pool.size < MATCH_PAIRS) return null
        val r = Random(seed)
        val pick = pool.shuffled(r).take(MATCH_PAIRS)
        var order = pick.indices.shuffled(r)
        if (order == pick.indices.toList()) order = order.reversed()
        return MatchRound(pick, order)
    }

    /** Points for a speed answer: 1, plus 1 for answering in under 3 seconds. */
    fun speedPoints(correct: Boolean, millis: Long): Int = if (!correct) 0 else if (millis < 3000) 2 else 1

    /** XP for a finished game: one per point, capped so games never outweigh real study. */
    fun xpFor(points: Int): Int = points.coerceIn(0, 30)
}

// ---------------- Voice lessons ----------------

data class Chapter(val id: String, val moduleId: String, val name: String, val moduleOrder: Int)

object Lessons {
    const val MIN_PER_DAY = 2
    const val PART_CHARS = 2500

    /** Next chapters to teach in course order, taking turns between modules. */
    fun queue(chapters: List<Chapter>, taught: Set<String>): List<Chapter> {
        val byModule = chapters.filter { it.id !in taught }
            .sortedWith(compareBy<Chapter> { it.moduleOrder }.thenComparator { a, b -> naturalCompare(a.name, b.name) })
            .groupBy { it.moduleId }.values.map { ArrayDeque(it) }
        val out = mutableListOf<Chapter>()
        var i = 0
        while (byModule.any { it.isNotEmpty() }) { val q = byModule[i % byModule.size]; if (q.isNotEmpty()) out += q.removeFirst(); i++ }
        return out
    }

    fun plan(chapters: List<Chapter>, taught: Set<String>, perDay: Int): List<Chapter> =
        queue(chapters, taught).take(maxOf(MIN_PER_DAY, perDay))

    /** Groups a chapter's pages into spoken parts of about [PART_CHARS] characters. */
    fun parts(pages: List<String>, size: Int = PART_CHARS): List<List<Int>> {
        val out = mutableListOf<List<Int>>(); var cur = mutableListOf<Int>(); var len = 0
        pages.forEachIndexed { i, text ->
            val t = text.trim(); if (t.isEmpty()) return@forEachIndexed
            if (len + t.length > size && cur.isNotEmpty()) { out += cur; cur = mutableListOf(); len = 0 }
            cur += i; len += minOf(t.length, 4000)
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    /** Reads notes aloud in a natural way when no AI is available. */
    fun readAloud(title: String, pages: List<String>, part: Int, total: Int): String {
        val body = pages.joinToString("\n").lines().map { it.trim().replace(Regex("^(?:[-•*▪●]|\\d+[.)])\\s+"), "") }
            .filter { it.length > 2 }.joinToString(" ") { if (it.last() in ".!?:") it else "$it." }
        val head = if (part == 0) "Today's chapter is $title. I'll read it with you from your notes. " else "Part ${part + 1}. "
        val tail = if (part == total - 1) " That is the end of this chapter." else " Any questions before we go on?"
        return head + body + tail
    }

    private val CONTINUE = Regex("""^(yes|yeah|yep|ok(ay)?|sure|continue|carry on|go on|next|go ahead|proceed|keep going|move on|no questions?|nothing|i'?m (ready|good|fine)|ready)\b""", RegexOption.IGNORE_CASE)
    private val STOP = Regex("""^(stop|pause|that'?s (all|enough)|end (the )?lesson|finish|quit)\b""", RegexOption.IGNORE_CASE)
    private val REPEAT = Regex("""^(repeat|say (that|it) again|again|come again|pardon)\b""", RegexOption.IGNORE_CASE)

    enum class Reply { CONTINUE, STOP, REPEAT, QUESTION }
    fun understand(said: String): Reply {
        val t = said.trim()
        return when {
            t.isEmpty() || CONTINUE.containsMatchIn(t) -> Reply.CONTINUE
            STOP.containsMatchIn(t) -> Reply.STOP
            REPEAT.containsMatchIn(t) -> Reply.REPEAT
            else -> Reply.QUESTION
        }
    }

    /** Sentence-sized pieces for text-to-speech, without markdown or page markers. */
    fun speechPieces(text: String): List<String> {
        val clean = text.replace(Regex("[*#_`>|]+"), "").replace(Regex("\\[p:[^]]*]"), "")
            .replace(Regex("\\s*\\n+\\s*"), ". ").replace(Regex("\\.\\s*\\."), ".").trim()
        val out = mutableListOf<String>(); var cur = StringBuilder()
        for (s in clean.split(Regex("(?<=[.!?;:])\\s+"))) {
            if (cur.length + s.length > 300 && cur.isNotEmpty()) { out += cur.toString(); cur = StringBuilder() }
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(s)
        }
        if (cur.isNotBlank()) out += cur.toString()
        return out.filter { p -> p.any { it.isLetterOrDigit() } }
    }

    private fun naturalCompare(a: String, b: String): Int {
        val ra = Regex("\\d+|\\D+").findAll(a.lowercase()).map { it.value }.toList()
        val rb = Regex("\\d+|\\D+").findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(ra.size, rb.size)) {
            val x = ra[i]; val y = rb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) x.toBigInteger().compareTo(y.toBigInteger()) else x.compareTo(y)
            if (c != 0) return c
        }
        return ra.size - rb.size
    }
}
