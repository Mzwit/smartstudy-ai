package com.smartstudy.ai.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartstudy.ai.data.features.PrivacyService
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.data.prefs.DeviceSettings
import com.smartstudy.ai.domain.challenge.DailyChallengeComposer
import com.smartstudy.ai.domain.model.LearningSettings
import com.smartstudy.ai.domain.repository.ProfileRepository
import com.smartstudy.ai.ui.components.Panel
import com.smartstudy.ai.ui.theme.StudyTheme
import com.smartstudy.ai.work.Scheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val profiles: ProfileRepository,
    private val app: AppSettings,
    private val privacy: PrivacyService,
    private val engage: com.smartstudy.ai.data.engage.EngagementStore,
) : ViewModel() {
    val learning = profiles.observeSettings().stateIn(viewModelScope, SharingStarted.Eagerly, LearningSettings())
    val device = app.device.stateIn(viewModelScope, SharingStarted.Eagerly, DeviceSettings())
    val message = MutableStateFlow<String?>(null)

    fun learning(change: (LearningSettings) -> LearningSettings) = viewModelScope.launch {
        profiles.updateSettings(change(learning.value))
        Scheduler.replan(context) // new times and frequency take effect today
    }

    fun device(change: (DeviceSettings) -> DeviceSettings) = viewModelScope.launch { app.update(change) }
    val engagePrefs = engage.prefs
    fun engage(change: (com.smartstudy.ai.data.engage.EngagePrefs) -> com.smartstudy.ai.data.engage.EngagePrefs) = viewModelScope.launch { engage.setPrefs(change) }

    fun export(uri: Uri) = viewModelScope.launch {
        message.value = privacy.export(uri).fold({ "Exported $it records and your files." }, { "Export failed: ${it.message}" })
    }

    fun deleteAll(alsoServer: Boolean) = viewModelScope.launch {
        privacy.deleteEverything(alsoServer).onFailure { message.value = "Could not delete: ${it.message}" }
    }
}

