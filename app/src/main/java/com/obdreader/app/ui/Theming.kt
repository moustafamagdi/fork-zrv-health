package com.obdreader.app.ui

import android.content.Context
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.FontRes
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.shape.ShapeAppearanceModel
import com.obdreader.app.R
import kotlin.math.tan

/** Reads the current app theme's design tokens (see res/values/attrs.xml). */

fun Context.themeColor(@AttrRes attr: Int): Int {
    val tv = TypedValue()
    theme.resolveAttribute(attr, tv, true)
    return tv.data
}

fun Context.themeDimen(@AttrRes attr: Int): Float {
    val tv = TypedValue()
    if (!theme.resolveAttribute(attr, tv, true)) return 0f
    return tv.getDimension(resources.displayMetrics)
}

fun Context.themeFloat(@AttrRes attr: Int, fallback: Float): Float {
    val tv = TypedValue()
    return if (theme.resolveAttribute(attr, tv, true) && tv.type == TypedValue.TYPE_FLOAT) tv.float else fallback
}

fun Context.themeInt(@AttrRes attr: Int, fallback: Int): Int {
    val tv = TypedValue()
    return if (theme.resolveAttribute(attr, tv, true)) tv.data else fallback
}

fun Context.themeBool(@AttrRes attr: Int): Boolean {
    val tv = TypedValue()
    return theme.resolveAttribute(attr, tv, true) && tv.data != 0
}

/** The dashboard this theme uses. */
enum class DashLayout { LIVERY, TELEMETRY, COCKPIT, CYBERPUNK, RETRO, RALLY, HAIRLINE, ATOMIC, FIELD, FIELD2 }

fun Context.dashLayout(): DashLayout = when (themeInt(R.attr.obdLayout, 0)) {
    1 -> DashLayout.TELEMETRY
    2 -> DashLayout.COCKPIT
    3 -> DashLayout.CYBERPUNK
    4 -> DashLayout.RETRO
    5 -> DashLayout.RALLY
    6 -> DashLayout.HAIRLINE
    7 -> DashLayout.ATOMIC
    8 -> DashLayout.FIELD
    9 -> DashLayout.FIELD2
    else -> DashLayout.LIVERY
}

/** How far panels and buttons lean, in degrees. */
fun Context.skewDegrees(): Float = themeFloat(R.attr.obdSkew, 12f)

private fun Context.font(@FontRes res: Int, fallback: Typeface): Typeface =
    try {
        ResourcesCompat.getFont(this, res) ?: fallback
    } catch (e: Exception) {
        fallback
    }

/** Arabic has no glyphs in the bundled Latin display fonts; forcing them makes Android
 *  synthesise an italic fallback whose first (rightmost, RTL) letters clip at the edge.
 *  In Arabic use the system bold font, which shapes and measures Arabic correctly. */
fun Context.isArabicUi(): Boolean = com.obdreader.app.session.AppLanguage.isArabic(this)

/** The theme's font for big numbers and headings (wide black italic, condensed or light). */
fun Context.displayTypeface(): Typeface {
    if (isArabicUi()) return Typeface.DEFAULT_BOLD
    val tv = TypedValue()
    val res = if (theme.resolveAttribute(R.attr.obdDisplayFont, tv, true)) tv.resourceId else 0
    return if (res != 0) font(res, Typeface.DEFAULT_BOLD) else font(R.font.archivo_expanded_black_italic, Typeface.DEFAULT_BOLD)
}

/** A seven-segment LCD font for Retro digital's numbers: every digit, "-" and the blank "!" are the same width, and "." takes none. */
fun Context.lcdTypeface(): Typeface = font(R.font.dseg7_classic_bold_italic, Typeface.MONOSPACE)

/** The theme's heading font (obdTitleFont). */
fun Context.titleTypeface(): Typeface {
    if (isArabicUi()) return Typeface.DEFAULT_BOLD
    val tv = TypedValue()
    val res = if (theme.resolveAttribute(R.attr.obdTitleFont, tv, true)) tv.resourceId else 0
    return if (res != 0) font(res, Typeface.DEFAULT_BOLD) else displayTypeface()
}

/**
 * Gives every view tagged @string/tag_title_font the theme's heading font. Android doesn't
 * reliably resolve a font set through a theme attribute (?attr/obdTitleFont) in XML, which
 * left titles in the plain body font, so it's applied here as well.
 */
fun android.view.View.applyTitleFonts() {
    val tag = context.getString(R.string.tag_title_font)
    val face = context.titleTypeface()
    val arabic = context.isArabicUi()
    fun walk(v: android.view.View) {
        if (v is android.widget.TextView) {
            if (arabic) {
                // Bundled Latin fonts have no Arabic glyphs; the synthesised fallback
                // clips the first (rightmost) letters and letter-spacing breaks joining.
                val bold = (v.typeface?.style ?: 0) and Typeface.BOLD != 0 || v.tag == tag
                v.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                v.letterSpacing = 0f
                v.includeFontPadding = true
                if (v.tag == tag && v.getTag(R.id.rtl_pad_applied) == null) {
                    val extra = (6 * v.resources.displayMetrics.density).toInt()
                    v.setPaddingRelative(v.paddingStart + extra, v.paddingTop, v.paddingEnd, v.paddingBottom)
                    v.setTag(R.id.rtl_pad_applied, true)
                }
            } else if (v.tag == tag) v.typeface = face
        }
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
    }
    walk(this)
}

/** Archivo at a normal width, for labels and body text. */
fun Context.uiTypeface(weight: Int = 400): Typeface = if (isArabicUi()) {
    if (weight >= 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
} else when {
    weight >= 600 -> font(R.font.archivo_semibold, Typeface.DEFAULT_BOLD)
    weight >= 500 -> font(R.font.archivo_medium, Typeface.DEFAULT)
    weight <= 300 -> font(R.font.archivo_light, Typeface.DEFAULT)
    else -> font(R.font.archivo_regular, Typeface.DEFAULT)
}

/** The theme's card shape, for Material views built in code. */
fun Context.themeShape(): ShapeAppearanceModel {
    val tv = TypedValue()
    val style = if (theme.resolveAttribute(R.attr.obdShapeAppearance, tv, true)) tv.resourceId else 0
    return if (style != 0) ShapeAppearanceModel.builder(this, style, 0).build()
    else ShapeAppearanceModel.builder().setAllCornerSizes(themeDimen(R.attr.obdCardRadius)).build()
}

/**
 * The outline of a panel: a parallelogram leaning right by [skewDeg] (like a livery decal),
 * or a rounded rectangle when the theme doesn't lean.
 */
fun Path.panel(r: RectF, skewDeg: Float, radius: Float) {
    reset()
    if (skewDeg == 0f) {
        addRoundRect(r, radius, radius, Path.Direction.CW)
        return
    }
    val o = tan(Math.toRadians(skewDeg.toDouble())).toFloat() * r.height()
    moveTo(r.left + o, r.top)
    lineTo(r.right, r.top)
    lineTo(r.right - o, r.bottom)
    lineTo(r.left, r.bottom)
    close()
}

/** Horizontal lean of a panel's top edge relative to its bottom edge, in pixels. */
fun skewOffset(skewDeg: Float, height: Float): Float = tan(Math.toRadians(skewDeg.toDouble())).toFloat() * height
