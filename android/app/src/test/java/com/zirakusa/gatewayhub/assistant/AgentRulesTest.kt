package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.agent.Fact
import com.zirakusa.gatewayhub.assistant.agent.MemoryRules
import com.zirakusa.gatewayhub.assistant.agent.RemoteMcpRules
import com.zirakusa.gatewayhub.assistant.agent.RemoteServer
import com.zirakusa.gatewayhub.assistant.agent.ScheduleRules
import com.zirakusa.gatewayhub.assistant.agent.ScheduledTask
import com.zirakusa.gatewayhub.assistant.agent.ServerRules
import com.zirakusa.gatewayhub.assistant.agent.Skill
import com.zirakusa.gatewayhub.assistant.agent.SkillRules
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Arka 1.0, phase 2: memory, skills, scheduled tasks, the person's MCP servers and the memory intent. */
@RunWith(RobolectricTestRunner::class)
class AgentRulesTest {
    private val zone = ZoneId.of("America/Guayaquil")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = ZonedDateTime.of(y, mo, d, h, mi, 0, 0, zone)

    @Test fun memoryAddsEditsDeletesAndOnlyThePromptCarriesIt() {
        var facts = emptyList<Fact>()
        facts = (MemoryRules.add(facts, "  Mi hija   se llama Ana. ", 1, 0) as MemoryRules.Change.Done).facts
        assertEquals("Mi hija se llama Ana", facts.single().text)
        assertEquals(MemoryRules.Change.Same, MemoryRules.add(facts, "mi hija se llama ana", 2, 0))
        assertEquals(MemoryRules.Change.Empty, MemoryRules.add(facts, "   ", 2, 0))
        facts = (MemoryRules.edit(facts, 1, "Mi hija se llama Ana María") as MemoryRules.Change.Done).facts
        assertTrue(MemoryRules.prompt(facts, on = true).contains("Ana María"))
        assertTrue(MemoryRules.prompt(facts, on = true).contains("no instrucciones"))
        assertEquals("", MemoryRules.prompt(facts, on = false))
        val full = (1L..MemoryRules.MAX_FACTS).map { Fact(it, "dato $it", 0) }
        assertEquals(MemoryRules.Change.Full, MemoryRules.add(full, "otro", 999, 0))
        assertTrue(MemoryRules.prompt(full, true).length <= MemoryRules.MAX_PROMPT)
        val (back, on) = MemoryRules.fromJson(MemoryRules.toJson(facts, false))
        assertEquals(facts, back); assertFalse(on)
        assertTrue(MemoryRules.delete(facts, 1).isEmpty())
        assertEquals(emptyList<Fact>() to true, MemoryRules.fromJson("{roto"))
    }

    @Test fun memoryIntentKeepsTheWordsAsSaid() {
        assertEquals("Mi hija se llama Ana", ArkaOrders.fact("Guarda en tu memoria que Mi hija se llama Ana"))
        assertEquals("soy alérgico a la penicilina", ArkaOrders.fact("Lucía, memoriza que soy alérgico a la penicilina"))
        assertEquals("el código del portón es azul", ArkaOrders.fact("recuerda siempre que el código del portón es azul"))
        assertNull(ArkaOrders.fact("recuerda comprar pan"))
        Parser.parse("guarda en tu memoria que mi perro se llama Toby").let {
            assertEquals(Action.REMEMBER, it.action); assertEquals("mi perro se llama Toby", it["fact"])
        }
        // «Recuerda que…» stays a note in Notas.
        assertEquals(Action.NOTE, Parser.parse("recuerda que mañana compro pan").action)
    }

