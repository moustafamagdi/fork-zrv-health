package com.obdreader.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.ContextThemeWrapper
import android.view.View
import com.obdreader.app.R

/** A small picture of a style for the picker, drawn with that style's own colours. */
class ThemeSwatchView(context: Context, theme: AppThemes.AppTheme) : View(context) {

    private val t = ContextThemeWrapper(context, theme.style)
    private val layout = t.dashLayout()
    private val bg = t.themeColor(R.attr.obdBg)
    private val haze = t.themeColor(R.attr.obdHazeCentre)
    private val glow = t.themeBool(R.attr.obdGlow)
    private val s1 = t.themeColor(R.attr.obdStripe1)
    private val s2 = t.themeColor(R.attr.obdStripe2)
    private val kerb = t.themeBool(R.attr.obdKerb)
    private val roundel = t.themeColor(R.attr.obdRoundel)
    private val ink = t.themeColor(R.attr.obdRoundelInk)
    private val fg = t.themeColor(R.attr.obdTextPrimary)
    private val display = t.displayTypeface()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val u = w / 72f
        rect.set(0f, 0f, w, h)
        paint.shader = if (layout == DashLayout.COCKPIT) RadialGradient(w / 2, h * 0.3f, w * 0.8f, haze, bg, Shader.TileMode.CLAMP) else null
        paint.color = bg
        canvas.drawRoundRect(rect, 4 * u, 4 * u, paint)
        paint.shader = null
        when (layout) {
            DashLayout.LIVERY -> {
                canvas.save()
                canvas.clipRect(rect)
                canvas.skew(0f, -0.21f)
                if (kerb) {
                    for (i in 0 until 6) { paint.color = if (i % 2 == 0) s1 else s2; canvas.drawRect(i * 14 * u, 18 * u, (i + 1) * 14 * u, 27 * u, paint) }
                } else {
                    paint.color = s1; canvas.drawRect(0f, 18 * u, w, 27 * u, paint)
                    paint.color = s2; canvas.drawRect(0f, 30 * u, w, 34 * u, paint)
                }
                canvas.restore()
                paint.color = roundel
                canvas.drawCircle(50 * u, 34 * u, 13 * u, paint)
                text.typeface = display; text.textSize = 13 * u; text.color = ink
                canvas.drawText("42", 50 * u, 39 * u, text)
            }
            DashLayout.TELEMETRY -> {
                val leds = intArrayOf(Color.parseColor("#34D17A"), Color.parseColor("#FFB000"), Color.parseColor("#FF3B30"))
                for (i in 0 until 9) { paint.color = leds[i / 3]; canvas.drawRoundRect(RectF((6 + i * 6.8f) * u, 7 * u, (11 + i * 6.8f) * u, 11 * u), u, u, paint) }
                text.typeface = display; text.textSize = 15 * u; text.color = fg; text.textAlign = Paint.Align.LEFT
                canvas.drawText("3420", 7 * u, 31 * u, text)
                text.textAlign = Paint.Align.CENTER
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.6f * u
                paint.color = Channels.RPM
                canvas.drawLines(floatArrayOf(6f, 46f, 16f, 40f, 16f, 40f, 24f, 43f, 24f, 43f, 34f, 33f, 34f, 33f, 44f, 38f, 44f, 38f, 54f, 30f, 54f, 30f, 66f, 35f).map { it * u }.toFloatArray(), paint)
                paint.color = Channels.SPEED
                canvas.drawLines(floatArrayOf(6f, 49f, 18f, 46f, 18f, 46f, 30f, 47f, 30f, 47f, 42f, 42f, 42f, 42f, 54f, 44f, 54f, 44f, 66f, 41f).map { it * u }.toFloatArray(), paint)
                paint.style = Paint.Style.FILL
            }
            DashLayout.COCKPIT -> {
                val ring = RectF(17 * u, 10 * u, 55 * u, 48 * u)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 3 * u; paint.strokeCap = Paint.Cap.ROUND
                paint.color = androidx.core.graphics.ColorUtils.setAlphaComponent(fg, 30)
                canvas.drawArc(ring, 140f, 260f, false, paint)
                paint.color = Color.BLACK; paint.shader = LinearGradient(17 * u, 0f, 55 * u, 0f, s1, s2, Shader.TileMode.CLAMP)
                canvas.drawArc(ring, 140f, 160f, false, paint)
                paint.shader = null; paint.style = Paint.Style.FILL; paint.strokeCap = Paint.Cap.BUTT
                text.typeface = t.uiTypeface(300); text.textSize = 14 * u; text.color = fg
                canvas.drawText("87", 36 * u, 34 * u, text)
            }
            DashLayout.RETRO -> {
                // A stepped teal bar graph over glowing digits.
                for (i in 0 until 10) {
                    val x = (7 + i * 6f) * u
                    val top = (16 - i * 0.9f) * u
                    paint.color = if (i < 6) s1 else if (i < 8) androidx.core.graphics.ColorUtils.setAlphaComponent(fg, 50) else androidx.core.graphics.ColorUtils.setAlphaComponent(fg, 30)
                    canvas.drawRect(x, top, x + 4.4f * u, 20 * u, paint)
                }
                text.typeface = display; text.textSize = 22 * u; text.textAlign = Paint.Align.LEFT
                text.color = androidx.core.graphics.ColorUtils.setAlphaComponent(fg, 40); canvas.drawText("88", 8 * u, 46 * u, text)
                text.color = s1; if (glow) text.setShadowLayer(4 * u, 0f, 0f, s1); canvas.drawText("80", 8 * u, 46 * u, text); text.clearShadowLayer()
                text.textSize = 9 * u; text.color = s2; text.textAlign = Paint.Align.RIGHT
                canvas.drawText("2880", 66 * u, 46 * u, text)
                text.textAlign = Paint.Align.CENTER
            }
            DashLayout.RALLY -> {
                // A black board with hazard stripes, the number huge.
                paint.color = roundel; rect.set(5 * u, 8 * u, 67 * u, 34 * u); canvas.drawRoundRect(rect, 2 * u, 2 * u, paint)
                canvas.save(); canvas.clipRect(54 * u, 8 * u, 67 * u, 34 * u)
                paint.color = s1
                for (i in 0 until 5) { val x = (50 + i * 6) * u; canvas.drawPath(android.graphics.Path().apply { moveTo(x, 8 * u); lineTo(x + 3 * u, 8 * u); lineTo(x - 10 * u, 34 * u); lineTo(x - 13 * u, 34 * u); close() }, paint) }
                canvas.restore()
                text.typeface = display; text.textSize = 13 * u; text.color = ink; text.textAlign = Paint.Align.LEFT
                canvas.drawText("2,880", 8 * u, 27 * u, text)
                paint.color = s1; rect.set(40 * u, 38 * u, 67 * u, 50 * u); canvas.drawRoundRect(rect, 2 * u, 2 * u, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.4f * u; paint.color = s2
                rect.set(5.7f * u, 38.7f * u, 35.3f * u, 49.3f * u); canvas.drawRoundRect(rect, 2 * u, 2 * u, paint)
                paint.style = Paint.Style.FILL
                text.textAlign = Paint.Align.CENTER
            }
            DashLayout.HAIRLINE -> {
                // Fine ticks round a thin number.
                val cx = 36 * u; val cy = 30 * u; val r = 20 * u
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 0.6f * u
                for (i in 0..16) {
                    val a = Math.toRadians(225.0 - 270.0 * i / 16)
                    val len = if (i % 2 == 0) 3.4f * u else 1.8f * u
                    paint.color = if (i >= 14) Color.parseColor("#FF453A") else if (i % 2 == 0) fg else androidx.core.graphics.ColorUtils.setAlphaComponent(fg, 120)
                    canvas.drawLine(cx + r * Math.cos(a).toFloat(), cy - r * Math.sin(a).toFloat(), cx + (r - len) * Math.cos(a).toFloat(), cy - (r - len) * Math.sin(a).toFloat(), paint)
                }
                val a = Math.toRadians(225.0 - 270.0 * 0.4)
                paint.color = s1; paint.strokeWidth = 1.2f * u
                canvas.drawLine(cx + (r - 8 * u) * Math.cos(a).toFloat(), cy - (r - 8 * u) * Math.sin(a).toFloat(), cx + (r + u) * Math.cos(a).toFloat(), cy - (r + u) * Math.sin(a).toFloat(), paint)
                paint.style = Paint.Style.FILL
                text.typeface = t.uiTypeface(300); text.textSize = 14 * u; text.color = fg
                canvas.drawText("80", cx, cy + 5 * u, text)
            }
            DashLayout.CYBERPUNK -> {
                // A climbing neon rev bar over split-colour digits.
                for (i in 0 until 9) {
                    val x = (7 + i * 6.6f) * u
                    val top = (17 - i * 1.1f) * u
                    paint.color = if (i < 6) androidx.core.graphics.ColorUtils.blendARGB(s2, s1, i / 5f) else androidx.core.graphics.ColorUtils.setAlphaComponent(fg, 40)
                    canvas.drawRect(x, top, x + 5 * u, 19 * u, paint)
                }
                text.typeface = display; text.textSize = 17 * u
                text.color = s1; canvas.drawText("88", 35 * u, 42 * u, text)
                text.color = s2; canvas.drawText("88", 37 * u, 42 * u, text)
                text.color = fg; canvas.drawText("88", 36 * u, 42 * u, text)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = u; paint.color = s2
                canvas.drawLine(6 * u, 49 * u, 30 * u, 49 * u, paint)
                paint.color = s1
                canvas.drawLine(42 * u, 49 * u, 66 * u, 49 * u, paint)
                paint.style = Paint.Style.FILL
            }
            DashLayout.ATOMIC -> {
                // A cream dial with an orange needle over a starburst.
                val sc = t.themeColor(R.attr.obdScreen); val dial = t.themeColor(R.attr.obdScreenInk)
                paint.color = sc; rect.set(5 * u, 5 * u, 67 * u, 49 * u); canvas.drawRoundRect(rect, 6 * u, 6 * u, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.4f * u; paint.color = dial
                rect.set(16 * u, 10 * u, 56 * u, 50 * u); canvas.drawArc(rect, 150f, 240f, false, paint)
                paint.strokeWidth = 0.7f * u; paint.color = androidx.core.graphics.ColorUtils.setAlphaComponent(s1, 140)
                for (k in 0 until 8) { val a = Math.toRadians(k * 45.0); canvas.drawLine(36 * u, 30 * u, (36 + 9 * Math.cos(a)).toFloat() * u, (30 + 9 * Math.sin(a)).toFloat() * u, paint) }
                paint.strokeWidth = 1.6f * u; paint.color = s2; paint.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(36 * u, 30 * u, 45 * u, 15 * u, paint)
                paint.style = Paint.Style.FILL; paint.strokeCap = Paint.Cap.BUTT
                paint.color = dial; canvas.drawCircle(36 * u, 30 * u, 2.4f * u, paint)
            }
            DashLayout.FIELD, DashLayout.FIELD2 -> {
                // A screen in a casing, with its ring of segments or its needle dial.
                val sc = t.themeColor(R.attr.obdScreenEdge); val inkC = t.themeColor(R.attr.obdScreenInk); val faintC = t.themeColor(R.attr.obdScreenFaint)
                paint.color = t.themeColor(R.attr.obdBezelLight); rect.set(3 * u, 3 * u, 69 * u, 51 * u); canvas.drawRoundRect(rect, 7 * u, 7 * u, paint)
                paint.color = sc; rect.set(8 * u, 7 * u, 64 * u, 47 * u); canvas.drawRoundRect(rect, 5 * u, 5 * u, paint)
                for (k in 0 until 13) {
                    paint.color = if (k < 7) inkC else faintC
                    canvas.save(); canvas.rotate((k * 22.5f) - 135f, 36 * u, 27 * u)
                    canvas.drawRect(35.2f * u, 10 * u, 36.8f * u, 14 * u, paint)
                    canvas.restore()
                }
                text.typeface = t.monoTypeface(); text.textSize = 12 * u; text.color = inkC
                canvas.drawText("94", 36 * u, 32 * u, text)
            }
        }
    }
}
