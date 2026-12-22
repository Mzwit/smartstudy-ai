package com.smartstudy.ai.ui.engage

import android.Manifest
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.data.engage.EngagePrefs
import com.smartstudy.ai.data.engage.EngagementStore
import com.smartstudy.ai.data.engage.EngagementTracker
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.dao.LessonDocRow
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.data.remote.ApiClient
import com.smartstudy.ai.data.remote.ApiException
import com.smartstudy.ai.data.remote.ApiPassage
import com.smartstudy.ai.data.remote.ApiTurn
import com.smartstudy.ai.data.remote.TutorBody
import com.smartstudy.ai.domain.engage.Lessons
import com.smartstudy.ai.domain.retrieval.PassageRetriever
import com.smartstudy.ai.ui.components.CircleIconButton
import com.smartstudy.ai.ui.components.EmptyState
import com.smartstudy.ai.ui.components.Meter
import com.smartstudy.ai.ui.components.ModuleBadge
import com.smartstudy.ai.ui.components.Panel
import com.smartstudy.ai.ui.components.Pill
import com.smartstudy.ai.ui.theme.StudyTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PlannedChapter(val doc: LessonDocRow, val done: Boolean, val resumePart: Int?)
data class LessonPlanState(val loading: Boolean = true, val chapters: List<PlannedChapter> = emptyList(), val remaining: Int = 0)

enum class LessonPhase { PREPARING, TEACHING, LISTENING, THINKING, ANSWERING, PAUSED, DONE, ERROR }

data class LessonState(
    val title: String = "", val code: String = "", val part: Int = 0, val parts: Int = 0,
    val phase: LessonPhase = LessonPhase.PREPARING, val captions: List<String> = emptyList(), val piece: Int = -1,
    val heard: String = "", val ai: Boolean = false, val message: String? = null,
    /** Slides for the part being taught; the screen shows them instead of the full text. */
    val slides: List<com.smartstudy.ai.domain.slides.Slide> = emptyList(),
)

