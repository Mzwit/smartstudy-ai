package com.smartstudy.ai.ui.revision

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartstudy.ai.domain.model.Rating
import com.smartstudy.ai.domain.model.StudyCard
import com.smartstudy.ai.ui.components.CircleIconButton
import com.smartstudy.ai.ui.components.EmptyState
import com.smartstudy.ai.ui.components.Pill
import com.smartstudy.ai.ui.components.SourcePill
import com.smartstudy.ai.ui.components.StatusPill
import com.smartstudy.ai.ui.theme.StudyTheme

@Composable
fun RevisionScreen(onClose: () -> Unit, mode: String = "due", vm: RevisionViewModel = hiltViewModel()) {
    val heading = if (vm.bookmarksMode) "Bookmarked" else "Quick revision"
    val s by vm.state.collectAsStateWithLifecycle()
    var reporting by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            CircleIconButton(Icons.Outlined.Close, "Close revision", onClose)
            Text(
                if (s.finished) heading else "$heading · ${s.index + 1} of ${s.cards.size}",
                style = MaterialTheme.typography.bodySmall, color = StudyTheme.colors.muted,
            )
            val card = s.current
            if (card != null) {
                CircleIconButton(
                    if (card.bookmarked) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                    if (card.bookmarked) "Remove bookmark" else "Bookmark", vm::toggleBookmark,
                    tint = if (card.bookmarked) StudyTheme.colors.accentSoft else MaterialTheme.colorScheme.onSurface,
                )
            } else androidx.compose.foundation.layout.Spacer(Modifier.size(44.dp))
        }

        val card = s.current
        when {
            s.loading -> Unit
            card == null -> EmptyState(
                title = if (s.reviewed > 0) "Session complete" else if (vm.bookmarksMode) "No bookmarks yet" else "Nothing due right now",
                body = if (s.reviewed > 0) "You revised ${s.reviewed} cards. They will come back when you are about to forget them."
                else "New cards appear as you add modules and materials.",
                modifier = Modifier.weight(1f),
            ) { Button(onClick = onClose) { Text("Back to Home") } }
            else -> {
                CardBody(card, s.revealed, onReveal = vm::reveal, onReport = { reporting = true }, modifier = Modifier.weight(1f))
                if (s.revealed) RatingButtons(vm, showHints = card.status == com.smartstudy.ai.domain.model.MemoryStatus.NEW)
            }
        }
        s.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = StudyTheme.colors.muted) }
    }

    if (reporting) ReportDialog(onDismiss = { reporting = false }, onSend = { reporting = false; vm.report(it) })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardBody(card: StudyCard, revealed: Boolean, onReveal: () -> Unit, onReport: () -> Unit, modifier: Modifier) {
    val c = StudyTheme.colors
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, c.border, RoundedCornerShape(24.dp)).verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(card.moduleName, c.accentTint, Color(0xFFBFD3FF))
            SourcePill(card.origin, card.sourceLabel)
            StatusPill(card.status)
        }
        Text(card.kind.name.replace('_', ' '), style = MaterialTheme.typography.labelMedium, color = c.muted)
        Text(card.question, style = MaterialTheme.typography.displaySmall)

        if (!revealed) {
            Column(
                Modifier.fillMaxWidth().border(BorderStroke(1.dp, Color(0xFF2F3D5C)), RoundedCornerShape(16.dp)).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Icon(Icons.Outlined.Lightbulb, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(40.dp))
                Text("Think about your answer first.\nSay it out loud if you can.", textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium, color = c.soft)
                Button(onClick = onReveal, shape = RoundedCornerShape(14.dp)) { Text("Reveal answer", fontSize = 16.sp) }
            }
        } else {
            Text(highlight(card.answer, card.keyTerms), style = MaterialTheme.typography.bodyLarge)
            card.example?.let { ex ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF0E1626))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Example", fontSize = 12.sp, color = c.muted)
                    Text(ex, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 20.sp, color = c.soft)
                }
            }
            TextButton(onClick = onReport) {
                Text("Report incorrect content", color = c.muted, textDecoration = TextDecoration.Underline, fontSize = 13.sp)
            }
        }
    }
}

/** Bold blue for the exam terms the marker looks for. */
private fun highlight(text: String, terms: List<String>) = buildAnnotatedString {
    val ranges = terms.mapNotNull { t ->
        val i = text.indexOf(t, ignoreCase = true)
        if (i >= 0) i until i + t.length else null
    }.sortedBy { it.first }
    var pos = 0
    for (r in ranges) {
        if (r.first < pos) continue
        append(text.substring(pos, r.first))
        withStyle(SpanStyle(color = Color(0xFF93C5FD), fontWeight = FontWeight.SemiBold)) { append(text.substring(r.first, r.last + 1)) }
        pos = r.last + 1
    }
    append(text.substring(pos))
}

@Composable
private fun RatingButtons(vm: RevisionViewModel, showHints: Boolean) {
    fun hint(r: Rating) = if (showHints || r == Rating.AGAIN) vm.intervalLabel(r) else ""
    val c = StudyTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("How well did you know it?", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall, color = c.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RateButton("Again", hint(Rating.AGAIN), c.dangerTint, c.danger, Modifier.weight(1f)) { vm.rate(Rating.AGAIN) }
            RateButton("Difficult", hint(Rating.DIFFICULT), c.warningTint, c.warning, Modifier.weight(1f)) { vm.rate(Rating.DIFFICULT) }
            RateButton("Good", hint(Rating.GOOD), Color(0xFF15264A), Color(0xFFBFD3FF), Modifier.weight(1f)) { vm.rate(Rating.GOOD) }
            RateButton("Easy", hint(Rating.EASY), c.successTint, c.success, Modifier.weight(1f)) { vm.rate(Rating.EASY) }
        }
    }
}

@Composable
private fun RateButton(label: String, hint: String, bg: Color, ink: Color, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, modifier = modifier, shape = RoundedCornerShape(14.dp),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(containerColor = bg, contentColor = ink),
        border = BorderStroke(1.dp, ink.copy(alpha = 0.35f)),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 10.dp, horizontal = 2.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (hint.isNotEmpty()) Text(hint, fontSize = 11.sp)
        }
    }
}

@Composable
private fun ReportDialog(onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Report this card") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("What is wrong with it? The card is hidden from revision until it is fixed.")
                OutlinedTextField(note, { note = it }, placeholder = { Text("Optional note") })
            }
        },
        confirmButton = { TextButton(onClick = { onSend(note) }) { Text("Report") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
