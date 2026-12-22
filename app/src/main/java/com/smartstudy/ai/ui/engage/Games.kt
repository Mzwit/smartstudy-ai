package com.smartstudy.ai.ui.engage

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.data.engage.EngagementStore
import com.smartstudy.ai.data.engage.EngagementTracker
import com.smartstudy.ai.data.engage.Juice
import com.smartstudy.ai.domain.engage.Fact
import com.smartstudy.ai.domain.engage.Games
import com.smartstudy.ai.ui.components.CircleIconButton
import com.smartstudy.ai.ui.components.EmptyState
import com.smartstudy.ai.ui.components.Meter
import com.smartstudy.ai.ui.components.Panel
import com.smartstudy.ai.ui.components.Pill
import com.smartstudy.ai.ui.theme.StudyTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class GameInfo(val id: String, val emoji: String, val title: String, val blurb: String)

val GAMES = listOf(
    GameInfo("speed", "⚡", "Speed round", "60 seconds. Pick the right term for each meaning. Fast answers score double."),
    GameInfo("match", "🧩", "Match pairs", "Join 5 terms to their meanings. Fewer mistakes, more points."),
    GameInfo("truefalse", "✔️", "True or false", "45 seconds. Does the meaning fit the term?"),
)

@HiltViewModel
class GamesViewModel @Inject constructor(
    private val tracker: EngagementTracker,
    store: EngagementStore,
    private val juice: Juice,
) : ViewModel() {
    private val _facts = MutableStateFlow<List<Fact>?>(null)
    val facts: StateFlow<List<Fact>?> = _facts.asStateFlow()
    val bests: StateFlow<Map<String, Int>> = store.bests.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init { viewModelScope.launch { _facts.value = runCatching { Games.playable(tracker.facts()) }.getOrDefault(emptyList()) } }

    fun sound(kind: Juice.Kind) { viewModelScope.launch { juice.play(kind) } }
    fun finish(game: String, points: Int) { viewModelScope.launch { runCatching { tracker.gamePlayed(game, points) } } }
}

