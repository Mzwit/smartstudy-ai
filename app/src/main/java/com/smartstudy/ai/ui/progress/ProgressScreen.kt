package com.smartstudy.ai.ui.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.data.features.AccountService
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.dao.DayStatRow
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.data.remote.LeaderEntry
import com.smartstudy.ai.data.repository.AchievementRecorder
import com.smartstudy.ai.domain.model.ProgressSummary
import com.smartstudy.ai.domain.progress.Achievement
import com.smartstudy.ai.domain.repository.ProgressRepository
import com.smartstudy.ai.ui.components.Meter
import com.smartstudy.ai.ui.components.Panel
import com.smartstudy.ai.ui.components.ProgressRing
import com.smartstudy.ai.ui.components.SectionHeader
import com.smartstudy.ai.ui.components.StatTile
import com.smartstudy.ai.ui.theme.Palette
import com.smartstudy.ai.ui.theme.StudyTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ProgressViewModel @Inject constructor(
    repo: ProgressRepository,
    db: SmartStudyDatabase,
    settings: AppSettings,
    private val account: AccountService,
    private val achievements: AchievementRecorder,
    clock: Clock,
) : ViewModel() {
    val days = MutableStateFlow(7)
    val board = MutableStateFlow<Result<List<LeaderEntry>>?>(null)
    val signedIn get() = account.isSignedIn

    val summary: StateFlow<ProgressSummary?> = repo.observeSummary().map<ProgressSummary, ProgressSummary?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val chart: StateFlow<List<DayStatRow>> = combine(settings.currentUserId, days) { u, d -> u to d }.flatMapLatest { (userId, d) ->
        if (userId == null) flowOf(emptyList())
        else {
            val today = LocalDate.now(clock).toEpochDay()
            db.insightDao().observeDayStats(userId, today - d + 1, null).map { rows ->
                (d - 1 downTo 0).map { back -> rows.firstOrNull { it.day == today - back } ?: DayStatRow(today - back, 0, 0, 0, 0) }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun loadBoard() = viewModelScope.launch { board.value = account.leaderboard() }
    fun examReady() = viewModelScope.launch { achievements.recordExamReady() }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ProgressScreen(onOpenReport: (String) -> Unit, onSignIn: () -> Unit, vm: ProgressViewModel = hiltViewModel()) {
    val p by vm.summary.collectAsStateWithLifecycle()
    val chart by vm.chart.collectAsStateWithLifecycle()
    val days by vm.days.collectAsStateWithLifecycle()
    val board by vm.board.collectAsStateWithLifecycle()
    val s = p ?: return
    val c = StudyTheme.colors
    LaunchedEffect(s.readinessPercent) { if (s.readinessPercent >= 80 && Achievement.EXAMINATION_READY !in s.unlocked) vm.examReady() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Progress", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            SingleChoiceSegmentedButtonRow {
                listOf(7 to "Week", 30 to "Month").forEachIndexed { i, (n, label) ->
                    SegmentedButton(selected = days == n, onClick = { vm.days.value = n }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
                }
            }
        }

        Panel(corner = 20.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ProgressRing(s.readinessPercent / 100f, "${s.readinessPercent}%", "Exam readiness ${s.readinessPercent} percent",
                    size = 76.dp, stroke = 8.dp, color = Palette.Green, track = MaterialTheme.colorScheme.outlineVariant)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("EXAM READINESS", style = MaterialTheme.typography.labelMedium, color = c.muted)
                    Text(recommendation(s), fontSize = 14.sp, lineHeight = 20.sp, color = c.soft)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Questions attempted", s.questionsAttempted.toString(), Modifier.weight(1f))
            StatTile("Accuracy", "${s.accuracyPercent}%", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Study time", duration(s.secondsStudied), Modifier.weight(1f))
            StatTile("Streak", if (s.streakDays == 1) "1 day" else "${s.streakDays} days", Modifier.weight(1f))
        }

        SectionHeader(if (days == 7) "Last 7 days" else "Last 30 days", "${chart.sumOf { it.attempted + it.cards }} items")
        ActivityChart(chart)

        SectionHeader("Level ${s.level.ordinal + 1} · ${s.level.title}", "${s.totalXp} XP · ${s.itemsMastered} of ${s.itemsTracked} mastered")

        if (s.modules.isNotEmpty()) {
            SectionHeader("By module", "tap for a report")
            s.modules.forEach { m ->
                Column(Modifier.clickable(enabled = m.moduleId.isNotEmpty()) { onOpenReport(m.moduleId) }.padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text(m.name, Modifier.weight(1f), fontSize = 13.sp)
                        Text("${m.accuracyPercent}%", fontSize = 13.sp, color = if (m.accuracyPercent < 60) c.warning else c.soft)
                    }
                    Meter(m.accuracyPercent / 100f, color = if (m.accuracyPercent < 60) Palette.Amber else Palette.Blue, height = 8.dp)
                }
            }
        }

        SectionHeader("Achievements", "${s.unlocked.size} of ${Achievement.entries.size}")
        Achievement.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { a -> Badge(a, a in s.unlocked, Modifier.weight(1f)) }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }

        SectionHeader("Friends leaderboard", "optional")
        when {
            !vm.signedIn -> OutlinedButton(onClick = onSignIn) { Text("Sign in to compare with friends") }
            board == null -> OutlinedButton(onClick = { vm.loadBoard() }) { Text("Show this week's leaderboard") }
            board!!.isFailure -> Text(board!!.exceptionOrNull()?.message ?: "Could not load", fontSize = 13.sp, color = c.muted)
            else -> board!!.getOrThrow().forEachIndexed { i, e ->
                Row(Modifier.fillMaxWidth()) {
                    Text("${i + 1}. ${e.displayName}${if (e.isYou) " (you)" else ""}", Modifier.weight(1f), fontSize = 14.sp)
                    Text("${e.xp} XP", fontSize = 14.sp, color = c.soft)
                }
            }
        }
    }
}

/** Bars of items done per day; the brighter part of each bar is correct answers. */
@Composable
fun ActivityChart(rows: List<DayStatRow>) {
    val max = (rows.maxOfOrNull { it.attempted + it.cards } ?: 0).coerceAtLeast(1)
    val blue = Palette.Blue
    val dim = androidx.compose.ui.graphics.Color(0xFF2B4C8C)
    val total = rows.sumOf { it.attempted + it.cards }
    Canvas(Modifier.fillMaxWidth().height(110.dp).semantics { contentDescription = "Activity chart: $total items over ${rows.size} days" }) {
        if (rows.isEmpty()) return@Canvas
        val gap = if (rows.size > 10) 3.dp.toPx() else 8.dp.toPx()
        val w = (size.width - gap * (rows.size - 1)) / rows.size
        rows.forEachIndexed { i, r ->
            val x = i * (w + gap)
            val h = size.height * (r.attempted + r.cards) / max
            val hc = size.height * (r.correct + r.cards) / max
            drawRoundRect(dim, Offset(x, size.height - h), Size(w, h.coerceAtLeast(2f)), CornerRadius(4.dp.toPx()))
            drawRoundRect(blue, Offset(x, size.height - hc), Size(w, hc.coerceAtLeast(0f)), CornerRadius(4.dp.toPx()))
        }
    }
}

@Composable
private fun Badge(a: Achievement, unlocked: Boolean, modifier: Modifier) {
    val c = StudyTheme.colors
    val (icon, tint, ink) = when (a) {
        Achievement.SEVEN_DAY_STREAK -> Triple(Icons.Outlined.LocalFireDepartment, c.warningTint, c.warning)
        Achievement.CODING_WARRIOR -> Triple(Icons.Outlined.Code, c.accentTint, c.accentSoft)
        Achievement.DEFINITION_MASTER -> Triple(Icons.AutoMirrored.Outlined.MenuBook, c.successTint, c.success)
        Achievement.FIRST_10_QUESTIONS -> Triple(Icons.Outlined.TaskAlt, c.accentTint, c.accentSoft)
        Achievement.HUNDRED_QUESTIONS -> Triple(Icons.Outlined.Star, c.warningTint, c.warning)
        Achievement.EXAMINATION_READY -> Triple(Icons.Outlined.School, c.successTint, c.success)
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(16.dp))
                .background(if (unlocked) tint else MaterialTheme.colorScheme.surfaceContainer)
                .border(1.dp, if (unlocked) tint else c.border, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) { Icon(if (unlocked) icon else Icons.Outlined.Lock, contentDescription = null, tint = if (unlocked) ink else c.muted) }
        Text(a.title, fontSize = 11.sp, lineHeight = 14.sp, textAlign = TextAlign.Center, color = if (unlocked) c.soft else c.muted)
    }
}

internal fun recommendation(s: ProgressSummary): String = when {
    s.questionsAttempted == 0 -> "Answer your first daily challenge to see how ready you are."
    s.weakTopics.isNotEmpty() -> "You're struggling with ${s.weakTopics.joinToString(" and ") { it.name }}. These will get extra revision sessions."
    s.readinessPercent >= 80 -> "You're in good shape. Keep the streak going."
    else -> "Keep going: daily questions and revision raise this score."
}

internal fun duration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    return if (h > 0) "$h h $m m" else "$m min"
}
