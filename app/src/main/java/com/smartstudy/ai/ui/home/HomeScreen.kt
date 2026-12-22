package com.smartstudy.ai.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartstudy.ai.domain.model.QuestionType
import com.smartstudy.ai.ui.components.ModuleBadge
import com.smartstudy.ai.ui.components.Panel
import com.smartstudy.ai.ui.components.ProgressRing
import com.smartstudy.ai.ui.components.SectionHeader
import com.smartstudy.ai.ui.theme.Palette
import com.smartstudy.ai.ui.theme.StudyTheme
import java.time.format.DateTimeFormatter

private val DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM")
private val TIME = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun HomeScreen(
    onOpenChallenge: () -> Unit,
    onStartRevision: () -> Unit,
    onOpenModules: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenGames: () -> Unit = {},
    onOpenLessons: () -> Unit = {},
    vm: HomeViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val x by vm.extras.collectAsStateWithLifecycle()
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { vm.refreshExtras(); onPauseOrDispose { } }
    if (s.loading) return
    val c = StudyTheme.colors

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(s.today.format(DATE), style = MaterialTheme.typography.bodySmall, color = c.muted)
                Text("${s.greeting}, ${s.name}", style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp))
            }
            com.smartstudy.ai.ui.components.CircleIconButton(androidx.compose.material.icons.Icons.Outlined.BookmarkBorder, "Bookmarked cards", onOpenBookmarks)
            androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
            com.smartstudy.ai.ui.components.CircleIconButton(androidx.compose.material.icons.Icons.Outlined.Settings, "Settings", onOpenSettings)
        }

        s.progress?.let { p ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.clip(CircleShape).background(c.warningTint).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.LocalFireDepartment, null, tint = Color(0xFFFBBF24), modifier = Modifier.size(14.dp))
                    Text(if (p.streakDays == 1) "1-day streak" else "${p.streakDays}-day streak",
                        color = Color(0xFFFBBF24), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                if (x.freezes > 0) Text("❄️ ${x.freezes}", fontSize = 13.sp, color = Color(0xFF93C5FD),
                    modifier = Modifier.clip(CircleShape).background(Color(0xFF1E3A6E)).padding(horizontal = 10.dp, vertical = 6.dp))
                Text(
                    "Level ${p.level.ordinal + 1} · ${p.level.title}", fontSize = 13.sp, color = c.soft,
                    modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.dp, c.border, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        ChallengeHero(s, onOpenChallenge)
        com.smartstudy.ai.ui.engage.QuestsCard(x.quests, x.questsAllDone)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Panel(Modifier.weight(1f), corner = 16.dp, padding = 14.dp, onClick = onOpenLessons) {
                Text("🎧", fontSize = 24.sp)
                Text("Voice lessons", fontWeight = FontWeight.SemiBold)
                Text(if (x.lessonsPlanned == 0) "Add notes to start" else if (x.lessonsDone >= x.lessonsPlanned) "Done today ✓"
                    else "${x.lessonsDone}/${x.lessonsPlanned} chapters today", fontSize = 12.sp, color = c.muted)
            }
            Panel(Modifier.weight(1f), corner = 16.dp, padding = 14.dp, onClick = onOpenGames) {
                Text("🎮", fontSize = 24.sp)
                Text("Quick games", fontWeight = FontWeight.SemiBold)
                Text(if (x.gameTerms >= 4) "Speed round, match, true/false" else "Need 4+ term cards", fontSize = 12.sp, color = c.muted)
            }
        }
        if (s.catchUp > 0) {
            Panel(corner = 14.dp, padding = 12.dp, onClick = onOpenChallenge) {
                Text("${s.catchUp} questions from earlier days are waiting. Catch up when you have time.", fontSize = 13.sp, color = c.soft)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Panel(Modifier.weight(1f), corner = 16.dp, padding = 14.dp, onClick = if (s.dueCards > 0) onStartRevision else null) {
                Text("Quick revision", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = c.muted)
                Text(if (s.dueCards == 1) "1 card due" else "${s.dueCards} cards due", style = MaterialTheme.typography.headlineSmall)
                Text(if (s.dueCards > 0) "Start · ${(s.dueCards * 25 / 60).coerceAtLeast(1)} min" else "All caught up",
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (s.dueCards > 0) MaterialTheme.colorScheme.secondary else c.muted)
            }
            Panel(Modifier.weight(1f), corner = 16.dp, padding = 14.dp) {
                Text("Next learning card", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = c.muted)
                Text(s.nextCardTime?.let { "~" + it.format(TIME) } ?: "–", style = MaterialTheme.typography.headlineSmall)
                Text("Arrives as a notification, around this time", fontSize = 12.sp, color = c.muted)
            }
        }

        if (s.recentModules.isNotEmpty()) {
            SectionHeader("Recently studied", "All modules", onOpenModules)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                s.recentModules.forEach { m ->
                    Panel(Modifier.weight(1f), corner = 14.dp, padding = 10.dp, onClick = onOpenModules) {
                        ModuleBadge(m.code, m.colorIndex, 32.dp)
                        Text(m.name, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2)
                    }
                }
            }
        }

        val weak = s.progress?.weakTopics.orEmpty()
        if (weak.isNotEmpty()) {
            SectionHeader("Needs attention", "from your last 7 days")
            weak.forEach { w ->
                Panel(corner = 12.dp, padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Palette.Amber))
                        Text(w.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text("${w.moduleCode} · ${w.accuracyPercent}%", fontSize = 12.sp, color = c.muted)
                    }
                }
            }
        }

        s.progress?.let { p ->
            val done = p.week.sumOf { it.itemsDone }
            SectionHeader("This week", "$done items · ${p.accuracyPercent}% correct")
            WeekBars(p.week.map { it.itemsDone })
        }
    }
}

