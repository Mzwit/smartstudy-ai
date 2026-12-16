package com.smartstudy.ai.domain

import com.smartstudy.ai.domain.extraction.ExtractedPage
import com.smartstudy.ai.domain.model.DocumentCategory
import com.smartstudy.ai.domain.model.QuestionType
import com.smartstudy.ai.domain.papers.PastPaperParser
import com.smartstudy.ai.domain.studyos.StudyOs
import com.smartstudy.ai.domain.studyos.StudyOsModule
import com.smartstudy.ai.domain.studyos.StudyOsPage
import com.smartstudy.ai.domain.studyos.StudyOsPaper
import com.smartstudy.ai.domain.studyos.StudyOsPart
import com.smartstudy.ai.domain.studyos.StudyOsQuestion
import com.smartstudy.ai.domain.studyos.StudyOsSalt
import com.smartstudy.ai.domain.studyos.StudyOsUnit
import com.smartstudy.ai.domain.studyos.WrongPasscodeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Uses a made-up StudyOS file encrypted here, the same way the website's build encrypts it. */
class StudyOsTest {
    private val b64 = Base64.getEncoder()

    private fun encrypt(key: ByteArray, plain: ByteArray): ByteArray {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return iv + c.doFinal(plain)
    }

    private fun fixture(passcode: String): Pair<StudyOsSalt, ByteArray> {
        val saltBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val shell = StudyOsSalt(b64.encodeToString(saltBytes), 1000, "")
        val key = StudyOs.deriveKey(passcode, shell)
        val salt = shell.copy(check = b64.encodeToString(encrypt(key, "studyos-ok".toByteArray())))
        val json = """
            {"modules":[{"code":"TST101","title":"Testing Software","short":"Testing","units":[
              {"id":"t-u1","num":1,"title":"Unit testing","source":"t.txt","pages":[
                {"n":1,"img":null,"heads":["1.1 Why test"],"text":"Unit testing is the practice of testing small parts of a program."},
                {"n":2,"img":null,"heads":[],"text":"  "}]},
              {"id":"t-p1","num":1,"kind":"reference","tag":"P1","label":"Book ch.1","title":"Reference chapter","source":"book","pages":[{"n":1,"img":null,"heads":[],"text":"Long book text."}]}]}],
             "papers":[{"id":"t-m","module":"TST101","title":"Main Examination — January 2025","year":"2024/25","instr":"Answer any FOUR questions · 3 hours · 100 marks","text":"","imgs":[],"mins":180,"answerAll":false,
               "qs":[{"n":1,"title":"Basics","parts":[{"label":"1a","text":"Define unit testing.","marks":2},{"label":"2","text":"Write a Python function that adds two numbers.","marks":5}],"needsCheck":false}]}]}
        """.trimIndent()
        return salt to encrypt(key, json.toByteArray())
    }

    @Test fun passcodeIsNormalisedLikeTheWebsite() {
        assertEquals("green-tree-1234", StudyOs.normalisePasscode("  Green Tree_1234 "))
        assertEquals("a-b", StudyOs.normalisePasscode("A–B"))
    }

    @Test fun opensWithTheRightPasscodeOnly() {
        val (salt, blob) = fixture("blue-river-42")
        val content = StudyOs.open(salt, blob, "Blue River 42")
        assertEquals("TST101", content.modules.single().code)
        assertEquals(2, content.modules.single().units.size)
        assertEquals(1, content.papers.size)
        var refused = false
        try { StudyOs.open(salt, blob, "wrong-pass") } catch (e: WrongPasscodeException) { refused = true }
        assertTrue(refused)
    }

    @Test fun parsesTheRealSaltFileShape() {
        val s = StudyOs.parseSalt("""{"salt": "AAAAAAAAAAAAAAAAAAAAAA==", "iter": 310000, "check": "abc="}""")
        assertEquals(310000, s.iter)
    }

