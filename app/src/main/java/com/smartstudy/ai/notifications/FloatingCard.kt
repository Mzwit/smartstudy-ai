package com.smartstudy.ai.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.smartstudy.ai.domain.model.StudyCard
import com.smartstudy.ai.domain.repository.ProfileRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Optional card drawn over other apps. Only used after the student turns it on AND grants
 * "Display over other apps". It closes itself after 45 seconds, has a one-tap close, and is
 * never shown during calls, meetings or Do Not Disturb (checked by the caller).
 */
object FloatingCard {
    private const val AUTO_CLOSE_MS = 45_000L
    private var current: View? = null
    private val main = Handler(Looper.getMainLooper())

    fun show(context: Context, card: StudyCard) {
        if (!Settings.canDrawOverlays(context)) return
        main.post {
            dismiss(context)
            val app = context.applicationContext
            val wm = app.getSystemService(WindowManager::class.java)
            fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), app.resources.displayMetrics).toInt()

            val root = LinearLayout(app).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = GradientDrawable().apply { setColor(0xFF121A2B.toInt()); cornerRadius = dp(22).toFloat(); setStroke(dp(1), 0xFF2F4A8A.toInt()) }
                elevation = dp(8).toFloat()
            }
            val label = TextView(app).apply { text = "SMARTSTUDY · ${card.moduleName.uppercase()}"; setTextColor(0xFF93C5FD.toInt()); textSize = 11f; letterSpacing = 0.06f }
            val question = TextView(app).apply { text = card.question; setTextColor(0xFFE6EBF5.toInt()); textSize = 18f; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(6), 0, dp(10)) }
            val answer = TextView(app).apply { text = card.answer; setTextColor(0xFFC7D2E8.toInt()); textSize = 15f; visibility = View.GONE; setPadding(0, 0, 0, dp(10)) }
            val row = LinearLayout(app).apply { orientation = LinearLayout.HORIZONTAL }
            fun button(text: String, primary: Boolean, onClick: () -> Unit) = Button(app).apply {
                this.text = text; isAllCaps = false; setTextColor(if (primary) 0xFFFFFFFF.toInt() else 0xFFC7D2E8.toInt())
                background = GradientDrawable().apply { setColor(if (primary) 0xFF3B82F6.toInt() else 0xFF1A2438.toInt()); cornerRadius = dp(12).toFloat() }
                minHeight = dp(44); setOnClickListener { onClick() }
            }
            val reveal = button("Reveal answer", true) {}
            reveal.setOnClickListener { answer.visibility = View.VISIBLE; reveal.visibility = View.GONE }
            row.addView(reveal, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(button("Later", false) { dismiss(app) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
            row.addView(button("Turn off", false) { turnOff(app) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
            listOf(label, question, answer, row).forEach(root::addView)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.BOTTOM; x = 0; y = dp(40); horizontalMargin = 0.04f }
            runCatching { wm.addView(root, params); current = root }
            main.postDelayed({ dismiss(app) }, AUTO_CLOSE_MS)
        }
    }

    fun dismiss(context: Context) {
        val v = current ?: return
        runCatching { context.applicationContext.getSystemService(WindowManager::class.java).removeView(v) }
        current = null
    }

    /** "Turn off" works immediately; the setting is saved by the app's settings store. */
    private fun turnOff(context: Context) {
        dismiss(context)
        context.sendBroadcast(Intent(context, FloatingOffReceiver::class.java))
    }
}

@AndroidEntryPoint
class FloatingOffReceiver : BroadcastReceiver() {
    @Inject lateinit var profiles: ProfileRepository

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val s = profiles.observeSettings().first()
                profiles.updateSettings(s.copy(floatingCardsEnabled = false))
            } finally {
                pending.finish()
            }
        }
    }
}
