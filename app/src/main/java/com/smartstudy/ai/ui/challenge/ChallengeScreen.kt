package com.smartstudy.ai.ui.challenge

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.smartstudy.ai.domain.code.AutoIndent
import com.smartstudy.ai.domain.code.CodeHighlighter
import com.smartstudy.ai.domain.code.TokenKind
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartstudy.ai.domain.evaluation.Evaluation
import com.smartstudy.ai.domain.model.ChallengeItemStatus
import com.smartstudy.ai.domain.model.ChallengeQuestion
import com.smartstudy.ai.domain.model.QuestionType
import com.smartstudy.ai.domain.model.SelfMark
import com.smartstudy.ai.domain.model.TodayChallenge
import com.smartstudy.ai.ui.components.EmptyState
import com.smartstudy.ai.ui.components.Panel
import com.smartstudy.ai.ui.components.Pill
import com.smartstudy.ai.ui.components.SourcePill
import com.smartstudy.ai.ui.components.StatTile
import com.smartstudy.ai.ui.theme.Palette
import com.smartstudy.ai.ui.theme.StudyTheme
import kotlinx.coroutines.delay


@Composable
fun ChallengeScreen(onOpenSettings: () -> Unit = {}, vm: ChallengeViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val combo by vm.combo.collectAsStateWithLifecycle()
    val ch = s.challenge
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        s.banner?.let { Text(it, fontSize = 13.sp, color = StudyTheme.colors.soft) }
        com.smartstudy.ai.ui.engage.ComboChip(combo)
        when {
            s.loading -> Unit
            s.lastResult != null -> ChoiceResult(s.lastResult!!, onNext = vm::next)
            s.catchingUp && s.current != null -> {
                OutlinedButton(onClick = { vm.startCatchUp(false) }) { Text("Back to today") }
                QuestionView(ch, s.current!!, s.draft, vm, catchUpLeft = s.catchUp.size)
            }
            ch == null || ch.questions.isEmpty() -> {
                EmptyState(
                    "No questions yet",
                    "Upload past papers or lecture notes in My Modules, or make AI practice questions from your notes. " +
                        "The target stays at ${ch?.target ?: 10} questions a day.",
                ) {
                    Button(onClick = vm::generatePractice, enabled = !s.generating) { Text(if (s.generating) "Making questions…" else "Make AI practice questions") }
                    TextButton(onClick = onOpenSettings) { Text("Sign in for AI features") }
                }
            }
            s.current == null -> {
                val today = ch!! // non-null: the branch above handles a missing challenge
                Summary(today, s.sessionStartedAt)
                if (today.shortfall > 0) Button(onClick = vm::generatePractice, enabled = !s.generating) {
                    Text(if (s.generating) "Making questions…" else "Fill the gap with AI practice questions")
                }
                if (s.catchUp.isNotEmpty()) OutlinedButton(onClick = { vm.startCatchUp(true) }) { Text("Catch up: ${s.catchUp.size} from earlier days") }
            }
            else -> QuestionView(ch, s.current!!, s.draft, vm)
        }
    }
}

