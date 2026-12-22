package com.smartstudy.ai.ui.challenge

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.data.features.MarkingService
import com.smartstudy.ai.data.remote.ApiException
import com.smartstudy.ai.data.remote.MarkResult
import com.smartstudy.ai.data.remote.RunResult
import com.smartstudy.ai.domain.evaluation.Evaluation
import com.smartstudy.ai.domain.evaluation.OfflineAnswerEvaluator
import com.smartstudy.ai.domain.model.ChallengeItemStatus
import com.smartstudy.ai.domain.model.ChallengeQuestion
import com.smartstudy.ai.domain.model.CodeRun
import com.smartstudy.ai.domain.model.ExternalMark
import com.smartstudy.ai.domain.model.QuestionType
import com.smartstudy.ai.domain.model.SelfMark
import com.smartstudy.ai.domain.model.TodayChallenge
import com.smartstudy.ai.domain.repository.ChallengeRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import com.smartstudy.ai.domain.progress.XpRules
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal val CODE_TYPES = setOf(QuestionType.PROGRAMMING, QuestionType.CODE_DEBUGGING, QuestionType.CODE_COMPLETION,
    QuestionType.SQL_QUERY, QuestionType.ALGORITHM_DESIGN)

/** What the student has done on the question in front of them. */
data class Draft(
    val questionId: String? = null,
    val answer: String = "",
    val selected: Int? = null,
    /** On-device estimate; the student confirms it with a self-mark. */
    val checked: Evaluation? = null,
    /** Online examiner's mark; the student just continues. */
    val aiMark: MarkResult? = null,
    val run: RunResult? = null,
    val running: Boolean = false,
    val marking: Boolean = false,
    val startedAt: Long = System.currentTimeMillis(),
    val submitting: Boolean = false,
    val notice: String? = null,
)

data class ChallengeUiState(
    val loading: Boolean = true,
    val challenge: TodayChallenge? = null,
    val catchUp: List<ChallengeQuestion> = emptyList(),
    val catchingUp: Boolean = false,
    val current: ChallengeQuestion? = null,
    val draft: Draft = Draft(),
    val lastResult: Pair<ChallengeQuestion, Evaluation>? = null,
    val sessionStartedAt: Long = System.currentTimeMillis(),
    val generating: Boolean = false,
    val banner: String? = null,
)

