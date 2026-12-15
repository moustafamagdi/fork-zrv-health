package com.obdreader.app

import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.drawToBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.obdreader.app.MainActivity.Companion.PREF_THEME
import com.obdreader.app.MainActivity.Companion.fadeFrom
import com.obdreader.app.MainActivity.Companion.reopenAppearance
import com.obdreader.app.session.AppPrefs
import com.obdreader.app.ui.AppThemes
import com.obdreader.app.ui.ThemeSwatchView
import com.obdreader.app.ui.themeColor
import com.obdreader.app.ui.themeShape
import com.obdreader.app.ui.uiTypeface
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Styles, and day and night.
// Split out of MainActivity to keep it a readable size. These are MainActivity's own functions,
// unchanged apart from being written as extensions, so they run on the activity exactly as before.

/** Small pictures of each look's dashboard for the Style sheet, taken from the test tour. Looks without one use [ThemeSwatchView]. */
private val THUMBS = mapOf(
    "asphalt" to R.drawable.thumb_asphalt, "endurance" to R.drawable.thumb_endurance, "kerb" to R.drawable.thumb_kerb,
    "pitlane" to R.drawable.thumb_pitlane, "drift" to R.drawable.thumb_drift, "apex" to R.drawable.thumb_apex,
    "british" to R.drawable.thumb_british, "telemetry" to R.drawable.thumb_telemetry, "telemetry_day" to R.drawable.thumb_telemetry_day,
    "cockpit" to R.drawable.thumb_cockpit, "cockpit_day" to R.drawable.thumb_cockpit_day, "cyberpunk" to R.drawable.thumb_cyberpunk,
    "cyberpunk_day" to R.drawable.thumb_cyberpunk_day, "retro" to R.drawable.thumb_retro, "retro_day" to R.drawable.thumb_retro_day,
    "rally" to R.drawable.thumb_rally, "rally_night" to R.drawable.thumb_rally_night, "hairline" to R.drawable.thumb_hairline,
    "hairline_day" to R.drawable.thumb_hairline_day, "atomic" to R.drawable.thumb_atomic,
    "fieldunit" to R.drawable.thumb_fieldunit, "fieldunit2" to R.drawable.thumb_fieldunit2,
)

/**
 * The Style sheet: one row per layout, each with a picture, and the chosen layout's colours
 * (its liveries, or its day and night looks) as chips under it.
 */
