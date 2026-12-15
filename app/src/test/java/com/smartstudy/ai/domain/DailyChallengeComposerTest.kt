package com.smartstudy.ai.domain

import com.smartstudy.ai.domain.challenge.CandidateQuestion
import com.smartstudy.ai.domain.challenge.DailyChallengeComposer
import com.smartstudy.ai.domain.model.ChallengeSlot
import com.smartstudy.ai.domain.model.ContentOrigin
import com.smartstudy.ai.domain.model.QuestionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyChallengeComposerTest {
    private val now = 1_800_000_000_000L

    private fun bank(perType: Int, origin: ContentOrigin = ContentOrigin.PAST_PAPER) =
        QuestionType.entries.flatMap { type ->
            (1..perType).map { CandidateQuestion("${origin.name}-${type.name}-$it", type, origin, "m1", null, false) }
        }

    @Test fun targetIsNeverBelowTen() {
        assertEquals(10, DailyChallengeComposer.effectiveTarget(0))
        assertEquals(10, DailyChallengeComposer.effectiveTarget(5))
        assertEquals(14, DailyChallengeComposer.effectiveTarget(14))
    }

    @Test fun defaultMixMatchesSpecificationTable() {
        val mix = DailyChallengeComposer.slotTargets(10, programmingHeavy = false)
        assertEquals(3, mix[ChallengeSlot.DEFINITION])
        assertEquals(2, mix[ChallengeSlot.SHORT_EXPLANATION])
        assertEquals(1, mix[ChallengeSlot.COMPARISON])
        assertEquals(1, mix[ChallengeSlot.MULTIPLE_CHOICE])
        assertEquals(2, mix[ChallengeSlot.PRACTICAL])
        assertEquals(1, mix[ChallengeSlot.SCENARIO])
        assertEquals(10, mix.values.sum())
    }

    @Test fun programmingHeavyModulesGetMorePractical() {
        val mix = DailyChallengeComposer.slotTargets(10, programmingHeavy = true)
        assertEquals(4, mix[ChallengeSlot.PRACTICAL])
        assertEquals(10, mix.values.sum())
        assertTrue(DailyChallengeComposer.isProgrammingHeavy(2, 3))
        assertFalse(DailyChallengeComposer.isProgrammingHeavy(1, 2))
    }

    @Test fun higherUserTargetGrowsSlotsToMatch() {
        assertEquals(13, DailyChallengeComposer.slotTargets(13, false).values.sum())
    }

    @Test fun fullBankGivesExactlyTenDistinctQuestions() {
        val plan = DailyChallengeComposer.compose(bank(5), 10, false, now, seed = 1)
        assertEquals(10, plan.questionIds.size)
        assertEquals(10, plan.questionIds.toSet().size)
        assertEquals(0, plan.shortfall)
    }

    @Test fun backFillsFromOtherTypesWhenASlotIsEmpty() {
        val onlyDefinitions = bank(20).filter { it.type == QuestionType.DEFINITION }
        val plan = DailyChallengeComposer.compose(onlyDefinitions, 10, false, now, seed = 1)
        assertEquals(10, plan.questionIds.size)
        assertEquals(0, plan.shortfall)
    }

    @Test fun smallBankReportsShortfallInsteadOfLoweringTarget() {
        val plan = DailyChallengeComposer.compose(bank(1).take(4), 10, false, now, seed = 1)
        assertEquals(10, plan.target)
        assertEquals(4, plan.questionIds.size)
        assertEquals(6, plan.shortfall)
    }

    @Test fun pastPaperQuestionsArePreferredOverAiPractice() {
        val candidates = bank(3, ContentOrigin.AI_GENERATED) + bank(3, ContentOrigin.PAST_PAPER)
        val plan = DailyChallengeComposer.compose(candidates, 10, false, now, seed = 7)
        assertTrue(plan.questionIds.all { it.startsWith("PAST_PAPER") })
    }

    @Test fun dueQuestionsComeFirst() {
        val due = CandidateQuestion("due-def", QuestionType.DEFINITION, ContentOrigin.PAST_PAPER, "m1", now - 1, true)
        val plan = DailyChallengeComposer.compose(bank(5) + due, 10, false, now, seed = 3)
        assertTrue("due-def" in plan.questionIds)
    }

    @Test fun excludedQuestionsAreNotPicked() {
        val all = bank(5)
        val excluded = all.take(30).map { it.id }.toSet()
        val plan = DailyChallengeComposer.compose(all, 10, false, now, seed = 1, exclude = excluded)
        assertTrue(plan.questionIds.none { it in excluded })
    }

    @Test fun sameSeedGivesSameChallenge() {
        val a = DailyChallengeComposer.compose(bank(5), 10, false, now, seed = 42)
        val b = DailyChallengeComposer.compose(bank(5), 10, false, now, seed = 42)
        assertEquals(a.questionIds, b.questionIds)
    }
}
