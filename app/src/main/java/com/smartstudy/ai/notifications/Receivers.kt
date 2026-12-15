package com.smartstudy.ai.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.smartstudy.ai.domain.evaluation.OfflineAnswerEvaluator
import com.smartstudy.ai.domain.model.Rating
import com.smartstudy.ai.domain.repository.StudyRepository
import com.smartstudy.ai.widget.WidgetUpdater
import com.smartstudy.ai.work.Scheduler
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Handles the buttons on a learning-card notification without opening the app. */
@AndroidEntryPoint
class CardActionReceiver : BroadcastReceiver() {
    @Inject lateinit var study: StudyRepository

    override fun onReceive(context: Context, intent: Intent) {
        val cardId = intent.getStringExtra(CARD_ID) ?: return
        val notifId = intent.getIntExtra(NOTIF_ID, 0)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val card = study.card(cardId) ?: return@launch
                when (intent.action) {
                    REVEAL -> Notifier.postCardAnswer(context, card, notifId)
                    TYPED -> {
                        val typed = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifier.KEY_TYPED_ANSWER)?.toString().orEmpty()
                        val e = OfflineAnswerEvaluator.evaluateText(typed, card.answer, card.keyTerms, 2)
                        val verdict = when {
                            e.isCorrect -> "Nice, you've got the key idea."
                            e.marksAwarded > 0 -> "Partly there. Compare with the answer below."
                            else -> "Not quite. Here's the answer."
                        }
                        Notifier.postCardAnswer(context, card, notifId, verdict)
                    }
                    GOOD, AGAIN -> {
                        study.rateCard(cardId, if (intent.action == GOOD) Rating.GOOD else Rating.AGAIN, 20)
                        NotificationManagerCompat.from(context).cancel(notifId)
                        WidgetUpdater.update(context)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val CARD_ID = "card_id"; const val NOTIF_ID = "notif_id"
        const val REVEAL = "com.smartstudy.ai.REVEAL"; const val TYPED = "com.smartstudy.ai.TYPED"
        const val GOOD = "com.smartstudy.ai.GOOD"; const val AGAIN = "com.smartstudy.ai.AGAIN"
    }
}

/** Re-plans after a restart, an app update, or a time or time-zone change. */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Channels.create(context)
        Scheduler.replan(context)
    }
}