internal fun MainActivity.showThemePicker() {
    val sheet = BottomSheetDialog(this)
    val mode = com.obdreader.app.ui.StyleClock.mode(prefs)
    val auto = mode != com.obdreader.app.obd.DayNight.Mode.OFF
    // With day and night switching on, the list sets the day or the night style; it starts on the one showing now.
    var slot = when {
        !auto -> PREF_THEME
        com.obdreader.app.ui.StyleClock.isNight(this) -> AppPrefs.STYLE_NIGHT
        else -> AppPrefs.STYLE_DAY
    }
    fun selectedId() = AppThemes.byId(prefs.getString(slot, null) ?: prefs.getString(PREF_THEME, null)).id
    val pad = dp(20f).toInt()
    val list = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, dp(8f).toInt(), pad, dp(28f).toInt())
    }
    val scroll = androidx.core.widget.NestedScrollView(this).apply { addView(list) }
    list.addView(TextView(this).apply {
        setText(R.string.appearance)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        setTextColor(themeColor(R.attr.obdTextPrimary))
        typeface = uiTypeface(600)
    })
    list.addView(TextView(this).apply {
        setText(R.string.appearance_subtitle)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(themeColor(R.attr.obdTextSecondary))
        setPadding(0, dp(4f).toInt(), 0, dp(4f).toInt())
    })

    // Day and night: off, or switching between two styles.
    sheetRow(list, getString(R.string.day_night_title), mode.label) { sheet.dismiss(); showDayNight() }
    val groups = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    var render: () -> Unit = {}
    if (auto) {
        list.addView(TextView(this).apply {
            text = dayNightNow(mode); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setLineSpacing(0f, 1.15f)
            setTextColor(themeColor(R.attr.obdTextSecondary)); setPadding(dp(2f).toInt(), dp(8f).toInt(), 0, 0)
        })
        val toggle = MaterialButtonToggleGroup(this).apply { isSingleSelection = true; isSelectionRequired = true }
        val dayBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            id = View.generateViewId(); text = getString(R.string.day_style); setIconResource(R.drawable.ic_sun)
        }
        val nightBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            id = View.generateViewId(); text = getString(R.string.night_style); setIconResource(R.drawable.ic_moon)
        }
        toggle.addView(dayBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        toggle.addView(nightBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        toggle.check(if (slot == AppPrefs.STYLE_NIGHT) nightBtn.id else dayBtn.id)
        toggle.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            slot = if (id == nightBtn.id) AppPrefs.STYLE_NIGHT else AppPrefs.STYLE_DAY
            render()
        }
        list.addView(toggle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12f).toInt() })
    }
    list.addView(TextView(this).apply {
        setText(R.string.themes_layouts)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(themeColor(R.attr.obdTextPrimary))
        typeface = uiTypeface(600)
        setPadding(0, dp(16f).toInt(), 0, dp(4f).toInt())
    })
    list.addView(groups)

    // Saves a look. A new layout redraws the screen and opens the sheet again on it, to show its
    // colours; a colour closes the sheet, as a style always has. Setting the style that isn't
    // showing (day or night) changes nothing on screen, so the sheet stays and redraws.
    fun pick(theme: AppThemes.AppTheme, again: Boolean) {
        if (theme.id == selectedId()) { if (!again) sheet.dismiss(); return }
        reopenAppearance = again
        applyTheme(theme, slot)
        if (com.obdreader.app.ui.StyleClock.styleId(this) == shownStyle) { reopenAppearance = false; render() } else sheet.dismiss()
    }
    var chosenRow: View? = null
    render = {
        groups.removeAllViews()
        val chosen = AppThemes.byId(selectedId())
        val pair = if (auto) com.obdreader.app.ui.StyleClock.pair(prefs) else null
        for (layout in AppThemes.LAYOUTS) {
            val looks = AppThemes.ALL.filter { it.layout == layout.id }
            if (looks.isEmpty()) continue
            val on = chosen.layout == layout.id
            val shown = if (on) chosen else looks.first()
            val card = layoutCard(layout, looks, shown, on) {
                // A new layout starts on its own day or night look, to match the slot being set.
                pick(when (slot) {
                    AppPrefs.STYLE_DAY -> AppThemes.look(looks.first(), light = true)
                    AppPrefs.STYLE_NIGHT -> AppThemes.look(looks.first(), light = false)
                    else -> looks.first()
                }, again = looks.size > 1)
            }
            if (on && looks.size > 1) {
                // Rows of chips close together: each chip's 48dp touch area already spaces them.
                val chips = com.google.android.material.chip.ChipGroup(this).apply { setPadding(0, dp(4f).toInt(), 0, 0); chipSpacingVertical = dp(2f).toInt() }
                for (look in looks) chips.addView(lookChip(layout, look, look.id == chosen.id, pair) { pick(look, again = false) })
                (card.getChildAt(0) as LinearLayout).addView(chips)
            }
            groups.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10f).toInt()
            })
            if (on) chosenRow = card
        }
    }
    render()

    sheet.setContentView(scroll)
    sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    sheet.behavior.skipCollapsed = true
    sheet.show()
    // Opened again after a redraw: scroll so the chosen layout is in view.
    scroll.post { chosenRow?.let { row -> if (row.top + groups.top > scroll.height * 0.6f) scroll.scrollTo(0, groups.top + row.top - dp(96f).toInt()) } }
}

