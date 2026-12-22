package com.smartstudy.ai.domain

import com.smartstudy.ai.domain.slides.SlideBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SlideBuilderTest {
    private val notes = """
        INTRODUCTION TO MIDDLEWARE
        Middleware is software that lies between the operating system and the applications running on it, enabling communication and data management for distributed applications. It is sometimes described as "software glue" because it connects different software components.
        Types of Middleware
        Message-oriented middleware supports the sending and receiving of messages between distributed systems. Remote Procedure Call middleware allows a program to call a procedure on another computer as if it were local. Object request brokers allow objects to communicate across a network. Database middleware provides a standard way to access databases. Transaction monitors coordinate transactions across systems. Web middleware connects web servers to applications.

        Advantages of middleware
        - Reduces the complexity of developing distributed applications
        - Supports heterogeneous systems
        - Improves scalability and reliability
    """.trimIndent()

    @Test fun headingsBecomeSlidesWithShortBullets() {
        val slides = SlideBuilder.build(listOf(1 to notes))
        assertEquals(listOf("Introduction to Middleware", "Types of Middleware", "Types of Middleware", "Advantages of middleware"), slides.map { it.title })
        assertTrue(slides.all { it.bullets.size in 1..SlideBuilder.MAX_BULLETS })
        assertTrue(slides.flatMap { it.bullets }.all { it.split(' ').size <= SlideBuilder.MAX_WORDS + 1 })
        assertEquals(listOf("Middleware"), slides[0].terms)
        assertEquals(3, slides.last().bullets.size)
        assertEquals(2, slides[1].parts)
    }

    @Test fun shortensLongSentencesAtAClause() {
        val s = SlideBuilder.shorten("Middleware is software that lies between the operating system and the applications running on it, enabling communication and data management for distributed applications across many organisations.")
        assertEquals("Middleware is software that lies between the operating system and the applications running on it", s)
    }

    @Test fun badTermsAreLeftOut() {
        val slides = SlideBuilder.build(listOf(1 to "Inheritance\nThe class that inherits is called the subclass. Inheritance is a mechanism where a class acquires the fields of another class."))
        assertFalse(slides.flatMap { it.terms }.any { it.contains("that") })
        assertTrue("Inheritance" in slides.flatMap { it.terms })
    }

    @Test fun lessonPartsGetTheirPagesSlides() {
        val slides = SlideBuilder.build(listOf(1 to "Sockets\nA socket is an endpoint for data.", 2 to "Ports\nA port is a number that identifies a service."))
        assertEquals(listOf("Ports"), SlideBuilder.forPages(slides, listOf(2)).map { it.title })
    }
}
