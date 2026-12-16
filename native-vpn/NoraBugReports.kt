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
    private const val WORK = "nora_optional_bug_reports_v2"
    private const val LEGACY_WORK = "nora_optional_bug_reports_v1"
    internal const val JOB_KIND = "nora_report_kind"
    internal const val ACTIVITY_WIFI = "nora_daily_activity_wifi"
    internal const val ACTIVITY_MOBILE = "nora_daily_activity_mobile"
    private const val CONSENT_SCHEMA = 3
    private val lock = Any()

    // The pinned app runs WorkManager in :bg. AtomicFile protects integrity,
    // while this separate lock serializes read/modify/write across processes.
    private inline fun <T> transaction(context: Context, action: () -> T): T = synchronized(lock) {
        RandomAccessFile(File(context.noBackupFilesDir, "nora-bug-report.lock"), "rw").use { guard ->
            guard.channel.lock().use { action() }
        }
    }
    val destination: URI? = NoraBugReportPolicy.endpoint(BuildConfig.NORA_BUG_REPORT_ENDPOINT)

    data class Consent(val answered: Boolean = false, val enabled: Boolean = false)
    data class Summary(
        val pending: Map<NoraBugEvent, Int>,
        val expiresAt: Long?,
        val confirmedAt: Long,
        val receiptConfirmed: Boolean,
        val receiptPending: Boolean,
        val errorStatus: Int?,
        val receiptStatus: Int?
    )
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
        value.optInt("policy") == CONSENT_SCHEMA && value.optString("recipient") == destination.toString()

    private fun grant(value: JSONObject): Long =
        if (samePolicy(value)) value.optLong("granted_at", 0L) else 0L

    suspend fun consent(context: Context): Consent = withContext(Dispatchers.IO) {
        if (destination == null) return@withContext Consent()
        transaction(context) {
            val value = state(context)
            Consent(answered = samePolicy(value), enabled = grant(value) > 0L)
        }
    }

    /**
     * One explicit choice controls all reporting:
     * bounded error counts and the rotating daily receipt may use any connected
     * network. Schema 3 asks existing installs to review the expanded mobile-data scope.
     */
    suspend fun setConsent(context: Context, enabled: Boolean): Consent = withContext(Dispatchers.IO) {
        val endpoint = destination ?: return@withContext Consent()
        val scope = NoraBugReportPolicy.reportingScope(enabled)
        transaction(context) {
            if (!enabled) file(context).delete() // Clear pending events and old daily receipts.
            save(context, JSONObject()
                .put("policy", CONSENT_SCHEMA)
                .put("recipient", endpoint.toString())
                .put("granted_at", if (enabled) System.currentTimeMillis() else 0L)
                .put("daily_activity", scope.dailyActivity)
                .put("activity_mobile", scope.mobileDailyActivity))
        }
        val manager = RemoteWorkManager.getInstance(context)
        // Old v1 error work was constrained to unmetered networks; do not let it
        // hold the new connected-network request behind its obsolete constraint.
        manager.cancelUniqueWork(LEGACY_WORK)
        if (!enabled) {
            manager.cancelUniqueWork(WORK)
            manager.cancelUniqueWork(ACTIVITY_WIFI)
            manager.cancelUniqueWork(ACTIVITY_MOBILE)
        } else {
            // The consent dialog may have appeared after ON_START; schedule today's receipt now.
            onForeground(context)
        }
        Consent(answered = true, enabled = enabled)
    }

    private fun utcDay(now: Long = System.currentTimeMillis()): Long = now / 86_400_000L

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

    // Display only counts from the closed event list. Never return receipt/batch IDs to UI.
    suspend fun summary(context: Context): Summary? = withContext(Dispatchers.IO) {
        transaction(context) {
            val value = state(context)
            if (grant(value) <= 0L) return@transaction null
            val now = System.currentTimeMillis()
            if (pruneExpired(value, now)) save(context, value)
            val queued = value.optJSONObject("queue")
            val inflight = value.optJSONObject("inflight")?.optJSONObject("events")
            val pending = NoraBugEvent.entries.mapNotNull { event ->
                fun count(obj: JSONObject?) = (obj?.optInt(event.code) ?: 0)
                    .coerceIn(0, NoraBugReportPolicy.MAX_PER_EVENT)
                val total = count(queued) + count(inflight)
                if (total > 0) event to total else null
            }.toMap()
            val today = value.optLong("activity_day", -1L) == utcDay(now)
            val delivered = today && value.optBoolean("activity_delivered")
            val expiresAt = listOf(value.optLong("queued_at"), value.optLong("inflight_at"))
                .filter { NoraBugReportPolicy.isRecent(it, now) }.minOrNull()?.plus(NoraBugReportPolicy.TTL_MS)
            Summary(pending, expiresAt, value.optLong("confirmed_at"), delivered, today && !delivered,
                value.optInt("error_status").takeIf { value.has("error_status") && inflight != null },
                value.optInt("receipt_status").takeIf { value.has("receipt_status") && today && !delivered })
        }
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
                    value.remove("receipt_status")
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

    /** A manual retry only schedules already-consented work. Never synthesize a new report. */
    suspend fun retryPending(context: Context): Boolean = withContext(Dispatchers.IO) {
        val jobs = transaction(context) {
            val value = state(context)
            if (grant(value) <= 0L) return@transaction emptyList<String>()
            val now = System.currentTimeMillis()
            if (pruneExpired(value, now)) save(context, value)
            buildList {
                if (value.has("queue") || value.has("inflight")) add(WORK)
                if (value.optBoolean("daily_activity") && !value.optBoolean("activity_delivered") &&
                    value.optLong("activity_day", -1L) == utcDay(now)) {
                    add(if (value.optBoolean("activity_mobile")) ACTIVITY_MOBILE else ACTIVITY_WIFI)
                }
            }
        }
        // Keep existing work/backoff. Never hold the file lock while waiting for the scheduler.
        jobs.forEach { enqueue(context, it, awaitScheduling = true) }
        jobs.isNotEmpty()
    }

    private fun enqueue(context: Context, kind: String = WORK, awaitScheduling: Boolean = false) {
        val network = if (NoraBugReportPolicy.mayUseMeteredNetwork(
                isDailyActivity = kind != WORK,
                dailyActivityMobileAllowed = kind == ACTIVITY_MOBILE
            )) NetworkType.CONNECTED else NetworkType.UNMETERED
        val constraints = Constraints.Builder().setRequiredNetworkType(network).build()
        val request = OneTimeWorkRequestBuilder<NoraBugReportWorker>()
            .setInputData(workDataOf(JOB_KIND to kind))
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        val scheduled = RemoteWorkManager.getInstance(context).enqueueUniqueWork(kind, ExistingWorkPolicy.KEEP, request)
        if (awaitScheduling) scheduled.get(5, TimeUnit.SECONDS)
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
            val payload = JSONObject().put("schema", NoraBugReportPolicy.REPORT_SCHEMA).put("day", today).put("nonce", nonce)
            return@transaction Dispatch(authorized, payload.toString(), nonce, today, mobile)
        }
        val previous = value.optJSONObject("inflight")
        if (previous != null && NoraBugReportPolicy.isRecent(value.optLong("inflight_at"), now)) {
            return@transaction Dispatch(authorized, previous.toString(), previous.getString("batch"))
        }
        val events = JSONObject()
        val created = value.optLong("queued_at")
        val queue = counts(value, now)
        value.remove("inflight_at")
        value.remove("error_status")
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
        val payload = JSONObject().put("schema", NoraBugReportPolicy.REPORT_SCHEMA).put("batch", batch)
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("android_api", Build.VERSION.SDK_INT)
            .put("events", events)
        value.put("inflight", payload).put("inflight_at", created)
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
        grant(value) == dispatch.grant && value.optJSONObject("inflight")?.optString("batch") == dispatch.batch &&
            NoraBugReportPolicy.isRecent(value.optLong("inflight_at"), System.currentTimeMillis())
    }

    internal fun observe(context: Context, dispatch: Dispatch, status: Int) = transaction(context) {
        val value = state(context)
        if (grant(value) != dispatch.grant) return@transaction
        val accepted = NoraBugReportPolicy.delivery(status, 0) == NoraBugReportPolicy.Delivery.Accepted
        if (dispatch.activityDay != null) {
            if (value.optLong("activity_day", -1L) != dispatch.activityDay ||
                value.optString("activity_nonce") != dispatch.batch || value.optBoolean("activity_delivered")) return@transaction
            if (accepted) {
                value.put("activity_delivered", true)
                value.remove("receipt_status")
            } else value.put("receipt_status", status)
        } else {
            if (value.optJSONObject("inflight")?.optString("batch") != dispatch.batch) return@transaction
            if (accepted) {
                value.remove("inflight")
                value.remove("inflight_at")
                value.remove("error_status")
                value.put("confirmed_at", System.currentTimeMillis())
            } else value.put("error_status", status)
        }
        save(context, value)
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
                val status = try {
                    upload(destination, dispatch) ?: return@withContext Result.success()
                } catch (_: java.io.IOException) { 0 }
                coroutineContext.ensureActive()
                NoraBugReports.observe(applicationContext, dispatch, status)
                when (NoraBugReportPolicy.delivery(status, runAttemptCount)) {
                    NoraBugReportPolicy.Delivery.Accepted -> Unit
                    NoraBugReportPolicy.Delivery.Retry -> return@withContext Result.retry()
                    NoraBugReportPolicy.Delivery.Pending -> return@withContext Result.failure()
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
