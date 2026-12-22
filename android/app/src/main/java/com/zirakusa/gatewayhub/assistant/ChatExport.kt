package com.zirakusa.gatewayhub.assistant

import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.zirakusa.gatewayhub.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A chat as text (to share or print) and its token use. Pure. */
internal object ChatExport {
    data class Line(val who: String, val text: String)

    const val MAX_SHARE = 100_000

    /** What goes to the share sheet: the chat, or its first [MAX_SHARE] characters with [note] at the end. */
    fun forSharing(text: String, note: String): Pair<String, Boolean> =
        if (text.length <= MAX_SHARE) text to false else (text.take(MAX_SHARE) + "\n\n" + note) to true

    fun text(title: String, lines: List<Line>) = "$title\n\n" + lines.joinToString("\n\n") { "${it.who}:\n${it.text}" }

    /**
     * Tokens this chat used: exact for the phone's model (its own count, prompt + answer per reply) and an estimate for
     * the API (about 4 characters a token, question and answer), which Arka doesn't get counted back.
     */
    data class Usage(val exact: Int, val estimated: Int)

    fun usage(turns: List<Turn>): Usage {
        var exact = 0; var estimated = 0
        for (t in turns) {
            val m = t.metrics
            when {
                m != null -> exact += m.promptTokens + m.tokens
                t.source == TurnSource.API -> estimated += (t.heard.length + t.reply.args.sumOf { it.length } + 3) / 4
            }
        }
        return Usage(exact, estimated)
    }
}

/** Writes [text] as an A4 PDF (pages broken by line) to [uri]; false when it couldn't. */
private fun writePdf(context: Context, uri: Uri, text: String): Boolean = runCatching {
    val doc = PdfDocument()
    try {
        val width = 595; val height = 842; val margin = 48
        val paint = TextPaint().apply { textSize = 11f; isAntiAlias = true }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width - 2 * margin).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        var line = 0; var page = 1
        while (line < layout.lineCount) {
            val p = doc.startPage(PdfDocument.PageInfo.Builder(width, height, page++).create())
            val top = layout.getLineTop(line)
            var last = line
            while (last < layout.lineCount && layout.getLineBottom(last) - top <= height - 2 * margin) last++
            p.canvas.save()
            p.canvas.translate(margin.toFloat(), (margin - top).toFloat())
            p.canvas.clipRect(0, top, width - 2 * margin, layout.getLineBottom(last - 1))
            layout.draw(p.canvas)
            p.canvas.restore()
            doc.finishPage(p)
            line = last
        }
        context.contentResolver.openOutputStream(uri)?.use { doc.writeTo(it) } ?: return false
        true
    } finally { doc.close() }
}.getOrDefault(false)

/** The chat's text, as the menu's export and share use it. */
@Composable internal fun chatText(state: AssistantState): String {
    val res = LocalResources.current
    val user = stringResource(R.string.chat_you)
    val title = stringResource(R.string.export_title, state.name.shown, java.time.LocalDate.now().toString())
    return ChatExport.text(title, state.turns.flatMap { listOf(ChatExport.Line(user, it.heard), ChatExport.Line(state.name.shown, Talk.text(it.reply, res))) })
}

/** «Exportar a PDF»: the system's «Guardar como» (the person chooses where); null with nothing to export. */
@Composable internal fun rememberExportPdf(state: AssistantState): (() -> Unit)? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val text = chatText(state)
    var pending by remember { mutableStateOf<String?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val body = pending; pending = null
        if (uri != null && body != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { writePdf(context, uri, body) }
            Toast.makeText(context, if (ok) R.string.chat_saved else R.string.chat_save_failed, Toast.LENGTH_SHORT).show()
        }
    }
    if (state.turns.isEmpty()) return null
    return { pending = text; create.launch("Chat-${state.name.shown}-${java.time.LocalDate.now()}.pdf") }
}

/** «Compartir chat»: Android's share sheet with the chat as text (the person picks the app); a long chat is cut, and says so. */
internal fun shareChat(context: Context, text: String) {
    val (body, cut) = ChatExport.forSharing(text, context.getString(R.string.export_cut, ChatExport.MAX_SHARE))
    if (cut) Toast.makeText(context, context.getString(R.string.export_cut, ChatExport.MAX_SHARE), Toast.LENGTH_LONG).show()
    runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), null)) }
}
