package com.zirakusa.gatewayhub.assistant.attach

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.ByteArrayOutputStream

/**
 * The files waiting under the chat box until «Enviar». They are read once, through the document the person picked or
 * shared (the system's file picker or «Compartir»: no storage permission), and kept only in memory.
 */
class AttachTray {
    val items = mutableStateListOf<Attachment>()
    /** Why the last file was not added (null: it was). */
    var refused by mutableStateOf<AttachRules.Refusal?>(null)
        private set

    fun add(resolver: ContentResolver, uri: Uri) {
        refused = null
        val (rawName, size) = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) to (if (c.isNull(1)) -1L else c.getLong(1)) else null
            }
        }.getOrNull() ?: (uri.lastPathSegment to -1L)
        val name = AttachRules.safeName(rawName)
        val kind = AttachRules.kind(runCatching { resolver.getType(uri) }.getOrNull(), name)
        AttachRules.refuse(items.size, kind, size)?.let { refused = it; return }
        val limit = if (kind == AttachKind.IMAGE) AttachRules.MAX_IMAGE_BYTES else AttachRules.MAX_TEXT_BYTES
        val bytes = runCatching { resolver.openInputStream(uri)?.use { read(it, limit) } }.getOrNull()
        when {
            bytes == null -> refused = AttachRules.Refusal.UNSUPPORTED
            bytes.isEmpty() -> refused = AttachRules.Refusal.EMPTY
            bytes.size > limit -> refused = AttachRules.Refusal.TOO_BIG
            kind == AttachKind.IMAGE -> items += Attachment(name, kind, bytes.size.toLong(), bytes = bytes)
            else -> items += Attachment(name, kind, bytes.size.toLong(), text = bytes.toString(Charsets.UTF_8))
        }
    }

    fun remove(item: Attachment) { items.remove(item) }

    /** Everything waiting, emptying the tray. */
    fun take(): List<Attachment> = items.toList().also { items.clear(); refused = null }

    /** At most [limit] + 1 bytes (so a file that is too big is noticed without reading all of it). */
    private fun read(input: java.io.InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16_384)
        while (out.size() <= limit) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}
