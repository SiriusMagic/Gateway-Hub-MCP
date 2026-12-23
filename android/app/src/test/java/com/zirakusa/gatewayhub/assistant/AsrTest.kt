package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.asr.AsrThreads
import com.zirakusa.gatewayhub.assistant.asr.FileModel
import com.zirakusa.gatewayhub.assistant.asr.ListenPace
import com.zirakusa.gatewayhub.assistant.asr.LiveChunker
import com.zirakusa.gatewayhub.assistant.asr.LiveChunker.Plan
import com.zirakusa.gatewayhub.assistant.asr.Pcm
import com.zirakusa.gatewayhub.assistant.asr.Resampler
import com.zirakusa.gatewayhub.assistant.asr.Stitch
import com.zirakusa.gatewayhub.assistant.asr.Transcript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The new speech recognition: catalog, RAM warning, threads, live windows, seams, resampling, cuts and subtitles. */
class AsrTest {
    @Test fun theThreeLevelsWithTheirFilesAndTheDefault() {
        assertEquals(listOf("ggml-large-v3-turbo-q5_0.bin", "ggml-large-v3-turbo-q8_0.bin", "ggml-large-v3-q5_0.bin"),
            WhisperModel.entries.map { it.fileName })
        assertEquals(WhisperModel.TURBO_Q5, WhisperModel.DEFAULT)
        assertEquals(listOf(574L, 874L, 1081L), WhisperModel.entries.map { it.megabytes })
        assertTrue(WhisperModel.entries.all { it.digest.matches(Regex("[0-9a-f]{64}")) })
        assertTrue(WhisperModel.entries.all { it.bytes <= VoiceModelFile.MAX_BYTES })
        assertEquals("https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-large-v3-turbo-q5_0.bin",
            WhisperModel.TURBO_Q5.url.toString())
        // Turbo never translates; Large-v3 can.
        assertEquals(listOf(true, true, false), WhisperModel.entries.map { it.turbo })
        assertEquals(WhisperModel.LARGE_Q5, WhisperModel.of(DictationMode.LARGE_Q5))
        assertNull(WhisperModel.of(DictationMode.NONE))
    }

    @Test fun heavyModelsWarnOnPhonesWithLittleMemory() {
        val gb = 1_000_000_000L
        assertFalse(RamCheck.warn(WhisperModel.TURBO_Q5, 4 * gb, gb / 2))          // never for the light levels
        assertTrue(RamCheck.warn(WhisperModel.TURBO_Q8, 12 * gb, 1 * gb))           // little free right now
        assertTrue(RamCheck.warn(WhisperModel.LARGE_Q5, 6 * gb, 3 * gb))            // a 6 GB phone
        assertFalse(RamCheck.warn(WhisperModel.LARGE_Q5, 7_600_000_000L, 2 * gb))   // an «8 GB» phone as Android reports it
    }

    @Test fun onlyTheBigCoresWork() {
        // Dimensity 8350: 1 × 3.35 + 3 × 3.2 GHz big, 4 × 2.2 GHz little.
        val dimensity = listOf(3_350_000L, 3_200_000, 3_200_000, 3_200_000, 2_200_000, 2_200_000, 2_200_000, 2_200_000)
        assertEquals(4, AsrThreads.big(dimensity, 8))
        assertEquals(4, AsrThreads.live(4)); assertEquals(4, AsrThreads.file(4))
        // Snapdragon 8 Elite: 2 × 4.32 + 6 × 3.53 GHz, all big.
        val elite = listOf(4_320_000L, 4_320_000) + List(6) { 3_530_000L }
        assertEquals(8, AsrThreads.big(elite, 8))
        assertEquals(4, AsrThreads.live(8)); assertEquals(6, AsrThreads.file(8))
        assertEquals(4, AsrThreads.big(emptyList(), 8))                             // unreadable: half
    }

