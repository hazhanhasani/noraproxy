package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraExitRouteGuardTest {
    private val url = "https://api.ip.sb/geoip"
    private fun config(rules: String = "[]", strategy: String = "AsIs",
        inbound: String = """{"tag":"socks","protocol":"socks","listen":"127.0.0.1","port":10808}""",
        protocol: String = "vless") = """{
        "inbounds":[$inbound],
        "outbounds":[{"tag":"proxy","protocol":"$protocol"},{"tag":"direct","protocol":"freedom"},{"tag":"block","protocol":"blackhole"}],
        "routing":{"domainStrategy":"$strategy","rules":$rules}
    }"""

    @Test fun ordinaryProxyAndRulesWhichCannotMatchAreAllowed() {
        assertTrue(NoraExitRouteGuard.permits(config(), 10808, url))
        assertTrue(NoraExitRouteGuard.permits(config("""[
            {"type":"field","inboundTag":["tun"],"outboundTag":"direct"},
            {"type":"field","domain":["domain:example.org"],"outboundTag":"direct"},
            {"type":"field","ip":["geoip:private"],"outboundTag":"direct"},
            {"type":"field","network":"udp","outboundTag":"direct"}
        ]"""), 10808, url))
        assertTrue(NoraExitRouteGuard.permits(config("""[
            {"type":"field","domain":["full:api.ip.sb"],"outboundTag":"proxy"},
            {"type":"field","network":"tcp","outboundTag":"direct"}
        ]"""), 10808, url))
    }

    @Test fun dnsOnlyPortRuleCannotMatchHttpsConnect() {
        fun rule(port: String) = config("""[{"type":"field","inboundTag":["socks"],"port":$port,"outboundTag":"direct"}]""")
        assertTrue(NoraExitRouteGuard.permits(rule("\"53\""),10808,url))
        assertTrue(NoraExitRouteGuard.permits(rule("53"),10808,url))
        assertTrue(NoraExitRouteGuard.permits(rule("\"53,80,1000-2000\""),10808,url))
        for (port in listOf("443", "\"53,443\"", "\"400-500\"", "\"invalid\"", "\"53,invalid\"", "\"0\"", "\"65536\""))
            assertFalse(NoraExitRouteGuard.permits(rule(port),10808,url))
    }

    @Test fun cannotProbeThroughPossibleDirectOrUnknownRouting() {
        for (rule in listOf(
            """{"type":"field","domain":["domain:ip.sb"],"outboundTag":"direct"}""",
            """{"type":"field","domain":["geosite:cn"],"outboundTag":"direct"}""",
            """{"type":"field","domain":["regexp:.*"],"outboundTag":"block"}""",
            """{"type":"field","network":"tcp","balancerTag":"other"}""",
            """{"type":"field","outboundTag":"direct"}"""
        )) assertFalse(NoraExitRouteGuard.permits(config("[$rule]"),10808,url))
        assertFalse(NoraExitRouteGuard.permits(config("""[{"type":"field","ip":["geoip:private"],"outboundTag":"direct"}]""","IPOnDemand"),10808,url))
    }

    @Test fun disabledListenerInvalidUrlAndNonProxyDefaultNeverProbe() {
        for (candidate in listOf("http://api.ip.sb/geoip","https://127.0.0.1/path",
            "https://user:pass@api.ip.sb/geoip","https://api.ip.sb:8443/path","https://api.ip.sb/path#x"))
            assertFalse(NoraExitRouteGuard.permits(config(),10808,candidate))
        assertFalse(NoraExitRouteGuard.permits(config(),0,url))
        assertFalse(NoraExitRouteGuard.permits(config(),10809,url))
        assertFalse(NoraExitRouteGuard.permits(config(protocol="freedom"),10808,url))
        assertFalse(NoraExitRouteGuard.permits(config(inbound="""{"tag":"socks","protocol":"tun","port":10808}"""),10808,url))
        assertFalse(NoraExitRouteGuard.permits("{}",10808,url))
        assertFalse(NoraExitRouteGuard.permits("not json",10808,url))
    }
}
