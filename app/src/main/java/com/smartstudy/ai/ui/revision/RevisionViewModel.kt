package com.smartstudy.ai.ui.revision

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.domain.model.Rating
import com.smartstudy.ai.domain.model.StudyCard
import com.smartstudy.ai.domain.repository.StudyRepository
import com.smartstudy.ai.domain.srs.SpacedRepetitionEngine
import com.smartstudy.ai.domain.srs.ReviewState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RevisionState(
    val loading: Boolean = true,
    val cards: List<StudyCard> = emptyList(),
    val index: Int = 0,
    val revealed: Boolean = false,
    val reviewed: Int = 0,
    val message: String? = null,
) {
    val current: StudyCard? get() = cards.getOrNull(index)
    val finished: Boolean get() = !loading && current == null
}

@HiltViewModel
class RevisionViewModel @Inject constructor(
    handle: androidx.lifecycle.SavedStateHandle,
    private val study: StudyRepository,
    private val tracker: com.smartstudy.ai.data.engage.EngagementTracker,
) : ViewModel() {
    val bookmarksMode: Boolean = handle.get<String>("mode") == "bookmarks"
    private val _state = MutableStateFlow(RevisionState())
    val state: StateFlow<RevisionState> = _state.asStateFlow()
    private var shownAt = System.currentTimeMillis()

    init {
        viewModelScope.launch {
            _state.value = RevisionState(loading = false, cards = if (bookmarksMode) study.bookmarkedCards() else study.dueCards(SESSION_SIZE))
            shownAt = System.currentTimeMillis()
        }
    }

    fun reveal() = _state.update { it.copy(revealed = true) }

    fun rate(rating: Rating) {
        val card = _state.value.current ?: return
        val seconds = ((System.currentTimeMillis() - shownAt) / 1000).coerceIn(0, 600)
        viewModelScope.launch {
            study.rateCard(card.id, rating, seconds)
            runCatching {
                val xp = if (rating == Rating.AGAIN || rating == Rating.DIFFICULT) com.smartstudy.ai.domain.progress.XpRules.DIFFICULT_CARD_REVISED
                    else com.smartstudy.ai.domain.progress.XpRules.CARD_REVIEWED
                tracker.cardReviewed(xp)
            }
            _state.update { it.copy(index = it.index + 1, revealed = false, reviewed = it.reviewed + 1, message = null) }
            shownAt = System.currentTimeMillis()
        }
    }

    fun toggleBookmark() {
        val card = _state.value.current ?: return
        viewModelScope.launch {
            study.setBookmarked(card.id, !card.bookmarked)
            _state.update { s -> s.copy(cards = s.cards.map { if (it.id == card.id) it.copy(bookmarked = !it.bookmarked) else it }) }
        }
    }

    fun report(note: String) {
        val card = _state.value.current ?: return
        viewModelScope.launch {
            study.reportCard(card.id, note)
            // A reported card leaves revision until it is checked, so skip ahead.
            _state.update { it.copy(index = it.index + 1, revealed = false, message = "Thanks. That card is hidden until it is checked.") }
        }
    }

    /** Preview of when each button would bring a never-seen card back; shown under the buttons. */
    fun intervalLabel(rating: Rating): String {
        val next = SpacedRepetitionEngine.review(ReviewState(), rating, 0L)
        return when (rating) {
            Rating.AGAIN -> "10 min"
            else -> next.intervalDays.toInt().let { if (it == 1) "1 day" else "$it days" }
        }
    }

    companion object { const val SESSION_SIZE = 20 }
}
