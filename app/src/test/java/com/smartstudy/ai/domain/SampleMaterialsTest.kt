package com.smartstudy.ai.domain

import com.smartstudy.ai.domain.challenge.CandidateQuestion
import com.smartstudy.ai.domain.challenge.DailyChallengeComposer
import com.smartstudy.ai.domain.extraction.ExtractedPage
import com.smartstudy.ai.domain.extraction.RuleBasedConceptExtractor
import com.smartstudy.ai.domain.model.ContentOrigin
import com.smartstudy.ai.domain.model.QuestionType
import com.smartstudy.ai.domain.papers.PastPaperParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Runs the demo files in /sample-materials through the same pipeline the app uses. */
class SampleMaterialsTest {
    private fun read(name: String): List<ExtractedPage> {
        val dir = listOf(File("../sample-materials"), File("sample-materials")).first { it.exists() }
        return listOf(ExtractedPage(1, File(dir, name).readText()))
    }

    @Test fun lectureNotesBecomeCards() {
        val r = RuleBasedConceptExtractor.extract(read("OOP Lecture 4 - Polymorphism.txt") + read("Networks Lecture 6 - Addressing.txt"))
        val terms = r.definitions.map { it.term }
        listOf("Inheritance", "Encapsulation", "Polymorphism", "Method overloading", "Method overriding", "DHCP", "DNS", "TCP", "UDP")
            .forEach { assertTrue("missing $it in $terms", it in terms) }
        assertTrue(r.cards.size >= 12)
    }

    @Test fun pastPaperAndGuideMakeAFullChallenge() {
        val paper = PastPaperParser.parse(read("OOP Past Paper November 2024.txt"))
        assertEquals(2024, paper.info.year)
        assertEquals(9, paper.questions.size)
        val types = paper.questions.associate { it.key to it.type }
        assertEquals(QuestionType.PROGRAMMING, types["1c"])
        assertEquals(QuestionType.MULTIPLE_CHOICE, types["2"])
        assertEquals(QuestionType.CODE_DEBUGGING, types["3a"])
        assertEquals(QuestionType.SCENARIO, types["3b"])
        assertEquals(QuestionType.TRUE_FALSE, types["3d"])
        assertEquals("C++", paper.questions.first { it.key == "3c" }.language)

        val guide = PastPaperParser.parse(read("OOP Marking Guide November 2024.txt")).questions
        val matched = PastPaperParser.matchGuide(paper.questions, guide)
        assertEquals(9, matched.size)

        // Nine past-paper questions plus practice from notes still give a full 10-question day.
        val notes = RuleBasedConceptExtractor.extract(read("OOP Lecture 4 - Polymorphism.txt")).questions
        val bank = paper.questions.map { CandidateQuestion("p" + it.key, it.type, ContentOrigin.PAST_PAPER, "m", null, false) } +
            notes.mapIndexed { i, q -> CandidateQuestion("n$i", q.type, ContentOrigin.PRACTICE_FROM_NOTES, "m", null, false) }
        val plan = DailyChallengeComposer.compose(bank, 10, programmingHeavy = true, nowMillis = 0, seed = 1)
        assertEquals(10, plan.questionIds.size)
        assertEquals(0, plan.shortfall)
        assertEquals(9, plan.questionIds.count { it.startsWith("p") }) // every past-paper question is used first
    }
}
