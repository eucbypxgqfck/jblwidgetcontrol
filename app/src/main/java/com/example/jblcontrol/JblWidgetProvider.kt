package com.example.jblcontrol

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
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
            val views = RemoteViews(context.packageName, R.layout.widget_jbl)

            views.setOnClickPendingIntent(R.id.btn_anc, getPendingIntent(context, 1, CMD_ANC, "ANC"))
            views.setOnClickPendingIntent(R.id.btn_ambient, getPendingIntent(context, 2, CMD_AMBIENT, "Ambient Aware"))
            views.setOnClickPendingIntent(R.id.btn_talkthru, getPendingIntent(context, 3, CMD_TALKTHRU, "TalkThru"))
            views.setOnClickPendingIntent(R.id.btn_off, getPendingIntent(context, 4, CMD_OFF, "Off"))

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    private fun getPendingIntent(context: Context, reqCode: Int, hex: String, name: String): PendingIntent {
        val intent = Intent(context, JblWidgetProvider::class.java).apply {
            action = ACTION_SEND_CMD
            putExtra(EXTRA_HEX, hex)
            putExtra(EXTRA_NAME, name)
        }
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_SEND_CMD) {
            val hex = intent.getStringExtra(EXTRA_HEX) ?: return
            val modeName = intent.getStringExtra(EXTRA_NAME) ?: ""

            val pendingResult = goAsync()
            thread {
                sendHexCommand(context, hex, modeName)
                pendingResult.finish()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendHexCommand(context: Context, hex: String, modeName: String) {
        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bluetoothManager.adapter

        if (adapter == null || !adapter.isEnabled) {
            showToast(context, "Включите Bluetooth")
            return
        }

        val device = adapter.getRemoteDevice(MAC_ADDRESS)
        var socket: BluetoothSocket? = null

        try {
            socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID)
            socket.connect()
        } catch (se: SecurityException) {
            showToast(context, "Нет прав Bluetooth! Откройте приложение JBL Control")
            return
        } catch (e: Exception) {
            try {
                socket?.close()
                val m = BluetoothDevice::class.java.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                socket = m.invoke(device, RFCOMM_CHANNEL) as BluetoothSocket
                socket.connect()
            } catch (e2: Exception) {
                showToast(context, "Ошибка связи с JBL (попробуйте закрыть приложение JBL)")
                return
            }
        }

        try {
            val outStream = socket!!.outputStream
            outStream.write(hex.hexToByteArray())
            outStream.flush()
            Thread.sleep(150)
            socket.close()
            showToast(context, "JBL: $modeName")
        } catch (e: Exception) {
            showToast(context, "Ошибка отправки команды")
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
