package com.smartstudy.ai.domain

import com.smartstudy.ai.domain.evaluation.OfflineAnswerEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineAnswerEvaluatorTest {
    private val expected = "DHCP automatically assigns IP addresses and other network configuration to devices."
    private val terms = listOf("automatically", "IP address", "network configuration", "devices")

    @Test fun choiceIsExact() {
        assertEquals(2.0, OfflineAnswerEvaluator.evaluateChoice(1, 1, 2).marksAwarded, 0.0)
        assertFalse(OfflineAnswerEvaluator.evaluateChoice(0, 1, 2).isCorrect)
        assertFalse(OfflineAnswerEvaluator.evaluateChoice(1, 1, 2).provisional)
    }

    @Test fun fullAnswerGetsFullMarks() {
        val e = OfflineAnswerEvaluator.evaluateText(
            "It automatically gives each device an IP address plus the network configuration.", expected, terms, 4,
        )
        assertEquals(4.0, e.marksAwarded, 0.0)
        assertTrue(e.isCorrect)
        assertTrue(e.provisional)
    }

    @Test fun partialAnswerGetsPartialMarksAndNamesMissingPoints() {
        val e = OfflineAnswerEvaluator.evaluateText("It gives devices an IP address.", expected, terms, 4)
        assertEquals(2.0, e.marksAwarded, 0.0)
        assertTrue("automatically" in e.missingTerms)
    }

    @Test fun blankAnswerScoresZero() {
        val e = OfflineAnswerEvaluator.evaluateText("", expected, terms, 4)
        assertEquals(0.0, e.marksAwarded, 0.0)
        assertEquals("No answer given.", e.feedback)
    }

    @Test fun termsFallBackToExpectedAnswerWords() {
        val e = OfflineAnswerEvaluator.evaluateText(
            "assigns IP addresses automatically to devices with network configuration", expected, emptyList(), 2,
        )
        assertTrue(e.isCorrect)
    }
}