private val HM = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun SettingsScreen(onBack: () -> Unit, onAccount: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val l by vm.learning.collectAsStateWithLifecycle()
    val d by vm.device.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let(vm::export) }
    val c = StudyTheme.colors

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text("Settings", style = MaterialTheme.typography.headlineSmall)
        }
        msg?.let { Text(it, color = c.soft, fontSize = 13.sp) }

        Group("Learning moments") {
            Stepper("Per day", l.notificationsPerDay.toString(), { vm.learning { it.copy(notificationsPerDay = (it.notificationsPerDay - 1).coerceAtLeast(1)) } },
                { vm.learning { it.copy(notificationsPerDay = (it.notificationsPerDay + 1).coerceAtMost(16)) } })
            TimeStepper("Active from", l.activeStart) { m -> vm.learning { s -> s.activeStart.plusMinutes(m).takeIf { it < s.activeEnd }?.let { s.copy(activeStart = it) } ?: s } }
            TimeStepper("Active until", l.activeEnd) { m -> vm.learning { s -> s.activeEnd.plusMinutes(m).takeIf { it > s.activeStart }?.let { s.copy(activeEnd = it) } ?: s } }
            TimeStepper("Quiet from", l.quietStart) { m -> vm.learning { it.copy(quietStart = it.quietStart.plusMinutes(m)) } }
            TimeStepper("Quiet until", l.quietEnd) { m -> vm.learning { it.copy(quietEnd = it.quietEnd.plusMinutes(m)) } }
            Toggle("Floating cards over other apps", "Needs \"Display over other apps\"", l.floatingCardsEnabled) { on ->
                vm.learning { it.copy(floatingCardsEnabled = on) }
                if (on && !Settings.canDrawOverlays(context)) context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            Toggle("Evening streak reminder", "Only if you haven't studied that day", d.streakReminders) { on -> vm.device { it.copy(streakReminders = on) } }
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Notification channels and sounds") }
        }

        Group("Study targets") {
            Stepper("Daily challenge questions", l.dailyQuestionTarget.toString(),
                { vm.learning { it.copy(dailyQuestionTarget = (it.dailyQuestionTarget - 1).coerceAtLeast(DailyChallengeComposer.MINIMUM_DAILY_QUESTIONS)) } },
                { vm.learning { it.copy(dailyQuestionTarget = (it.dailyQuestionTarget + 1).coerceAtMost(30)) } })
            Text("Never fewer than ${DailyChallengeComposer.MINIMUM_DAILY_QUESTIONS}.", fontSize = 12.sp, color = c.muted)
            Stepper("Weekly goal (cards + questions)", d.weeklyGoal.toString(), { vm.device { it.copy(weeklyGoal = it.weeklyGoal - 10) } }, { vm.device { it.copy(weeklyGoal = it.weeklyGoal + 10) } })
        }

        Group("Appearance and security") {
            Toggle("Dark theme", null, d.darkTheme) { on -> vm.device { it.copy(darkTheme = on) } }
            Toggle("Lock with fingerprint or screen lock", "Asked each time you open the app", d.biometricLock) { on -> vm.device { it.copy(biometricLock = on) } }
        }

        val ep by vm.engagePrefs.collectAsStateWithLifecycle(com.smartstudy.ai.data.engage.EngagePrefs())
        Group("Sounds, games and voice") {
            Toggle("Sounds", "Short tones for right and wrong answers and celebrations", ep.sound) { on -> vm.engage { it.copy(sound = on) } }
            Toggle("Vibration", "A small buzz on answers and achievements", ep.haptics) { on -> vm.engage { it.copy(haptics = on) } }
            Stepper("Voice lesson chapters a day (at least 2)", "${ep.lessonsPerDay}",
                { vm.engage { it.copy(lessonsPerDay = it.lessonsPerDay - 1) } }, { vm.engage { it.copy(lessonsPerDay = it.lessonsPerDay + 1) } })
            Toggle("Hands-free voice lessons", "Listen for \"continue\" or a question after each part", ep.handsFree) { on -> vm.engage { it.copy(handsFree = on) } }
        }

        Group("AI and account") {
            Toggle("AI features", "Sends only the pages being analysed or asked about. May use AI credits.", d.aiEnabled) { on -> vm.device { it.copy(aiEnabled = on) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.signedInEmail?.let { "Signed in as $it" } ?: "Not signed in", Modifier.weight(1f))
                TextButton(onClick = onAccount) { Text(if (d.signedInEmail == null) "Sign in" else "Manage") }
            }
        }

        Group("StudyOS") {
            Text("Bring in the modules, notes and past papers from your StudyOS website. Run it again any time to add what is new.", fontSize = 13.sp, color = c.muted)
            OutlinedButton(onClick = { importing = true }, modifier = Modifier.fillMaxWidth()) { Text("Import from StudyOS") }
        }

        Group("Your data") {
            Text("Your notes and progress are stored encrypted on this phone. Nothing is used to train AI models.", fontSize = 13.sp, color = c.muted)
            OutlinedButton(onClick = { exporter.launch("smartstudy-export.zip") }, modifier = Modifier.fillMaxWidth()) { Text("Export all my data") }
            OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) { Text("Delete all my data", color = MaterialTheme.colorScheme.error) }
        }
    }

    if (importing) com.smartstudy.ai.ui.studyos.StudyOsImportDialog(onDismiss = { importing = false })

    if (confirmDelete) {
        var server by remember { mutableStateOf(d.signedInEmail != null) }
        AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text("Delete everything?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This removes all modules, files, cards, answers and progress from this phone. It cannot be undone. Export first if you want a copy.")
                    if (d.signedInEmail != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(server, { server = it }); Text("Also delete my online account and backups")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteAll(server) }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Panel(corner = 16.dp) { content() }
}

@Composable
private fun Toggle(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            subtitle?.let { Text(it, fontSize = 12.sp, color = StudyTheme.colors.muted) }
        }
        Switch(checked, onChange)
    }
}

@Composable
private fun Stepper(label: String, value: String, minus: () -> Unit, plus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 15.sp)
        IconButton(onClick = minus) { Icon(Icons.Outlined.Remove, "Decrease $label") }
        Text(value, style = MaterialTheme.typography.titleMedium, color = StudyTheme.colors.accentSoft)
        IconButton(onClick = plus) { Icon(Icons.Outlined.Add, "Increase $label") }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun TimeStepper(label: String, time: LocalTime, shift: (Long) -> Unit) =
    Stepper(label, time.format(HM), { shift(-30) }, { shift(30) })
