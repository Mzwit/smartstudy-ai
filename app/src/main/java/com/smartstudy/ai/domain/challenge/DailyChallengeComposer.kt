package com.smartstudy.ai.domain.challenge

import com.smartstudy.ai.domain.model.ChallengeSlot
import com.smartstudy.ai.domain.model.ContentOrigin
import com.smartstudy.ai.domain.model.QuestionType
import kotlin.random.Random

/** A question the composer may pick. */
data class CandidateQuestion(
    val id: String,
    val type: QuestionType,
    val origin: ContentOrigin,
    val moduleId: String,
    /** Null when the question has never been reviewed. */
    val dueAtMillis: Long?,
    val attempted: Boolean,
)

data class ChallengePlan(
    val target: Int,
    val questionIds: List<String>,
    val slotTargets: Map<ChallengeSlot, Int>,
    /**
     * How many questions are still missing to reach [target]. The UI must show this and
     * offer AI practice generation; the target itself is never lowered.
     */
    val shortfall: Int,
)

/**
 * Builds the daily examination challenge.
 *
 * Rules (non-negotiable): the target is never below [MINIMUM_DAILY_QUESTIONS]; past-paper
 * questions are preferred over AI practice; empty slots are back-filled from other types.
 */
object DailyChallengeComposer {
    const val MINIMUM_DAILY_QUESTIONS = 10

    private val DEFAULT_MIX = linkedMapOf(
        ChallengeSlot.DEFINITION to 3,
        ChallengeSlot.SHORT_EXPLANATION to 2,
        ChallengeSlot.COMPARISON to 1,
        ChallengeSlot.MULTIPLE_CHOICE to 1,
        ChallengeSlot.PRACTICAL to 2,
        ChallengeSlot.SCENARIO to 1,
    )

    private val PROGRAMMING_MIX = linkedMapOf(
        ChallengeSlot.DEFINITION to 2,
        ChallengeSlot.SHORT_EXPLANATION to 1,
        ChallengeSlot.COMPARISON to 1,
        ChallengeSlot.MULTIPLE_CHOICE to 1,
        ChallengeSlot.PRACTICAL to 4,
        ChallengeSlot.SCENARIO to 1,
    )

    /** Order in which extra questions above 10 are added. */
    private val GROWTH_ORDER = listOf(
        ChallengeSlot.PRACTICAL, ChallengeSlot.DEFINITION, ChallengeSlot.SHORT_EXPLANATION,
        ChallengeSlot.SCENARIO, ChallengeSlot.COMPARISON, ChallengeSlot.MULTIPLE_CHOICE,
    )

    fun effectiveTarget(userTarget: Int): Int = maxOf(MINIMUM_DAILY_QUESTIONS, userTarget)

    fun slotTargets(userTarget: Int, programmingHeavy: Boolean): Map<ChallengeSlot, Int> {
        val mix = LinkedHashMap(if (programmingHeavy) PROGRAMMING_MIX else DEFAULT_MIX)
        var extra = effectiveTarget(userTarget) - mix.values.sum()
        var i = 0
        while (extra > 0) {
            val slot = GROWTH_ORDER[i % GROWTH_ORDER.size]
            mix[slot] = mix.getValue(slot) + 1
            extra--; i++
        }
        return mix
    }

    /** More than half of the student's modules are programming modules. */
    fun isProgrammingHeavy(programmingModules: Int, totalModules: Int): Boolean =
        totalModules > 0 && programmingModules * 2 > totalModules

    fun compose(
        candidates: List<CandidateQuestion>,
        userTarget: Int,
        programmingHeavy: Boolean,
        nowMillis: Long,
        seed: Long,
        exclude: Set<String> = emptySet(),
    ): ChallengePlan {
        val target = effectiveTarget(userTarget)
        val slots = slotTargets(userTarget, programmingHeavy)
        val random = Random(seed)
        val pool = candidates
            .filter { it.id !in exclude }
            .distinctBy { it.id }
            .shuffled(random) // varies the pick day to day among equal ranks
            .sortedWith(compareBy<CandidateQuestion>({ rank(it, nowMillis) }, { it.dueAtMillis ?: Long.MAX_VALUE }))

        val chosen = LinkedHashSet<String>()
        for ((slot, count) in slots) {
            pool.asSequence()
                .filter { it.type.slot == slot && it.id !in chosen }
                .take(count)
                .forEach { chosen += it.id }
        }
        // Back-fill from any type so the day still reaches the target.
        if (chosen.size < target) {
            pool.asSequence()
                .filter { it.id !in chosen }
                .take(target - chosen.size)
                .forEach { chosen += it.id }
        }
        return ChallengePlan(
            target = target,
            questionIds = chosen.toList(),
            slotTargets = slots,
            shortfall = (target - chosen.size).coerceAtLeast(0),
        )
    }

    /** Lower rank is picked first. */
    internal fun rank(q: CandidateQuestion, nowMillis: Long): Int {
        val pastPaper = q.origin == ContentOrigin.PAST_PAPER
        val due = q.dueAtMillis != null && q.dueAtMillis <= nowMillis
        return when {
            pastPaper && due -> 0
            pastPaper && !q.attempted -> 1
            !pastPaper && due -> 2
            !pastPaper && !q.attempted -> 3
            pastPaper -> 4
            else -> 5
        }
    }
}
