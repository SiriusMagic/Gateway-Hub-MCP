package com.zirakusa.gatewayhub.assistant.local

import com.zirakusa.gatewayhub.assistant.CohereFiles
import com.zirakusa.gatewayhub.data.NetGate
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Cohere Transcribe nano's two files, downloaded as one into Arka's private folder. Each is written as «name.part» and
 * goes on where it was left (cancelled, no connection, Arka closed); it only takes its name once its exact size and its
 * SHA-256 match, and the model is [files] only when both are there. A file that does not match is deleted, never loaded.
 */
internal class CohereStore(private val directory: File, private val parts: List<CohereFiles.Part> = CohereFiles.DOWNLOAD,
    private val free: (File) -> Long = { it.usableSpace }) {
    private fun file(p: CohereFiles.Part) = File(directory, p.name)
    private fun partial(p: CohereFiles.Part) = File(directory, "${p.name}.part")
    private fun ready(p: CohereFiles.Part) = file(p).let { it.isFile && it.length() == p.bytes }
    private val total = parts.sumOf { it.bytes }

    /** The decoder and the encoder, when both are whole and checked. */
    fun files(): List<File>? = if (parts.all(::ready)) parts.map(::file) else null

    /** Bytes of both already on the phone (a download half done goes on from here). */
    fun downloaded(): Long = parts.sumOf { if (ready(it)) it.bytes else partial(it).length().coerceAtMost(it.bytes) }

    fun delete(): Boolean = parts.flatMap { listOf(file(it), partial(it)) }.all { !it.exists() || it.delete() }

    suspend fun download(onProgress: suspend (Float) -> Unit) = withContext(Dispatchers.IO) {
        modelTransfers.withLock {
            if (!directory.isDirectory && !directory.mkdirs()) throw ModelDownloadError.Storage()
            if (free(directory) < total - downloaded()) throw ModelDownloadError.Storage()
            onProgress(downloaded().toFloat() / total)
            for (p in parts) if (!ready(p)) one(p, onProgress)
        }
    }

    private suspend fun one(p: CohereFiles.Part, onProgress: suspend (Float) -> Unit) {
        val part = partial(p)
        if (part.length() > p.bytes) part.delete()
        if (part.length() < p.bytes) receive(p, part, onProgress)
        if (part.length() != p.bytes) throw IOException()                       // cut: it goes on next time
        if (sha256(part) != p.sha256) { part.delete(); throw ModelDownloadError.Integrity() }
        Files.move(part.toPath(), file(p).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private suspend fun receive(p: CohereFiles.Part, part: File, onProgress: suspend (Float) -> Unit) = withContext(Dispatchers.IO) {
        val have = part.length()
        val connection = NetGate.models(p.url) {
            it.connectTimeout = 15_000
            it.readTimeout = 15_000
            it.setRequestProperty("Accept-Encoding", "identity")
            if (have > 0) it.setRequestProperty("Range", "bytes=$have-")
        }
        try {
            val from = start(connection, have)
            // A server that ignores «Range» sends it whole: it starts over.
            FileOutputStream(part, from > 0).use { out -> connection.inputStream.use { copy(it, out, p, onProgress) } }
        } finally {
            connection.disconnect()
        }
    }

    private fun start(c: HttpsURLConnection, have: Long): Long = when (c.responseCode) {
        200 -> 0
        206 -> have.takeIf { it > 0 && c.getHeaderField("Content-Range")?.startsWith("bytes $it-") == true } ?: throw IOException()
        else -> throw IOException("Model download unavailable")
    }

    private suspend fun copy(input: InputStream, out: FileOutputStream, p: CohereFiles.Part, onProgress: suspend (Float) -> Unit) = withContext(Dispatchers.IO) {
        val buffer = ByteArray(128 * 1024)
        var size = out.channel.size()
        var told = size
        while (true) {
            ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            size += n
            if (size > p.bytes) throw ModelDownloadError.Integrity()             // the oversized piece is not written
            out.write(buffer, 0, n)
            if (size - told >= STEP) { onProgress(downloaded().toFloat() / total); told = size }
        }
        onProgress(downloaded().toFloat() / total)
    }

    private suspend fun sha256(file: File): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(128 * 1024)
        file.inputStream().use { while (true) { ensureActive(); val n = it.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) } }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object { const val STEP = 4L * 1024 * 1024 }
}
