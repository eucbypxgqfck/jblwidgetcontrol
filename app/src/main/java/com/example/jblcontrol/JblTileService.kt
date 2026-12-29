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
        // Впиши сюда любой постоянный текст для плитки в шторке:
        const val TILE_LABEL = "JBL Control"
        const val TILE_SUBTITLE = "Режимы звука"
    }

    private fun applyStaticTileText(tile: Tile, isActive: Boolean) {
        tile.label = TILE_LABEL
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = TILE_SUBTITLE
        }
        tile.state = if (isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        applyStaticTileText(tile, isActive = true)

        thread {
            val connected = runCatching { JblBluetoothManager.detectConnectedProfile(applicationContext) }.getOrNull()
            val qTile = qsTile ?: return@thread
            applyStaticTileText(qTile, isActive = connected != null)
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

        val dp = resources.displayMetrics.density
        fun Int.dp(): Int = (this * dp).toInt()

        val isSending = AtomicBoolean(false)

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
                setTextColor(Color.parseColor("#E0E0E0"))
                gravity = Gravity.CENTER
                setPadding(0, 6.dp(), 0, 0)
            }

            btn.addView(icon)
            btn.addView(text)

            btn.setOnClickListener {
                if (!isSending.compareAndSet(false, true)) return@setOnClickListener

                btn.setBackgroundResource(R.drawable.bg_btn_flash)
                text.setTextColor(Color.parseColor("#F15A24"))

                thread {
                    JblBluetoothManager.sendModeCommand(applicationContext, modeId)
                    qsTile?.let { t ->
                        applyStaticTileText(t, isActive = true)
                    }
                    titleView.post {
                        runCatching {
                            if (dialog.isShowing) dialog.dismiss()
                        }
                    }
                }
            }

            row.addView(btn)
        }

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
                titleView.text = profile?.name ?: "JBL не подключены"
            }
        }
    }
}
