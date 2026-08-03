package com.droidharbor.android

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object PairAuth {
    fun sign(code: String, timestamp: Long, type: String, requestId: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(code.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal("$timestamp:$type:$requestId".toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun valid(code: String, timestamp: Long, type: String, requestId: String, signature: String): Boolean {
        if (code.isBlank() || kotlin.math.abs(System.currentTimeMillis() - timestamp) > 60_000) return false
        val expected = sign(code, timestamp, type, requestId).toByteArray(Charsets.US_ASCII)
        val supplied = signature.lowercase().toByteArray(Charsets.US_ASCII)
        return MessageDigest.isEqual(expected, supplied) && ReplayProtector.accept(requestId)
    }
}