@Composable
private fun ProgressHeader(ch: TodayChallenge, current: ChallengeQuestion) {
    var elapsed by remember(current.id) { mutableLongStateOf(0L) }
    LaunchedEffect(current.id) { while (true) { delay(1000); elapsed++ } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Question ${current.position + 1} of ${ch.target}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("%02d:%02d".format(elapsed / 60, elapsed % 60), fontSize = 13.sp, color = StudyTheme.colors.muted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(ch.target) { i ->
                val q = ch.questions.getOrNull(i)
                val color = when {
                    q == null -> StudyTheme.colors.border
                    q.id == current.id -> Palette.Blue
                    q.status == ChallengeItemStatus.ANSWERED -> Palette.Green
                    q.status == ChallengeItemStatus.SKIPPED -> Palette.Amber
                    else -> StudyTheme.colors.border
                }
                Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(color))
            }
        }
        if (ch.shortfall > 0) {
            Text("Only ${ch.questions.size} of ${ch.target} questions available today. Add materials to fill the rest.",
                fontSize = 12.sp, color = StudyTheme.colors.warning)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.QuestionView(ch: TodayChallenge?, q: ChallengeQuestion, d: Draft, vm: ChallengeViewModel, catchUpLeft: Int = 0) {
    val c = StudyTheme.colors
    if (ch != null && catchUpLeft == 0) ProgressHeader(ch, q) else Text("Catch-up · $catchUpLeft left", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(typeLabel(q), c.accentTint, c.accentSoft)
            SourcePill(q.origin, q.sourceLabel)
            Pill(if (q.marks == 1) "1 mark" else "${q.marks} marks", MaterialTheme.colorScheme.surfaceContainerHigh, c.soft, bold = false)
        }
        Text(q.text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)

        when {
            q.options.isNotEmpty() -> q.options.forEachIndexed { i, opt ->
                Panel(corner = 14.dp, padding = 6.dp, onClick = { vm.select(i) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = d.selected == i, onClick = { vm.select(i) })
                        Text(opt, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            q.type in CODE_TYPES -> {
                CodeEditor(q.id, d.answer, vm::setAnswer, q.programmingLanguage, enabled = d.checked == null && d.aiMark == null)
                if (q.programmingLanguage != null && q.programmingLanguage != "SQL" && d.checked == null && d.aiMark == null) {
                    OutlinedButton(onClick = vm::run, enabled = !d.running && d.answer.isNotBlank()) { Text(if (d.running) "Running…" else "Run code") }
                }
                d.run?.let { RunOutput(it) }
            }
            else -> OutlinedTextField(
                d.answer, vm::setAnswer, enabled = d.checked == null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp), shape = RoundedCornerShape(14.dp),
                placeholder = { Text("Type your answer as you would in the exam") },
            )
        }

        d.notice?.let { Text(it, fontSize = 12.sp, color = c.warning) }
        d.checked?.let { TypedResult(q, it) }
        d.aiMark?.let { AiResult(q, it) }
    }

    when {
        d.aiMark != null -> Button(onClick = vm::acceptAiMark, enabled = !d.submitting, modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp)) { Text("Save and continue") }
        d.checked != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Compare with the model answer. How did you do?", fontSize = 13.sp, color = c.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MarkButton("Got it right", c.successTint, c.success, Modifier.weight(1f), !d.submitting) { vm.selfMark(SelfMark.CORRECT) }
                MarkButton("Partly", c.warningTint, c.warning, Modifier.weight(1f), !d.submitting) { vm.selfMark(SelfMark.PARTLY) }
                MarkButton("Got it wrong", c.dangerTint, c.danger, Modifier.weight(1f), !d.submitting) { vm.selfMark(SelfMark.WRONG) }
            }
        }
        else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = vm::skip, shape = RoundedCornerShape(14.dp), modifier = Modifier.height(52.dp)) { Text("Skip for now") }
            Button(
                onClick = vm::check, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).height(52.dp),
                enabled = !d.submitting && !d.marking && (if (q.options.isNotEmpty()) d.selected != null else d.answer.isNotBlank()),
            ) { Text(if (d.marking) "Marking…" else "Submit answer") }
        }
    }
}

