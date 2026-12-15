package com.smartstudy.ai.domain

import com.smartstudy.ai.domain.extraction.ExtractedPage
import com.smartstudy.ai.domain.extraction.ExtractionException
import com.smartstudy.ai.domain.extraction.FileCheck
import com.smartstudy.ai.domain.extraction.FileTypeDetector
import com.smartstudy.ai.domain.extraction.OoxmlTextExtractor
import com.smartstudy.ai.domain.extraction.RuleBasedConceptExtractor
import com.smartstudy.ai.domain.extraction.StudyFileType
import com.smartstudy.ai.domain.model.CardKind
import com.smartstudy.ai.domain.model.QuestionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExtractionTest {
    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> entries.forEach { (n, c) -> z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry() } }
        return out.toByteArray()
    }

    @Test fun readsPptxSlidesInNumericOrder() {
        val slide = { t: String -> """<p:sld><p:txBody><a:p><a:r><a:t>$t</a:t></a:r></a:p><a:p><a:r><a:t>Second &amp; line</a:t></a:r></a:p></p:txBody></p:sld>""" }
        val bytes = zip("ppt/slides/slide10.xml" to slide("Ten"), "ppt/slides/slide2.xml" to slide("Two"), "ppt/presentation.xml" to "<x/>")
        val pages = OoxmlTextExtractor.extractPptx(ByteArrayInputStream(bytes))
        assertEquals(listOf(2, 10), pages.map { it.number })
        assertEquals("Two\nSecond & line", pages[0].text)
    }

    @Test fun readsDocxParagraphsAndPageBreaks() {
        val doc = """<w:document><w:body><w:p><w:r><w:t>Intro to OOP</w:t></w:r></w:p><w:p><w:r><w:t xml:space="preserve">Encapsulation </w:t></w:r><w:r><w:t>hides data.</w:t></w:r></w:p><w:p><w:r><w:br w:type="page"/></w:r></w:p><w:p><w:r><w:t>Page two</w:t></w:r></w:p></w:body></w:document>"""
        val pages = OoxmlTextExtractor.extractDocx(ByteArrayInputStream(zip("word/document.xml" to doc)))
        assertEquals(2, pages.size)
        assertTrue(pages[0].text.contains("Encapsulation hides data."))
        assertEquals("Page two", pages[1].text)
    }

    @Test(expected = ExtractionException::class)
    fun rejectsZipWithoutDocument() {
        OoxmlTextExtractor.extractDocx(ByteArrayInputStream(zip("hello.txt" to "hi")))
    }

    @Test fun detectsTypesFromBytesNotNames() {
        fun check(head: ByteArray, names: List<String> = emptyList()) = FileTypeDetector.check("x", 100, head) { names }
        assertEquals(FileCheck.Accepted(StudyFileType.PDF), check("%PDF-1.7".toByteArray()))
        assertEquals(FileCheck.Accepted(StudyFileType.PPTX), check(byteArrayOf(0x50, 0x4B, 0x03, 0x04), listOf("ppt/slides/slide1.xml")))
        assertEquals(FileCheck.Accepted(StudyFileType.TEXT), check("Lecture notes: café".toByteArray()))
        assertTrue(check(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte())) is FileCheck.Rejected)
        assertTrue(check(byteArrayOf(0, 1, 2, 3, 0)) is FileCheck.Rejected)
        assertTrue(FileTypeDetector.check("big.pdf", 30L * 1024 * 1024, "%PDF".toByteArray()) { emptyList() } is FileCheck.Rejected)
    }

    private val lecture = listOf(
        ExtractedPage(1, """
            Object-Oriented Programming
            Encapsulation is the bundling of data with the methods that operate on that data.
            Polymorphism refers to the ability of objects of different classes to respond to the same message.
            It is very useful in practice.
            • Inheritance: a mechanism where a class acquires the fields and methods of another class.
        """.trimIndent()),
        ExtractedPage(2, """
            Networking Basics
            DHCP is a protocol that automatically assigns IP addresses to devices on a network.
            Advantages of DHCP
            • Less manual configuration
            • Fewer address conflicts
            Throughput = data transferred / time taken
        """.trimIndent()),
    )

    @Test fun findsDefinitionsWithPages() {
        val r = RuleBasedConceptExtractor.extract(lecture)
        val terms = r.definitions.associate { it.term to it.page }
        assertEquals(1, terms["Encapsulation"])
        assertEquals(1, terms["Polymorphism"])
        assertEquals(1, terms["Inheritance"])
        assertEquals(2, terms["DHCP"])
        assertNull(terms["It"])
        assertEquals(listOf("Object-Oriented Programming", "Networking Basics"), r.topics.map { it.name })
    }

    @Test fun makesCardsAndQuestions() {
        val r = RuleBasedConceptExtractor.extract(lecture)
        assertTrue(r.cards.any { it.kind == CardKind.ADVANTAGES && it.answer.contains("Fewer address conflicts") })
        assertTrue(r.cards.any { it.kind == CardKind.FORMULA && it.question.contains("Throughput") })
        val def = r.cards.first { it.question == "What is DHCP?" }
        assertEquals(2, def.page)
        assertTrue(r.questions.count { it.type == QuestionType.DEFINITION } >= 4)
        val mcq = r.questions.filter { it.type == QuestionType.MULTIPLE_CHOICE }
        assertTrue(mcq.isNotEmpty())
        mcq.forEach { q -> assertEquals(q.expectedAnswer, q.options[q.correctOption!!]); assertEquals(4, q.options.size) }
    }

    @Test fun rejectsPronounSentences() {
        assertNull(RuleBasedConceptExtractor.definitionIn("It is a common mistake to forget the semicolon."))
        assertNotNull(RuleBasedConceptExtractor.definitionIn("A process is a program in execution."))
    }
}
