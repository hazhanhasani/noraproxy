package com.v2ray.ang.ui.main

import android.net.IpPrefix
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import java.net.InetAddress

/** Android side of the OpenVPN 3 socket and TUN callbacks. No external app binding. */
internal class EmbeddedOpenTun(private val service: VpnService, private val restrictToOwnApp: Boolean = false) {
    private val callbacks = EmbeddedOpenTunCallbacks()

    fun begin(): EmbeddedOpenTunCallbacks.Token? = callbacks.begin()
    fun end(token: EmbeddedOpenTunCallbacks.Token) = callbacks.end(token)

    fun protectSocket(token: EmbeddedOpenTunCallbacks.Token, fd: Int): Boolean =
        callbacks.protect(token, fd) { service.protect(it) }

    fun establish(token: EmbeddedOpenTunCallbacks.Token, plan: EmbeddedOpenTunPlan): ParcelFileDescriptor? =
        callbacks.establish(token) { buildTun(plan) }

    private fun buildTun(plan: EmbeddedOpenTunPlan): ParcelFileDescriptor {
        if (Build.VERSION.SDK_INT < 33 && plan.excluded.isNotEmpty()) {
            throw OpenTunRejected(OpenTunDiagnostic.ROUTE, "OpenVPN route exclusion unavailable")
        }
        val builder = service.Builder().setSession("Nora OpenVPN")
        if (restrictToOwnApp) builder.addAllowedApplication(service.packageName)
        diagnoseOpenTun(OpenTunDiagnostic.ESTABLISH) { plan.mtu?.let { builder.setMtu(it) } }
        diagnoseOpenTun(OpenTunDiagnostic.ROUTE) {
            for (address in plan.addresses) builder.addAddress(address.address, address.length)
            for (route in plan.routes) builder.addRoute(route.address, route.length)
        }
        diagnoseOpenTun(OpenTunDiagnostic.DNS) {
            for (server in plan.dns) builder.addDnsServer(server)
            for (domain in plan.searchDomains) builder.addSearchDomain(domain)
        }
        diagnoseOpenTun(OpenTunDiagnostic.ROUTE) {
            if (Build.VERSION.SDK_INT >= 33) {
                for (route in plan.excluded) {
                    builder.excludeRoute(IpPrefix(InetAddress.getByName(route.address), route.length))
                }
            }
        }
        // Transfer ownership only after successful establishment.
        return diagnoseOpenTun(OpenTunDiagnostic.ESTABLISH) {
            builder.establish() ?: throw OpenTunRejected(OpenTunDiagnostic.ESTABLISH, "OpenVPN TUN unavailable")
        }
    }
}
