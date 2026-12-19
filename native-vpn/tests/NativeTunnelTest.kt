package com.v2ray.ang.ui.main

import java.io.DataInputStream
import java.net.Socket
import java.net.ServerSocket
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.cancelAndJoin
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import kotlin.io.encoding.Base64
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable

class NativeTunnelTest {
    @Test fun onlyConfirmedSessionsRecoverBeyondInitialBudget() {
        assertNull(Recovery.delayMs(Failure.NETWORK, 4, false))
        assertEquals(24_000L, Recovery.delayMs(Failure.NETWORK, 4, false, true))
        assertEquals(60_000L, Recovery.delayMs(Failure.LOST, 99, false, true))
        assertNull(Recovery.delayMs(Failure.NETWORK, 99, true, true))
        for (error in listOf(Failure.AUTH, Failure.HOST, Failure.STOP, Failure.PERMISSION))
            assertNull(Recovery.delayMs(error, 10, false, true))
    }

    @Test fun awgUsesAnIndependentEngineAndNeverDowngradesUnknownFields() {
        val awg = wire.replace("[Interface]", "[Interface]\nJc = 4\nJmin = 40\nJmax = 80")
        assertEquals(TunnelKind.AMNEZIA, TunnelProfiles.parse(awg).kind)
        assertEquals(TunnelKind.WIREGUARD, TunnelProfiles.parse(wire).kind)
        assertThrows(ProfileError::class.java) { TunnelProfiles.parse(awg + "\nPostUp = forbidden") }
    }

    private fun random() = Base64.Default.encode(ByteArray(32).apply { SecureRandom().nextBytes(this) })
    private val wire = """
        [Interface]
        PrivateKey = ${random()}
        Address = 10.1.1.2/32, fd01::2/128
        DNS = 10.1.1.1, fd01::1
        MTU = 1420
        [Peer]
        PublicKey = ${random()}
        Endpoint = example.org:51820
        PersistentKeepalive = 25
        AllowedIPs = 0.0.0.0/0
        [Peer]
        PublicKey = ${random()}
        PresharedKey = ${random()}
        Endpoint = [2001:db8::1]:51820
        AllowedIPs = ::/0
    """.trimIndent()

    private fun bad(text: String) = assertThrows(ProfileError::class.java) { TunnelProfiles.parse(text) }

    @Test fun nativeStartupRetainsUnderlayFromBeforeHandshake() = runBlocking {
        val physical = mutableSetOf("wifi")
        val starting = startWithPhysicalSnapshot({ physical }) {
            physical.clear()
            physical.add("cellular")
        }
        assertEquals(setOf("wifi"), starting)
        assertNotEquals(physical, starting) // The first service health iteration must recover instead of reporting online.
    }

    @Test fun permissionBudgetIsScopedToConnectionAttempt() {
        val initial = requireNotNull(TunnelState().reserveFor("same-profile", "first"))
        val twoGrants = initial.permissionResult("first", true).permissionResult("first", true)
        assertEquals(2, twoGrants.permissionGrants)
        val failed = twoGrants.permissionResult("first", false)
        assertEquals(Stage.FAILED, failed.stage)

        val retry = requireNotNull(failed.reserveFor("same-profile", "second"))
        assertEquals(0, retry.permissionGrants)
        assertEquals(retry, retry.permissionResult("first", true))
        assertEquals(retry, retry.permissionResult("first", false))
        assertEquals(1, retry.permissionResult("second", true).permissionGrants)
    }

    @Test fun oldPermissionResultCannotAffectReplacementOrStartedTunnel() {
        val first = requireNotNull(TunnelState().reserveFor("first-profile", "first"))
        val cancelled = first.finishFor("first-profile", Failure.PERMISSION)
        val replacement = requireNotNull(cancelled.reserveFor("second-profile", "second"))

        assertEquals(replacement, replacement.permissionResult("first", true))
        assertEquals(replacement, replacement.permissionResult("first", false))
        val granted = replacement.permissionResult("second", true)
        val started = granted.advance(TunnelState("second-profile", Stage.STARTING))
        assertEquals(Stage.STARTING, started.stage)
        assertEquals(started, started.permissionResult("second", false))
        assertEquals(started, started.permissionResult("second", true))
    }

