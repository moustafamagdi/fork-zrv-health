package com.obdreader.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.graphics.ColorUtils
import com.obdreader.app.R
import com.obdreader.app.obd.Heading
import com.obdreader.app.obd.HeadingTracker
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The thin compass strip under the Dashboard's title: a heading tape that slides as the car turns,
 * with a tick every 5°, a longer one every 15°, and N, NE, E and so on in the tick row itself (no
 * tick under a letter). The heading is under the small notch at the top centre and the short tick
 * below it, so the marker never crosses a letter. The tape fades out at both ends.
 *
 * Moving, it follows GPS's direction of travel; stopped, the phone's compass, tagged "Phone compass"
 * at the right-hand end. With neither it holds the last heading, faded, tagged "No heading".
 * Each style draws it in its own way: a panel, a glass pill, two hairlines or two rally stripes.
 */
class CompassStripView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val layout = context.dashLayout()
    private val fg = context.themeColor(R.attr.obdTextPrimary)
    private val muted = context.themeColor(R.attr.obdTextSecondary)
    private val ring = context.themeColor(R.attr.obdRing)
    private val surface = context.themeColor(R.attr.obdSurface)
    private val surfaceHigh = context.themeColor(R.attr.obdSurfaceHigh)
    private val outline = context.themeColor(R.attr.obdOutline)
    private val stripe2 = context.themeColor(R.attr.obdStripe2)
    private val bg = context.themeColor(R.attr.obdBg)
    private val glow = context.themeBool(R.attr.obdGlow)

    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val panel = Paint(Paint.ANTI_ALIAS_FLAG)
    private val marker = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ring; style = Paint.Style.FILL }
    private val cardinal = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = if (layout == DashLayout.RALLY) context.displayTypeface() else context.uiTypeface(600)
        textAlign = Paint.Align.CENTER
        // Telemetry's letters a size up, like its numbers; Rally stage's wide italic a size down.
        textSize = sp(when (layout) { DashLayout.TELEMETRY -> 13f; DashLayout.RALLY -> 11f; else -> 12f })
    }
    private val inter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = if (layout == DashLayout.RALLY) context.displayTypeface() else context.uiTypeface(500)
        textAlign = Paint.Align.CENTER
        textSize = sp(10f)
        color = muted
    }
    private val tagText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = if (layout == DashLayout.RALLY) context.displayTypeface() else context.uiTypeface(500)
        textAlign = Paint.Align.CENTER
        textSize = sp(11f) // words to read: at least 11sp
    }
    private val rally = layout == DashLayout.RALLY
    private val phoneTag = context.getString(R.string.compass_phone_tag).let { if (rally) it.uppercase() else it }
    private val noneTag = context.getString(R.string.compass_none_tag).let { if (rally) it.uppercase() else it }
    /** The tag's pill and words: on the stripe colour in Rally stage, a raised panel elsewhere. */
    private val tagBack = if (rally) stripe2 else surfaceHigh
    private val tagInk = if (rally) readableOn(stripe2) else muted
    private val notch = Path()
    private val box = RectF()

    private var target: Double? = null
    private var source = HeadingTracker.Source.NONE
    /** The heading drawn, easing towards [target] the shorter way round. */
    private var shown = 0.0
    private var hasShown = false
    private var lastFrame = 0L
    private var spokenPoint: String? = null

    init {
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.compass_none_spoken)
        if (glow && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) marker.setShadowLayer(dp(4f), 0f, 0f, ColorUtils.setAlphaComponent(ring, 170))
    }

    /** What to show: a heading in degrees (null if there's none) and where it came from. */
    fun set(reading: HeadingTracker.Reading) {
        val d = reading.degrees
        val changed = source != reading.source || (d == null) != (target == null)
        // A heading that hasn't really moved (a still phone's compass) draws nothing new, so the
        // screen can rest instead of being drawn again five times a second.
        val old = target
        if (!changed && (d == null || (old != null && abs(Heading.diff(old, d)) < MIN_STEP))) return
        source = reading.source
        target = d
        if (d != null && (!hasShown || !isShown)) { shown = d; hasShown = true }
        val point = d?.let { Heading.point(it) }
        // Read out again only when the nearest point or the source changes, not every degree.
        if (changed || point != spokenPoint) {
            spokenPoint = point
            contentDescription = if (d == null) context.getString(R.string.compass_none_spoken)
            else Heading.spoken(d, reading.source == HeadingTracker.Source.COMPASS)
        }
        if (changed) invalidate()
        postInvalidateOnAnimation()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Drawn 22dp tall, but 44dp to touch: the layout pulls the extra in with negative margins.
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(TOUCH_DP).roundToInt())
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val t = target
        var settling = false
        if (t != null) {
            if (!hasShown) { shown = t; hasShown = true }
            val dt = (now - lastFrame).coerceIn(0L, 100L).toFloat()
            val step = Heading.diff(shown, t)
            if (abs(step) > 0.05) {
                shown = Heading.wrap(shown + step * (1 - exp(-dt / EASE_MS)))
                settling = true
            } else shown = t
        }
        lastFrame = now

        val w = width.toFloat(); val h = dp(HEIGHT_DP)
        canvas.save()
        canvas.translate(0f, (height - h) / 2f)
        drawPanel(canvas, w, h)
        val dim = if (t == null) 0.4f else 1f
        val perDeg = w / SPAN
        val cx = w / 2f
        val fadeW = w * FADE
        fun fade(x: Float) = (min(x, w - x) / fadeW).coerceIn(0f, 1f) * dim
        val first = floor((shown - SPAN / 2) / 5.0).toInt() * 5
        val last = ceil((shown + SPAN / 2) / 5.0).toInt() * 5
        val textMid = h / 2f - (cardinal.ascent() + cardinal.descent()) / 2f
        val interMid = h / 2f - (inter.ascent() + inter.descent()) / 2f
        val tickW = dp(1f)
        for (deg in first..last step 5) {
            val x = cx + ((deg - shown) * perDeg).toFloat()
            if (x < 0 || x > w) continue
            val a = fade(x)
            if (a <= 0f) continue
            val d = Math.floorMod(deg, 360)
            when {
                d % 90 == 0 -> {
                    cardinal.color = ColorUtils.setAlphaComponent(if (d == 0) ring else fg, (255 * a).roundToInt())
                    canvas.drawText(Heading.point(d.toDouble()), x, textMid, cardinal)
                }
                d % 45 == 0 -> {
                    inter.color = ColorUtils.setAlphaComponent(muted, (255 * a).roundToInt())
                    canvas.drawText(Heading.point(d.toDouble()), x, interMid, inter)
                }
                else -> {
                    val major = d % 15 == 0
                    val len = dp(if (major) 7f else 4f)
                    tick.color = ColorUtils.setAlphaComponent(muted, (255 * a * if (major) 0.8f else 0.55f).roundToInt())
                    canvas.drawRect(x - tickW / 2, h - inset() - len, x + tickW / 2, h - inset(), tick)
                }
            }
        }
        // The marker: a small notch at the top and a short tick at the bottom, in the ring colour.
        marker.alpha = (255 * dim).roundToInt()
        val nw = dp(4f); val nh = dp(5f); val top = inset()
        notch.reset()
        notch.moveTo(cx - nw, top); notch.lineTo(cx + nw, top); notch.lineTo(cx, top + nh); notch.close()
        canvas.drawPath(notch, marker)
        val half = if (layout == DashLayout.HAIRLINE) dp(0.5f) else dp(1f) // Hairline's marker is one fine line
        canvas.drawRect(cx - half, h - inset() - dp(6f), cx + half, h - inset(), marker)

        drawTag(canvas, w, h)
        canvas.restore()
        if (settling) postInvalidateOnAnimation()
    }

    /** Room the panel's own lines take at the top and bottom, so ticks sit inside them. */
    private fun inset(): Float = when (layout) {
        DashLayout.RALLY -> dp(2f)
        DashLayout.HAIRLINE -> dp(1f)
        else -> dp(1f)
    }

    private fun drawPanel(canvas: Canvas, w: Float, h: Float) {
        when (layout) {
            DashLayout.HAIRLINE -> {
                panel.style = Paint.Style.FILL; panel.color = outline
                canvas.drawRect(0f, 0f, w, dp(1f), panel)
                canvas.drawRect(0f, h - dp(1f), w, h, panel)
            }
            DashLayout.RALLY -> {
                panel.style = Paint.Style.FILL; panel.color = stripe2
                canvas.drawRect(0f, 0f, w, dp(2f), panel)
                canvas.drawRect(0f, h - dp(2f), w, h, panel)
            }
            else -> {
                // A panel like the style's others: a glass pill in Digital cockpit, the style's corners elsewhere.
                val r = if (layout == DashLayout.COCKPIT) h / 2f else min(context.themeDimen(R.attr.obdCardRadius), dp(if (layout == DashLayout.TELEMETRY) 2f else 6f))
                val half = dp(0.5f)
                box.set(half, half, w - half, h - half)
                panel.style = Paint.Style.FILL; panel.color = surface
                canvas.drawRoundRect(box, r, r, panel)
                panel.style = Paint.Style.STROKE; panel.strokeWidth = dp(1f); panel.color = outline
                canvas.drawRoundRect(box, r, r, panel)
            }
        }
    }

    /** "Phone compass" or "No heading" at the right-hand end, over the tape. */
    private fun drawTag(canvas: Canvas, w: Float, h: Float) {
        val label = when {
            target == null -> noneTag
            source == HeadingTracker.Source.COMPASS -> phoneTag
            else -> return
        }
        tagText.color = tagInk
        val pad = dp(6f)
        val tw = tagText.measureText(label) + pad * 2
        val th = min(h - dp(4f), dp(17f))
        val right = w - dp(if (layout == DashLayout.COCKPIT) 8f else 4f)
        box.set(right - tw, (h - th) / 2f, right, (h + th) / 2f)
        panel.style = Paint.Style.FILL; panel.color = tagBack
        canvas.drawRoundRect(box, th / 2f, th / 2f, panel)
        canvas.drawText(label, box.centerX(), h / 2f - (tagText.ascent() + tagText.descent()) / 2f, tagText)
    }

    /** Black or white, whichever reads better on [c] (the rally tag sits on the stripe colour). */
    private fun readableOn(c: Int): Int {
        val opaque = 0xFF000000.toInt()
        return intArrayOf(bg, fg, opaque, 0xFFFFFFFF.toInt()).maxBy { com.obdreader.app.obd.Contrast.ratio(it or opaque, c or opaque) }
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    /** Text follows the phone's font size, up to 1.3 times, so it still fits the thin strip. */
    private fun sp(v: Float) = min(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics), dp(v * 1.3f))

    companion object {
        /** Thin: about a third of the title bar. */
        const val HEIGHT_DP = 22f
        /** The height to touch (the app's 44dp minimum), with the strip drawn in its middle. */
        const val TOUCH_DP = 44f
        /** Degrees across the strip's width. */
        const val SPAN = 130.0
        /** How much of each end fades out. */
        const val FADE = 0.16f
        /** Smaller changes than this (in degrees) aren't drawn: under a third of a pixel. */
        const val MIN_STEP = 0.2
        /** How quickly the tape catches up with a new heading. */
        const val EASE_MS = 250f
    }
}