    @Test fun mapsUnitsToDocuments() {
        val (salt, blob) = fixture("p")
        val m = StudyOs.open(salt, blob, "p").modules.single()
        val notes = m.units[0]; val book = m.units[1]
        assertEquals(1, StudyOs.pages(notes).size) // blank page dropped
        assertEquals("TST101 Unit 1 - Unit testing.txt", StudyOs.documentName(m, notes))
        assertEquals("TST101 Book ch.1 - Reference chapter.txt", StudyOs.documentName(m, book))
        assertEquals(DocumentCategory.LECTURE_MATERIAL, StudyOs.category(notes))
        assertEquals(DocumentCategory.STUDY_GUIDE, StudyOs.category(book))
        assertTrue(StudyOs.useAi(notes)); assertFalse(StudyOs.useAi(book))
        val overview = StudyOsUnit("o", 0, "Course overview", pages = listOf(StudyOsPage(1, "x")))
        assertEquals(DocumentCategory.COURSE_OUTLINE, StudyOs.category(overview))
        assertEquals("TST101 Overview - Course overview.txt", StudyOs.documentName(m, overview))
        val slides = StudyOsUnit("s", 3, "Cryptography (lecture slides)", kind = "slides")
        assertEquals("TST101 Unit 3 slides - Cryptography.txt", StudyOs.documentName(m, slides))
        assertTrue(StudyOs.isProgramming(StudyOsModule("CSC411", "Integrative Programming Technologies")))
    }

    @Test fun readsPaperYearsAndSessions() {
        fun p(title: String, year: String?) = StudyOsPaper("x", "M", title, year)
        assertEquals(2025, StudyOs.paperYear(p("Main Examination — January 2025", "2024/25"), 2000))
        assertEquals(2021, StudyOs.paperYear(p("Main Examination 2021", "2020/21"), 2000))
        assertEquals(2025, StudyOs.paperYear(p("Supplementary Examination", "2024/25"), 2000))
        assertEquals(2026, StudyOs.paperYear(p("Test 1 (IDE)", "Test"), 2026))
        assertEquals("Main Examination", StudyOs.paperSession(p("Main Examination — January 2025", null)))
        assertEquals("Test 2 — 26 October 2026", StudyOs.paperSession(p("Test 2 — 26 October 2026", null)))
        assertEquals(100, StudyOs.totalMarks(p("t", null).copy(instr = "Answer any FOUR questions · 3 hours · 100 marks")))
    }

    @Test fun usesTheCheckedQuestionList() {
        val paper = StudyOsPaper("x", "M", "Test", qs = listOf(StudyOsQuestion(1, "Basics", listOf(
            StudyOsPart("1a", "Define unit testing.", 2),
            StudyOsPart("2", "Write a Python function that adds two numbers.", 5),
            StudyOsPart("1.3", "Explain why tests should be fast.", 3)))))
        val qs = StudyOs.questions(paper)
        assertEquals(listOf("1a", "12", "13"), qs.map { it.key })
        assertEquals(QuestionType.DEFINITION, qs[0].type)
        assertEquals(QuestionType.PROGRAMMING, qs[1].type)
        assertEquals("Python", qs[1].language)
        assertEquals(5, qs[1].marks)
    }

    @Test fun fallsBackToTheParserForTextOnlyPapers() {
        val paper = StudyOsPaper("x", "M", "Main Examination — January 2025", text = """
            QUESTION ONE {25}: SOFTWARE ARCHITECTURE
            Discuss the different types of middleware? [25]
            QUESTION TWO {25}: WEB SERVICES
            a) Describe the Point-to-Point Messaging Domain. [6]
            b) What kinds of problems are solved by using JSON in middleware? [4]
        """.trimIndent())
        val qs = StudyOs.questions(paper)
        assertEquals(listOf("1", "2a", "2b"), qs.map { it.key })
        assertEquals(listOf(25, 6, 4), qs.map { it.marks })
        assertNotEquals(QuestionType.MATHEMATICAL, qs[2].type)
    }

    @Test fun parserReadsWordNumberedQuestions() {
        val r = PastPaperParser.parse(listOf(ExtractedPage(1, "Question Three: Define a socket. [2]")))
        assertEquals("3", r.questions.single().number)
    }
}
