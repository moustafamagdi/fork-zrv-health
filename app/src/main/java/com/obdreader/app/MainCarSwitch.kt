package com.obdreader.app

import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.obdreader.app.obd.CarProfiles
import com.obdreader.app.session.CarGarage
import com.obdreader.app.session.ObdSession
import com.obdreader.app.ui.themeColor
import com.obdreader.app.ui.uiTypeface

// Your cars: the car button in the top bar, beside the style button. It opens a sheet listing the
// user's cars; tapping one switches to it, and the app takes that car's own settings (see
// CarProfiles). Add a car and Edit cars (nickname, remove) are at the bottom of the sheet.

/** The car button's number and description, and the line under the status saying which car is chosen. */
internal fun MainActivity.updateCarSwitch() {
    val garage = CarProfiles.load(prefs.all)
    val cars = garage.cars.size
    val current = garage.current
    val button = findViewById<View>(R.id.carSwitchButton) ?: return
    button.contentDescription = current?.title?.let { getString(R.string.your_cars_chosen, it) } ?: getString(R.string.your_cars)
    findViewById<TextView>(R.id.carCount)?.apply {
        visibility = if (cars >= 2) View.VISIBLE else View.GONE
        text = cars.toString()
        background = GradientDrawable().apply { cornerRadius = dp(8f); setColor(themeColor(R.attr.obdAccent)) }
    }
    // Only for two or more cars: with one car the home screen stays as it was.
    findViewById<TextView>(R.id.carLine)?.apply {
        val title = current?.title
        visibility = if (cars >= 2 && title != null) View.VISIBLE else View.GONE
        text = title?.let { getString(R.string.car_line, it, current.adapter ?: getString(R.string.car_no_adapter)) }.orEmpty()
    }
}

/**
 * The top bar's clock draws AM/PM at 60 % size, as phone clocks do, so the app name, the time and
 * the car and style buttons fit on one line. The 24-hour clock is left as it is.
 */
internal fun MainActivity.shrinkClockAmPm() {
    val clock = findViewById<android.widget.TextClock>(R.id.dashClock) ?: return
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "hm")
    val at = pattern.indexOf('a')
    if (at < 0) return
    var start = at
    var end = at
    while (end < pattern.length && pattern[end] == 'a') end++
    // The space next to it shrinks too ("12:47 AM", and "AM 12:47" in some languages).
    if (start > 0 && pattern[start - 1].isWhitespace()) start--
    else if (end < pattern.length && pattern[end].isWhitespace()) end++
    clock.format12Hour = android.text.SpannableString(pattern).apply {
        setSpan(android.text.style.RelativeSizeSpan(0.6f), start, end, android.text.Spanned.SPAN_INCLUSIVE_INCLUSIVE)
    }
}

/** The car button: the list of cars, or straight to the car sheet while there are none. */
internal fun MainActivity.showCarSwitcher() {
    val garage = CarGarage.load(prefs)
    if (garage.cars.isEmpty()) { showCarPicker(); return }
    choiceSheet(getString(R.string.your_cars)) { body, sheet ->
        sheetNote(body, getString(R.string.your_cars_note))
        if (prefs.contains(CarGarage.UNASSIGNED)) {
            val current = garage.current
            sheetNote(body, com.obdreader.app.session.AppLanguage.t(
                "سجلات وقود وصيانة سابقة غير مرتبطة بسيارة. اختر سيارة بلا سجلات لربطها.",
                "Earlier fuel and service records are unassigned. Select a car without records to attach them."))
            if (current != null && CarProfiles.OWNERSHIP.none { prefs.contains(it) }) {
                val name = current.title ?: getString(R.string.car_unnamed)
                sheetButtons(body, com.obdreader.app.session.AppLanguage.t("ربط السجلات بـ $name", "Assign records to $name") to {
                    CarGarage.assignLegacy(prefs, current.id)
                    sheet.dismiss()
                    recreate()
                })
            }
        }
        garage.cars.forEach { car ->
            carRow(body, car, chosen = car.id == garage.active) {
                sheet.dismiss()
                if (car.id != garage.active) switchCar(car.id, car.title ?: getString(R.string.car_unnamed))
            }
        }
        sheetButtons(body,
            getString(R.string.cars_edit) to { sheet.dismiss(); showEditCars() },
            getString(R.string.car_add) to { sheet.dismiss(); addCar() },
        )
    }
}

