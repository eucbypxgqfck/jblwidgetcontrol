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

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            statusTextView.text = if (isGranted) {
                "Готово! Разрешение получено.\nТеперь закройте это окно и добавьте виджет JBL Control на рабочий стол."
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
            text = "Запрос разрешения Bluetooth..."
        }
        setContentView(statusTextView)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            requestPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            statusTextView.text = "Готово! Добавьте виджет JBL Control на рабочий стол."
        }
    }
}
