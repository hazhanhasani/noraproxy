package com.v2ray.ang.ui.main

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import java.io.File
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.zip.ZipFile
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraGeoIpTest {
    private fun region(country: String, ip: String, prefix: Int): ByteArray {
        val addr = InetAddress.getByName(ip).address
        val len = if (prefix == 128) byteArrayOf(-128, 1) else byteArrayOf(prefix.toByte())
        val cidr = byteArrayOf(10, addr.size.toByte()) + addr + 16.toByte() + len
        val entry = byteArrayOf(10, country.length.toByte()) + country.toByteArray() +
            byteArrayOf(18, cidr.size.toByte()) + cidr
        return byteArrayOf(10, entry.size.toByte()) + entry
    }

    @Test fun readsIpv4AndIpv6CidrBoundariesAndRejectsNonCountryOrConflictingSets() {
        val de = region("DE", "8.8.8.0", 25)
        val fr = region("FR", "2606:4700:4700::1111", 128)
        val db = NoraGeoIp(ByteBuffer.wrap(de + fr + region("PRIVATE", "1.1.1.1", 32)))
        fun lookup(text: String) = db.country(InetAddress.getByName(text))
        assertEquals("DE", lookup("8.8.8.127"))
        assertNull(lookup("8.8.8.128"))
        assertEquals("FR", lookup("2606:4700:4700::1111"))
        assertNull(lookup("2606:4700:4700::1112"))
        assertNull(lookup("1.1.1.1"))
        val conflict = NoraGeoIp(ByteBuffer.wrap(de + region("NL", "8.8.8.0", 24)))
        assertNull(conflict.country(InetAddress.getByName("8.8.8.8")))
        assertThrows(Exception::class.java) { NoraGeoIp(ByteBuffer.wrap(de.dropLast(1).toByteArray())) }
    }

    @Test fun actualBundledXrayDataSupportsBothFamiliesWithoutNetwork() {
        val archive = File("libs/libv2ray.aar")
        val bytes = ZipFile(archive).use { it.getInputStream(it.getEntry("assets/geoip.dat")).readBytes() }
        val db = NoraGeoIp(ByteBuffer.wrap(bytes))
        assertNotNull(db.country(InetAddress.getByName("8.8.8.8")))
        assertNotNull(db.country(InetAddress.getByName("2001:4860:4860::8888")))
        assertNull(db.country(InetAddress.getByName("127.0.0.1")))
    }

    @Test fun contradictoryDnsAndReservedAddressesAreNeverReportedAsLocations() {
        val addresses = listOf("8.8.8.8", "1.1.1.1").map(InetAddress::getByName)
        assertEquals("NL", NoraEndpoint.consensus(addresses) { "NL" })
        assertNull(NoraEndpoint.consensus(addresses) { if (it == addresses.first()) "NL" else "DE" })
        assertNull(NoraEndpoint.consensus(addresses) { if (it == addresses.first()) "NL" else null })
        for (value in listOf("127.0.0.1", "192.168.1.1", "100.64.1.1", "fc00::1", "fe80::a", "2001:db8::1")) {
            assertNull(NoraEndpoint.consensus(listOf(InetAddress.getByName(value))) { "NL" })
        }
    }

    @Test fun labelsNeverDriveCountryAndEditsInvalidateCache() {
        val profile = ProfileItem.create(EConfigType.VLESS).copy(remarks = "🇩🇪 Germany", server = "example.org", serverPort = "443")
        val evidence = NoraEndpoint(NoraEndpoint.key(profile), "FI", 4, 17)
        NoraMeasurements.commit(mapOf("id" to evidence))
        assertEquals("FI", NoraRouteSelector.endpointCountry(NoraMeasurements.read("id", profile), "id").code)
        assertTrue(NoraRouteSelector.endpointCountry(null, "id").code.startsWith("UNKNOWN:"))
        assertNull(NoraMeasurements.read("id", profile.copy(server = "elsewhere.example")))
        NoraMeasurements.rekey(setOf("id"), mapOf("id" to "new"))
        assertNull(NoraMeasurements.read("id", profile))
        assertEquals(evidence, NoraMeasurements.read("new", profile))
        NoraMeasurements.clear()
        assertNull(NoraMeasurements.read("new", profile))
    }

    @Test fun noTcpPenaltyForUdpTransports() {
        for (type in listOf(EConfigType.WIREGUARD, EConfigType.HYSTERIA2, EConfigType.MASQUE))
            assertFalse(NoraEndpoint.tcpApplicable(ProfileItem.create(type)))
        assertFalse(NoraEndpoint.tcpApplicable(ProfileItem.create(EConfigType.VLESS).copy(alpn = "h3")))
        assertTrue(NoraEndpoint.tcpApplicable(ProfileItem.create(EConfigType.VLESS)))
    }

    @Test fun oneDnsLookupPerBatchAndRealTcpSocketWithoutExternalTraffic() = kotlinx.coroutines.runBlocking {
        var requests = 0
        val loopback = InetAddress.getByName("127.0.0.1")
        val survey = NoraEndpointSurvey({ error("No GeoIP for local addresses") }) {
            requests++
            listOf(loopback)
        }
        val server = java.net.ServerSocket(0, 1, loopback)
        val profile = ProfileItem.create(EConfigType.VLESS).copy(
            server = "TEST.invalid", serverPort = server.localPort.toString())
        server.use {
            val first = requireNotNull(survey.measure(profile))
            assertTrue(first.dnsMs!! > 0L && first.tcpMs!! > 0L)
            assertNull(first.country)
        }
        val closed = requireNotNull(survey.measure(profile.copy(server = "test.invalid")))
        assertEquals(-1L, closed.tcpMs)
        assertEquals(1, requests)
    }

    @Test fun unresolvedDomainHasNoDelayOrLocationClaim() = kotlinx.coroutines.runBlocking {
        val survey = NoraEndpointSurvey({ null }) { throw java.net.UnknownHostException() }
        val result = requireNotNull(survey.measure(ProfileItem.create(EConfigType.VLESS).copy(
            server = "example.invalid", serverPort = "443")))
        assertEquals(-1L, result.dnsMs)
        assertNull(result.tcpMs)
        assertNull(result.country)
    }
}
