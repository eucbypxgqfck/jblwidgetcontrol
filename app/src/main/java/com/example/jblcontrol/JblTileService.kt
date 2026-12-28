package com.example.jblcontrol

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.Gravity
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class JblTileService : TileService() {

    companion object {
        private var lastActiveModeId: Int = 0
    }

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.label = "JBL Sound"
        tile.state = Tile.STATE_ACTIVE
        tile.updateTile()

        thread {
            val connected = runCatching { JblBluetoothManager.detectConnectedProfile(applicationContext) }.getOrNull()
            val qTile = qsTile ?: return@thread
            if (connected != null) {
                qTile.label = connected.name
                qTile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && lastActiveModeId != 0) {
                    qTile.subtitle = JblBluetoothManager.getModeName(lastActiveModeId)
                }
            } else {
                qTile.label = "JBL Sound"
                qTile.state = Tile.STATE_INACTIVE
            }
            qTile.updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { showControlDialog() }
        } else {
            showControlDialog()
        }
    }

    private fun showControlDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(true)

        val dp = resources.displayMetrics.density
        fun Int.dp(): Int = (this * dp).toInt()

        val isSending = AtomicBoolean(false)
        var currentDeviceTitle = "JBL Sound"

        val orangeColor = Color.parseColor("#F15A24")
        val inactiveTextColor = Color.parseColor("#E0E0E0")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_widget)
            setPadding(16.dp(), 14.dp(), 16.dp(), 16.dp())
        }

        val titleView = TextView(this).apply {
            text = "Поиск наушников JBL..."
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 12.dp())
        }
        root.addView(titleView)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val items = listOf(
            Triple(JblBluetoothManager.MODE_ANC, "ANC", R.drawable.ic_anc),
            Triple(JblBluetoothManager.MODE_AMBIENT, "Ambient", R.drawable.ic_ambient),
            Triple(JblBluetoothManager.MODE_TALKTHRU, "Talk", R.drawable.ic_talk),
            Triple(JblBluetoothManager.MODE_OFF, "Off", R.drawable.ic_off)
        )

        val buttonHolders = mutableListOf<Triple<Int, LinearLayout, TextView>>()

        fun highlightActiveMode(activeId: Int) {
            for ((id, container, labelView) in buttonHolders) {
                if (id == activeId) {
                    container.setBackgroundResource(R.drawable.bg_btn_flash)
                    labelView.setTextColor(orangeColor)
                } else {
                    container.setBackgroundResource(R.drawable.bg_btn_inactive)
                    labelView.setTextColor(inactiveTextColor)
                }
            }
        }

        for ((modeId, label, iconRes) in items) {
            val btn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_btn_inactive)
                setPadding(6.dp(), 12.dp(), 6.dp(), 12.dp())
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(4.dp(), 0, 4.dp(), 0)
                }
            }

            val icon = ImageView(this).apply {
                setImageResource(iconRes)
                layoutParams = LinearLayout.LayoutParams(24.dp(), 24.dp())
            }

            val text = TextView(this).apply {
                this.text = label
                textSize = 12f
                setTextColor(inactiveTextColor)
                gravity = Gravity.CENTER
                setPadding(0, 6.dp(), 0, 0)
            }

            btn.addView(icon)
            btn.addView(text)
            buttonHolders.add(Triple(modeId, btn, text))

            btn.setOnClickListener {
                if (!isSending.compareAndSet(false, true)) return@setOnClickListener

                // Мгновенно подсвечиваем нажатую кнопку
                highlightActiveMode(modeId)

                thread {
                    val result = JblBluetoothManager.sendModeCommandDetailed(applicationContext, modeId)

                    titleView.post {
                        if (result.success) {
                            lastActiveModeId = modeId
                            highlightActiveMode(modeId)
                            qsTile?.let { t ->
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    t.subtitle = JblBluetoothManager.getModeName(modeId)
                                }
                                t.updateTile()
                            }
                        } else {
                            // Откатываем подсветку на прошлый активный режим и показываем причину в шапке
                            highlightActiveMode(lastActiveModeId)
                            titleView.text = result.message
                            titleView.setTextColor(orangeColor)
                            titleView.postDelayed({
                                if (dialog.isShowing) {
                                    titleView.text = currentDeviceTitle
                                    titleView.setTextColor(Color.WHITE)
                                }
                            }, 2400)
                        }
                        isSending.set(false)
                    }
                }
            }

            row.addView(btn)
        }

        // Подсвечиваем последний известный активный режим при открытии окна
        highlightActiveMode(lastActiveModeId)

        root.addView(row)
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels * 0.90).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        showDialog(dialog)

        thread {
            val profile = runCatching { JblBluetoothManager.detectConnectedProfile(applicationContext) }.getOrNull()
            titleView.post {
                currentDeviceTitle = profile?.name ?: "JBL не подключены"
                titleView.text = currentDeviceTitle
                titleView.setTextColor(Color.WHITE)
            }
        }
    }
}
