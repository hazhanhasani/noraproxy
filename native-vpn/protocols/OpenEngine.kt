package com.v2ray.ang.ui.main

/** Runs in NoraTunnelService. Only Android's VPN consent is required. */
internal class OpenEngine(
    private val session: EmbeddedOpenVpnSession, private val spec: OpenSpec,
    private val input: OpenInput?
) : AndroidEngine {
    private var core: OpenCore? = null

    override suspend fun start() {
        if (input != null && !input.matches(spec)) throw TunnelFailure(Failure.AUTH)
        if ((spec.promptLogin || spec.promptKey) && input == null) throw TunnelFailure(Failure.AUTH)
        val client = OpenCore(session)
        core = client
        client.start(spec.engineText, spec.username ?: input?.username.orEmpty(),
            spec.password ?: input?.password.orEmpty(), spec.hasCertificate, input?.keyPassword.orEmpty())
    }

    override fun health(): Signal = when (core?.status()) {
        0, 1 -> Signal.WAITING
        2 -> Signal.HEALTHY
        -1 -> Signal.DOWN
        -2 -> throw TunnelFailure(Failure.AUTH)
        -3 -> throw TunnelFailure(Failure.TLS)
        -5 -> throw TunnelFailure(Failure.PERMISSION)
        -6 -> throw TunnelFailure(Failure.TIMEOUT)
        else -> throw TunnelFailure(Failure.OPENVPN)
    }

    override suspend fun stop() { core?.stopAndJoin() }
}
