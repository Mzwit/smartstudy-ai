package com.smartstudy.ai.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartstudy.ai.domain.model.ContentOrigin
import com.smartstudy.ai.domain.model.MemoryStatus
import com.smartstudy.ai.ui.theme.Palette
import com.smartstudy.ai.ui.theme.StudyTheme

/** Bordered surface used for every card in the design. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    corner: Dp = 18.dp,
    padding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(corner)
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
    if (onClick != null) {
        Surface(onClick = onClick, modifier = modifier.border(1.dp, StudyTheme.colors.border, shape), shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainer, content = body)
    } else {
        Surface(modifier = modifier.border(1.dp, StudyTheme.colors.border, shape), shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainer, content = body)
    }
}

@Composable
fun Pill(text: String, background: Color, content: Color, modifier: Modifier = Modifier, bold: Boolean = true) {
    Text(
        text, color = content, fontSize = 12.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(background).padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/** Labels where a card or question came from; AI and sample content are always marked. */
@Composable
fun SourcePill(origin: ContentOrigin, label: String?) {
    val c = StudyTheme.colors
    when (origin) {
        ContentOrigin.AI_GENERATED -> Pill("AI-generated", c.warningTint, c.warning)
        ContentOrigin.SAMPLE -> Pill("Sample content", MaterialTheme.colorScheme.surfaceContainerHigh, c.soft, bold = false)
        else -> label?.let { Pill(it, MaterialTheme.colorScheme.surfaceContainerHigh, c.soft, bold = false) }
    }
}

@Composable
fun StatusPill(status: MemoryStatus) {
    val c = StudyTheme.colors
    when (status) {
        MemoryStatus.NEW -> Pill("New", c.accentTint, c.accentSoft)
        MemoryStatus.LEARNING -> Pill("Learning", c.accentTint, c.accentSoft)
        MemoryStatus.UNDERSTOOD -> Pill("Understood", c.successTint, c.success)
        MemoryStatus.NEEDS_REVISION -> Pill("Needs revision", c.warningTint, c.warning)
        MemoryStatus.MASTERED -> Pill("Mastered", c.successTint, c.success)
    }
}

@Composable
fun ProgressRing(
    fraction: Float,
    label: String,
    description: String,
    size: Dp = 84.dp,
    stroke: Dp = 9.dp,
    color: Color = Palette.BlueSoft,
    track: Color = Color(0xFF33477A),
) {
    Box(Modifier.size(size).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val s = stroke.toPx()
            val arcSize = Size(this.size.width - s, this.size.height - s)
            val topLeft = Offset(s / 2, s / 2)
            drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(s))
            drawArc(color, -90f, 360f * fraction.coerceIn(0f, 1f), false, topLeft, arcSize, style = Stroke(s, cap = StrokeCap.Round))
        }
        Text(label, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 19.sp))
    }
}

@Composable
fun Meter(fraction: Float, color: Color = MaterialTheme.colorScheme.primary, height: Dp = 6.dp, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(height).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(height).clip(CircleShape).background(color))
    }
}

@Composable
fun SectionHeader(title: String, trailing: String? = null, onTrailing: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (trailing != null) {
            if (onTrailing != null) {
                androidx.compose.material3.TextButton(onClick = onTrailing) { Text(trailing, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold) }
            } else {
                Text(trailing, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = StudyTheme.colors.muted)
            }
        }
    }
}

@Composable
fun ModuleBadge(code: String, colorIndex: Int, size: Dp = 40.dp) {
    val (tint, ink) = Palette.moduleColors[colorIndex.mod(Palette.moduleColors.size)]
    Box(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(tint), contentAlignment = Alignment.Center) {
        Text(code.take(3).uppercase(), color = ink, fontSize = if (size < 36.dp) 10.sp else 12.sp, fontWeight = FontWeight.Bold)
    }
}

/** 44dp round outlined icon button from the top bars. */
@Composable
fun CircleIconButton(icon: ImageVector, description: String, onClick: () -> Unit, tint: Color = MaterialTheme.colorScheme.onSurface) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(44.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, StudyTheme.colors.border, CircleShape),
    ) { Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(20.dp)) }
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Panel(modifier, corner = 16.dp, padding = 14.dp) {
        Text(label, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = StudyTheme.colors.muted)
        Text(value, style = MaterialTheme.typography.headlineSmall)
    }
}

/** Centred message for an empty list, with an honest next step. */
@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = StudyTheme.colors.muted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        action?.invoke()
    }
}