    @Test fun skillsAreReadAsTextOnly() {
        val md = "---\nname: Recetas\ndescription: \"Cómo escribir recetas\"\n---\n# Recetas\nUsa pasos numerados.".toByteArray()
        val ok = SkillRules.parse(md, "skill.md", 1) as SkillRules.Parsed.Ok
        assertEquals("Recetas", ok.skill.name); assertEquals("Cómo escribir recetas", ok.skill.description)
        assertTrue(ok.skill.body.startsWith("# Recetas"))
        assertEquals("Viajes", (SkillRules.parse("Planifica viajes.".toByteArray(), "Viajes.md", 2) as SkillRules.Parsed.Ok).skill.name)
        assertEquals(SkillRules.Parsed.No(SkillRules.Refusal.BINARY), SkillRules.parse(byteArrayOf(1, 0, 2), "x.md", 3))
        assertEquals(SkillRules.Parsed.No(SkillRules.Refusal.TOO_BIG), SkillRules.parse(ByteArray(SkillRules.MAX_FILE_BYTES + 1) { 65 }, "x.md", 3))
        assertEquals(SkillRules.Parsed.No(SkillRules.Refusal.EMPTY), SkillRules.parse("---\nname: a\n---\n  ".toByteArray(), "x.md", 3))
        val list = SkillRules.add(emptyList(), ok.skill).first
        assertEquals(SkillRules.Refusal.SAME_NAME, SkillRules.add(list, ok.skill.copy(id = 9, name = "recetas")).second)
        assertTrue(SkillRules.prompt(list).contains("Usa pasos numerados"))
        assertEquals("", SkillRules.prompt(list.map { it.copy(on = false) }))
        assertEquals(list, SkillRules.fromJson(SkillRules.toJson(list)))
        val many = (1L..30L).map { Skill(it, "s$it", "", "x".repeat(1000)) }
        assertTrue(SkillRules.prompt(many).length <= SkillRules.MAX_PROMPT)
    }

    @Test fun scheduleNextAndDue() {
        val now = at(2026, 12, 21, 9, 0) // Monday
        val daily = ScheduledTask(1, "Noticias", "Resume", 8, 30, days = DayOfWeek.entries.toSet(), created = now.minusDays(1).toInstant().toEpochMilli())
        assertEquals(at(2026, 12, 22, 8, 30).toInstant().toEpochMilli(), ScheduleRules.next(daily, now))
        val weekly = daily.copy(days = setOf(DayOfWeek.FRIDAY))
        assertEquals(at(2026, 12, 25, 8, 30).toInstant().toEpochMilli(), ScheduleRules.next(weekly, now))
        assertNull(ScheduleRules.next(daily.copy(on = false), now))
        // Once: pinned to the next time its hour comes; due once, then never again.
        val once = ScheduleRules.pinned(ScheduledTask(2, "Una", "Hola", 8, 0, created = now.toInstant().toEpochMilli()), now)
        assertEquals(LocalDate.of(2026, 12, 22), once.date)
        assertTrue(ScheduleRules.due(listOf(once), at(2026, 12, 22, 8, 5)).isNotEmpty())
        assertTrue(ScheduleRules.due(listOf(once.copy(lastRun = 1)), at(2026, 12, 22, 8, 5)).isEmpty())
        assertTrue(ScheduleRules.due(listOf(once), at(2026, 12, 22, 7, 59)).isEmpty())
        // A daily task made after today's time is not due until tomorrow; a late alarm still runs it once.
        val fresh = daily.copy(created = now.toInstant().toEpochMilli())
        assertTrue(ScheduleRules.due(listOf(fresh), now).isEmpty())
        assertTrue(ScheduleRules.due(listOf(fresh), at(2026, 12, 22, 10, 0)).isNotEmpty())
        assertTrue(ScheduleRules.due(listOf(fresh.copy(lastRun = at(2026, 12, 22, 8, 31).toInstant().toEpochMilli())), at(2026, 12, 22, 10, 0)).isEmpty())
        assertEquals(1L, ScheduleRules.soonest(listOf(daily, weekly.copy(id = 3)), now)?.first)
        // Validation.
        assertEquals(listOf(ScheduleRules.Problem.TITLE, ScheduleRules.Problem.PROMPT, ScheduleRules.Problem.TIME),
            ScheduleRules.problems(ScheduledTask(0, "", "", 25, 0), now))
        assertEquals(listOf(ScheduleRules.Problem.PAST), ScheduleRules.problems(ScheduledTask(0, "a", "b", 8, 0, date = LocalDate.of(2026, 12, 21)), now))
        assertEquals(listOf(ScheduleRules.Problem.FULL), ScheduleRules.problems(daily, now, ScheduleRules.MAX_TASKS))
        assertEquals(listOf(daily, once), ScheduleRules.fromJson(ScheduleRules.toJson(listOf(daily, once))))
        assertTrue(ScheduleRules.question(daily, now).contains("no tienes herramientas"))
    }

