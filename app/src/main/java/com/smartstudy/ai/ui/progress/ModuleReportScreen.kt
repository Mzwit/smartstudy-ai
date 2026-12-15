package com.smartstudy.ai.ui.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.dao.DayStatRow
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.domain.model.ModuleSummary
import com.smartstudy.ai.domain.model.WeakTopic
import com.smartstudy.ai.domain.progress.ProgressRules
import com.smartstudy.ai.domain.repository.ProgressRepository
import com.smartstudy.ai.domain.repository.StudyRepository
import com.smartstudy.ai.ui.components.Panel
import com.smartstudy.ai.ui.components.SectionHeader
import com.smartstudy.ai.ui.components.StatTile
import com.smartstudy.ai.ui.theme.StudyTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

data class ModuleReport(val module: ModuleSummary?, val days: List<DayStatRow>, val weak: List<WeakTopic>)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ModuleReportViewModel @Inject constructor(
    handle: SavedStateHandle, study: StudyRepository, progress: ProgressRepository, db: SmartStudyDatabase, settings: AppSettings, clock: Clock,
) : ViewModel() {
    private val id: String = handle["id"] ?: ""
    private val today = LocalDate.now(clock).toEpochDay()
    private val days = settings.currentUserId.flatMapLatest { u ->
        if (u == null) flowOf(emptyList()) else db.insightDao().observeDayStats(u, today - 29, id)
    }
    val report = combine(study.observeModules(), days, progress.observeSummary()) { modules, d, summary ->
        val m = modules.firstOrNull { it.id == id }
        ModuleReport(m, (29 downTo 0).map { b -> d.firstOrNull { it.day == today - b } ?: DayStatRow(today - b, 0, 0, 0, 0) },
            summary.weakTopics.filter { m != null && it.moduleCode == m.code })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun ModuleReportScreen(moduleId: String, onBack: () -> Unit, vm: ModuleReportViewModel = hiltViewModel()) {
    val r by vm.report.collectAsStateWithLifecycle()
    val report = r ?: return
    val c = StudyTheme.colors
    val attempted = report.days.sumOf { it.attempted }
    val correct = report.days.sumOf { it.correct }
    val accuracy = ProgressRules.percent(correct, attempted)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text(report.module?.let { "${it.code} report" } ?: "Module report", style = MaterialTheme.typography.headlineSmall)
        }
        Text("Last 30 days", fontSize = 13.sp, color = c.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Questions", attempted.toString(), Modifier.weight(1f))
            StatTile("Accuracy", "$accuracy%", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Cards revised", report.days.sumOf { it.cards }.toString(), Modifier.weight(1f))
            StatTile("Mastered", "${report.module?.masteredPercent ?: 0}%", Modifier.weight(1f))
        }
        SectionHeader("Daily activity")
        ActivityChart(report.days)
        SectionHeader("Topics to work on")
        if (report.weak.isEmpty()) Text("No weak topics found in the last week.", color = c.muted, fontSize = 14.sp)
        report.weak.forEach { w ->
            Panel(corner = 12.dp, padding = 12.dp) {
                Row(Modifier.fillMaxWidth()) {
                    Text(w.name, Modifier.weight(1f))
                    Text("${w.accuracyPercent}%", color = c.warning)
                }
            }
        }
        Panel {
            Text("Recommendation", style = MaterialTheme.typography.titleMedium)
            Text(
                when {
                    attempted == 0 -> "No questions answered for this module yet. Upload a past paper so it appears in your daily challenge."
                    report.weak.isNotEmpty() -> "Your understanding is building, but ${report.weak.joinToString(" and ") { it.name }} still need work. They will come back more often in revision."
                    accuracy >= 80 -> "Strong results. Keep a few questions a day to stay sharp."
                    else -> "Keep answering daily questions; missed ones return for revision automatically."
                }, fontSize = 14.sp, color = c.soft,
            )
        }
    }
}
