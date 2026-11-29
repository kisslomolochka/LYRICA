package com.lyrica.app

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max

/** Достаёт 4 «цвета настроения» из обложки для градиента. */
object CoverPalette {
    private val fallback = listOf(
        Color.rgb(150, 70, 120), Color.rgb(60, 80, 150),
        Color.rgb(100, 60, 160), Color.rgb(40, 120, 140)
    )

    fun from(bmp: Bitmap?): List<Int> {
        if (bmp == null || bmp.width < 2 || bmp.height < 2) return fallback
        val small = Bitmap.createScaledBitmap(bmp, 32, 32, true)
        val weight = FloatArray(12)
        val sr = FloatArray(12)
        val sg = FloatArray(12)
        val sb = FloatArray(12)
        var ar = 0f
        var ag = 0f
        var ab = 0f
        val hsv = FloatArray(3)
        for (y in 0 until small.height) for (x in 0 until small.width) {
            val c = small.getPixel(x, y)
            val r = Color.red(c).toFloat()
            val g = Color.green(c).toFloat()
            val b = Color.blue(c).toFloat()
            ar += r; ag += g; ab += b
            Color.colorToHSV(c, hsv)
            if (hsv[2] < 0.15f || hsv[1] < 0.12f) continue
            val w = hsv[1] * hsv[1] * (0.3f + hsv[2])
            val idx = (hsv[0] / 30f).toInt().coerceIn(0, 11)
            weight[idx] += w; sr[idx] += r * w; sg[idx] += g * w; sb[idx] += b * w
        }
        if (small !== bmp) small.recycle()

        val order = (0 until 12).filter { weight[it] > 0.01f }.sortedByDescending { weight[it] }
        val colors = ArrayList<Int>()
        for (idx in order.take(4)) {
            colors += tune(Color.rgb((sr[idx] / weight[idx]).toInt(), (sg[idx] / weight[idx]).toInt(), (sb[idx] / weight[idx]).toInt()))
        }
        if (colors.isEmpty()) {
            val n = 32f * 32f
            colors += tune(Color.rgb((ar / n).toInt(), (ag / n).toInt(), (ab / n).toInt()))
        }
        var k = 0
        while (colors.size < 4) {
            val src = colors[k % colors.size]
            Color.colorToHSV(src, hsv)
            hsv[0] = (hsv[0] + 25f * (k + 1)) % 360f
            hsv[2] = (hsv[2] * (if (k % 2 == 0) 0.8f else 1.1f)).coerceIn(0.4f, 0.9f)
            colors += Color.HSVToColor(hsv)
            k++
        }
        return colors
    }

    private fun tune(color: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[1] = max(hsv[1], 0.5f)
        hsv[2] = hsv[2].coerceIn(0.50f, 0.85f)
        return Color.HSVToColor(hsv)
    }
}