/** One layout's row in the Style sheet: picture, name, description and its colours as dots. */
private fun MainActivity.layoutCard(
    layout: AppThemes.Layout, looks: List<AppThemes.AppTheme>, shown: AppThemes.AppTheme, on: Boolean, onPick: () -> Unit,
): MaterialCardView {
    val body = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10f).toInt(), dp(10f).toInt(), dp(12f).toInt(), dp(10f).toInt())
    }
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    val thumb = THUMBS[shown.id]
    val picture: View = if (thumb != null) ImageView(this).apply {
        setImageResource(thumb); scaleType = ImageView.ScaleType.CENTER_CROP
        background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(8f) }
        clipToOutline = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    } else ThemeSwatchView(this, shown)
    row.addView(picture, LinearLayout.LayoutParams(dp(if (thumb != null) 54f else 72f).toInt(), dp(if (thumb != null) 72f else 54f).toInt()))
    val texts = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12f).toInt(), 0, dp(8f).toInt(), 0)
    }
    texts.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        addView(TextView(context).apply {
            text = layout.name; setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(themeColor(R.attr.obdTextPrimary)); typeface = uiTypeface(600)
        })
        if (layout.isNew) addView(TextView(context).apply {
            setText(R.string.themes_new); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); typeface = uiTypeface(700)
            setTextColor(themeColor(R.attr.obdOnAccent)); letterSpacing = 0.06f
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(4f); setColor(themeColor(R.attr.obdAccent)) }
            setPadding(dp(5f).toInt(), 0, dp(5f).toInt(), 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f).toInt() })
    })
    texts.addView(TextView(this).apply {
        text = layout.description; setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setLineSpacing(0f, 1.15f)
        setTextColor(themeColor(R.attr.obdTextSecondary))
    })
    texts.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(6f).toInt(), 0, 0)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        for (look in looks) addView(View(context).apply {
            background = SwatchDot(lookColours(look))
        }, LinearLayout.LayoutParams(dp(12f).toInt(), dp(12f).toInt()).apply { marginEnd = dp(5f).toInt() })
    })
    row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    row.addView(ImageView(this).apply {
        setImageResource(R.drawable.ic_check)
        imageTintList = ColorStateList.valueOf(themeColor(R.attr.obdAccent))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = if (on) View.VISIBLE else View.INVISIBLE
    }, LinearLayout.LayoutParams(dp(24f).toInt(), dp(24f).toInt()))
    body.addView(row)
    return MaterialCardView(this).apply {
        shapeAppearanceModel = themeShape()
        cardElevation = 0f
        setCardBackgroundColor(themeColor(R.attr.obdSurfaceHigh))
        strokeWidth = dp(if (on) 2f else 1f).toInt()
        strokeColor = themeColor(if (on) R.attr.obdAccent else R.attr.obdOutline)
        addView(body)
        // The whole row is one button, read out as its name and description; the chosen layout's row
        // isn't a button, so its colour chips stay separate buttons.
        if (on) {
            androidx.core.view.ViewCompat.setScreenReaderFocusable(row, true)
            androidx.core.view.ViewCompat.setStateDescription(row, getString(R.string.selected))
        } else setOnClickListener { onPick() }
    }
}

/** A look of the chosen layout: a livery by name, or the layout's day or night look, with a sun or moon on the ones day and night switch between. */
private fun MainActivity.lookChip(
    layout: AppThemes.Layout, look: AppThemes.AppTheme, checked: Boolean,
    pair: Pair<AppThemes.AppTheme, AppThemes.AppTheme>?, onPick: () -> Unit,
) = com.google.android.material.chip.Chip(this).apply {
    val name = if (layout.id == "livery") look.name else getString(if (look.light) R.string.look_day else R.string.look_night)
    text = name
    chipIcon = SwatchDot(lookColours(look))
    isChipIconVisible = true
    chipIconSize = dp(20f)
    isCheckable = false
    chipStrokeWidth = dp(if (checked) 2f else 1f)
    chipStrokeColor = ColorStateList.valueOf(themeColor(if (checked) R.attr.obdAccent else R.attr.obdOutline))
    val badge = when {
        pair == null -> null
        look.id == pair.first.id -> R.drawable.ic_sun
        look.id == pair.second.id -> R.drawable.ic_moon
        else -> null
    }
    if (badge != null) {
        closeIcon = androidx.core.content.ContextCompat.getDrawable(context, badge)
        isCloseIconVisible = true
        closeIconSize = dp(16f)
        closeIconTint = ColorStateList.valueOf(themeColor(R.attr.obdTextSecondary))
        setOnCloseIconClickListener { onPick() }
        closeIconContentDescription = null
    }
    contentDescription = name + when (badge) {
        R.drawable.ic_sun -> ". " + getString(R.string.day_style)
        R.drawable.ic_moon -> ". " + getString(R.string.night_style)
        else -> ""
    } + if (checked) ". " + getString(R.string.selected) else ""
    setOnClickListener { onPick() }
}

/** A look's page colour and its stripe colour, for its dot and chip. */
private fun MainActivity.lookColours(look: AppThemes.AppTheme): Pair<Int, Int> {
    val t = android.view.ContextThemeWrapper(this, look.style)
    return t.themeColor(R.attr.obdBg) to t.themeColor(R.attr.obdStripe1)
}

