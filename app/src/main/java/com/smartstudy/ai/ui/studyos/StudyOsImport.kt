package com.smartstudy.ai.ui.studyos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.data.documents.StudyOsImporter
import com.smartstudy.ai.domain.studyos.StudyOs
import com.smartstudy.ai.ui.theme.StudyTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class StudyOsImportState(val running: Boolean = false, val step: String? = null, val done: String? = null, val error: String? = null)

@HiltViewModel
class StudyOsImportViewModel @Inject constructor(private val importer: StudyOsImporter) : ViewModel() {
    private val _state = MutableStateFlow(StudyOsImportState())
    val state = _state.asStateFlow()

    fun start(passcode: String, site: String) {
        if (_state.value.running) return
        _state.value = StudyOsImportState(running = true, step = "Starting…")
        viewModelScope.launch {
            importer.import(passcode, site) { step -> _state.value = _state.value.copy(step = step) }
                .onSuccess { _state.value = StudyOsImportState(done = it.summary) }
                .onFailure { _state.value = StudyOsImportState(error = it.message ?: "The import did not finish") }
        }
    }

    fun reset() { if (!_state.value.running) _state.value = StudyOsImportState() }
}

/**
 * Asks for the StudyOS passcode and imports the modules. The passcode is used once on the
 * phone to unlock the download and is not stored.
 */
@Composable
fun StudyOsImportDialog(onDismiss: () -> Unit, vm: StudyOsImportViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    var passcode by remember { mutableStateOf("") }
    var site by remember { mutableStateOf(StudyOs.DEFAULT_SITE) }
    var show by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    val close = { if (!s.running) { vm.reset(); onDismiss() } }

    AlertDialog(
        onDismissRequest = close,
        title = { Text("Import from StudyOS") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    s.done != null -> Text(s.done!!)
                    s.running -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(s.step.orEmpty())
                    }
                    else -> {
                        Text("Brings your StudyOS modules, notes and past papers into the app. Enter the passcode you use on the StudyOS website. It unlocks the download on this phone and is not saved.",
                            fontSize = 13.sp, color = StudyTheme.colors.soft)
                        OutlinedTextField(passcode, { passcode = it }, label = { Text("StudyOS passcode") }, singleLine = true,
                            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                            trailingIcon = { TextButton(onClick = { show = !show }) { Text(if (show) "Hide" else "Show") } },
                            modifier = Modifier.fillMaxWidth())
                        if (advanced) OutlinedTextField(site, { site = it }, label = { Text("StudyOS address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        else TextButton(onClick = { advanced = true }) { Text("Different StudyOS address?", fontSize = 12.sp) }
                        s.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
                    }
                }
            }
        },
        confirmButton = {
            when {
                s.done != null -> TextButton(onClick = close) { Text("Done") }
                !s.running -> TextButton(onClick = { vm.start(passcode, site) }, enabled = passcode.isNotBlank()) { Text("Import") }
            }
        },
        dismissButton = { if (!s.running && s.done == null) TextButton(onClick = close) { Text("Cancel") } },
    )
}
