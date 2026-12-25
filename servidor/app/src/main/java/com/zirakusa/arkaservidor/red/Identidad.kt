package com.zirakusa.arkaservidor.red

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.zirakusa.telefonoservidor.B64
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.security.auth.x500.X500Principal

/** La clave del servidor: la crea el Keystore de Android, no sale de él, y con ella un certificado propio. */
class Identidad private constructor(val clave: PrivateKey, val certificado: X509Certificate) {
    /** Lo que Arka comprueba antes de decir nada. */
    val huella: ByteArray get() = MessageDigest.getInstance("SHA-256").digest(certificado.encoded)

    companion object {
        private const val ALIAS = "arka-servidor-1"

        @Synchronized fun abre(): Identidad {
            val almacen = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            fun lee(): Identidad? = Identidad(almacen.getKey(ALIAS, null) as? PrivateKey ?: return null, almacen.getCertificate(ALIAS) as? X509Certificate ?: return null)
            // Si la que hay no se puede leer, se hace otra: los teléfonos emparejados tendrán que escanear de nuevo.
            runCatching { lee() }.getOrNull()?.let { return it }
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    // Sin nombre del teléfono: el certificado lo ve cualquiera de la Wi-Fi que llame.
                    .setCertificateSubject(X500Principal("CN=Arka Servidor"))
                    .setCertificateSerialNumber(BigInteger(1, Emparejados.azar(16)))
                    .setCertificateNotBefore(Date(System.currentTimeMillis() - 86_400_000L))
                    .setCertificateNotAfter(Date(System.currentTimeMillis() + 30 * 365 * 86_400_000L))
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .build())
            }.generateKeyPair()
            return checkNotNull(lee())
        }

        /** Las primeras letras de la huella, para que la persona la compare a ojo. */
        fun corta(huella: ByteArray) = B64.escribe(huella).take(8)
    }
}