@HiltViewModel
class LessonsViewModel @Inject constructor(
    private val tracker: EngagementTracker,
    private val store: EngagementStore,
    private val db: SmartStudyDatabase,
    private val api: ApiClient,
    private val settings: AppSettings,
    private val voice: VoiceEngine,
) : ViewModel() {
    private val _plan = MutableStateFlow(LessonPlanState())
    val plan: StateFlow<LessonPlanState> = _plan.asStateFlow()
    val prefs: StateFlow<EngagePrefs> = store.prefs.stateIn(viewModelScope, SharingStarted.Eagerly, EngagePrefs())
    private val _lesson = MutableStateFlow(LessonState())
    val lesson: StateFlow<LessonState> = _lesson.asStateFlow()
    val canListen get() = voice.canListen

    private var docId: String? = null
    private var pages: List<com.smartstudy.ai.data.local.entity.DocumentPageEntity> = emptyList()
    private var parts: List<List<Int>> = emptyList()
    private var allSlides: List<com.smartstudy.ai.domain.slides.Slide> = emptyList()
    private val history = mutableListOf<ApiTurn>()
    private val cache = HashMap<Int, Pair<String, Boolean>>()
    private var loop: Job? = null
    private var micAllowed = false

    init { refreshPlan(); voice.onPiece = { i -> _lesson.update { it.copy(piece = i) } } }

    fun refreshPlan() = viewModelScope.launch {
        val ids = tracker.todaysPlan()
        val taught = store.taughtIds.first(); val pos = store.lessonPosition.first()
        val all = tracker.chapters().associate { it.first.id to it.second }
        _plan.value = LessonPlanState(false, ids.mapNotNull { id -> all[id]?.let { PlannedChapter(it, id in taught, pos?.takeIf { p -> p.documentId == id }?.part) } },
            remaining = all.keys.count { it !in taught })
    }

    fun addChapter() = viewModelScope.launch { if (tracker.addChapterToday()) refreshPlan() }
    fun setPrefs(t: (EngagePrefs) -> EngagePrefs) = viewModelScope.launch { store.setPrefs(t) }
    fun setMicAllowed(v: Boolean) { micAllowed = v }

    // ---------- The lesson ----------
    fun open(id: String) {
        if (docId == id && loop?.isActive == true) return
        docId = id; history.clear(); cache.clear()
        viewModelScope.launch {
            val row = tracker.chapters().firstOrNull { it.first.id == id }?.second ?: run { _lesson.update { it.copy(phase = LessonPhase.ERROR, message = "Chapter not found") }; return@launch }
            pages = db.documentDao().pages(id)
            parts = Lessons.parts(pages.map { it.text })
            allSlides = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.smartstudy.ai.domain.slides.SlideBuilder.build(pages.map { it.pageNumber to it.text }, row.name.substringAfter(' ').substringBeforeLast('.'))
            }
            val start = store.lessonPosition.first()?.takeIf { it.documentId == id }?.part?.coerceIn(0, maxOf(0, parts.size - 1)) ?: 0
            _lesson.value = LessonState(title = row.name.substringAfter(' ').ifBlank { row.name }, code = row.moduleCode, part = start, parts = parts.size)
            if (parts.isEmpty()) { _lesson.update { it.copy(phase = LessonPhase.ERROR, message = "This chapter has no text to teach.") }; return@launch }
            startLoop()
        }
    }

    private fun startLoop() { loop?.cancel(); loop = viewModelScope.launch { teach() } }

    private suspend fun teach() {
        while (_lesson.value.part < parts.size) {
            val i = _lesson.value.part
            store.setPosition(docId!!, i)
            val partSlides = com.smartstudy.ai.domain.slides.SlideBuilder.forPages(allSlides, parts[i].mapNotNull { pages.getOrNull(it)?.pageNumber })
            _lesson.update { it.copy(phase = LessonPhase.PREPARING, piece = -1, heard = "", slides = partSlides) }
            val (text, ai) = cache.getOrPut(i) { explain(i) }
            if (i + 1 < parts.size && i + 1 !in cache) viewModelScope.launch { cache.getOrPut(i + 1) { explain(i + 1) } }
            _lesson.update { it.copy(phase = LessonPhase.TEACHING, captions = Lessons.speechPieces(text), ai = ai) }
            val finished = voice.speak(text, prefs.value.voiceRate)
            if (!finished) {
                if (_lesson.value.phase == LessonPhase.TEACHING && voiceMissing()) return
                return // stopped by the student (question, pause, skip)
            }
            history += ApiTurn("tutor", text.take(4000))
            when (if (prefs.value.handsFree && micAllowed && voice.canListen) conversation() else Lessons.Reply.CONTINUE) {
                Lessons.Reply.STOP -> { _lesson.update { it.copy(phase = LessonPhase.PAUSED) }; return }
                Lessons.Reply.REPEAT -> { cache.remove(i); history.removeLastOrNull(); continue }
                else -> _lesson.update { it.copy(part = i + 1) }
            }
        }
        finish()
    }

    private suspend fun voiceMissing(): Boolean {
        if (voice.speak("", 1f)) return false
        _lesson.update { it.copy(phase = LessonPhase.ERROR, message = "No text-to-speech voice is available. Install Google Speech Services from the Play Store.") }
        return true
    }

    /** After a part: listen for continue, a question, an answer to the check question, repeat or stop. */
    private suspend fun conversation(): Lessons.Reply {
        repeat(4) {
            _lesson.update { it.copy(phase = LessonPhase.LISTENING, heard = "") }
            val said = voice.listen { p -> _lesson.update { it.copy(heard = p) } } ?: return Lessons.Reply.CONTINUE
            _lesson.update { it.copy(heard = said) }
            val reply = Lessons.understand(said)
            if (reply != Lessons.Reply.QUESTION) return reply
            answer(said)
        }
        return Lessons.Reply.CONTINUE
    }

    private suspend fun answer(question: String) {
        _lesson.update { it.copy(phase = LessonPhase.THINKING, heard = question) }
        history += ApiTurn("student", question.take(2000))
        val reply = respond(question)
        history += ApiTurn("tutor", reply.take(4000))
        _lesson.update { it.copy(phase = LessonPhase.ANSWERING, captions = Lessons.speechPieces(reply), piece = -1) }
        voice.speak(reply, prefs.value.voiceRate)
    }

    /** The student interrupts: stop talking, listen (or take typed text), answer, then retell the part. */
    fun ask(typed: String? = null) {
        loop?.cancel(); voice.stop()
        loop = viewModelScope.launch {
            val q = typed?.takeIf { it.isNotBlank() } ?: run {
                if (!micAllowed || !voice.canListen) return@launch
                _lesson.update { it.copy(phase = LessonPhase.LISTENING, heard = "") }
                voice.listen { p -> _lesson.update { it.copy(heard = p) } }.orEmpty()
            }
            if (q.isNotBlank() && Lessons.understand(q) == Lessons.Reply.QUESTION) answer(q)
            if (isActive) teach()
        }
    }

    fun pause() { loop?.cancel(); voice.stop(); _lesson.update { it.copy(phase = LessonPhase.PAUSED) } }
    fun resume() { startLoop() }
    fun repeatPart() { cache.remove(_lesson.value.part); startLoop() }
    fun skip() { loop?.cancel(); voice.stop(); _lesson.update { it.copy(part = minOf(it.part + 1, parts.size)) }
        if (_lesson.value.part >= parts.size) viewModelScope.launch { finish() } else startLoop() }
    fun stop() { loop?.cancel(); voice.stop() }

    private suspend fun finish() {
        val id = docId ?: return
        _lesson.update { it.copy(phase = LessonPhase.DONE, part = parts.size, captions = listOf("Well done! That chapter is taught.")) }
        tracker.lessonFinished(id, _lesson.value.title)
        voice.speak("Well done. That is the end of this chapter.", prefs.value.voiceRate)
        refreshPlan()
    }

    private fun passages(indices: List<Int>) = indices.mapNotNull { pages.getOrNull(it) }.take(8).map {
        ApiPassage(it.id, _lesson.value.title.take(200), it.pageNumber, it.text.take(4000))
    }

    private suspend fun aiOn() = api.isSignedIn && settings.device.first().aiEnabled

    /** A spoken explanation of one part: AI when signed in, otherwise the notes read aloud. */
    private suspend fun explain(i: Int): Pair<String, Boolean> {
        val idx = parts[i]
        if (aiOn()) {
            val intro = if (i == 0) "Start the lesson on \"${_lesson.value.title}\". Greet the student briefly and say what this chapter covers. " else ""
            val outro = if (i == parts.size - 1) " This is the last part: finish with a short summary of the whole chapter." else ""
            val outline = com.smartstudy.ai.domain.slides.SlideBuilder.forPages(allSlides, idx.mapNotNull { pages.getOrNull(it)?.pageNumber })
                .joinToString("\n") { sl -> "Slide: ${sl.title}\n" + sl.bullets.joinToString("\n") { b -> "- $b" } }.take(1500)
            val msg = "${intro}Teach part ${i + 1} of ${parts.size}, following these slides in order, one point at a time:\n$outline\n$outro"
            tutor(msg, "lesson", passages(idx))?.let { return it to true }
        }
        return Lessons.readAloud(_lesson.value.title, idx.map { pages[it].text }, i, parts.size) to false
    }

    private suspend fun respond(question: String): String {
        val here = parts.getOrNull(_lesson.value.part).orEmpty()
        if (aiOn()) {
            val related = search(question, 3).mapNotNull { r -> pages.indexOfFirst { it.id == r.passage.pageId }.takeIf { it >= 0 } }
            tutor(question, "voice", passages((here + related).distinct()))?.let { return it }
            return "Sorry, I couldn't reach the AI just now. Let's carry on, and you can ask again later."
        }
        val best = search(question, 1).firstOrNull()
        return best?.let { "Here is what your notes say. ${it.passage.text.take(500)} Shall we continue?" }
            ?: "I can't find that in your notes for this chapter. Sign in under Settings so I can explain it with AI. Shall we continue?"
    }

    private fun search(q: String, limit: Int) = PassageRetriever(pages.map {
        com.smartstudy.ai.domain.retrieval.Passage(it.id, _lesson.value.title, it.pageNumber, it.text)
    }).search(q, limit)

    /** Spoken modes need the updated server; an older server gets the same request as a normal tutor call. */
    private suspend fun tutor(message: String, mode: String, passages: List<ApiPassage>): String? {
        val hist = history.takeLast(8)
        return try {
            api.tutor(TutorBody(message, passages, mode, hist)).reply
        } catch (e: ApiException) {
            if (e.offline) return null
            val spoken = if (mode == "lesson") "Teach this ALOUD as a friendly lecturer in plain spoken English, short sentences, no lists or markdown, with an everyday example, 150 to 300 words, ending with one check question. "
                else "Answer aloud in 2 to 6 plain spoken sentences, no lists or markdown, then ask if they are ready to continue. "
            runCatching { api.tutor(TutorBody(spoken + message, passages, "normal", hist)).reply }.getOrNull()
        } catch (e: Exception) { null }
    }

    override fun onCleared() { voice.stop() }
}

