package com.lyrica.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.view.WindowInsets
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Весь экран рисуется вручную: плавающий градиент из цветов обложки
 * + плавная прокрутка строк текста (активная строка крупнее и ярче).
 * Никаких внешних зависимостей.
 */
class LyricsView(context: Context) : View(context) {

    companion object {
        const val MODE_TEXT = 0        // только текст
        const val MODE_TEXT_COVER = 1  // текст + обложка
        const val MODE_COVER = 2       // только обложка
    }

    var mode: Int = MODE_TEXT_COVER
        set(value) {
            if (field != value) {
                field = value
                relayout()
            }
        }

    /** Возвращает текущую позицию трека в мс. */
    var positionProvider: () -> Long = { 0L }

    var running: Boolean = true
        set(value) {
            field = value
            if (value) postInvalidateOnAnimation()
        }

    private var title = ""
    private var artist = ""
    private var cover: Bitmap? = null
    private var lines: List<LyricLine> = emptyList()
    private var synced = false

    private var topInset = 0
    private var bottomInset = 0

    // ---------- фон ----------
    private class Blob(
        val paint: Paint,
        val fx: Float, val fy: Float,
        val phx: Float, val phy: Float,
        val ax: Float, val ay: Float
    )

    private class BlobSet(val blobs: List<Blob>, val born: Long)

    private var current: BlobSet? = null
    private var previous: BlobSet? = null
    private var pendingColors: List<Int>? = null
    private val scrimPaint = Paint()

