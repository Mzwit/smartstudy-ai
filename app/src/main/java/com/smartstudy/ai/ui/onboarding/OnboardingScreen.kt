package com.smartstudy.ai.ui.onboarding

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartstudy.ai.domain.challenge.DailyChallengeComposer
import com.smartstudy.ai.domain.schedule.LearningWindow
import com.smartstudy.ai.ui.components.CircleIconButton
import com.smartstudy.ai.ui.components.Panel
import com.smartstudy.ai.ui.components.Pill
import com.smartstudy.ai.ui.theme.StudyTheme
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun OnboardingScreen(vm: OnboardingViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            if (s.step > 0) CircleIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", vm::back) else Spacer(Modifier.size(44.dp))
            Text("Step ${s.step + 1} of ${OnboardingState.STEP_COUNT}", style = MaterialTheme.typography.bodySmall, color = StudyTheme.colors.muted)
            if (s.step > 0) TextButton(onClick = vm::next) { Text("Skip", fontWeight = FontWeight.SemiBold) } else Spacer(Modifier.width(56.dp))
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(OnboardingState.STEP_COUNT) { i ->
                Box(Modifier.weight(1f).height(4.dp).clip(CircleShape)
                    .background(if (i <= s.step) MaterialTheme.colorScheme.primary else StudyTheme.colors.border))
            }
        }
        Spacer(Modifier.height(22.dp))

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            when (s.step) {
                0 -> ProfileStep(s, vm)
                1 -> AcademicStep(s, vm)
                2 -> ModulesStep(s, vm)
                3 -> MaterialsStep(s, vm)
                4 -> PastPapersStep()
                5 -> RhythmStep(s, vm)
                6 -> TargetStep(s, vm)
                7 -> HoursStep(s, vm)
                8 -> FloatingStep(s, vm)
            }
            s.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }

        Button(
            onClick = vm::next,
            enabled = !s.saving,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp),
        ) { Text(if (s.saving) "Saving…" else if (s.isLast) "Start learning" else "Continue", fontSize = 16.sp) }
    }
}

@Composable
private fun StepTitle(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp, lineHeight = 32.sp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = StudyTheme.colors.muted)
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp))
}

@Composable
private fun ProfileStep(s: OnboardingState, vm: OnboardingViewModel) {
    StepTitle("Welcome to SmartStudy AI", "Learn a little every day from your own notes. What should we call you?")
    Field("Your name", s.name, { v -> vm.update { it.copy(name = v) } })
}

@Composable
private fun AcademicStep(s: OnboardingState, vm: OnboardingViewModel) {
    StepTitle("Where do you study?", "This organises your modules. You can change it later.")
    Field("University", s.university, { v -> vm.update { it.copy(university = v) } })
    Field("Faculty", s.faculty, { v -> vm.update { it.copy(faculty = v) } })
    Field("Programme", s.programme, { v -> vm.update { it.copy(programme = v) } })
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Field("Year", s.academicYear, { v -> vm.update { it.copy(academicYear = v) } }, Modifier.weight(1f))
        Field("Semester", s.semester, { v -> vm.update { it.copy(semester = v) } }, Modifier.weight(1f))
    }
}

@Composable
private fun ModulesStep(s: OnboardingState, vm: OnboardingViewModel) {
    StepTitle("Add your modules", "Mark programming modules so your daily challenge includes more coding questions.")
    s.modules.forEach { m ->
        Panel(padding = 12.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${m.code} · ${m.name}", style = MaterialTheme.typography.titleMedium)
                    if (m.isProgramming) Text("Programming module", style = MaterialTheme.typography.bodySmall, color = StudyTheme.colors.accentSoft)
                }
                IconButton(onClick = { vm.removeModule(m.code) }) { Icon(Icons.Outlined.Close, "Remove ${m.code}") }
            }
        }
    }
    Panel {
        Field("Code, e.g. PRM 212", s.draftCode, { v -> vm.update { it.copy(draftCode = v) } })
        Field("Module name", s.draftName, { v -> vm.update { it.copy(draftName = v) } })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Programming module", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(s.draftProgramming, { v -> vm.update { it.copy(draftProgramming = v) } })
        }
        OutlinedButton(onClick = vm::addDraftModule, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(6.dp)); Text("Add module")
        }
    }
}

@Composable
private fun MaterialsStep(s: OnboardingState, vm: OnboardingViewModel) {
    StepTitle("Your lecture materials", "Right after setup, open a module in My Modules and upload PDF, PowerPoint, Word, text or photos of handwritten notes. Cards are made from them automatically. You can also try a sample module now.")
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Add the sample module", style = MaterialTheme.typography.titleMedium)
                Text("12 learning cards and 14 practice questions, labelled \"Sample\". Delete it any time.",
                    style = MaterialTheme.typography.bodySmall, color = StudyTheme.colors.muted)
            }
            Switch(s.loadSample, { v -> vm.update { it.copy(loadSample = v) } })
        }
    }
}

@Composable
private fun PastPapersStep() {
    StepTitle("Past exam papers", "Past papers and marking guides become your daily exam questions. Upload them in each module under \"Past papers\" and \"Marking guides\".")
    Panel {
        Text("Why past papers matter", style = MaterialTheme.typography.titleMedium)
        Text("Your daily challenge always prefers real past-paper questions. AI practice questions only fill gaps, and they are always labelled.",
            style = MaterialTheme.typography.bodySmall, color = StudyTheme.colors.muted)
    }
}

