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
import androidx.compose.runtime.getValue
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

    /** Only these open on a tap; anything else (javascript:, intent:, file:) stays text. */
    fun safe(url: String) = Regex("^(https?://|mailto:)[^\\s]+$", RegexOption.IGNORE_CASE).matches(url)

    /** At most this much is read as Markdown; the rest is shown as it came. */
    const val MAX_PARSED = 20_000

    /** For each position, the first index at or after it where [hit] is true (text.length when none). Linear. */
    private fun next(text: String, hit: (Int) -> Boolean): IntArray {
        val out = IntArray(text.length + 2) { text.length }
        for (i in text.length - 1 downTo 0) out[i] = if (hit(i)) i else out[i + 1]
        return out
    }

    /**
     * Inline Markdown by a hand scanner, linear in the length: every closing mark is looked up in tables built once
     * from the right, so a reply full of unclosed «*» costs no more than a plain one.
     */
    fun spans(text: String): List<Span> {
        val n = text.length
        fun at(i: Int, s: String) = text.startsWith(s, i)
        val star = next(text) { text[it] == '*' }
        val under = next(text) { text[it] == '_' }
        val tick = next(text) { text[it] == '`' }
        val dStar = next(text) { at(it, "**") }
        val dUnder = next(text) { at(it, "__") }
        val bracket = next(text) { text[it] == ']' }
        val paren = next(text) { text[it] == ')' }
        val space = next(text) { text[it].isWhitespace() }
        val stop = next(text) { text[it].isWhitespace() || text[it] in ")]>" }
        val out = mutableListOf<Span>()
        val plain = StringBuilder()
        fun emit(span: Span) { if (plain.isNotEmpty()) { out += Plain(plain.toString()); plain.clear() }; out += span }
        fun word(i: Int) = i in 0 until n && text[i].isLetterOrDigit()
        /** «[text](url)» from [open] (the «[»): the end, the text and the address, or null. */
        fun link(open: Int): Triple<Int, String, String>? {
            val close = bracket[open + 1]
            if (close >= n - 1 || text[close + 1] != '(') return null
            val end = paren[close + 2]
            if (end >= n || space[close + 2] < end) return null
            return Triple(end + 1, text.substring(open + 1, close), text.substring(close + 2, end))
        }
        var i = 0
        while (i < n) {
            val c = text[i]
            var to = -1
            when {
                c == '!' && at(i, "![") -> link(i + 1)?.let { (end, alt, _) -> emit(Plain("[imagen: ${alt.ifBlank { "sin descripción" }}]")); to = end }
                c == '[' -> link(i)?.let { (end, label, url) ->
                    if (label.isNotEmpty() && url.isNotEmpty()) { emit(if (safe(url)) Link(label, url) else Plain("$label ($url)")); to = end }
                }
                at(i, "**") -> dStar[i + 2].takeIf { it < n && it > i + 2 }?.let { emit(Bold(text.substring(i + 2, it))); to = it + 2 }
                at(i, "__") -> dUnder[i + 2].takeIf { it < n && it > i + 2 }?.let { emit(Bold(text.substring(i + 2, it))); to = it + 2 }
                c == '`' -> tick[i + 1].takeIf { it < n && it > i + 1 }?.let { emit(Mono(text.substring(i + 1, it))); to = it + 1 }
                c == '*' && i + 1 < n && !text[i + 1].isWhitespace() && text[i + 1] != '*' && !word(i - 1) ->
                    star[i + 1].takeIf { it < n && !text[it - 1].isWhitespace() && !word(it + 1) }
                        ?.let { emit(Italic(text.substring(i + 1, it))); to = it + 1 }
                c == '_' && i + 1 < n && !text[i + 1].isWhitespace() && text[i + 1] != '_' && !word(i - 1) ->
                    under[i + 1].takeIf { it < n && !text[it - 1].isWhitespace() && !word(it + 1) }
                        ?.let { emit(Italic(text.substring(i + 1, it))); to = it + 1 }
                c == 'h' && !word(i - 1) && (at(i, "https://") || at(i, "http://")) -> stop[i].let { end ->
                    if (end > i + 8) { val url = text.substring(i, end); emit(Link(url, url)); to = end }
                }
            }
            if (to > i) i = to else { plain.append(c); i++ }
        }
        if (plain.isNotEmpty()) out += Plain(plain.toString())
        return out
    }

    /** A block and its inline pieces, ready to draw. */
    data class Parsed(val block: Block, val spans: List<Span>)

    /** The whole reply, capped at [MAX_PARSED] (what is past it stays plain text). Run it off the main thread. */
    fun parse(text: String): List<Parsed> {
        val head = text.take(MAX_PARSED)
        val parsed = blocks(head).map { b ->
            Parsed(b, when (b) {
                is Heading -> spans(b.text); is Paragraph -> spans(b.text); is Item -> spans(b.text); is Quote -> spans(b.text)
                is Code, Rule -> emptyList()
            })
        }
        return if (text.length > MAX_PARSED) parsed + Parsed(Paragraph(""), listOf(Plain(text.substring(MAX_PARSED)))) else parsed
    }
}

private fun annotated(spans: List<MarkdownRules.Span>, ink: Color): AnnotatedString = buildAnnotatedString {
    val linkStyle = TextLinkStyles(SpanStyle(color = HubColors.Gold, textDecoration = TextDecoration.Underline))
    for (s in spans) when (s) {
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
    // Parsed off the main thread; until then (a moment) the reply shows as plain text.
    val parsed by androidx.compose.runtime.produceState<List<MarkdownRules.Parsed>?>(null, text) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { MarkdownRules.parse(text) }
    }
    val list = parsed ?: return Text(text, modifier, color = color, fontSize = 16.sp, lineHeight = 24.sp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((b, spans) in list) when (b) {
            is MarkdownRules.Heading -> Text(annotated(spans, color), color = color, fontWeight = FontWeight.SemiBold,
                fontSize = when (b.level) { 1 -> 22.sp; 2 -> 19.sp; else -> 17.sp }, lineHeight = 28.sp)
            is MarkdownRules.Paragraph -> Text(annotated(spans, color), color = color, fontSize = 16.sp, lineHeight = 24.sp)
            is MarkdownRules.Item -> Row(Modifier.padding(start = (12 * b.depth).dp)) {
                Text(b.marker, Modifier.width(22.dp), color = color, fontSize = 16.sp, lineHeight = 24.sp)
                Text(annotated(spans, color), color = color, fontSize = 16.sp, lineHeight = 24.sp)
            }
            is MarkdownRules.Quote -> Row {
                androidx.compose.foundation.layout.Box(Modifier.width(3.dp).height(24.dp).background(HubColors.Line))
                Text(annotated(spans, color), Modifier.padding(start = 10.dp), color = HubColors.Muted, fontSize = 16.sp, lineHeight = 24.sp)
            }
            is MarkdownRules.Code -> Text(b.text, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(HubColors.Raised)
                .horizontalScroll(rememberScrollState()).padding(12.dp), color = color, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            MarkdownRules.Rule -> androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(1.dp).background(HubColors.Line))
        }
    }
}
