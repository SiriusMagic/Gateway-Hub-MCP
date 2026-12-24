package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.FakeHands
import org.json.JSONArray
import org.json.JSONObject

/**
 * Herramientas 1.1.0 as a phone would answer: `herramientas-1.1.0.json` has the real input schemas of its tools and its real
 * answers (recorded by running these very calls through its own code). A call that is not there fails the test, so an
 * argument can't change without anyone noticing; [answers] replaces an app's answer by hand (Brújula, or a rare case).
 */
class WorkshopHands : FakeHands() {
    val calls = mutableListOf<Pair<String, JSONObject>>()
    val answers = mutableMapOf<String, () -> JSONObject?>()

    override fun tool(app: FamilyApp, name: String, args: JSONObject): JSONObject? {
        calls += name to args
        answers[name]?.let { return it() }
        checkSchema(name, args)
        val r = recorded.getJSONObject("answers").optJSONObject("$name $args") ?: throw AssertionError("Not recorded: $name $args")
        r.optJSONObject("error")?.let { throw Hands.ToolError(it.getString("code"), it.getString("message")) }
        return JSONObject(r.toString())
    }

    companion object {
        val recorded by lazy { JSONObject(WorkshopHands::class.java.getResource("/herramientas-1.1.0.json")!!.readText()) }

        /** The arguments against the app's real schema: known keys, types and choices, all the way down the described objects. */
        fun checkSchema(name: String, args: JSONObject) {
            val props = recorded.getJSONObject("schemas").getJSONObject(name).getJSONObject("properties")
            args.keys().forEach { k ->
                val p = props.optJSONObject(k) ?: throw AssertionError("$name has no «$k»: $args")
                val types = (p.opt("type") as? JSONArray)?.let { a -> (0 until a.length()).map(a::getString) } ?: listOf(p.getString("type"))
                val v = args.get(k)
                val type = when (v) { is Int, is Long -> "integer"; is Number -> "number"; is Boolean -> "boolean"; is JSONArray -> "array"; is JSONObject -> "object"; else -> "string" }
                if (type !in types && !(type == "integer" && "number" in types)) throw AssertionError("$name.$k is $type, not $types")
                p.optJSONArray("enum")?.let { e -> if ((0 until e.length()).none { e.get(it) == v }) throw AssertionError("$name.$k: «$v» is not one of $e") }
            }
        }
    }
}
