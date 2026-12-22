package com.smartstudy.ai.domain

import com.smartstudy.ai.domain.engage.*
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quests, streak freezes, combos, quick games and voice-lesson planning. */
class EngageTest {
    private fun check(c: Boolean, m: String = "") = assertTrue(m, c)

    @Test fun engagementRules() {
    // quests: deterministic, 3, one of each group, voice only with chapters
    val q1 = Quests.forDay(20000, true); check(q1 == Quests.forDay(20000, true) && q1.size == 3, "quests stable")
    check((19000L..19400L).all { d -> Quests.forDay(d, false).none { it.counter == Counter.LESSONS_DONE } }, "no voice quests without chapters")
    check((19000L..19400L).map { Quests.forDay(it, true)[2] }.toSet().size >= 4, "fun quests vary")
    val pr = Quests.progress(listOf(QuestKind.REVIEW_CARDS, QuestKind.FINISH_CHALLENGE), mapOf(Counter.CARDS_REVIEWED to 20))
    check(pr[0].done && !pr[1].done && pr[0].fraction == 1f, "progress")
    check(Quests.newlyDone(pr, setOf(QuestKind.REVIEW_CARDS)).isEmpty(), "rewarded once")
    // freezes
    val t = 100L
    check(Freezes.streak(setOf(95, 96, 97, 98, 100), setOf(99), t) == 5, "freeze keeps streak: " + Freezes.streak(setOf(95,96,97,98,100), setOf(99), t))
    check(Freezes.streak(setOf(95, 96, 97, 98, 100), emptySet(), t) == 1, "broken without freeze")
    check(Freezes.dayToFreeze(setOf(97, 98), emptySet(), t, 1) == 99L, "freeze yesterday")
    check(Freezes.dayToFreeze(setOf(97, 98), emptySet(), t, 0) == null, "no freeze left")
    check(Freezes.dayToFreeze(setOf(97), emptySet(), t, 1) == null, "two missed days not bridged")
    check(Freezes.earnsFreeze(7, 0) && Freezes.earnsFreeze(14, 1) && !Freezes.earnsFreeze(14, 2) && !Freezes.earnsFreeze(6, 0), "earn")
    check(Combos.bonusAt(3) == 5 && Combos.bonusAt(4) == 0 && Combos.bonusAt(10) == 25, "combo")
    // games
    check(Games.termOf("What is a socket?") == "socket" && Games.termOf("Define middleware.") == "middleware" && Games.termOf("Name the advantages of RMI.") == null, "termOf")
    val facts = listOf("socket" to "A socket is an endpoint for sending and receiving data across a network.",
        "TCP" to "TCP is a connection-oriented protocol that guarantees delivery.", "UDP" to "UDP is a connectionless protocol used for fast transmission.",
        "middleware" to "Middleware refers to software that connects distributed applications.", "XML" to "XML is a markup language used to store and transport data.",
        "WSDL" to "WSDL is an XML format used for describing web services.").mapIndexed { i, (a, b) -> Fact("f$i", a, b) }
    check(Games.canPlay(facts) && !Games.canPlay(facts.take(3)), "canPlay")
    val sr = Games.speedRound(facts, 20, 1); check(sr.size == 20 && sr.all { it.options.size == 4 && it.options[it.correct] == it.fact.term && it.options.toSet().size == 4 }, "speed")
    check(sr.none { it.prompt.contains(it.fact.term) }, "clue hides term")
    val tf = Games.trueFalse(facts, 40, 2); check(tf.count { it.isTrue } in 8..32, "tf balance")
    check(tf.filter { it.isTrue }.all { it.meaning == it.truth } && tf.filter { !it.isTrue }.all { it.meaning != it.truth }, "tf truth")
    val mr = Games.matchRound(facts, 3)!!; check(mr.facts.size == 5 && mr.meaningsOrder.sorted() == (0..4).toList() && mr.meaningsOrder != (0..4).toList(), "match")
    check(Games.speedPoints(true, 2000) == 2 && Games.speedPoints(true, 5000) == 1 && Games.speedPoints(false, 100) == 0 && Games.xpFor(99) == 30, "points")
    // lessons
    val ch = listOf(Chapter("a2", "A", "CSC411 Unit 2 - X", 0), Chapter("a10", "A", "CSC411 Unit 10 - Z", 0), Chapter("a1", "A", "CSC411 Unit 1 - Y", 0), Chapter("b1", "B", "CSC421 Unit 1", 1))
    check(Lessons.queue(ch, emptySet()).map { it.id } == listOf("a1", "b1", "a2", "a10"), "queue " + Lessons.queue(ch, emptySet()).map { it.id })
    check(Lessons.plan(ch, setOf("a1"), 1).map { it.id } == listOf("a2", "b1"), "plan min 2 " + Lessons.plan(ch, setOf("a1"), 1).map { it.id })
    check(Lessons.parts(listOf("x".repeat(1500), "y".repeat(1500), "", "z".repeat(500))) == listOf(listOf(0), listOf(1, 3)), "parts " + Lessons.parts(listOf("x".repeat(1500), "y".repeat(1500), "", "z".repeat(500))))
    check(Lessons.understand("continue please") == Lessons.Reply.CONTINUE && Lessons.understand("") == Lessons.Reply.CONTINUE && Lessons.understand("what is TCP?") == Lessons.Reply.QUESTION && Lessons.understand("stop") == Lessons.Reply.STOP && Lessons.understand("say that again") == Lessons.Reply.REPEAT, "understand")
    val sp = Lessons.speechPieces("**Sockets** are endpoints [p:abc].\n# Check: what is a port?"); check(sp.none { it.contains("*") || it.contains("[p:") || it.contains("#") }, "speech " + sp)
    check(Lessons.readAloud("Sockets", listOf("Intro\n- point one\n- point two"), 0, 1).contains("point one. point two."), "readAloud")
        }
}
