package com.droidharbor.android

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.util.concurrent.Executors

object MacDiscovery {
    @Volatile private var started = false
    private val verifier = Executors.newSingleThreadExecutor()
    fun start(context: Context) {
        if (started) return
        started = true
        val manager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onServiceFound(service: NsdServiceInfo) {
                if (!service.serviceType.startsWith("_droidharbor._tcp")) return
                manager.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, code: Int) = Unit
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        info.host?.hostAddress?.let { host ->
                            verifier.execute { EventSender.verifyAndSaveHost(context, host) }
                        }
                    }
                })
            }
            override fun onServiceLost(service: NsdServiceInfo) = Unit
            override fun onDiscoveryStopped(type: String) { started = false }
            override fun onStartDiscoveryFailed(type: String, code: Int) { started = false }
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
        }
        runCatching { manager.discoverServices("_droidharbor._tcp", NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { started = false }
    }
}
