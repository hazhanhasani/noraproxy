package com.v2ray.ang.ui.main

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.v2ray.ang.BuildConfig
import ir.tapsell.mediation.Tapsell
import ir.tapsell.mediation.ad.AdStateListener
import ir.tapsell.mediation.ad.request.RequestResultListener
import ir.tapsell.mediation.ad.show.AdShowCompletionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Preloads a rewarded video before a new VPN connection.
 *
 * A connection is started only after Tapsell calls onRewarded. Closing early,
 * failing to show, or having no inventory does not grant the connection.
 * Disconnect and Android system navigation are never gated or intercepted.
 */
class NoraTapsellAds(private val activity: Activity?) {
    private val main = Handler(Looper.getMainLooper())
    private val zoneId = BuildConfig.NORA_TAPSELL_REWARDED_ZONE_ID
    private val configured = BuildConfig.NORA_TAPSELL_ENABLED &&
        activity != null && zoneId.isNotBlank()

    private var stopped = false
    private var initialized = false
    private var loading = false
    private var showing = false
    private var readyAd: String? = null
    private var readyAt = 0L
    private var consecutiveFailures = 0
    private var attempts = 0
    private var loads = 0
    private var impressions = 0
    private var requestGeneration = 0
    private var adGeneration = 0
    private var rewardEarned = false
    private var adClosed = false
    private var onComplete: (() -> Unit)? = null
    private var onNotCompleted: ((String) -> Unit)? = null

    private val _blocking = MutableStateFlow(false)
    val blocking = _blocking.asStateFlow()
    private val _diagnostics = MutableStateFlow(
        if (configured) "آماده‌سازی تبلیغ ویدیویی…" else "تبلیغات در این نسخه فعال نیست"
    )
    val diagnostics = _diagnostics.asStateFlow()