@Composable
fun LessonsScreen(onBack: () -> Unit, onOpen: (String) -> Unit, vm: LessonsViewModel = hiltViewModel()) {
    val plan by vm.plan.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshPlan() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircleIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
            Text("Voice lessons", style = MaterialTheme.typography.headlineSmall)
        }
        Text("Your tutor teaches at least ${Lessons.MIN_PER_DAY} chapters a day from your own notes, out loud. Ask questions any time by voice.",
            color = StudyTheme.colors.soft, fontSize = 14.sp)
        if (plan.loading) return@Column
        if (plan.chapters.isEmpty()) {
            EmptyState("No chapters to teach", if (plan.remaining == 0) "Import your modules from StudyOS or upload lecture notes, and they appear here." else "Everything is taught. Well done!")
            return@Column
        }
        val done = plan.chapters.count { it.done }
        Panel {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Today", fontWeight = FontWeight.SemiBold)
                Pill("$done/${plan.chapters.size} chapters", StudyTheme.colors.accentTint, StudyTheme.colors.accentSoft)
            }
            Meter(done / plan.chapters.size.toFloat(), color = Color(0xFFA78BFA))
            plan.chapters.forEach { c ->
                Panel(onClick = { onOpen(c.doc.id) }, padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ModuleBadge(c.doc.moduleCode, c.doc.colorIndex)
                        Column(Modifier.weight(1f)) {
                            Text(c.doc.name.substringAfter(' ').removeSuffix(".txt"), fontWeight = FontWeight.SemiBold, maxLines = 2)
                            Text(when { c.done -> "Taught ✓ · tap to hear again"; c.resumePart != null -> "Continue from part ${c.resumePart + 1}"
                                else -> "${c.doc.pageCount} page${if (c.doc.pageCount == 1) "" else "s"}" }, fontSize = 12.sp, color = StudyTheme.colors.muted)
                        }
                        Text(if (c.done) "✓" else "▶", fontSize = 20.sp, color = if (c.done) StudyTheme.colors.success else Color(0xFFA78BFA))
                    }
                }
            }
            if (done >= plan.chapters.size && plan.remaining > 0) OutlinedButton(onClick = { vm.addChapter() }, modifier = Modifier.fillMaxWidth()) { Text("Teach one more chapter today") }
        }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Hands-free", fontWeight = FontWeight.SemiBold)
                    Text("After each part I listen: say \"continue\", ask a question, or answer my question.", fontSize = 12.sp, color = StudyTheme.colors.muted)
                }
                Switch(prefs.handsFree, { v -> vm.setPrefs { it.copy(handsFree = v) } })
            }
            Text("Speaking speed: ${"%.2f".format(prefs.voiceRate)}×", fontSize = 13.sp)
            androidx.compose.material3.Slider(prefs.voiceRate, { v -> vm.setPrefs { it.copy(voiceRate = v) } }, valueRange = 0.7f..1.4f, steps = 13)
        }
    }
}

