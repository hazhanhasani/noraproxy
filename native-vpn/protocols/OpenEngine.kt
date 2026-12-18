package com.v2ray.ang.ui.main

/** Runs in NoraTunnelService. Only Android's VPN consent is required. */
internal class OpenEngine(
    private val session: EmbeddedOpenVpnSession, private val spec: OpenSpec,
    private val input: OpenInput?
) : AndroidEngine {
    private var core: OpenCore? = null

    override suspend fun start() {
        if (!spec.kind.available) throw TunnelFailure(Failure.DISABLED)
        if (input != null && !input.matches(spec)) throw TunnelFailure(Failure.AUTH)
        if ((spec.promptLogin || spec.promptKey) && input == null) throw TunnelFailure(Failure.AUTH)
        val client = OpenCore(session)
        core = client
        client.start(spec.engineText, spec.username ?: input?.username.orEmpty(),
            spec.password ?: input?.password.orEmpty(), spec.hasCertificate, input?.keyPassword.orEmpty())
    }

    override fun health(): Signal = when (val status = core?.status()) {
        0 -> Signal.WAITING
        1 -> Signal.LINKED
        2 -> Signal.HEALTHY
        -1 -> Signal.DOWN
        else -> throw TunnelFailure(openVpnFailure(status))
    }

    override suspend fun stop() { core?.stopAndJoin() }
}