@Composable
private fun CodeEditor(questionId: String, code: String, onChange: (String) -> Unit, language: String?, enabled: Boolean) {
    val c = StudyTheme.colors
    var value by remember(questionId) { mutableStateOf(TextFieldValue(code)) }
    val lines = value.text.count { it == '\n' } + 1
    val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 22.sp, color = c.soft)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF0E1626))
            .border(1.dp, c.border, RoundedCornerShape(16.dp)),
    ) {
        Text(
            when (language) { "C++" -> "main.cpp"; "Python" -> "main.py"; "Java" -> "Main.java"; "SQL" -> "query.sql"; "Kotlin" -> "main.kt"; "JavaScript" -> "main.js"; else -> "answer.txt" },
            fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = c.muted, modifier = Modifier.padding(12.dp),
        )
        Row(Modifier.fillMaxWidth().heightIn(min = 220.dp).padding(vertical = 8.dp)) {
            Text((1..maxOf(lines, 10)).joinToString("\n"), style = style.copy(color = Color(0xFF6B7A99)),
                modifier = Modifier.width(34.dp).padding(end = 10.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            BasicTextField(
                value,
                onValueChange = { next -> value = withAutoIndent(value, next, language); onChange(value.text) },
                enabled = enabled, textStyle = style, cursorBrush = SolidColor(Palette.BlueSoft),
                visualTransformation = SyntaxColours(language),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
                modifier = Modifier.weight(1f).padding(end = 12.dp).horizontalScroll(rememberScrollState()),
            )
        }
    }
}

/** Enter keeps the indent (one level deeper after "{" or a Python ":"); "}" on a blank line steps back. */
private fun withAutoIndent(old: TextFieldValue, next: TextFieldValue, language: String?): TextFieldValue {
    if (next.text.length != old.text.length + 1 || !next.selection.collapsed) return next
    val pos = next.selection.start
    val typed = next.text.getOrNull(pos - 1) ?: return next
    val before = next.text.substring(0, pos - 1)
    return when (typed) {
        '\n' -> {
            val insert = AutoIndent.newlineInsert(before, language)
            val text = before + insert + next.text.substring(pos)
            TextFieldValue(text, TextRange(before.length + insert.length))
        }
        '}' -> {
            val cut = AutoIndent.closingBraceAdjust(before)
            if (cut == 0) next else {
                val text = before.dropLast(cut) + "}" + next.text.substring(pos)
                TextFieldValue(text, TextRange(pos - cut))
            }
        }
        else -> next
    }
}

private class SyntaxColours(private val language: String?) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val styled = buildAnnotatedString {
            append(text.text)
            CodeHighlighter.tokenize(text.text, language).forEach { t ->
                val color = when (t.kind) {
                    TokenKind.KEYWORD -> Color(0xFFC084FC)
                    TokenKind.TYPE -> Color(0xFF60A5FA)
                    TokenKind.STRING -> Color(0xFF6EE7B7)
                    TokenKind.NUMBER -> Color(0xFFF9A8D4)
                    TokenKind.COMMENT -> Color(0xFF6B7A99)
                    TokenKind.PREPROCESSOR -> Color(0xFFC084FC)
                }
                addStyle(SpanStyle(color = color), t.start, t.end)
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }
}

@Composable
private fun RunOutput(r: com.smartstudy.ai.data.remote.RunResult) {
    val c = StudyTheme.colors
    Panel(corner = 14.dp) {
        Text(when {
            !r.compiled -> "Did not compile"
            r.timedOut -> "Stopped: took too long"
            r.exitCode == 0 -> "Ran successfully"
            else -> "Finished with exit code ${r.exitCode}"
        }, style = MaterialTheme.typography.titleMedium, color = if (r.compiled && r.exitCode == 0) c.success else c.warning)
        if (r.stdout.isNotBlank()) Text(r.stdout.take(2000), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        if (r.stderr.isNotBlank()) Text(r.stderr.take(2000), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = c.danger)
    }
}

@Composable
private fun AiResult(q: ChallengeQuestion, m: com.smartstudy.ai.data.remote.MarkResult) {
    val c = StudyTheme.colors
    Panel(corner = 16.dp) {
        Text("${fmt(m.marksAwarded)} / ${m.marksAvailable} marks", style = MaterialTheme.typography.titleMedium,
            color = if (m.isCorrect) c.success else c.warning)
        Text(m.feedback, fontSize = 14.sp, color = c.soft)
        m.rubricPoints.forEach { p -> Text("• ${p.point}: ${fmt(p.awarded)}/${fmt(p.max)}", fontSize = 13.sp, color = c.soft) }
        if (m.misconceptions.isNotEmpty()) {
            Text("To work on", fontSize = 12.sp, color = c.muted)
            m.misconceptions.forEach { Text("• $it", fontSize = 13.sp) }
        }
        Text("Marked by AI against ${if (q.expectedAnswer != null) "the marking guide" else "the question"}. Check it against your notes if unsure.",
            fontSize = 11.sp, color = c.muted)
    }
    m.improvedAnswer?.let { ans ->
        Panel(corner = 16.dp) {
            Text("Improved answer (AI)", fontSize = 12.sp, color = c.muted)
            Text(ans, fontFamily = if (q.type in CODE_TYPES) FontFamily.Monospace else FontFamily.Default, fontSize = 14.sp, lineHeight = 21.sp)
        }
    }
    m.similarQuestion?.let { Panel(corner = 16.dp) { Text("Try this next (AI)", fontSize = 12.sp, color = c.muted); Text(it, fontSize = 14.sp) } }
}

@Composable
private fun TypedResult(q: ChallengeQuestion, e: Evaluation) {
    val c = StudyTheme.colors
    Panel(corner = 16.dp) {
        Text("Estimated ${fmt(e.marksAwarded)} / ${e.marksAvailable} marks", style = MaterialTheme.typography.titleMedium)
        Text(e.feedback, fontSize = 13.sp, color = c.soft)
        Text("This estimate checks key terms only. Your own judgement decides the mark.", fontSize = 12.sp, color = c.muted)
    }
    q.expectedAnswer?.let { ans ->
        Panel(corner = 16.dp) {
            Text("Model answer", fontSize = 12.sp, color = c.muted)
            Text(ans, fontFamily = if (q.type in CODE_TYPES) FontFamily.Monospace else FontFamily.Default, fontSize = 14.sp, lineHeight = 21.sp)
        }
    }
}

@Composable
private fun ColumnScope.ChoiceResult(result: Pair<ChallengeQuestion, Evaluation>, onNext: () -> Unit) {
    val (q, e) = result
    val c = StudyTheme.colors
    Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(if (e.isCorrect) "Correct" else "Not quite", style = MaterialTheme.typography.headlineMedium,
            color = if (e.isCorrect) c.success else c.warning)
        Text(q.text, style = MaterialTheme.typography.bodyLarge)
        q.correctOptionIndex?.let { Panel { Text("Answer: ${q.options.getOrNull(it).orEmpty()}", style = MaterialTheme.typography.titleMedium) } }
        if (!e.isCorrect) Text("This question will come back soon for revision.", fontSize = 13.sp, color = c.muted)
    }
    Button(onClick = onNext, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)) { Text("Next question") }
}

