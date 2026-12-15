package com.smartstudy.ai.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.smartstudy.ai.MainActivity
import com.smartstudy.ai.R
import com.smartstudy.ai.domain.model.StudyCard

object Channels {
    const val CARDS = "learning_cards"
    const val CHALLENGE = "daily_challenge"
    const val REVISION = "revision_due"
    const val STREAK = "streak"
    const val PROGRESS = "progress"

    fun create(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        listOf(
            NotificationChannel(CARDS, "Learning cards", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Short questions from your notes during the day"; setSound(null, null)
            },
            NotificationChannel(CHALLENGE, "Daily challenge", NotificationManager.IMPORTANCE_HIGH).apply { description = "Your 10 daily exam questions" },
            NotificationChannel(REVISION, "Revision reminders", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Questions you got wrong, due again" },
            NotificationChannel(STREAK, "Streak reminders", NotificationManager.IMPORTANCE_LOW).apply { description = "A gentle nudge in the evening" },
            NotificationChannel(PROGRESS, "Progress and achievements", NotificationManager.IMPORTANCE_LOW).apply { description = "Daily and weekly summaries" },
        ).forEach(nm::createNotificationChannel)
    }
}

/** Builds and posts every notification. Never posts without permission, in a call, or in Do Not Disturb. */
object Notifier {
    const val EXTRA_OPEN = "open"
    const val OPEN_REVISION = "revision"
    const val OPEN_CHALLENGE = "challenge"
    const val KEY_TYPED_ANSWER = "typed_answer"

    private val ENCOURAGEMENT = listOf(
        "You have a minute. Let's learn something.",
        "Quick one before you scroll on.",
        "Can you remember this?",
        "Small steps add up. Try this one.",
        "You're improving. Keep going.",
    )

    fun canPost(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** True during calls, video meetings (communication mode) and Do Not Disturb. */
    fun shouldStayQuiet(context: Context): Boolean {
        val audio = context.getSystemService(AudioManager::class.java)
        val inCall = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION || audio.mode == AudioManager.MODE_RINGTONE
        val dnd = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
        return inCall || dnd
    }

    fun openApp(context: Context, target: String, code: Int): PendingIntent =
        PendingIntent.getActivity(context, code, Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_OPEN, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun action(context: Context, action: String, cardId: String, notifId: Int, mutable: Boolean = false): PendingIntent =
        PendingIntent.getBroadcast(context, (action + cardId).hashCode(),
            Intent(context, CardActionReceiver::class.java).setAction(action)
                .putExtra(CardActionReceiver.CARD_ID, cardId).putExtra(CardActionReceiver.NOTIF_ID, notifId),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE))

    /** Question first; the answer stays hidden until "Reveal", so the student thinks first. */
    fun postCardQuestion(context: Context, card: StudyCard, notifId: Int) {
        if (!canPost(context)) return
        val typed = RemoteInput.Builder(KEY_TYPED_ANSWER).setLabel("Your answer").build()
        val n = NotificationCompat.Builder(context, Channels.CARDS)
            .setSmallIcon(R.drawable.ic_stat_card)
            .setContentTitle(card.question)
            .setContentText(ENCOURAGEMENT[(card.id.hashCode() and 0x7fffffff) % ENCOURAGEMENT.size])
            .setSubText(card.moduleName)
            .setContentIntent(openApp(context, OPEN_REVISION, notifId))
            .setAutoCancel(true).setOnlyAlertOnce(true).setCategory(NotificationCompat.CATEGORY_REMINDER)
            .addAction(0, "Reveal answer", action(context, CardActionReceiver.REVEAL, card.id, notifId))
            .addAction(NotificationCompat.Action.Builder(0, "Answer", action(context, CardActionReceiver.TYPED, card.id, notifId, mutable = true))
                .addRemoteInput(typed).setAllowGeneratedReplies(false).build())
            .build()
        NotificationManagerCompat.from(context).notifySafe(notifId, n)
    }

    fun postCardAnswer(context: Context, card: StudyCard, notifId: Int, verdict: String? = null) {
        if (!canPost(context)) return
        val label = if (card.origin.name == "LECTURE_MATERIAL") card.sourceLabel else if (card.origin.name == "AI_GENERATED") "AI-generated" else card.sourceLabel
        val body = listOfNotNull(verdict, card.answer, label?.let { "Source: $it" }).joinToString("\n\n")
        val n = NotificationCompat.Builder(context, Channels.CARDS)
            .setSmallIcon(R.drawable.ic_stat_card)
            .setContentTitle(card.question)
            .setContentText(card.answer)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openApp(context, OPEN_REVISION, notifId))
            .setOnlyAlertOnce(true).setAutoCancel(true)
            .addAction(0, "Got it", action(context, CardActionReceiver.GOOD, card.id, notifId))
            .addAction(0, "Revise again", action(context, CardActionReceiver.AGAIN, card.id, notifId))
            .build()
        NotificationManagerCompat.from(context).notifySafe(notifId, n)
    }

    fun postSimple(context: Context, channel: String, id: Int, title: String, text: String, target: String) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_stat_card)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context, target, id)).setAutoCancel(true).build()
        NotificationManagerCompat.from(context).notifySafe(id, n)
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun NotificationManagerCompat.notifySafe(id: Int, n: android.app.Notification) {
        try { notify(id, n) } catch (_: SecurityException) { /* permission revoked meanwhile */ }
    }
}
