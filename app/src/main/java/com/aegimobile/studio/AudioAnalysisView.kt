package com.aegimobile.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/** Cached bitmap timeline for a bounded audio-analysis result. */
class AudioAnalysisView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    enum class Mode { WAVEFORM, SPECTROGRAM }

    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(13, 18, 27) }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(75, 150, 170, 205); strokeWidth = dp(1f) }
    private val playhead = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 92, 112); strokeWidth = dp(2f) }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(171, 187, 212); textSize = dp(10f) }
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var analysis: AudioAnalysisResult? = null
    private var waveform: Bitmap? = null
    private var spectrogram: Bitmap? = null
    private var positionMs = 0L
    private var zoom = 1f
    private var scroll = 0f
    private var downX = 0f
    private var lastX = 0f
    private var multiTouch = false
    var mode = Mode.WAVEFORM
        set(value) { field = value; invalidate() }
    var onSeek: ((Long) -> Unit)? = null

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val before = zoom
            val after = (before * detector.scaleFactor).coerceIn(1f, 48f)
            val plotLeft = dp(8f)
            val plotWidth = (width - dp(16f)).coerceAtLeast(1f)
            val focus = ((detector.focusX - plotLeft) / plotWidth).coerceIn(0f, 1f)
            val timeFocus = scroll + focus / before
            zoom = after
            scroll = (timeFocus - focus / after).coerceIn(0f, 1f - 1f / after)
            invalidate()
            return true
        }
    })

    init {
        contentDescription = "Forma de onda y espectrograma. Toca para buscar; pellizca para ampliar."
        isClickable = true
    }

    fun setResult(value: AudioAnalysisResult?) {
        analysis = value
        waveform?.recycle(); spectrogram?.recycle()
        waveform = value?.let(::makeWaveform)
        spectrogram = value?.let(::makeSpectrogram)
        positionMs = 0L
        zoom = 1f; scroll = 0f
        invalidate()
    }

    fun setPlayhead(ms: Long) { positionMs = ms.coerceAtLeast(0L); invalidate() }
    fun zoomBy(factor: Float) {
        val center = scroll + 0.5f / zoom
        zoom = (zoom * factor).coerceIn(1f, 48f)
        scroll = (center - 0.5f / zoom).coerceIn(0f, 1f - 1f / zoom)
        invalidate()
    }
    fun resetZoom() { zoom = 1f; scroll = 0f; invalidate() }

    private fun makeWaveform(data: AudioAnalysisResult): Bitmap {
        val bitmap = Bitmap.createBitmap(data.waveformMin.size.coerceAtLeast(1), 96, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(91, 190, 255); strokeWidth = 1f }
        for (i in data.waveformMin.indices) {
            val top = 48f - data.waveformMax[i].coerceIn(-1f, 1f) * 46f
            val bottom = 48f - data.waveformMin[i].coerceIn(-1f, 1f) * 46f
            c.drawLine(i + 0.5f, top, i + 0.5f, bottom, p)
        }
        return bitmap
    }

    private fun makeSpectrogram(data: AudioAnalysisResult): Bitmap {
        val columns = data.spectrum.size.coerceAtLeast(1)
        val bands = data.spectrum.firstOrNull()?.size?.coerceAtLeast(1) ?: 1
        val bitmap = Bitmap.createBitmap(columns, bands, Bitmap.Config.ARGB_8888)
        val colors = IntArray(256) { n ->
            val v = n / 255f
            Color.HSVToColor(255, floatArrayOf(205f - v * 190f, 0.88f, (0.12f + v * 0.92f).coerceIn(0f, 1f)))
        }
        val pixels = IntArray(columns * bands)
        for (x in 0 until columns) for (b in 0 until bands) {
            val y = bands - 1 - b
            pixels[y * columns + x] = colors[(data.spectrum[x][b].coerceIn(0f, 1f) * 255).toInt()]
        }
        bitmap.setPixels(pixels, 0, columns, 0, 0, columns, bands)
        return bitmap
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), dp(10f), dp(10f), bg)
        val data = analysis
        if (data == null || data.waveformMin.isEmpty()) {
            canvas.drawText("Asocia un vídeo o audio para analizar la pista", dp(12f), height / 2f, label)
            return
        }
        val left = dp(8f); val right = width - dp(8f)
        val top = dp(8f); val bottom = height - dp(19f)
        val plotWidth = (right - left).coerceAtLeast(1f)
        val plotHeight = (bottom - top).coerceAtLeast(1f)
        for (i in 1..4) canvas.drawLine(left + plotWidth * i / 5f, top, left + plotWidth * i / 5f, bottom, grid)
        canvas.drawLine(left, top + plotHeight / 2f, right, top + plotHeight / 2f, grid)
        val bitmap = if (mode == Mode.WAVEFORM) waveform else spectrogram
        if (bitmap != null && !bitmap.isRecycled) {
            val start = (scroll * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
            val count = (bitmap.width / zoom).toInt().coerceAtLeast(1).coerceAtMost(bitmap.width - start)
            canvas.drawBitmap(bitmap, Rect(start, 0, start + count, bitmap.height), RectF(left, top, right, bottom), null)
        }
        val duration = data.durationMs.coerceAtLeast(1L)
        val visible = 1f / zoom
        val marker = positionMs.toFloat() / duration
        if (marker >= scroll && marker <= scroll + visible) {
            val x = left + ((marker - scroll) / visible) * plotWidth
            canvas.drawLine(x, top, x, bottom, playhead)
        }
        canvas.drawText(clock((scroll * duration).toLong()), left, height - dp(5f), label)
        val end = clock(((scroll + visible).coerceAtMost(1f) * duration).toLong())
        canvas.drawText(end, right - label.measureText(end), height - dp(5f), label)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; lastX = event.x; multiTouch = false; return true }
            MotionEvent.ACTION_POINTER_DOWN -> { multiTouch = true; return true }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount > 1) { multiTouch = true; return true }
                if (zoom > 1f && !multiTouch && abs(event.x - downX) > touchSlop) {
                    val widthPx = (width - dp(16f)).coerceAtLeast(1f)
                    scroll = (scroll - (event.x - lastX) / widthPx / zoom).coerceIn(0f, 1f - 1f / zoom)
                } else if (!multiTouch && zoom <= 1f) {
                    analysis?.let { positionMs = timeAt(event.x, it.durationMs) }
                }
                lastX = event.x; invalidate(); return true
            }
            MotionEvent.ACTION_UP -> {
                if (!multiTouch) {
                    val tapped = abs(event.x - downX) <= touchSlop
                    if (zoom <= 1f || tapped) analysis?.let { data ->
                        positionMs = timeAt(event.x, data.durationMs); onSeek?.invoke(positionMs)
                    }
                }
                performClick(); return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return true
    }

    private fun timeAt(x: Float, duration: Long): Long {
        val left = dp(8f); val plotWidth = (width - dp(16f)).coerceAtLeast(1f)
        val fraction = ((x - left) / plotWidth).coerceIn(0f, 1f)
        return ((scroll + fraction / zoom).coerceIn(0f, 1f) * duration).toLong()
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    private fun clock(ms: Long): String { val sec = ms / 1000; return "%02d:%02d".format(sec / 60, sec % 60) }
    private fun dp(value: Float) = value * resources.displayMetrics.density
}
