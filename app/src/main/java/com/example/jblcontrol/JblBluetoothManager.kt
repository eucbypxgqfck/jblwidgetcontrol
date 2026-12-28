package com.example.jblcontrol

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

object JblBluetoothManager {

    const val MODE_ANC = 1
    const val MODE_AMBIENT = 2
    const val MODE_TALKTHRU = 3
    const val MODE_OFF = 4

    data class CommandResult(
        val success: Boolean,
        val message: String,
        val singleBudBlocked: Boolean = false
    )

    data class HeadphoneProfile(
        val name: String,
        val macAddress: String,
        val serviceUuid: UUID,
        val rfcommChannel: Int,
        val checkSingleBudBeforeAnc: Boolean,
        val commands: Map<Int, String>
    )

    private val PROFILES = listOf(
        // JBL Tune 770NC
        HeadphoneProfile(
            name = "JBL Tune 770NC",
            macAddress = "A8:E6:E8:32:57:F3",
            serviceUuid = UUID.fromString("00000000-0000-0000-0000-99aabbccddeeff"),
            rfcommChannel = 21,
            checkSingleBudBeforeAnc = false,
            commands = mapOf(
                MODE_ANC to "055a0600060e000a0100",
                MODE_AMBIENT to "055a0600060e000a0a04",
                MODE_TALKTHRU to "055a0600060e000a0904",
                MODE_OFF to "055a0400060e000b"
            )
        ),
        // JBL Wave Beam 2
        HeadphoneProfile(
            name = "JBL Wave Beam 2",
            macAddress = "C4:A9:B8:D7:D9:BA",
            serviceUuid = UUID.fromString("00000000-0000-0000-0099-aabbccddeeff"),
            rfcommChannel = 3,
            checkSingleBudBeforeAnc = true,
            commands = mapOf(
                MODE_ANC to "055a0700060e000a010101",
                MODE_AMBIENT to "055a0700060e000a0a0401",
                MODE_TALKTHRU to "055a0700060e000a090401",
                MODE_OFF to "055a0500060e000b01"
            )
        )
    )

    fun getModeName(modeId: Int): String = when (modeId) {
        MODE_ANC -> "ANC"
        MODE_AMBIENT -> "Ambient Aware"
        MODE_TALKTHRU -> "TalkThru"
        MODE_OFF -> "Off"
        else -> ""
    }

