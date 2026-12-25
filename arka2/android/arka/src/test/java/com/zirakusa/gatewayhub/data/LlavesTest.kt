package com.zirakusa.gatewayhub.data

import java.text.Normalizer
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Frases de recuperación y claves de API: no salen, y un texto normal sale entero. Todas las claves se inventan aquí. */
@RunWith(RobolectricTestRunner::class)
class LlavesTest {
    private val azar = Random(2026)
    private fun lista(cual: String) = Llaves::class.java.getResourceAsStream("bip39-$cual.txt")!!.bufferedReader().readLines().filter { it.isNotBlank() }
    private val listas = listOf("en", "es").map(::lista)
    private val letras = ('a'..'z') + ('A'..'Z') + ('0'..'9')
    private fun raro(n: Int, de: List<Char> = letras) = "7Q" + (3..n).map { de.random(azar) }.joinToString("")

    private fun palabras(s: String) = Regex("\\p{L}+").findAll(Normalizer.normalize(s, Normalizer.Form.NFC).lowercase()).map { it.value }.toList()
    /** Ninguna de las palabras de la frase, en ningún sitio de lo que sale. */
    private fun tapa(dicho: String, frase: List<String>) {
        val sale = ExitFilter.clean(dicho)
        assertTrue("$dicho → $sale", palabras(sale).none { it in frase.map { f -> Normalizer.normalize(f, Normalizer.Form.NFC) } })
    }

    @Test fun lasFrasesDeRecuperacion() {
        for (lista in listas) for (n in listOf(12, 15, 18, 21, 24)) repeat(20) {
            val f = List(n) { lista.random(azar) }
            tapa(f.joinToString(" "), f)
            tapa(f.joinToString(", "), f)
            tapa(f.joinToString("\n"), f)
            tapa(f.joinToString(" ").uppercase(), f)
            tapa(Normalizer.normalize(f.joinToString(" "), Normalizer.Form.NFD), f)
            tapa(f.withIndex().joinToString("\n") { (i, p) -> "${i + 1}. $p" }, f)
            tapa(f.withIndex().joinToString("; ") { (i, p) -> "Palabra ${i + 1}: $p" }, f)
            tapa(f.withIndex().joinToString(" ") { (i, p) -> "${i + 1})$p" }, f)
            tapa("Mi monedero:\n\n" + f.chunked(4).joinToString("\n") { it.joinToString(" | ") } + "\n\n¿Es válido?", f)
            tapa(f.joinToString("\u200B ") { it.toList().joinToString("\u200B") }, f)
            tapa(f.dropLast(1).joinToString(" ") + " y " + f.last(), f)
        }
    }

    @Test fun repartidasEnUnaListaOEnVariosMensajes() {
        for (lista in listas) {
            val f = List(12) { lista.random(azar) }
            fun limpio(s: String) = assertTrue(s, palabras(s).none { it in f })
            limpio(ExitFilter.clean(JSONObject().put("lista", JSONArray(f))).toString())
            limpio(ExitFilter.clean(JSONObject().also { o -> f.forEachIndexed { i, p -> o.put("${i + 1}", p) } }).toString())
            val m = JSONArray().also { a -> f.chunked(3).forEach { a.put(JSONObject().put("role", "user").put("content", it.joinToString(" "))) } }
            val sale = ExitFilter.request(JSONObject().put("messages", m)).getJSONArray("messages")
            for (i in 0 until sale.length()) limpio(sale.getJSONObject(i).getString("content"))
        }
    }

    @Test fun lasClavesDeApi() {
        val claves = listOf("sk-" + raro(48), "sk-proj-" + raro(90) + "_-" + raro(20), "sk-ant-api03-" + raro(80), "sk_live_" + raro(24), "gsk_" + raro(40), "hf_" + raro(34),
            "ghp_" + raro(36), "gho_" + raro(36), "github_pat_" + raro(22) + "_" + raro(50), "glpat-" + raro(20), "AIza" + raro(35), "AKIA" + raro(16, ('A'..'Z') + ('0'..'9')),
            "ASIA" + raro(16, ('A'..'Z') + ('0'..'9')), "xoxb-" + raro(12) + "-" + raro(24), "SG." + raro(22) + "." + raro(43), "npm_" + raro(36), "123456789:AA" + raro(33),
            "eyJ" + raro(30) + ".eyJ" + raro(60) + "." + raro(43), "eyJ" + raro(30) + ".eyJ" + raro(60) + ".")
        for (k in claves) for (dicho in listOf(k, "mira $k qué hago", "\"$k\"", "OPENAI=$k\n", "export X='$k';", "https://x.example/?q=$k&b=1", "Bearer $k", "($k)", "$k,$k", "clave:$k", k.chunked(8).joinToString("\u200B"))) {
            val sale = ExitFilter.clean(dicho)
            for (trozo in k.filter { it.isLetterOrDigit() }.windowed(8)) assertFalse("$dicho → $sale", trozo in sale.filter { it.isLetterOrDigit() })
        }
        // Dentro de un JSON escrito como texto, y dicha por el modelo del teléfono en una respuesta anterior.
        val k = claves[0]
        val cuerpo = JSONObject().put("messages", JSONArray().put(JSONObject().put("role", "assistant").put("content", "Tu clave es así: $k"))
            .put(JSONObject().put("role", "user").put("content", JSONObject().put("valor", k).toString())))
        assertFalse(k.takeLast(20) in ExitFilter.request(cuerpo).toString())
    }

