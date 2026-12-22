package com.smartstudy.ai.ui.library

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.smartstudy.ai.data.features.LibraryRepository
import com.smartstudy.ai.ui.components.Panel
import com.smartstudy.ai.ui.components.Pill
import com.smartstudy.ai.ui.theme.StudyTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class DocumentViewerViewModel @Inject constructor(handle: SavedStateHandle, library: LibraryRepository) : ViewModel() {
    private val id: String = handle["id"] ?: ""
    val document = library.document(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val pages = library.pages(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

/** The extracted text, page by page, so every card's "source" can be checked against the notes. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(documentId: String, focusPageId: String?, onBack: () -> Unit, vm: DocumentViewerViewModel = hiltViewModel()) {
    val doc by vm.document.collectAsStateWithLifecycle()
    val pages by vm.pages.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    LaunchedEffect(pages, focusPageId) {
        val i = pages.indexOfFirst { it.id == focusPageId }
        if (i >= 0) list.scrollToItem(i)
    }
    val unit = if (doc?.mimeType?.endsWith("presentation") == true) "Slide" else "Page"
    // Notes open as slides (a few key points per heading); the full text is one tab away.
    // A link to a specific page (a card's source) opens the full text at that page.
    var slidesMode by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(focusPageId == null) }
    val title = doc?.fileName.orEmpty().substringBeforeLast('.')
    val slides by androidx.compose.runtime.produceState(emptyList<com.smartstudy.ai.domain.slides.Slide>(), pages) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.smartstudy.ai.domain.slides.SlideBuilder.build(pages.map { it.pageNumber to it.text }, title.substringAfter(' ').ifBlank { "Notes" })
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text(doc?.fileName.orEmpty().substringBeforeLast('.'), style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
        androidx.compose.material3.SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            listOf(true to "Slides (${slides.size})", false to "Full text").forEachIndexed { i, (mode, label) ->
                androidx.compose.material3.SegmentedButton(selected = slidesMode == mode, onClick = { slidesMode = mode },
                    shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
            }
        }
        if (slidesMode) {
            if (slides.isEmpty()) Text("Making slides…", Modifier.padding(20.dp), color = StudyTheme.colors.muted)
            else com.smartstudy.ai.ui.engage.SlideDeck(slides, Modifier.fillMaxSize().padding(16.dp), sourceLabel = unit.lowercase())
            return@Column
        }
        LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
            itemsIndexed(pages, key = { _, p -> p.id }) { _, p ->
                val focused = p.id == focusPageId
                Panel(Modifier.then(if (focused) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)) else Modifier)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("$unit ${p.pageNumber}", style = MaterialTheme.typography.labelMedium, color = StudyTheme.colors.muted)
                        if (p.ocrUsed) Pill("Read by OCR, may contain errors", StudyTheme.colors.warningTint, StudyTheme.colors.warning, bold = false)
                    }
                    SelectionContainer { Text(p.text, fontSize = 14.sp, lineHeight = 21.sp) }
                }
            }
        }
    }
}