    fun hasBluetoothPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun detectConnectedProfile(context: Context): HeadphoneProfile? {
        val appContext = context.applicationContext
        if (!hasBluetoothPermission(appContext)) return null

        val bluetoothManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bluetoothManager?.adapter ?: return null
        if (!adapter.isEnabled) return null

        val connectedMacs = mutableSetOf<String>()
        val latch = CountDownLatch(2)

        Handler(Looper.getMainLooper()).post {
            try {
                val listener = object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                        try {
                            proxy.connectedDevices?.forEach { device ->
                                connectedMacs.add(device.address.uppercase())
                            }
                        } catch (_: Exception) {
                        } finally {
                            runCatching { adapter.closeProfileProxy(profile, proxy) }
                            latch.countDown()
                        }
                    }

                    override fun onServiceDisconnected(profile: Int) {
                        latch.countDown()
                    }
                }

                if (!adapter.getProfileProxy(appContext, listener, BluetoothProfile.A2DP)) {
                    latch.countDown()
                }
                if (!adapter.getProfileProxy(appContext, listener, BluetoothProfile.HEADSET)) {
                    latch.countDown()
                }
            } catch (_: Exception) {
                while (latch.count > 0) latch.countDown()
            }
        }

        try {
            latch.await(700, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
        }

        val profileMatch = PROFILES.firstOrNull { connectedMacs.contains(it.macAddress.uppercase()) }
        if (profileMatch != null) return profileMatch

        return try {
            val isConnectedMethod = BluetoothDevice::class.java.getMethod("isConnected")
            adapter.bondedDevices?.firstOrNull { device ->
                val profile = PROFILES.firstOrNull { it.macAddress.equals(device.address, ignoreCase = true) }
                profile != null && (isConnectedMethod.invoke(device) as? Boolean) == true
            }?.let { connectedDevice ->
                PROFILES.firstOrNull { it.macAddress.equals(connectedDevice.address, ignoreCase = true) }
            }
        } catch (_: Exception) {
            null
        }
    }
    fun sendModeCommand(context: Context, modeId: Int): Boolean {
        return sendModeCommandDetailed(context, modeId).success
    }

    @SuppressLint("MissingPermission")
    fun sendModeCommandDetailed(context: Context, modeId: Int): CommandResult {
        val appContext = context.applicationContext

        if (!hasBluetoothPermission(appContext)) {
            val msg = "Нет прав Bluetooth! Откройте приложение JBL Control"
            showToast(appContext, msg)
            return CommandResult(false, msg)
        }

        val bluetoothManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bluetoothManager?.adapter

        if (adapter == null || !adapter.isEnabled) {
            val msg = "Включите Bluetooth"
            showToast(appContext, msg)
            return CommandResult(false, msg)
        }

        val profile = detectConnectedProfile(appContext)
        if (profile == null) {
            val msg = "Наушники JBL не подключены"
            showToast(appContext, msg)
            return CommandResult(false, msg)
        }

        val hex = profile.commands[modeId] ?: return CommandResult(false, "Неизвестный режим")
        val modeName = getModeName(modeId)
        val device = adapter.getRemoteDevice(profile.macAddress)
        var socket: BluetoothSocket? = null

        try {
            socket = device.createRfcommSocketToServiceRecord(profile.serviceUuid)
            socket.connect()
        } catch (se: SecurityException) {
            val msg = "Нет прав Bluetooth! Откройте приложение JBL Control"
            showToast(appContext, msg)
            return CommandResult(false, msg)
        } catch (_: Exception) {
            try {
                socket?.close()
                val m = BluetoothDevice::class.java.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                socket = m.invoke(device, profile.rfcommChannel) as BluetoothSocket
                socket.connect()
            } catch (_: Exception) {
                val msg = "Ошибка связи с ${profile.name}"
                showToast(appContext, msg)
                return CommandResult(false, msg)
            }
        }

        return try {
            val outStream = socket!!.outputStream
            val inStream = socket.inputStream

            // Для Wave Beam 2 перед ANC проверяем, что оба наушника вне кейса (маска 0x03)
            if (profile.checkSingleBudBeforeAnc && modeId == MODE_ANC) {
                val bothOut = areBothBudsActive(outStream, inStream)
                if (!bothOut) {
                    runCatching { socket.close() }
                    val msg = "Для ANC достаньте оба наушника"
                    showToast(appContext, msg)
                    return CommandResult(false, msg, singleBudBlocked = true)
                }
            }

            outStream.write(hex.hexToByteArray())
            outStream.flush()
            Thread.sleep(150)
            runCatching { socket.close() }

            val okMsg = "${profile.name}: $modeName"
            showToast(appContext, okMsg)
            CommandResult(true, okMsg)
        } catch (_: Exception) {
            runCatching { socket?.close() }
            val errMsg = "Ошибка отправки команды"
            showToast(appContext, errMsg)
            CommandResult(false, errMsg)
        }
    }

    // Отправляем запрос 05 5A 02 00 80 2C и ждём ответ 05 5B 03 00 80 2C <MASK>
    // MASK == 0x03 означает, что активны оба наушника (L + R)
    private fun areBothBudsActive(outStream: OutputStream, inStream: InputStream): Boolean {
        val budMask = AtomicInteger(-1)
        val latch = CountDownLatch(1)

        try {
            outStream.write("055a0200802c".hexToByteArray())
            outStream.flush()
        } catch (_: Exception) {
            return true
        }

        thread(isDaemon = true) {
            try {
                val deadline = System.currentTimeMillis() + 350L
                val buffer = ByteArray(128)
                while (System.currentTimeMillis() < deadline) {
                    if (inStream.available() > 0) {
                        val read = inStream.read(buffer)
                        if (read >= 7) {
                            for (i in 0..(read - 7)) {
                                if (buffer[i] == 0x05.toByte() &&
                                    buffer[i + 1] == 0x5B.toByte() &&
                                    buffer[i + 4] == 0x80.toByte() &&
                                    buffer[i + 5] == 0x2C.toByte()
                                ) {
                                    budMask.set(buffer[i + 6].toInt() and 0xFF)
                                    latch.countDown()
                                    return@thread
                                }
                            }
                        }
                    }
                    Thread.sleep(20)
                }
            } catch (_: Exception) {
            } finally {
                latch.countDown()
            }
        }

        try {
            latch.await(400, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
        }

        val mask = budMask.get()
        // Если ответ пришёл и маска не равна 0x03 (оба вкладыша) — значит, один в кейсе
        return mask == -1 || mask == 0x03
    }

    private fun String.hexToByteArray(): ByteArray {
        return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    fun showToast(context: Context, text: String) {
        val appContext = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(appContext, text, Toast.LENGTH_SHORT).show()
        }
    }
}
