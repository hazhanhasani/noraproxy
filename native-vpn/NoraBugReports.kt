package com.v2ray.ang.ui.main

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.AtomicFile
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.multiprocess.RemoteWorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.v2ray.ang.BuildConfig
import java.io.File
import java.io.FileNotFoundException
import java.io.RandomAccessFile
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import org.json.JSONObject

/** Device-private bounded queue; the only outbound type is an allowlisted count batch. */
internal object NoraBugReports {
    private const val WORK = "nora_optional_bug_reports_v1"
    internal const val JOB_KIND = "nora_report_kind"
    internal const val ACTIVITY_WIFI = "nora_daily_activity_wifi"
    internal const val ACTIVITY_MOBILE = "nora_daily_activity_mobile"
    private const val SCHEMA = 1
    private val lock = Any()

    // The pinned app runs WorkManager in :bg. AtomicFile protects integrity,
    // while this separate lock serializes read/modify/write across processes.
    private inline fun <T> transaction(context: Context, action: () -> T): T = synchronized(lock) {
        RandomAccessFile(File(context.noBackupFilesDir, "nora-bug-report.lock"), "rw").use { guard ->
            guard.channel.lock().use { action() }
        }
    }
    val destination: URI? = NoraBugReportPolicy.endpoint(BuildConfig.NORA_BUG_REPORT_ENDPOINT)

