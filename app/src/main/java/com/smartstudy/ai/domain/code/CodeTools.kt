package com.smartstudy.ai.domain.code

enum class TokenKind { KEYWORD, TYPE, STRING, NUMBER, COMMENT, PREPROCESSOR }

data class CodeToken(val start: Int, val end: Int, val kind: TokenKind)

/**
 * Small lexer for syntax colouring in the answer editor. It never fails on bad code: anything
 * it does not recognise is left uncoloured.
 */
object CodeHighlighter {
    private val KEYWORDS = mapOf(
        "C++" to "if else for while do return break continue switch case default class struct public private protected new delete using namespace const static void true false nullptr template typename try catch throw",
        "Java" to "if else for while do return break continue switch case default class interface extends implements public private protected new static final void true false null try catch finally throw throws import package this super",
        "Kotlin" to "if else for while do return break continue when class interface object fun val var true false null try catch finally throw import package this super is in as override open private public internal",
        "Python" to "if elif else for while return break continue def class import from as with try except finally raise True False None and or not in is lambda pass yield global",
        "JavaScript" to "if else for while do return break continue switch case default class function const let var new true false null undefined try catch finally throw import export this await async of in",
        "SQL" to "select from where insert into values update set delete create table drop alter join inner left right on group by order having and or not null primary key foreign references as distinct count sum avg min max limit",
        "C#" to "if else for while do return break continue switch case default class public private protected new static void true false null using namespace try catch throw",
    ).mapValues { it.value.split(' ').toSet() }

    private val TYPES = setOf("int", "long", "double", "float", "char", "bool", "boolean", "string", "String", "Int", "Double", "Boolean", "byte", "short", "auto", "List", "Map", "var")

    fun tokenize(code: String, language: String?): List<CodeToken> {
        val lang = language ?: "C++"
        val keywords = KEYWORDS[lang] ?: KEYWORDS.getValue("C++")
        val sql = lang == "SQL"
        val hashComment = lang == "Python"
        val out = mutableListOf<CodeToken>()
        var i = 0
        while (i < code.length) {
            val c = code[i]
            when {
                // Comments
                (!hashComment && c == '/' && code.startsWith("//", i)) || (hashComment && c == '#') || (sql && code.startsWith("--", i)) -> {
                    val end = code.indexOf('\n', i).let { if (it < 0) code.length else it }
                    out += CodeToken(i, end, TokenKind.COMMENT); i = end
                }
                !hashComment && code.startsWith("/*", i) -> {
                    val end = code.indexOf("*/", i + 2).let { if (it < 0) code.length else it + 2 }
                    out += CodeToken(i, end, TokenKind.COMMENT); i = end
                }
                c == '#' && (lang == "C++" || lang == "C#") -> {
                    val end = code.indexOf('\n', i).let { if (it < 0) code.length else it }
                    out += CodeToken(i, end, TokenKind.PREPROCESSOR); i = end
                }
                c == '"' || c == '\'' || c == '`' -> {
                    var j = i + 1
                    while (j < code.length && code[j] != c && code[j] != '\n') { if (code[j] == '\\') j++; j++ }
                    val end = (j + 1).coerceAtMost(code.length)
                    out += CodeToken(i, end, TokenKind.STRING); i = end
                }
                c.isDigit() -> {
                    var j = i
                    while (j < code.length && (code[j].isLetterOrDigit() || code[j] == '.')) j++
                    out += CodeToken(i, j, TokenKind.NUMBER); i = j
                }
                c.isLetter() || c == '_' -> {
                    var j = i
                    while (j < code.length && (code[j].isLetterOrDigit() || code[j] == '_')) j++
                    val word = code.substring(i, j)
                    val kw = if (sql) word.lowercase() in keywords else word in keywords
                    when {
                        kw -> out += CodeToken(i, j, TokenKind.KEYWORD)
                        word in TYPES -> out += CodeToken(i, j, TokenKind.TYPE)
                    }
                    i = j
                }
                else -> i++
            }
        }
        return out
    }
}

object AutoIndent {
    const val UNIT = "    "

    /**
     * Called when the student types Enter: returns the text to insert so the new line keeps the
     * current indent, one level deeper after '{', '(' or a Python ':'.
     */
    fun newlineInsert(textBeforeCursor: String, language: String?): String {
        val line = textBeforeCursor.substringAfterLast('\n')
        val indent = line.takeWhile { it == ' ' || it == '\t' }
        val trimmed = line.trimEnd()
        val deeper = trimmed.endsWith("{") || trimmed.endsWith("(") || (language == "Python" && trimmed.endsWith(":"))
        return "\n" + indent + if (deeper) UNIT else ""
    }

    /** Typing '}' on a blank indented line removes one level, so braces line up. */
    fun closingBraceAdjust(textBeforeCursor: String): Int {
        val line = textBeforeCursor.substringAfterLast('\n')
        return if (line.isNotEmpty() && line.isBlank() && line.length >= UNIT.length) UNIT.length else 0
    }
}
