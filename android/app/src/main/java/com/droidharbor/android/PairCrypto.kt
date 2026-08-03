package com.droidharbor.android

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object PairCrypto {
    private fun key(code: String) = SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(code.toByteArray()), "AES")
    fun encrypt(code: String, plain: ByteArray): ByteArray {
        require(code.isNotBlank())
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(code), GCMParameterSpec(128, nonce))
        return nonce + cipher.doFinal(plain)
    }
    fun decrypt(code: String, sealed: ByteArray): ByteArray {
        require(code.isNotBlank() && sealed.size >= 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(code), GCMParameterSpec(128, sealed.copyOfRange(0, 12)))
        return cipher.doFinal(sealed.copyOfRange(12, sealed.size))
    }
}
