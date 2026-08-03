package com.droidharbor.android

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** Allows loopback, private IPv4, IPv6 link-local and IPv6 unique-local peers only. */
object LocalNetworkPolicy {
    fun allows(address: InetAddress?): Boolean {
        address ?: return false
        if (address.isLoopbackAddress || address.isLinkLocalAddress) return true
        val bytes = address.address.map { it.toInt() and 0xff }
        return when (address) {
            is Inet4Address -> bytes[0] == 10 ||
                (bytes[0] == 172 && bytes[1] in 16..31) ||
                (bytes[0] == 192 && bytes[1] == 168)
            is Inet6Address -> (bytes[0] and 0xfe) == 0xfc
            else -> false
        }
    }
}