    // ---------- текст ----------
    private val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textSize = sp(30f)
    }
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textSize = sp(18f)
    }
    private val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 255, 255, 255)
        textSize = sp(14f)
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(40, 255, 255, 255) }

    private var layouts: List<StaticLayout> = emptyList()
    private var lineTops = FloatArray(0)
    private var totalHeight = 0f

    private val coverRect = RectF()
    private val coverPath = Path()
    private var titleShown = ""
    private var artistShown = ""
    private var titleX = 0f
    private var titleY = 0f
    private var artistY = 0f
    private var lyricsTop = 0f
    private var lyricsBottom = 0f
    private var pad = 0f

    private var scroll = Float.NaN
    private var lastFrame = 0L

    // ---------- данные ----------
    fun setTrack(title: String, artist: String, cover: Bitmap?, lines: List<LyricLine>) {
        this.title = title
        this.artist = artist
        this.cover = cover
        this.lines = lines
        this.synced = lines.isNotEmpty() && lines.first().timeMs >= 0L
        scroll = Float.NaN // мгновенно встать на нужную строку
        pushPalette(paletteFrom(cover))
        relayout()
    }

    // ---------- раскладка ----------
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        scrimPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(Color.argb(70, 0, 0, 0), Color.argb(30, 0, 0, 0), Color.argb(120, 0, 0, 0)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        pendingColors?.let { pushPalette(it) }
        relayout()
    }

    @Suppress("DEPRECATION")
    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        if (Build.VERSION.SDK_INT >= 30) {
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            topInset = i.top
            bottomInset = i.bottom
        } else {
            topInset = insets.systemWindowInsetTop
            bottomInset = insets.systemWindowInsetBottom
        }
        relayout()
        return insets
    }

    private fun relayout() {
        val w = width
        val h = height
        if (w == 0 || h == 0) return
        pad = dp(28f)
        val contentW = w - 2 * pad
        val top = topInset + dp(24f)

        when (mode) {
            MODE_TEXT -> {
                lyricsTop = topInset + dp(32f)
            }
            MODE_TEXT_COVER -> {
                val size = dp(64f)
                coverRect.set(pad, top, pad + size, top + size)
                titleX = pad + size + dp(16f)
                titleY = top + dp(26f)
                artistY = top + dp(50f)
                val avail = w - pad - titleX
                titleShown = TextUtils.ellipsize(title, titlePaint, avail, TextUtils.TruncateAt.END).toString()
                artistShown = TextUtils.ellipsize(artist, artistPaint, avail, TextUtils.TruncateAt.END).toString()
                lyricsTop = top + size + dp(28f)
            }
            MODE_COVER -> {
                val size = min(contentW, h * 0.5f)
                val left = (w - size) / 2f
                val cTop = max(topInset + dp(48f), (h - size) / 2f - dp(60f))
                coverRect.set(left, cTop, left + size, cTop + size)
                titleX = w / 2f
                titleY = cTop + size + dp(44f)
                artistY = cTop + size + dp(72f)
                titleShown = TextUtils.ellipsize(title, titlePaint, contentW, TextUtils.TruncateAt.END).toString()
                artistShown = TextUtils.ellipsize(artist, artistPaint, contentW, TextUtils.TruncateAt.END).toString()
                lyricsTop = h.toFloat()
            }
        }
        lyricsBottom = h - bottomInset - dp(24f)

        coverPath.reset()
        val radius = if (mode == MODE_COVER) dp(24f) else dp(12f)
        coverPath.addRoundRect(coverRect, radius, radius, Path.Direction.CW)

        // раскладка строк текста
        val gap = dp(18f)
        val list = ArrayList<StaticLayout>(lines.size)
        val tops = FloatArray(lines.size)
        var y = 0f
        for ((i, line) in lines.withIndex()) {
            val layout = StaticLayout.Builder
                .obtain(line.text, 0, line.text.length, lyricPaint, contentW.toInt().coerceAtLeast(1))
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, 1.05f)
                .build()
            tops[i] = y
            y += layout.height + gap
            list += layout
        }
        layouts = list
        lineTops = tops
        totalHeight = max(0f, y - gap)
        invalidate()
    }

    // ---------- рисование ----------
    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val nanos = System.nanoTime()
        val dt = if (lastFrame == 0L) 0.016f else ((nanos - lastFrame) / 1e9f).coerceIn(0.001f, 0.05f)
        lastFrame = nanos

        canvas.drawColor(Color.rgb(8, 8, 12))
        drawBlobs(canvas, now)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)

        if (mode != MODE_TEXT) drawHeader(canvas)
        if (mode != MODE_COVER) drawLyrics(canvas, dt)

        if (running && isAttachedToWindow) postInvalidateOnAnimation()
    }

    private fun drawBlobs(canvas: Canvas, now: Long) {
        val set = current ?: return
        val fade = ((now - set.born) / 900f).coerceIn(0f, 1f)
        if (fade >= 1f) previous = null
        previous?.let { drawSet(canvas, it, 1f - fade, now) }
        drawSet(canvas, set, fade, now)
    }

    private fun drawSet(canvas: Canvas, set: BlobSet, alpha: Float, now: Long) {
        val t = now / 1000f
        val w = width.toFloat()
        val h = height.toFloat()
        for (b in set.blobs) {
            val cx = w * (0.5f + b.ax * sin(t * b.fx + b.phx))
            val cy = h * (0.5f + b.ay * sin(t * b.fy + b.phy))
            b.paint.alpha = (255f * alpha * 0.9f).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(cx, cy)
            canvas.drawCircle(0f, 0f, max(w, h) * 0.75f, b.paint)
            canvas.restore()
        }
    }

    private fun drawHeader(canvas: Canvas) {
        canvas.save()
        canvas.clipPath(coverPath)
        val bmp = cover
        if (bmp != null) canvas.drawBitmap(bmp, null, coverRect, bitmapPaint)
        else canvas.drawRect(coverRect, placeholderPaint)
        canvas.restore()

        val align = if (mode == MODE_COVER) Paint.Align.CENTER else Paint.Align.LEFT
        titlePaint.textAlign = align
        artistPaint.textAlign = align
        canvas.drawText(titleShown, titleX, titleY, titlePaint)
        canvas.drawText(artistShown, titleX, artistY, artistPaint)
    }

    private fun drawLyrics(canvas: Canvas, dt: Float) {
        if (layouts.isEmpty()) return
        val regionH = lyricsBottom - lyricsTop
        if (regionH <= 0f) return
        val anchorY = lyricsTop + regionH * 0.42f

        val active = if (synced) activeIndex(positionProvider()) else -1
        val target = when {
            active >= 0 -> lineTops[active] + layouts[active].height / 2f
            totalHeight < regionH * 0.6f -> totalHeight / 2f
            else -> regionH * 0.42f
        }
        scroll = if (scroll.isNaN()) target else scroll + (target - scroll) * (1f - exp(-dt / 0.14f))

        val fadeH = dp(90f)
        val staticLook = !synced
        for (i in layouts.indices) {
            val layout = layouts[i]
            val lh = layout.height.toFloat()
            val screenY = anchorY + (lineTops[i] - scroll)
            if (screenY + lh < lyricsTop - dp(40f) || screenY > lyricsBottom + dp(40f)) continue
            val center = screenY + lh / 2f

            val e = if (staticLook) {
                if (totalHeight < regionH * 0.6f) 1f else 0.75f
            } else {
                val x = (1f - abs(center - anchorY) / (regionH * 0.30f)).coerceIn(0f, 1f)
                x * x * (3f - 2f * x) // smoothstep
            }
            val edge = min(
                ((center - lyricsTop) / fadeH).coerceIn(0f, 1f),
                ((lyricsBottom - center) / fadeH).coerceIn(0f, 1f)
            )
            val alpha = ((0.28f + 0.72f * e) * edge * 255f).toInt().coerceIn(0, 255)
            if (alpha == 0) continue
            val scale = 0.86f + 0.14f * e

            lyricPaint.color = Color.argb(alpha, 255, 255, 255)
            canvas.save()
            canvas.translate(pad, screenY)
            canvas.scale(scale, scale, layout.width / 2f, lh / 2f)
            layout.draw(canvas)
            canvas.restore()
        }
    }

    private fun activeIndex(pos: Long): Int {
        var found = 0
        for (i in lines.indices) {
            if (lines[i].timeMs <= pos) found = i else break
        }
        return found
    }

    // ---------- палитра обложки ----------
    private fun pushPalette(colors: List<Int>) {
        if (width == 0 || height == 0) {
            pendingColors = colors
            return
        }
        pendingColors = null
        val r = max(width, height) * 0.75f
        val params = arrayOf(
            floatArrayOf(0.23f, 0.17f, 0.0f, 1.3f, 0.40f, 0.30f),
            floatArrayOf(0.19f, 0.27f, 2.1f, 0.4f, 0.42f, 0.34f),
            floatArrayOf(0.29f, 0.21f, 4.0f, 2.2f, 0.38f, 0.36f),
            floatArrayOf(0.17f, 0.25f, 5.3f, 3.6f, 0.44f, 0.28f)
        )
        val blobs = colors.take(4).mapIndexed { i, c ->
            val p = params[i % params.size]
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(0f, 0f, r, c, c and 0x00FFFFFF, Shader.TileMode.CLAMP)
            }
            Blob(paint, p[0], p[1], p[2], p[3], p[4], p[5])
        }
        previous = current
        current = BlobSet(blobs, SystemClock.uptimeMillis())
    }

    private fun paletteFrom(bmp: Bitmap?): List<Int> {
        val fallback = listOf(
            Color.rgb(112, 63, 100), Color.rgb(43, 48, 78),
            Color.rgb(70, 45, 105), Color.rgb(25, 70, 90)
        )
        if (bmp == null || bmp.width < 2 || bmp.height < 2) return fallback
        val small = Bitmap.createScaledBitmap(bmp, 32, 32, true)
        val weight = FloatArray(12)
        val sr = FloatArray(12)
        val sg = FloatArray(12)
        val sb = FloatArray(12)
        var ar = 0f; var ag = 0f; var ab = 0f
        val hsv = FloatArray(3)
        for (y in 0 until small.height) for (x in 0 until small.width) {
            val c = small.getPixel(x, y)
            val r = Color.red(c).toFloat(); val g = Color.green(c).toFloat(); val b = Color.blue(c).toFloat()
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
            // серая/чёрно-белая обложка: берём средний цвет и делаем его вариации
            val n = 32f * 32f
            val avg = Color.rgb((ar / n).toInt(), (ag / n).toInt(), (ab / n).toInt())
            val base = tune(avg)
            colors += base
        }
        // добиваем до 4 цветов вариациями уже найденных
        var k = 0
        while (colors.size < 4) {
            val src = colors[k % colors.size]
            Color.colorToHSV(src, hsv)
            hsv[0] = (hsv[0] + 25f * (k + 1)) % 360f
            hsv[2] = (hsv[2] * (if (k % 2 == 0) 0.75f else 1.1f)).coerceIn(0.3f, 0.8f)
            colors += Color.HSVToColor(hsv)
            k++
        }
        return colors
    }

    /** Приглушаем/насыщаем цвет, чтобы белый текст оставался читаемым. */
    private fun tune(color: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[1] = max(hsv[1], 0.35f)
        hsv[2] = hsv[2].coerceIn(0.40f, 0.75f)
        return Color.HSVToColor(hsv)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)
}
