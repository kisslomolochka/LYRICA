package com.lyrica.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Рисует весь виджет одной картинкой: плавающий градиент, обложка, три строки
 * и подсветка слов в текущей строке. Виджет сам анимироваться не умеет,
 * поэтому картинка перерисовывается несколько раз в секунду (см. слушатель).
 */
object WidgetRenderer {
    private const val K = 2.5f          // пикселей на dp при рисовании (больше = чётче, но тяжелее)
    private const val LEAD_MS = 120L    // подсветка чуть раньше звука

    private var cacheKey = ""
    private var lines: List<LyricLine> = emptyList()
    private var cover: Bitmap? = null
    private var colors: List<Int> = CoverPalette.from(null)
    private var synced = false
    private var title = ""
    private var artist = ""
    private var status = ""

    // скорость (рад/с), фаза, размах движения пятен
    private val blobParams = arrayOf(
        floatArrayOf(0.25f, 0.19f, 0.0f, 1.3f, 0.42f, 0.32f),
        floatArrayOf(0.21f, 0.28f, 2.1f, 0.4f, 0.44f, 0.36f),
        floatArrayOf(0.30f, 0.23f, 4.0f, 2.2f, 0.40f, 0.38f),
        floatArrayOf(0.18f, 0.26f, 5.3f, 3.6f, 0.46f, 0.30f)
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { isDither = true }

    fun render(context: Context, wDp: Int, hDp: Int, mode: Int): Bitmap {
        loadIfChanged(context)
        val w = (wDp * K).toInt().coerceIn(240, 1500)
        val h = (hDp * K).toInt().coerceIn(160, 1500)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        val clip = Path().apply {
            addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 22f * K, 22f * K, Path.Direction.CW)
        }
        c.clipPath(clip)

        val now = SystemClock.uptimeMillis()
        val pos = TrackStore.livePosition() + LEAD_MS
        drawBackground(c, w, h, now)

        val pad = 14f * K
        var areaTop = pad
        when (mode) {
            LyricsView.MODE_TEXT_COVER -> {
                val size = 46f * K
                val rect = RectF(pad, pad, pad + size, pad + size)
                drawCover(c, rect, 10f * K)
                val x = pad + size + 12f * K
                val avail = w - pad - x
                drawText(c, title, x, pad + size * 0.42f, 15f * K, true, 255, Paint.Align.LEFT, avail)
                drawText(c, artist, x, pad + size * 0.82f, 12f * K, false, 180, Paint.Align.LEFT, avail)
                areaTop = pad + size + 8f * K
            }
            LyricsView.MODE_COVER -> {
                val size = max(20f * K, min(h - 2 * pad - 40f * K, w - 2 * pad))
                val left = (w - size) / 2f
                val rect = RectF(left, pad, left + size, pad + size)
                drawCover(c, rect, 14f * K)
                val avail = w - 2 * pad
                drawText(c, title, w / 2f, pad + size + 18f * K, 15f * K, true, 255, Paint.Align.CENTER, avail)
                drawText(c, artist, w / 2f, pad + size + 36f * K, 12f * K, false, 180, Paint.Align.CENTER, avail)
                return bmp
            }
        }
        drawLines(c, w, areaTop, h - pad, pad, pos)
        return bmp
    }

    // ---------- данные ----------
    private fun loadIfChanged(context: Context) {
        val key = TrackStore.dataKey(context)
        if (key == cacheKey) return
        cacheKey = key
        lines = TrackStore.lines(context)
        synced = lines.isNotEmpty() && lines.first().timeMs >= 0L
        cover = TrackStore.artwork(context)
        colors = CoverPalette.from(cover)
        title = TrackStore.title(context)
        artist = TrackStore.artist(context)
        status = TrackStore.status(context)
    }

    // ---------- фон ----------
    private fun drawBackground(c: Canvas, w: Int, h: Int, now: Long) {
        val hsv = FloatArray(3)
        Color.colorToHSV(colors[0], hsv)
        hsv[1] = (hsv[1] * 0.8f).coerceIn(0f, 1f)
        hsv[2] = 0.16f
        c.drawColor(Color.HSVToColor(hsv))

        val t = now / 1000f
        val r = max(w, h) * 0.8f
        colors.take(4).forEachIndexed { i, col ->
            val p = blobParams[i % blobParams.size]
            val cx = w * (0.5f + p[4] * sin(t * p[0] + p[2]))
            val cy = h * (0.5f + p[5] * sin(t * p[1] + p[3]))
            paint.shader = RadialGradient(cx, cy, r, col, col and 0x00FFFFFF, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r, paint)
        }
        paint.shader = null
        paint.color = Color.argb(55, 0, 0, 0)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    }

    private fun drawCover(c: Canvas, rect: RectF, radius: Float) {
        c.save()
        val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        c.clipPath(path)
        val bmp = cover
        if (bmp != null) {
            c.drawBitmap(bmp, null, rect, paint)
        } else {
            paint.color = Color.argb(40, 255, 255, 255)
            c.drawRect(rect, paint)
        }
        c.restore()
    }

