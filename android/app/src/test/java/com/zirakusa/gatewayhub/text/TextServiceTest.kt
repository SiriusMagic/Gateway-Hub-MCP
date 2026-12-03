package com.zirakusa.gatewayhub.text

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The service between Notas and Arka's engines: who may ask, the engine order (rules → local model → API), integrity
 * before anything leaves, quota, timeout, «Cancelar» and «no model». The log never holds the note's text.
 */
@RunWith(RobolectricTestRunner::class)
class TextServiceTest {
    private val notes = "com.zirakusa.notas"
    private var saved: String? = null
    private val log = TextLog({ saved }, { saved = it })

    private class Fake(val id: String, val answer: suspend (TextRequest) -> String?) : TextEngine {
        var calls = 0
        override suspend fun run(r: TextRequest): TextOutput? { calls++; return answer(r)?.let { TextOutput(it, id, id) } }
    }

    private fun json(text: String, op: String = "improve", style: String = "neutral", attempt: Int = 0, id: String = "n-1") =
        JSONObject().put("action", "transform_text").put("request_id", id).put("source", "notes").put("operation", op)
            .put("style", style).put("language", "es").put("input", JSONObject().put("text", text))
            .put("options", JSONObject().put("attempt", attempt)).toString()

    private fun service(vararg engines: TextEngine, timeout: Long = 5_000) =
        TextService(listOf(RulesEngine, *engines), log, timeout)

    @Test fun onlyTheFamilyAppItNamesMayAsk() = runBlocking {
        val s = service()
        assertEquals(TextStatus.PERMISSION_DENIED, s.transform(json("hola"), notes, signed = false).status)
        assertEquals(TextStatus.PERMISSION_DENIED, s.transform(json("hola"), "com.otra.app", signed = true).status)
        assertEquals(TextStatus.PERMISSION_DENIED, s.transform(json("hola"), null, signed = true).status)
        assertEquals(TextStatus.INVALID_JSON, s.transform("{", notes, signed = true).status)
        val bad = s.transform(json("hola", op = "hack"), notes, signed = true)
        assertEquals(TextStatus.INVALID_REQUEST, bad.status)
        assertEquals("n-1", bad.requestId)
    }

    @Test fun rulesFirstThenTheModelThenTheApi() = runBlocking {
        val local = Fake(LocalModelEngine.ID) { "Texto mejorado por el modelo." }
        val api = Fake(ApiEngine.ID) { "Texto de la API." }
        val s = service(local, api)
        val list = s.transform(json("3 Papas\n1 pavo\n7 guineos\n1 papa más\n1 libra de pavo más", op = "rewrite", style = "technical"), notes, true)
        assertEquals(TextStatus.SUCCESS, list.status)
        assertEquals(RulesEngine.ID, list.engine)
        assertEquals(0, local.calls)
        assertTrue(list.trackingId.startsWith("arka-"))
        val prose = s.transform(json("texto con faltas"), notes, true)
        assertEquals("Texto mejorado por el modelo.", prose.text)
        assertEquals(LocalModelEngine.ID, prose.engine)
        assertEquals(0, api.calls)
        // The answer leaves as JSON with every field.
        val wire = JSONObject(prose.toJson())
        assertEquals("SUCCESS", wire.getString("status"))
        assertEquals(0, wire.getInt("code"))
        assertEquals("n-1", wire.getString("request_id"))
    }

    @Test fun anAnswerThatChangesAmountsIsDroppedAndTheNextEngineWrites() = runBlocking {
        val local = Fake(LocalModelEngine.ID) { "Comprar 5 papas y 2 libras de pavo." }       // made-up numbers
        val api = Fake(ApiEngine.ID) { "Comprar 3 papas y 1 libra de pavo." }
        val r = service(local, api).transform(json("comprar 3 papas y 1 libra de pavo", op = "improve"), notes, true)
        assertEquals(TextStatus.SUCCESS, r.status)
        assertEquals(ApiEngine.ID, r.engine)
        val alone = service(local).transform(json("comprar 3 papas y 1 libra de pavo"), notes, true)
        assertEquals(TextStatus.MODEL_ERROR, alone.status)
        assertTrue(alone.message!!.startsWith("integrity_new_number"))
    }

    @Test fun noModelQuotaAndRegenerate() = runBlocking {
        assertEquals(TextStatus.NO_MODEL_AVAILABLE, service(Fake("x") { null }).transform(json("un texto"), notes, true).status)
        val quota = object : TextEngine {
            override suspend fun run(r: TextRequest): TextOutput = throw TextFailure(TextStatus.QUOTA_EXCEEDED, "api_balance")
        }
        assertEquals(TextStatus.QUOTA_EXCEEDED, service(quota).transform(json("un texto"), notes, true).status)
        // «Regenerar»: the model goes before the rules (which always write the same), with the attempt number.
        var attempt = -1
        val local = Fake(LocalModelEngine.ID) { attempt = it.attempt; "Lista:\n- 3 papas\n- 1 pavo" }
        val again = service(local).transform(json("3 papas\n1 pavo", op = "organize", attempt = 1), notes, true)
        assertEquals(LocalModelEngine.ID, again.engine)
        assertEquals(1, attempt)
        // With no model, «Regenerar» still gets the rules' version.
        assertEquals(RulesEngine.ID, service().transform(json("3 papas\n1 pavo", op = "organize", attempt = 1), notes, true).engine)
    }

    @Test fun timeoutAndCancelNeverLeaveTheAppWaiting() = runBlocking {
        val slow = Fake(LocalModelEngine.ID) { awaitCancellation() }
        assertEquals(TextStatus.TIMEOUT, service(slow, timeout = 100).transform(json("un texto"), notes, true).status)
        val started = CompletableDeferred<Unit>()
        val stuck = Fake(LocalModelEngine.ID) { started.complete(Unit); awaitCancellation() }
        val s = service(stuck)
        val pending = async(Dispatchers.Default) { s.transform(json("un texto", id = "n-9"), notes, true) }
        started.await()
        assertFalse(s.cancel("com.otra.app", "n-9"))                                        // only the app that asked
        assertTrue(s.cancel(notes, "n-9"))
        assertEquals(TextStatus.CANCELLED, pending.await().status)
        assertFalse(s.cancel(notes, "n-9"))
    }

    @Test fun theLogHasWhatHappenedButNeverTheText() = runBlocking {
        service(Fake(LocalModelEngine.ID) { "Mi secreto mejorado." }).transform(json("mi secreto"), notes, true)
        val entry = log.entries().last()
        assertEquals("SUCCESS", entry.getString("status"))
        assertEquals(LocalModelEngine.ID, entry.getString("engine"))
        assertEquals("improve", entry.getString("operation"))
        assertEquals(10, entry.getInt("input_chars"))
        assertFalse("secreto" in saved!!)
        repeat(TextLog.KEEP + 5) { log.add(TextLog.Entry.of(TextResponse(TextStatus.TIMEOUT, "t$it"), null, notes, 0, 0)) }
        assertEquals(TextLog.KEEP, log.entries().size)
    }

    @Test fun theProviderRefusesACallerWithoutTheFamilySignature() {
        val provider = org.robolectric.Robolectric.setupContentProvider(TextProvider::class.java)
        val answer = provider.call(TextProvider.METHOD_TRANSFORM, json("hola"), null)
        assertEquals("PERMISSION_DENIED", JSONObject(answer.getString(TextProvider.RESPONSE)!!).getString("status"))
        assertFalse(provider.call(TextProvider.METHOD_CANCEL, "n-1", null).getBoolean(TextProvider.CANCELLED))
    }
}
