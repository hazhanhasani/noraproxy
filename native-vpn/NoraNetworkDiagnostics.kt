package com.v2ray.ang.ui.main

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Network
import android.net.LinkProperties
import java.net.Inet4Address
import java.net.Inet6Address

/** Privacy-safe physical network facts; no IP address, DNS address or SSID is retained. */
internal data class NoraNetworkSnapshot(
    val transport: String,
    val internetValidated: Boolean?,
    val dnsConfigured: Boolean?,
    val ipv4Configured: Boolean?,
    val ipv6Configured: Boolean?,
    val metered: Boolean?,
    val defaultRouteConfigured: Boolean? = null
) {
    fun reportLines(): List<String> = listOf(
        "شبکهٔ فیزیکی: " + when (transport) {
            "wifi" -> "Wi-Fi"
            "cellular" -> "دیتای موبایل"
            "ethernet" -> "Ethernet"
            else -> "نامشخص"
        },
        "اعتبارسنجی اینترنت توسط Android: " + when (internetValidated) {
            true -> "تأیید شده"
            false -> "تأیید نشده"
            null -> "نامشخص"
        },
        "پیکربندی DNS: " + when (dnsConfigured) {
            true -> "وجود دارد؛ عملکرد DNS جداگانه تست نشده"
            false -> "سرور DNS شناسایی نشد"
            null -> "نامشخص"
        },
        "IPv4: " + when (ipv4Configured) {
            true -> "آدرس رابط موجود است"
            false -> "آدرس رابط شناسایی نشد"
            null -> "نامشخص"
        },
        "IPv6: " + when (ipv6Configured) {
            true -> "آدرس رابط موجود است"
            false -> "آدرس رابط شناسایی نشد"
            null -> "نامشخص"
        },
        "مسیر پیش‌فرض شبکه: " + when (defaultRouteConfigured) {
            true -> "پیکربندی شده"
            false -> "یافت نشد"
            null -> "نامشخص"
        },
        "نوع مصرف شبکه: " + when (metered) {
            true -> "دارای محدودیت مصرف احتمالی"
            false -> "غیر metered"
            null -> "نامشخص"
        }
    )
}

internal object NoraNetworkDiagnostics {
    private data class Candidate(
        val capabilities: NetworkCapabilities,
        val properties: LinkProperties?,
        val transport: String
    )

    fun capture(context: Context): NoraNetworkSnapshot {
        val manager = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return unknown()
        val candidate = runCatching {
            manager.allNetworks.mapNotNull { network ->
                val capabilities = manager.getNetworkCapabilities(network) ?: return@mapNotNull null
                if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                    !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                    return@mapNotNull null
                }
                val transport = when {
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                    else -> return@mapNotNull null
                }
                Candidate(capabilities, manager.getLinkProperties(network), transport)
            }.maxWithOrNull(
                compareBy<Candidate> {
                    it.capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                }.thenBy { priority(it.transport) }
            )
        }.getOrNull() ?: return unknown()
        val addresses = candidate.properties?.linkAddresses.orEmpty().map { it.address }
        return NoraNetworkSnapshot(
            transport = candidate.transport,
            internetValidated = candidate.capabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_VALIDATED
            ),
            dnsConfigured = !candidate.properties?.dnsServers.isNullOrEmpty(),
            ipv4Configured = addresses.any { it is Inet4Address },
            ipv6Configured = addresses.any { it is Inet6Address },
            metered = !candidate.capabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_NOT_METERED
            ),
            defaultRouteConfigured = candidate.properties?.routes?.any { it.isDefaultRoute }
        )
    }

    private fun priority(transport: String): Int = when (transport) {
        "ethernet" -> 3
        "wifi" -> 2
        "cellular" -> 1
        else -> 0
    }

    private fun unknown() = NoraNetworkSnapshot(
        transport = "unknown",
        internetValidated = null,
        dnsConfigured = null,
        ipv4Configured = null,
        ipv6Configured = null,
        metered = null,
        defaultRouteConfigured = null
    )
}
