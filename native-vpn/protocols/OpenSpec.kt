package com.v2ray.ang.ui.main

import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/** A deliberately restricted client dialect. Never pass an arbitrary file, script or plugin to a VPN engine. */
internal class OpenSpec private constructor(
    text: String, val advisory: Set<String>, val engineText: String, val hasCertificate: Boolean,
    val promptLogin: Boolean, val promptKey: Boolean, val username: String?, val password: String?
) :
    TunnelSpec(TunnelKind.OPENVPN, text) {
    companion object {
        private val transport = setOf("tcp", "tcp-client", "tcp4", "tcp4-client", "tcp6", "tcp6-client", "udp", "udp4", "udp6")
        private val blocks = setOf("auth-user-pass", "ca", "cert", "key", "tls-auth", "tls-crypt", "tls-crypt-v2", "extra-certs")
        private val flags = setOf("client", "nobind", "persist-key", "persist-tun", "pull", "remote-random",
            "auth-nocache", "float", "route-nopull", "remote-random-hostname", "tls-client")
        private val numbers = setOf("ping", "ping-restart", "reneg-sec", "connect-timeout",
            "connect-retry-max", "tun-mtu", "sndbuf", "rcvbuf")
        private val safeToken = Regex("[a-zA-Z0-9_.:/+!-]+")
        private fun pem(name: String, body: List<String>) {
            val value = body.joinToString("\n")
            when (name) {
                "auth-user-pass" -> checkProfile(body.size == 2 && body.none { it.isBlank() },
                    "نام کاربری و رمز عبور را در دو خط قرار دهید")
                "ca", "cert", "extra-certs" -> {
                    val certificates = CertificateFactory.getInstance("X.509").generateCertificates(value.byteInputStream())
                    checkProfile(certificates.isNotEmpty(), "گواهی معتبر نیست")
                    certificates.forEach { (it as X509Certificate).checkValidity() }
                }
                "key" -> checkProfile(Regex("-----BEGIN (?:RSA |EC |ENCRYPTED )?PRIVATE KEY-----").containsMatchIn(value)
                    && value.endsWith("PRIVATE KEY-----"), "کلید خصوصی OpenVPN معتبر نیست")
                "tls-crypt-v2" -> checkProfile("BEGIN OpenVPN tls-crypt-v2 client key" in value &&
                    "END OpenVPN tls-crypt-v2 client key" in value,
                    "کلید tls-crypt-v2 معتبر نیست")
                else -> checkProfile("BEGIN OpenVPN Static key V1" in value &&
                    "END OpenVPN Static key V1" in value, "کلید TLS معتبر نیست")
            }
        }

        private fun ipv4(text: String) = ':' !in text && isIp(text)

        fun parse(text: String): OpenSpec {
            val seen = mutableSetOf<String>()
            val advisory = mutableSetOf<String>()
            val config = StringBuilder()
            var username: String? = null
            var password: String? = null
            var promptKey = false
            var resolvers = 0
            var searchDomain = false
            val lines = text.lines()
            var index = 0
            while (index < lines.size) {
                val line = lines[index++].trim()
                if (line.isBlank() || line.first() in "#;") continue
                val error = "گزینه OpenVPN نامعتبر یا پشتیبانی‌نشده در خط " + index
                if (line.startsWith('<')) {
                    val name = line.removeSurrounding("<", ">")
                    checkProfile(name in blocks && line == "<$name>" && seen.add(name), error)
                    val body = mutableListOf<String>()
                    while (index < lines.size && lines[index].trim() != "</$name>") {
                        val part = lines[index++]
                        checkProfile('<' !in part && '>' !in part, error)
                        body += part
                    }
                    checkProfile(index++ < lines.size && body.isNotEmpty(), error)
                    pem(name, body)
                    if (name == "auth-user-pass") {
                        username = body[0]
                        password = body[1]
                        config.appendLine("auth-user-pass")
                    } else {
                        if (name == "key") promptKey = body.any { it.startsWith("-----BEGIN ENCRYPTED ") || it.startsWith("Proc-Type: 4,ENCRYPTED") }
                        config.appendLine("<$name>")
                        body.forEach { config.appendLine(it) }
                        config.appendLine("</$name>")
                    }
                    continue
                }
                val tokens = line.split(Regex("[ \t]+")).takeWhile { !it.startsWith('#') && !it.startsWith(';') }
                val name = tokens.first()
                val args = tokens.drop(1)
                val value = args.singleOrNull().orEmpty()
                checkProfile(args.all { safeToken.matches(it) }, error)
                if (name !in setOf("remote", "route", "route-ipv6", "dhcp-option")) {
                    checkProfile(seen.add(name), error)
                } else seen += name
                when (name) {
                    in flags -> {
                        checkProfile(args.isEmpty(), error)
                        // The app recreates the tunnel and credentials for each attempt.
                        if (name in setOf("persist-key", "persist-tun", "auth-nocache")) advisory += name
                    }
                    "dev" -> checkProfile(value == "tun", error)
                    "remote" -> {
                        checkProfile(args.size in 1..3 && validHost(args[0]), error)
                        args.getOrNull(1)?.let(::port)
                        args.getOrNull(2)?.let { checkProfile(it in transport, error) }
                    }
                    "proto" -> checkProfile(value in transport, error)
                    "port", "rport" -> port(value)
                    "remote-cert-tls" -> checkProfile(value == "server", error)
                    "verify-x509-name" -> checkProfile(args.size in 1..2 &&
                        (args.size == 1 || args.last() in setOf("name", "name-prefix", "subject")), error)
                    "tls-version-min", "tls-version-max" -> checkProfile(value in setOf("1.2", "1.3"), error)
                    "cipher", "auth", "data-ciphers", "data-ciphers-fallback", "tls-cipher", "tls-ciphersuites" ->
                        checkProfile(value.isNotEmpty() && !value.contains("none", true), error)
                    "key-direction" -> checkProfile(value in setOf("0", "1"), error)
                    "auth-user-pass" -> checkProfile(args.isEmpty(), "اطلاعات ورود خارجی را داخل کانفیگ قرار دهید")
                    in blocks -> throw ProfileError("فایل خارجی خط " + index + " را داخل بخش <$name> قرار دهید")
                    "route" -> checkProfile(args.size in 1..3 && ipv4(args[0]) &&
                        (args.size < 2 || ipv4(args[1])) &&
                        (args.size < 3 || args[2] in setOf("vpn_gateway","net_gateway")), error)
                    "route-ipv6" -> checkProfile(args.size == 1 && ':' in value &&
                        isIp(value.substringBefore('/')) && value.substringAfter('/').toInt() in 0..128, error)
                    "redirect-gateway" -> checkProfile(args.all { it in setOf("def1", "ipv6", "!ipv4") } &&
                        ("!ipv4" !in args || "ipv6" in args), error)
                    "dhcp-option" -> {
                        checkProfile(args.size == 2, error)
                        when (args[0]) {
                            "DNS", "DNS6" -> {
                                checkProfile(resolvers < 16 && isIp(args[1]) &&
                                    (args[0] != "DNS6" || ':' in args[1]), error)
                                resolvers++
                            }
                            "DOMAIN" -> {
                                checkProfile(!searchDomain && validHost(args[1]), error)
                                searchDomain = true
                            }
                            else -> throw ProfileError(error)
                        }
                    }
                    "verb" -> checkProfile(value.toInt() in 0..4, error)
                    "server-poll-timeout" -> checkProfile(
                        value.toIntOrNull()?.let { it > 0 } == true,
                        "server-poll-timeout باید یک عدد صحیح مثبت (ثانیه) باشد؛ خط $index"
                    )
                    "connect-retry" -> {
                        checkProfile(args.size in 1..2 && args.all { it.toIntOrNull()?.let { n -> n > 0 } == true },
                            "connect-retry باید یک یا دو عدد صحیح مثبت (ثانیه) داشته باشد؛ خط $index")
                        // The pinned OpenVPN 3 core ignores this OpenVPN 2.x setting.
                        // Retain it in the original profile and surface it as advisory, not an enforced delay.
                        advisory += name
                    }
                    "resolv-retry" -> checkProfile(value == "infinite" || value.toInt() >= 0, error)
                    "keepalive" -> checkProfile(args.size == 2 && args.all { it.toInt() > 0 }, error)
                    "explicit-exit-notify", "mssfix" -> checkProfile(args.isEmpty() || value.toInt() > 0, error)
                    in numbers -> checkProfile(value.toInt() >= 0, error)
                    else -> throw ProfileError(error)
                }
                if (name == "dhcp-option" && args[0] == "DNS6") {
                    config.appendLine("dhcp-option DNS " + args[1])
                } else if (name !in advisory) config.appendLine(tokens.joinToString(" "))
            }
            val clientMode = "client" in seen || ("pull" in seen && "tls-client" in seen)
            checkProfile(clientMode && seen.containsAll(listOf("remote", "ca", "dev", "remote-cert-tls")),
                "حالت client (یا pull و tls-client)، remote، dev tun، گواهی CA و remote-cert-tls server لازم‌اند")
            checkProfile(("cert" in seen) == ("key" in seen) && ("cert" in seen || "auth-user-pass" in seen),
                "گواهی و کلید کاربر یا auth-user-pass لازم است")
            checkProfile(seen.count { it in listOf("tls-auth", "tls-crypt", "tls-crypt-v2") } <= 1, "چند روش ناسازگار TLS وارد شده است")
            return OpenSpec(text, advisory, config.toString(), "cert" in seen,
                "auth-user-pass" in seen && username == null, promptKey, username, password)
        }
    }
}

/** Typed at confirmation time only. Never serialize this into an intent, a Bundle or the vault. */
internal class OpenInput(
    private val profile: OpenSpec, val username: String, val password: String, val keyPassword: String
) {
    fun matches(spec: OpenSpec) = spec.text == profile.text &&
        (!spec.promptLogin || (username.isNotBlank() && password.isNotEmpty())) &&
        (!spec.promptKey || keyPassword.isNotEmpty()) &&
        listOf(username, password, keyPassword).all { it.length <= 1024 && it.none(Char::isISOControl) }
}
