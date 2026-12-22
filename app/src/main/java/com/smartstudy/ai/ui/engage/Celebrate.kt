package com.smartstudy.ai.ui.engage

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.data.engage.Celebration
import com.smartstudy.ai.data.engage.Celebrations
import com.smartstudy.ai.data.engage.Juice
import com.smartstudy.ai.ui.components.Pill
import com.smartstudy.ai.ui.theme.StudyTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

@HiltViewModel
class CelebrationViewModel @Inject constructor(private val juice: Juice) : ViewModel() {
    fun play(kind: Juice.Kind) { viewModelScope.launch { juice.play(kind) } }
}

private data class XpBubble(val id: Long, val text: String)
private data class Banner(val emoji: String, val title: String, val body: String)

private val Gold = Color(0xFFFBBF24)
private val Violet = Color(0xFFA78BFA)
private val Blue = Color(0xFF60A5FA)
private val Green = Color(0xFF34D399)
private val Pink = Color(0xFFF472B6)

/** Sits over the whole app and turns celebration events into pop-ups, banners, confetti, sound and vibration. */
@Composable
fun CelebrationHost(vm: CelebrationViewModel = hiltViewModel()) {
    val bubbles = remember { mutableStateListOf<XpBubble>() }
    val banners = remember { mutableStateListOf<Banner>() }
    var confetti by remember { mutableIntStateOf(0) }
    var levelUp by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        var n = 0L
        Celebrations.events.collect { c ->
            when (c) {
                is Celebration.Xp -> { bubbles += XpBubble(n++, "+${c.amount} XP"); vm.play(Juice.Kind.GOOD) }
                is Celebration.Combo -> { banners += Banner("🔥", "${c.inARow} in a row!", "Combo bonus +${c.bonusXp} XP"); vm.play(Juice.Kind.BIG) }
                is Celebration.QuestDone -> { banners += Banner(c.emoji, "Quest complete", "${c.title} · +${c.xp} XP"); vm.play(Juice.Kind.BIG) }
                is Celebration.AllQuestsDone -> { banners += Banner("🏆", "All quests done!", "Bonus +${c.bonusXp} XP"); confetti++; vm.play(Juice.Kind.BIG) }
                is Celebration.LevelUp -> { levelUp = c.level; confetti++; vm.play(Juice.Kind.BIG) }
                is Celebration.Badge -> { banners += Banner("🏅", "Badge unlocked", c.title); confetti++; vm.play(Juice.Kind.BIG) }
                Celebration.ChallengeDone -> { banners += Banner("🎯", "Daily challenge complete!", "+50 XP · see you tomorrow"); confetti++; vm.play(Juice.Kind.BIG) }
                is Celebration.LessonDone -> { banners += Banner("🎧", "Chapter taught", "${c.chapter} · +30 XP"); confetti++; vm.play(Juice.Kind.BIG) }
                is Celebration.FreezeEarned -> banners += Banner("❄️", "Streak freeze earned", "You hold ${c.held}. It saves your streak if you miss a day.")
                is Celebration.FreezeUsed -> banners += Banner("❄️", "Streak saved", "A streak freeze covered yesterday. ${c.left} left.")
                is Celebration.GameOver -> if (c.best) { banners += Banner("⭐", "New best!", "${c.points} points"); confetti++; vm.play(Juice.Kind.BIG) }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        // Floating XP, stacked from the top.
        Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            bubbles.takeLast(3).forEach { b -> androidx.compose.runtime.key(b.id) { FloatingXp(b.text) { bubbles.remove(b) } } }
        }
        val banner = banners.firstOrNull()
        AnimatedVisibility(banner != null, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp),
            enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
            banner?.let { BannerCard(it) }
        }
        LaunchedEffect(banner) { if (banner != null) { delay(2600); banners.remove(banner) } }
        if (confetti > 0) Confetti(confetti)
        levelUp?.let { level ->
            AlertDialog(
                onDismissRequest = { levelUp = null },
                confirmButton = { TextButton(onClick = { levelUp = null }) { Text("Keep going") } },
                title = { Text("Level up! 🎉") },
                text = { Text("You are now a $level. Every card and question you finish moves you further.") },
            )
        }
    }
}

