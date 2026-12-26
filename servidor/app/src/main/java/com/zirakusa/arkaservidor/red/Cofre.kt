package com.zirakusa.arkaservidor.red

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import com.zirakusa.telefonoservidor.B64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Un secreto guardado. En las pruebas, en memoria. */
interface Cofre {
    fun lee(): String?
    fun guarda(que: String)
    fun borra()
}

/** Cerrado con AES-GCM; la clave que lo abre no sale del Keystore. Si el Keystore falla no se guarda nada, y nunca en claro. */
class CofreDelKeystore(private val ajustes: SharedPreferences, private val nombre: String) : Cofre {
    private fun llave(): SecretKey {
        val k = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (k.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    override fun lee(): String? = runCatching {
        val b = B64.lee(ajustes.getString(nombre, null) ?: return null)!!
        String(Cipher.getInstance(MODO).apply { init(Cipher.DECRYPT_MODE, llave(), GCMParameterSpec(128, b, 0, 12)) }.doFinal(b, 12, b.size - 12))
    }.getOrNull()

    override fun guarda(que: String) {
        val b = runCatching { Cipher.getInstance(MODO).apply { init(Cipher.ENCRYPT_MODE, llave()) }.let { it.iv + it.doFinal(que.toByteArray()) } }.getOrNull() ?: return borra()
        ajustes.edit { putString(nombre, B64.escribe(b)) }
    }

    override fun borra() = ajustes.edit(commit = true) { remove(nombre) }

    private companion object { const val ALIAS = "arka-servidor-red-1"; const val MODO = "AES/GCM/NoPadding" }
}