@Composable
fun LessonPlayerScreen(documentId: String, onBack: () -> Unit, vm: LessonsViewModel = hiltViewModel()) {
    val s by vm.lesson.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var typed by remember { mutableStateOf("") }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> vm.setMicAllowed(granted); vm.open(documentId) }
    LaunchedEffect(documentId) {
        val has = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        vm.setMicAllowed(has)
        if (has || !vm.canListen) vm.open(documentId) else mic.launch(Manifest.permission.RECORD_AUDIO)
    }
    // Keep the screen on while the tutor is teaching; stop talking when leaving.
    val activity = context as? android.app.Activity
    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); vm.stop() }
    }
    Column(Modifier.fillMaxSize().imePadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircleIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
            Column(Modifier.weight(1f)) {
                Text(s.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 2)
                Text(if (s.parts > 0) "${s.code} · part ${minOf(s.part + 1, s.parts)} of ${s.parts}" else s.code, fontSize = 12.sp, color = StudyTheme.colors.muted)
            }
        }
        Meter(if (s.parts == 0) 0f else s.part / s.parts.toFloat(), color = Color(0xFFA78BFA))
        Panel(Modifier.fillMaxWidth().weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Orb(s.phase)
                Text(phaseText(s), fontSize = 13.sp, color = StudyTheme.colors.muted)
            }
            when {
                s.message != null -> Text(s.message!!, color = StudyTheme.colors.danger)
                s.phase == LessonPhase.DONE -> Text(s.captions.firstOrNull().orEmpty(), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                // While answering a question, the answer is shown as text; otherwise the part's slides.
                s.phase == LessonPhase.ANSWERING || s.slides.isEmpty() -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    s.captions.forEachIndexed { i, p ->
                        Text(p, fontSize = 16.sp, lineHeight = 23.sp,
                            color = if (i == s.piece) MaterialTheme.colorScheme.onSurface else StudyTheme.colors.muted,
                            fontWeight = if (i == s.piece) FontWeight.Medium else FontWeight.Normal)
                    }
                }
                else -> LessonSlide(s.slides, s.piece, s.captions.size, s.captions.getOrNull(s.piece))
            }
        }
        if (s.heard.isNotBlank()) Text("You: ${s.heard}", fontSize = 13.sp, color = StudyTheme.colors.soft)
        if (s.phase == LessonPhase.DONE) {
            Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Next chapter") }
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (vm.canListen) Button(onClick = { vm.ask() }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("🎤 Ask a question") }
            OutlinedButton(onClick = { if (s.phase == LessonPhase.PAUSED) vm.resume() else vm.pause() }, modifier = Modifier.heightIn(min = 52.dp)) {
                Text(if (s.phase == LessonPhase.PAUSED) "Resume" else "Pause")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(onClick = vm::repeatPart, modifier = Modifier.weight(1f)) { Text("Repeat part") }
            TextButton(onClick = vm::skip, modifier = Modifier.weight(1f)) { Text("Next part") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(typed, { typed = it }, Modifier.weight(1f), placeholder = { Text("Or type a question…") }, singleLine = true)
            TextButton(onClick = { vm.ask(typed); typed = "" }, enabled = typed.isNotBlank()) { Text("Ask") }
        }
    }
}