/** A round dot, half page colour and half stripe colour, with a faint ring so dark and light dots both show. */
private class SwatchDot(private val colours: Pair<Int, Int>) : android.graphics.drawable.Drawable() {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    override fun draw(canvas: android.graphics.Canvas) {
        val b = bounds
        val r = minOf(b.width(), b.height()) / 2f
        val cx = b.exactCenterX(); val cy = b.exactCenterY()
        val oval = android.graphics.RectF(cx - r, cy - r, cx + r, cy + r)
        paint.style = android.graphics.Paint.Style.FILL
        paint.color = colours.first; canvas.drawArc(oval, 135f, 180f, true, paint)
        paint.color = colours.second; canvas.drawArc(oval, -45f, 180f, true, paint)
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = r * 0.12f
        paint.color = 0x55888888
        canvas.drawCircle(cx, cy, r - paint.strokeWidth / 2, paint)
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}
/** Saves a style: the chosen one, or with switching on, the day or night one ([slot]). */
internal fun MainActivity.applyTheme(theme: AppThemes.AppTheme, slot: String = PREF_THEME) {
    val edit = prefs.edit().putString(slot, theme.id)
    var followed: AppThemes.AppTheme? = null
    if (slot != PREF_THEME) {
        // Day and night share one layout: a style in another layout takes the other slot along, to
        // that layout's own night or day look. The style picked is the one the layout comes from.
        val other = if (slot == AppPrefs.STYLE_NIGHT) AppPrefs.STYLE_DAY else AppPrefs.STYLE_NIGHT
        val was = com.obdreader.app.ui.StyleClock.pair(prefs).let { if (other == AppPrefs.STYLE_DAY) it.first else it.second }
        val now = if (was.layout == theme.layout) was else AppThemes.look(theme, light = other == AppPrefs.STYLE_DAY)
        edit.putString(other, now.id).putString(PREF_THEME, theme.id)
        if (now != was) followed = now
    }
    edit.apply()
    val note = followed?.let { getString(if (slot == AppPrefs.STYLE_DAY) R.string.night_style_follows else R.string.day_style_follows, it.name) }
    // Redraws every screen in the new style, if it's the one showing now. The car connection lives
    // outside this screen, so it carries on uninterrupted.
    if (com.obdreader.app.ui.StyleClock.styleId(this) != shownStyle) { note?.let { toast(it) }; switchStyle() }
    else toast(note ?: getString(if (slot == AppPrefs.STYLE_NIGHT) R.string.night_style_set else R.string.day_style_set, theme.name))
}
// ---------- Day and night styles ----------

/** Day and night: off, at sunset and sunrise, with the phone's dark mode, or by the light sensor. */
internal fun MainActivity.showDayNight() {
    val modes = com.obdreader.app.obd.DayNight.Mode.entries
    val current = com.obdreader.app.ui.StyleClock.mode(prefs)
    choiceSheet(getString(R.string.day_night_title)) { body, sheet ->
        sheetNote(body, getString(R.string.day_night_intro))
        sheetOptions(body, modes.map { it.label }, modes.indexOf(current)) { i ->
            sheet.dismiss()
            setDayNight(modes[i])
        }
        modes.drop(1).forEach { sheetNote(body, "${it.label}: ${it.help}") }
        if (getSystemService(android.hardware.SensorManager::class.java)?.getDefaultSensor(android.hardware.Sensor.TYPE_LIGHT) == null) {
            sheetNote(body, getString(R.string.day_night_no_sensor))
        }
        sheetNote(body, getString(R.string.day_night_privacy))
        sheetNote(body, getString(R.string.day_night_car))
    }
}
internal fun MainActivity.setDayNight(mode: com.obdreader.app.obd.DayNight.Mode) {
    val edit = prefs.edit().putString(AppPrefs.STYLE_AUTO, mode.key)
    val showing = AppThemes.byId(shownStyle)
    if (mode == com.obdreader.app.obd.DayNight.Mode.OFF) {
        // Off: keep the style showing now.
        edit.putString(PREF_THEME, showing.id)
    } else {
        // On: the style showing now keeps its layout. The day and night styles stay as they were if
        // they're in that layout, else they're its own day and night looks.
        val day = AppThemes.byId(prefs.getString(AppPrefs.STYLE_DAY, null)).takeIf { prefs.contains(AppPrefs.STYLE_DAY) && it.layout == showing.layout }
        val night = AppThemes.byId(prefs.getString(AppPrefs.STYLE_NIGHT, null)).takeIf { prefs.contains(AppPrefs.STYLE_NIGHT) && it.layout == showing.layout }
        edit.putString(PREF_THEME, showing.id)
        edit.putString(AppPrefs.STYLE_DAY, (day ?: AppThemes.look(showing, light = true)).id)
        edit.putString(AppPrefs.STYLE_NIGHT, (night ?: AppThemes.look(showing, light = false)).id)
    }
    edit.apply()
    restartStyleWatch()
    // Back to the Style sheet, to pick the day and night styles (after the redraw, if the style changes now).
    if (com.obdreader.app.ui.StyleClock.styleId(this) != shownStyle) { reopenAppearance = true; switchStyle() } else showThemePicker()
}
/** "Now: day style. Night style from 19:42." */
internal fun MainActivity.dayNightNow(mode: com.obdreader.app.obd.DayNight.Mode): String {
    val night = com.obdreader.app.ui.StyleClock.isNight(this)
    val now = getString(if (night) R.string.day_night_now_night else R.string.day_night_now_day)
    val time = android.text.format.DateFormat.getTimeFormat(this)
    return when (mode) {
        com.obdreader.app.obd.DayNight.Mode.SUN -> {
            val place = com.obdreader.app.ui.StyleClock.place(this)
            val next = com.obdreader.app.obd.DayNight.nextChange(System.currentTimeMillis(), place.latitude, place.longitude)
            now + (next?.let { " " + getString(if (night) R.string.day_night_next_day else R.string.day_night_next_night, time.format(java.util.Date(it))) } ?: "") +
                if (place.exact) "" else " " + getString(R.string.day_night_rough)
        }
        com.obdreader.app.obd.DayNight.Mode.PHONE -> now + " " + getString(if (night) R.string.day_night_phone_dark else R.string.day_night_phone_light)
        com.obdreader.app.obd.DayNight.Mode.LIGHT -> now + " " + getString(if (night) R.string.day_night_light_dark else R.string.day_night_light_bright)
        else -> ""
    }
}
/** While the screen is open: the light sensor (if that's the mode) and a check every few seconds for sunset, sunrise or the light. */
internal fun MainActivity.startStyleWatch() {
    stopStyleWatch()
    val mode = com.obdreader.app.ui.StyleClock.mode(prefs)
    if (mode == com.obdreader.app.obd.DayNight.Mode.LIGHT) {
        val sm = getSystemService(android.hardware.SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_LIGHT)
        if (sm != null && sensor != null) {
            val l = object : android.hardware.SensorEventListener {
                override fun onSensorChanged(e: android.hardware.SensorEvent) {
                    val lux = e.values.firstOrNull() ?: return
                    lastLux = lux
                    val before = com.obdreader.app.ui.StyleClock.light.isNight
                    if (com.obdreader.app.ui.StyleClock.light.feed(lux, android.os.SystemClock.elapsedRealtime()) != before) checkStyle()
                }
                override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
            }
            sm.registerListener(l, sensor, android.hardware.SensorManager.SENSOR_DELAY_NORMAL)
            lightListener = l
        }
    }
    styleWatch = lifecycleScope.launch {
        var tick = 0
        while (true) {
            lastLux?.let { lux ->
                val before = com.obdreader.app.ui.StyleClock.light.isNight
                if (com.obdreader.app.ui.StyleClock.light.feed(lux, android.os.SystemClock.elapsedRealtime()) != before) checkStyle()
            }
            // Every 30 s: has the sun set (or risen), or a switch waited for the screen to be left alone?
            if (tick++ % 6 == 0) checkStyle()
            delay(5_000)
        }
    }
}
internal fun MainActivity.stopStyleWatch() {
    styleWatch?.cancel(); styleWatch = null
    lightListener?.let { getSystemService(android.hardware.SensorManager::class.java)?.unregisterListener(it) }
    lightListener = null
    lastLux = null
}
internal fun MainActivity.restartStyleWatch() { if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) startStyleWatch() }
/**
 * Switches to the day or night style if it's time. It waits while the screen is in use (touched
 * in the last few seconds, a sheet or dialog open, or the floating window), so nothing changes
 * under a finger; the next check tries again.
 */
internal fun MainActivity.checkStyle() {
    val want = com.obdreader.app.ui.StyleClock.styleId(this)
    if (want == shownStyle) return
    if (isInPictureInPictureMode || !hasWindowFocus() || System.currentTimeMillis() - lastTouchMs < 8_000) return
    android.util.Log.i("OBD2Style", "day/night: $shownStyle -> $want")
    switchStyle()
}
/** Redraws the screen in the style that should show now, fading over from the old one (no flash). */
internal fun MainActivity.switchStyle() {
    fadeFrom = try { window.decorView.drawToBitmap() } catch (e: Exception) { null }
    com.obdreader.app.widget.ObdWidget.refresh(this)
    recreate()
}
/** After [switchStyle]: lays the old screen's picture over the new one and fades it out. */
internal fun MainActivity.fadeFromLastStyle() {
    val shot = fadeFrom ?: return
    fadeFrom = null
    val decor = window.decorView as? ViewGroup ?: return
    val cover = ImageView(this).apply {
        setImageBitmap(shot); scaleType = ImageView.ScaleType.FIT_XY
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    decor.addView(cover, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    cover.animate().alpha(0f).setStartDelay(120).setDuration(900).withEndAction { decor.removeView(cover) }.start()
}