@Composable
private fun ChallengeHero(s: HomeState, onOpen: () -> Unit) {
    val ch = s.challenge
    val total = ch?.target ?: 10
    val answered = ch?.answered ?: 0
    val remaining = ch?.questions?.filter { it.status != com.smartstudy.ai.domain.model.ChallengeItemStatus.ANSWERED }.orEmpty()
    val coding = remaining.count { it.type == QuestionType.PROGRAMMING || it.type == QuestionType.CODE_DEBUGGING || it.type == QuestionType.CODE_COMPLETION }
    val line = when {
        ch == null || ch.questions.isEmpty() -> "Add a module with questions to start your daily challenge"
        remaining.isEmpty() -> "Done for today. Well played."
        coding > 0 -> "${remaining.size} questions left, $coding of them coding"
        else -> "${remaining.size} questions left"
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(Palette.HeroStart, Color(0xFF1E2A5A), Palette.HeroEnd)))
            .border(1.dp, Color(0xFF2F4A8A), RoundedCornerShape(20.dp)).padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        ProgressRing(answered.toFloat() / total, "$answered/$total", "$answered of $total questions done")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("DAILY CHALLENGE", style = MaterialTheme.typography.labelMedium, color = Color(0xFFBFD3FF))
            Text(line, style = MaterialTheme.typography.bodyMedium, color = Color.White)
            if (ch != null && ch.questions.isNotEmpty() && remaining.isNotEmpty()) {
                Button(onClick = onOpen, shape = RoundedCornerShape(12.dp)) { Text(if (answered == 0) "Start" else "Continue") }
            }
        }
    }
}

@Composable
private fun WeekBars(values: List<Int>) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val labels = listOf("M", "T", "W", "T", "F", "S", "S")
    val today = java.time.LocalDate.now()
    Row(Modifier.fillMaxWidth().height(72.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { i, v ->
            val day = today.minusDays((values.size - 1 - i).toLong())
            val isToday = i == values.lastIndex
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(0.75f * v / max + 0.04f).clip(RoundedCornerShape(6.dp))
                    .background(if (isToday) Palette.Blue else Color(0xFF2B4C8C)))
                Text(if (isToday) "Today" else labels[day.dayOfWeek.value - 1], fontSize = 11.sp,
                    color = if (isToday) MaterialTheme.colorScheme.onSurface else StudyTheme.colors.muted,
                    fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
