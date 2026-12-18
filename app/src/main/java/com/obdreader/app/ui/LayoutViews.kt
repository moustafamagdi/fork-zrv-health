package com.obdreader.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Matrix
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import com.obdreader.app.R
import java.util.Locale
import kotlin.math.roundToInt

private fun View.dp(v: Float) = v * resources.displayMetrics.density
private fun View.sp(v: Float) = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

/** Data-logger channel colours, one per reading, like real logging software. */
object Channels {
    val RPM = Color.parseColor("#FF3B30")
    val SPEED = Color.parseColor("#3D9BFF")
    val THROTTLE = Color.parseColor("#34D17A")
    private val byPid = mapOf(
        "11" to "#34D17A", "04" to "#FFB000", "0F" to "#34C8E0", "0B" to "#B57CFF", "10" to "#FF7AC6",
        "0E" to "#E6E15A", "46" to "#9AA3AD", "5C" to "#FF8A3D", "VOLT" to "#7DD3A0", "BOOST" to "#C8A26B",
        "GLON" to "#E879F9", "GLAT" to "#2DD4BF", "SCVT" to "#A3E635",
    ).mapValues { Color.parseColor(it.value) }

    fun forKey(key: String, fallback: Int): Int = byPid[key] ?: fallback
}

/** Fifteen shift lights: five green, five amber, five red, then all flash blue at the redline. */
class ShiftLightsView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val off = context.themeColor(R.attr.obdTrack)
    private val colours = intArrayOf(Color.parseColor("#34D17A"), Color.parseColor("#FFB000"), Color.parseColor("#FF3B30"))
    private val blue = Color.parseColor("#3D9BFF")
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val glow = RectF()
    private var lit = 0
    private var flash = false

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setRpm(rpm: Float?, redline: Float) {
        val newLit = ShiftLights.lit(rpm, redline)
        val newFlash = rpm != null && rpm >= redline
        if (newLit != lit || newFlash != flash) { lit = newLit; flash = newFlash; invalidate() }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(22f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val gap = dp(4f)
        val w = (width - gap * 14) / 15f
        val top = dp(4f)
        for (i in 0 until 15) {
            val x = i * (w + gap)
            rect.set(x, top, x + w, top + dp(14f))
            val on = flash || i < lit
            val c = if (flash) blue else colours[i / 5]
            if (on) {
                paint.color = ColorUtils.setAlphaComponent(c, 60)
                glow.set(rect.left - dp(2f), rect.top - dp(2f), rect.right + dp(2f), rect.bottom + dp(2f))
                canvas.drawRoundRect(glow, dp(4f), dp(4f), paint)
            }
            paint.color = if (on) c else off
            canvas.drawRoundRect(rect, dp(2f), dp(2f), paint)
        }
    }
}