    private fun drawText(
        c: Canvas, text: String, x: Float, baseline: Float, size: Float, bold: Boolean,
        alpha: Int, align: Paint.Align, maxWidth: Float
    ) {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            color = Color.argb(alpha, 255, 255, 255)
            textAlign = align
        }
        val shown = TextUtils.ellipsize(text, p, maxWidth, TextUtils.TruncateAt.END).toString()
        c.drawText(shown, x, baseline, p)
    }

    // ---------- три строки ----------
    private fun drawLines(c: Canvas, w: Int, areaTop: Float, areaBottom: Float, pad: Float, pos: Long) {
        val areaH = areaBottom - areaTop
        if (areaH <= 0f) return
        val cw = (w - 2 * pad).toInt().coerceAtLeast(1)

        val idx = when {
            lines.isEmpty() -> -1
            synced -> activeIndex(pos)
            else -> 0
        }
        val curText = if (idx < 0) status else lines[idx].text
        var prevText = if (idx > 0) lines[idx - 1].text else ""
        var nextText = if (idx >= 0 && idx + 1 < lines.size) lines[idx + 1].text else ""

        // подбираем размер текущей строки: хотим уместить в две строки
        var lc: StaticLayout? = null
        for (size in floatArrayOf(20f, 18f, 16f, 14f)) {
            val l = makeLayout(curText, size * K, true, cw, Int.MAX_VALUE)
            lc = l
            if (l.lineCount <= 2 && l.height <= areaH) break
        }
        if (lc!!.lineCount > 2) lc = makeLayout(curText, 14f * K, true, cw, 2)
        val cur: StaticLayout = lc!!

        var lp = if (prevText.isNotBlank()) makeLayout(prevText, 13f * K, false, cw, 1) else null
        var ln = if (nextText.isNotBlank()) makeLayout(nextText, 13f * K, false, cw, 1) else null
        val gap = 8f * K
        var total = cur.height.toFloat()
        if (lp != null) total += lp.height + gap
        if (ln != null) total += ln.height + gap
        if (total > areaH) { // места мало — оставляем только текущую строку
            lp = null; ln = null
            total = cur.height.toFloat()
        }

        var y = areaTop + (areaH - total) / 2f
        if (lp != null) {
            drawPlain(c, lp, pad, y, 110)
            y += lp.height + gap
        }
        if (synced && idx >= 0) drawActive(c, cur, pad, y, idx, pos) else drawPlain(c, cur, pad, y, 255)
        y += cur.height + gap
        if (ln != null) drawPlain(c, ln, pad, y, 110)
    }

    private fun makeLayout(text: String, size: Float, bold: Boolean, width: Int, maxLines: Int): StaticLayout {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            color = Color.WHITE
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, p, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setLineSpacing(0f, 1.05f)
            .build()
    }

    private fun drawPlain(c: Canvas, layout: StaticLayout, x: Float, y: Float, alpha: Int) {
        layout.paint.color = Color.argb(alpha, 255, 255, 255)
        c.save()
        c.translate(x, y)
        layout.draw(c)
        c.restore()
    }

    /** Непропетая часть тусклая, пропетая заливается белым слово за словом. */
    private fun drawActive(c: Canvas, layout: StaticLayout, x: Float, y: Float, idx: Int, pos: Long) {
        c.save()
        c.translate(x, y)
        layout.paint.color = Color.argb(115, 255, 255, 255)
        layout.draw(c)

        val ch = sungChars(idx, pos)
        if (ch > 0f) {
            layout.paint.color = Color.WHITE
            val len = lines[idx].text.length
            for (l in 0 until layout.lineCount) {
                val ls = layout.getLineStart(l)
                val le = layout.getLineEnd(l)
                if (ch <= ls) break
                val right = if (ch >= le) {
                    layout.getLineRight(l) + 2f
                } else {
                    val k = ch.toInt().coerceIn(0, len)
                    val x0 = layout.getPrimaryHorizontal(k)
                    val x1 = if (k + 1 >= le) layout.getLineRight(l) else layout.getPrimaryHorizontal(k + 1)
                    x0 + (x1 - x0) * (ch - k)
                }
                c.save()
                c.clipRect(0f, layout.getLineTop(l).toFloat(), right, layout.getLineBottom(l).toFloat())
                layout.draw(c)
                c.restore()
            }
        }
        c.restore()
    }

    // ---------- время слов (оценка: LRCLIB даёт таймкоды только строкам) ----------
    private fun sungChars(i: Int, pos: Long): Float {
        val text = lines[i].text
        val b = wordBoundsOf(text)
        if (b.isEmpty()) return 0f
        val t0 = lines[i].timeMs
        val next = if (i + 1 < lines.size) lines[i + 1].timeMs else t0 + 5000L
        val gap = (next - t0).coerceAtLeast(500L)
        val dur = if (gap <= 7000L) gap * 0.92f else min(gap.toFloat(), text.length * 200f + 1000f)
        val p = ((pos - t0) / dur).coerceIn(0f, 1f)

        var total = 0f
        var k = 0
        while (k < b.size) { total += (b[k + 1] - b[k]); k += 2 }
        var left = p * total
        k = 0
        while (k < b.size) {
            val wl = (b[k + 1] - b[k]).toFloat()
            if (left <= wl) return b[k] + left
            left -= wl
            k += 2
        }
        return b[b.size - 1].toFloat()
    }

    private fun wordBoundsOf(text: String): IntArray {
        val out = ArrayList<Int>()
        var start = -1
        for (i in text.indices) {
            if (Character.isWhitespace(text[i])) {
                if (start >= 0) { out += start; out += i; start = -1 }
            } else if (start < 0) start = i
        }
        if (start >= 0) { out += start; out += text.length }
        return out.toIntArray()
    }

    private fun activeIndex(pos: Long): Int {
        var found = 0
        for (i in lines.indices) {
            if (lines[i].timeMs <= pos) found = i else break
        }
        return found
    }
}