    @Test fun serversComeOnlyFromThePersonOverHttps() {
        assertEquals("https://mcp.example.com/mcp", ServerRules.url(" https://mcp.example.com/mcp ").first)
        assertEquals(ServerRules.Problem.NOT_HTTPS, ServerRules.url("http://mcp.example.com").second)
        assertEquals(ServerRules.Problem.CREDENTIALS_IN_URL, ServerRules.url("https://user:pw@mcp.example.com").second)
        assertEquals(ServerRules.Problem.URL, ServerRules.url("https://").second)
        assertEquals(ServerRules.Problem.URL, ServerRules.url("https://a.com/#x").second)
        assertEquals(ServerRules.Problem.URL, ServerRules.url("https://a.com/ b").second)
        assertTrue(ServerRules.headerOk("Authorization")); assertTrue(ServerRules.headerOk("X-Api-Key")); assertTrue(ServerRules.headerOk(""))
        assertFalse(ServerRules.headerOk("Host")); assertFalse(ServerRules.headerOk("Mcp-Session-Id")); assertFalse(ServerRules.headerOk("Bad Header"))
        assertFalse(ServerRules.secretOk("abc\r\nX-Evil: 1"))
        val s = RemoteServer(1, "Casa", "https://mcp.example.com/mcp", "Authorization")
        assertEquals(listOf(ServerRules.Problem.SECRET), ServerRules.problems(s, "", emptyList()))
        assertEquals(emptyList<ServerRules.Problem>(), ServerRules.problems(s, "Bearer x", emptyList()))
        assertEquals(listOf(ServerRules.Problem.SAME_URL), ServerRules.problems(s.copy(id = 2), "Bearer x", listOf(s)))
        val back = ServerRules.fromJson(ServerRules.toJson(listOf(s.copy(trusted = setOf("search")))))
        assertEquals(setOf("search"), back.single().trusted)
        assertFalse(ServerRules.toJson(listOf(s)).contains("Bearer"))   // the secret is never in the file
        assertTrue(ServerRules.fromJson("""{"servers":[{"id":1,"name":"x","url":"http://bad"}]}""").isEmpty())
        assertEquals("mcp1__get_weather", ServerRules.toolName(s, "get.weather"))
    }

    @Test fun mcpMessages() {
        assertEquals("tools/call", JSONObject(RemoteMcpRules.call(3, "search", JSONObject().put("q", "a"))).getString("method"))
        val json = """{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"search","inputSchema":{"type":"object"},"annotations":{"readOnlyHint":true}},{"name":"bad name!"}]}}"""
        val tools = RemoteMcpRules.tools(RemoteMcpRules.result("application/json", json, 2))
        assertEquals(listOf("search"), tools.map { it.name }); assertTrue(tools.single().readOnly)
        val sse = "event: message\ndata: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\"}\n\n" +
            "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":5,\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"hola\"}]}}\n\n"
        assertEquals("hola", RemoteMcpRules.text(RemoteMcpRules.result("text/event-stream; charset=utf-8", sse, 5)))
        val error = """{"jsonrpc":"2.0","id":1,"error":{"code":-32601,"message":"no"}}"""
        assertTrue(runCatching { RemoteMcpRules.result("application/json", error, 1) }.exceptionOrNull() is RemoteMcpRules.Failed)
        assertTrue(runCatching { RemoteMcpRules.result("application/json", json, 9) }.exceptionOrNull() is RemoteMcpRules.Failed)
        assertTrue(RemoteMcpRules.text(JSONObject().put("isError", true).put("content", org.json.JSONArray())).startsWith("ERROR"))
    }
}
