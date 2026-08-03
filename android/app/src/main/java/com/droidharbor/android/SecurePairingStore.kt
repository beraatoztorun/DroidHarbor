package com.droidharbor.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores the pairing secret encrypted by a non-exportable Android Keystore key. */
object SecurePairingStore {
    private const val PREFS = "droidharbor_secure_pairing"
    private const val VALUE = "encrypted_pair_code"
    private const val KEY_ALIAS = "droidharbor_pairing_key_v1"
    private const val LEGACY_PREFS = "droidharbor_connection"
    private const val LEGACY_VALUE = "pair_code"

    fun save(context: Context, code: String) {
        val normalized = code.trim().uppercase()
        if (normalized.isBlank()) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(VALUE).apply()
            removeLegacy(context)
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val payload = cipher.iv + cipher.doFinal(normalized.toByteArray(Charsets.UTF_8))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(VALUE, Base64.encodeToString(payload, Base64.NO_WRAP)).apply()
        removeLegacy(context)
    }

    fun read(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val encoded = prefs.getString(VALUE, null)
        if (encoded != null) {
            return runCatching {
                val payload = Base64.decode(encoded, Base64.NO_WRAP)
                require(payload.size > 28)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, payload.copyOfRange(0, 12)))
                String(cipher.doFinal(payload.copyOfRange(12, payload.size)), Charsets.UTF_8)
            }.getOrElse {
                prefs.edit().remove(VALUE).apply()
                ""
            }
        }

        // One-time migration from the old private preference, then erase plaintext.
        val legacy = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
            .getString(LEGACY_VALUE, "").orEmpty()
        if (legacy.isNotBlank()) save(context, legacy)
        return legacy
    }

    fun clear(context: Context) = save(context, "")

    private fun removeLegacy(context: Context) {
        context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE).edit().remove(LEGACY_VALUE).apply()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            generateKey()
        }
    }
}
