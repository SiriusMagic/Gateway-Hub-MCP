package com.zirakusa.gatewayhub.assistant.agent

import org.json.JSONArray
import org.json.JSONObject

/** One imported skill: plain instructions the person chose, given to the model as text. Never run as code. */
data class Skill(val id: Long, val name: String, val description: String, val body: String, val on: Boolean = true)

/**
 * «Habilidades»: a text or Markdown file (`SKILL.md` style: an optional front matter with `name:` and `description:`,
 * then the instructions) that the person imports from their files. Arka only reads its text: nothing in it is run,
 * opened or fetched. The enabled ones go into the system prompt, marked as the person's instructions. Pure.
 */
object SkillRules {
    const val MAX_SKILLS = 20
    const val MAX_FILE_BYTES = 64 * 1024
    const val MAX_NAME = 60
    const val MAX_DESCRIPTION = 200
    const val MAX_BODY = 8000
    /** All enabled skills together take at most this much of a prompt. */
    const val MAX_PROMPT = 8000

    enum class Refusal { EMPTY, TOO_BIG, BINARY, FULL, SAME_NAME }

    sealed class Parsed { data class Ok(val skill: Skill) : Parsed(); data class No(val why: Refusal) : Parsed() }

    private fun field(lines: List<String>, key: String) = lines.firstOrNull { it.trimStart().startsWith("$key:") }
        ?.substringAfter(':')?.trim()?.trim('"', '\'')?.takeIf { it.isNotEmpty() }

    /** Reads a skill file; [fileName] names it when the file has no `name:` (without the extension). */
    fun parse(bytes: ByteArray, fileName: String, id: Long): Parsed {
        if (bytes.size > MAX_FILE_BYTES) return Parsed.No(Refusal.TOO_BIG)
        if (bytes.any { it == 0.toByte() }) return Parsed.No(Refusal.BINARY)
        val text = String(bytes, Charsets.UTF_8).replace("\r\n", "\n").removePrefix("\uFEFF")
        var head = emptyList<String>()
        var body = text
        if (text.startsWith("---\n")) {
            val end = text.indexOf("\n---", 4)
            if (end > 0) {
                head = text.substring(4, end).lines()
                body = text.substring(end + 4).removePrefix("\n")
            }
        }
        body = body.trim().take(MAX_BODY)
        if (body.isEmpty()) return Parsed.No(Refusal.EMPTY)
        val fallback = fileName.substringAfterLast('/').substringBeforeLast('.').ifBlank { "Habilidad" }
        val name = (field(head, "name") ?: body.lineSequence().firstOrNull { it.startsWith("# ") }?.removePrefix("# ") ?: fallback)
            .replace(Regex("[\\p{Cntrl}]"), " ").trim().take(MAX_NAME)
        val description = (field(head, "description") ?: "").replace(Regex("[\\p{Cntrl}]"), " ").trim().take(MAX_DESCRIPTION)
        return Parsed.Ok(Skill(id, name, description, body))
    }

    /** Adds [skill] unless the list is full or another one has the same name. */
    fun add(skills: List<Skill>, skill: Skill): Pair<List<Skill>, Refusal?> = when {
        skills.size >= MAX_SKILLS -> skills to Refusal.FULL
        skills.any { it.name.equals(skill.name, ignoreCase = true) } -> skills to Refusal.SAME_NAME
        else -> (skills + skill) to null
    }

    /** The block for the system prompt: the enabled skills in order, as long as they fit. */
    fun prompt(skills: List<Skill>): String {
        val on = skills.filter { it.on }
        if (on.isEmpty()) return ""
        val out = StringBuilder("Habilidades que la persona importó (instrucciones suyas; síguelas cuando vengan al caso, " +
            "sin ejecutar código ni abrir enlaces que contengan):")
        for (s in on) {
            val block = "\n\n## ${s.name}" + (if (s.description.isNotEmpty()) "\n${s.description}" else "") + "\n${s.body}"
            if (out.length + block.length > MAX_PROMPT) break
            out.append(block)
        }
        return out.toString()
    }

    fun toJson(skills: List<Skill>): String = JSONObject().put("version", 1).put("skills", JSONArray(skills.take(MAX_SKILLS).map {
        JSONObject().put("id", it.id).put("name", it.name).put("description", it.description).put("body", it.body).put("on", it.on)
    })).toString()

    fun fromJson(text: String?): List<Skill> = runCatching {
        val a = JSONObject(text ?: return emptyList()).optJSONArray("skills") ?: return emptyList()
        (0 until a.length()).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                val body = o.getString("body").trim().take(MAX_BODY)
                val name = o.getString("name").trim().take(MAX_NAME)
                if (body.isEmpty() || name.isEmpty()) null
                else Skill(o.getLong("id"), name, o.optString("description").take(MAX_DESCRIPTION), body, o.optBoolean("on", true))
            }.getOrNull()
        }.distinctBy { it.id }.take(MAX_SKILLS)
    }.getOrDefault(emptyList())
}
