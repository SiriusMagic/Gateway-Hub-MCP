package com.zirakusa.gatewayhub.assistant.local

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract

/** A Whisper .bin found in the shared folder, read where it is through its document (never copied). */
internal data class FolderVoice(val uri: String, val name: String, val size: Long)

/** A Vosk model directory (am/, conf/, graph/) found in the shared folder. */
internal data class FolderVosk(val uri: String, val name: String)

/**
 * The shared model folder («Descargas/model/»): Arka and Arka Prueba read the same files, so nothing is downloaded twice.
 * [path] is what the person sees in the path field.
 */
internal data class ModelFolder(
    val name: String,
    val models: List<LinkedModel>,
    val voices: List<FolderVoice> = emptyList(),
    val vosk: List<FolderVosk> = emptyList(),
    val path: String = "$name/",
)

/** Pure rules of the shared folder: what a Vosk model looks like and how its path is written in Spanish. */
internal object SharedFolder {
    private const val EXTERNAL = "com.android.externalstorage.documents"
    private val voskParts = setOf("am", "conf", "graph")
    private val spanish = mapOf(
        "Download" to "Descargas", "Documents" to "Documentos", "Music" to "Música",
        "Movies" to "Películas", "Pictures" to "Imágenes",
    )

    fun isVoskModel(children: Collection<String>) = children.mapTo(HashSet()) { it.lowercase() }.containsAll(voskParts)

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
 * Vosk model directories and Whisper files one level down (where people tend to unzip them).
 */
internal fun scanModelFolder(resolver: ContentResolver, tree: Uri): ModelFolder {
    val root = DocumentsContract.getTreeDocumentId(tree)
    val document = DocumentsContract.buildDocumentUriUsingTree(tree, root)
    val name = resolver.query(document, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: root.substringAfterLast(':').substringAfterLast('/')
    val models = mutableListOf<LinkedModel>()
    val voices = mutableListOf<FolderVoice>()
    val vosk = mutableListOf<FolderVosk>()
    fun uri(row: Row) = DocumentsContract.buildDocumentUriUsingTree(tree, row.id).toString()
    fun voice(row: Row) {
        if (!row.directory && acceptsVoiceModel(row.name, row.size)) voices += FolderVoice(uri(row), row.name, row.size)
    }
    val top = children(resolver, tree, root)
    for (row in top) {
        if (row.directory) continue
        if (LinkedModel.accepts(row.name, row.size) && standaloneGguf(row.name)) {
            models += LinkedModel(uri(row), row.name, row.size, Template.guess(row.name))
        } else voice(row)
    }
    for (directory in top.filter(Row::directory).take(MAX_SUBFOLDERS)) {
        val inside = runCatching { children(resolver, tree, directory.id) }.getOrDefault(emptyList())
        if (SharedFolder.isVoskModel(inside.filter(Row::directory).map(Row::name))) vosk += FolderVosk(uri(directory), directory.name)
        else inside.forEach(::voice)
    }
    return ModelFolder(
        name, models.sortedBy { it.name.lowercase() }, voices.sortedBy { it.name.lowercase() }, vosk.sortedBy { it.name.lowercase() },
        SharedFolder.displayPath(tree.authority, root, name),
    )
}

private const val MAX_SUBFOLDERS = 24
