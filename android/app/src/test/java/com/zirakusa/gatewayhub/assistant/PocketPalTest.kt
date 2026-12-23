package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.bench.BenchConfig
import com.zirakusa.gatewayhub.assistant.bench.BenchRules
import com.zirakusa.gatewayhub.assistant.bench.CpuFeatures
import com.zirakusa.gatewayhub.assistant.local.FolderVoice
import com.zirakusa.gatewayhub.assistant.local.GenerationSettings
import com.zirakusa.gatewayhub.assistant.local.GenerationSettings.Field
import com.zirakusa.gatewayhub.assistant.local.LocalLanguageModel
import com.zirakusa.gatewayhub.assistant.local.ReplyMetrics
import com.zirakusa.gatewayhub.assistant.local.ReplyParts
import com.zirakusa.gatewayhub.assistant.local.Template
import com.zirakusa.gatewayhub.assistant.local.VisionFiles
import com.zirakusa.gatewayhub.assistant.local.ChatMessage
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Arka 1.0's PocketPal features: settings validation, reasoning split, metrics, vision files, benchmark and history. */
@RunWith(RobolectricTestRunner::class)
class PocketPalTest {
    @Test fun defaultsAreArkasOldFixedValuesAndValid() {
        val d = GenerationSettings()
        assertEquals(0.7f, d.temperature); assertEquals(0.8f, d.topP); assertEquals(20, d.topK); assertEquals(4096, d.contextSize)
        assertEquals(320, d.maxTokens); assertTrue(d.problems().isEmpty())
    }

    @Test fun outOfRangeFieldsAreListedInScreenOrder() {
        val bad = GenerationSettings(temperature = 2.5f, topP = -0.1f, topK = 0, minP = 1.5f, repeatPenalty = 0f, repeatLastN = 300,
            maxTokens = 5000, contextSize = 100, threads = 99, seed = -2, systemPrompt = "x".repeat(4001), template = "OTRA",
            stopWords = List(9) { "s$it" })
        assertEquals(Field.entries.toList(), bad.problems(cores = 8))
        assertTrue(bad.fixed(cores = 8).problems(cores = 8).isEmpty())
        assertEquals(8, bad.fixed(cores = 8).threads)
        assertEquals(GenerationSettings.MIN_CONTEXT / 2, bad.fixed().maxTokens)
    }

    @Test fun maxTokensMustLeaveHalfTheContextAndNaNIsRejected() {
        assertEquals(listOf(Field.MAX_TOKENS), GenerationSettings(maxTokens = 2049, contextSize = 4096).problems())
        assertTrue(GenerationSettings(maxTokens = 2048, contextSize = 4096).problems().isEmpty())
        assertEquals(listOf(Field.TEMPERATURE), GenerationSettings(temperature = Float.NaN).problems())
        assertEquals(0.7f, GenerationSettings(temperature = Float.NaN).fixed().temperature)
    }

    @Test fun settingsSurviveJsonAndBadJsonGivesDefaults() {
        val s = GenerationSettings(temperature = 1.1f, topK = 40, minP = 0.05f, maxTokens = 600, contextSize = 8192, threads = 2,
            seed = 7, systemPrompt = "Eres breve.", thinking = true)
        assertEquals(s, GenerationSettings.fromJson(s.toJson().toString()))
        assertEquals(GenerationSettings(), GenerationSettings.fromJson("{no json"))
        assertEquals(GenerationSettings(), GenerationSettings.fromJson(null))
        assertEquals(128, GenerationSettings.fromJson("{\"top_k\":999}").topK)
    }

    @Test fun nativeArraysCarryTheSettings() {
        val s = GenerationSettings(temperature = 0.3f, topP = 0.9f, minP = 0.1f, repeatPenalty = 1.2f, topK = 33, contextSize = 2048, seed = 5, repeatLastN = 32)
        assertEquals(listOf(0.3f, 0.9f, 0.1f, 1.2f), s.floats().toList())
        assertEquals(listOf(33, 2048, 5, 32, 0), s.ints().toList())   // the last: KV cache f16
    }

    @Test fun reasoningIsSplitFromTheAnswer() {
        assertEquals(ReplyParts("pienso", "Hola", false), ReplyParts.split("<think>pienso</think>\n\nHola"))
        assertEquals(ReplyParts("aún", "", true), ReplyParts.split("<think>aún"))
        assertEquals(ReplyParts(null, "", false), ReplyParts.split("<thi"))
        assertEquals(ReplyParts("abierto por la plantilla", "Sí", false), ReplyParts.split("abierto por la plantilla</think>Sí"))
        assertEquals(ReplyParts(null, "Hola", false), ReplyParts.split("<think>\n\n</think>\n\nHola"))
        assertEquals(ReplyParts(null, "Solo respuesta", false), ReplyParts.split("Solo respuesta"))
    }

    @Test fun thinkingLeavesQwen3sBlockOpenAndImagesGetTheMarker() {
        val m = listOf(ChatMessage("system", "s"), ChatMessage("user", "¿qué ves? <__media__>"))
        assertTrue(LocalLanguageModel.prompt(Template.QWEN3, m).endsWith("<think>\n\n</think>\n\n"))
        assertTrue(LocalLanguageModel.prompt(Template.QWEN3, m, thinking = true).endsWith("<|im_start|>assistant\n"))
        val image = LocalLanguageModel.prompt(Template.CHATML, m, image = true)
        assertEquals(1, Regex("<__media__>").findAll(image).count())
        assertTrue("<|im_start|>user\n<__media__>\n¿qué ves?" in image)
        assertFalse("<__media__>" in LocalLanguageModel.prompt(Template.CHATML, m))
    }

