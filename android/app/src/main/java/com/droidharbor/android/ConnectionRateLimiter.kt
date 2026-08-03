package com.droidharbor.android

/** Small in-memory limiter for unauthenticated local-network attempts. */
object ConnectionRateLimiter {
    private const val WINDOW_MS = 60_000L
    private const val MAX_FAILURES = 5
    private val failures = mutableMapOf<String, MutableList<Long>>()

    @Synchronized
    fun blocked(address: String): Boolean {
        val now = System.currentTimeMillis()
        val recent = failures[address]?.filterTo(mutableListOf()) { now - it < WINDOW_MS }.orEmpty()
        if (recent.isEmpty()) failures.remove(address) else failures[address] = recent.toMutableList()
        return recent.size >= MAX_FAILURES
    }

    @Synchronized
    fun failure(address: String) {
        val now = System.currentTimeMillis()
        val recent = failures.getOrPut(address) { mutableListOf() }
        recent.removeAll { now - it >= WINDOW_MS }
        recent += now
    }

    @Synchronized
    fun success(address: String) { failures.remove(address) }
}
