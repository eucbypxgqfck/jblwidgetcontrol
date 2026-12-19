package com.example.jblcontrol

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import android.widget.Toast
import java.util.UUID
import kotlin.concurrent.thread

class JblWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_SEND_CMD = "com.example.jblcontrol.ACTION_SEND_CMD"
        const val EXTRA_HEX = "extra_hex"
        const val EXTRA_NAME = "extra_name"
        const val EXTRA_MODE_ID = "extra_mode_id"

        const val MAC_ADDRESS = "A8:E6:E8:32:57:F3"
        val SERVICE_UUID: UUID = UUID.fromString("00000000-0000-0000-0000-99aabbccddeeff")
        const val RFCOMM_CHANNEL = 21

        const val CMD_ANC = "055a0600060e000a0100"
        const val CMD_AMBIENT = "055a0600060e000a0a04"
        const val CMD_TALKTHRU = "055a0600060e000a0904"
        const val CMD_OFF = "055a0400060e000b"
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context, 0))
        }
    }

    private fun buildRemoteViews(context: Context, flashModeId: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_jbl)

        views.setOnClickPendingIntent(R.id.btn_anc, getPendingIntent(context, 1, CMD_ANC, "ANC"))
        views.setOnClickPendingIntent(R.id.btn_ambient, getPendingIntent(context, 2, CMD_AMBIENT, "Ambient Aware"))
        views.setOnClickPendingIntent(R.id.btn_talkthru, getPendingIntent(context, 3, CMD_TALKTHRU, "TalkThru"))
        views.setOnClickPendingIntent(R.id.btn_off, getPendingIntent(context, 4, CMD_OFF, "Off"))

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

    private fun getPendingIntent(context: Context, modeId: Int, hex: String, name: String): PendingIntent {
        val intent = Intent(context, JblWidgetProvider::class.java).apply {
            action = ACTION_SEND_CMD
            putExtra(EXTRA_MODE_ID, modeId)
            putExtra(EXTRA_HEX, hex)
            putExtra(EXTRA_NAME, name)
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
            val hex = intent.getStringExtra(EXTRA_HEX) ?: return
            val modeName = intent.getStringExtra(EXTRA_NAME) ?: ""
            val modeId = intent.getIntExtra(EXTRA_MODE_ID, 0)

            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, JblWidgetProvider::class.java))

            // 1. МГНОВЕННО красим в оранжевый сразу при нажатии (до подключения по Bluetooth)
            for (id in ids) manager.updateAppWidget(id, buildRemoteViews(context, modeId))

            val pendingResult = goAsync()
            thread {
                val success = sendHexCommand(context, hex, modeName)
                // 2. Если команда ушла — держим подсветку ещё 400 мс, если ошибка — гасим сразу
                if (success) Thread.sleep(400)
                for (id in ids) manager.updateAppWidget(id, buildRemoteViews(context, 0))
                pendingResult.finish()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendHexCommand(context: Context, hex: String, modeName: String): Boolean {
        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bluetoothManager.adapter

        if (adapter == null || !adapter.isEnabled) {
            showToast(context, "Включите Bluetooth")
            return false
        }

        val device = adapter.getRemoteDevice(MAC_ADDRESS)
        var socket: BluetoothSocket? = null

        try {
            socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID)
            socket.connect()
        } catch (se: SecurityException) {
            showToast(context, "Нет прав Bluetooth! Откройте приложение JBL Control")
            return false
        } catch (e: Exception) {
            try {
                socket?.close()
                val m = BluetoothDevice::class.java.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                socket = m.invoke(device, RFCOMM_CHANNEL) as BluetoothSocket
                socket.connect()
            } catch (e2: Exception) {
                showToast(context, "Ошибка связи с JBL")
                return false
            }
        }

        return try {
            val outStream = socket!!.outputStream
            outStream.write(hex.hexToByteArray())
            outStream.flush()
            Thread.sleep(150)
            socket.close()
            showToast(context, "JBL: $modeName")
            true
        } catch (e: Exception) {
            showToast(context, "Ошибка отправки команды")
            false
        }
    }

    private fun String.hexToByteArray(): ByteArray {
        return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    private fun showToast(context: Context, text: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }
}
