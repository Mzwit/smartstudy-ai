package com.smartstudy.ai.domain

import com.smartstudy.ai.domain.model.MemoryStatus
import com.smartstudy.ai.domain.model.Rating
import com.smartstudy.ai.domain.srs.ReviewState
import com.smartstudy.ai.domain.srs.SpacedRepetitionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpacedRepetitionEngineTest {
    private val day = 24 * 60 * 60 * 1000L
    private val now = 1_800_000_000_000L

    @Test fun newItemIsNew() {
        assertEquals(MemoryStatus.NEW, SpacedRepetitionEngine.status(ReviewState(), now))
    }

    @Test fun againBringsItemBackInTenMinutes() {
        val s = SpacedRepetitionEngine.review(ReviewState(), Rating.AGAIN, now)
        assertEquals(now + 10 * 60 * 1000L, s.dueAtMillis)
        assertEquals(0, s.repetitions)
        assertEquals(1, s.lapses)
        assertEquals(MemoryStatus.NEEDS_REVISION, SpacedRepetitionEngine.status(s, now))
    }

    @Test fun goodFollowsSm2Steps() {
        var s = SpacedRepetitionEngine.review(ReviewState(), Rating.GOOD, now)
        assertEquals(1.0, s.intervalDays, 0.0)
        s = SpacedRepetitionEngine.review(s, Rating.GOOD, now)
        assertEquals(6.0, s.intervalDays, 0.0)
        s = SpacedRepetitionEngine.review(s, Rating.GOOD, now)
        assertEquals(15.0, s.intervalDays, 0.001) // 6 x 2.5
        assertEquals(now + 15 * day, s.dueAtMillis)
    }

    @Test fun difficultIsShorterThanGoodWhichIsShorterThanEasy() {
        val seen = SpacedRepetitionEngine.review(
            SpacedRepetitionEngine.review(ReviewState(), Rating.GOOD, now), Rating.GOOD, now,
        )
        val hard = SpacedRepetitionEngine.review(seen, Rating.DIFFICULT, now).intervalDays
        val good = SpacedRepetitionEngine.review(seen, Rating.GOOD, now).intervalDays
        val easy = SpacedRepetitionEngine.review(seen, Rating.EASY, now).intervalDays
        assertTrue("$hard < $good", hard < good)
        assertTrue("$good < $easy", good < easy)
    }

    @Test fun easeNeverDropsBelowMinimum() {
        var s = ReviewState()
        repeat(20) { s = SpacedRepetitionEngine.review(s, Rating.AGAIN, now) }
        assertEquals(SpacedRepetitionEngine.MIN_EASE, s.easeFactor, 0.0)
    }

    @Test fun reachesMasteredAfterLongInterval() {
        var s = ReviewState()
        var t = now
        repeat(4) {
            s = SpacedRepetitionEngine.review(s, Rating.GOOD, t)
            t = s.dueAtMillis
        }
        assertTrue(s.intervalDays >= 21.0)
        assertEquals(MemoryStatus.MASTERED, SpacedRepetitionEngine.status(s, t))
    }

    @Test fun lapseOlderThanAWeekNoLongerNeedsRevision() {
        val lapsed = SpacedRepetitionEngine.review(ReviewState(), Rating.AGAIN, now)
        val later = now + 8 * day
        val relearned = SpacedRepetitionEngine.review(lapsed, Rating.GOOD, later)
        assertEquals(MemoryStatus.LEARNING, SpacedRepetitionEngine.status(relearned, later))
    }

    @Test fun threeLapsesAskForSimplerExplanation() {
        var s = ReviewState()
        repeat(3) { s = SpacedRepetitionEngine.review(s, Rating.AGAIN, now) }
        assertTrue(SpacedRepetitionEngine.needsSimplerExplanation(s))
    }
}
