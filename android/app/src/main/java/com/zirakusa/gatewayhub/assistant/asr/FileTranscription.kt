package com.zirakusa.gatewayhub.assistant.asr

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.zirakusa.gatewayhub.assistant.NativeWhisper
import com.zirakusa.gatewayhub.assistant.WhisperEngine
import com.zirakusa.gatewayhub.assistant.WhisperText
import java.io.File
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Any audio or video the phone can play (MP3, M4A, OGG, WAV, MP4…) → 16 kHz mono blocks of about [seconds] s, cut at a
 * quiet moment, decoded with MediaExtractor + MediaCodec as they are needed: a two-hour file never sits whole in memory.
 */
internal class AudioDecoder(private val context: Context, private val seconds: Int = 30) {
    class Unsupported : Exception()

    /** Calls [block] with each block and where it starts (ms); stops when it returns false. Gives the length in ms. */
    fun decode(source: Uri, cancelled: AtomicBoolean, length: (Long) -> Unit = {}, block: (FloatArray, Long) -> Boolean): Long {
        val extractor = MediaExtractor()
        try {
            if (source.scheme == "file") extractor.setDataSource(source.path.orEmpty()) else extractor.setDataSource(context, source, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw Unsupported()
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
            length(duration)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME) ?: throw Unsupported())
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                run(extractor, codec, format, cancelled, block)
            } finally {
                runCatching { codec.stop() }; codec.release()
            }
            return duration
        } finally {
            extractor.release()
        }
    }

    private fun run(extractor: MediaExtractor, codec: MediaCodec, input: MediaFormat, cancelled: AtomicBoolean, block: (FloatArray, Long) -> Boolean) {
        var channels = input.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var rate = input.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var floats = false
        var resampler = Resampler(rate)
        val target = Pcm.RATE * seconds
        val pending = Floats(target + Pcm.RATE * 4)
        var offset = 0L
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var stopped = false

        fun flush(all: Boolean) {
            while (!stopped && (pending.size >= target || (all && pending.size > 0))) {
                val cut = if (pending.size >= target) Pcm.quietest(pending.data, target - Pcm.RATE * 3, target) else pending.size
                if (!block(pending.data.copyOf(cut), offset * 1000 / Pcm.RATE)) stopped = true
                offset += cut
                pending.drop(cut)
            }
        }

        while (!stopped && !cancelled.get()) {
            if (!inputDone) {
                val i = codec.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    val buffer = codec.getInputBuffer(i) ?: continue
                    val n = extractor.readSampleData(buffer, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            when {
                o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val f = codec.outputFormat
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    floats = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    resampler = Resampler(rate)
                }
                o >= 0 -> {
                    val buffer = codec.getOutputBuffer(o)
                    if (buffer != null && info.size > 0) {
                        buffer.position(info.offset); buffer.limit(info.offset + info.size)
                        val ordered = buffer.order(ByteOrder.nativeOrder())
                        val mono = if (floats) {
                            val f = ordered.asFloatBuffer(); val a = FloatArray(f.remaining()); f.get(a); Pcm.mono(a, a.size, channels)
                        } else {
                            val s = ordered.asShortBuffer(); val a = ShortArray(s.remaining()); s.get(a); Pcm.mono(a, a.size, channels)
                        }
                        pending.add(resampler.push(mono))
                        flush(all = false)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        }
        if (!cancelled.get()) flush(all = true)
    }

    /** A growable float list that hands out its array (no boxing). */
    private class Floats(capacity: Int) {
        var data = FloatArray(capacity); private set
        var size = 0; private set
        fun add(values: FloatArray) {
            if (size + values.size > data.size) data = data.copyOf(maxOf(data.size * 2, size + values.size))
            values.copyInto(data, size); size += values.size
        }
        fun drop(count: Int) { data.copyInto(data, 0, count, size); size -= count }
    }
}

/**
 * File mode of Whisper: beam search, context kept from block to block, each segment as it comes ([segment]) and the
 * progress of the whole file ([progress], 0–1). Shares the model in memory with the live mode.
 */
internal class FileTranscriber(private val key: String, private val model: File, private val translate: Boolean = false,
    private val language: String = "auto", private val beam: Int = 3) {
    /** Why the last [run] gave nothing: MODEL_OPEN, AUDIO_DENIED, AUDIO_UNREADABLE, AUDIO_UNSUPPORTED or WHISPER. */
    var failure: String? = null; private set

    /**
     * [from]: resume a file stopped before (blocks that end before it are skipped); [saved] is told where each finished
     * block ends, so the work can be resumed from there; [opened] once the model is in memory and the first block starts.
     */
    fun run(decoder: AudioDecoder, source: Uri, cancelled: AtomicBoolean, segment: (Transcript.Segment) -> Unit = {},
            progress: (Float) -> Unit = {}, from: Long = 0, saved: (Long) -> Unit = {}, opened: () -> Unit = {}): Transcript? = WhisperEngine.use {
        fun open() = WhisperEngine.safely { NativeWhisper.fileOpen(key, model.absolutePath, AsrThreads.file, beam, translate, language) } ?: 0L
        var handle = open()
        failure = null
        if (handle == 0L) { failure = "MODEL_OPEN"; return@use null }
        opened()
        val out = mutableListOf<Transcript.Segment>()
        var failed = false
        try {
            var length = 0L
            var blockStart = 0L
            var blockMs = 0L
            val listener = object : NativeWhisper.SegmentListener {
                override fun segment(text: ByteArray, startMs: Long, endMs: Long) {
                    val clean = WhisperText.clean(text.toString(Charsets.UTF_8)) ?: return
                    val s = Transcript.Segment(startMs, endMs, clean)
                    out += s; segment(s)
                }
                override fun progress(percent: Int) {
                    if (length > 0) progress(((blockStart + blockMs * percent / 100f) / length).coerceIn(0f, 1f))
                }
            }
            decoder.decode(source, cancelled, { length = it }) { pcm, offsetMs ->
                blockStart = offsetMs; blockMs = pcm.size * 1000L / Pcm.RATE
                if (offsetMs + blockMs <= from) return@decode true
                var r = WhisperEngine.safely { NativeWhisper.fileChunk(handle, pcm, pcm.size, offsetMs, listener, cancelled) } ?: -1
                // 1: the live microphone swapped the model in memory meanwhile. That is not a broken file: open the job
                // again (which loads this model back) and repeat the block, instead of failing the whole recording.
                var reopened = 0
                while (r == 1 && reopened < MAX_REOPEN && !cancelled.get()) {
                    reopened++
                    WhisperEngine.safely { NativeWhisper.fileClose(handle) }
                    handle = open()
                    if (handle == 0L) { failure = "MODEL_OPEN"; break }
                    r = WhisperEngine.safely { NativeWhisper.fileChunk(handle, pcm, pcm.size, offsetMs, listener, cancelled) } ?: -1
                }
                if (r != 0) { failed = true; if (failure == null) failure = "WHISPER" }
                else { saved(offsetMs + blockMs); if (length > 0) progress(((offsetMs + blockMs).toFloat() / length).coerceIn(0f, 1f)) }
                r == 0
            }
        } catch (e: Exception) {
            failed = true
            failure = when (e) {
                is SecurityException -> "AUDIO_DENIED"
                is AudioDecoder.Unsupported -> "AUDIO_UNSUPPORTED"
                else -> failure ?: "AUDIO_UNREADABLE"
            }
        } finally {
            WhisperEngine.safely { NativeWhisper.fileClose(handle) }
        }
        if (failed || cancelled.get()) null else Transcript(out).also { progress(1f) }
    }
}

private const val MAX_REOPEN = 3