/** A 30-second trace of engine speed and road speed, like a data logger's main graph. */
class TraceView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var rpmMax = 8000f
    private val rpm = ArrayDeque<Float>()
    private val speed = ArrayDeque<Float>()
    /** Throttle 0–100 %, or null where the car gave no reading (the line breaks there rather than dropping to 0). */
    private val throttle = ArrayDeque<Float?>()
    private val grid = Paint().apply { color = context.themeColor(R.attr.obdOutline); strokeWidth = dp(1f) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2f); strokeJoin = Paint.Join.ROUND }
    private val path = Path()

    init {
        contentDescription = "Engine speed, road speed and throttle over the last 30 seconds"
    }

    private var lastPushMs = 0L

    fun push(r: Float?, s: Float?, t: Float? = null) {
        // One point every 320 ms however fast readings arrive, so the trace always spans 30 seconds.
        val now = android.os.SystemClock.uptimeMillis()
        if (rpm.isNotEmpty() && now - lastPushMs < TowerRowView.TRACE_STEP_MS) {
            rpm[rpm.size - 1] = r ?: 0f; speed[speed.size - 1] = s ?: 0f; throttle[throttle.size - 1] = t
            invalidate()
            return
        }
        lastPushMs = now
        rpm.addLast(r ?: 0f); speed.addLast(s ?: 0f); throttle.addLast(t)
        while (rpm.size > TowerRowView.HISTORY) rpm.removeFirst()
        while (speed.size > TowerRowView.HISTORY) speed.removeFirst()
        while (throttle.size > TowerRowView.HISTORY) throttle.removeFirst()
        invalidate()
    }

    fun clear() { rpm.clear(); speed.clear(); throttle.clear(); invalidate() }

    /**
     * Starts again from points kept outside the screen (oldest first, [TowerRowView.TRACE_STEP_MS] apart,
     * ending now), so drawing the screen again in another style or coming back from another tab
     * doesn't wipe the last 30 seconds. Points before the readings started are left out.
     */
    fun seed(rpmPoints: List<Float?>, speedPoints: List<Float?>, throttlePoints: List<Float?>) {
        rpm.clear(); speed.clear(); throttle.clear()
        val first = rpmPoints.indices.firstOrNull { rpmPoints[it] != null || speedPoints.getOrNull(it) != null }
        // A short gap in the kept readings (the screen being drawn again, a slow reply) carries the last
        // value on rather than dropping the line to zero.
        var lastR = 0f; var lastS = 0f
        if (first != null) for (i in first until rpmPoints.size) {
            rpmPoints[i]?.let { lastR = it }; speedPoints.getOrNull(i)?.let { lastS = it }
            rpm.addLast(lastR); speed.addLast(lastS); throttle.addLast(throttlePoints.getOrNull(i))
        }
        while (rpm.size > TowerRowView.HISTORY) { rpm.removeFirst(); speed.removeFirst(); throttle.removeFirst() }
        lastPushMs = android.os.SystemClock.uptimeMillis()
        invalidate()
    }

    /** Height in pixels; landscape shortens it so the whole telemetry column fits the screen. */
    var fixedHeight: Int? = null
        set(value) { if (field != value) { field = value; requestLayout() } }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), fixedHeight ?: dp(96f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        for (i in 1..3) canvas.drawLine(0f, h * i / 4f, w, h * i / 4f, grid)
        // Throttle first and thinner, so engine speed and road speed stay on top.
        draw(canvas, throttle, 100f, Channels.THROTTLE, w, h, dp(1.5f))
        draw(canvas, rpm, rpmMax, Channels.RPM, w, h)
        draw(canvas, speed, 160f, Channels.SPEED, w, h)
    }

    private fun draw(canvas: Canvas, data: ArrayDeque<out Float?>, max: Float, colour: Int, w: Float, h: Float, width: Float = dp(2f)) {
        if (data.size < 2) return
        val dx = w / (TowerRowView.HISTORY - 1)
        val x0 = w - (data.size - 1) * dx
        path.reset()
        var pen = false
        data.forEachIndexed { i, v ->
            if (v == null) { pen = false; return@forEachIndexed }
            val y = h - dp(2f) - (v / max).coerceIn(0f, 1f) * (h - dp(4f))
            if (!pen) path.moveTo(x0 + i * dx, y) else path.lineTo(x0 + i * dx, y)
            pen = true
        }
        line.color = colour
        line.strokeWidth = width
        canvas.drawPath(path, line)
    }
}

