package com.smartstudy.ai.ui.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.data.documents.PaperDetails
import com.smartstudy.ai.data.features.LibraryRepository
import com.smartstudy.ai.data.local.dao.PaperRow
import com.smartstudy.ai.data.local.dao.QuestionBankRow
import com.smartstudy.ai.data.local.entity.DocumentEntity
import com.smartstudy.ai.domain.model.DocumentCategory
import com.smartstudy.ai.domain.model.DocumentStatus
import com.smartstudy.ai.ui.components.EmptyState
import com.smartstudy.ai.ui.components.Panel
import com.smartstudy.ai.ui.components.Pill
import com.smartstudy.ai.ui.components.SourcePill
import com.smartstudy.ai.ui.theme.StudyTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private enum class Folder(val label: String, val categories: Set<DocumentCategory>, val uploadAs: DocumentCategory?) {
    LECTURES("Lecture materials", setOf(DocumentCategory.LECTURE_MATERIAL, DocumentCategory.STUDY_GUIDE, DocumentCategory.COURSE_OUTLINE), DocumentCategory.LECTURE_MATERIAL),
    PAPERS("Past papers", setOf(DocumentCategory.PAST_PAPER), DocumentCategory.PAST_PAPER),
    GUIDES("Marking guides", setOf(DocumentCategory.MARKING_GUIDE), DocumentCategory.MARKING_GUIDE),
    ASSIGNMENTS("Assignments", setOf(DocumentCategory.ASSIGNMENT), DocumentCategory.ASSIGNMENT),
    NOTES("Personal notes", setOf(DocumentCategory.PERSONAL_NOTE), DocumentCategory.PERSONAL_NOTE),
    BANK("Question bank", emptySet(), null),
}

private val MIME_TYPES = arrayOf(
    "application/pdf", "text/plain", "image/jpeg", "image/png", "image/webp",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
)

