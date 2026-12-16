package com.smartstudy.ai.ui.modules

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.domain.model.AcademicPath
import com.smartstudy.ai.domain.model.ModuleSummary
import com.smartstudy.ai.domain.model.NewModule
import com.smartstudy.ai.domain.repository.StudyRepository
import com.smartstudy.ai.ui.components.EmptyState
import com.smartstudy.ai.ui.components.Meter
import com.smartstudy.ai.ui.components.ModuleBadge
import com.smartstudy.ai.ui.components.Panel
import com.smartstudy.ai.ui.components.Pill
import com.smartstudy.ai.ui.theme.StudyTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ModulesState(val loading: Boolean = true, val path: AcademicPath? = null, val modules: List<ModuleSummary> = emptyList(), val error: String? = null)

@HiltViewModel
class ModulesViewModel @Inject constructor(private val study: StudyRepository) : ViewModel() {
    private val error = MutableStateFlow<String?>(null)

    val state: StateFlow<ModulesState> = combine(study.observeAcademicPath(), study.observeModules(), error) { p, m, e ->
        ModulesState(false, p, m, e)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModulesState())

    /** Returns true when added; otherwise the error shows in the dialog. */
    fun add(code: String, name: String, programming: Boolean, done: () -> Unit) = viewModelScope.launch {
        study.addModule(NewModule(code, name, programming))
            .onSuccess { error.value = null; done() }
            .onFailure { error.value = it.message }
    }

    fun clearError() { error.value = null }
    fun rename(id: String, name: String) = viewModelScope.launch { study.renameModule(id, name) }
    fun delete(id: String) = viewModelScope.launch { study.deleteModule(id) }
}

@Composable
fun ModulesScreen(onOpenModule: (String) -> Unit, vm: ModulesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ModuleSummary?>(null) }
    var deleting by remember { mutableStateOf<ModuleSummary?>(null) }
    var importing by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("My Modules", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
        }
        s.path?.let { p ->
            item {
                Panel(corner = 12.dp, padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.School, null, tint = MaterialTheme.colorScheme.secondary)
                        Text("${p.programme} › ${p.year} › ${p.semester}", fontSize = 13.sp, color = StudyTheme.colors.soft)
                    }
                }
            }
        }
        if (!s.loading && s.modules.isEmpty()) {
            item { EmptyState("No modules yet", "Add the modules you are taking this semester.") }
        }
        items(s.modules, key = { it.id }) { m ->
            ModuleRow(m, onOpen = { onOpenModule(m.id) }, onRename = { renaming = m }, onDelete = { deleting = m })
        }
        item {
            OutlinedButton(
                onClick = { vm.clearError(); adding = true }, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, Color(0xFF2F3D5C)),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp),
            ) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text("Add module") }
        }
        item {
            TextButton(onClick = { importing = true }, modifier = Modifier.fillMaxWidth()) { Text("Import my modules from StudyOS") }
        }
        item {
            Text(
                "Open a module to upload lecture notes, slides, photos of notes, past papers and marking guides. Cards and questions are made from them automatically.",
                fontSize = 12.sp, color = StudyTheme.colors.muted, modifier = Modifier.padding(vertical = 8.dp),
            )
        }
    }

    if (importing) com.smartstudy.ai.ui.studyos.StudyOsImportDialog(onDismiss = { importing = false })
    if (adding) AddModuleDialog(error = s.error, onDismiss = { adding = false }) { code, name, prog -> vm.add(code, name, prog) { adding = false } }
    renaming?.let { m -> RenameDialog(m, onDismiss = { renaming = null }) { vm.rename(m.id, it); renaming = null } }
    deleting?.let { m ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${m.code}?") },
            text = { Text("Its cards, questions and progress will no longer appear. This cannot be undone from the app.") },
            confirmButton = { TextButton(onClick = { vm.delete(m.id); deleting = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ModuleRow(m: ModuleSummary, onOpen: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val c = StudyTheme.colors
    Panel(padding = 14.dp, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ModuleBadge(m.code, m.colorIndex)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(m.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${m.lectureCount} lectures · ${m.paperCount} past papers · ${m.cardCount} cards · ${m.questionCount} questions",
                    fontSize = 12.sp, color = c.muted,
                )
            }
            if (m.isSample) Pill("Sample", MaterialTheme.colorScheme.surfaceContainerHigh, c.soft, bold = false)
            else if (m.isProgramming) Pill("Coding", c.accentTint, c.accentSoft)
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Options for ${m.code}") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Rename") }, onClick = { menu = false; onRename() })
                    DropdownMenuItem({ Text("Delete") }, onClick = { menu = false; onDelete() })
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Meter(m.masteredPercent / 100f, modifier = Modifier.weight(1f))
            Text("${m.masteredPercent}% mastered", fontSize = 12.sp, color = c.soft)
        }
    }
}

@Composable
private fun AddModuleDialog(error: String?, onDismiss: () -> Unit, onAdd: (String, String, Boolean) -> Unit) {
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var programming by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add module") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(code, { code = it }, label = { Text("Code") }, singleLine = true)
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Programming module", Modifier.weight(1f))
                    Switch(programming, { programming = it })
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(code, name, programming) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun RenameDialog(m: ModuleSummary, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(m.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename ${m.code}") },
        text = { OutlinedTextField(name, { name = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onSave(name) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