/** The digital cockpit's centrepiece: one big speed in a glowing ring, engine speed on a fine outer arc. */
class CockpitRingView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var rpmMax = 8000f
    var warnAt = 6500f
    private var speed: Float? = null
    private var rpm: Float? = null
    private val smoothSpeed = SmoothValue(tauMs = 120f, settle = 0.05f)
    private val smoothRpm = SmoothValue(tauMs = 110f, settle = 2f)
    private val s1 = context.themeColor(R.attr.obdStripe1)
    private val s2 = context.themeColor(R.attr.obdStripe2)
    private val fg = context.themeColor(R.attr.obdTextPrimary)
    private val muted = context.themeColor(R.attr.obdTextSecondary)
    private val track = context.themeColor(R.attr.obdTrack)
    private val red = context.themeColor(R.attr.obdDanger)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = context.uiTypeface(300); textSize = 78f; color = fg; fontFeatureSettings = "tnum" }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = context.uiTypeface(400); textSize = 14f; color = muted }
    private val rpmText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = context.uiTypeface(400); textSize = 15f; color = fg; fontFeatureSettings = "tnum" }
    private val outer = RectF(26f, 16f, 234f, 224f)
    private val inner = RectF(42f, 32f, 218f, 208f)
    private val gradient = SweepGradient(130f, 120f, intArrayOf(s1, s2, s1), floatArrayOf(0f, 0.72f, 1f)).apply {
        setLocalMatrix(Matrix().apply { setRotate(140f, 130f, 120f) })
    }

    fun set(speed: Float?, rpm: Float?) {
        this.speed = speed
        this.rpm = rpm
        smoothSpeed.set(speed); smoothRpm.set(rpm)
        if (!isShown) { smoothSpeed.snap(); smoothRpm.snap() }
        contentDescription = "Speed ${speed?.roundToInt() ?: "unknown"} ${if (speedUnit == "mph") "miles" else "kilometres"} an hour, engine ${rpm?.roundToInt() ?: "unknown"} rpm"
        invalidate()
    }

    /** Top of the speed ring (240 km/h, or 150 mph) and its unit. */
    var speedMax = 240f
    var speedUnit = "km/h"

    /** The drive's top speed, shown under the unit. */
    var top: Float? = null
        set(v) { if (field != v) { field = v; invalidate() } }

    /** Largest height in pixels; landscape sets it so the ring fits the screen's height. */
    var maxSize = Int.MAX_VALUE
        set(value) { if (field != value) { field = value; requestLayout() } }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, ((w.coerceAtMost(dp(320f).toInt()) * 230f / 260f).toInt()).coerceAtMost(maxSize))
    }

    override fun onDraw(canvas: Canvas) {
        val moving = smoothSpeed.step() or smoothRpm.step()
        val speed = this.speed?.let { smoothSpeed.shown }
        val rpm = this.rpm?.let { smoothRpm.shown }
        val scale = height / 230f
        canvas.save()
        canvas.translate((width - 260f * scale) / 2f, 0f)
        canvas.scale(scale, scale)
        val a0 = 140f
        val sweep = 260f
        arc.shader = null
        arc.strokeWidth = 3f
        arc.color = track
        canvas.drawArc(outer, a0, sweep, false, arc)
        val fw = (warnAt / rpmMax).coerceIn(0f, 1f)
        arc.color = ColorUtils.setAlphaComponent(red, 140)
        canvas.drawArc(outer, a0 + sweep * fw, sweep * (1 - fw), false, arc)
        val fr = ((rpm ?: 0f) / rpmMax).coerceIn(0f, 1f)
        if (fr > 0.003f) {
            arc.color = if ((rpm ?: 0f) >= warnAt) red else fg
            canvas.drawArc(outer, a0, sweep * fr, false, arc)
        }
        arc.strokeWidth = 8f
        arc.color = track
        canvas.drawArc(inner, a0, sweep, false, arc)
        val fs = ((speed ?: 0f) / speedMax).coerceIn(0f, 1f)
        if (fs > 0.003f) {
            arc.shader = gradient
            arc.alpha = 70
            arc.strokeWidth = 16f
            canvas.drawArc(inner, a0, sweep * fs, false, arc)
            arc.alpha = 255
            arc.strokeWidth = 8f
            canvas.drawArc(inner, a0, sweep * fs, false, arc)
            arc.shader = null
        }
        canvas.drawText(speed?.roundToInt()?.toString() ?: "—", 130f, 138f, big)
        canvas.drawText(speedUnit, 130f, 164f, small)
        top?.let { canvas.drawText("Top ${it.roundToInt()}", 130f, 184f, small) }
        canvas.drawText(rpm?.let { String.format(Locale.US, "%,d rpm", ((it / 10f).roundToInt() * 10)) } ?: "— rpm", 130f, 212f, rpmText)
        canvas.restore()
        keepAnimating(moving)
    }
}

/**
 * The check-engine banner on the Diagnostics tab. On liveries it turns solid amber when codes
 * are stored; on the cockpit it glows amber instead.
 */
class MilBannerView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {

    enum class State { NONE, ON, OK }

