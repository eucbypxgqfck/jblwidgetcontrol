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
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

object JblBluetoothManager {

    const val MODE_ANC = 1
    const val MODE_AMBIENT = 2
    const val MODE_TALKTHRU = 3
    const val MODE_OFF = 4

    data class HeadphoneProfile(
        val name: String,
        val macAddress: String,
        val serviceUuid: UUID,
        val rfcommChannel: Int,
        val checkSingleBudResponse: Boolean,
        val commands: Map<Int, String>
    )

    private val PROFILES = listOf(
        HeadphoneProfile(
            name = "JBL Tune 770NC",
            macAddress = "A8:E6:E8:32:57:F3",
            serviceUuid = UUID.fromString("00000000-0000-0000-0000-99aabbccddeeff"),
            rfcommChannel = 21,
            checkSingleBudResponse = false,
            commands = mapOf(
                MODE_ANC to "055a0600060e000a0100",
                MODE_AMBIENT to "055a0600060e000a0a04",
                MODE_TALKTHRU to "055a0600060e000a0904",
                MODE_OFF to "055a0400060e000b"
            )
        ),
        HeadphoneProfile(
            name = "JBL Wave Beam 2",
            macAddress = "C4:A9:B8:D7:D9:BA",
            serviceUuid = UUID.fromString("00000000-0000-0000-0099-aabbccddeeff"),
            rfcommChannel = 3,
            checkSingleBudResponse = true,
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
    @SuppressLint("MissingPermission")
    fun sendModeCommand(context: Context, modeId: Int): Boolean {
        val appContext = context.applicationContext

        if (!hasBluetoothPermission(appContext)) {
            showToast(appContext, "Нет прав Bluetooth! Откройте приложение JBL Control")
            return false
        }

        val bluetoothManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bluetoothManager?.adapter

        if (adapter == null || !adapter.isEnabled) {
            showToast(appContext, "Включите Bluetooth")
            return false
        }

        val profile = detectConnectedProfile(appContext)
        if (profile == null) {
            showToast(appContext, "Наушники JBL не подключены")
            return false
        }

        val hex = profile.commands[modeId] ?: return false
        val modeName = getModeName(modeId)
        val device = adapter.getRemoteDevice(profile.macAddress)
        var socket: BluetoothSocket? = null

        try {
            socket = device.createRfcommSocketToServiceRecord(profile.serviceUuid)
            socket.connect()
        } catch (se: SecurityException) {
            showToast(appContext, "Нет прав Bluetooth! Откройте приложение JBL Control")
            return false
        } catch (_: Exception) {
            try {
                socket?.close()
                val m = BluetoothDevice::class.java.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                socket = m.invoke(device, profile.rfcommChannel) as BluetoothSocket
                socket.connect()
            } catch (_: Exception) {
                showToast(appContext, "Ошибка связи с ${profile.name}")
                return false
            }
        }

        return try {
            val outStream = socket!!.outputStream
            val inStream = socket.inputStream

            outStream.write(hex.hexToByteArray())
            outStream.flush()

            if (profile.checkSingleBudResponse && modeId == MODE_ANC) {
                val confirmed = isAncConfirmedWithTimeout(inStream)
                runCatching { socket.close() }
                if (!confirmed) {
                    showToast(appContext, "Для ANC достаньте оба наушника")
                    return false
                }
            } else {
                Thread.sleep(150)
                runCatching { socket.close() }
            }

            showToast(appContext, "${profile.name}: $modeName")
            true
        } catch (_: Exception) {
            runCatching { socket?.close() }
            showToast(appContext, "Ошибка отправки команды")
            false
        }
    }

    private fun isAncConfirmedWithTimeout(inStream: InputStream): Boolean {
        val confirmed = AtomicBoolean(false)
        val latch = CountDownLatch(1)

        thread(isDaemon = true) {
            try {
                val deadline = System.currentTimeMillis() + 450L
                val buffer = ByteArray(128)
                while (System.currentTimeMillis() < deadline) {
                    if (inStream.available() > 0) {
                        val read = inStream.read(buffer)
                        if (read >= 12) {
                            for (i in 0..(read - 12)) {
                                if (buffer[i] == 0x05.toByte() &&
                                    buffer[i + 1] == 0x5B.toByte() &&
                                    buffer[i + 4] == 0x06.toByte() &&
                                    buffer[i + 5] == 0x0E.toByte() &&
                                    buffer[i + 7] == 0x0A.toByte() &&
                                    buffer[i + 8] == 0x01.toByte() &&
                                    buffer[i + 9] == 0x01.toByte() &&
                                    buffer[i + 10] == 0x01.toByte()
                                ) {
                                    val statusByte = buffer[i + 11].toInt() and 0xFF
                                    confirmed.set(statusByte == 0x00)
                                    latch.countDown()
                                    return@thread
                                }
                            }
                        }
                    }
                    Thread.sleep(25)
                }
            } catch (_: Exception) {
            } finally {
                latch.countDown()
            }
        }

        try {
            latch.await(500, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
        }
        return confirmed.get()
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
