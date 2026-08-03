package com.droidharbor.android

import android.content.Context
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.InetAddress
import java.net.Socket
import java.util.UUID
import android.util.Base64

object EventSender {
    private const val PREFS = "droidharbor_connection"
    private const val HOST = "mac_host"
    private const val PORT = 47_831

    fun saveHost(context: Context, host: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(HOST, host).apply()
    }

    fun savedHost(context: Context): String? =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(HOST, null)

    fun savePairCode(context: Context, code: String) {
        SecurePairingStore.save(context, code)
    }

    fun pairCode(context: Context): String =
        SecurePairingStore.read(context)

    fun clearPairing(context: Context) {
        SecurePairingStore.clear(context)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(HOST).apply()
    }

    fun send(context: Context, event: JSONObject): Boolean {
        return request(context, event)?.optBoolean("ok", false) == true
    }

    fun request(context: Context, event: JSONObject): JSONObject? {
        val host = savedHost(context) ?: error("Once Mac IP'sini kaydet")
        return requestHost(context, host, event)
    }

    fun verifyAndSaveHost(context: Context, host: String): Boolean {
        if (pairCode(context).length != 12) return false
        val probe = JSONObject().put("type", "presence").put("title", "DroidHarbor").put("body", "Doğrulama")
        val verified = runCatching { requestHost(context, host, probe)?.optBoolean("ok", false) == true }.getOrDefault(false)
        if (verified) saveHost(context, host)
        return verified
    }

    private fun requestHost(context: Context, host: String, event: JSONObject): JSONObject? {
        val code = pairCode(context)
        require(code.length == 12) { "Önce güvenli eşleştirmeyi tamamla" }
        val address = InetAddress.getByName(host)
        require(LocalNetworkPolicy.allows(address)) { "Yalnızca yerel ağdaki Mac adreslerine bağlanılabilir" }
        val timestamp = event.optLong("timestamp", System.currentTimeMillis())
        val requestId = UUID.randomUUID().toString()
        event.put("timestamp", timestamp)
        event.put("requestId", requestId)
        event.put("auth", PairAuth.sign(code, timestamp, event.optString("type"), requestId))
        Socket().use { socket ->
            socket.connect(InetSocketAddress(address, PORT), 3_000)
            socket.soTimeout = 3_000
            val writer = socket.getOutputStream().bufferedWriter()
            writer.write(Base64.encodeToString(PairCrypto.encrypt(code, event.toString().toByteArray()), Base64.NO_WRAP))
            writer.newLine()
            writer.flush()
            val response = socket.getInputStream().bufferedReader().readLine()
            return response?.let { runCatching { JSONObject(String(PairCrypto.decrypt(code, Base64.decode(it, Base64.NO_WRAP)))) }.getOrNull() }
        }
    }
}