    data class Consent(val answered: Boolean = false, val enabled: Boolean = false, val activity: Boolean = false, val activityMobile: Boolean = false)
    internal data class Dispatch(val grant: Long, val body: String, val batch: String, val activityDay: Long? = null, val activityMobile: Boolean = false)

    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "nora-bug-report-v1.json"))

    private fun state(context: Context): JSONObject = try {
        JSONObject(file(context).readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        JSONObject()
    } catch (_: Exception) {
        JSONObject() // unreadable storage is not consent
    }

    private fun save(context: Context, value: JSONObject) {
        val storage = file(context)
        val out = storage.startWrite()
        try {
            out.write(value.toString().encodeToByteArray())
            storage.finishWrite(out)
        } catch (e: Exception) {
            storage.failWrite(out)
            throw e
        }
    }

    private fun samePolicy(value: JSONObject): Boolean = destination != null &&
        value.optInt("policy") == SCHEMA && value.optString("recipient") == destination.toString()

    private fun grant(value: JSONObject): Long =
        if (samePolicy(value)) value.optLong("granted_at", 0L) else 0L

    suspend fun consent(context: Context): Consent = withContext(Dispatchers.IO) {
        if (destination == null) return@withContext Consent()
        transaction(context) {
            val value = state(context)
            Consent(answered = samePolicy(value), enabled = grant(value) > 0L, activity = grant(value) > 0L && value.optBoolean("daily_activity"),
                activityMobile = grant(value) > 0L && value.optBoolean("daily_activity") && value.optBoolean("activity_mobile"))
        }
    }

    suspend fun setConsent(context: Context, enabled: Boolean): Consent = withContext(Dispatchers.IO) {
        val endpoint = destination ?: return@withContext Consent()
        transaction(context) {
            if (!enabled) file(context).delete() // Remove every pending event before blocking future sends.
            save(context, JSONObject().put("policy", SCHEMA).put("recipient", endpoint.toString())
                .put("granted_at", if (enabled) System.currentTimeMillis() else 0L))
        }
        if (!enabled) {
            val manager = RemoteWorkManager.getInstance(context)
            manager.cancelUniqueWork(WORK)
            manager.cancelUniqueWork(ACTIVITY_WIFI)
            manager.cancelUniqueWork(ACTIVITY_MOBILE)
        }
        Consent(answered = true, enabled = enabled)
    }

    private fun utcDay(now: Long = System.currentTimeMillis()): Long = now / 86_400_000L

    suspend fun setActivityConsent(context: Context, enabled: Boolean, mobile: Boolean = false): Consent {
        val result = withContext(Dispatchers.IO) {
            transaction(context) {
                val value = state(context)
                if (grant(value) <= 0L) return@transaction Consent(answered = samePolicy(value))
                value.put("daily_activity", enabled).put("activity_mobile", enabled && mobile)
                if (!enabled) {
                    value.remove("activity_day")
                    value.remove("activity_nonce")
                    value.remove("activity_delivered")
                }
                save(context, value)
                Consent(answered = true, enabled = true, activity = enabled, activityMobile = enabled && mobile)
            }
        }
        val manager = RemoteWorkManager.getInstance(context)
        if (!result.activityMobile) manager.cancelUniqueWork(ACTIVITY_MOBILE)
        if (!result.activity || result.activityMobile) manager.cancelUniqueWork(ACTIVITY_WIFI)
        if (result.activity) onForeground(context)
        return result
    }

    private fun pruneExpired(value: JSONObject, now: Long): Boolean {
        var changed = false
        for ((key, stamp) in listOf("queue" to "queued_at", "inflight" to "inflight_at")) {
            if (value.has(key) && !NoraBugReportPolicy.isRecent(value.optLong(stamp), now)) {
                value.remove(key)
                value.remove(stamp)
                changed = true
            }
        }
        return changed
    }

    private fun counts(value: JSONObject, now: Long): JSONObject =
        if (NoraBugReportPolicy.isRecent(value.optLong("queued_at"), now)) {
            value.optJSONObject("queue") ?: JSONObject()
        } else JSONObject()

    private fun increment(queue: JSONObject, event: NoraBugEvent) {
        queue.put(event.code, NoraBugReportPolicy.increment(queue.optInt(event.code)))
    }

    suspend fun recordIssue(context: Context, issue: NoraConnectionIssue?) {
        val event = NoraBugReportPolicy.issueEvent(issue) ?: return
        if (destination == null) return
        val accepted = withContext(Dispatchers.IO) {
            transaction(context) {
                val value = state(context)
                if (grant(value) <= 0L) return@transaction false
                val now = System.currentTimeMillis()
                val queue = counts(value, now)
                val oldCreated = value.optLong("queued_at")
                increment(queue, event)
                value.put("queue", queue)
                if (!NoraBugReportPolicy.isRecent(oldCreated, now)) value.put("queued_at", now)
                save(context, value)
                true
            }
        }
        if (accepted) enqueue(context)
    }

    suspend fun onForeground(context: Context) {
        if (destination == null) return
        val pending = withContext(Dispatchers.IO) {
            transaction(context) {
                val value = state(context)
                val grantedAt = grant(value)
                if (grantedAt <= 0L) return@transaction (false to null)
                val now = System.currentTimeMillis()
                var changed = pruneExpired(value, now)
                val queue = counts(value, now)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val last = maxOf(grantedAt, value.optLong("last_exit"))
                    val observed = runCatching {
                        context.getSystemService(ActivityManager::class.java)
                            ?.getHistoricalProcessExitReasons(context.packageName, 0, 8).orEmpty()
                    }.getOrDefault(emptyList()).filter { it.timestamp > last && it.timestamp <= now }
                    observed.filter { NoraBugReportPolicy.isRecent(it.timestamp, now) }.forEach { exit ->
                        val event = when (exit.reason) {
                            ApplicationExitInfo.REASON_CRASH -> NoraBugEvent.Crash
                            ApplicationExitInfo.REASON_CRASH_NATIVE -> NoraBugEvent.NativeCrash
                            ApplicationExitInfo.REASON_ANR -> NoraBugEvent.Anr
                            else -> null
                        }
                        if (event != null) increment(queue, event)
                    }
                    if (observed.isNotEmpty()) {
                        value.put("last_exit", observed.maxOf { it.timestamp })
                        if (queue.length() > 0) {
                            val oldCreated = value.optLong("queued_at")
                            if (!NoraBugReportPolicy.isRecent(oldCreated, now)) value.put("queued_at", now)
                            value.put("queue", queue)
                        }
                        changed = true
                    }
                }
                val today = utcDay(now)
                if (value.optBoolean("daily_activity") && value.optLong("activity_day", -1L) != today) {
                    value.put("activity_day", today)
                        .put("activity_nonce", UUID.randomUUID().toString().replace("-", ""))
                        .put("activity_delivered", false)
                    changed = true
                }
                val activityPending = value.optBoolean("daily_activity") &&
                    value.optLong("activity_day", -1L) == today && !value.optBoolean("activity_delivered")
                if (changed) save(context, value)
                val activityWork = if (!activityPending) null else if (value.optBoolean("activity_mobile")) ACTIVITY_MOBILE else ACTIVITY_WIFI
                (queue.length() > 0 || value.has("inflight")) to activityWork
            }
        }
        if (pending.first) enqueue(context)
        pending.second?.let { enqueue(context, it) }
    }

    private fun enqueue(context: Context, kind: String = WORK) {
        val network = if (NoraBugReportPolicy.mayUseMetered(kind != WORK, kind == ACTIVITY_MOBILE))
            NetworkType.CONNECTED else NetworkType.UNMETERED
        val constraints = Constraints.Builder().setRequiredNetworkType(network).build()
        val request = OneTimeWorkRequestBuilder<NoraBugReportWorker>()
            .setInputData(workDataOf(JOB_KIND to kind))
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        RemoteWorkManager.getInstance(context).enqueueUniqueWork(kind, ExistingWorkPolicy.KEEP, request)
    }

    internal fun prepare(context: Context, kind: String?): Dispatch? = transaction(context) {
        val value = state(context)
        val authorized = grant(value)
        if (authorized <= 0L) return@transaction null
        val now = System.currentTimeMillis()
        if (kind == ACTIVITY_WIFI || kind == ACTIVITY_MOBILE) {
            val mobile = kind == ACTIVITY_MOBILE
            val today = utcDay(now)
            val nonce = value.optString("activity_nonce")
            if (!value.optBoolean("daily_activity") || value.optBoolean("activity_mobile") != mobile ||
                value.optLong("activity_day", -1L) != today || value.optBoolean("activity_delivered") ||
                nonce.length != 32) return@transaction null
            val payload = JSONObject().put("schema", 1).put("day", today).put("nonce", nonce)
            return@transaction Dispatch(authorized, payload.toString(), nonce, today, mobile)
        }
        val previous = value.optJSONObject("inflight")
        if (previous != null && NoraBugReportPolicy.isRecent(value.optLong("inflight_at"), now)) {
            return@transaction Dispatch(authorized, previous.toString(), previous.getString("batch"))
        }
        val events = JSONObject()
        val queue = counts(value, now)
        NoraBugEvent.entries.forEach { event ->
            val count = queue.optInt(event.code).coerceIn(0, NoraBugReportPolicy.MAX_PER_EVENT)
            if (count > 0) events.put(event.code, count)
        }
        value.remove("inflight")
        value.remove("queue")
        value.remove("queued_at")
        if (events.length() == 0) {
            save(context, value)
            return@transaction null
        }
        val batch = UUID.randomUUID().toString().replace("-", "")
        val payload = JSONObject().put("schema", SCHEMA).put("batch", batch)
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("android_api", Build.VERSION.SDK_INT)
            .put("events", events)
        value.put("inflight", payload).put("inflight_at", now)
        save(context, value)
        Dispatch(authorized, payload.toString(), batch)
    }

    internal fun isAuthorized(context: Context, dispatch: Dispatch): Boolean = transaction(context) {
        val value = state(context)
        if (dispatch.activityDay != null) return@transaction grant(value) == dispatch.grant &&
            value.optBoolean("daily_activity") && value.optBoolean("activity_mobile") == dispatch.activityMobile &&
            !value.optBoolean("activity_delivered") &&
            dispatch.activityDay == utcDay() && value.optLong("activity_day", -1L) == dispatch.activityDay &&
            value.optString("activity_nonce") == dispatch.batch
        grant(value) == dispatch.grant && value.optJSONObject("inflight")?.optString("batch") == dispatch.batch
    }

    internal fun finish(context: Context, dispatch: Dispatch) = transaction(context) {
        val value = state(context)
        if (dispatch.activityDay != null) {
            if (grant(value) == dispatch.grant && value.optBoolean("daily_activity") &&
                value.optLong("activity_day", -1L) == dispatch.activityDay &&
                value.optString("activity_nonce") == dispatch.batch) {
                value.put("activity_delivered", true)
                save(context, value)
            }
            return@transaction
        }
        if (grant(value) == dispatch.grant && value.optJSONObject("inflight")?.optString("batch") == dispatch.batch) {
            value.remove("inflight")
            value.remove("inflight_at")
            save(context, value)
        }
    }
}

class NoraBugReportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val destination = NoraBugReports.destination ?: return@withContext Result.success()
        try {
            val kind = inputData.getString(NoraBugReports.JOB_KIND)
            repeat(if (kind == NoraBugReports.ACTIVITY_WIFI || kind == NoraBugReports.ACTIVITY_MOBILE) 1 else 2) {
                val dispatch = NoraBugReports.prepare(applicationContext, kind) ?: return@withContext Result.success()
                coroutineContext.ensureActive()
                val status = upload(destination, dispatch)
                if (status == null) return@withContext Result.success()
                if (NoraBugReportPolicy.retryable(status) && runAttemptCount < 4) return@withContext Result.retry()
                if (dispatch.activityDay == null || NoraBugReportPolicy.activityAcknowledged(status)) {
                    NoraBugReports.finish(applicationContext, dispatch)
                } else {
                    return@withContext Result.failure()
                }
            }
            Result.success()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            if (runAttemptCount < 4) Result.retry() else Result.failure()
        }
    }

    private fun upload(destination: URI, dispatch: NoraBugReports.Dispatch): Int? {
        val body = dispatch.body.encodeToByteArray()
        if (body.size > NoraBugReportPolicy.MAX_BYTES) return 413
        if (!NoraBugReports.isAuthorized(applicationContext, dispatch)) return null
        val endpoint = if (dispatch.activityDay == null) destination else destination.resolve("/v1/daily-activity")
        val connection = endpoint.toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 4000
            connection.readTimeout = 4000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setFixedLengthStreamingMode(body.size)
            if (!NoraBugReports.isAuthorized(applicationContext, dispatch)) return null
            connection.outputStream.use { it.write(body) }
            return connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}