@HiltViewModel
class ChallengeViewModel @Inject constructor(
    private val repo: ChallengeRepository,
    private val marking: MarkingService,
    private val tracker: com.smartstudy.ai.data.engage.EngagementTracker,
) : ViewModel() {
    /** Correct answers in a row this session; shown as a flame and rewarded at 3, 5 and 10. */
    private val _combo = MutableStateFlow(0)
    val combo: StateFlow<Int> = _combo
    private val draft = MutableStateFlow(Draft())
    private val lastResult = MutableStateFlow<Pair<ChallengeQuestion, Evaluation>?>(null)
    private val catchingUp = MutableStateFlow(false)
    private val extra = MutableStateFlow(false to (null as String?)) // generating, banner
    private val sessionStart = System.currentTimeMillis()

    init { viewModelScope.launch { runCatching { repo.ensureTodayChallenge() } } }

    val state: StateFlow<ChallengeUiState> = combine(
        repo.observeTodayChallenge(), repo.observeCatchUp(), draft, lastResult, combine(catchingUp, extra) { a, b -> a to b },
    ) { ch, catchUp, d, last, (cu, ex) ->
        val next = if (cu) catchUp.firstOrNull() else
            ch?.questions?.firstOrNull { it.status == ChallengeItemStatus.PENDING } ?: ch?.questions?.firstOrNull { it.status == ChallengeItemStatus.SKIPPED }
        val current = if (last != null) null else next
        if (current != null && d.questionId != current.id) draft.value = Draft(questionId = current.id)
        ChallengeUiState(false, ch, catchUp, cu, current, if (d.questionId == current?.id) d else Draft(current?.id), last, sessionStart, ex.first, ex.second)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChallengeUiState())

    fun setAnswer(text: String) = draft.update { it.copy(answer = text) }
    fun select(option: Int) = draft.update { it.copy(selected = option) }
    fun startCatchUp(on: Boolean) { catchingUp.value = on; lastResult.value = null }

    fun run() {
        val q = state.value.current ?: return
        val code = state.value.draft.answer
        draft.update { it.copy(running = true, notice = null) }
        viewModelScope.launch {
            marking.run(q.programmingLanguage ?: "Python", code)
                .onSuccess { r -> draft.update { it.copy(run = r, running = false) } }
                .onFailure { e -> draft.update { it.copy(running = false, notice = e.message ?: "Could not run the code") } }
        }
    }

    /** Multiple choice: marked and saved at once. Typed/code: online examiner if available, else on-device estimate. */
    fun check() {
        val s = state.value
        val q = s.current ?: return
        val d = s.draft
        if (q.correctOptionIndex != null) {
            if (d.selected == null) return
            val eval = OfflineAnswerEvaluator.evaluateChoice(d.selected, q.correctOptionIndex, q.marks)
            save(q, d, selfMark = null, external = null, correct = eval.isCorrect, partial = eval.marksAwarded > 0) { lastResult.value = q to eval }
            return
        }
        viewModelScope.launch {
            if (marking.available()) {
                draft.update { it.copy(marking = true, notice = null) }
                val res = marking.mark(q, d.answer, d.run)
                res.onSuccess { m -> draft.update { it.copy(aiMark = m, marking = false) }; return@launch }
                val e = res.exceptionOrNull()
                draft.update { it.copy(marking = false, notice = if (e is ApiException && e.offline) "Offline: marked on this phone instead." else "Online marking failed; marked on this phone.") }
            }
            val eval = OfflineAnswerEvaluator.evaluateText(d.answer, q.expectedAnswer.orEmpty(), q.keyTerms, q.marks)
            draft.update { it.copy(checked = eval) }
        }
    }

    fun acceptAiMark() {
        val s = state.value
        val q = s.current ?: return
        val m = s.draft.aiMark ?: return
        save(q, s.draft, null, ExternalMark(m.marksAwarded, m.isCorrect, m.feedback, m.improvedAnswer, m.evaluator),
            correct = m.isCorrect, partial = m.marksAwarded > 0) {}
    }

    fun selfMark(mark: SelfMark) {
        val s = state.value
        val q = s.current ?: return
        save(q, s.draft, mark, null, correct = mark == SelfMark.CORRECT, partial = mark != SelfMark.WRONG) {}
    }

    fun skip() {
        val s = state.value
        val q = s.current ?: return
        val challengeId = q.challengeId ?: s.challenge?.challengeId ?: return
        if (s.catchingUp) { catchingUp.value = false; return } // catch-up items simply stay for later
        viewModelScope.launch { repo.skipQuestion(challengeId, q.id) }
    }

    fun next() { lastResult.value = null }

    fun generatePractice() {
        extra.value = true to null
        viewModelScope.launch {
            val r = repo.generatePractice()
            extra.value = false to (r.fold({ n -> if (n == 0) "No new questions could be made from your notes." else "Added $n AI practice questions (labelled AI)." }, { it.message }))
        }
    }

    private fun save(q: ChallengeQuestion, d: Draft, selfMark: SelfMark?, external: ExternalMark?, correct: Boolean, partial: Boolean, after: () -> Unit) {
        val challengeId = q.challengeId ?: state.value.challenge?.challengeId ?: return
        draft.update { it.copy(submitting = true) }
        val codeRun = if (q.type in CODE_TYPES && d.answer.isNotBlank())
            CodeRun(q.programmingLanguage ?: "Text", d.answer, d.run?.compiled, d.run?.stdout, d.run?.stderr) else null
        viewModelScope.launch {
            val before = state.value.challenge
            repo.submitAnswer(challengeId, q.id, d.answer.ifBlank { null }, d.selected, selfMark, d.startedAt, external, codeRun)
            after()
            _combo.value = if (correct) _combo.value + 1 else 0
            runCatching {
                tracker.answered(correct, if (correct) XpRules.CORRECT_ANSWER else if (partial) XpRules.PARTLY_CORRECT_ANSWER else 0, _combo.value)
                val now = repo.observeTodayChallenge().first()
                if (before != null && now != null && now.challengeId == before.challengeId && now.questions.size >= now.target &&
                    before.answered < before.questions.size && now.answered >= now.questions.size) tracker.challengeCompleted()
            }
        }
    }
}
