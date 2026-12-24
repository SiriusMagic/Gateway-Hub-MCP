package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.local.McpSelection
import com.zirakusa.gatewayhub.assistant.local.McpTool
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LocalAssistantTest {
    @Test fun onlyAcceptsDiscoveredToolsAndValidatesTheExactArguments() {
        val list = tool("notes_list", true)
        val create = tool("notes_create", false)
        val tools = listOf(list, create)

        fun choose(answer: String) = McpSelection.parse(answer, tools)
        assertTrue(choose("""{"tool":"notes_list","arguments":{"title":"Viaje"}}""")!!.tool.readOnly)
        assertFalse(choose("""{"tool":"notes_create","arguments":{"title":"Viaje"}}""")!!.tool.readOnly)
        assertNull(choose("""{"tool":"notes_delete","arguments":{"title":"Viaje"}}"""))
        assertNull(choose("""{"tool":"notes_create","arguments":{}}"""))
        assertNull(choose("""{"tool":"notes_create","arguments":{"title":123}}"""))
        assertNull(choose("""{"tool":"notes_create","arguments":{"title":"Viaje","unexpected":true}}"""))
        assertNull(choose("""{"tool":"notes_create","arguments":{"title":"Viaje"}} otra acción"""))
        assertNotNull(McpSelection.parse("```json\n" + """{"tool":"notes_list","arguments":{"title":"Viaje"}}""" + "\n```", tools))
    }

    private fun tool(name: String, readOnly: Boolean) = McpTool.parse(JSONObject(
        """{"name":"$name","annotations":{"readOnlyHint":$readOnly},"inputSchema":
            {"type":"object","required":["title"],"properties":{"title":{"type":"string","maxLength":50}},"additionalProperties":false}}"""
    ))!!
}