@Composable
private fun Stepper(value: String, hint: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        CircleIconButton(Icons.Outlined.Remove, "Fewer", onMinus)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.displaySmall.copy(fontSize = 44.sp, lineHeight = 48.sp))
            Text(hint, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = StudyTheme.colors.muted)
        }
        CircleIconButton(Icons.Outlined.Add, "More", onPlus)
    }
}

@Composable
private fun RhythmStep(s: OnboardingState, vm: OnboardingViewModel) {
    var permissionAsked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permissionAsked = true }
    val count = s.settings.notificationsPerDay

    StepTitle("How often should we teach you?", "Short cards from your own notes arrive through the day. Each takes under a minute.")
    Panel(corner = 20.dp, padding = 18.dp) {
        Text("Learning moments per day", style = MaterialTheme.typography.bodySmall, color = StudyTheme.colors.muted)
        Stepper(count.toString(), if (count in 8..12) "recommended" else "per day",
            onMinus = { vm.updateSettings { it.copy(notificationsPerDay = (count - 1).coerceAtLeast(LearningWindow.MIN_PER_DAY)) } },
            onPlus = { vm.updateSettings { it.copy(notificationsPerDay = (count + 1).coerceAtMost(LearningWindow.MAX_PER_DAY)) } })
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Morning", "Midday", "Afternoon", "Evening").forEach {
                Pill(it, StudyTheme.colors.accentTint, StudyTheme.colors.accentSoft, Modifier.weight(1f))
            }
        }
    }
    if (Build.VERSION.SDK_INT >= 33) {
        Panel {
            Text("Allow notifications", style = MaterialTheme.typography.titleMedium)
            Text("Cards arrive as notifications, so Android needs your permission.", style = MaterialTheme.typography.bodySmall, color = StudyTheme.colors.muted)
            OutlinedButton(onClick = { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }, enabled = !permissionAsked) {
                Text(if (permissionAsked) "Done" else "Allow notifications")
            }
        }
    }
    Text("Android may deliver cards a few minutes late to save battery.", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = StudyTheme.colors.muted)
}

@Composable
private fun TargetStep(s: OnboardingState, vm: OnboardingViewModel) {
    val target = s.settings.dailyQuestionTarget
    StepTitle("Your daily exam challenge", "Every day you get at least ${DailyChallengeComposer.MINIMUM_DAILY_QUESTIONS} exam questions, one at a time. You can ask for more.")
    Panel(corner = 20.dp, padding = 18.dp) {
        Text("Questions per day", style = MaterialTheme.typography.bodySmall, color = StudyTheme.colors.muted)
        Stepper(target.toString(), if (target == DailyChallengeComposer.MINIMUM_DAILY_QUESTIONS) "minimum" else "per day",
            onMinus = { vm.updateSettings { it.copy(dailyQuestionTarget = (target - 1).coerceAtLeast(DailyChallengeComposer.MINIMUM_DAILY_QUESTIONS)) } },
            onPlus = { vm.updateSettings { it.copy(dailyQuestionTarget = (target + 1).coerceAtMost(30)) } })
        Text("About ${target * 90 / 60} minutes a day.", style = MaterialTheme.typography.bodySmall, color = StudyTheme.colors.muted)
    }
}

@Composable
private fun HoursStep(s: OnboardingState, vm: OnboardingViewModel) {
    StepTitle("When can we reach you?", "Cards only arrive in your active hours, and never in quiet hours.")
    Panel(corner = 20.dp, padding = 0.dp) {
        TimeRow("Active from", s.settings.activeStart, { vm.shiftTime(TimeField.ACTIVE_START, -30) }, { vm.shiftTime(TimeField.ACTIVE_START, 30) })
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        TimeRow("Active until", s.settings.activeEnd, { vm.shiftTime(TimeField.ACTIVE_END, -30) }, { vm.shiftTime(TimeField.ACTIVE_END, 30) })
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        TimeRow("Quiet from", s.settings.quietStart, { vm.shiftTime(TimeField.QUIET_START, -30) }, { vm.shiftTime(TimeField.QUIET_START, 30) })
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        TimeRow("Quiet until", s.settings.quietEnd, { vm.shiftTime(TimeField.QUIET_END, -30) }, { vm.shiftTime(TimeField.QUIET_END, 30) })
    }
    Text("Cards also pause during calls, video meetings, navigation and Do Not Disturb.",
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = StudyTheme.colors.muted)
}

@Composable
private fun TimeRow(label: String, time: LocalTime, earlier: () -> Unit, later: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.bodyMedium)
        IconButton(onClick = earlier) { Icon(Icons.Outlined.Remove, "$label earlier") }
        Text(time.format(TIME), style = MaterialTheme.typography.titleMedium, color = StudyTheme.colors.accentSoft)
        IconButton(onClick = later) { Icon(Icons.Outlined.Add, "$label later") }
    }
}

@Composable
private fun FloatingStep(s: OnboardingState, vm: OnboardingViewModel) {
    val context = LocalContext.current
    StepTitle("Floating cards (optional)", "A small card can float over other apps for a quick question. It is off unless you turn it on, and one tap closes it.")
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Show floating cards", style = MaterialTheme.typography.titleMedium)
                Text("Needs the \"Display over other apps\" permission.", style = MaterialTheme.typography.bodySmall, color = StudyTheme.colors.muted)
            }
            Switch(s.settings.floatingCardsEnabled, { on ->
                vm.updateSettings { it.copy(floatingCardsEnabled = on) }
                if (on && !Settings.canDrawOverlays(context)) {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            })
        }
    }
}
