package com.lyrica.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.LinearLayout
import android.view.Gravity
import android.graphics.Color
import android.view.ViewGroup
import android.widget.Toast

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
            setBackgroundColor(Color.rgb(25, 20, 22))
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val title = TextView(this).apply {
            text = "LYRICA"
            textSize = 34f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Музыка на экране блокировки"
            textSize = 16f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 36)
        }
        val status = TextView(this).apply {
            text = "Шаг 1. Разреши доступ к уведомлениям, чтобы LYRICA могла находить активные музыкальные сессии."
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 24)
        }
        val permissionButton = Button(this).apply {
            text = "Открыть настройки доступа"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }
        val widgetButton = Button(this).apply {
            text = "Как добавить виджет"
            setOnClickListener {
                Toast.makeText(
                    this@MainActivity,
                    "Зажми пустое место на главном экране → Виджеты → LYRICA. Затем добавь виджет через Good Lock / LockStar, если устройство поддерживает эту функцию.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        root.addView(title, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(subtitle)
        root.addView(status)
        root.addView(permissionButton)
        root.addView(widgetButton)
        setContentView(root)
    }
}