/** One car in the list: a car tile, its name with its adapter underneath, and a tick on the chosen one. */
private fun MainActivity.carRow(body: LinearLayout, car: CarProfiles.Profile, chosen: Boolean, onClick: () -> Unit) {
    val name = car.title ?: getString(R.string.car_unnamed)
    val adapter = car.adapter ?: getString(R.string.car_no_adapter)
    body.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        if (chosen) background = sheetPanel()
        val p = dp(10f).toInt(); setPadding(p, p, p, p)
        minimumHeight = dp(60f).toInt()
        isClickable = true; isFocusable = true
        contentDescription = "$name, $adapter"
        isSelected = chosen
        addView(ImageView(this@carRow).apply {
            setImageResource(R.drawable.ic_car)
            imageTintList = android.content.res.ColorStateList.valueOf(themeColor(if (chosen) R.attr.obdAccent else R.attr.obdTextSecondary))
            background = GradientDrawable().apply { cornerRadius = dp(4f); setColor(themeColor(R.attr.obdSurfaceHigh)) }
            val ip = dp(10f).toInt(); setPadding(ip, ip, ip, ip)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(44f).toInt(), dp(44f).toInt()))
        addView(LinearLayout(this@carRow).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f).toInt(), 0, dp(8f).toInt(), 0)
            addView(TextView(this@carRow).apply {
                text = name; setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); typeface = uiTypeface(600)
                setTextColor(themeColor(R.attr.obdTextPrimary)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(TextView(this@carRow).apply {
                text = if (car.nickname != null && car.car != null) "${car.car!!.label} · $adapter" else adapter
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(themeColor(R.attr.obdTextSecondary)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(ImageView(this@carRow).apply {
            setImageResource(R.drawable.ic_check)
            imageTintList = android.content.res.ColorStateList.valueOf(themeColor(R.attr.obdAccent))
            visibility = if (chosen) View.VISIBLE else View.INVISIBLE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(24f).toInt(), dp(24f).toInt()))
        setOnClickListener { onClick() }
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f).toInt() })
}

/**
 * Runs [action] once the app isn't connected: while it is, asks first, since the settings about to
 * change (adapter, protocol, readings) belong to the car it's talking to.
 */
private fun MainActivity.whenDisconnected(target: String?, action: () -> Unit) {
    if (!ObdSession.isActive) { action(); return }
    val now = CarProfiles.load(prefs.all).current?.title ?: getString(R.string.car_unnamed)
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.car_switch_disconnect_title)
        .setMessage(if (target != null) getString(R.string.car_switch_disconnect, now, target) else getString(R.string.car_add_disconnect, now))
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.car_switch_disconnect_ok) { _, _ -> disconnect(); action() }
        .show()
}

/** Switches to car [id] and rebuilds the screen from its settings. */
private fun MainActivity.switchCar(id: String, name: String) = whenDisconnected(name) {
    CarGarage.switchTo(prefs, id)
    toast(getString(R.string.car_switched, name))
    com.obdreader.app.widget.ObdWidget.refresh(this)
    recreate()
}

/**
 * Add a car: starts an empty car and opens the car sheet for it. Saving keeps it (and the screen
 * is rebuilt for it); closing the sheet without saving goes back to the car that was chosen.
 */
private fun MainActivity.addCar() {
    val garage = CarGarage.load(prefs)
    if (!garage.canAdd) { toast(getString(R.string.cars_full, CarProfiles.MAX)); return }
    whenDisconnected(null) {
        val from = garage.active
        if (!CarGarage.addCar(prefs)) return@whenDisconnected
        val added = prefs.getString(CarProfiles.ACTIVE, null)
        showCarPicker(
            onDone = { com.obdreader.app.widget.ObdWidget.refresh(this); recreate() },
            onCancel = {
                if (from != null) CarGarage.switchTo(prefs, from)
                if (added != null) CarGarage.remove(prefs, added)
                updateCarSetting()
                applyRedline()
            },
        )
    }
}

/** Edit cars: each car, tapped for its nickname or to remove it. */
private fun MainActivity.showEditCars() {
    val garage = CarGarage.load(prefs)
    choiceSheet(getString(R.string.cars_edit)) { body, sheet ->
        garage.cars.forEach { car ->
            carRow(body, car, chosen = car.id == garage.active) { sheet.dismiss(); showEditCar(car) }
        }
    }
}

private fun MainActivity.showEditCar(car: CarProfiles.Profile) {
    val name = car.title ?: getString(R.string.car_unnamed)
    choiceSheet(name) { body, sheet ->
        car.car?.let { if (car.nickname != null) sheetNote(body, it.label) }
        sheetStackedButtons(body,
            listOf(getString(R.string.car_rename) to { sheet.dismiss(); renameCar(car) }),
            danger = getString(R.string.car_remove) to { sheet.dismiss(); removeCar(car, name) },
        )
    }
}

private fun MainActivity.renameCar(car: CarProfiles.Profile) {
    val input = TextInputEditText(this).apply {
        setText(car.nickname.orEmpty())
        filters = arrayOf(InputFilter.LengthFilter(CarProfiles.MAX_NICKNAME))
        setSingleLine()
    }
    val layout = TextInputLayout(this).apply {
        hint = getString(R.string.car_rename_hint)
        addView(input)
        val p = dp(24f).toInt(); setPadding(p, dp(8f).toInt(), p, 0)
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.car_rename)
        .setView(layout)
        .setNegativeButton(android.R.string.cancel, null)
        .setNeutralButton(R.string.car_rename_clear) { _, _ -> CarGarage.rename(prefs, car.id, null); updateCarSwitch() }
        .setPositiveButton(R.string.save) { _, _ -> CarGarage.rename(prefs, car.id, input.text?.toString()); updateCarSwitch() }
        .show()
}

private fun MainActivity.removeCar(car: CarProfiles.Profile, name: String) {
    val chosen = car.id == prefs.getString(CarProfiles.ACTIVE, null)
    MaterialAlertDialogBuilder(this)
        .setTitle(getString(R.string.car_remove_title, name))
        .setMessage(R.string.car_remove_body)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.car_remove) { _, _ ->
            if (!chosen) { CarGarage.remove(prefs, car.id); updateCarSwitch(); return@setPositiveButton }
            // Removing the chosen car switches to another one, so the screen is rebuilt.
            whenDisconnected(name) {
                CarGarage.remove(prefs, car.id)
                com.obdreader.app.widget.ObdWidget.refresh(this)
                recreate()
            }
        }
        .show()
}