    private var retry: Runnable? = null
    private var timeout: Runnable? = null
    private var showTimeout: Runnable? = null
    private var closeResolution: Runnable? = null

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else main.post { if (!stopped) block() }
    }

    fun start(): Unit = onMain {
        if (stopped || !configured) return@onMain
        if (!initialized) {
            try {
                Tapsell.initialize(requireNotNull(activity).applicationContext)
                initialized = true
            } catch (_: Exception) {
                _diagnostics.value = "مقداردهی سرویس تبلیغ ناموفق بود؛ تلاش مجدد"
                scheduleRetry()
                return@onMain
            }
        }
        preload()
    }

    private fun preload(): Unit = onMain {
        if (!configured || stopped || showing || loading) return@onMain
        if (!initialized) { start(); return@onMain }
        if (readyAd != null && SystemClock.elapsedRealtime() - readyAt < MAX_AD_AGE_MS) return@onMain
        readyAd = null
        retry?.let { main.removeCallbacks(it) }
        retry = null
        loading = true
        attempts++
        _diagnostics.value = "در حال آماده‌سازی تبلیغ…"
        val generation = ++requestGeneration
        timeout = Runnable {
            if (!stopped && loading && generation == requestGeneration) {
                requestGeneration++
                loading = false
                _diagnostics.value = "پاسخ تبلیغ دیر رسید؛ تلاش مجدد"
                scheduleRetry()
            }
        }.also { main.postDelayed(it, REQUEST_TIMEOUT_MS) }

        try {
            Tapsell.requestRewardedAd(
                zoneId,
                object : RequestResultListener {
                    override fun onSuccess(adId: String) = onMain {
                        if (stopped || generation != requestGeneration) return@onMain
                        clearRequestTimeout()
                        loading = false
                        if (adId.isBlank()) {
                            _diagnostics.value = "تبلیغ قابل نمایش دریافت نشد"
                            scheduleRetry()
                            return@onMain
                        }
                        consecutiveFailures = 0
                        readyAd = adId
                        readyAt = SystemClock.elapsedRealtime()
                        loads++
                        _diagnostics.value = "تبلیغ ویدیویی آماده است"
                    }

                    override fun onFailure(message: String) = onMain {
                        if (stopped || generation != requestGeneration) return@onMain
                        clearRequestTimeout()
                        loading = false
                        readyAd = null
                        _diagnostics.value = if (
                            message.contains("fill", ignoreCase = true) ||
                            message.contains("available", ignoreCase = true)
                        ) "فعلاً تبلیغی برای این دستگاه موجود نیست"
                        else "دریافت تبلیغ ناموفق بود؛ تلاش مجدد خودکار"
                        scheduleRetry()
                    }
                }
            )
        } catch (_: Exception) {
            if (generation == requestGeneration) {
                clearRequestTimeout()
                loading = false
                readyAd = null
                _diagnostics.value = "ارتباط با سرویس تبلیغ برقرار نشد"
                scheduleRetry()
            }
        }
    }

    /**
     * Requires a completed rewarded video before starting a new VPN connection.
     * If no ad is ready, the user can keep navigating and retry later.
     */
    fun requireRewardedBeforeConnect(
        onRewarded: () -> Unit,
        onNotCompleted: (String) -> Unit
    ): Unit = onMain {
        if (stopped) {
            onNotCompleted("سرویس تبلیغ آماده نیست؛ دوباره تلاش کن.")
            return@onMain
        }
        // Development builds without production ad credentials remain usable.
        if (!configured) {
            onRewarded()
            return@onMain
        }
        if (showing) {
            onNotCompleted("تبلیغ در حال نمایش است.")
            return@onMain
        }
        val adId = readyAd
        if (adId.isNullOrBlank() ||
            SystemClock.elapsedRealtime() - readyAt > MAX_AD_AGE_MS) {
            readyAd = null
            preload()
            onNotCompleted("تبلیغ هنوز آماده نیست؛ پس از آماده‌شدن دوباره برای اتصال تلاش کن.")
            return@onMain
        }

        readyAd = null
        showing = true
        rewardEarned = false
        adClosed = false
        onComplete = onRewarded
        onNotCompleted = onNotCompleted
        _blocking.value = true
        _diagnostics.value = "برای اتصال، تبلیغ ویدیویی را تا پایان تماشا کن."
        val generation = ++adGeneration
        showTimeout = Runnable {
            if (!stopped && showing && generation == adGeneration) {
                _diagnostics.value = "نمایش تبلیغ کامل نشد"
                finishAd()
            }
        }.also { main.postDelayed(it, SHOW_WATCHDOG_MS) }

        try {
            Tapsell.showRewardedAd(
                adId,
                requireNotNull(activity),
                object : AdStateListener.Rewarded {
                    override fun onAdImpression() = onMain {
                        if (!stopped && generation == adGeneration) {
                            impressions++
                            _diagnostics.value = "تبلیغ در حال نمایش است"
                        }
                    }

                    override fun onAdClicked() = Unit

                    override fun onRewarded() = onMain {
                        if (!stopped && showing && generation == adGeneration) {
                            rewardEarned = true
                            _diagnostics.value = "مشاهدهٔ کامل تبلیغ تأیید شد"
                            if (adClosed) finishAd()
                        }
                    }

                    override fun onAdClosed(completionState: AdShowCompletionState) = onMain {
                        if (stopped || !showing || generation != adGeneration) return@onMain
                        adClosed = true
                        if (rewardEarned) {
                            finishAd()
                        } else {
                            // Allow the SDK's reward callback to arrive immediately after close.
                            closeResolution?.let { main.removeCallbacks(it) }
                            closeResolution = Runnable {
                                if (!stopped && showing && generation == adGeneration) finishAd()
                            }.also { main.postDelayed(it, REWARD_CALLBACK_GRACE_MS) }
                        }
                    }

                    override fun onAdFailed(message: String) = onMain {
                        if (!stopped && generation == adGeneration) {
                            _diagnostics.value = "تبلیغ کامل پخش نشد؛ اتصال شروع نشد"
                            finishAd()
                        }
                    }
                }
            )
        } catch (_: Exception) {
            _diagnostics.value = "نمایش تبلیغ ناموفق بود؛ اتصال شروع نشد"
            finishAd()
        }
    }

    private fun finishAd() {
        if (!showing) return
        showTimeout?.let { main.removeCallbacks(it) }
        closeResolution?.let { main.removeCallbacks(it) }
        showTimeout = null
        closeResolution = null
        showing = false
        _blocking.value = false
        ++adGeneration

        val completed = rewardEarned
        val complete = onComplete
        val notCompleted = onNotCompleted
        onComplete = null
        onNotCompleted = null
        _diagnostics.value = if (completed) "تبلیغ کامل شد؛ اتصال مجاز است"
            else "تبلیغ کامل نشد؛ برای اتصال دوباره تلاش کن."

        if (completed) complete?.invoke()
        else notCompleted?.invoke("برای اتصال باید تبلیغ را تا پایان تماشا کنی.")
        preload()
    }

    private fun scheduleRetry() {
        if (stopped || !configured) return
        retry?.let { main.removeCallbacks(it) }
        val delay = (RETRY_BASE_MS * (1L shl consecutiveFailures.coerceAtMost(3)))
            .coerceAtMost(RETRY_MAX_MS)
        consecutiveFailures++
        retry = Runnable {
            retry = null
            if (!stopped) start()
        }.also { main.postDelayed(it, delay) }
    }

    private fun clearRequestTimeout() {
        timeout?.let { main.removeCallbacks(it) }
        timeout = null
    }

    fun dispose() {
        stopped = true
        ++requestGeneration
        ++adGeneration
        clearRequestTimeout()
        retry?.let { main.removeCallbacks(it) }
        showTimeout?.let { main.removeCallbacks(it) }
        closeResolution?.let { main.removeCallbacks(it) }
        retry = null
        showTimeout = null
        closeResolution = null
        readyAd = null
        loading = false
        showing = false
        onComplete = null
        onNotCompleted = null
        _blocking.value = false
    }

    companion object {
        private const val RETRY_BASE_MS = 15_000L
        private const val RETRY_MAX_MS = 120_000L
        private const val REQUEST_TIMEOUT_MS = 30_000L
        private const val SHOW_WATCHDOG_MS = 120_000L
        private const val REWARD_CALLBACK_GRACE_MS = 1_500L
        private const val MAX_AD_AGE_MS = 8 * 60 * 1000L
    }
}

fun Context.noraActivity(): Activity? {
    var current: Context = this
    while (true) {
        if (current is Activity) return current
        current = (current as? ContextWrapper)?.baseContext ?: return null
    }
}
