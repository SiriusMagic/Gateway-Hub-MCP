package com.zirakusa.gatewayhub.revisar

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * Quién firmó un APK, según lo que trae escrito: el bloque de las firmas v2, v3 y v3.1 o, si no lo hay, META-INF (v1).
 * Aquí no se comprueba que la firma sea buena: eso lo hace Android ([Revisor]).
 */
internal class Firma(val esquemas: List<String>, val certificados: List<Certificado>) {
    class Certificado(val huella: String, val dueno: String, val dePruebas: Boolean)

    companion object {
        private const val V2 = 0x7109871a
        private const val V3 = 0xf05368c0.toInt()
        private const val V31 = 0x1b93ad61
        private const val TOPE = 16 shl 20

        fun de(z: Zip, g: Gasto): Firma {
            val esquemas = ArrayList<String>()
            val certs = LinkedHashMap<String, Certificado>()
            val bloques = try { bloques(z, g) } catch (_: Roto) { emptyMap() }
            val v1 = z.entradas.filter { e -> e.nombre.length < 200 && e.nombre.startsWith("META-INF/") && e.nombre.indexOf('/', 9) < 0 && e.nombre.substringAfterLast('.').uppercase() in setOf("RSA", "DSA", "EC") }
            if (v1.isNotEmpty()) esquemas += "v1"
            // El que manda en un Android de hoy es el más nuevo.
            for ((id, nombre) in listOf(V2 to "v2", V3 to "v3", V31 to "v3.1")) if (id in bloques) esquemas += nombre
            for (id in listOf(V31, V3, V2)) {
                val b = bloques[id] ?: continue
                try { firmantes(b, g) { der -> pon(certs, der) } } catch (_: Roto) {}
                if (certs.isNotEmpty()) break
            }
            if (certs.isEmpty()) for (e in v1.take(10)) try {
                val todos = CertificateFactory.getInstance("X.509").generateCertificates(ByteArrayInputStream(z.lee(e, 1 shl 20)))
                // Vienen también los que avalan: el que firma es el que no avala a otro de la lista.
                val x = todos.filterIsInstance<X509Certificate>().take(20)
                (x.firstOrNull { c -> x.none { it !== c && it.issuerX500Principal == c.subjectX500Principal } } ?: x.firstOrNull())?.let { pon(certs, it.encoded) }
            } catch (p: Parado) { throw p } catch (b: Basta) { throw b } catch (_: Exception) {}
            return Firma(esquemas, certs.values.toList())
        }

        private fun pon(certs: MutableMap<String, Certificado>, der: ByteArray) { val c = certificado(der); certs.putIfAbsent(c.huella, c) }

        fun certificado(der: ByteArray): Certificado {
            val quien = try { (CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate).subjectX500Principal.name } catch (_: Exception) { "" }
            return Certificado(huella(der), limpio(quien), quien.contains("CN=Android Debug"))
        }
        fun huella(b: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(b))
        fun hex(b: ByteArray): String { val s = StringBuilder(b.size * 2); for (x in b) { s.append("0123456789abcdef"[x.toInt() shr 4 and 15]).append("0123456789abcdef"[x.toInt() and 15]) }; return s.toString() }

        /** Justo antes del índice del ZIP: tamaño, parejas de número y valor, tamaño otra vez y una marca. */
        private fun bloques(z: Zip, g: Gasto): Map<Int, Bytes> {
            if (z.indice < 32) return emptyMap()
            val pie = Bytes(z.fuente.lee(z.indice - 24, 24))
            if (pie.i64(8) != 0x20676953204b5041L || pie.i64(16) != 0x3234206b636f6c42L) return emptyMap()
            val largo = pie.i64(0)
            if (largo < 24 || largo > TOPE || largo + 8 > z.indice) throw Roto("bloque de firma")
            val b = Bytes(z.fuente.lee(z.indice - largo, (largo - 24).toInt()))
            val hay = HashMap<Int, Bytes>()
            var p = 0
            while (p <= b.largo - 12) {
                g.paso()
                val n = b.i64(p)
                if (n < 4 || n > b.largo - p - 8) break
                hay.putIfAbsent(b.i32(p + 8), b.trozo(p + 12, n.toInt() - 4))
                p += 8 + n.toInt()
            }
            return hay
        }

        /** firmantes › firmante › datos firmados › (resúmenes, certificados…). El primer certificado es el del que firma. */
        private fun firmantes(b: Bytes, g: Gasto, da: (ByteArray) -> Unit) {
            val todos = conTamano(b, 0)
            var p = 0
            var n = 0
            while (p <= todos.largo - 4 && n++ < 10) {
                g.paso()
                val f = conTamano(todos, p)
                p += 4 + f.largo
                val datos = conTamano(f, 0)
                val resumenes = conTamano(datos, 0)
                val certs = conTamano(datos, 4 + resumenes.largo)
                val c = conTamano(certs, 0)
                if (c.largo > 1 shl 20) throw Roto("certificado")
                g.copia(c.largo)
                da(c.copia())
            }
        }
        private fun conTamano(b: Bytes, i: Int): Bytes { val n = b.sitio(i); return b.trozo(i + 4, n) }
    }
}
