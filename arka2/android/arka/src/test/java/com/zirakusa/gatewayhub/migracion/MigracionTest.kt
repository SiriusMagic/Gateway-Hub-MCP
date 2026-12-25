package com.zirakusa.gatewayhub.migracion

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** El `chats.json` de 1.1.2 solo se borra cuando sus chats ya están copiados. */
@RunWith(RobolectricTestRunner::class)
class MigracionTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val fichero = File(app.filesDir, ChatsAntiguos.FICHERO)
    private fun estado() = JSONObject(Migracion(app).estado())

    @Test fun antesDeAcabarLaCopiaNoSePuedeBorrar() {
        fichero.writeText("""{"chats":[]}""")
        val m = Migracion(app)
        assertFalse(m.borrarChats())
        m.chats(0)                                                                          // copia a medias: leer no la termina
        assertFalse(m.borrarChats())
        assertTrue(fichero.isFile)
        assertEquals(0L, estado().getLong("antiguo"))                                       // y la página no ofrece el botón

        assertTrue(m.chatsHechos(3, 1))
        val e = estado()
        assertEquals(listOf(3, 1, fichero.length().toInt()), listOf(e.getInt("chats"), e.getInt("danados"), e.getInt("antiguo")))
        assertTrue(fichero.isFile)                                                          // nada se borra solo
        assertTrue(m.borrarChats())
        assertFalse(fichero.exists())
        assertEquals(listOf(3, 1, 0), estado().let { listOf(it.getInt("chats"), it.getInt("danados"), it.getInt("antiguo")) })
        assertTrue(m.borrarChats())                                                         // dos veces: ya no está
        assertTrue(JSONObject(m.chats(0)).getBoolean("hecho"))
    }
}
