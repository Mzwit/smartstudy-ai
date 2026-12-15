package com.smartstudy.ai.ui.tutor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.data.features.Citation
import com.smartstudy.ai.data.features.TutorMode
import com.smartstudy.ai.data.features.TutorService
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.remote.ApiClient
import com.smartstudy.ai.ui.components.Pill
import com.smartstudy.ai.ui.theme.StudyTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ChatMessage(
    val fromStudent: Boolean,
    val text: String,
    val citations: List<Citation> = emptyList(),
    val supplementary: Boolean = false,
    val followUps: List<String> = emptyList(),
    val notice: String? = null,
    val online: Boolean = true,
)

data class TutorState(
    val messages: List<ChatMessage> = emptyList(),
    val thinking: Boolean = false,
    val signedIn: Boolean = false,
    val struggling: List<String> = emptyList(),
)

@HiltViewModel
class TutorViewModel @Inject constructor(
    private val tutor: TutorService,
    private val db: SmartStudyDatabase,
    api: ApiClient,
) : ViewModel() {
    val state = MutableStateFlow(TutorState(signedIn = api.isSignedIn))

    init {
        tutor.invalidate()
        viewModelScope.launch {
            // Concepts answered wrong three or more times get a "simpler" suggestion.
            val hard = db.insightDao().struggling(3).map { it.question.removePrefix("What is ").trimEnd('?') }
            state.update { it.copy(struggling = hard) }
        }
    }

    fun send(text: String, mode: TutorMode = TutorMode.NORMAL) {
        if (text.isBlank() || state.value.thinking) return
        val history = state.value.messages.map { it.fromStudent to it.text }
        state.update { it.copy(messages = it.messages + ChatMessage(true, text.trim()), thinking = true) }
        viewModelScope.launch {
            val r = runCatching { tutor.ask(text.trim(), mode, history, null) }
            state.update { s ->
                val reply = r.fold(
                    { ChatMessage(false, it.text, it.citations, it.supplementary, it.followUps, it.notice, it.online) },
                    { ChatMessage(false, "Something went wrong: ${it.message}", online = false) },
                )
                s.copy(messages = s.messages + reply, thinking = false)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TutorScreen(onOpenSource: (documentId: String, pageId: String) -> Unit, onSignIn: () -> Unit, vm: TutorViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(TutorMode.NORMAL) }
    val list = rememberLazyListState()
    val c = StudyTheme.colors
    LaunchedEffect(s.messages.size) { if (s.messages.isNotEmpty()) list.animateScrollToItem(s.messages.lastIndex) }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(20.dp, 16.dp, 20.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("AI Tutor", style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp))
                Text("Answers from your own notes, with the page they came from", fontSize = 12.sp, color = c.muted)
            }
            if (s.signedIn) Pill("Online · uses AI", c.accentTint, c.accentSoft) else TextButton(onClick = onSignIn) { Text("Sign in") }
        }

        LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (s.messages.isEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Ask about anything in your uploaded notes.", color = c.soft)
                    if (s.struggling.isNotEmpty()) {
                        Text("You've found these hard lately:", fontSize = 13.sp, color = c.muted)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            s.struggling.forEach { t -> SuggestionChip(onClick = { vm.send("Explain $t", TutorMode.SIMPLER) }, label = { Text("Explain $t simply") }) }
                        }
                    }
                }
            }
            items(s.messages) { m -> Bubble(m, onOpenSource, onFollowUp = { vm.send(it, mode) }) }
            if (s.thinking) item { Text("Looking through your notes…", fontSize = 13.sp, color = c.muted) }
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TutorMode.entries.forEach { m ->
                AssistChip(onClick = { mode = m }, label = { Text(m.label) },
                    colors = if (mode == m) androidx.compose.material3.AssistChipDefaults.assistChipColors(containerColor = c.accentTint) else androidx.compose.material3.AssistChipDefaults.assistChipColors())
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp, 0.dp, 16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Ask about any topic in your notes") },
                shape = RoundedCornerShape(16.dp), maxLines = 4)
            FilledIconButton(onClick = { vm.send(input, mode); input = "" }, enabled = input.isNotBlank() && !s.thinking, modifier = Modifier.size(52.dp)) {
                Icon(Icons.AutoMirrored.Outlined.Send, "Send")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Bubble(m: ChatMessage, onOpenSource: (String, String) -> Unit, onFollowUp: (String) -> Unit) {
    val c = StudyTheme.colors
    if (m.fromStudent) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(m.text, color = androidx.compose.ui.graphics.Color.White, fontSize = 15.sp,
                modifier = Modifier.widthIn(max = 290.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp)).padding(12.dp))
        }
        return
    }
    Column(Modifier.widthIn(max = 330.dp).background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp))
        .border(1.dp, c.border, RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        m.notice?.let { Text(it, fontSize = 12.sp, color = c.warning) }
        Text(m.text, fontSize = 15.sp, lineHeight = 22.sp)
        if (m.citations.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            m.citations.forEach { cit ->
                AssistChip(onClick = { onOpenSource(cit.documentId, cit.pageId) }, label = { Text(cit.label, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Outlined.Description, null, Modifier.size(14.dp)) })
            }
        }
        if (m.supplementary) Text("Part of this answer goes beyond your notes and was written by AI, not your lecturer.", fontSize = 12.sp, color = c.warning)
        if (!m.online && m.citations.isNotEmpty()) Text("These are quotes from your notes, not an AI explanation.", fontSize = 12.sp, color = c.muted)
        m.followUps.forEach { f -> TextButton(onClick = { onFollowUp(f) }) { Text(f, fontSize = 13.sp) } }
    }
}
