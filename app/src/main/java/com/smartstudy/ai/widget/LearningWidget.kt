package com.smartstudy.ai.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import com.smartstudy.ai.R
import com.smartstudy.ai.domain.repository.StudyRepository
import com.smartstudy.ai.notifications.Notifier
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun study(): StudyRepository
}

/** Home-screen widget: the next due card's question and how many are waiting. Tap to revise. */
class LearningWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = WidgetUpdater.update(context)
}

object WidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun update(context: Context) {
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app)
        val ids = manager.getAppWidgetIds(ComponentName(app, LearningWidgetProvider::class.java))
        if (ids.isEmpty()) return
        scope.launch {
            val study = EntryPointAccessors.fromApplication(app, WidgetEntryPoint::class.java).study()
            val due = runCatching { study.observeDueCardCount().first() }.getOrDefault(0)
            val card = runCatching { study.dueCards(1).firstOrNull() }.getOrNull()
            val views = RemoteViews(app.packageName, R.layout.widget_learning).apply {
                setTextViewText(R.id.widget_count, if (due == 1) "1 card due" else "$due cards due")
                setTextViewText(R.id.widget_question, card?.question ?: "All caught up. Nice work.")
                setTextViewText(R.id.widget_module, card?.moduleName.orEmpty())
                setViewVisibility(R.id.widget_module, if (card == null) View.GONE else View.VISIBLE)
                setOnClickPendingIntent(R.id.widget_root, Notifier.openApp(app, Notifier.OPEN_REVISION, 4242))
            }
            manager.updateAppWidget(ids, views)
        }
    }
}
