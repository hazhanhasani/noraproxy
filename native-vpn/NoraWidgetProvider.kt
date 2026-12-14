package com.v2ray.ang.receiver

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.core.LauncherManager

/** Publishes a privacy-minimal snapshot from Nora's foreground UI to the widget. */
object NoraWidgetSnapshot {
    private const val HIDE_NAME = "nora_widget_private"
    fun isPrivate() = MmkvManager.decodeSettingsBool(HIDE_NAME, false)
    fun setPrivate(enabled: Boolean) = MmkvManager.encodeSettings(HIDE_NAME, enabled)

    const val ACTION_UPDATE = "app.noraproxy.action.WIDGET_SNAPSHOT"

    fun publish(context: Context, connected: Boolean, serverName: String, pingMs: Long?,
                protocol: String, hideName: Boolean) {
        // WidgetProvider runs in the :daemon process. Send the snapshot in the
        // broadcast; that process persists it locally for later widget refreshes.
        context.sendBroadcast(
            Intent(context, WidgetProvider::class.java).apply {
                action = ACTION_UPDATE
                putExtra("connected", connected)
                putExtra("server_name", if (hideName) "" else serverName.take(42))
                putExtra("protocol", protocol.take(18))
                putExtra("ping_ms", pingMs?.takeIf { it > 0L } ?: -1L)
            }
        )
    }
}

/** Nora-branded home-screen widget with live connection, profile and measured ping. */
class WidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        updateWidget(context, appWidgetManager, appWidgetIds, CoreServiceManager.isRunning())
    }

    private fun updateWidget(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        isRunning: Boolean
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_switch)
        val toggle = Intent(context, WidgetProvider::class.java).apply {
            action = AppConfig.BROADCAST_ACTION_WIDGET_CLICK
        }
        val pending = PendingIntent.getBroadcast(
            context,
            R.id.layout_switch,
            toggle,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        views.setOnClickPendingIntent(R.id.layout_switch, pending)
        val snapshot = context.getSharedPreferences("nora_widget_snapshot", Context.MODE_PRIVATE)
        val pingMs = snapshot.getLong("ping_ms", -1L)
        val protocol = snapshot.getString("protocol", "").orEmpty()
        val state = listOfNotNull("متصل", protocol.takeIf { it.isNotBlank() },
            "${pingMs}ms".takeIf { pingMs > 0L }).joinToString(" · ")
        views.setTextViewText(
            R.id.widget_connection_state,
            if (isRunning) {
                state
            } else "قطع"
        )
        val activeName = if (isRunning && !NoraWidgetSnapshot.isPrivate()) {
            runCatching { CoreServiceManager.getRunningServerName() }.getOrDefault("").trim()
                .ifBlank { snapshot.getString("server_name", "").orEmpty().trim() }
        } else ""
        views.setTextViewText(
            R.id.widget_server_name,
            when {
                !isRunning -> "برای اتصال لمس کنید"
                "://" in activeName -> "اتصال فعال است"
                activeName.isNotBlank() -> activeName.take(42)
                else -> "اتصال فعال است"
            }
        )
        if (isRunning) {
            views.setInt(R.id.image_switch, "setImageResource", R.drawable.ic_stop_24dp)
            views.setInt(R.id.layout_background, "setBackgroundResource", R.drawable.ic_rounded_corner_active)
        } else {
            views.setInt(R.id.image_switch, "setImageResource", R.drawable.ic_play_24dp)
            views.setInt(R.id.layout_background, "setBackgroundResource", R.drawable.ic_rounded_corner_inactive)
        }
        appWidgetIds.forEach { manager.updateAppWidget(it, views) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            NoraWidgetSnapshot.ACTION_UPDATE -> {
                val connected = intent.getBooleanExtra("connected", CoreServiceManager.isRunning())
                context.getSharedPreferences("nora_widget_snapshot", Context.MODE_PRIVATE).edit()
                    .putString("protocol", intent.getStringExtra("protocol").orEmpty().take(18))
                    .putString("server_name", if (NoraWidgetSnapshot.isPrivate()) "" else
                        intent.getStringExtra("server_name").orEmpty().take(42))
                    .putLong("ping_ms", intent.getLongExtra("ping_ms", -1L))
                    .apply()
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, WidgetProvider::class.java))
                updateWidget(context, manager, ids, connected)
            }

            AppConfig.BROADCAST_ACTION_WIDGET_CLICK -> {
                if (CoreServiceManager.isRunning()) {
                    LauncherManager.stopService(context)
                } else {
                    LauncherManager.startServiceFromToggle(context)
                }
            }

            AppConfig.BROADCAST_ACTION_ACTIVITY -> {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, WidgetProvider::class.java))
                when (intent.getIntExtra("key", 0)) {
                    AppConfig.MSG_STATE_RUNNING, AppConfig.MSG_STATE_START_SUCCESS -> {
                        context.getSharedPreferences("nora_widget_snapshot", Context.MODE_PRIVATE)
                            .edit().putLong("ping_ms", -1L).remove("protocol").remove("server_name").apply()
                        updateWidget(context, manager, ids, true)
                    }

                    AppConfig.MSG_STATE_NOT_RUNNING,
                    AppConfig.MSG_STATE_START_FAILURE,
                    AppConfig.MSG_STATE_STOP_SUCCESS -> {
                        context.getSharedPreferences("nora_widget_snapshot", Context.MODE_PRIVATE)
                            .edit().putLong("ping_ms", -1L).remove("protocol").remove("server_name").apply()
                        updateWidget(context, manager, ids, false)
                    }
                }
            }
        }
    }
}