    @Test fun wireGuardAndLegacyRouting() {
        val spec = TunnelProfiles.parse("\uFEFF# comment\n$wire") as WireSpec
        assertEquals(2, spec.peerCount)
        assertEquals(wire, TunnelProfiles.parse(wire.replace("\n", "\r\n")).text)
        assertEquals("WireGuard", spec.toString())
        listOf("wireguard://abc", "vless://example", "https://example.org/a", "proxies:\n  - example",
            "{\"outbounds\":[]}").forEach { assertNull(TunnelProfiles.detect(it)) }
        listOf("PostUp = run", "PublicKey = " + random(), "AllowedIPs = 10.0.0.1/33",
            "[Interface]", "AllowedIPs = fd00::/-1").forEach { bad(wire + "\n" + it) }
        bad(wire.replace("1420", "99999"))
        bad(wire.replace("fd01::1", "invalid dns"))
        bad(wire.replace("51820", "0"))
        bad(wire.replace("PrivateKey", "NotPrivateKey"))
        bad(wire.substringBefore("[Peer]"))
        val ipv4 = wire.replace("0.0.0.0/0", "10.2.0.0/24")
        bad(ipv4.replace("::/0", "10.2.0.17/24"))
        val ipv6 = wire.replace("0.0.0.0/0", "2001:db8::/64")
        bad(ipv6.replace("::/0", "2001:0db8:0000:0000::abcd/64"))
        assertEquals(2, (TunnelProfiles.parse(ipv4.replace("::/0", "10.2.0.0/25")) as WireSpec).peerCount)

    }

    @Test fun sshPinAndEscapedCredentials() {
        val material = byteArrayOf(8, 1, 15, 23)
        val digest = MessageDigest.getInstance("SHA-256").digest(material)
        val uri = "ssh://alice:p%40ss+a%3Ab@[2001:db8::2]:2222?hostkey=SHA256:" +
            Base64.Default.encode(digest).trimEnd('=') + "&local=9090:example.org:443&remote=8080:127.0.0.1:8081"
        val ssh = TunnelProfiles.parse(uri) as SshSpec
        assertEquals("p@ss+a:b", ssh.password)
        assertEquals(8081, ssh.remote?.target)
        assertEquals(443, ssh.local?.target)
        assertEquals(2222, ssh.port)
        assertEquals("SSH", ssh.toString())
        val repo = PinnedHost(ssh.pin)
        assertEquals(com.jcraft.jsch.HostKeyRepository.OK, repo.check("host", material))
        assertEquals(com.jcraft.jsch.HostKeyRepository.CHANGED, repo.check("host", material + 2))
        repo.clear()
        assertTrue(ssh.pin.all { it == 0.toByte() }, "SSH host-key pin must be cleared with its session")

        val invalidPem = "-----BEGIN PRIVATE KEY-----\\ninvalid\\n-----END PRIVATE KEY-----"
        val encodedPem = Base64.Default.encode(invalidPem.encodeToByteArray())
        val keySpec = TunnelProfiles.parse("ssh://alice@127.0.0.1?hostkey=SHA256:" +
            Base64.Default.encode(digest).trimEnd('=') + "&key=" + encodedPem) as SshSpec
        val privateMaterial = requireNotNull(keySpec.key)
        assertThrows(ProfileError::class.java) { SshSession.checkKey(keySpec) }
        assertTrue(privateMaterial.all { it == 0.toByte() },
            "Rejected SSH private-key bytes must be zeroized after validation")
        bad(uri.substringBefore('?'))
        bad(uri.replace("2222", "65536"))
        bad(uri.replace("127.0.0.1", "example.org"))
        bad(uri + "&dns=localhost")
        bad(uri + "&key=AA==")
        assertFalse(bad(uri + "&unknown=a").hint.contains("alice"))
    }

