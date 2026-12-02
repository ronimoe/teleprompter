package com.telepromter.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Scrolling script view. The TOP line is the reading line (closest to the camera lens);
 * lines below it are dimmed so the eye naturally stays at the top.
 *
 * Touch: tap = play/pause, vertical drag = scrub back/forward.
 */
class PrompterView(context: Context) : View(context) {

    interface Listener {
        fun onPlayingChanged(playing: Boolean)
    }

    var listener: Listener? = null

    var visibleLines = 3
        set(v) { field = v.coerceIn(1, 8); requestLayout(); rebuildShaders(); invalidate() }
    var wpm = 140
    var countdownEnabled = true

    var playing = false
        private set

    private val density = resources.displayMetrics.density
    private val hPad = 14 * density
    private val vPad = 8 * density
    private val spacingMult = 1.12f

    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val fadePaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    private val topFadePaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ScriptFormatter.ACCENT }
    private val progressPaint = Paint().apply { color = ScriptFormatter.ACCENT }
    private val scrimPaint = Paint().apply { color = 0xB3000000.toInt() }
    private val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ScriptFormatter.ACCENT
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val markerPath = Path()

    private var source: CharSequence = ""
    private var pauseOffsets: List<Int> = emptyList()
    private var wordCount = 0
    private var layout: StaticLayout? = null
    private var pauseStops: List<Float> = emptyList()

    private var scroll = 0f
    private var countdown = 0
    private var holding = false // finger is scrubbing
    private var lastFrameNs = 0L

    // ---- public API ------------------------------------------------------------------------

    fun setScript(result: ScriptFormatter.Result) {
        source = result.text
        pauseOffsets = result.pauseOffsets
        wordCount = result.wordCount
        stop()
        scroll = 0f
        rebuildLayout()
        invalidate()
    }

    fun setTextSizeSp(sp: Int) {
        paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp.toFloat(), resources.displayMetrics)
        countPaint.textSize = paint.textSize * 2.2f
        requestLayout()
        rebuildLayout()
        invalidate()
    }

    fun toggle() {
        when {
            countdown > 0 -> { cancelCountdown(); setPlayingState(false) }
            playing -> setPlayingState(false)
            else -> play()
        }
    }

    fun play() {
        if (layout == null) return
        if (scroll >= maxScroll() - 0.5f) scroll = 0f // finished → restart
        if (countdownEnabled && scroll <= 0.5f) startCountdown() else startScrolling()
    }

    fun stop() {
        cancelCountdown()
        setPlayingState(false)
    }

    /** Jump back two lines. */
    fun rewind() {
        val l = layout ?: return
        val line = l.getLineForVertical(scroll.roundToInt())
        scroll = l.getLineTop((line - 2).coerceAtLeast(0)).toFloat()
        invalidate()
    }

    // ---- layout ----------------------------------------------------------------------------

    private fun lineHeight(): Float = layout?.let {
        if (it.lineCount > 0) (it.getLineBottom(0) - it.getLineTop(0)).toFloat() else null
    } ?: (paint.getFontMetricsInt(null) * spacingMult)

    private fun maxScroll(): Float {
        val l = layout ?: return 0f
        return (l.height - lineHeight()).coerceAtLeast(0f)
    }

    /** Bottom edge of the text area: exactly [visibleLines] lines below the top padding. */
    private fun textBottom(): Float = vPad + lineHeight() * visibleLines

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (textBottom() + 4 * density).roundToInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        rebuildLayout()
        rebuildShaders()
    }

    private fun rebuildLayout() {
        val textWidth = (width - 2 * hPad).toInt()
        if (textWidth <= 0) return
        val l = StaticLayout.Builder.obtain(source, 0, source.length, paint, textWidth)
            .setLineSpacing(0f, spacingMult)
            .setIncludePad(false)
            .build()
        layout = l
        pauseStops = pauseOffsets.map { l.getLineTop(l.getLineForOffset(it)).toFloat() }
        scroll = scroll.coerceIn(0f, maxScroll())
        // Line height is now exact (from the real layout); re-measure if it changed.
        if (height != 0 && height != (textBottom() + 4 * density).roundToInt()) requestLayout()
    }

    private fun rebuildShaders() {
        if (height == 0) return
        val readingBottom = vPad + lineHeight()
        // Dim everything below the reading line (up to ~65% transparent at the bottom).
        fadePaint.shader = LinearGradient(
            0f, readingBottom, 0f, textBottom(),
            0x59000000, 0xC0000000.toInt(), Shader.TileMode.CLAMP,
        )
        // Fade text out as it scrolls past the top edge.
        topFadePaint.shader = LinearGradient(
            0f, 0f, 0f, vPad,
            0xFF000000.toInt(), 0x00000000, Shader.TileMode.CLAMP,
        )
    }

    // ---- drawing ---------------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        val l = layout ?: return
        val w = width.toFloat()
        val h = height.toFloat()

        val save = canvas.saveLayer(0f, 0f, w, h, null)
        canvas.save()
        canvas.clipRect(0f, 0f, w, textBottom())
        canvas.translate(hPad, vPad - scroll)
        l.draw(canvas)
        canvas.restore()
        canvas.drawRect(0f, vPad + lineHeight(), w, h, fadePaint)
        canvas.drawRect(0f, 0f, w, vPad, topFadePaint)
        canvas.restoreToCount(save)

        // Reading-line marker: small accent triangle on the left of the top line.
        val cy = vPad + lineHeight() / 2
        val s = 5 * density
        markerPath.reset()
        markerPath.moveTo(hPad * 0.25f, cy - s)
        markerPath.lineTo(hPad * 0.25f + s * 1.2f, cy)
        markerPath.lineTo(hPad * 0.25f, cy + s)
        markerPath.close()
        canvas.drawPath(markerPath, markerPaint)

        // Progress bar along the bottom edge.
        val max = maxScroll()
        if (max > 0f) {
            val p = (scroll / max).coerceIn(0f, 1f)
            canvas.drawRect(0f, h - 2 * density, w * p, h, progressPaint)
        }

        if (countdown > 0) {
            canvas.drawRect(0f, 0f, w, h, scrimPaint)
            val fm = countPaint.fontMetrics
            canvas.drawText(countdown.toString(), w / 2, h / 2 - (fm.ascent + fm.descent) / 2, countPaint)
        }
    }

    // ---- scrolling -------------------------------------------------------------------------

    /** Pixels per second so that the whole script takes exactly words / wpm minutes. */
    private fun speedPxPerSec(): Float {
        val l = layout ?: return 0f
        if (wordCount == 0) return 0f
        return l.height.toFloat() / wordCount * (wpm / 60f)
    }

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!playing) return
            val dt = if (lastFrameNs == 0L) 0f else (frameTimeNanos - lastFrameNs) / 1e9f
            lastFrameNs = frameTimeNanos
            if (!holding) advance(dt.coerceAtMost(0.1f))
            if (playing) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun advance(dt: Float) {
        val prev = scroll
        val next = prev + speedPxPerSec() * dt
        val stopAt = pauseStops.firstOrNull { it > prev && it <= next }
        val max = maxScroll()
        when {
            stopAt != null -> { scroll = stopAt; setPlayingState(false) }
            next >= max -> { scroll = max; setPlayingState(false) }
            else -> scroll = next
        }
        invalidate()
    }

    private fun startScrolling() {
        countdown = 0
        setPlayingState(true)
    }

    private fun setPlayingState(p: Boolean) {
        if (p == playing) return
        playing = p
        lastFrameNs = 0L
        if (p) Choreographer.getInstance().postFrameCallback(frame)
        else Choreographer.getInstance().removeFrameCallback(frame)
        keepScreenOn = p
        listener?.onPlayingChanged(p)
        invalidate()
    }

    private val tick = object : Runnable {
        override fun run() {
            countdown--
            if (countdown <= 0) startScrolling() else postDelayed(this, 1000)
            invalidate()
        }
    }

    private fun startCountdown() {
        countdown = 3
        listener?.onPlayingChanged(true)
        removeCallbacks(tick)
        postDelayed(tick, 1000)
        invalidate()
    }

    private fun cancelCountdown() {
        if (countdown > 0) {
            countdown = 0
            removeCallbacks(tick)
            listener?.onPlayingChanged(false)
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(tick)
        Choreographer.getInstance().removeFrameCallback(frame)
    }

    // ---- touch -----------------------------------------------------------------------------

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downY = 0f
    private var lastY = 0f
    private var scrubbing = false

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = e.y; lastY = e.y; scrubbing = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scrubbing && abs(e.y - downY) > touchSlop) {
                    scrubbing = true
                    holding = true
                    lastY = e.y
                }
                if (scrubbing) {
                    scroll = (scroll - (e.y - lastY)).coerceIn(0f, maxScroll())
                    lastY = e.y
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!scrubbing) { performClick(); toggle() }
                holding = false
                lastFrameNs = 0L
            }
            MotionEvent.ACTION_CANCEL -> { holding = false; lastFrameNs = 0L }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}
