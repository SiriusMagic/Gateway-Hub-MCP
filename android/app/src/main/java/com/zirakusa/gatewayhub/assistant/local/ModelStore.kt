package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.zirakusa.gatewayhub.assistant.VoiceModelFile
import com.zirakusa.gatewayhub.assistant.WhisperModel
import com.zirakusa.gatewayhub.assistant.compatibleWhisper
import com.zirakusa.gatewayhub.data.NetGate
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The catalog's models, the recommended one first (the first download is selected when nothing else is).
 * Qwen3.5 (Apache-2.0, licenses/Qwen3.5.txt) has no official GGUF, so it comes from Unsloth's Q4_K_M build; its commit
 * and SHA-256 are read from Hugging Face's own file listing at download time ([revision] and [sha256] null), and the
 * bytes are still checked against that digest and the size pinned here.
 * Nanbeige4.3 3B (Apache-2.0, licenses/Nanbeige4.3.txt) comes from its makers' own GGUF repository, resolved the same
 * way. At 2,79 GB it is for phones with 8 GB of RAM or more; the llama.cpp pinned here has its `nanbeige` architecture.
 */
enum class LocalModel(
    val title: String,
    val sizeLabel: String,
    val size: Long,
    val sha256: String?,
    internal val repository: String,
    private val revision: String?,
    val fileName: String,
) {
    QWEN35_2B("Qwen3.5 2B", "1,28 GB", 1_280_835_840, null, "unsloth/Qwen3.5-2B-GGUF", null, "Qwen3.5-2B-Q4_K_M.gguf"),
    QWEN35_08B("Qwen3.5 0.8B · poca RAM", "0,53 GB", 532_517_120, null, "unsloth/Qwen3.5-0.8B-GGUF", null,
        "Qwen3.5-0.8B-Q4_K_M.gguf"),
    NANBEIGE43_3B("Nanbeige4.3 3B · 8 GB de RAM", "2,79 GB", 2_793_675_360, null, "Nanbeige/Nanbeige4.3-3B-GGUF", null,
        "Nanbeige4.3-3B-Q4_K_M.gguf"),
    QWEN3("Qwen3 4B", "2,50 GB", 2_497_280_256, "7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5",
        "Qwen/Qwen3-4B-GGUF", "bc640142c66e1fdd12af0bd68f40445458f3869b", "Qwen3-4B-Q4_K_M.gguf"),
    QWEN25("Qwen2.5 1.5B", "1,12 GB", 1_117_320_736, "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e",
        "Qwen/Qwen2.5-1.5B-Instruct-GGUF", "91cad51170dc346986eccefdc2dd33a9da36ead9", "qwen2.5-1.5b-instruct-q4_k_m.gguf");

    /**
     * Qwen3, Qwen3.5 and Nanbeige4.3 share ChatML with an empty thinking block (their non-thinking mode, which answers
     * fast); Qwen2.5 is plain ChatML.
     */
    val template get() = if (this == QWEN25) Template.CHATML else Template.QWEN3
    val pinned get() = revision != null && sha256 != null
    val url: java.net.URL get() = HuggingFaceModels.url("/$repository/resolve/${checkNotNull(revision)}/$fileName")

    /** The one file of [repository] this entry stands for: same name and the exact pinned size. */
    internal fun matches(name: String, bytes: Long) = name == fileName && bytes == size
}

class ModelStore(private val context: Context) {
    private val directory = File(context.filesDir, "lucia-models")
    private fun target(model: LocalModel) = File(directory, model.fileName)

    fun installed(model: LocalModel): File? = target(model).takeIf { it.isFile && it.length() == model.size }

    suspend fun download(model: LocalModel, onProgress: suspend (Float) -> Unit) {
        if (installed(model) != null) return
        val (url, sha) = if (model.pinned) model.url to checkNotNull(model.sha256) else {
            val file = HuggingFaceModels.files(model.repository, model::matches).singleOrNull()
                ?: throw IOException("Model download unavailable")
            file.url to file.sha256
        }
        transfer(url, target(model), model.size, sha, onProgress)
    }

