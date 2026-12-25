package com.zirakusa.gatewayhub.assistant.agent

import android.content.Context
import java.io.File
import java.time.ZonedDateTime

/**
 * Where Arka keeps the person's memory and scheduled tasks: small JSON files inside Arka (whose backups are off:
 * `allowBackup="false"`). One per process ([get]); each change is written at once (small files, atomically). The list of
 * MCP servers of 1.1.x is only kept, without its keys: Arka 2 connects to none. Its imported skills stay in their file
 * (`skills.json`), not read yet.
 */
class AgentStore private constructor(context: Context) {
    private val app = context.applicationContext
    private fun file(name: String) = File(app.filesDir, name)
    private fun read(name: String) = runCatching { file(name).takeIf { it.exists() }?.readText()?.take(2 * 1024 * 1024) }.getOrNull()
    private fun write(name: String, text: String): Boolean =
        runCatching { File(app.filesDir, "$name.part").apply { writeText(text) }.renameTo(file(name)) }.getOrDefault(false)

    @Volatile var facts = emptyList<Fact>(); private set
    @Volatile var memoryOn = true; private set
    @Volatile var tasks = emptyList<ScheduledTask>(); private set
    @Volatile var servers = emptyList<RemoteServer>(); private set

    init {
        MemoryRules.fromJson(read(MEMORY)).let { (f, on) -> facts = f; memoryOn = on }
        tasks = ScheduleRules.fromJson(read(TASKS))
        servers = ServerRules.fromJson(read(SERVERS))
    }

    private fun newId() = System.currentTimeMillis().let { if (it <= lastId) lastId + 1 else it }.also { lastId = it }
    private var lastId = 0L

    // Memory
    @Synchronized fun remember(text: String): MemoryRules.Change = MemoryRules.add(facts, text, newId(), System.currentTimeMillis()).also {
        if (it is MemoryRules.Change.Done) saveMemory(it.facts, memoryOn)
    }
    @Synchronized fun editFact(id: Long, text: String) = MemoryRules.edit(facts, id, text).also { if (it is MemoryRules.Change.Done) saveMemory(it.facts, memoryOn) }
    @Synchronized fun forget(id: Long) = saveMemory(MemoryRules.delete(facts, id), memoryOn)
    @Synchronized fun forgetAll() = saveMemory(emptyList(), memoryOn)
    @Synchronized fun switchMemory(on: Boolean) = saveMemory(facts, on)
    private fun saveMemory(list: List<Fact>, on: Boolean) { facts = list; memoryOn = on; write(MEMORY, MemoryRules.toJson(list, on)) }

    // Scheduled tasks
    @Synchronized fun saveTask(task: ScheduledTask): List<ScheduleRules.Problem> {
        val now = ZonedDateTime.now()
        val others = tasks.filterNot { it.id == task.id }
        val fixed = ScheduleRules.pinned(task.copy(id = if (task.id == 0L) newId() else task.id,
            created = if (task.created == 0L) System.currentTimeMillis() else task.created), now)
        val problems = ScheduleRules.problems(fixed, now, others.size)
        if (problems.isEmpty()) saveTasks(others + fixed)
        return problems
    }
    @Synchronized fun setTaskOn(id: Long, on: Boolean) {
        val now = ZonedDateTime.now()
        saveTasks(tasks.map { if (it.id != id) it else if (on) ScheduleRules.pinned(it.copy(on = true, lastRun = 0, created = System.currentTimeMillis(),
            date = it.date?.takeIf { d -> d.atTime(it.hour, it.minute).atZone(now.zone) > now }), now) else it.copy(on = false) })
    }
    @Synchronized fun deleteTask(id: Long) = saveTasks(tasks.filterNot { it.id == id })
    @Synchronized fun ran(id: Long, at: Long, answer: String) =
        saveTasks(tasks.map { if (it.id == id) it.copy(lastRun = at, lastAnswer = answer.take(ScheduleRules.MAX_ANSWER)) else it })
    @Synchronized fun reloadTasks() { tasks = ScheduleRules.fromJson(read(TASKS)) }
    private fun saveTasks(list: List<ScheduledTask>) { tasks = list; write(TASKS, ScheduleRules.toJson(list)); TaskAlarm.arm(app, list) }

    /**
     * «Borrar credenciales» ([com.zirakusa.gatewayhub.data.CredentialWipe]): every server and scheduled task off, no
     * trusted tools, no token left in an address. False when the files could not be written.
     */
    @Synchronized internal fun switchOffNetwork(): Boolean {
        val off = tasks.map { it.copy(on = false) }
        val bare = servers.map { it.copy(on = false, trusted = emptySet(), url = ServerRules.withoutSecrets(it.url)) }
        val ok = (off == tasks || write(TASKS, ScheduleRules.toJson(off))) && (bare == servers || write(SERVERS, ServerRules.toJson(bare)))
        if (ok) { tasks = off; servers = bare; TaskAlarm.arm(app, off) }
        return ok
    }

    companion object {
        const val MEMORY = "memory.json"
        const val TASKS = "tasks.json"
        const val SERVERS = "mcp_servers.json"
        // It holds the application context only (never an activity), so it can't leak a screen.
        @android.annotation.SuppressLint("StaticFieldLeak")
        @Volatile private var one: AgentStore? = null
        fun get(context: Context): AgentStore = one ?: synchronized(this) { one ?: AgentStore(context).also { one = it } }
    }
}
