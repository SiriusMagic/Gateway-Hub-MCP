package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import com.zirakusa.gatewayhub.assistant.VoiceModelFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Voice models in the shared folder. Downloads and imports are written as «name.part», verified (size, pinned digest and
 * whisper.cpp layout) and only then renamed, so a half file never looks ready to Arka or to Arka Prueba.
 */
internal class FolderModels(private val context: Context) {
    private val resolver = context.contentResolver

    suspend fun download(
        tree: Uri, url: URL, name: String, size: Long, sha256: String, replace: Boolean,
        validate: (File) -> Boolean, onProgress: suspend (Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        modelTransfers.withLock { fetch(url) { write(tree, name, replace, validate) { copyVerified(it, this, size, sha256, size, onProgress) } } }
    }

    /** Copies a picked .bin into the folder (unless it already lives there with the same name and size). */
    suspend fun import(tree: Uri, source: Uri, existing: List<FolderVoice>, validate: (File) -> Boolean, onProgress: suspend (Float) -> Unit) =
        withContext(Dispatchers.IO) {
            modelTransfers.withLock {
                require(source.scheme == "content")
                val (name, size) = documentInfo(resolver, source) ?: throw ModelDownloadError.Format()
                if (!acceptsVoiceModel(name, size ?: VoiceModelFile.MIN_BYTES)) throw ModelDownloadError.Format()
                if (existing.any { it.name == name && it.size == size }) return@withLock
                val input = resolver.openInputStream(source) ?: throw IOException()
                input.use { stream ->
                    write(tree, name, replace = false, validate) {
                        copyVerified(stream, this, size, null, size ?: VoiceModelFile.MAX_BYTES, onProgress)
                    }
                }
            }
        }

    fun delete(document: String): Boolean =
        runCatching { DocumentsContract.deleteDocument(resolver, document.toUri()) }.getOrDefault(false)

    private suspend fun write(tree: Uri, name: String, replace: Boolean, validate: (File) -> Boolean, body: suspend java.io.OutputStream.() -> Unit) {
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        find(tree, "$name.part")?.let { DocumentsContract.deleteDocument(resolver, it) }
        val part = DocumentsContract.createDocument(resolver, root, "application/octet-stream", "$name.part")
            ?: throw ModelDownloadError.Storage()
        var done = false
        try {
            (resolver.openOutputStream(part, "w") ?: throw ModelDownloadError.Storage()).use { it.body() }
            val valid = resolver.openFileDescriptor(part, "r")?.use { validate(File("/proc/self/fd/${it.fd}")) } ?: false
            if (!valid) throw ModelDownloadError.Format()
            if (replace) find(tree, name)?.let { DocumentsContract.deleteDocument(resolver, it) }
            DocumentsContract.renameDocument(resolver, part, name) ?: throw IOException()
            done = true
        } finally {
            if (!done) runCatching { DocumentsContract.deleteDocument(resolver, part) }
        }
    }

    private fun find(tree: Uri, name: String): Uri? {
        val root = DocumentsContract.getTreeDocumentId(tree)
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, root), columns, null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == name) return@use DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
            null
        }
    }
}
