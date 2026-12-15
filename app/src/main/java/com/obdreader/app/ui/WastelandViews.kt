package com.obdreader.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import com.obdreader.app.R
import java.util.Locale
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

// The wasteland layouts (2.5.34): Atomic gauges, Field unit and Field unit Mk II. Original
// retro-futurist dashboards, drawn here in code like the other layouts' displays.

private fun View.dp(v: Float) = v * resources.displayMetrics.density

/** One of the wasteland layouts' main displays: speed and engine speed, the drive's top speed. */
interface WastelandDash {
    var rpmMax: Float
    var warnAt: Float
    var speedUnit: String
    var top: Float?
    /** Largest height in pixels; landscape sets it so the display fits the screen's height. */
    var maxSize: Int
    fun set(speed: Float?, rpm: Float?)
}

/** A reading shown by a wasteland layout: a panel meter, or a line inside a Field unit's screen. */
interface WastelandSlot {
    /** Replaces the name (the battery's charging status, say). */
    var labelOverride: String?
    fun setValue(v: Double?)
    fun setUnsupported()
}

/** The font of the Atomic gauges' lettering: round 1950s capitals. */
fun Context.atomicTypeface(): android.graphics.Typeface =
    try { androidx.core.content.res.ResourcesCompat.getFont(this, R.font.righteous_regular) ?: android.graphics.Typeface.DEFAULT_BOLD } catch (e: Exception) { android.graphics.Typeface.DEFAULT_BOLD }

/** The font of the Field units' screens and the Atomic gauges' readouts: a plain technical monospace. */
fun Context.monoTypeface(): android.graphics.Typeface =
    try { androidx.core.content.res.ResourcesCompat.getFont(this, R.font.share_tech_mono) ?: android.graphics.Typeface.MONOSPACE } catch (e: Exception) { android.graphics.Typeface.MONOSPACE }

/** The point [r] from ([cx], [cy]) at [deg] degrees clockwise from straight up. */
private fun polX(cx: Float, r: Float, deg: Float) = cx + r * sin(Math.toRadians(deg.toDouble())).toFloat()
private fun polY(cy: Float, r: Float, deg: Float) = cy - r * cos(Math.toRadians(deg.toDouble())).toFloat()

/** The speed dial's top end: 240 km/h, or 160 mph. */
private fun speedScale(unit: String) = if (unit.equals("mph", ignoreCase = true)) 160f else 240f

/** Fraction of the way from [min] to [max], kept between 0 and 1. */
private fun frac(v: Float?, min: Float, max: Float) = v?.let { ((it - min) / (max - min)).coerceIn(0f, 1f) } ?: 0f

/**
 * Atomic gauges' main display: a 1950s speedometer with a starburst and atom behind the needle and
 * the speed in three glowing number tubes, then the engine speed as a glass rev tube that fills
 * from teal to orange, with the redline hatched.
 */
class AtomicDashView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs), WastelandDash {
    override var rpmMax = 8000f
        set(v) { field = v; invalidate() }
    override var warnAt = 6500f
        set(v) { field = v; invalidate() }
    override var speedUnit = "km/h"
        set(v) { field = v; invalidate() }
    override var top: Float? = null
        set(v) { if (field != v) { field = v; invalidate() } }
    override var maxSize = Int.MAX_VALUE
        set(value) { if (field != value) { field = value; requestLayout() } }