@Composable
private fun ColumnScope.Summary(ch: TodayChallenge, startedAt: Long) {
    val accuracy = if (ch.answered == 0) 0 else ch.correct * 100 / ch.answered
    val minutes = ((System.currentTimeMillis() - startedAt) / 60_000).coerceAtLeast(1)
    val complete = ch.answered >= ch.target
    Text(if (complete) "Daily challenge complete" else "All available questions done", style = MaterialTheme.typography.headlineMedium)
    Text(
        if (complete) "Questions you missed will come back for revision. See you tomorrow."
        else "${ch.target - ch.answered} of today's ${ch.target} questions are still missing from your question bank.",
        color = StudyTheme.colors.muted, style = MaterialTheme.typography.bodyMedium,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile("Completed", "${ch.answered} / ${ch.target}", Modifier.weight(1f))
        StatTile("Accuracy", "$accuracy%", Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile("Marks", "${fmt(ch.marksAwarded)} / ${ch.marksAvailable}", Modifier.weight(1f))
        StatTile("This session", "$minutes min", Modifier.weight(1f))
    }
}

@Composable
private fun MarkButton(label: String, bg: Color, ink: Color, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.height(52.dp), shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = bg, contentColor = ink),
        border = BorderStroke(1.dp, ink.copy(alpha = 0.35f)),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp),
    ) { Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

private fun typeLabel(q: ChallengeQuestion): String {
    val base = q.type.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
    return q.programmingLanguage?.let { "$base · $it" } ?: base
}

private fun fmt(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else "%.1f".format(v)
