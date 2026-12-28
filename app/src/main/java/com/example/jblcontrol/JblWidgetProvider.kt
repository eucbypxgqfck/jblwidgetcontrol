package com.example.jblcontrol

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import kotlin.concurrent.thread

class JblWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_SEND_CMD = "com.example.jblcontrol.ACTION_SEND_CMD"
        const val EXTRA_MODE_ID = "extra_mode_id"
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context, 0))
        }
    }

    private fun buildRemoteViews(context: Context, flashModeId: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_jbl)

        views.setOnClickPendingIntent(R.id.btn_anc, getPendingIntent(context, JblBluetoothManager.MODE_ANC))
        views.setOnClickPendingIntent(R.id.btn_ambient, getPendingIntent(context, JblBluetoothManager.MODE_AMBIENT))
        views.setOnClickPendingIntent(R.id.btn_talkthru, getPendingIntent(context, JblBluetoothManager.MODE_TALKTHRU))
        views.setOnClickPendingIntent(R.id.btn_off, getPendingIntent(context, JblBluetoothManager.MODE_OFF))

        val orange = Color.parseColor("#F15A24")
        val white = Color.parseColor("#E0E0E0")

        views.setInt(R.id.btn_anc, "setBackgroundResource", if (flashModeId == 1) R.drawable.bg_btn_flash else R.drawable.bg_btn_inactive)
        views.setInt(R.id.btn_ambient, "setBackgroundResource", if (flashModeId == 2) R.drawable.bg_btn_flash else R.drawable.bg_btn_inactive)
        views.setInt(R.id.btn_talkthru, "setBackgroundResource", if (flashModeId == 3) R.drawable.bg_btn_flash else R.drawable.bg_btn_inactive)
        views.setInt(R.id.btn_off, "setBackgroundResource", if (flashModeId == 4) R.drawable.bg_btn_flash else R.drawable.bg_btn_inactive)

        views.setTextColor(R.id.text_anc, if (flashModeId == 1) orange else white)
        views.setTextColor(R.id.text_ambient, if (flashModeId == 2) orange else white)
        views.setTextColor(R.id.text_talkthru, if (flashModeId == 3) orange else white)
        views.setTextColor(R.id.text_off, if (flashModeId == 4) orange else white)

        return views
    }

    private fun getPendingIntent(context: Context, modeId: Int): PendingIntent {
        val intent = Intent(context, JblWidgetProvider::class.java).apply {
            action = ACTION_SEND_CMD
            putExtra(EXTRA_MODE_ID, modeId)
        }
        return PendingIntent.getBroadcast(
            context,
            modeId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_SEND_CMD) {
            val modeId = intent.getIntExtra(EXTRA_MODE_ID, 0)
            if (modeId == 0) return

            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, JblWidgetProvider::class.java))

            for (id in ids) manager.updateAppWidget(id, buildRemoteViews(context, modeId))

            val pendingResult = goAsync()
            thread {
                val success = JblBluetoothManager.sendModeCommand(context, modeId)
                if (success) Thread.sleep(400)
                for (id in ids) manager.updateAppWidget(id, buildRemoteViews(context, 0))
                pendingResult.finish()
            }
        }
    }
}