    internal suspend fun download(model: RepositoryModel, onProgress: suspend (Float) -> Unit): File {
        val file = File(File(directory, "hugging-face"), "${model.sha256}.gguf")
        transfer(model.url, file, model.size, model.sha256, onProgress)
        return file
    }

    private fun whisperTarget(model: WhisperModel) = File(File(directory, "voice"), model.fileName)

    internal fun whisperFile(model: WhisperModel): File? = whisperTarget(model).takeIf { it.isFile && it.length() == model.bytes }

    internal suspend fun downloadWhisper(model: WhisperModel, onProgress: suspend (Float) -> Unit) = withContext(Dispatchers.IO) {
        transfer(model.url, whisperTarget(model), model.bytes, model.digest, onProgress)
    }

    internal fun deleteWhisper(model: WhisperModel): Boolean = whisperTarget(model).let { !it.exists() || it.delete() }

    /** Cohere Transcribe nano's two files. */
    internal val cohere = CohereStore(File(File(directory, "voice"), "cohere"), free = ::free)

    private val importedVoice get() = File(File(directory, "voice"), "imported")

    /**
     * Whisper Base, Small Q8 and the old Small Q3/Q6 left the catalog: a copy already downloaded is not thrown away, it moves to
     * «other models» (it can still be used, or deleted from «Gestionar modelos»).
     */
    internal fun adoptLegacyVoices() {
        WhisperModel.legacy.map { File(File(directory, "voice"), it) }.filter(File::isFile).forEach { old ->
            importedVoice.mkdirs()
            val target = File(importedVoice, "legacy_${old.name}")
            if (target.exists()) old.delete() else old.renameTo(target)
        }
    }

    internal fun voiceModels(): List<File> = importedVoice.listFiles()
        .orEmpty().filter { it.isFile && it.name.endsWith(".bin") }.sortedBy { it.name.substringAfter('_').lowercase() }

    internal suspend fun downloadVoice(model: RepositoryModel, onProgress: suspend (Float) -> Unit): File {
        if (!acceptsVoiceModel(model.name, model.size)) throw ModelDownloadError.Format()
        val target = voiceTarget(model.sha256, model.name)
        transfer(model.url, target, model.size, model.sha256, onProgress, ::compatibleWhisper)
        return target
    }

    internal suspend fun importVoice(uri: Uri, onProgress: suspend (Float) -> Unit): File = withContext(Dispatchers.IO) {
        modelTransfers.withLock {
            require(uri.scheme == "content")
            val resolver = context.contentResolver
            val (name, size) = documentInfo(resolver, uri) ?: throw ModelDownloadError.Format()
            if (!acceptsVoiceModel(name, size ?: VoiceModelFile.MIN_BYTES)) throw ModelDownloadError.Format()
            val target = voiceTarget(UUID.randomUUID().toString(), name)
            prepare(target, size ?: VoiceModelFile.MIN_BYTES)
            resolver.openInputStream(uri)?.use {
                installVerified(it, target, size, null, ::compatibleWhisper, VoiceModelFile.MAX_BYTES, onProgress)
            } ?: throw IOException()
            target
        }
    }

    private fun voiceTarget(id: String, name: String): File {
        val label = name.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(60)
        return File(importedVoice, "${id}_${label}.bin")
    }

    private fun prepare(file: File, required: Long) {
        val parent = requireNotNull(file.parentFile)
        if (!parent.isDirectory && !parent.mkdirs()) throw ModelDownloadError.Storage()
        parent.listFiles { _, name -> name.startsWith("model-") && name.endsWith(".part") }?.forEach { it.delete() }
        if (free(parent) < required) throw ModelDownloadError.Storage()
    }

    private fun free(folder: File): Long {
        val storage = context.getSystemService(android.os.storage.StorageManager::class.java)
        return runCatching { storage.getAllocatableBytes(storage.getUuidForPath(folder)) }.getOrDefault(0L)
    }

    internal fun repositoryFile(uri: android.net.Uri): File? {
        if (uri.scheme != "file") return null
        val path = uri.path ?: return null
        val file = File(path)
        return file.takeIf { it.parentFile == File(directory, "hugging-face") && it.name.matches(Regex("[0-9a-f]{64}\\.gguf")) }
    }

