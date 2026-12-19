package com.v2ray.ang.ui.main

internal enum class Failure(val messageFa: String, val retry: Boolean = false) {
    PERMISSION("مجوز اتصال صادر نشد"),
    BUSY("ابتدا اتصال قبلی را قطع کنید"),
    DISABLED(NATIVE_PROFILE_UNAVAILABLE),
    VAULT("خواندن پروفایل رمزگذاری‌شده ممکن نیست"),
    AUTH("نام کاربری، رمز عبور یا کلید پذیرفته نشد"),
    HOST("اثر انگشت SSH با سرور مطابقت ندارد"),
    PROTECT("اندروید نتوانست سوکت SSH را از تونل خارج کند"),
    UNREACHABLE("سرور SSH در دسترس نیست. آدرس و پورت را بررسی کنید", true),
    SSH_HANDSHAKE("مذاکرهٔ SSH با سرور کامل نشد", true),
    SSH_CRYPTO("الگوریتم‌های امن SSH در دستگاه و سرور سازگار نیستند"),
    FORWARD("انتقال پورت در دسترس نیست"),
    OPENVPN("راه‌اندازی OpenVPN داخلی ممکن نشد. تنظیمات مسیر، DNS و گواهی را بررسی کنید"),
    OPENVPN_PROFILE("موتور OpenVPN تنظیمات پروفایل را پیش از اتصال نپذیرفت"),
    OPENVPN_TUN_DNS("تنظیمات DNS تونل OpenVPN پذیرفته نشد"),
    OPENVPN_TUN_ROUTE("تنظیمات آدرس یا مسیر تونل OpenVPN پذیرفته نشد"),
    OPENVPN_TUN_ESTABLISH("اندروید نتوانست رابط VPN را ایجاد کند"),
    OPENVPN_NO_DATA("از تونل OpenVPN داده‌ای دریافت نشد", true),
    TLS("گواهی یا تنظیمات TLS پذیرفته نشد"),
    NETWORK("شبکهٔ اصلی تغییر کرد یا قطع شد", true),
    DNS("پاسخی از DNS دریافت نشد", true),
    TIMEOUT("زمان تأیید اتصال تمام شد", true),
    PEER("تبادل کلید WireGuard تأیید نشد", true),
    ENGINE("راه‌اندازی تونل انجام نشد"),
    LOST("ارتباط تونل قطع شد", true),
    STOP("قطع اتصال تأیید نشد. وضعیت VPN را در اندروید بررسی کنید")
}
// Private JNI status codes, kept in sync with native-vpn/openvpn3/nora.cpp.
internal fun openVpnFailure(status: Int?): Failure = when (status) {
    -2 -> Failure.AUTH
    -3 -> Failure.TLS
    -5 -> Failure.PERMISSION
    -6 -> Failure.TIMEOUT
    -7 -> Failure.OPENVPN_PROFILE
    -8 -> Failure.OPENVPN_TUN_DNS
    -9 -> Failure.OPENVPN_TUN_ROUTE
    -10 -> Failure.OPENVPN_TUN_ESTABLISH
    else -> Failure.OPENVPN
}
internal class TunnelFailure(val issue: Failure) : Exception(issue.name)
internal enum class Signal { WAITING, LINKED, HEALTHY, RECONNECTING, DOWN }
internal enum class Stage { IDLE, AUTHORIZING, STARTING, VERIFYING, ONLINE, RECOVERING, STOPPING, FAILED }
internal data class TunnelState(
    val id: String? = null, val stage: Stage = Stage.IDLE, val issue: Failure? = null, val since: Long? = null,
    val authorization: String? = null, val permissionGrants: Int = 0
) {
    val active get() = id != null && stage !in listOf(Stage.IDLE, Stage.FAILED)
    val online get() = stage == Stage.ONLINE

    fun reserveFor(next: String, attempt: String) = if (active) null else
        TunnelState(next, Stage.AUTHORIZING, authorization = attempt)

    fun permissionResult(attempt: String, granted: Boolean): TunnelState {
        if (stage != Stage.AUTHORIZING || authorization != attempt) return this
        return if (granted) copy(permissionGrants = permissionGrants + 1)
        else finishFor(requireNotNull(id), Failure.PERMISSION)
    }

    // A previous engine must never advance a replacement profile or resurrect a stopped session.
    fun advance(next: TunnelState): TunnelState {
        if (id == null || next.id != id || !active) return this
        val allowed = when (stage) {
            Stage.AUTHORIZING -> next.stage == Stage.STARTING || next.stage == Stage.FAILED
            Stage.STARTING, Stage.VERIFYING, Stage.RECOVERING, Stage.ONLINE ->
                next.stage == Stage.VERIFYING || next.stage == Stage.ONLINE ||
                    next.stage == Stage.RECOVERING || next.stage == Stage.STOPPING
            else -> false
        }
        return if (allowed) next else this
    }

    fun finishFor(owner: String, reason: Failure?) = when {
        id != owner || !active -> this
        reason == null -> TunnelState()
        else -> TunnelState(owner, Stage.FAILED, reason)
    }
}

/** One deadline for negotiation and one for the first authenticated packet.
 * Repeated LINKED notifications must never extend the second deadline. */
internal class ConfirmationWindow(start: Long) {
    private var since = start
    private var awaitingData = false

    fun observe(signal: Signal, now: Long, wireGuard: Boolean): Failure? {
        if (signal == Signal.DOWN) return Failure.LOST
        if (signal == Signal.HEALTHY) {
            since = now
            awaitingData = false
            return null
        }
        if (signal == Signal.LINKED && !awaitingData) {
            awaitingData = true
            since = now
        }
        return when {
            now - since < 45_000L -> null
            awaitingData -> Failure.OPENVPN_NO_DATA
            wireGuard -> Failure.PEER
            else -> Failure.TIMEOUT
        }
    }
}

internal object Recovery {
    fun delayMs(reason: Failure, attempts: Int, stopping: Boolean, wasOnline: Boolean = false): Long? {
        if (stopping || !reason.retry || attempts < 0) return null
        // Initial setup remains bounded. Only recover a previously confirmed session.
        if (!wasOnline && attempts > 3) return null
        return (1500L shl attempts.coerceAtMost(6)).coerceAtMost(60_000L)
    }

    fun wireSignal(handshakes: List<Long>, expected: Int, now: Long): Signal = when {
        expected < 1 || handshakes.size != expected || handshakes.any { it <= 0L } -> Signal.WAITING
        handshakes.any { now - it !in 0L..180_000L } -> Signal.RECONNECTING
        else -> Signal.HEALTHY
    }
}
