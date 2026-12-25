package com.zirakusa.gatewayhub.assistant.asr

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import java.nio.ByteOrder
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Where a job's audio comes from (a fake in tests). */
internal fun interface AudioSource {
    fun decode(source: Uri, cancelled: () -> Boolean, length: (Long) -> Unit, block: (FloatArray, Long) -> Boolean)
}

/**
 * Any audio or video the phone can play (MP3, M4A, OGG, WAV, MP4…) → 16 kHz mono blocks of about [seconds] s, cut at a
 * quiet moment, decoded with MediaExtractor + MediaCodec as they are needed: a two-hour file never sits whole in memory.
 */
internal class AudioDecoder(private val context: Context, private val seconds: Int = 30) : AudioSource {
    class Unsupported : Exception()

    /** Calls [block] with each block and where it starts (ms); stops when it returns false. */
    override fun decode(source: Uri, cancelled: () -> Boolean, length: (Long) -> Unit, block: (FloatArray, Long) -> Boolean) = open(source).use { file ->
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.fileDescriptor)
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
        } finally {
            extractor.release()
        }
    }

    /** A real file, opened soon: an app that never answers, or a pipe that never ends, must not hold the queue. */
    private fun open(source: Uri): ParcelFileDescriptor {
        val task = FutureTask { context.contentResolver.openFileDescriptor(source, "r") }
        Thread(task, "arka-audio-open").apply { isDaemon = true }.start()
        val file = try { task.get(OPEN_MS, TimeUnit.MILLISECONDS) } catch (e: java.util.concurrent.ExecutionException) { throw (e.cause as? Exception ?: e) } finally { task.cancel(true) }
        file ?: throw Unsupported()
        if (!OsConstants.S_ISREG(Os.fstat(file.fileDescriptor).st_mode)) { file.close(); throw Unsupported() }
        return file
    }

    /** What no recorder writes would make the resampler fill the memory. */
    private fun check(channels: Int, rate: Int) { if (channels !in 1..8 || rate !in 4_000..384_000) throw Unsupported() }

    private fun run(extractor: MediaExtractor, codec: MediaCodec, input: MediaFormat, cancelled: () -> Boolean, block: (FloatArray, Long) -> Boolean) {
        var channels = input.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var rate = input.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        check(channels, rate)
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

        while (!stopped && !cancelled()) {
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
                    check(channels, rate)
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
        if (!cancelled()) flush(all = true)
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

    private companion object { const val OPEN_MS = 10_000L }
}