@Composable
private fun FloatingXp(text: String, onDone: () -> Unit) {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(Unit) { anim.animateTo(1f, tween(1300, easing = LinearEasing)); onDone() }
    Text(text, color = Gold, fontWeight = FontWeight.Bold, fontSize = 18.sp,
        modifier = Modifier.offset(y = (-50 * anim.value).dp).alpha(1f - anim.value * anim.value)
            .background(Color(0xCC0B1220), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 4.dp))
}

@Composable
private fun BannerCard(b: Banner) {
    Row(Modifier.fillMaxWidth().background(Color(0xF21A2438), RoundedCornerShape(18.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(b.emoji, fontSize = 28.sp)
        Column {
            Text(b.title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
            Text(b.body, fontSize = 13.sp, color = Color(0xFFC7D2E8))
        }
    }
}

private class Piece(val x: Float, val vx: Float, val vy: Float, val spin: Float, val color: Color, val w: Float)

/** A short burst of confetti from the top of the screen; [trigger] restarts it. */
@Composable
private fun Confetti(trigger: Int) {
    val t = remember(trigger) { Animatable(0f) }
    val pieces = remember(trigger) {
        val r = Random(trigger)
        List(90) { Piece(r.nextFloat(), (r.nextFloat() - 0.5f) * 0.5f, 0.15f + r.nextFloat() * 0.5f, r.nextFloat() * 720f,
            listOf(Gold, Violet, Blue, Green, Pink)[r.nextInt(5)], 6f + r.nextFloat() * 8f) }
    }
    LaunchedEffect(trigger) { t.snapTo(0f); t.animateTo(1f, tween(2600, easing = LinearEasing)) }
    if (t.value >= 1f) return
    Canvas(Modifier.fillMaxSize()) {
        val time = t.value * 2.6f
        pieces.forEach { p ->
            val x = (p.x + p.vx * time + 0.03f * sin(time * 6 + p.spin)) * size.width
            val y = (-0.05f + p.vy * time + 0.35f * time * time) * size.height
            if (y > size.height) return@forEach
            rotate(p.spin + time * 360f, Offset(x, y)) {
                drawRect(p.color.copy(alpha = (1f - t.value * 0.6f)), Offset(x, y), Size(p.w, kotlin.math.abs(p.w * 0.45f * cos(time * 8 + p.spin)) + 2f))
            }
        }
    }
}

/** "🔥 4 in a row", shown during a challenge once two answers in a row are right. */
@Composable
fun ComboChip(combo: Int) {
    AnimatedVisibility(combo >= 2, enter = scaleIn() + fadeIn(), exit = fadeOut()) {
        Pill("🔥 $combo in a row", StudyTheme.colors.warningTint, StudyTheme.colors.warning)
    }
}

/** Today's three quests with progress bars; finished quests are ticked and their XP is paid automatically. */
@Composable
fun QuestsCard(quests: List<com.smartstudy.ai.domain.engage.Quest>, allDone: Boolean) {
    if (quests.isEmpty()) return
    com.smartstudy.ai.ui.components.Panel {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Today's quests", fontWeight = FontWeight.SemiBold)
            Pill(if (allDone) "🏆 All done" else "${quests.count { it.done }}/${quests.size} · +${com.smartstudy.ai.domain.engage.Quests.XP_PER_QUEST} XP each",
                if (allDone) StudyTheme.colors.successTint else StudyTheme.colors.accentTint, if (allDone) StudyTheme.colors.success else StudyTheme.colors.accentSoft)
        }
        quests.forEach { q ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (q.done) "✅" else q.kind.emoji, fontSize = 18.sp)
                Column(Modifier.weight(1f)) {
                    Text(q.kind.title, fontSize = 14.sp, color = if (q.done) StudyTheme.colors.muted else androidx.compose.material3.MaterialTheme.colorScheme.onSurface)
                    com.smartstudy.ai.ui.components.Meter(q.fraction, color = if (q.done) StudyTheme.colors.success else Gold, height = 5.dp)
                }
                Text("${minOf(q.progress, q.kind.target)}/${q.kind.target}", fontSize = 12.sp, color = StudyTheme.colors.muted)
            }
        }
    }
}