    @Test fun sshSessionCleanupPreservesCredentialsForRecovery() {
        val material = byteArrayOf(8, 1, 15, 23)
        val digest = MessageDigest.getInstance("SHA-256").digest(material)
        val pin = Base64.Default.encode(digest).trimEnd('=')
        val uri = "ssh://alice:secret@127.0.0.1?hostkey=SHA256:$pin"
        val spec = TunnelProfiles.parse(uri) as SshSpec
        val expected = spec.pin.copyOf()
        repeat(3) {
            SshSession(spec) { true }.close()
            assertArrayEquals(expected, spec.pin, "Reconnect must retain the parsed host-key pin")
        }
        val pem = "-----BEGIN PRIVATE KEY-----\\nplaceholder\\n-----END PRIVATE KEY-----"
        val keySpec = TunnelProfiles.parse("ssh://alice@127.0.0.1?hostkey=SHA256:$pin&key=" +
            Base64.Default.encode(pem.encodeToByteArray())) as SshSpec
        val originalKey = requireNotNull(keySpec.key).copyOf()
        repeat(2) {
            SshSession(keySpec) { true }.close()
            assertArrayEquals(originalKey, requireNotNull(keySpec.key), "Reconnect must retain the encrypted vault's key source")
        }
    }

    @Test fun pausedNativeTransportIsHiddenWithoutChangingItsStoredIdentity() {
        assertFalse(TunnelKind.OPENVPN.available)
        assertTrue(TunnelKind.valueOf("OPENVPN") == TunnelKind.OPENVPN)
        assertTrue(TunnelKind.SSH.available && TunnelKind.WIREGUARD.available)
        assertFalse(TunnelKind.showReleaseLine("قدیمی: OpenVPN و WireGuard"))
        assertFalse(TunnelKind.showReleaseLine("embedded openvpn diagnostic"))
        assertTrue(TunnelKind.showReleaseLine("گزارش اتصال Xray، WireGuard و SSH"))
    }