    private var speed: Float? = null
    private var rpm: Float? = null
    private val smoothSpeed = SmoothValue(tauMs = 140f, settle = 0.05f)
    private val smoothRpm = SmoothValue(tauMs = 110f, settle = 2f)
    private val lit = context.themeBool(R.attr.obdGlow)
    private val screen = context.themeColor(R.attr.obdScreen)
    private val screenEdge = context.themeColor(R.attr.obdScreenEdge)
    private val ink = context.themeColor(R.attr.obdScreenInk)
    private val dim = context.themeColor(R.attr.obdScreenDim)
    private val tubeTrack = context.themeColor(R.attr.obdScreenFaint)
    private val bezel = context.themeColor(R.attr.obdBezel)
    private val bezelLight = context.themeColor(R.attr.obdBezelLight)
    private val teal = context.themeColor(R.attr.obdStripe1)
    private val orange = context.themeColor(R.attr.obdStripe2)
    private val red = context.themeColor(R.attr.obdDanger)
    private val textInk = context.themeColor(R.attr.obdTextPrimary)
    private val textDim = context.themeColor(R.attr.obdTextSecondary)
    /** Engine speed's number: a warm tube glow at night, burnt orange ink by day. */
    private val rpmInk = if (lit) NIXIE else context.themeColor(R.attr.obdAccentText)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = context.atomicTypeface() }
    private val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = context.monoTypeface() }
    private val rect = RectF()
    private val path = Path()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "Speed and engine speed"
    }

    override fun set(speed: Float?, rpm: Float?) {
        this.speed = speed
        this.rpm = rpm
        smoothSpeed.set(speed); smoothRpm.set(rpm)
        if (!isShown) { smoothSpeed.snap(); smoothRpm.snap() }
        contentDescription = "Speed ${speed?.roundToInt() ?: "unknown"} $speedUnit, engine ${rpm?.roundToInt() ?: "unknown"} rpm"
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, ((w.coerceAtMost(dp(420f).toInt()) * H / W).toInt()).coerceAtMost(maxSize))
    }

    override fun onDraw(canvas: Canvas) {
        val moving = smoothSpeed.step() or smoothRpm.step()
        val speed = this.speed?.let { smoothSpeed.shown }
        val rpm = this.rpm?.let { smoothRpm.shown }
        val u = height / H
        canvas.save()
        canvas.translate((width - W * u) / 2f, 0f)
        canvas.scale(u, u)
        drawDial(canvas, speed)
        drawTube(canvas, rpm)
        canvas.restore()
        keepAnimating(moving)
    }

    private fun drawDial(canvas: Canvas, speed: Float?) {
        // The dial's card: a deep glass face in a pale chrome-and-paint bezel.
        rect.set(2f, 2f, W - 2f, CARD_H)
        fill.shader = RadialGradient(W / 2f, CARD_H * 0.6f, W * 0.62f, screen, screenEdge, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, 22f, 22f, fill)
        fill.shader = null
        stroke.strokeWidth = 3f; stroke.color = bezel
        canvas.drawRoundRect(rect, 22f, 22f, stroke)
        rect.inset(3f, 3f); stroke.strokeWidth = 2f; stroke.color = bezelLight
        canvas.drawRoundRect(rect, 19f, 19f, stroke)

        val cx = W / 2f; val cy = 150f; val r = 124f
        // The starburst and the atom behind the needle.
        stroke.color = ColorUtils.setAlphaComponent(teal, 90); stroke.strokeWidth = 1.5f
        for (i in 0 until 16) {
            val a = i * 22.5f
            val far = if (i % 2 == 0) 68f else 44f
            canvas.drawLine(polX(cx, 22f, a), polY(cy, 22f, a), polX(cx, far, a), polY(cy, far, a), stroke)
        }
        stroke.color = ColorUtils.setAlphaComponent(teal, 140); stroke.strokeWidth = 1.4f
        rect.set(cx - 40f, cy - 13f, cx + 40f, cy + 13f)
        for (rot in listOf(0f, 60f, 120f)) {
            canvas.save(); canvas.rotate(rot, cx, cy); canvas.drawOval(rect, stroke); canvas.restore()
        }
        // The rim, the scale and its numbers.
        stroke.color = ColorUtils.setAlphaComponent(dim, 128); stroke.strokeWidth = 2f
        rect.set(cx - r - 6f, cy - r - 6f, cx + r + 6f, cy + r + 6f)
        canvas.drawArc(rect, -90f - 125f, 250f, false, stroke)
        val max = speedScale(speedUnit)
        letters.textAlign = Paint.Align.CENTER; letters.textSize = if (max > 200f) 13f else 14f; letters.color = ink; letters.letterSpacing = 0f
        stroke.color = ink
        var v = 0
        while (v <= max) {
            val a = -120f + v / max * 240f
            val major = v % 20 == 0; val mid = v % 10 == 0
            val len = if (major) 16f else if (mid) 10f else 5f
            stroke.strokeWidth = if (major) 3f else 1.5f
            canvas.drawLine(polX(cx, r, a), polY(cy, r, a), polX(cx, r - len, a), polY(cy, r - len, a), stroke)
            if (major) canvas.drawText(v.toString(), polX(cx, r - 30f, a), polY(cy, r - 30f, a) + 5f, letters)
            v += 5
        }
        letters.textSize = 13f; letters.color = teal; letters.letterSpacing = 0.25f
        canvas.drawText(speedUnit.uppercase(Locale.US), cx, cy - 44f, letters)

        // The needle, glowing orange at night, from the hub to the scale.
        val f = frac(speed, 0f, max)
        canvas.save()
        canvas.rotate(-120f + 240f * f, cx, cy)
        path.reset()
        path.moveTo(cx - 4f, cy + 16f); path.lineTo(cx - 1.5f, cy - r + 12f); path.lineTo(cx + 1.5f, cy - r + 12f); path.lineTo(cx + 4f, cy + 16f); path.close()
        if (lit) halo(canvas, path, orange)
        fill.color = orange
        canvas.drawPath(path, fill)
        canvas.restore()
        fill.color = ink; canvas.drawCircle(cx, cy, 11f, fill)
        fill.color = orange; canvas.drawCircle(cx, cy, 4f, fill)

        // The speed in three number tubes ("094"); no reading shows dashes.
        val s = speed?.roundToInt()?.coerceIn(0, 999)?.let { String.format(Locale.US, "%03d", it) } ?: "---"
        val tw = 30f; val th = 42f; val gap = 4f
        val left = cx - (3 * tw + 2 * gap) / 2f
        val y = CARD_H - 14f - th
        mono.textAlign = Paint.Align.CENTER; mono.textSize = 30f
        for (i in 0 until 3) {
            val x = left + i * (tw + gap)
            tube(canvas, x, y, tw, th)
            glowText(canvas, s[i].toString(), x + tw / 2f, y + th / 2f + 10.5f, NIXIE, NIXIE_GLOW)
        }
        // The drive's top speed, top left.
        top?.let {
            letters.textAlign = Paint.Align.LEFT; letters.textSize = 13f; letters.color = dim; letters.letterSpacing = 0.08f
            canvas.drawText("TOP ${it.roundToInt()}", 18f, 26f, letters)
        }
    }

    /**
     * A glow drawn as two soft outlines rather than a blurred shadow: blurred shadows here made
     * the Android emulator run out of memory when the screen turned while driving, and outlines
     * cost less to draw on any phone.
     */
    private fun halo(canvas: Canvas, shape: Path, colour: Int) {
        stroke.strokeJoin = Paint.Join.ROUND
        stroke.color = ColorUtils.setAlphaComponent(colour, 40); stroke.strokeWidth = 7f; canvas.drawPath(shape, stroke)
        stroke.color = ColorUtils.setAlphaComponent(colour, 80); stroke.strokeWidth = 3.5f; canvas.drawPath(shape, stroke)
        stroke.strokeJoin = Paint.Join.MITER
    }

    /** Text in [mono] with the same kind of glow round it, then the text itself in [ink]. */
    private fun glowText(canvas: Canvas, text: String, x: Float, y: Float, ink: Int, glow: Int) {
        mono.style = Paint.Style.STROKE; mono.strokeJoin = Paint.Join.ROUND
        mono.color = ColorUtils.setAlphaComponent(glow, 45); mono.strokeWidth = 6f; canvas.drawText(text, x, y, mono)
        mono.color = ColorUtils.setAlphaComponent(glow, 90); mono.strokeWidth = 3f; canvas.drawText(text, x, y, mono)
        mono.style = Paint.Style.FILL; mono.strokeWidth = 0f
        mono.color = ink; canvas.drawText(text, x, y, mono)
    }

    /** One number tube: rounded at the top, dark glass with a copper rim. */
    private fun tube(canvas: Canvas, x: Float, y: Float, w: Float, h: Float) {
        path.reset()
        val rt = w / 2f; val rb = 6f
        path.addRoundRect(RectF(x, y, x + w, y + h), floatArrayOf(rt, rt, rt, rt, rb, rb, rb, rb), Path.Direction.CW)
        fill.shader = RadialGradient(x + w / 2f, y + h * 0.3f, h * 0.8f, Color.parseColor("#3A2A1C"), Color.parseColor("#120B06"), Shader.TileMode.CLAMP)
        canvas.drawPath(path, fill)
        fill.shader = null
        stroke.strokeWidth = 1f; stroke.color = Color.parseColor("#5A4630")
        canvas.drawPath(path, stroke)
    }

    private fun drawTube(canvas: Canvas, rpm: Float?) {
        val y0 = CARD_H + 16f
        // Its heading and the exact engine speed.
        letters.textAlign = Paint.Align.LEFT; letters.textSize = 14f; letters.color = textInk; letters.letterSpacing = 0.14f
        canvas.drawText("ENGINE · RPM ×1000", 2f, y0 + 14f, letters)
        val hot = rpm != null && rpm >= warnAt
        mono.textAlign = Paint.Align.RIGHT; mono.textSize = 24f
        val rpmText = rpm?.let { ((it / 10f).roundToInt() * 10).toString() } ?: "----"
        if (lit) glowText(canvas, rpmText, W - 2f, y0 + 16f, if (hot) red else rpmInk, if (hot) red else NIXIE_GLOW)
        else { mono.color = if (hot) red else rpmInk; canvas.drawText(rpmText, W - 2f, y0 + 16f, mono) }

        // The glass tube: dark inside, the redline hatched, filled to the engine speed.
        val t = y0 + 24f; val b = t + 26f
        rect.set(2f, t, W - 2f, b)
        fill.color = tubeTrack; canvas.drawRoundRect(rect, 13f, 13f, fill)
        canvas.save()
        path.reset(); path.addRoundRect(rect, 13f, 13f, Path.Direction.CW); canvas.clipPath(path)
        val redX = 2f + (W - 4f) * frac(warnAt, 0f, rpmMax)
        stroke.color = ColorUtils.setAlphaComponent(red, 90); stroke.strokeWidth = 4f; stroke.strokeCap = Paint.Cap.BUTT
        var x = redX - 30f
        canvas.save(); canvas.clipRect(redX, t, W, b)
        while (x < W + 30f) { canvas.drawLine(x, b, x + 26f, t, stroke); x += 8f }
        canvas.restore()
        stroke.strokeCap = Paint.Cap.ROUND
        val f = frac(rpm, 0f, rpmMax)
        if (f > 0.004f) {
            rect.set(5f, t + 3f, 5f + (W - 10f) * f, b - 3f)
            if (lit) {
                // A soft teal light in the glass round the fill.
                fill.color = ColorUtils.setAlphaComponent(teal, 46)
                canvas.drawRoundRect(rect.left - 2f, rect.top - 2f, rect.right + 2f, rect.bottom + 2f, 12f, 12f, fill)
            }
            fill.color = Color.BLACK // opaque, so the gradient shows at full strength
            fill.shader = LinearGradient(5f, 0f, W - 5f, 0f, intArrayOf(teal, LIME, orange, red), floatArrayOf(0f, 0.55f, 0.85f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, 10f, 10f, fill)
            fill.shader = null
        }
        // The glass's highlight.
        fill.color = ColorUtils.setAlphaComponent(Color.WHITE, 46)
        rect.set(12f, t + 3f, W - 12f, t + 8f); canvas.drawRoundRect(rect, 3f, 3f, fill)
        canvas.restore()
        rect.set(2f, t, W - 2f, b)
        stroke.strokeWidth = 2f; stroke.color = bezel; canvas.drawRoundRect(rect, 13f, 13f, stroke)

        // The scale under it, in thousands.
        letters.textAlign = Paint.Align.CENTER; letters.textSize = 12f; letters.color = textDim; letters.letterSpacing = 0f
        val step = if (rpmMax > 10000f) 2 else 1
        var k = 0
        while (k * 1000 <= rpmMax) {
            val px = 8f + (W - 16f) * (k * 1000f / rpmMax)
            canvas.drawText(k.toString(), px, b + 16f, letters)
            k += step
        }
    }

    private companion object {
        const val W = 358f
        const val CARD_H = 236f
        const val H = 334f
        val NIXIE = Color.parseColor("#FFC48A")
        val NIXIE_GLOW = Color.parseColor("#FF8A3D")
        val LIME = Color.parseColor("#B9E86A")
    }
}