private fun phaseText(s: LessonState) = when (s.phase) {
    LessonPhase.PREPARING -> "Preparing this part…"
    LessonPhase.TEACHING -> if (s.ai) "Teaching" else "Reading your notes"
    LessonPhase.LISTENING -> "Listening… say \"continue\" or ask a question"
    LessonPhase.THINKING -> "Thinking…"
    LessonPhase.ANSWERING -> "Answering"
    LessonPhase.PAUSED -> "Paused"
    LessonPhase.DONE -> "Chapter complete"
    LessonPhase.ERROR -> "Something went wrong"
}

@Composable
private fun Orb(phase: LessonPhase) {
    val color = when (phase) {
        LessonPhase.TEACHING, LessonPhase.ANSWERING -> Color(0xFFA78BFA)
        LessonPhase.LISTENING -> Color(0xFF34D399)
        LessonPhase.PREPARING, LessonPhase.THINKING -> Color(0xFF60A5FA)
        else -> StudyTheme.colors.border
    }
    val live = phase in setOf(LessonPhase.TEACHING, LessonPhase.ANSWERING, LessonPhase.LISTENING, LessonPhase.PREPARING, LessonPhase.THINKING)
    val pulse by rememberInfiniteTransition(label = "orb").animateFloat(0.8f, 1.2f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse")
    Box(Modifier.size(22.dp).scale(if (live) pulse else 1f).background(color, CircleShape))
}