@Composable
fun GamesScreen(onBack: () -> Unit, onPlay: (String) -> Unit, vm: GamesViewModel = hiltViewModel()) {
    val facts by vm.facts.collectAsStateWithLifecycle()
    val bests by vm.bests.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircleIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
            Text("Quick games", style = MaterialTheme.typography.headlineSmall)
        }
        Text("Short games made from your own cards. Each game earns XP and counts towards today's quests.", color = StudyTheme.colors.soft, fontSize = 14.sp)
        val f = facts
        when {
            f == null -> Unit
            !Games.canPlay(f) -> EmptyState("Not enough cards yet", "Games need at least 4 term cards. Import your modules from StudyOS or upload notes, then come back.")
            else -> {
                Text("${f.size} terms from your notes", fontSize = 13.sp, color = StudyTheme.colors.muted)
                GAMES.forEach { g ->
                    val enabled = g.id != "match" || f.size >= Games.MATCH_PAIRS
                    Panel(onClick = if (enabled) ({ onPlay(g.id) }) else null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(g.emoji, fontSize = 32.sp)
                            Column(Modifier.weight(1f)) {
                                Text(g.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                                Text(g.blurb, fontSize = 13.sp, color = StudyTheme.colors.muted)
                            }
                            val best = bests[g.id] ?: 0
                            if (best > 0) Pill("Best $best", StudyTheme.colors.warningTint, StudyTheme.colors.warning)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GamePlayScreen(game: String, onBack: () -> Unit, vm: GamesViewModel = hiltViewModel()) {
    val facts by vm.facts.collectAsStateWithLifecycle()
    val bests by vm.bests.collectAsStateWithLifecycle()
    var round by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<Int?>(null) }
    val info = GAMES.firstOrNull { it.id == game } ?: GAMES[0]
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircleIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
            Text("${info.emoji} ${info.title}", style = MaterialTheme.typography.titleLarge)
        }
        val f = facts ?: return@Column
        val done = result
        if (done != null) {
            GameResult(done, bests[game] ?: 0, onAgain = { result = null; round++ }, onBack = onBack)
            return@Column
        }
        val finish: (Int) -> Unit = { p -> result = p; vm.finish(game, p) }
        androidx.compose.runtime.key(round) {
            when (game) {
                "match" -> MatchGame(f, round, vm, finish)
                "truefalse" -> TrueFalseGame(f, round, vm, finish)
                else -> SpeedGame(f, round, vm, finish)
            }
        }
    }
}

@Composable
private fun GameResult(points: Int, best: Int, onAgain: () -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(if (points >= best && points > 0) "🏆" else "🎉", fontSize = 64.sp)
        Text("$points points", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("+${Games.xpFor(points)} XP · best $best", color = StudyTheme.colors.soft)
        Button(onClick = onAgain, modifier = Modifier.fillMaxWidth()) { Text("Play again") }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back to games") }
    }
}

@Composable
private fun TimerBar(secondsLeft: Int, total: Int, score: Int, extra: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("⏱ ${secondsLeft}s", fontWeight = FontWeight.SemiBold, color = if (secondsLeft <= 10) StudyTheme.colors.danger else MaterialTheme.colorScheme.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                extra?.let { Pill(it, StudyTheme.colors.warningTint, StudyTheme.colors.warning) }
                Pill("$score pts", StudyTheme.colors.accentTint, StudyTheme.colors.accentSoft)
            }
        }
        Meter(secondsLeft / total.toFloat(), color = if (secondsLeft <= 10) StudyTheme.colors.danger else MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun SpeedGame(facts: List<Fact>, round: Int, vm: GamesViewModel, finish: (Int) -> Unit) {
    val qs = remember(round) { Games.speedRound(facts, 120, System.currentTimeMillis() + round) }
    var i by remember { mutableIntStateOf(0) }
    var score by remember { mutableIntStateOf(0) }
    var streak by remember { mutableIntStateOf(0) }
    var left by remember { mutableIntStateOf(Games.SPEED_SECONDS) }
    var shownAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var flash by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    LaunchedEffect(round) { while (left > 0) { delay(1000); left-- }; finish(score) }
    TimerBar(left, Games.SPEED_SECONDS, score, if (streak >= 3) "🔥 $streak" else null)
    val q = qs.getOrNull(i) ?: return
    Panel(Modifier.fillMaxWidth().heightIn(min = 140.dp)) {
        Text("Which term matches?", fontSize = 13.sp, color = StudyTheme.colors.muted)
        Text(q.prompt, fontSize = 17.sp)
    }
    q.options.forEachIndexed { k, option ->
        val state = flash?.takeIf { it.first == k }
        OptionButton(option, highlight = state?.second, enabled = flash == null) {
            val right = k == q.correct
            score += Games.speedPoints(right, System.currentTimeMillis() - shownAt)
            streak = if (right) streak + 1 else 0
            flash = k to right
            vm.sound(if (right) Juice.Kind.GOOD else Juice.Kind.BAD)
        }
    }
    LaunchedEffect(flash) { if (flash != null) { delay(350); flash = null; i++; shownAt = System.currentTimeMillis() } }
}

@Composable
private fun TrueFalseGame(facts: List<Fact>, round: Int, vm: GamesViewModel, finish: (Int) -> Unit) {
    val items = remember(round) { Games.trueFalse(facts, 120, System.currentTimeMillis() + round) }
    var i by remember { mutableIntStateOf(0) }
    var score by remember { mutableIntStateOf(0) }
    var left by remember { mutableIntStateOf(Games.BLITZ_SECONDS) }
    var flash by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(round) { while (left > 0) { delay(1000); left-- }; finish(score) }
    TimerBar(left, Games.BLITZ_SECONDS, score)
    val item = items.getOrNull(i) ?: return
    Panel(Modifier.fillMaxWidth().heightIn(min = 180.dp)) {
        Text(item.term, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Text(item.meaning, fontSize = 16.sp)
        flash?.let { ok ->
            Text(if (ok) "Right!" else if (item.isTrue) "It was true." else "False. It means: ${item.truth}",
                color = if (ok) StudyTheme.colors.success else StudyTheme.colors.danger, fontSize = 13.sp)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(true to "✔ True", false to "✘ False").forEach { (answer, label) ->
            Button(onClick = {
                if (flash != null) return@Button
                val ok = answer == item.isTrue
                if (ok) score++
                flash = ok
                vm.sound(if (ok) Juice.Kind.GOOD else Juice.Kind.BAD)
            }, modifier = Modifier.weight(1f).heightIn(min = 64.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (answer) StudyTheme.colors.successTint else StudyTheme.colors.dangerTint,
                    contentColor = if (answer) StudyTheme.colors.success else StudyTheme.colors.danger)) { Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        }
    }
    LaunchedEffect(flash) { if (flash != null) { delay(if (flash == true) 400 else 1600); flash = null; i++ } }
}

@Composable
private fun MatchGame(facts: List<Fact>, round: Int, vm: GamesViewModel, finish: (Int) -> Unit) {
    val r = remember(round) { Games.matchRound(facts, System.currentTimeMillis() + round) }
    if (r == null) { Text("Not enough terms for this game yet."); return }
    var picked by remember { mutableStateOf<Int?>(null) }
    val matched = remember(round) { mutableStateListOf<Int>() }
    var mistakes by remember { mutableIntStateOf(0) }
    var wrong by remember { mutableStateOf<Int?>(null) }
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(round) { while (matched.size < r.facts.size) { delay(1000); seconds++ } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Tap a term, then its meaning", fontSize = 13.sp, color = StudyTheme.colors.muted)
        Text("⏱ ${seconds}s · ✘ $mistakes", fontSize = 13.sp, color = StudyTheme.colors.muted)
    }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            r.facts.forEachIndexed { k, f ->
                val done = k in matched
                OutlinedButton(onClick = { if (!done) { picked = k; vm.sound(Juice.Kind.TAP) } }, enabled = !done,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),
                    border = BorderStroke(2.dp, if (picked == k) MaterialTheme.colorScheme.primary else StudyTheme.colors.border)) {
                    Text(f.term, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 3)
                }
            }
        }
        r.meaningsOrder.forEach { k ->
            val done = k in matched
            OptionButton(Games.clue(r.facts[k], 140), highlight = if (done) true else if (wrong == k) false else null, enabled = !done && picked != null) {
                val p = picked ?: return@OptionButton
                if (p == k) { matched += k; picked = null; vm.sound(Juice.Kind.GOOD)
                    if (matched.size == r.facts.size) finish(maxOf(0, 15 - mistakes * 2 + if (seconds < 40) 5 else 0))
                } else { mistakes++; wrong = k; vm.sound(Juice.Kind.BAD) }
            }
        }
    }
    LaunchedEffect(wrong) { if (wrong != null) { delay(500); wrong = null } }
}

@Composable
private fun OptionButton(text: String, highlight: Boolean?, enabled: Boolean, onClick: () -> Unit) {
    val border = when (highlight) { true -> StudyTheme.colors.success; false -> StudyTheme.colors.danger; null -> StudyTheme.colors.border }
    val bg = when (highlight) { true -> StudyTheme.colors.successTint; false -> StudyTheme.colors.dangerTint; null -> MaterialTheme.colorScheme.surfaceContainer }
    OutlinedButton(onClick = onClick, enabled = enabled || highlight != null, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(14.dp), border = BorderStroke(1.5.dp, border),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = bg, contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = bg, disabledContentColor = MaterialTheme.colorScheme.onSurface)) {
        Text(text, Modifier.fillMaxWidth(), fontSize = 15.sp, textAlign = TextAlign.Start)
    }
}