    @Test fun realPemAndUnsupportedOpenVpnOptions() {
        val store = KeyStore.getInstance(KeyStore.getDefaultType())
        java.io.File(System.getProperty("java.home"), "lib/security/cacerts").inputStream().use { store.load(it, null) }
        val cert = store.aliases().asSequence().map { store.getCertificate(it) as java.security.cert.X509Certificate }
            .first { runCatching { it.checkValidity() }.isSuccess }
        val block = Base64.Default.encode(cert.encoded).chunked(64).joinToString("\n")
        val vpn = "client\ndev tun\nremote example.org 1194 udp\nremote-cert-tls server\n" +
            "dhcp-option DNS 10.0.0.1\nroute 10.0.0.0 255.0.0.0\nroute-ipv6 fd00::/8\n" +
            "auth-user-pass\n<ca>\n-----BEGIN CERTIFICATE-----\n$block\n-----END CERTIFICATE-----\n</ca>"
        val retry = vpn.replaceFirst("remote example.org 1194 udp\n",
            "remote example.org 1194 udp\nremote example.net 443 tcp-client\n") +
            "\nserver-poll-timeout 5\nconnect-retry 2 60"
        val withRetry = TunnelProfiles.parse("\uFEFF" + retry.replace("\n", "\r\n")) as OpenSpec
        assertTrue(withRetry.engineText.lines().contains("server-poll-timeout 5"))
        assertEquals(2, withRetry.engineText.lines().count { it.startsWith("remote ") })
        assertTrue("connect-retry 2 60" in withRetry.text)
        assertTrue("connect-retry" in withRetry.advisory)
        assertFalse(withRetry.engineText.lines().any { it.startsWith("connect-retry ") })
        listOf("server-poll-timeout 0", "server-poll-timeout 999999999999",
            "server-poll-timeout 5 6", "connect-retry 2 -1", "connect-retry 2 3 4").forEach {
            bad(vpn + "\n" + it)
        }
        val explicitClient = vpn.replaceFirst("client\n", "pull\ntls-client\n")
        assertEquals(TunnelKind.OPENVPN, TunnelProfiles.parse(explicitClient).kind)
        bad(explicitClient.replace("tls-client\n", ""))
        bad(explicitClient.replace("pull\n", ""))
        bad(explicitClient.replace("remote-cert-tls server", "remote-cert-tls client"))

        val prompted = TunnelProfiles.parse(vpn) as OpenSpec
        assertEquals(vpn, prompted.text)
        assertTrue(prompted.promptLogin)
        assertFalse(prompted.hasCertificate)
        assertFalse(OpenInput(prompted, "", "test", "").matches(prompted))
        val answer = OpenInput(prompted, "fixture", "example", "")
        assertTrue(answer.matches(prompted))
        assertFalse(answer.matches(TunnelProfiles.parse(vpn.replace("1194", "443")) as OpenSpec))
        val inline = TunnelProfiles.parse(vpn.replace("auth-user-pass",
            "<auth-user-pass>\nfixture\nexample-value\n</auth-user-pass>") + "\npersist-tun") as OpenSpec
        assertFalse(inline.promptLogin)
        assertEquals("fixture", inline.username)
        assertEquals("example-value", inline.password)
        assertFalse(inline.engineText.contains("example-value"))
        assertTrue(inline.engineText.contains("auth-user-pass\n"))
        assertFalse(inline.engineText.contains("persist-tun"))
        assertFalse(inline.toString().contains("example-value"))
        assertTrue(TunnelProfiles.parse(vpn.replace("1194 udp", "443 tcp-client")) is OpenSpec)
        val dual = vpn + "\ndhcp-option DNS6 fd00::53\nredirect-gateway ipv6 !ipv4"
        val translated = TunnelProfiles.parse(dual) as OpenSpec
        assertEquals(dual, translated.text)
        assertTrue("dhcp-option DNS fd00::53" in translated.engineText)
        // The embedded core has no companion-specific DNS sentinel or two-server limit.
        val many = dual.replace("10.0.0.1", "9.9.9.9") + "\ndhcp-option DNS 10.1.1.1"
        val ordered = (TunnelProfiles.parse(many) as OpenSpec).engineText.lines()
            .filter { it.startsWith("dhcp-option DNS ") }.map { it.substringAfterLast(' ') }
        assertEquals(listOf("9.9.9.9", "fd00::53", "10.1.1.1"), ordered)
        bad(dual + "\ndhcp-option DNS 10.1.1.1".repeat(15))
        bad(dual.replace("DNS6 fd00::53", "DNS6 10.1.1.1"))
        bad(vpn + "\nroute 10.1.0.0 255.255.0.0 vpn_gateway 5")
        bad(vpn + "\nroute-ipv6 fa00::/8 fd00::1")
        assertTrue("auth-nocache" in (TunnelProfiles.parse(vpn + "\nauth-nocache") as OpenSpec).advisory)
        listOf("plugin /tmp/x", "up x", "script-security 2", "remote-random\\\nconfig x",
            "management localhost 9999", "key ../other", "proto bogus", "verb 8", "config more.conf").forEach {
            assertFalse(bad(vpn + "\n" + it).hint.contains(it))
        }
        bad(vpn.replace("1194", "65536"))
        bad(vpn.replace("fd00::/8", "fd00::/8 not-an-ip"))
        bad(vpn.replace("10.0.0.0 255.0.0.0", "fd00:: 255.0.0.0"))
        bad(vpn.removeSuffix("</ca>"))
        bad(vpn.replace("remote-cert-tls server", ""))
        bad(vpn.replace(block, "not a certificate"))
    }