    @Test fun losBloquesDeClavePrivada() {
        val dentro = List(6) { raro(64) }
        for (tipo in listOf("PRIVATE KEY", "RSA PRIVATE KEY", "EC PRIVATE KEY", "OPENSSH PRIVATE KEY", "ENCRYPTED PRIVATE KEY", "PGP PRIVATE KEY BLOCK"))
            for (salto in listOf("\n", "\r\n", "\\n", " ", "\n        ")) for (entera in listOf(true, false)) {
                val sale = ExitFilter.clean("Mira:\n-----BEGIN $tipo-----$salto" + dentro.joinToString(salto) + if (entera) "$salto-----END $tipo-----\nqué opinas" else "")
                for (d in dentro) assertFalse(sale, d.windowed(10).any { it in sale })
                assertTrue(sale, sale.startsWith("Mira:")); if (entera) assertTrue(sale, sale.endsWith("qué opinas"))
            }
        // Un bloque cortado no se lleva por delante el mensaje siguiente; uno público no es secreto.
        val m = JSONArray().put(JSONObject().put("role", "user").put("content", "-----BEGIN PRIVATE KEY-----\n${dentro[0]}")).put(JSONObject().put("role", "user").put("content", "¿Me ayudas con esto?"))
        val sale = ExitFilter.request(JSONObject().put("messages", m)).getJSONArray("messages")
        assertFalse(dentro[0].take(10) in sale.toString()); assertEquals("¿Me ayudas con esto?", sale.getJSONObject(1).getString("content"))
    }

    @Test fun unTextoNormalSaleEntero() {
        val textos = listOf(
            "Ayer salimos temprano hacia la playa con mis primos. El camino era largo, pero la música ayudó a que el viaje fuera agradable. Al llegar compramos fruta, agua y pan para todo el día, y después buscamos una sombra tranquila donde dejar las cosas.",
            "La historia del café empieza en las montañas de Etiopía. Cuenta la leyenda que un pastor notó que sus cabras bailaban después de comer unos frutos rojos. Con el tiempo, los monjes aprendieron a tostar el grano y a preparar una bebida oscura que les ayudaba a rezar de noche.",
            "Lista de la compra: arroz, aceite, leche, queso, pan, huevos, tomate, cebolla, pollo, sal, azúcar, jabón, papel, fruta, yogur y detergente.",
            "Colores para la pared: rojo, azul, verde, amarillo, blanco, negro, gris, rosa, naranja, violeta, marrón y turquesa.",
            "The quick brown fox jumps over the lazy dog while the old farmer watches from the window. It was a cold morning, and nobody in the village expected the train to arrive on time, because the snow had covered the tracks during the night.",
            "To install the package, open a terminal and run the command below. If the build fails, check that you have the right version of the tool, clean the cache and try again. Most errors are caused by an old file that was left behind.",
            "Our team will review the budget next week. Please bring any question about travel, food or office space, and remember that every manager must approve the final version before Friday.",
            "Shopping list: rice, oil, milk, cheese, bread, eggs, tomato, onion, chicken, salt, sugar, soap, paper towels, fruit, yogurt and detergent.",
            "import sk-learn-preprocessing-example-package y usa la clase GridSearchCV", "El fichero se llama hf_transformers_example_notebook.ipynb", "eyJ es como empieza un JSON en base64",
            "-----BEGIN CERTIFICATE-----\nMIIBszCCAVmgAwIBAgIUXq\n-----END CERTIFICATE-----", "El commit es 3f1c0e8b9ad24f6c8e5b7a901d2c3e4f5a6b7c8d",
        )
        for (t in textos) assertEquals(t, ExitFilter.clean(t))
        // Once palabras de la lista seguidas no son una frase de recuperación.
        for (l in listas) l.shuffled(azar).take(11).joinToString(" ").let { assertEquals(it, ExitFilter.clean(it)) }
        // Las frases de las pruebas del chat, todas juntas.
        val charla = javaClass.getResourceAsStream("/charla.txt")!!.bufferedReader().readText()
        assertTrue(Llaves.busca(Secrets.Folded(charla)).isEmpty())
    }

    @Test fun unTextoEnormeNoLoPara() {
        val t = System.nanoTime()
        for (malo in listOf("sk-".repeat(100_000), "-----begin ".repeat(30_000), "-----begin private key-----".repeat(10_000), "eyj".repeat(100_000), "zoo ".repeat(100_000), "a.".repeat(150_000)))
            ExitFilter.clean(malo)
        assertTrue((System.nanoTime() - t) / 1e9 < 20)
    }
}