/** An Atomic gauges reading: a cream panel meter with a red needle, its name and the number under it. */
class AtomicMeterView(
    context: Context,
    private val name: String,
    private val unit: String,
    private val decimals: Int,
    private val min: Float,
    private val max: Float,
    private val warnAt: Float?,
) : View(context), WastelandSlot {
    private var value: Float? = null
    private var unsupported = false
    private val smooth = SmoothValue(tauMs = 160f, settle = if (decimals > 0) 0.01f else 0.05f)
    private val surface = context.themeColor(R.attr.obdSurface)
    private val outline = context.themeColor(R.attr.obdOutline)
    private val face = context.themeColor(R.attr.obdFace)
    private val faceInk = context.themeColor(R.attr.obdFaceInk)
    private val muted = context.themeColor(R.attr.obdTextSecondary)
    private val number = context.themeColor(R.attr.obdStripe1)
    private val red = context.themeColor(R.attr.obdDanger)
    private val redText = context.themeColor(R.attr.obdDangerText)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = context.atomicTypeface(); textAlign = Paint.Align.CENTER; letterSpacing = 0.15f; textSize = dp(11f) }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = context.monoTypeface(); textAlign = Paint.Align.CENTER; textSize = dp(18f) }
    private val scale = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = context.atomicTypeface(); textSize = 10f }
    private val rect = RectF()
    /** The ends of the scale: E and F for fuel, else the reading's range. */
    private val ends = if (unit == "%" && name.contains("fuel", ignoreCase = true)) "E" to "F"
        else String.format(Locale.US, "%.0f", min) to String.format(Locale.US, "%.0f", max)

    override var labelOverride: String? = null
        // The meters beside this one match its letter spacing, so they redraw too.
        set(v) { if (field != v) { field = v; siblings().forEach { it.invalidate() } } }

    /** The meters in the same row as this one, this one included. */
    private fun siblings(): List<AtomicMeterView> =
        (parent as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).mapNotNull { g.getChildAt(it) as? AtomicMeterView } }
            ?.takeIf { this in it } ?: listOf(this)

    private fun title() = (labelOverride ?: name).uppercase(Locale.getDefault())

    /** True when this meter's name doesn't fit at the normal letter spacing. */
    private fun needsTight(): Boolean {
        val keep = label.letterSpacing
        label.letterSpacing = 0.15f
        val tight = width > 0 && label.measureText(title()) > width - dp(12f)
        label.letterSpacing = keep
        return tight
    }

    init {
        contentDescription = name
    }

    override fun setUnsupported() {
        unsupported = true
        contentDescription = "$name not reported by this car"
        invalidate()
    }

    override fun setValue(v: Double?) {
        unsupported = false
        value = v?.toFloat()
        smooth.set(value)
        if (!isShown) smooth.snap()
        contentDescription = if (v == null) name else "$name ${String.format(Locale.US, "%.${decimals}f", v)} $unit"
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(122f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val moving = smooth.step()
        val w = width.toFloat(); val h = height.toFloat()
        // The meter's housing.
        rect.set(dp(1f), dp(1f), w - dp(1f), h - dp(1f))
        fill.color = surface; canvas.drawRoundRect(rect, dp(12f), dp(12f), fill)
        stroke.strokeWidth = dp(2f); stroke.color = outline; canvas.drawRoundRect(rect, dp(12f), dp(12f), stroke)
        // The cream face, darker towards the bottom.
        val pad = dp(6f)
        val faceH = dp(60f)
        rect.set(pad, pad, w - pad, pad + faceH)
        fill.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, face, ColorUtils.blendARGB(face, Color.parseColor("#B89B62"), 0.35f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, dp(8f), dp(8f), fill)
        fill.shader = null
        // The scale, needle and pivot, in the face's own units (100 by 56), fitted to its height.
        val u = minOf((w - 2 * pad) / 100f, faceH / 58f)
        canvas.save()
        canvas.translate(w / 2f - 50f * u, pad + faceH - 56f * u)
        canvas.scale(u, u)
        val cx = 50f; val cy = 52f; val r = 40f
        stroke.color = faceInk
        for (i in 0..10) {
            val a = -50f + i * 10f
            stroke.strokeWidth = if (i % 5 == 0) 1.8f else 1f
            val len = if (i % 5 == 0) 8f else 4f
            canvas.drawLine(polX(cx, r, a), polY(cy, r, a), polX(cx, r - len, a), polY(cy, r - len, a), stroke)
        }
        scale.color = ColorUtils.setAlphaComponent(faceInk, 210)
        scale.textAlign = Paint.Align.LEFT; canvas.drawText(ends.first, 8f, 54f, scale)
        scale.textAlign = Paint.Align.RIGHT; canvas.drawText(ends.second, 92f, 54f, scale)
        val v = value?.let { smooth.shown }
        val f = if (unsupported) 0f else frac(v, min, max)
        // Not reported: no needle, so it never seems to point at a value (an empty tank, say).
        if (!unsupported) {
            stroke.color = red; stroke.strokeWidth = 2f
            val a = -50f + 100f * f
            canvas.drawLine(cx, cy, polX(cx, r - 2f, a), polY(cy, r - 2f, a), stroke)
        }
        fill.color = faceInk; canvas.drawCircle(cx, cy, 4f, fill)
        canvas.restore()
        // Its name and number.
        label.color = muted
        val title = title()
        // A long name (THROTTLE BODY) closes its letter spacing up before it's cut short, and the
        // meters beside it close up with it so the row's names match.
        val tight = siblings().any { it.needsTight() }
        label.letterSpacing = if (tight) 0.04f else 0.15f
        canvas.drawText(fitText(label, title, w - dp(12f)), w / 2f, pad + faceH + dp(18f), label)
        val hot = v != null && warnAt != null && v >= warnAt
        valuePaint.color = if (unsupported) muted else if (hot) redText else number
        val text = when {
            unsupported -> "N/A"
            v == null -> "— $unit"
            else -> "${String.format(Locale.US, "%.${decimals}f", v)} $unit"
        }
        valuePaint.textSize = dp(18f)
        while (valuePaint.measureText(text) > w - dp(12f) && valuePaint.textSize > dp(11f)) valuePaint.textSize -= dp(1f)
        canvas.drawText(text, w / 2f, pad + faceH + dp(42f), valuePaint)
        keepAnimating(moving)
    }
}

