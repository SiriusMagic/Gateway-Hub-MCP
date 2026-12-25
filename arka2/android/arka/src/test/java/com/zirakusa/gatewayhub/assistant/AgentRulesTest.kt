package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.agent.ScheduleRules
import com.zirakusa.gatewayhub.assistant.agent.ScheduledTask
import java.time.DayOfWeek
import java.time.LocalDate
import com.zirakusa.gatewayhub.assistant.agent.Fact
import com.zirakusa.gatewayhub.assistant.agent.MemoryRules
import java.time.ZoneId
import java.time.ZonedDateTime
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
}