    private suspend fun transfer(
        url: java.net.URL, file: File, size: Long, sha: String, onProgress: suspend (Float) -> Unit,
        validate: (File) -> Boolean = { true }
    ) =
        withContext(Dispatchers.IO) {
            modelTransfers.withLock {
                if (file.isFile && file.length() == size) return@withLock
                prepare(file, size)
                fetch(url) { installVerified(it, file, size, sha, validate, onProgress = onProgress) }
            }
        }

    fun delete(model: LocalModel): Boolean = target(model).let { !it.exists() || it.delete() }

}

/** One model transfer at a time, whether it lands in the private folder or in the shared one. */
internal val modelTransfers = Mutex()

/** Opens a pinned https download and hands its bytes to [use]. */
internal suspend fun <T> fetch(url: java.net.URL, use: suspend (InputStream) -> T): T {
    val connection = NetGate.models(url) {
        it.connectTimeout = 15_000
        it.readTimeout = 15_000
        it.setRequestProperty("Accept-Encoding", "identity")
    }
    try {
        if (connection.responseCode != 200) throw IOException("Model download unavailable")
        return connection.inputStream.use { use(it) }
    } finally {
        connection.disconnect()
    }
}

/** A picked document's name and size (null when the provider does not say). */
internal fun documentInfo(resolver: android.content.ContentResolver, uri: Uri): Pair<String, Long?>? =
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
        if (nameColumn < 0) return@use null
        val bytes = if (sizeColumn < 0 || cursor.isNull(sizeColumn)) null else cursor.getLong(sizeColumn).takeIf { it > 0 }
        (cursor.getString(nameColumn) ?: return@use null) to bytes
    }

/** Publish a model only after receiving all bytes and verifying the pinned digest. */
internal suspend fun installVerified(
    input: InputStream, target: File, size: Long?, sha256: String?,
    validate: (File) -> Boolean = { true }, maxBytes: Long = size ?: Long.MAX_VALUE, onProgress: suspend (Float) -> Unit
) = withContext(Dispatchers.IO) {
    val partial = File.createTempFile("model-", ".part", target.parentFile)
    try {
        partial.outputStream().buffered().use { output -> copyVerified(input, output, size, sha256, maxBytes, onProgress) }
        ensureActive()
        if (!validate(partial)) throw ModelDownloadError.Format()
        ensureActive()
        Files.move(partial.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        Unit
    } finally {
        partial.delete()
    }
}

/** Copies every byte, reporting progress, and fails unless the size and the pinned digest (when given) match. */
internal suspend fun copyVerified(
    input: InputStream, output: OutputStream, size: Long?, sha256: String?, maxBytes: Long, onProgress: suspend (Float) -> Unit
) = withContext(Dispatchers.IO) {
    val digest = sha256?.let { MessageDigest.getInstance("SHA-256") }
    var total = 0L
    var checkpoint = 0L
    val buffer = ByteArray(128 * 1024)
    while (true) {
        ensureActive()
        val read = input.read(buffer)
        if (read == -1) break
        total += read
        if (total > maxBytes) throw ModelDownloadError.Integrity()
        output.write(buffer, 0, read)
        digest?.update(buffer, 0, read)
        if (size != null && total - checkpoint >= 4 * 1024 * 1024) {
            onProgress(total.toFloat() / size)
            checkpoint = total
        }
    }
    output.flush()
    ensureActive()
    val hash = digest?.digest()?.joinToString("") { "%02x".format(it) }
    if ((size != null && total != size) || hash != sha256) throw ModelDownloadError.Integrity()
}

internal fun acceptsVoiceModel(name: String, bytes: Long) =
    name.endsWith(".bin", ignoreCase = true) && bytes in VoiceModelFile.MIN_BYTES..VoiceModelFile.MAX_BYTES

sealed class ModelDownloadError : IOException() {
    class Format : ModelDownloadError()
    class Storage : ModelDownloadError()
    class Integrity : ModelDownloadError()
}
