package com.lyrica.app

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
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

        val modeLabel = TextView(this).apply {
            text = "Шаг 2. Что показывать"
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(0, 36, 0, 12)
        }
        val modes = listOf(
            LyricsView.MODE_TEXT to "Только текст",
            LyricsView.MODE_TEXT_COVER to "Текст и обложка",
            LyricsView.MODE_COVER to "Только обложка"
        )
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val current = TrackStore.mode(this)
        modes.forEach { (value, label) ->
            group.addView(RadioButton(this).apply {
                id = 1000 + value
                text = label
                textSize = 16f
                setTextColor(Color.WHITE)
                buttonTintList = ColorStateList.valueOf(Color.WHITE)
                isChecked = value == current
            })
        }
        group.setOnCheckedChangeListener { _, checkedId ->
            TrackStore.setMode(this, checkedId - 1000)
        }

        val openButton = Button(this).apply {
            text = "Открыть экран текста"
            setOnClickListener {
                startActivity(Intent(this@MainActivity, LockScreenActivity::class.java))
            }
        }
        val hint = TextView(this).apply {
            text = "Шаг 3. Открой экран текста и заблокируй телефон кнопкой питания — он останется поверх экрана блокировки. Выход: кнопка «Назад»."
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(0, 16, 0, 24)
        }
        val widgetButton = Button(this).apply {
            text = "Виджет на главный экран"
            setOnClickListener {
                Toast.makeText(
                    this@MainActivity,
                    "Зажми пустое место на главном экране → Виджеты → LYRICA. На экран блокировки Samsung обычные виджеты не пускает.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        root.addView(title, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(subtitle)
        root.addView(status)
        root.addView(permissionButton)
        root.addView(modeLabel)
        root.addView(group)
        root.addView(hint)
        root.addView(openButton)
        root.addView(widgetButton)
        setContentView(root)
    }
}
