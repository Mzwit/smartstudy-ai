package com.smartstudy.ai.domain

import com.smartstudy.ai.domain.code.AutoIndent
import com.smartstudy.ai.domain.code.CodeHighlighter
import com.smartstudy.ai.domain.code.TokenKind
import com.smartstudy.ai.domain.retrieval.Passage
import com.smartstudy.ai.domain.retrieval.PassageRetriever
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RetrievalAndCodeTest {
    private val pages = listOf(
        Passage("p1", "Lecture 4", 12, "Polymorphism lets objects of different classes respond to the same method call."),
        Passage("p2", "Lecture 4", 13, "Inheritance allows a subclass to reuse fields and methods of a superclass."),
        Passage("p3", "Lecture 6", 8, "DHCP automatically assigns IP addresses to devices on a network."),
    )

    @Test fun findsMostRelevantPage() {
        val hits = PassageRetriever(pages).search("why did I get polymorphism wrong?")
        assertEquals("p1", hits.first().passage.pageId)
    }

    @Test fun stemsPlurals() {
        val hits = PassageRetriever(pages).search("ip address of a device")
        assertEquals("p3", hits.first().passage.pageId)
    }

    @Test fun noMatchGivesNothing() {
        assertTrue(PassageRetriever(pages).search("photosynthesis chlorophyll").isEmpty())
    }

    @Test fun splitsLongPagesForPreciseCitations() {
        val long = Passage("p9", "Notes", 1, (1..40).joinToString(" ") { "Sentence number $it talks about queues." })
        assertTrue(PassageRetriever.split(long).size > 1)
    }

    @Test fun highlightsCppTokens() {
        val code = "#include <iostream>\nint main() { // start\n  cout << \"hi\" << 42; return 0; }"
        val kinds = CodeHighlighter.tokenize(code, "C++").map { code.substring(it.start, it.end) to it.kind }.toMap()
        assertEquals(TokenKind.PREPROCESSOR, kinds["#include <iostream>"])
        assertEquals(TokenKind.TYPE, kinds["int"])
        assertEquals(TokenKind.COMMENT, kinds["// start"])
        assertEquals(TokenKind.STRING, kinds["\"hi\""])
        assertEquals(TokenKind.NUMBER, kinds["42"])
        assertEquals(TokenKind.KEYWORD, kinds["return"])
    }

    @Test fun pythonHashIsComment() {
        val t = CodeHighlighter.tokenize("x = 1 # note", "Python")
        assertTrue(t.any { it.kind == TokenKind.COMMENT })
    }

    @Test fun unterminatedStringDoesNotCrash() {
        CodeHighlighter.tokenize("cout << \"oops\nnext line", "C++")
    }

    @Test fun indentsAfterBraceAndPythonColon() {
        assertEquals("\n        ", AutoIndent.newlineInsert("int main() {\n    if (x) {", "C++"))
        assertEquals("\n    ", AutoIndent.newlineInsert("def f(n):", "Python"))
        assertEquals("\n    ", AutoIndent.newlineInsert("x = 1\n    y = 2", "Python"))
    }
}
