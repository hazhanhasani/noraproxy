package com.v2ray.ang.ui.main

import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** All text/QR/gallery/clipboard/file imports share the same automatic routing. */
internal object NoraImportCoordinator {
    private fun fetchPanel(endpoint: String): List<Pair<String, String?>> {
        val client = okhttp3.OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false)
            .proxy(java.net.Proxy.NO_PROXY)
            .dns(object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> {
                    val addresses = okhttp3.Dns.SYSTEM.lookup(hostname)
                    if (addresses.isEmpty() || addresses.any { !publicPanelAddress(it) })
                        throw java.net.UnknownHostException()
                    return addresses
                }
            }).callTimeout(20, java.util.concurrent.TimeUnit.SECONDS).build()
        val request = okhttp3.Request.Builder().url(endpoint).header("User-Agent", "NoraProxy-Android").build()
        return client.newCall(request).execute().use { response ->
            require(response.code == 200)
            val limit = 512 * 1024
            val bytes = response.body.byteStream().use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val n = stream.read(chunk)
                    if (n < 0) break
                    require(out.size() + n <= limit)
                    out.write(chunk, 0, n)
                }
                out.toByteArray()
            }
            try { NoraProfileFormats.panelConfigs(bytes.decodeToString(throwOnInvalidSequence = true)) }
            finally { bytes.fill(0) }
        }
    }

    internal fun publicPanelAddress(ip: java.net.InetAddress): Boolean {
        if (ip.isLoopbackAddress || ip.isAnyLocalAddress || ip.isLinkLocalAddress ||
            ip.isSiteLocalAddress || ip.isMulticastAddress) return false
        val b = ip.address.map { it.toInt() and 255 }
        return if (b.size == 16) b[0] in 32..63 && !(b[0] == 32 && b[1] == 2)
        else b[0] in 1..223 && !(b[0] == 100 && b[1] in 64..127) &&
            !(b[0] == 198 && b[1] in 18..19) && !(b[0] == 192 && b[1] == 0)
    }

    fun accept(activity: MainActivity, viewModel: MainViewModel, payload: String) {
        fun message(text: String) {
            Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
        }
        when (val input = NoraImportRouter.classify(payload)) {
            is NoraImportPayload.Invalid -> message(input.reason)
            is NoraImportPayload.Panel -> activity.lifecycleScope.launch {
                message("در حال دریافت کانفیگ‌های WireGuard و AmneziaWG پنل…")
                try {
                    val count = withContext(Dispatchers.IO) {
                        val records = fetchPanel(input.endpoint)
                        currentCoroutineContext().ensureActive()
                        TunnelVault.addPanel(activity, records)
                    }
                    message(if (count > 0) persianNumber(count.toString()) + " پروفایل محلی اضافه شد. برای تازه‌سازی لینک را دوباره وارد کنید."
                        else "پروفایل سازگار تازه‌ای پیدا نشد یا ظرفیت فهرست پر است.")
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    message("دریافت از پنل انجام نشد. لینک و اعتبار اشتراک را بررسی کنید.")
                }
            }
            is NoraImportPayload.Native -> activity.lifecycleScope.launch {
                try {
                    val reference = withContext(Dispatchers.IO) { OpenAttachment.next(input.text) }
                    if (reference != null) {
                        SharedTunnel.attachment.value = reference
                        return@launch
                    }
                    val row = withContext(Dispatchers.IO) { TunnelVault.save(activity, input.text) }
                    message(row.kind.label + " در لوکیشن‌ها ذخیره شد")
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (e: ProfileError) {
                    message(e.hint)
                } catch (_: Exception) {
                    message("ذخیره امن پروفایل انجام نشد")
                }
            }
            is NoraImportPayload.Raw -> {
                activity.lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        try {
                            Result.success(NoraForegroundSubscriptions.mutateProfiles {
                                val defaultId = NoraImportRouter.ensureRawDefaultGroup()
                                // Explicit Default group instead of the selected group.
                                AngConfigManager.importBatchConfig(input.text, defaultId, true).first
                            })
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (error: Exception) {
                            Result.failure(error)
                        }
                    }
                    result.fold(
                        onSuccess = { count ->
                            if (count > 0) {
                                viewModel.setupGroupTab(forceRefresh = true).join()
                                message("تعداد $count کانفیگ خام به Default اضافه شد")
                            } else {
                                message("کانفیگ معتبری دریافت نشد؛ اطلاعات قبلی حفظ شدند")
                            }
                        },
                        onFailure = {
                            message("ورود کانفیگ انجام نشد؛ لطفاً دوباره تلاش کنید")
                        }
                    )
                }
            }
            is NoraImportPayload.Subscriptions -> {
                activity.lifecycleScope.launch {
                    val report = withContext(Dispatchers.IO) {
                        var created = 0
                        var updated = 0
                        var failed = 0
                        var lastId: String? = null
                        input.urls.forEach { url ->
                            currentCoroutineContext().ensureActive()
                            try {
                                NoraForegroundSubscriptions.mutateProfiles {
                                    val resolved = NoraImportRouter.createOrFindSubscription(url)
                                    if (resolved.created) created++
                                    val current = MmkvManager.decodeSubscription(resolved.guid)
                                    // Fetch only this group under the same lock as refresh/rename/delete.
                                    val result = current?.let {
                                        AngConfigManager.updateConfigViaSub(SubscriptionCache(resolved.guid, it))
                                    }
                                    if (result != null && result.successCount > 0) {
                                        updated++
                                        lastId = resolved.guid
                                    } else {
                                        failed++
                                    }
                                }
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                failed++
                            }
                        }
                        Triple(created, updated, Pair(failed, lastId))
                    }

                    viewModel.setupGroupTab(forceRefresh = true).join()
                    val newSelection = report.third.second
                    // Switching groups during an active VPN session is unsafe.
                    if (!viewModel.uiState.value.isRunning && newSelection != null) {
                        viewModel.subscriptionIdChanged(newSelection)
                    }
                    message(
                        "گروه جدید: ${report.first} · دریافت موفق: ${report.second}" +
                            if (report.third.first > 0)
                                " · دریافت ناموفق: ${report.third.first} (امکان تلاش مجدد)"
                            else ""
                    )
                }
            }
        }
    }
}
