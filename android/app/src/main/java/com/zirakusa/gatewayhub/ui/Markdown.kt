package com.zirakusa.gatewayhub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A small Markdown reader for the models' replies: headings, lists, quotes, rules, code blocks and inline bold, italic,
 * code and links. Nothing is fetched: an image becomes «[imagen: …]», and a link shows its address next to its text and
 * opens only when tapped (http, https or mailto). Pure.
 */
object MarkdownRules {
    sealed interface Block
    data class Heading(val level: Int, val text: String) : Block
    data class Paragraph(val text: String) : Block
    data class Item(val marker: String, val text: String, val depth: Int) : Block
    data class Quote(val text: String) : Block
    data class Code(val text: String) : Block
    object Rule : Block

    sealed interface Span
    data class Plain(val text: String) : Span
    data class Bold(val text: String) : Span
    data class Italic(val text: String) : Span
    data class Mono(val text: String) : Span
    data class Link(val text: String, val url: String) : Span

    fun blocks(text: String): List<Block> {
        val out = mutableListOf<Block>()
        val para = StringBuilder()
        fun flush() { if (para.isNotBlank()) out += Paragraph(para.toString().trim()); para.clear() }
        val lines = text.replace("\r\n", "\n").lines()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val t = line.trim()
            when {
                t.startsWith("```") -> {
                    flush()
                    val code = StringBuilder()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith("```")) { code.appendLine(lines[i]); i++ }
                    out += Code(code.toString().trimEnd('\n'))
                }
                t.isEmpty() -> flush()
                Regex("^#{1,6} ").containsMatchIn(t) -> { flush(); out += Heading(t.takeWhile { it == '#' }.length, t.dropWhile { it == '#' }.trim()) }
                Regex("^(-{3,}|\\*{3,}|_{3,})$").matches(t) -> { flush(); out += Rule }
                t.startsWith(">") -> { flush(); out += Quote(t.removePrefix(">").trim()) }
                Regex("^([-*+]|\\d{1,3}[.)]) ").containsMatchIn(t) -> {
                    flush()
                    val marker = t.substringBefore(' ')
                    out += Item(if (marker[0].isDigit()) marker else "•", t.substringAfter(' ').trim(), (line.length - line.trimStart().length) / 2)
                }
                else -> { if (para.isNotEmpty()) para.append(' '); para.append(t) }
            }
            i++
        }
        flush()
        return out
    }

    private val inline = Regex("!\\[([^\\]]*)]\\(([^)\\s]*)\\)|\\[([^\\]]+)]\\(([^)\\s]+)\\)|\\*\\*(.+?)\\*\\*|__(.+?)__|`([^`]+)`|" +
        "(?<![\\w*])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![\\w*])|(?<!\\w)_(?!\\s)(.+?)(?<!\\s)_(?!\\w)|(https?://[^\\s)\\]>]+)")

    /** Only these open on a tap; anything else (javascript:, intent:, file:) stays text. */
    fun safe(url: String) = Regex("^(https?://|mailto:)[^\\s]+$", RegexOption.IGNORE_CASE).matches(url)

    fun spans(text: String): List<Span> {
        val out = mutableListOf<Span>()
        var at = 0
        for (m in inline.findAll(text)) {
            if (m.range.first > at) out += Plain(text.substring(at, m.range.first))
            val g = m.groupValues
            out += when {
                m.value.startsWith("![") -> Plain("[imagen: ${g[1].ifBlank { "sin descripción" }}]")
                g[3].isNotEmpty() -> if (safe(g[4])) Link(g[3], g[4]) else Plain("${g[3]} (${g[4]})")
                g[5].isNotEmpty() -> Bold(g[5])
                g[6].isNotEmpty() -> Bold(g[6])
                g[7].isNotEmpty() -> Mono(g[7])
                g[8].isNotEmpty() -> Italic(g[8])
                g[9].isNotEmpty() -> Italic(g[9])
                else -> Link(g[10], g[10])
            }
            at = m.range.last + 1
        }
        if (at < text.length) out += Plain(text.substring(at))
        return out
    }
}

private fun annotated(text: String, ink: Color): AnnotatedString = buildAnnotatedString {
    val linkStyle = TextLinkStyles(SpanStyle(color = HubColors.Gold, textDecoration = TextDecoration.Underline))
    for (s in MarkdownRules.spans(text)) when (s) {
        is MarkdownRules.Plain -> append(s.text)
        is MarkdownRules.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(s.text) }
        is MarkdownRules.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(s.text) }
        is MarkdownRules.Mono -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = HubColors.Raised)) { append(s.text) }
        is MarkdownRules.Link -> {
            withLink(LinkAnnotation.Url(s.url, linkStyle)) { append(s.text) }
            // The address is always visible, so the person sees where a tap goes.
            if (s.text != s.url) withStyle(SpanStyle(color = ink.copy(alpha = 0.6f), fontSize = 13.sp)) { append(" (${s.url})") }
        }
    }
}

/** A reply in Markdown, in PocketPal's chat style. */
@Composable fun MarkdownText(text: String, modifier: Modifier = Modifier, color: Color = HubColors.Text) {
    val blocks = remember(text) { MarkdownRules.blocks(text) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (b in blocks) when (b) {
            is MarkdownRules.Heading -> Text(annotated(b.text, color), color = color, fontWeight = FontWeight.SemiBold,
                fontSize = when (b.level) { 1 -> 22.sp; 2 -> 19.sp; else -> 17.sp }, lineHeight = 28.sp)
            is MarkdownRules.Paragraph -> Text(annotated(b.text, color), color = color, fontSize = 16.sp, lineHeight = 24.sp)
            is MarkdownRules.Item -> Row(Modifier.padding(start = (12 * b.depth).dp)) {
                Text(b.marker, Modifier.width(22.dp), color = color, fontSize = 16.sp, lineHeight = 24.sp)
                Text(annotated(b.text, color), color = color, fontSize = 16.sp, lineHeight = 24.sp)
            }
            is MarkdownRules.Quote -> Row {
                androidx.compose.foundation.layout.Box(Modifier.width(3.dp).height(24.dp).background(HubColors.Line))
                Text(annotated(b.text, color), Modifier.padding(start = 10.dp), color = HubColors.Muted, fontSize = 16.sp, lineHeight = 24.sp)
            }
            is MarkdownRules.Code -> Text(b.text, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(HubColors.Raised)
                .horizontalScroll(rememberScrollState()).padding(12.dp), color = color, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            MarkdownRules.Rule -> androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(1.dp).background(HubColors.Line))
        }
    }
}
