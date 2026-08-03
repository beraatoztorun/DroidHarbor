package com.droidharbor.android

/** Rejects an authenticated request ID after its first successful use. */
object ReplayProtector {
    private const val RETENTION_MS = 120_000L
    private const val MAX_ENTRIES = 2_048
    private val seen = LinkedHashMap<String, Long>()

    @Synchronized
    fun accept(requestId: String): Boolean {
        if (requestId.length !in 16..64) return false
        val now = System.currentTimeMillis()
        seen.entries.removeIf { now - it.value > RETENTION_MS }
        if (seen.containsKey(requestId)) return false
        if (seen.size >= MAX_ENTRIES) seen.remove(seen.keys.first())
        seen[requestId] = now
        return true
    }
}