@HiltViewModel
class ModuleDetailViewModel @Inject constructor(handle: SavedStateHandle, private val library: LibraryRepository) : ViewModel() {
    val moduleId: String = handle["id"] ?: ""
    val title = MutableStateFlow("")
    val message = MutableStateFlow<String?>(null)
    val documents: StateFlow<List<DocumentEntity>> = library.documents(moduleId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val papers: StateFlow<List<PaperRow>> = library.papers(moduleId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val bank: StateFlow<List<QuestionBankRow>> = library.questionBank(moduleId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init { viewModelScope.launch { title.value = library.module(moduleId)?.let { "${it.code} · ${it.name}" } ?: "Module" } }

    fun upload(uris: List<Uri>, category: DocumentCategory, details: PaperDetails) = viewModelScope.launch {
        val failures = uris.mapNotNull { uri -> library.upload(moduleId, uri, category, details).exceptionOrNull()?.message }
        message.value = when {
            failures.isEmpty() -> if (uris.size == 1) "Uploaded. Reading it now…" else "${uris.size} files uploaded. Reading them now…"
            else -> failures.distinct().joinToString("\n")
        }
    }

    fun retry(id: String) = library.retry(id)
    fun delete(id: String) = viewModelScope.launch { library.delete(id) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModuleDetailScreen(
    moduleId: String,
    onBack: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onOpenReport: (String) -> Unit,
    vm: ModuleDetailViewModel = hiltViewModel(),
) {
    val title by vm.title.collectAsStateWithLifecycle()
    val docs by vm.documents.collectAsStateWithLifecycle()
    val papers by vm.papers.collectAsStateWithLifecycle()
    val bank by vm.bank.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(0) }
    val folder = Folder.entries[tab]
    var pending by remember { mutableStateOf<Pair<DocumentCategory, PaperDetails>?>(null) }
    var askPaper by remember { mutableStateOf(false) }
    var askGuide by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<DocumentEntity?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val p = pending ?: return@rememberLauncherForActivityResult
        if (uris.isNotEmpty()) vm.upload(uris, p.first, p.second)
        pending = null
    }
    fun pick(category: DocumentCategory, details: PaperDetails = PaperDetails()) { pending = category to details; picker.launch(MIME_TYPES) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                IconButton(onClick = { onOpenReport(moduleId) }) { Icon(Icons.Outlined.BarChart, "Module report") }
            }
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 12.dp, containerColor = MaterialTheme.colorScheme.background) {
                Folder.entries.forEachIndexed { i, f -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(f.label) }) }
            }
            message?.let { Text(it, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), fontSize = 13.sp, color = StudyTheme.colors.soft) }

            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 12.dp, bottom = 96.dp)) {
                if (folder == Folder.BANK) {
                    if (bank.isEmpty()) item { EmptyState("No questions yet", "Questions come from past papers you upload and from your lecture notes.") }
                    items(bank, key = { it.question.id }) { row -> QuestionRow(row) }
                } else {
                    if (folder == Folder.PAPERS && papers.isNotEmpty()) {
                        items(papers, key = { "paper-" + it.paper.id }) { p ->
                            Panel(corner = 14.dp, padding = 12.dp) {
                                Text("${p.paper.session} ${p.paper.year}", style = MaterialTheme.typography.titleMedium)
                                Text("${p.questionCount} questions · ${p.guideCount} with marking-guide answers", fontSize = 12.sp, color = StudyTheme.colors.muted)
                            }
                        }
                    }
                    val list = docs.filter { it.category in folder.categories }
                    if (list.isEmpty()) item {
                        EmptyState("Nothing here yet", when (folder) {
                            Folder.PAPERS -> "Upload past exam papers. Their questions become your daily challenge."
                            Folder.GUIDES -> "Upload a marking guide and choose its paper; answers are matched by question number."
                            else -> "Upload PDF, Word, PowerPoint, text or photos of handwritten notes."
                        })
                    }
                    items(list, key = { it.id }) { d -> DocumentRow(d, onOpen = { onOpenDocument(d.id) }, onRetry = { vm.retry(d.id) }, onDelete = { deleting = d }) }
                }
            }
        }
        folder.uploadAs?.let { category ->
            ExtendedFloatingActionButton(
                onClick = {
                    when (category) {
                        DocumentCategory.PAST_PAPER -> askPaper = true
                        DocumentCategory.MARKING_GUIDE -> askGuide = true
                        else -> pick(category)
                    }
                },
                icon = { Icon(Icons.Outlined.Upload, null) }, text = { Text("Upload") },
                modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
            )
        }
    }

    if (askPaper) PaperDetailsDialog(onDismiss = { askPaper = false }) { year, session -> askPaper = false; pick(DocumentCategory.PAST_PAPER, PaperDetails(year, session)) }
    if (askGuide) GuidePaperDialog(papers, onDismiss = { askGuide = false }) { paperId -> askGuide = false; pick(DocumentCategory.MARKING_GUIDE, PaperDetails(guideForPaperId = paperId)) }
    deleting?.let { d ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete ${d.fileName}?") },
            text = { Text("The file and its pages are removed from your phone. Cards already made from it stay.") },
            confirmButton = { TextButton(onClick = { vm.delete(d.id); deleting = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}

@Composable
private fun DocumentRow(d: DocumentEntity, onOpen: () -> Unit, onRetry: () -> Unit, onDelete: () -> Unit) {
    val c = StudyTheme.colors
    Panel(corner = 14.dp, padding = 12.dp, onClick = if (d.status == DocumentStatus.ANALYSED || d.status == DocumentStatus.EXTRACTED) onOpen else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(d.fileName, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    when (d.status) {
                        DocumentStatus.PENDING, DocumentStatus.EXTRACTING -> {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            Text("Reading…", fontSize = 12.sp, color = c.muted)
                        }
                        DocumentStatus.EXTRACTED -> Text("Making cards…", fontSize = 12.sp, color = c.muted)
                        DocumentStatus.ANALYSED -> Pill("${d.pageCount} pages", c.successTint, c.success)
                        DocumentStatus.FAILED -> Pill("Could not read", c.dangerTint, c.danger)
                    }
                }
                d.errorMessage?.let { Text(it, fontSize = 12.sp, color = if (d.status == DocumentStatus.FAILED) c.danger else c.muted) }
            }
            if (d.status == DocumentStatus.FAILED) IconButton(onClick = onRetry) { Icon(Icons.Outlined.Refresh, "Try again") }
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, "Delete ${d.fileName}") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionRow(row: QuestionBankRow) {
    val q = row.question
    val c = StudyTheme.colors
    Panel(corner = 14.dp, padding = 12.dp) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(q.type.name.lowercase().replace('_', ' '), c.accentTint, c.accentSoft)
            if (row.paperYear != null) Pill("${row.paperSession} ${row.paperYear} · Q${q.number}${q.subLabel}", MaterialTheme.colorScheme.surfaceContainerHigh, c.soft, bold = false)
            else SourcePill(q.origin, null)
            Pill("${q.marks} marks", MaterialTheme.colorScheme.surfaceContainerHigh, c.soft, bold = false)
            if (!row.hasGuide) Pill("No guide", c.warningTint, c.warning, bold = false)
        }
        Text(q.text, style = MaterialTheme.typography.bodyMedium, maxLines = 4)
    }
}

@Composable
private fun PaperDetailsDialog(onDismiss: () -> Unit, onContinue: (Int?, String?) -> Unit) {
    var year by remember { mutableStateOf("") }
    var session by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("About this paper") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Optional. Leave blank to read them from the paper.", fontSize = 13.sp)
                OutlinedTextField(year, { year = it.filter(Char::isDigit).take(4) }, label = { Text("Year, e.g. 2024") }, singleLine = true)
                OutlinedTextField(session, { session = it.take(40) }, label = { Text("Session, e.g. November") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onContinue(year.toIntOrNull(), session.ifBlank { null }) }) { Text("Choose file") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun GuidePaperDialog(papers: List<PaperRow>, onDismiss: () -> Unit, onChoose: (String) -> Unit) {
    var chosen by remember { mutableStateOf(papers.firstOrNull()?.paper?.id) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Which paper is this guide for?") },
        text = {
            if (papers.isEmpty()) Text("Upload the past paper first, then its marking guide.")
            else Column {
                papers.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(chosen == p.paper.id, { chosen = p.paper.id })
                        Text("${p.paper.session} ${p.paper.year} (${p.questionCount} questions)")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { chosen?.let(onChoose) }, enabled = chosen != null) { Text("Choose file") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
