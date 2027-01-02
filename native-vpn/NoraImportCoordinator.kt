package com.v2ray.ang.ui.main

import android.net.Uri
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
    /** The inherited picker is also routed through the bounded Nora import path. */
    fun acceptFile(activity: MainActivity, viewModel: MainViewModel, uri: Uri) {
        activity.lifecycleScope.launch {
            val text = SharedTunnel.read(activity, uri)
            if (text != null) accept(activity, viewModel, text)
            else Toast.makeText(activity, "فایل متنی خالی، ناخوانا یا بیش از حد بزرگ است", Toast.LENGTH_LONG).show()
        }
    }

    fun accept(activity: MainActivity, viewModel: MainViewModel, payload: String) {
        fun message(text: String) {
            Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
        }
        when (val input = NoraImportRouter.classify(payload)) {
            is NoraImportPayload.Invalid -> message(input.reason)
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
                                NoraForegroundSubscriptions.imported()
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
                val admitted = NoraVisits.manual(activity.lifecycleScope) {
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
                                        NoraForegroundSubscriptions.updateKeepingMeasuredDelays(
                                            SubscriptionCache(resolved.guid, it),
                                            activity.getSharedPreferences(NoraRoutePreferences.FILE, android.content.Context.MODE_PRIVATE)
                                        )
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
                    NoraForegroundSubscriptions.imported()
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
                if (!admitted) message("پس از پایان سنجش یا به‌روزرسانی دوباره تلاش کنید")
            }
        }
    }
}
