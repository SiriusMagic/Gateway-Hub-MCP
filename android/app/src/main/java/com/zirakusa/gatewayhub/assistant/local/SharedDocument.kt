package com.zirakusa.gatewayhub.assistant.local

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract

/**
 * One small text file at the top of the shared folder («Descargas/model/»), read and written through the folder's grant.
 * Writing goes to «name.part» first and then replaces the file, so a cut write never leaves a half file behind.
 */
internal class SharedDocument(private val resolver: ContentResolver, private val name: String, private val mime: String) {
    fun read(tree: Uri, maxChars: Int): String? = runCatching {
        val document = find(tree, name) ?: return null
        resolver.openInputStream(document)?.use { stream ->
            val reader = stream.reader(Charsets.UTF_8)
            val buffer = CharArray(maxChars + 1)
            var total = 0
            while (total < buffer.size) { val n = reader.read(buffer, total, buffer.size - total); if (n < 0) break; total += n }
            if (total > maxChars) null else String(buffer, 0, total)
        }
    }.getOrNull()

    fun write(tree: Uri, text: String): Boolean = runCatching {
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        find(tree, "$name.part")?.let { DocumentsContract.deleteDocument(resolver, it) }
        val part = DocumentsContract.createDocument(resolver, root, mime, "$name.part") ?: return false
        try {
            (resolver.openOutputStream(part, "wt") ?: return false).use { it.write(text.toByteArray()) }
            find(tree, name)?.let { DocumentsContract.deleteDocument(resolver, it) }
            DocumentsContract.renameDocument(resolver, part, name) != null
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, part) }
            throw e
        }
    }.getOrDefault(false)

    private fun find(tree: Uri, wanted: String): Uri? {
        val root = DocumentsContract.getTreeDocumentId(tree)
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, root), columns, null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == wanted) return@use DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
            null
        }
    }
}
