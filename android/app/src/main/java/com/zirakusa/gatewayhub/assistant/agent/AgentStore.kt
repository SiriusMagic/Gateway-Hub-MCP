package com.zirakusa.gatewayhub.assistant.agent

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zirakusa.gatewayhub.data.KeystoreSecret
import java.io.File
import java.time.ZonedDateTime

/**
 * Where Arka keeps the person's memory, skills, scheduled tasks and MCP servers: small JSON files inside Arka (whose
 * backups are off: `allowBackup="false"`) and, for a server's header value, the Keystore. One per process ([get]); the
 * screens read its state, and each change is written at once (small files, atomically).
 */
class AgentStore private constructor(context: Context) {
    private val app = context.applicationContext
    private fun file(name: String) = File(app.filesDir, name)
    private fun read(name: String) = runCatching { file(name).takeIf { it.exists() }?.readText()?.take(2 * 1024 * 1024) }.getOrNull()
    private fun write(name: String, text: String): Boolean =
        runCatching { File(app.filesDir, "$name.part").apply { writeText(text) }.renameTo(file(name)) }.getOrDefault(false)

    var facts by mutableStateOf(emptyList<Fact>()); private set
    var memoryOn by mutableStateOf(true); private set
    var skills by mutableStateOf(emptyList<Skill>()); private set
    var tasks by mutableStateOf(emptyList<ScheduledTask>()); private set
    var servers by mutableStateOf(emptyList<RemoteServer>()); private set

    init {
        MemoryRules.fromJson(read(MEMORY)).let { (f, on) -> facts = f; memoryOn = on }
        skills = SkillRules.fromJson(read(SKILLS))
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

    // Skills
    @Synchronized fun importSkill(bytes: ByteArray, fileName: String): SkillRules.Refusal? =
        when (val p = SkillRules.parse(bytes, fileName, newId())) {
            is SkillRules.Parsed.No -> p.why
            is SkillRules.Parsed.Ok -> SkillRules.add(skills, p.skill).let { (list, why) -> if (why == null) saveSkills(list); why }
        }
    @Synchronized fun setSkillOn(id: Long, on: Boolean) = saveSkills(skills.map { if (it.id == id) it.copy(on = on) else it })
    @Synchronized fun deleteSkill(id: Long) = saveSkills(skills.filterNot { it.id == id })
    private fun saveSkills(list: List<Skill>) { skills = list; write(SKILLS, SkillRules.toJson(list)) }

    /** What every chat's system prompt gets from here (memory, if on, then skills); empty when there is nothing. */
    fun context(): String = listOf(MemoryRules.prompt(facts, memoryOn), SkillRules.prompt(skills)).filter { it.isNotEmpty() }.joinToString("\n\n")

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

    // MCP servers
    private fun secret(id: Long) = KeystoreSecret(app, "mcp_server_$id")
    fun headerValue(server: RemoteServer): String? = if (server.header.isEmpty()) null else secret(server.id).load()

    /** Adds or changes a server; the header value is sealed in the Keystore (blank keeps the one saved). */
    @Synchronized fun saveServer(server: RemoteServer, value: String): List<ServerRules.Problem> {
        val s = server.copy(id = if (server.id == 0L) newId() else server.id, name = server.name.trim(), url = server.url.trim(), header = server.header.trim())
        val keep = value.isBlank() && s.header.isNotEmpty() && secret(s.id).present
        val problems = ServerRules.problems(s, if (keep) "kept" else value, servers)
        if (problems.isNotEmpty()) return problems
        if (s.header.isEmpty()) secret(s.id).clear()
        else if (!keep && !secret(s.id).save(value.trim())) return listOf(ServerRules.Problem.SECRET)
        saveServers(servers.filterNot { it.id == s.id } + s)
        return emptyList()
    }
    @Synchronized fun setServerOn(id: Long, on: Boolean) = saveServers(servers.map { if (it.id == id) it.copy(on = on) else it })
    @Synchronized fun trust(id: Long, tool: String, trusted: Boolean) =
        saveServers(servers.map { if (it.id == id) it.copy(trusted = if (trusted) it.trusted + tool else it.trusted - tool) else it })
    @Synchronized fun deleteServer(id: Long) { secret(id).clear(); saveServers(servers.filterNot { it.id == id }) }
    /**
     * «Borrar credenciales» ([com.zirakusa.gatewayhub.data.CredentialWipe]): every server and scheduled task off, no
     * trusted tools, no token left in an address. False when the files could not be written.
     */
    @Synchronized internal fun switchOffNetwork(): Boolean {
        val off = tasks.map { it.copy(on = false) }
        val bare = servers.map { it.copy(on = false, trusted = emptySet(), url = ServerRules.withoutSecrets(it.url)) }
        val ok = (off == tasks || write(TASKS, ScheduleRules.toJson(off))) && (bare == servers || write(SERVERS, ServerRules.toJson(bare)))
        if (ok) { tasks = off; servers = bare }
        TaskAlarm.arm(app, off)
        return ok
    }
    private fun saveServers(list: List<RemoteServer>) { servers = list; write(SERVERS, ServerRules.toJson(list)) }

    /**
     * Everything a backup restores, all or nothing ([AtomicFiles]): the files are written aside and swapped in together,
     * the previous ones kept until the swap is done. Only then are the current servers' header values deleted and the
     * screens updated. Servers come back switched off, with no trusted tools and no header values. False: nothing changed.
     */
    @Synchronized internal fun restore(p: BackupRules.Parts): Boolean {
        val ok = AtomicFiles.replace(app.filesDir, mapOf(
            MEMORY to MemoryRules.toJson(p.facts, p.memoryOn), SKILLS to SkillRules.toJson(p.skills),
            TASKS to ScheduleRules.toJson(p.tasks), SERVERS to ServerRules.toJson(p.servers),
            com.zirakusa.gatewayhub.assistant.ChatHistory.FILE to com.zirakusa.gatewayhub.assistant.ChatHistory.toJson(p.chats),
        ))
        if (!ok) return false
        servers.forEach { secret(it.id).clear() }
        facts = p.facts; memoryOn = p.memoryOn; skills = p.skills; tasks = p.tasks; servers = p.servers
        TaskAlarm.arm(app, p.tasks)
        return true
    }

    companion object {
        const val MEMORY = "memory.json"
        const val SKILLS = "skills.json"
        const val TASKS = "tasks.json"
        const val SERVERS = "mcp_servers.json"
        // It holds the application context only (never an activity), so it can't leak a screen.
        @android.annotation.SuppressLint("StaticFieldLeak")
        @Volatile private var one: AgentStore? = null
        fun get(context: Context): AgentStore = one ?: synchronized(this) { one ?: AgentStore(context).also { one = it } }
    }
}
