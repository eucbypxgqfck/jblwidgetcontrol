package com.example.jblcontrol

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var statusTextView: TextView

    private val requestPermissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            val btGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                results[Manifest.permission.BLUETOOTH_CONNECT] == true
            } else {
                true
            }

            statusTextView.text = if (btGranted) {
                "Готово! Разрешения получены.\nТеперь закройте это окно — виджет и плитка JBL Sound в шторке полностью готовы к работе."
            } else {
                "Ошибка: без разрешения на Bluetooth виджет работать не сможет. Перезапустите приложение и нажмите Разрешить."
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        statusTextView = TextView(this).apply {
            id = View.generateViewId()
            textSize = 18f
            setPadding(48, 48, 48, 48)
            text = "Запрос разрешений..."
        }
        setContentView(statusTextView)

        val permissionsToRequest = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissionsToRequest.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (permissionsToRequest.isNotEmpty()) {
            requestPermissionsLauncher.launch(permissionsToRequest.toTypedArray())
        } else {
            statusTextView.text = "Готово! Добавьте виджет или плитку JBL Sound в шторку."
        }
    }
}