    @Test fun liveWindowsPartialsCommitsAndTheEnd() {
        val r = 16_000
        val c = LiveChunker(rate = r)
        assertEquals(Plan.Wait, c.next(r / 2, -1, false))                           // nothing said yet
        assertEquals(Plan.Partial(0, r), c.next(r, r / 2, false))                   // about a second: a partial
        assertEquals(Plan.Wait, c.next(r + r / 2, r + r / 2, false))                // not again so soon
        assertEquals(Plan.Wait, c.next(2 * r, 2 * r, busy = true))                  // Whisper still busy: wait
        assertEquals(Plan.Commit(0, 4 * r), c.next(4 * r, 4 * r, false))            // a 4 s window
        c.committed(4 * r)
        // The next window starts 0.8 s back, so the seam is heard twice and joined.
        assertEquals(Plan.Partial(4 * r - c.overlap, 5 * r), c.next(5 * r, 5 * r, false))
        assertEquals(Plan.Wait, c.next(5 * r + r / 2, 5 * r, false))
        assertEquals(Plan.Final(4 * r - c.overlap, 5 * r + c.silence), c.next(5 * r + c.silence, 5 * r, false))   // 700 ms quiet
        assertEquals(Plan.Nothing, LiveChunker(rate = r).next(4 * r, -1, false))   // 4 s and nothing said
        assertEquals(Plan.Final(0, 15 * r), LiveChunker(rate = r).next(15 * r, 15 * r, true))   // 15 s at most
    }

    @Test fun thePauseGivesTimeToThink() {
        val r = 100
        assertEquals(ListenPace.NORMAL, ListenPace.from(null)); assertEquals(ListenPace.QUICK, ListenPace.from("QUICK"))
        assertFalse(ListenPace.QUICK.precise); assertTrue(ListenPace.NORMAL.precise && ListenPace.PATIENT.precise)
        // One second of quiet after speaking: «Rápida» ends the order, «Normal» still listens.
        assertEquals(Plan.Final(0, 2 * r), LiveChunker(rate = r, silence = r * ListenPace.QUICK.pauseMs / 1000).next(2 * r, r, true))
        val normal = LiveChunker(rate = r, silence = r * ListenPace.NORMAL.pauseMs / 1000)
        assertEquals(Plan.Wait, normal.next(2 * r, r, true))
        assertEquals(Plan.Final(0, 2 * r + r / 5), normal.next(2 * r + r / 5, r, true))
    }

    /** Cohere Transcribe (beta): its two files in the shared folder make a pair; it is speech, not a chat model. */
    @Test fun cohereFilesMakeAPair() {
        fun f(name: String, mb: Long) = com.zirakusa.gatewayhub.assistant.local.FolderVoice("content://x/$name", name,
            CohereFiles.DOWNLOAD.firstOrNull { it.name == name }?.bytes ?: (mb * 1_000_000))
        val nano = listOf(f("cohere-transcribe-2.0-nano-Q4_K_M.gguf", 54), f("cohere-transcribe-2.0-nano-Q8_0.gguf", 90),
            f("mmproj-cohere-transcribe-2.0-nano-BF16.gguf", 719), f("mmproj-cohere-transcribe-2.0-nano-Q8_0.gguf", 383))
        val pair = CohereFiles.pick(nano)!!
        assertEquals("cohere-transcribe-2.0-nano-Q8_0.gguf", pair.decoder.name); assertEquals("mmproj-cohere-transcribe-2.0-nano-Q8_0.gguf", pair.encoder.name)
        assertTrue(pair.nano)
        assertEquals("content://x/cohere-transcribe-2.0-nano-Q8_0.gguf" to "content://x/mmproj-cohere-transcribe-2.0-nano-Q8_0.gguf", CohereFiles.split(pair.uris))
        // Without its encoder, or with the big model's encoder, there is no pair; nano is preferred over the big one.
        assertNull(CohereFiles.pick(nano.take(2)))
        assertNull(CohereFiles.pick(listOf(f("cohere-transcribe-2.0-nano-Q8_0.gguf", 90), f("mmproj-cohere-transcribe-2.0-Q8_0.gguf", 900))))
        val both = nano + listOf(f("cohere-transcribe-2.0-Q4_K_M.gguf", 1300), f("mmproj-cohere-transcribe-2.0-Q8_0.gguf", 900))
        assertTrue(CohereFiles.pick(both)!!.nano)
        assertFalse(CohereFiles.pick(both.filterNot { "nano" in it.name })!!.nano)
        assertFalse(CohereFiles.accepts("cohere-transcribe-2.0-nano-Q8_0.gguf", 1_000)); assertFalse(CohereFiles.accepts("qwen3-1.7b.gguf", 90_000_000))
        assertNull(CohereFiles.split("solo-uno")); assertNull(CohereFiles.split(null))
        assertFalse(com.zirakusa.gatewayhub.assistant.local.standaloneGguf("cohere-transcribe-2.0-nano-Q8_0.gguf"))
        assertTrue(com.zirakusa.gatewayhub.assistant.local.standaloneGguf("qwen3-1.7b-q4_k_m.gguf"))
    }