    @Test fun externalReferencesRequireExplicitDocumentSelection() {
        val source = "client\nca ca.crt\ntls-auth ta.key 1"
        val first = requireNotNull(OpenAttachment.next(source))
        assertEquals("ca.crt", first.fileName)
        assertThrows(ProfileError::class.java) { first.inline("</ca>\nup x") }
        val second = requireNotNull(OpenAttachment.next(first.inline("fixture")))
        assertEquals("tls-auth", second.kind)
        val result = second.inline("material")
        assertTrue("key-direction 1" in result)
        assertNull(OpenAttachment.next(result))
        assertNull(OpenAttachment.next("client\nkey ../../other"))
        assertNull(OpenAttachment.next("client\n<key>\ncert x.crt\n</key>"))
    }

    @Test fun boundedInputDuplicateAndCipher() {
        assertThrows(ProfileError::class.java) { TunnelProfiles.read(ByteArray(65537).inputStream()) }
        assertThrows(Exception::class.java) { TunnelProfiles.read(byteArrayOf(-1).inputStream()) }
        bad(wire + "\u0000more")
        val spec = TunnelProfiles.parse(wire)
        val row = TunnelRow("1", "Test", spec.kind)
        val entry = SavedTunnel(row, spec.text, spec.identity)
        val another = TunnelProfiles.parse("# comment\n$wire")
        val copy = SavedTunnel(row.copy(id = "2"), another.text, another.identity)
        assertThrows(ProfileError::class.java) { revisedProfiles(listOf(entry), copy) }
        assertEquals(1, revisedProfiles(listOf(entry), entry).size)
        val generator = KeyGenerator.getInstance("AES").apply { init(256) }
        val key = generator.generateKey()
        val cipher = ProfileCipher.seal(key, wire.encodeToByteArray())
        assertFalse(cipher.contentEquals(ProfileCipher.seal(key, wire.encodeToByteArray())))
        assertEquals(wire, ProfileCipher.open(key, cipher).decodeToString())
        assertThrows(Exception::class.java) { ProfileCipher.open(generator.generateKey(), cipher) }
        cipher[14] = (cipher[14] + 1).toByte()
        assertThrows(Exception::class.java) { ProfileCipher.open(key, cipher) }
    }

    @Test fun switchingRequiresConfirmedTeardownAndIgnoresStaleResults() {
        val request = requireNotNull(TunnelState().reserveFor("ssh", "attempt"))
        val late = TunnelState("ssh", Stage.ONLINE)
        assertEquals(request, request.advance(late))
        val started = request.advance(TunnelState("ssh", Stage.STARTING))
        val active = started.advance(late)
        assertTrue(active.online)
        val retry = active.advance(TunnelState("ssh", Stage.RECOVERING, Failure.NETWORK))
        assertFalse(retry.online)
        assertTrue(retry.advance(late).online)
        val stopping = retry.advance(TunnelState("ssh", Stage.STOPPING))
        for (stage in listOf(request, started, active, retry, stopping)) assertNull(stage.reserveFor("wg", "attempt"))
        assertEquals(stopping, stopping.advance(late))
        val next = requireNotNull(stopping.finishFor("ssh", null).reserveFor("wg", "attempt"))
        assertEquals(next, next.advance(late))
        assertEquals(next, next.finishFor("ssh", Failure.AUTH))
        val denied = next.advance(TunnelState("wg", Stage.FAILED, Failure.PERMISSION))
        assertFalse(denied.active)
        assertEquals(denied, denied.advance(TunnelState("wg", Stage.ONLINE)))
        assertNotNull(denied.reserveFor("openvpn", "attempt"))
    }