    var state = State.NONE
        set(value) { field = value; onStateChanged?.invoke(value); invalidate() }
    /** Lets the activity recolour the lamp and text when the state changes. */
    var onStateChanged: ((State) -> Unit)? = null

    private val layout = context.dashLayout()
    private val radius = context.themeDimen(R.attr.obdCardRadius)
    private val surface = context.themeColor(R.attr.obdSurface)
    private val outline = context.themeColor(R.attr.obdOutline)
    private val muted = context.themeColor(R.attr.obdTextSecondary)
    private val amber = context.themeColor(R.attr.obdWarn)
    private val green = context.themeColor(R.attr.obdOk)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        setWillNotDraw(false)
    }

    /** Colour for text and the lamp on top of the banner in its current state. */
    fun inkColor(primary: Int): Int = if (state == State.ON && layout != DashLayout.COCKPIT) 0xFF1A1100.toInt() else primary

    override fun onDraw(canvas: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        val solidAmber = state == State.ON && layout != DashLayout.COCKPIT
        paint.style = Paint.Style.FILL
        paint.color = when {
            solidAmber -> amber
            state == State.ON -> ColorUtils.setAlphaComponent(amber, 36)
            else -> surface
        }
        canvas.drawRoundRect(rect, radius, radius, paint)
        if (layout == DashLayout.COCKPIT) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1f)
            paint.color = if (state == State.ON) ColorUtils.setAlphaComponent(amber, 130) else outline
            canvas.drawRoundRect(rect, radius, radius, paint)
        } else {
            paint.style = Paint.Style.FILL
            paint.color = when (state) {
                State.ON -> 0xFF1A1100.toInt()
                State.OK -> green
                State.NONE -> muted
            }
            canvas.save()
            canvas.clipPath(Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) })
            canvas.drawRect(0f, 0f, dp(6f), height.toFloat(), paint)
            canvas.restore()
        }
    }
}

/** The VIN on a sticker-style decal, with a livery stripe across its end. */
class VinDecalView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private val layout = context.dashLayout()
    private val skew = context.skewDegrees()
    private val radius = context.themeDimen(R.attr.obdCardRadius)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val clip = Path()
    private val stripe = Path()

    /** Text on the decal reads in the page background colour, except on the cockpit's glass. */
    val inkColor: Int = if (layout == DashLayout.COCKPIT) context.themeColor(R.attr.obdTextPrimary) else context.themeColor(R.attr.obdBg)

    init {
        setWillNotDraw(false)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        rect.set(0f, 0f, w, h)
        if (layout == DashLayout.COCKPIT) {
            paint.style = Paint.Style.FILL
            paint.color = context.themeColor(R.attr.obdSurface)
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1f)
            paint.color = context.themeColor(R.attr.obdOutline)
            canvas.drawRoundRect(rect, radius, radius, paint)
            return
        }
        clip.reset()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        paint.style = Paint.Style.FILL
        paint.color = context.themeColor(R.attr.obdTextPrimary)
        canvas.drawRect(rect, paint)
        val o = skewOffset(if (skew == 0f) 12f else skew, h)
        stripe.reset()
        stripe.moveTo(w - dp(50f), 0f); stripe.lineTo(w, 0f); stripe.lineTo(w, h); stripe.lineTo(w - dp(50f) - o, h); stripe.close()
        val s1 = context.themeColor(R.attr.obdStripe1)
        paint.color = if (s1 == context.themeColor(R.attr.obdTextPrimary)) context.themeColor(R.attr.obdStripe2) else s1
        canvas.drawPath(stripe, paint)
        canvas.restore()
    }
}

/**
 * A g-meter beside the telemetry trace: a dot for how the car is pushed right now (up for speeding up,
 * down for braking, sideways for cornering) inside rings at half and one g, with a short fading trail.
 * The circle is as tall as the trace and centred on it; the reading sits underneath, on the line of the
 * trace's legend. G-force comes from the phone's motion sensor (see PhoneMotion).
 */