    @Test fun theSeamIsSaidOnce() {
        assertEquals("pon música de Shakira en la sala", Stitch.join("pon música de Shakira", "de shakira en la sala"))
        assertEquals("llama a Ana y dime la hora", Stitch.join("llama a Ana", "Ana, y dime la hora"))
        assertEquals("hola mundo", Stitch.join("hola", "mundo"))
        assertEquals("sube el volumen", Stitch.join("", "sube el volumen"))
        assertEquals("canción", Stitch.join("canción", ""))
    }

    @Test fun audioBecomesMono16kHz() {
        assertEquals(listOf(0.5f, -0.25f), Pcm.mono(shortArrayOf(16384, 16384, -8192, -8192), 4, 2).toList())
        // 48 kHz → 16 kHz: every 3 samples become their average.
        val down = Resampler(48_000).push(floatArrayOf(0.3f, 0.3f, 0.3f, -0.6f, -0.6f, -0.6f))
        assertEquals(2, down.size); assertEquals(0.3f, down[0], 1e-5f); assertEquals(-0.6f, down[1], 1e-5f)
        // 8 kHz → 16 kHz: a point between each pair.
        val up = Resampler(8_000).push(floatArrayOf(0f, 1f, 0f))
        assertEquals(listOf(0f, 0.5f, 1f, 0.5f), up.toList())
        // Kept between blocks: 44.1 kHz in odd pieces still gives 16 000 samples a second.
        val r = Resampler(44_100)
        val total = (0 until 10).sumOf { r.push(FloatArray(4_410)).size }
        assertTrue(total in 15_999..16_001)
    }

    @Test fun blocksAreCutWhereItIsQuiet() {
        val pcm = FloatArray(16_000 * 3) { 0.5f }
        for (i in 24_000 until 25_600) pcm[i] = 0f                                   // 100 ms of silence at 1.5 s
        val cut = Pcm.quietest(pcm, 16_000, 32_000)
        assertTrue(cut in 24_000..25_600)
        assertEquals(100, Pcm.quietest(pcm, 0, 100))                                 // too short to choose
    }

    @Test fun subtitlesAndText() {
        val t = Transcript(listOf(Transcript.Segment(0, 2_500, " Hola a todos."), Transcript.Segment(3_723_004, 3_723_100, "Adiós ")))
        assertEquals("Hola a todos. Adiós", t.text)
        assertEquals("1\n00:00:00,000 --> 00:00:02,500\nHola a todos.\n\n2\n01:02:03,004 --> 01:02:03,504\nAdiós\n\n", t.srt())
    }

    @Test fun savedFilesUseTheMostPreciseModel() {
        assertEquals(WhisperModel.LARGE_Q5, FileModel.pick(setOf(WhisperModel.TURBO_Q5, WhisperModel.LARGE_Q5), WhisperModel.TURBO_Q5))
        assertEquals(WhisperModel.TURBO_Q8, FileModel.pick(setOf(WhisperModel.TURBO_Q8, WhisperModel.TURBO_Q5), WhisperModel.TURBO_Q5))
        assertEquals(WhisperModel.TURBO_Q5, FileModel.pick(setOf(WhisperModel.TURBO_Q5), WhisperModel.TURBO_Q5))
        assertNull(FileModel.pick(emptySet(), null))
    }

    @Test fun formatsForLater() {
        assertEquals(AsrFormat.WHISPER_GGML, AsrFormat.of("x.bin", 0x67676d6c))
        assertEquals(AsrFormat.GGUF, AsrFormat.of("parakeet-tdt-0.6b-v3-q8_0.gguf", 0x46554747))
        assertEquals(AsrFormat.GGUF, AsrFormat.of("parakeet.gguf", null))
        assertFalse(AsrFormat.GGUF.runs)
        assertEquals(AsrFormat.UNKNOWN, AsrFormat.of("x.bin", 0x12345678))
    }

    @Test fun aTapSendsWhatWasSaidSinceTheLastWindow() {
        val r = 16_000
        val c = LiveChunker(rate = r)
        assertEquals(Plan.Commit(0, 4 * r), c.next(4 * r, 4 * r, false))
        c.committed(4 * r)
        // Tapped 1 s after the last window with voice in it: the rest is sent now, not after the pause.
        assertEquals(Plan.Final(4 * r - c.overlap, 5 * r), c.finish(5 * r, 5 * r))
        assertEquals(Plan.Nothing, LiveChunker(rate = r).finish(3 * r, -1))   // tapped in silence: nothing to send
    }
    @Test fun whisperAnnotationsAreDropped() {
        assertEquals("pon música", WhisperText.clean(" [Música] pon  música ♪ "))
        assertNull(WhisperText.clean("(aplausos)"))
    }
}
