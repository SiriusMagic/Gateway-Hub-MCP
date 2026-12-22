package com.zirakusa.gatewayhub.assistant.attach

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The files waiting under the chat box until «Enviar». They are read once, off the main thread, through the document
 * the person picked or shared (the system's file picker or «Compartir»: no storage permission), and kept only in memory.
 */
class AttachTray {
    val items = mutableStateListOf<Attachment>()
    /** Why the last file was not added (null: it was). */
    var refused by mutableStateOf<AttachRules.Refusal?>(null)
        private set

    /** Files being read now: they hold their place, so five quick picks never make six. */
    private var reading = 0

    /**
     * Reads [uri] off the main thread (the size cap applies while streaming) and adds it here. Only a `content://` the
     * person picked or shared, never one of Arka's own ([AttachRules.acceptable]).
     */
    fun add(resolver: ContentResolver, uri: Uri, scope: CoroutineScope, ownPackage: String) {
        refused = null
        if (!AttachRules.acceptable(uri.scheme, uri.authority, ownPackage)) { refused = AttachRules.Refusal.UNSUPPORTED; return }
        if (items.size + reading >= AttachRules.MAX_FILES) { refused = AttachRules.Refusal.TOO_MANY; return }
        reading++
        scope.launch {
            val (item, why) = try { withContext(Dispatchers.IO) { read(resolver, uri, items.size + reading - 1) } } finally { reading-- }
            if (item != null && items.size < AttachRules.MAX_FILES) items += item else refused = why ?: AttachRules.Refusal.TOO_MANY
        }
    }

    private fun read(resolver: ContentResolver, uri: Uri, count: Int): Pair<Attachment?, AttachRules.Refusal?> {
        val (rawName, size) = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) to (if (c.isNull(1)) -1L else c.getLong(1)) else null
            }
        }.getOrNull() ?: (uri.lastPathSegment to -1L)
        val name = AttachRules.safeName(rawName)
        val kind = AttachRules.kind(runCatching { resolver.getType(uri) }.getOrNull(), name)
        AttachRules.refuse(count, kind, size)?.let { return null to it }
        val limit = if (kind == AttachKind.IMAGE) AttachRules.MAX_IMAGE_BYTES else AttachRules.MAX_TEXT_BYTES
        val bytes = runCatching { resolver.openInputStream(uri)?.use { read(it, limit) } }.getOrNull()
        return when {
            bytes == null -> null to AttachRules.Refusal.UNSUPPORTED
            bytes.isEmpty() -> null to AttachRules.Refusal.EMPTY
            bytes.size > limit -> null to AttachRules.Refusal.TOO_BIG
            kind == AttachKind.IMAGE -> Attachment(name, kind, bytes.size.toLong(), bytes = bytes) to null
            else -> Attachment(name, kind, bytes.size.toLong(), text = bytes.toString(Charsets.UTF_8)) to null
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
