package com.zirakusa.gatewayhub.assistant.local

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract

/** A Whisper .bin found in the shared folder, read where it is through its document (never copied). */
internal data class FolderVoice(val uri: String, val name: String, val size: Long)

/**
 * The shared model folder («Descargas/model/»): Arka and Arka Prueba read the same files, so nothing is downloaded twice.
 * [path] is what the person sees in the path field.
 */
internal data class ModelFolder(
    val name: String,
    val models: List<LinkedModel>,
    val voices: List<FolderVoice> = emptyList(),
    val path: String = "$name/",
    /** Cohere Transcribe's GGUF files (decoder and audio encoder), for dictation. */
    val speech: List<FolderVoice> = emptyList(),
    /** Vision projectors (mmproj-…gguf) for chat models that read images ([VisionFiles]). */
    val projectors: List<FolderVoice> = emptyList(),
)

/** Pure rules of the shared folder: how its path is written in Spanish. */
internal object SharedFolder {
    private const val EXTERNAL = "com.android.externalstorage.documents"
    private val spanish = mapOf(
        "Download" to "Descargas", "Documents" to "Documentos", "Music" to "Música",
        "Movies" to "Películas", "Pictures" to "Imágenes",
    )

    /** «primary:Download/model» → «Descargas/model/»; a memory card keeps its volume name; other providers show the name. */
    fun displayPath(authority: String?, treeDocumentId: String, name: String): String {
        if (authority != EXTERNAL || ':' !in treeDocumentId) return "${name.trim('/')}/"
        val volume = treeDocumentId.substringBefore(':')
        val parts = treeDocumentId.substringAfter(':').split('/').filter(String::isNotBlank).toMutableList()
        if (parts.isNotEmpty()) parts[0] = spanish[parts[0]] ?: parts[0]
        val root = if (volume == "primary") "" else "$volume/"
        return if (parts.isEmpty()) root.ifEmpty { "Almacenamiento interno/" } else root + parts.joinToString("/") + "/"
    }
}

private data class Row(val id: String, val name: String, val size: Long, val directory: Boolean)

private val rowColumns = arrayOf(
    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
    DocumentsContract.Document.COLUMN_SIZE,
    DocumentsContract.Document.COLUMN_MIME_TYPE,
)

private fun children(resolver: ContentResolver, tree: Uri, parent: String): List<Row> =
    requireNotNull(resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent), rowColumns, null, null, null))
        .use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(Row(cursor.getString(0), cursor.getString(1).orEmpty(), cursor.getLong(2),
                        cursor.getString(3) == DocumentsContract.Document.MIME_TYPE_DIR))
                }
            }
        }

/**
 * Reads the chosen directory through its Android tree grant, without moving its files: GGUF and Whisper files at the top,
 * Whisper files one level down (where people tend to unzip them).
 */
internal fun scanModelFolder(resolver: ContentResolver, tree: Uri): ModelFolder {
    val root = DocumentsContract.getTreeDocumentId(tree)
    val document = DocumentsContract.buildDocumentUriUsingTree(tree, root)
    val name = resolver.query(document, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: root.substringAfterLast(':').substringAfterLast('/')
    val models = mutableListOf<LinkedModel>()
    val voices = mutableListOf<FolderVoice>()
    val speech = mutableListOf<FolderVoice>()
    val projectors = mutableListOf<FolderVoice>()
    fun uri(row: Row) = DocumentsContract.buildDocumentUriUsingTree(tree, row.id).toString()
    fun voice(row: Row) {
        if (!row.directory && acceptsVoiceModel(row.name, row.size)) voices += FolderVoice(uri(row), row.name, row.size)
    }
    val top = children(resolver, tree, root)
    for (row in top) {
        if (row.directory) continue
        if (com.zirakusa.gatewayhub.assistant.CohereFiles.accepts(row.name, row.size)) { speech += FolderVoice(uri(row), row.name, row.size); continue }
        if (VisionFiles.isProjector(row.name, row.size)) { projectors += FolderVoice(uri(row), row.name, row.size); continue }
        if (LinkedModel.accepts(row.name, row.size) && standaloneGguf(row.name)) {
            models += LinkedModel(uri(row), row.name, row.size, Template.guess(row.name))
        } else voice(row)
    }
    for (directory in top.filter(Row::directory).take(MAX_SUBFOLDERS)) {
        val inside = runCatching { children(resolver, tree, directory.id) }.getOrDefault(emptyList())
        inside.forEach(::voice)
    }
    return ModelFolder(
        name, models.sortedBy { it.name.lowercase() }, voices.sortedBy { it.name.lowercase() },
        SharedFolder.displayPath(tree.authority, root, name), speech, projectors,
    )
}

private const val MAX_SUBFOLDERS = 24
