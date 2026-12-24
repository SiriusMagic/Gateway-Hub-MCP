package com.zirakusa.gatewayhub.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * One secret (an API key) sealed with AES-GCM; its key lives in the Android Keystore and never leaves it. Stored in its
 * own preferences file, out of backups. Never logged.
 */
class KeystoreSecret(context: Context, private val name: String) {
    private val prefs = context.getSharedPreferences("secret_$name", Context.MODE_PRIVATE)
    private val alias = "gateway_hub_secret_$name"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }

    val present get() = prefs.contains(VALUE)

    fun load(): String? = runCatching {
        val sealed = Base64.decode(prefs.getString(VALUE, null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12)) }
        String(cipher.doFinal(sealed, 12, sealed.size - 12))
    }.getOrNull()

    /** False when the Keystore refused (nothing is stored then, never in plain text). */
    fun save(value: String): Boolean = runCatching {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(value.toByteArray())
        prefs.edit { putString(VALUE, Base64.encodeToString(sealed, Base64.NO_WRAP)) }
    }.isSuccess

    /** Written at once: a deleted key must not survive the process ending. */
    fun clear() { prefs.edit(commit = true) { clear() } }

    private companion object {
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val VALUE = "sealed"
    }
}