/**
 * The Field units' main display: a rugged wrist-computer's screen in its casing, with screws in
 * the corners and ribbed grips down the sides, and scan lines across the glass.
 *
 * Field unit ([mk2] false): the speed inside a ring of segments that light up with the engine
 * speed, and four readings in the screen's corners. Field unit Mk II: a needle speed dial with the
 * engine speed as segments inside its scale, then the readings as a list with level bars and a
 * status (OK, HIGH, or N/A when the car doesn't report it).
 *
 * The readings are added with [addSlot], in the order they're shown.
 */
class FieldScreenView(context: Context, private val mk2: Boolean) : View(context), WastelandDash {
    override var rpmMax = 8000f
        set(v) { field = v; invalidate() }
    override var warnAt = 6500f
        set(v) { field = v; invalidate() }
    override var speedUnit = "km/h"
        set(v) { field = v; invalidate() }
    override var top: Float? = null
        set(v) { if (field != v) { field = v; invalidate() } }
    override var maxSize = Int.MAX_VALUE
        set(value) { if (field != value) { field = value; requestLayout() } }

    private var speed: Float? = null
    private var rpm: Float? = null
    private val smoothSpeed = SmoothValue(tauMs = 140f, settle = 0.05f)
    private val smoothRpm = SmoothValue(tauMs = 110f, settle = 2f)
    private val slots = mutableListOf<Slot>()
    private val lit = context.themeBool(R.attr.obdGlow)
    private val screen = context.themeColor(R.attr.obdScreen)
    private val screenEdge = context.themeColor(R.attr.obdScreenEdge)
    private val ink = context.themeColor(R.attr.obdScreenInk)
    private val dim = context.themeColor(R.attr.obdScreenDim)
    private val faint = context.themeColor(R.attr.obdScreenFaint)
    private val casing = context.themeColor(R.attr.obdBezel)
    private val casingLight = context.themeColor(R.attr.obdBezelLight)
    private val screw = context.themeColor(R.attr.obdFace)
    private val red = context.themeColor(R.attr.obdDanger)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = context.monoTypeface() }
    private val rect = RectF()
    private val path = Path()
    private val H = if (mk2) 402f else 386f
    /** Sideways: the screen is wide ([cw] units across) and [WIDE_H] tall, see [onMeasure]. */
    private var wide = false
    private var cw = W
    private var hh = H
    private val dotted = android.graphics.DashPathEffect(floatArrayOf(2f, 4f), 0f)

    /** A reading on the screen. */
    private inner class Slot(
        val name: String, val unit: String, val decimals: Int, val min: Float, val max: Float, val warnAt: Float?,
    ) : WastelandSlot {
        var value: Float? = null
        var unsupported = false
        val smooth = SmoothValue(tauMs = 120f, settle = if (decimals > 0) 0.01f else 0.05f)
        override var labelOverride: String? = null
            set(v) { if (field != v) { field = v; invalidate() } }
        override fun setValue(v: Double?) {
            unsupported = false
            value = v?.toFloat()
            smooth.set(value)
            if (!isShown) smooth.snap()
            describe(); invalidate()
        }
        override fun setUnsupported() { unsupported = true; describe(); invalidate() }
        fun shown() = value?.let { smooth.shown }
        fun hot() = shown()?.let { warnAt != null && it >= warnAt } ?: false
        /** OK or HIGH only for a reading with a warning level; one without can't be checked. */
        // Not reported: the value already says N/A, so the status stays blank.
        fun status() = when { unsupported -> ""; value == null -> "--"; hot() -> "HIGH"; warnAt != null -> "OK"; else -> "" }
        fun text() = when {
            unsupported -> "N/A"
            value == null -> "--"
            else -> String.format(Locale.US, "%.${decimals}f", shown())
        }
        fun spoken() = when {
            unsupported -> "$name not reported by this car"
            value == null -> name
            else -> "$name ${String.format(Locale.US, "%.${decimals}f", value)} $unit"
        }
    }

    /** Adds a reading to the screen and returns it, to be given its values. */
    fun addSlot(name: String, unit: String, decimals: Int, min: Float, max: Float, warnAt: Float?): WastelandSlot =
        Slot(name, unit, decimals, min, max, warnAt).also { slots += it; describe() }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        describe()
    }

    private fun describe() {
        contentDescription = (listOf("Speed ${speed?.roundToInt() ?: "unknown"} $speedUnit, engine ${rpm?.roundToInt() ?: "unknown"} rpm") +
            slots.map { it.spoken() }).joinToString(". ")
    }

    override fun set(speed: Float?, rpm: Float?) {
        this.speed = speed
        this.rpm = rpm
        smoothSpeed.set(speed); smoothRpm.set(rpm)
        if (!isShown) { smoothSpeed.snap(); smoothRpm.snap() }
        describe()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val natural = (w.coerceAtMost(dp(420f).toInt()) * H / W).toInt()
        // Sideways the height is short: rather than shrink the whole unit (and its text), the
        // screen goes wide and lays its readings out across it.
        wide = natural > maxSize
        setMeasuredDimension(w, if (wide) maxSize else natural)
    }

    override fun onDraw(canvas: Canvas) {
        var moving = smoothSpeed.step() or smoothRpm.step()
        slots.forEach { moving = it.smooth.step() or moving }
        val speed = this.speed?.let { smoothSpeed.shown }
        val rpm = this.rpm?.let { smoothRpm.shown }
        val u: Float
        if (wide) {
            hh = WIDE_H
            u = minOf(height / WIDE_H, width / WIDE_MIN_W)
            cw = minOf(width / u, WIDE_MAX_W)
        } else {
            hh = H; cw = W; u = height / H
        }
        canvas.save()
        canvas.translate((width - cw * u) / 2f, (height - hh * u) / 2f)
        canvas.scale(u, u)
        drawCasing(canvas)
        // The screen's content, clipped to the glass.
        canvas.save()
        rect.set(SCREEN, SCREEN, cw - SCREEN, hh - SCREEN)
        path.reset(); path.addRoundRect(rect, 18f, 18f, Path.Direction.CW)
        canvas.clipPath(path)
        if (mk2 && wide) drawMk2Wide(canvas, speed, rpm) else if (mk2) drawMk2(canvas, speed, rpm) else drawRing(canvas, speed, rpm)
        drawGlass(canvas)
        canvas.restore()
        canvas.restore()
        keepAnimating(moving)
    }

    private fun glow(p: Paint, colour: Int = ink) {
        if (lit) p.setShadowLayer(6f, 0f, 0f, ColorUtils.setAlphaComponent(colour, 170)) else p.clearShadowLayer()
    }

    private fun drawCasing(canvas: Canvas) {
        rect.set(0f, 0f, cw, hh)
        fill.shader = LinearGradient(0f, 0f, cw * 0.35f, hh, intArrayOf(casingLight, casing, ColorUtils.blendARGB(casing, Color.BLACK, 0.22f)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, 26f, 26f, fill)
        fill.shader = null
        // A highlight along the top edge and a shadow along the bottom, like moulded plastic.
        stroke.strokeWidth = 2f; stroke.color = ColorUtils.setAlphaComponent(Color.WHITE, 30)
        canvas.drawLine(26f, 1.5f, cw - 26f, 1.5f, stroke)
        stroke.color = ColorUtils.setAlphaComponent(Color.BLACK, 110)
        canvas.drawLine(26f, hh - 1.5f, cw - 26f, hh - 1.5f, stroke)
        // Ribbed grips down both sides.
        for (x in listOf(3f, cw - 9f)) {
            var y = 40f
            while (y < hh - 40f) {
                fill.color = ColorUtils.blendARGB(casing, Color.BLACK, 0.45f); canvas.drawRect(x, y, x + 6f, y + 3f, fill)
                fill.color = ColorUtils.blendARGB(casingLight, Color.WHITE, 0.06f); canvas.drawRect(x, y + 3f, x + 6f, y + 6f, fill)
                y += 6f
            }
        }
        // Four screws.
        for ((sx, sy) in listOf(11f to 11f, cw - 11f to 11f, 11f to hh - 11f, cw - 11f to hh - 11f)) {
            fill.shader = RadialGradient(sx - 1.5f, sy - 1.5f, 6f, ColorUtils.blendARGB(screw, Color.WHITE, 0.35f), ColorUtils.blendARGB(screw, Color.BLACK, 0.45f), Shader.TileMode.CLAMP)
            canvas.drawCircle(sx, sy, 5f, fill)
            fill.shader = null
            stroke.strokeWidth = 1.6f; stroke.color = ColorUtils.blendARGB(screw, Color.BLACK, 0.7f)
            canvas.save(); canvas.rotate(35f, sx, sy); canvas.drawLine(sx - 3.2f, sy, sx + 3.2f, sy, stroke); canvas.restore()
        }
        // The screen: a dark (or, by day, pale) glass with a black rim.
        rect.set(SCREEN, SCREEN, cw - SCREEN, hh - SCREEN)
        fill.shader = RadialGradient(cw / 2f, hh * 0.45f, maxOf(cw, hh) * 0.62f, screen, screenEdge, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, 18f, 18f, fill)
        fill.shader = null
        stroke.strokeWidth = 2f; stroke.color = Color.parseColor("#57594A")
        rect.inset(-2f, -2f); canvas.drawRoundRect(rect, 20f, 20f, stroke)
        stroke.strokeWidth = 3f; stroke.color = Color.parseColor("#0A0A06")
        rect.inset(3.5f, 3.5f); canvas.drawRoundRect(rect, 17f, 17f, stroke)
    }

    /** Scan lines and a soft reflection, over everything on the screen. */
    private fun drawGlass(canvas: Canvas) {
        fill.color = ColorUtils.setAlphaComponent(if (lit) Color.BLACK else Color.parseColor("#3C2800"), if (lit) 50 else 14)
        var y = SCREEN
        while (y < hh - SCREEN) { canvas.drawRect(SCREEN, y, cw - SCREEN, y + 1f, fill); y += 3f }
        fill.shader = RadialGradient(cw * 0.2f, hh * 0.05f, cw * 0.45f, ColorUtils.setAlphaComponent(Color.WHITE, if (lit) 18 else 40), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRect(SCREEN, SCREEN, cw - SCREEN, hh - SCREEN, fill)
        fill.shader = null
    }

    /** A row of [n] segments from [x] to [x2], lit to [f]. */
    private fun segments(canvas: Canvas, x: Float, x2: Float, y: Float, h: Float, n: Int, f: Float, on: Int) {
        val gap = 3f
        val sw = (x2 - x - gap * (n - 1)) / n
        val litCount = (f * n).roundToInt()
        for (i in 0 until n) {
            fill.color = if (i < litCount) on else faint
            if (i < litCount) glow(fill, on) else fill.clearShadowLayer()
            canvas.drawRect(x + i * (sw + gap), y, x + i * (sw + gap) + sw, y + h, fill)
        }
        fill.clearShadowLayer()
    }

    // ---------- Field unit: the segment ring and four corner readings ----------

    private fun drawRing(canvas: Canvas, speed: Float?, rpm: Float?) {
        val left = SCREEN + 12f; val right = cw - SCREEN - 12f
        val areaTop = SCREEN + 12f; val areaH = if (wide) hh - 2 * SCREEN - 24f else 300f
        val cx = cw / 2f; val cy = areaTop + areaH / 2f
        // The ring is drawn in a 200-unit box, 196 across. Sideways it fits the height, and keeps
        // 8 units clear of the corner readings' level bars (which end barW in from the sides).
        val barW = if (wide) 80f else 96f
        val k = if (!wide) 196f / 200f else {
            val dx = cx - left - barW; val dy = areaH / 2f - 52f
            minOf(areaH / 196f, (kotlin.math.sqrt(dx * dx + dy * dy) - 8f) / 96f)
        }
        // 28 segments round 270°, lit with the engine speed; red from the redline.
        val f = frac(rpm, 0f, rpmMax)
        for (i in 0 until RING_SEGS) {
            val a = -135f + (i + 0.5f) * 270f / RING_SEGS
            val at = (i + 0.5f) / RING_SEGS
            val on = rpm != null && f > 0.003f && at <= f + 0.5f / RING_SEGS
            val colour = if (at * rpmMax >= warnAt) red else ink
            canvas.save(); canvas.rotate(a, cx, cy)
            rect.set(cx - 3.5f * k, cy - 96f * k, cx + 3.5f * k, cy - 79f * k)
            fill.color = if (on) colour else faint
            if (on) glow(fill, colour)
            canvas.drawRoundRect(rect, 1f, 1f, fill)
            fill.clearShadowLayer()
            canvas.restore()
        }
        // The dotted inner ring and the scale's ends (0 and the top, in thousands).
        stroke.color = ColorUtils.setAlphaComponent(dim, 128); stroke.strokeWidth = 1f
        stroke.pathEffect = dotted
        canvas.drawCircle(cx, cy, 74f * k, stroke)
        stroke.pathEffect = null
        mono.textSize = 12f; mono.color = dim; mono.clearShadowLayer()
        // Their digits stand 9 units tall: sideways they keep 4 clear of the engine speed above (see below).
        val endBase = if (wide) maxOf(polY(cy, 70f * k, 135f) + 14f, cy + 40f + 4f + 9f) else polY(cy, 70f * k, 135f) + 14f
        mono.textAlign = Paint.Align.LEFT
        canvas.drawText("0", polX(cx, 70f * k, -135f) + 4f, endBase, mono)
        mono.textAlign = Paint.Align.RIGHT
        canvas.drawText((rpmMax / 1000f).roundToInt().toString(), polX(cx, 70f * k, 135f) - 4f, endBase, mono)
        // The speed in the middle, with its unit above and the exact engine speed below.
        mono.textAlign = Paint.Align.CENTER
        mono.textSize = 12f; mono.color = dim; mono.letterSpacing = 0.18f
        canvas.drawText(speedUnit.uppercase(Locale.US), cx, cy - 40f, mono)
        mono.letterSpacing = 0f
        mono.textSize = 70f; mono.color = ink; glow(mono)
        canvas.drawText(speed?.roundToInt()?.toString() ?: "--", cx, cy + 22f, mono)
        val hot = rpm != null && rpm >= warnAt
        // Sideways the ring is smaller, so its 0 and top number come up under the engine speed:
        // the engine speed moves up and they move down, at least 4 units clear of each other.
        val rpmBase = if (wide) cy + 40f else cy + 48f
        mono.textSize = 15f; mono.color = if (hot) red else ink; glow(mono, if (hot) red else ink)
        val r = rpm?.let { ((it / 10f).roundToInt() * 10).toString() } ?: "----"
        mono.textAlign = Paint.Align.RIGHT
        canvas.drawText(r, cx + 14f, rpmBase, mono)
        mono.clearShadowLayer(); mono.textAlign = Paint.Align.LEFT; mono.textSize = 12f; mono.color = dim
        canvas.drawText(" RPM", cx + 14f, rpmBase, mono)
        // The four readings in the corners.
        slots.take(4).forEachIndexed { i, s ->
            val onLeft = i % 2 == 0
            val atTop = i < 2
            val x = if (onLeft) left else right
            val y = if (atTop) areaTop + 2f else areaTop + areaH - 50f
            corner(canvas, s, x, y, onLeft, barW)
        }
        // The drive's top speed in a box under the ring (sideways, in the ring's open bottom).
        top?.let {
            val text = "TOP ${it.roundToInt()} ${speedUnit.uppercase(Locale.US)}"
            mono.textSize = 13f; mono.textAlign = Paint.Align.LEFT; mono.color = ink; glow(mono)
            val tw = mono.measureText(text)
            // Sideways: in the ring's open bottom, 4 units or more under the scale's 0 and top number.
            val y = if (wide) maxOf(cy + 70f * k, endBase + 5f) else areaTop + areaH + 8f
            val boxLeft = if (wide) cx - (tw + 12f) / 2f else left
            canvas.drawText(text, boxLeft + 6f, y + 17f, mono)
            mono.clearShadowLayer()
            stroke.color = dim; stroke.strokeWidth = 1f
            rect.set(boxLeft, y, boxLeft + tw + 12f, y + 24f); canvas.drawRect(rect, stroke)
        }
    }

    private fun corner(canvas: Canvas, s: Slot, x: Float, y: Float, onLeft: Boolean, w: Float) {
        val hot = s.hot()
        // The name, and HIGH after it in the danger colour when the reading is past its warning level:
        // on the amber screen the danger orange alone is too close to the normal ink to tell apart.
        mono.textAlign = Paint.Align.LEFT
        mono.textSize = 12f; mono.color = dim; mono.letterSpacing = 0.08f; mono.clearShadowLayer()
        val flag = if (hot) "  HIGH" else ""
        val flagW = if (hot) mono.measureText(flag) else 0f
        val name = fitText(mono, (s.labelOverride ?: s.name).uppercase(Locale.getDefault()), w + 20f - flagW)
        val nameX = if (onLeft) x else x - mono.measureText(name) - flagW
        canvas.drawText(name, nameX, y + 11f, mono)
        if (hot) { mono.color = red; canvas.drawText(flag, nameX + mono.measureText(name), y + 11f, mono) }
        mono.letterSpacing = 0f
        val c = if (hot) red else ink
        val value = s.text()
        val unit = if (s.unsupported) "" else " " + s.unit
        mono.textSize = 22f; mono.color = if (s.unsupported) dim else c
        val vw = mono.measureText(value)
        mono.textSize = 14f
        val uw = mono.measureText(unit)
        val start = if (onLeft) x else x - vw - uw
        mono.textAlign = Paint.Align.LEFT
        mono.textSize = 22f; if (!s.unsupported) glow(mono, c)
        canvas.drawText(value, start, y + 36f, mono)
        mono.clearShadowLayer()
        mono.textSize = 14f
        canvas.drawText(unit, start + vw, y + 36f, mono)
        val f = if (s.unsupported) 0f else frac(s.shown(), s.min, s.max)
        val bx = if (onLeft) x else x - w
        segments(canvas, bx, bx + w, y + 42f, 8f, 8, f, c)
    }

    // ---------- Field unit Mk II: the needle dial and the readings list ----------

    private fun drawMk2(canvas: Canvas, speed: Float?, rpm: Float?) {
        val left = SCREEN + 12f; val right = cw - SCREEN - 12f
        val cx = cw / 2f; val cy = SCREEN + 12f + 128f; val r = 112f
        val max = speedScale(speedUnit)
        // The scale: a fine arc, ticks every 10 (5 for mph) and a number every 40 (20 for mph).
        stroke.color = dim; stroke.strokeWidth = 1.5f
        rect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(rect, -90f - 120f, 240f, false, stroke)
        val minor = if (max > 200f) 10 else 5
        val labelEvery = if (max > 200f) 40 else 20
        stroke.color = ink
        glow(stroke)
        mono.textAlign = Paint.Align.CENTER; mono.textSize = 14f; mono.color = ink
        var v = 0
        while (v <= max) {
            val a = -120f + v / max * 240f
            val major = v % labelEvery == 0
            stroke.strokeWidth = if (major) 2.2f else 1.2f
            canvas.drawLine(polX(cx, r - 3f, a), polY(cy, r - 3f, a), polX(cx, r - if (major) 14f else 7f, a), polY(cy, r - if (major) 14f else 7f, a), stroke)
            if (major) { glow(mono); canvas.drawText(v.toString(), polX(cx, r - 28f, a), polY(cy, r - 28f, a) + 5f, mono) }
            v += minor
        }
        stroke.clearShadowLayer(); mono.clearShadowLayer()
        // The engine speed: 24 segments inside the scale, red from the redline.
        val f = frac(rpm, 0f, rpmMax)
        for (i in 0 until MK2_SEGS) {
            val a = -120f + (i + 0.5f) * 240f / MK2_SEGS
            val at = (i + 0.5f) / MK2_SEGS
            val on = rpm != null && f > 0.003f && at <= f + 0.5f / MK2_SEGS
            val colour = if (at * rpmMax >= warnAt) red else ink
            canvas.save(); canvas.rotate(a, cx, cy)
            fill.color = if (on) colour else faint
            if (on) glow(fill, colour)
            canvas.drawRect(cx - 3f, cy - r + 40f, cx + 3f, cy - r + 50f, fill)
            fill.clearShadowLayer()
            canvas.restore()
        }
        // The needle and its hub.
        canvas.save()
        canvas.rotate(-120f + 240f * frac(speed, 0f, max), cx, cy)
        stroke.color = ink; stroke.strokeWidth = 3f; glow(stroke)
        canvas.drawLine(cx, cy + 10f, cx, cy - r + 6f, stroke)
        stroke.clearShadowLayer()
        canvas.restore()
        fill.color = screenEdge; canvas.drawCircle(cx, cy, 6f, fill)
        stroke.color = ink; stroke.strokeWidth = 2f; canvas.drawCircle(cx, cy, 6f, stroke)
        // The speed under the hub, and its unit with the exact engine speed.
        mono.textAlign = Paint.Align.CENTER; mono.textSize = 51f; mono.color = ink; glow(mono)
        canvas.drawText(speed?.roundToInt()?.toString() ?: "--", cx, cy + 66f, mono)
        mono.clearShadowLayer()
        val hot = rpm != null && rpm >= warnAt
        mono.textSize = 13f; mono.letterSpacing = 0.14f; mono.color = if (hot) red else dim
        canvas.drawText("${speedUnit.uppercase(Locale.US)} · ${rpm?.let { ((it / 10f).roundToInt() * 10).toString() } ?: "----"} RPM", cx, cy + 86f, mono)
        mono.letterSpacing = 0f
        // The drive's top speed.
        var y = SCREEN + 12f + 228f
        top?.let {
            mono.textAlign = Paint.Align.LEFT; mono.textSize = 12f; mono.color = dim
            canvas.drawText("TOP ${it.roundToInt()}", left, y + 10f, mono)
        }
        y += 18f
        // The readings: name, level bar, number and unit, status.
        // All four names share one size: the size the longest needs to fit (THROTTLE BODY steps
        // them down, to 12 at the least, before a name is cut short).
        val shown = slots.take(4)
        mono.textSize = 15f
        val longest = shown.maxOfOrNull { mono.measureText((it.labelOverride ?: it.name).uppercase(Locale.getDefault())) } ?: 0f
        val nameSize = if (longest > 92f) maxOf(12f, floor(15f * 92f / longest * 2f) / 2f) else 15f
        for (s in shown) {
            val hot2 = s.hot()
            val c = if (hot2) red else ink
            val name = (s.labelOverride ?: s.name).uppercase(Locale.getDefault())
            mono.textSize = nameSize; mono.textAlign = Paint.Align.LEFT; mono.color = c; glow(mono, c)
            canvas.drawText(fitText(mono, name, 92f), left, y + 16f, mono)
            mono.textSize = 15f
            mono.textAlign = Paint.Align.RIGHT
            val value = s.text() + if (s.unsupported) "" else " " + s.unit
            mono.color = if (s.unsupported) dim else c
            if (s.unsupported) mono.clearShadowLayer()
            canvas.drawText(value, right - 40f, y + 16f, mono)
            mono.clearShadowLayer()
            mono.color = if (hot2) red else dim
            canvas.drawText(s.status(), right, y + 16f, mono)
            val barL = left + 96f; val barR = right - 112f
            if (barR > barL + 20f) segments(canvas, barL, barR, y + 6f, 8f, 14, if (s.unsupported) 0f else frac(s.shown(), s.min, s.max), c)
            y += 24f
        }
    }

    /**
     * Field unit Mk II sideways: the needle dial on the left half of the wide screen and the
     * readings on the right, each on two lines (name and status, then level bar and number).
     */
    private fun drawMk2Wide(canvas: Canvas, speed: Float?, rpm: Float?) {
        val top0 = SCREEN + 10f; val bottom = hh - SCREEN - 10f
        val half = cw / 2f
        // The dial: as big as the left half allows, with room under it for the speed and engine speed.
        val r = minOf((half - SCREEN - 14f) / 2f, (bottom - top0 - 22f) / 1.62f)
        val cx = SCREEN + 10f + r
        val cy = top0 + r + ((bottom - top0) - (1.62f * r + 22f)) / 2f
        val g = r / 112f
        val max = speedScale(speedUnit)
        stroke.color = dim; stroke.strokeWidth = 1.5f
        rect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(rect, -90f - 120f, 240f, false, stroke)
        val minor = if (max > 200f) 10 else 5
        val labelEvery = if (max > 200f) 40 else 20
        stroke.color = ink
        glow(stroke)
        mono.textAlign = Paint.Align.CENTER; mono.textSize = 13f; mono.color = ink
        var v = 0
        while (v <= max) {
            val a = -120f + v / max * 240f
            val major = v % labelEvery == 0
            stroke.strokeWidth = if (major) 2.2f else 1.2f
            canvas.drawLine(polX(cx, r - 3f, a), polY(cy, r - 3f, a), polX(cx, r - if (major) 12f else 6f, a), polY(cy, r - if (major) 12f else 6f, a), stroke)
            if (major) { glow(mono); canvas.drawText(v.toString(), polX(cx, r - 24f, a), polY(cy, r - 24f, a) + 4.5f, mono) }
            v += minor
        }
        stroke.clearShadowLayer(); mono.clearShadowLayer()
        val f = frac(rpm, 0f, rpmMax)
        for (i in 0 until MK2_SEGS) {
            val a = -120f + (i + 0.5f) * 240f / MK2_SEGS
            val at = (i + 0.5f) / MK2_SEGS
            val on = rpm != null && f > 0.003f && at <= f + 0.5f / MK2_SEGS
            val colour = if (at * rpmMax >= warnAt) red else ink
            canvas.save(); canvas.rotate(a, cx, cy)
            fill.color = if (on) colour else faint
            if (on) glow(fill, colour)
            canvas.drawRect(cx - 2.5f, cy - r + 36f, cx + 2.5f, cy - r + 44f, fill)
            fill.clearShadowLayer()
            canvas.restore()
        }
        canvas.save()
        canvas.rotate(-120f + 240f * frac(speed, 0f, max), cx, cy)
        stroke.color = ink; stroke.strokeWidth = 3f; glow(stroke)
        canvas.drawLine(cx, cy + 8f, cx, cy - r + 6f, stroke)
        stroke.clearShadowLayer()
        canvas.restore()
        fill.color = screenEdge; canvas.drawCircle(cx, cy, 5f, fill)
        stroke.color = ink; stroke.strokeWidth = 2f; canvas.drawCircle(cx, cy, 5f, stroke)
        mono.textAlign = Paint.Align.CENTER; mono.textSize = 51f * g; mono.color = ink; glow(mono)
        canvas.drawText(speed?.roundToInt()?.toString() ?: "--", cx, cy + 0.62f * r, mono)
        mono.clearShadowLayer()
        val hot = rpm != null && rpm >= warnAt
        mono.textSize = 13f; mono.letterSpacing = 0.1f; mono.color = if (hot) red else dim
        canvas.drawText("${speedUnit.uppercase(Locale.US)} · ${rpm?.let { ((it / 10f).roundToInt() * 10).toString() } ?: "----"} RPM", cx, cy + 0.62f * r + 18f, mono)
        mono.letterSpacing = 0f

        // The readings on the right half.
        val left = half + 8f; val right = cw - SCREEN - 12f
        val w = right - left
        var y = top0
        top?.let {
            mono.textAlign = Paint.Align.LEFT; mono.textSize = 12f; mono.color = dim
            canvas.drawText("TOP ${it.roundToInt()}", left, y + 11f, mono)
        }
        y += 20f
        for (s in slots.take(4)) {
            val hot2 = s.hot()
            val c = if (hot2) red else ink
            mono.textSize = 13f; mono.textAlign = Paint.Align.RIGHT; mono.color = if (hot2) red else dim
            val status = s.status()
            canvas.drawText(status, right, y + 13f, mono)
            val statusW = if (status.isEmpty()) 0f else mono.measureText(status) + 8f
            mono.textAlign = Paint.Align.LEFT; mono.color = c; glow(mono, c)
            canvas.drawText(fitText(mono, (s.labelOverride ?: s.name).uppercase(Locale.getDefault()), w - statusW), left, y + 13f, mono)
            mono.textSize = 14f; mono.textAlign = Paint.Align.RIGHT
            val value = s.text() + if (s.unsupported) "" else " " + s.unit
            mono.color = if (s.unsupported) dim else c
            if (s.unsupported) mono.clearShadowLayer()
            canvas.drawText(value, right, y + 31f, mono)
            mono.clearShadowLayer()
            val barR = right - mono.measureText(value) - 8f
            if (barR > left + 24f) segments(canvas, left, barR, y + 23f, 8f, 10, if (s.unsupported) 0f else frac(s.shown(), s.min, s.max), c)
            y += 38f
        }
    }

    private companion object {
        const val W = 360f
        const val WIDE_H = 230f
        const val WIDE_MIN_W = 340f
        const val WIDE_MAX_W = 560f
        const val SCREEN = 14f
        const val RING_SEGS = 28
        const val MK2_SEGS = 24
    }
}