class GMeterView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    enum class Mode { OFF, LEARNING, NO_SENSOR, LIVE }

    /** The trace it stands beside: the circle is as tall as it. */
    var follow: TraceView? = null
    /** The trace's legend: the reading goes on its first line. */
    var legend: android.widget.TextView? = null
    var mode = Mode.OFF
        set(value) { if (field != value) { field = value; if (value != Mode.LIVE) trail.clear(); invalidate() } }

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = context.themeColor(R.attr.obdOutline); strokeWidth = dp(1f) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.themeColor(R.attr.obdStripe1) }
    // Archivo in sp, like the legend under the trace, so it follows the font and text-size settings.
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.themeColor(R.attr.obdTextSecondary); typeface = context.uiTypeface(500); textSize = sp(11f); fontFeatureSettings = "tnum" }
    private val strong = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.themeColor(R.attr.obdTextPrimary); typeface = context.uiTypeface(500); textSize = sp(13f); fontFeatureSettings = "tnum"; textAlign = Paint.Align.CENTER }
    private val trail = ArrayDeque<Pair<Float, Float>>()
    private var forward = 0f
    private var side = 0f

    init { contentDescription = "G-force: speeding up, braking and cornering" }

    /** The latest readings in g (null: none yet). */
    fun set(forwardG: Double?, sideG: Double?) {
        if (forwardG == null || sideG == null) return
        forward = forwardG.toFloat(); side = sideG.toFloat()
        trail.addLast(side to forward)
        while (trail.size > 24) trail.removeFirst()
        invalidate()
    }

    /** How tall the trace is, so the circle matches it. */
    private fun traceHeight(): Int = follow?.let { if (it.height > 0) it.height else it.fixedHeight } ?: dp(96f).toInt()

    /** Room for the reading under the circle. */
    private fun strip(): Float { val fm = strong.fontMetrics; return fm.descent - fm.ascent + dp(6f) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val d = follow?.fixedHeight ?: dp(96f).toInt()
        // As tall as the row (the trace and its legend) when the row sets it, else the circle and the reading.
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec)
            else resolveSize(d + strip().toInt(), heightMeasureSpec)
        setMeasuredDimension(d, h)
    }

    override fun onDraw(canvas: Canvas) {
        // The circle fills the trace's height and shares its centre line, so the two read as one panel.
        val th = traceHeight().toFloat().coerceAtMost(height.toFloat())
        val cx = width / 2f; val cy = th / 2f
        val r = (minOf(cx, cy) - dp(3f)).coerceAtLeast(dp(8f))
        canvas.drawCircle(cx, cy, r, ring)
        canvas.drawCircle(cx, cy, r / 2f, ring)
        canvas.drawLine(cx - r, cy, cx + r, cy, ring)
        canvas.drawLine(cx, cy - r, cx, cy + r, ring)
        text.textAlign = Paint.Align.LEFT
        // Kept inside the view: with large text the label is wider than the room beside the ring.
        canvas.drawText("1 g", minOf(cx + r * 0.72f, width - text.measureText("1 g") - dp(2f)), cy - r * 0.72f, text)
        // The reading: on the legend's first line when there's one beside it, else centred under the circle.
        val fm = strong.fontMetrics
        val lg = legend
        val baseline = if (lg != null && lg.visibility == VISIBLE && lg.height > 0 && lg.baseline > 0) (lg.top + lg.baseline).toFloat()
            else th + dp(6f) - fm.ascent
        when (mode) {
            Mode.LIVE -> {
                // One g at the outer ring; beyond it the dot waits on the edge.
                fun x(s: Float) = cx + r * s.coerceIn(-1f, 1f)
                fun y(f: Float) = cy - r * f.coerceIn(-1f, 1f)
                trail.forEachIndexed { i, (s, f) ->
                    dot.alpha = 30 + 120 * i / trail.size
                    canvas.drawCircle(x(s), y(f), dp(2.5f), dot)
                }
                dot.alpha = 255
                canvas.drawCircle(x(side), y(forward), dp(5f), dot)
                val total = kotlin.math.sqrt(forward * forward + side * side)
                canvas.drawText(String.format(Locale.US, "%.2f g", total), cx, baseline, strong)
            }
            Mode.LEARNING -> canvas.drawText("Learning", cx, baseline, strong)
            Mode.NO_SENSOR -> canvas.drawText("N/A", cx, baseline, strong)
            Mode.OFF -> {}
        }
    }
}