    @Test fun metricsMeasureWritingAfterTheFirstToken() {
        val m = ReplyMetrics(promptTokens = 40, tokens = 11, firstTokenMs = 500, totalMs = 1500)
        assertEquals(10.0, m.tokensPerSecond!!, 1e-9)
        assertEquals(100.0, m.msPerToken!!, 1e-9)
        assertEquals("10,0 tok/s · 100 ms/token · TTFT 0,50 s · 11 tokens", m.label())
        assertNull(ReplyMetrics(1, 1, 300, 300).tokensPerSecond)
        assertEquals("TTFT 0,30 s · 1 tokens", ReplyMetrics(1, 1, 300, 300).label())
        assertEquals(m, ReplyMetrics.fromJson(m.toJson()))
        assertNull(ReplyMetrics.fromJson(org.json.JSONObject("{\"prompt\":1,\"tokens\":2,\"ttft\":9,\"total\":3}")))
    }

    @Test fun visionProjectorMatchesItsModelByName() {
        val p = listOf(FolderVoice("u1", "mmproj-SmolVLM-500M-Instruct-Q8_0.gguf", 100_000_000),
            FolderVoice("u2", "mmproj-cohere-transcribe-2.0-nano-Q8_0.gguf", 383_457_888),
            FolderVoice("u3", "mmproj-gemma-3-4b-it-f16.gguf", 800_000_000))
        assertEquals("u1", VisionFiles.pick("SmolVLM-500M-Instruct-Q4_K_M.gguf", p)?.uri)
        assertEquals("u3", VisionFiles.pick("gemma-3-4b-it-Q4_K_M.gguf", p)?.uri)
        assertNull(VisionFiles.pick("Qwen3-4B-Q4_K_M.gguf", p))
        assertFalse(VisionFiles.isProjector("mmproj-cohere-transcribe-2.0-nano-Q8_0.gguf", 383_457_888))
        assertFalse(VisionFiles.isProjector("mmproj-x.gguf", 10))
        assertEquals("smolvlm-500m-instruct", VisionFiles.family("SmolVLM-500M-Instruct-UD-Q4_K_XL.gguf"))
    }

    @Test fun benchmarkProfilesSpeedsAndRam() {
        assertTrue(BenchConfig.DEFAULT.valid()); assertTrue(BenchConfig.FAST.valid())
        assertFalse(BenchConfig(100, 128).valid()); assertFalse(BenchConfig(512, 128, pl = 2).valid()); assertFalse(BenchConfig(512, 128, nr = 11).valid())
        assertEquals(64, BenchConfig.PP_STEPS.first()); assertEquals(4096, BenchConfig.PP_STEPS.last()); assertEquals(2048, BenchConfig.TG_STEPS.last())
        val s = BenchRules.speed(100, listOf(1000.0, 500.0, 0.0))
        assertEquals(150.0, s.mean, 1e-9); assertEquals(70.71, s.deviation, 0.01)
        assertEquals(0.0, BenchRules.speed(10, emptyList()).mean, 0.0)
        assertEquals(123 * 1024L, BenchRules.residentBytes("Name:\tx\nVmRSS:\t   123 kB\n"))
        assertEquals(0L, BenchRules.residentBytes("nothing"))
    }

    @Test fun benchmarkResultsStayAsJsonAndDamagedOnesAreDropped() {
        val r = BenchRules.result("Qwen", 1_000, BenchConfig.FAST, 4, listOf(doubleArrayOf(1000.0, 2000.0)), 3000, 500, 1000, 42)
        assertEquals(128.0, r.prompt.mean, 1e-9); assertEquals(16.0, r.generation.mean, 1e-9); assertEquals(50.0, r.peakRamPercent, 1e-9)
        val text = BenchRules.toJson(listOf(r))
        assertEquals(listOf(r), BenchRules.fromJson(text))
        assertEquals(listOf(r), BenchRules.fromJson(text.replace("[{", "[{\"bad\":1},{")))
        assertTrue(BenchRules.fromJson("nope").isEmpty())
    }

    @Test fun cpuFeaturesComeFromCpuinfo() {
        val f = CpuFeatures.parse("processor : 0\nFeatures : fp asimd asimdhp asimddp i8mm\n", 8)
        assertTrue(f.fp16 && f.dotProd && f.i8mm); assertFalse(f.sve); assertEquals(8, f.cores)
    }

    @Test fun historyIsGroupedByDayAndKeepsReasoningMetricsAndAttachments() {
        val day = 86_400_000L
        val now = 10 * day + 12 * 3_600_000L
        fun chat(id: Long, at: Long) = SavedChat(id, ChatKind.MODEL, "c$id", at, listOf(turn()))
        val groups = ChatHistory.groups(listOf(chat(1, now - 1000), chat(2, now - day), chat(3, now - 3 * day), chat(4, now - 30 * day)), now, ZoneOffset.UTC)
        assertEquals(listOf(ChatHistory.Group.TODAY, ChatHistory.Group.YESTERDAY, ChatHistory.Group.WEEK, ChatHistory.Group.OLDER), groups.map { it.first })
        val back = ChatHistory.fromJson(ChatHistory.toJson(listOf(chat(1, now)))).single().turns.single()
        assertEquals("pensé", back.reasoning); assertEquals(ReplyMetrics(3, 4, 5, 6), back.metrics); assertEquals(listOf("a.txt"), back.attachments)
    }

    private fun turn() = Turn("hola", false, Command(Action.CHAT, origin = Origin.PERSON), null, Reply(Say.GENERATED, listOf("¡hola!")), true, 10,
        source = TurnSource.LOCAL_MODEL, reasoning = "pensé", metrics = ReplyMetrics(3, 4, 5, 6), attachments = listOf("a.txt"))
}