    @Test fun disconnectInterruptsStalledHandshake() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { silent ->
            silent.soTimeout = 5000
            val uri = "ssh://example:offline@127.0.0.1:" + silent.localPort + "?hostkey=SHA256:" + random()
            val spec = TunnelProfiles.parse(uri) as SshSpec
            SshSession(spec) { true }.use { session ->
                val connection = launch(Dispatchers.IO) { session.open() }
                silent.accept().use {
                    val start = System.nanoTime()
                    connection.cancelAndJoin()
                    assertTrue(System.nanoTime() - start < 3_000_000_000L)
                    assertFalse(session.alive)
                }
            }
        }
    }

    @Test fun sshDnsHealthProbeIsAValidRecursiveAQuery() {
        val packet = sshDnsProbePacket(0x1234)
        assertEquals(29, packet.size)
        assertEquals(0x12, packet[0].toInt() and 0xff)
        assertEquals(0x34, packet[1].toInt() and 0xff)
        assertEquals(1, packet[2].toInt() and 0xff)
        assertEquals(1, packet[5].toInt() and 0xff)
        var offset = 12
        val labels = mutableListOf<String>()
        while (packet[offset].toInt() != 0) {
            val size = packet[offset++].toInt() and 0xff
            labels += packet.copyOfRange(offset, offset + size).decodeToString()
            offset += size
        }
        offset++
        assertEquals("example.com", labels.joinToString("."))
        assertEquals(25, offset)
        assertArrayEquals(byteArrayOf(0, 1, 0, 1), packet.copyOfRange(25, 29))
    }

    @Test fun linkedOpenVpnGetsOneBoundedDataWindowWithoutReportingSuccess() {
        val window = ConfirmationWindow(0)
        assertNull(window.observe(Signal.WAITING, 31_000, false))
        assertNull(window.observe(Signal.LINKED, 32_000, false))
        assertNull(window.observe(Signal.LINKED, 76_999, false))
        assertEquals(Failure.OPENVPN_NO_DATA, window.observe(Signal.LINKED, 77_000, false))
        assertEquals(Failure.LOST, window.observe(Signal.DOWN, 77_000, false))
        assertEquals(Failure.TIMEOUT, ConfirmationWindow(0).observe(Signal.WAITING, 45_000, false))
        assertEquals(Failure.PEER, ConfirmationWindow(0).observe(Signal.WAITING, 45_000, true))

        val started = TunnelState("profile", Stage.STARTING)
        val verifying = started.advance(TunnelState("profile", Stage.VERIFYING))
        assertEquals(Stage.VERIFYING, verifying.stage)
        assertTrue(verifying.active)
        assertFalse(verifying.online)
        assertTrue(verifying.advance(TunnelState("profile", Stage.ONLINE)).online)
        val stopped = verifying.advance(TunnelState("profile", Stage.STOPPING))
        assertEquals(stopped, stopped.advance(verifying))
        assertFalse(stopped.advance(TunnelState("profile", Stage.ONLINE)).online)
    }

    @Test fun noFalsePositiveAndBoundedRecovery() {
        assertFalse(TunnelState("id", Stage.STARTING).online)
        assertFalse(TunnelState("id", Stage.RECOVERING).online)
        assertEquals(Signal.WAITING, Recovery.wireSignal(listOf(0), 1, 500000))
        assertEquals(Signal.WAITING, Recovery.wireSignal(listOf(490000), 2, 500000))
        assertEquals(Signal.RECONNECTING, Recovery.wireSignal(listOf(1), 1, 500000))
        assertEquals(Signal.HEALTHY, Recovery.wireSignal(listOf(480000, 490000), 2, 500000))
        for ((status, expected) in listOf(
            -2 to Failure.AUTH, -3 to Failure.TLS, -4 to Failure.OPENVPN,
            -5 to Failure.PERMISSION, -6 to Failure.TIMEOUT,
            -7 to Failure.OPENVPN_PROFILE, -8 to Failure.OPENVPN_TUN_DNS,
            -9 to Failure.OPENVPN_TUN_ROUTE, -10 to Failure.OPENVPN_TUN_ESTABLISH
        )) assertEquals(expected, openVpnFailure(status))
        assertEquals(Failure.OPENVPN, openVpnFailure(-999))
        assertNull(Recovery.delayMs(Failure.OPENVPN_TUN_DNS, 0, false))
        assertNull(Recovery.delayMs(Failure.PROTECT, 0, false))
        assertNull(Recovery.delayMs(Failure.SSH_CRYPTO, 0, false))
        assertNull(Recovery.delayMs(Failure.HOST, 0, false))
        assertNull(Recovery.delayMs(Failure.AUTH, 0, false))
        assertNull(Recovery.delayMs(Failure.NETWORK, 1, true))
        assertEquals(3000L, Recovery.delayMs(Failure.NETWORK, 1, false))
        assertNull(Recovery.delayMs(Failure.NETWORK, 4, false))
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "NORA_LOOPBACK_SSH", matches = ".+")
    fun authenticatedLoopbackAndWrongPin() {
        val uri = System.getenv("NORA_LOOPBACK_SSH")
        val spec = TunnelProfiles.parse(uri) as SshSpec
        require(spec.host == "127.0.0.1")
        var beforeConnect = false
        val denial = assertThrows(TunnelFailure::class.java) {
            SshSession(spec) { socket ->
                beforeConnect = socket.isBound && socket.localPort > 0 && !socket.isConnected
                false
            }.use { it.connect() }
        }
        assertTrue(beforeConnect)
        assertEquals(Failure.PROTECT, denial.issue)
        SshSession(spec) { true }.use { session ->
            session.connect()
            SshBridge(session, "192.0.2.53").use { bridge ->
                bridge.start()
                Socket("127.0.0.1", bridge.port).use { socket ->
                    socket.soTimeout = 5000
                    val input = DataInputStream(socket.getInputStream())
                    val out = socket.getOutputStream()
                    out.write(byteArrayOf(5, 1, 2))
                    assertEquals(0x0502, input.readUnsignedShort())
                    out.write(byteArrayOf(1, 4) + "nora".encodeToByteArray() + bridge.token.length.toByte() + bridge.token.encodeToByteArray())
                    assertEquals(0x0100, input.readUnsignedShort())
                    out.write(byteArrayOf(5, 1, 0, 1, 127, 0, 0, 1, 30, 1))
                    assertEquals(0x0500, input.readUnsignedShort())
                    input.readFully(ByteArray(8))
                    out.write("hello".encodeToByteArray())
                    assertEquals("hello", ByteArray(5).also(input::readFully).decodeToString())
                }
                // HEV's command 5 wraps a DNS datagram in its local TCP stream.
                Socket("127.0.0.1", bridge.port).use { socket ->
                    socket.soTimeout = 5000
                    val input = DataInputStream(socket.getInputStream())
                    val out = socket.getOutputStream()
                    out.write(byteArrayOf(5, 1, 2))
                    assertEquals(0x0502, input.readUnsignedShort())
                    out.write(byteArrayOf(1, 4) + "nora".encodeToByteArray() + bridge.token.length.toByte() + bridge.token.encodeToByteArray())
                    assertEquals(0x0100, input.readUnsignedShort())
                    out.write(byteArrayOf(5, 5, 0, 1, 0, 0, 0, 0, 0, 0))
                    assertEquals(0x0500, input.readUnsignedShort())
                    input.readFully(ByteArray(8))
                    val header = byteArrayOf(0, 17, 10, 1, -64, 0, 2, 53, 0, 53)
                    val query = byteArrayOf(3, 5, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 2, 0, 1)
                    out.write(header + query)
                    assertArrayEquals(header, ByteArray(10).also(input::readFully))
                    val response = ByteArray(17).also(input::readFully)
                    assertEquals(query[0], response[0])
                    assertEquals(query[1], response[1])
                    assertTrue(response[2].toInt() and 128 != 0)
                }
            }
        }
        val wrong = TunnelProfiles.parse(uri.substringBefore("hostkey=") + "hostkey=SHA256:" + random()) as SshSpec
        assertEquals(Failure.HOST, assertThrows(TunnelFailure::class.java) {
            SshSession(wrong) { true }.use { it.connect() }
        }.issue)
    }
}
