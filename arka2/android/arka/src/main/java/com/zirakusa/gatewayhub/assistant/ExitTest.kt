package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.data.ExitRules
import com.zirakusa.gatewayhub.data.InternetExit
import org.json.JSONArray
import org.json.JSONObject

/** «Probar»: one word asked, and an answer in the right shape. */
internal object ExitTest {
    fun run(chat: (String) -> String) {
        val body = JSONObject().put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Responde solo: ok")))
            .put("max_tokens", 16).put("stream", false).toString()
        ExitRules.content(chat(body)) ?: throw InternetExit.Failed(InternetExit.Failure.FORMAT)
    }
}
