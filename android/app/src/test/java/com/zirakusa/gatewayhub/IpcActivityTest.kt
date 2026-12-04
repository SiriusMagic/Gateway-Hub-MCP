package com.zirakusa.gatewayhub

import android.os.Bundle
import com.zirakusa.gatewayhub.assistant.local.IpcActivity
import com.zirakusa.gatewayhub.assistant.local.IpcOrigin
import com.zirakusa.gatewayhub.assistant.local.IpcResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** «Analítica y actividad IPC»: each call to an app, how it ended, from where; never its arguments. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IpcActivityTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val call = """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"calc_add","arguments":{"numbers":[1,2]}}}"""

    @Test fun resultsAreClassified() {
        assertEquals(IpcResult.SUCCESS, IpcActivity.result(Bundle().apply { putString("response", """{"result":{"structuredContent":{}}}""") }))
        assertEquals(IpcResult.ERROR, IpcActivity.result(Bundle().apply { putString("response", """{"result":{"isError":true}}""") }))
        assertEquals(IpcResult.DENIED, IpcActivity.result(Bundle().apply { putString("error", "IPC_OFF") }))
        assertEquals(IpcResult.DENIED, IpcActivity.result(Bundle().apply { putString("error", "BAD_MAC") }))
        assertEquals(IpcResult.ERROR, IpcActivity.result(null))
        assertEquals("calc_add", IpcActivity.tool(call)); assertEquals("tools/list", IpcActivity.tool("""{"method":"tools/list"}"""))
    }

    @Test fun writtenNewestFirstWithoutArguments() {
        IpcActivity.clear(context)
        IpcActivity.add(context, "com.zirakusa.calculadora", IpcActivity.tool(call), 12, IpcOrigin.VOICE, IpcResult.SUCCESS, null, at = 1)
        IpcActivity.add(context, "com.zirakusa.notas", "notes_create", 3, IpcOrigin.BRIDGE, IpcResult.DENIED, "IPC_OFF", at = 2)
        val log = IpcActivity.read(context)
        assertEquals(listOf("notes_create", "calc_add"), log.map { it.tool })
        assertEquals("puente", log[0].origin); assertEquals("IPC_OFF", log[0].code); assertNull(log[1].code)
        assertEquals(12, log[1].ms)
        assertFalse(context.getSharedPreferences("ipc_activity", 0).getString("log", "")!!.contains("numbers"))
        assertEquals(emptyList<Any>(), IpcActivity.parse("roto"))
    }
}
