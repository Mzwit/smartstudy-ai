package com.smartstudy.ai.domain

import com.smartstudy.ai.domain.extraction.ExtractedPage
import com.smartstudy.ai.domain.model.QuestionType
import com.smartstudy.ai.domain.papers.PastPaperParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PastPaperParserTest {
    private val paper = listOf(
        ExtractedPage(1, """
            UNIVERSITY OF EXAMPLE
            BSc Information Technology — Final Examination, November 2024
            Object-Oriented Programming     Total marks: 100
            QUESTION 1
            (a) Define polymorphism. [2 marks]
            (b) Compare method overloading and method overriding. [6 marks]
            (c) Write a Java program that reads two integers and prints the larger one. [10 marks]
            Hint: e.g. use Scanner for input.
        """.trimIndent()),
        ExtractedPage(2, """
            QUESTION 2
            Which of the following is not a pillar of OOP? [1 mark]
            A. Encapsulation
            B. Inheritance
            C. Compilation
            D. Polymorphism
            QUESTION 3
            (a) Find the error in the following code and correct it:
            for (int i = 0; i <= arr.length; i++) sum += arr[i]; (4 marks)
            (b) A small company wants to store customer orders. Explain how you would design the database. [8 marks]
            (c) Write an SQL query to list all customers from Mbabane. [3 marks]
        """.trimIndent()),
    )

    @Test fun readsHeaderInfo() {
        val p = PastPaperParser.parse(paper)
        assertEquals(2024, p.info.year)
        assertEquals("November", p.info.session)
        assertEquals(100, p.info.totalMarks)
    }

    @Test fun splitsQuestionsAndParts() {
        val qs = PastPaperParser.parse(paper).questions
        assertEquals(listOf("1a", "1b", "1c", "2", "3a", "3b", "3c"), qs.map { it.key })
        assertEquals(listOf(2, 6, 10, 1, 4, 8, 3), qs.map { it.marks })
        assertEquals(2, qs.first { it.key == "2" }.page)
        assertTrue("e.g. line stays inside 1c", qs.first { it.key == "1c" }.text.contains("Scanner"))
    }

    @Test fun classifiesTypesAndLanguages() {
        val byKey = PastPaperParser.parse(paper).questions.associateBy { it.key }
        assertEquals(QuestionType.DEFINITION, byKey.getValue("1a").type)
        assertEquals(QuestionType.COMPARE, byKey.getValue("1b").type)
        assertEquals(QuestionType.PROGRAMMING, byKey.getValue("1c").type)
        assertEquals("Java", byKey.getValue("1c").language)
        assertEquals(QuestionType.MULTIPLE_CHOICE, byKey.getValue("2").type)
        assertEquals(4, byKey.getValue("2").options.size)
        assertEquals(QuestionType.CODE_DEBUGGING, byKey.getValue("3a").type)
        assertEquals(QuestionType.SCENARIO, byKey.getValue("3b").type)
        assertEquals(QuestionType.SQL_QUERY, byKey.getValue("3c").type)
        assertEquals(1, byKey.getValue("1a").difficulty)
    }

    @Test fun matchesMarkingGuideByNumberAndPart() {
        val questions = PastPaperParser.parse(paper).questions
        val guide = PastPaperParser.parse(listOf(ExtractedPage(1, """
            MARKING GUIDE
            QUESTION 1
            (a) Objects of different classes respond to the same call in their own way. (2)
            (b) Overloading: same name, different parameters. Overriding: subclass replaces method.
            QUESTION 2
            C. Compilation
        """.trimIndent()))).questions
        val matched = PastPaperParser.matchGuide(questions, guide)
        assertTrue(matched.getValue("1a").startsWith("Objects of different classes"))
        assertTrue(matched.getValue("1b").contains("Overriding"))
        assertTrue(matched.getValue("2").contains("Compilation"))
        assertTrue("1c has no guide answer", "1c" !in matched)
    }
}
