package com.smartstudy.ai.ui.engage

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartstudy.ai.domain.slides.Slide
import com.smartstudy.ai.ui.theme.StudyTheme
import kotlinx.coroutines.launch

private val SlideTop = Color(0xFF16306A)
private val SlideBottom = Color(0xFF121A2B)
private val Accent = Color(0xFF60A5FA)
private val TermBg = Color(0xFF1E3A6E)
private val TermFg = Color(0xFF93C5FD)

/** One presentation slide: title, numbered key points (terms in bold) and key-term chips. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SlideCard(slide: Slide, modifier: Modifier = Modifier, index: Int? = null, total: Int? = null, sourceLabel: String = "page") {
    Column(
        modifier.fillMaxWidth().heightIn(min = 320.dp)
            .background(Brush.verticalGradient(listOf(SlideTop, SlideBottom)), RoundedCornerShape(22.dp))
            .border(1.dp, Color(0xFF2A4A8C), RoundedCornerShape(22.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 4.dp, height = 26.dp).background(Accent, RoundedCornerShape(2.dp)))
            Text(
                slide.title + if (slide.parts > 1) "  (${slide.part}/${slide.parts})" else "",
                Modifier.padding(start = 10.dp).weight(1f), color = Color.White, fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
            )
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            slide.bullets.forEachIndexed { i, b ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(24.dp).background(Color(0x333B82F6), CircleShape), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", color = TermFg, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(highlight(b, slide.terms), color = Color(0xFFE6EBF5), fontSize = 16.sp, lineHeight = 23.sp, modifier = Modifier.weight(1f))
                }
            }
        }
        if (slide.terms.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                slide.terms.forEach { t ->
                    Text(t, color = TermFg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.background(TermBg, RoundedCornerShape(999.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("From $sourceLabel ${slide.page}", color = Color(0xFF6B7A99), fontSize = 11.sp)
            if (index != null && total != null) Text("${index + 1} / $total", color = Color(0xFF6B7A99), fontSize = 11.sp)
        }
    }
}

/** Key terms in bold blue inside a bullet. */
private fun highlight(text: String, terms: List<String>): AnnotatedString = buildAnnotatedString {
    append(text)
    terms.filter { it.length >= 2 }.forEach { term ->
        Regex("(?i)\\b" + Regex.escape(term) + "\\b").findAll(text).forEach { m ->
            addStyle(SpanStyle(color = TermFg, fontWeight = FontWeight.Bold), m.range.first, m.range.last + 1)
        }
    }
}

/** Swipeable deck of slides with previous/next and a position bar, like presenting a PowerPoint. */
@Composable
fun SlideDeck(slides: List<Slide>, modifier: Modifier = Modifier, startAt: Int = 0, sourceLabel: String = "page", onSlide: (Int) -> Unit = {}) {
    if (slides.isEmpty()) return
    val pager = rememberPagerState(initialPage = startAt.coerceIn(0, slides.lastIndex)) { slides.size }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager.currentPage) { onSlide(pager.currentPage) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), pageSpacing = 12.dp) { i ->
            SlideCard(slides[i], Modifier.fillMaxSize(), i, slides.size, sourceLabel)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, enabled = pager.currentPage > 0) { Text("‹ Previous") }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
                // Position dots; long decks show a counter instead.
                if (slides.size <= 12) slides.indices.forEach { i ->
                    Box(Modifier.padding(2.dp).size(if (i == pager.currentPage) 8.dp else 6.dp)
                        .background(if (i == pager.currentPage) Accent else StudyTheme.colors.border, CircleShape))
                } else Text("${pager.currentPage + 1} of ${slides.size}", fontSize = 12.sp, color = StudyTheme.colors.muted)
            }
            TextButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, enabled = pager.currentPage < slides.lastIndex) { Text("Next ›") }
        }
    }
}

/** The slide the tutor is on, following the spoken sentence; [caption] is the sentence being said. */
@Composable
fun LessonSlide(slides: List<Slide>, piece: Int, pieces: Int, caption: String?, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (slides.isNotEmpty()) {
            val i = if (pieces <= 0 || piece < 0) 0 else (piece * slides.size / pieces).coerceIn(0, slides.lastIndex)
            SlideCard(slides[i], Modifier.weight(1f, fill = false), i, slides.size)
        }
        caption?.takeIf { it.isNotBlank() }?.let {
            Text("“$it”", fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(14.dp)).padding(12.dp))
        }
    }
}
