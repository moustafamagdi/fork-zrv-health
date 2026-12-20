package com.obdreader.app

import android.os.Build
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import com.google.android.material.chip.Chip
import com.obdreader.app.session.AppLanguage
import com.obdreader.app.ui.themeColor

// Card text + button layout (2.16.1): values first, details on demand, and every
// button row equal-height and aligned in both languages.

/** Normalise every button under [root]: same min height, padding, centred ≤2-line label.
 *  Buttons sharing a horizontal row stretch to the row height so they line up. */
internal fun MainActivity.normalizeButtons(root: View) {
    // Chip extends Button (via AppCompatCheckBox) but throws
    // UnsupportedOperationException from setMaxLines ("Chip does not support
    // multi-line text") — that was the actual 2.16.1 launch crash. Exclude it,
    // and guard each button so one odd widget can never abort the traversal.
    if (root is Button && root !is Chip && root.id != R.id.languageToggleButton) runCatching {
        root.minHeight = dp(56f).toInt()
        root.setPadding(dp(12f).toInt(), dp(8f).toInt(), dp(12f).toInt(), dp(8f).toInt())
        root.gravity = Gravity.CENTER
        root.textAlignment = View.TEXT_ALIGNMENT_CENTER
        root.maxLines = 2
        root.ellipsize = android.text.TextUtils.TruncateAt.END
        root.includeFontPadding = false
        // 2.16.2 hotfix: do NOT mutate layoutParams height here. Equal height comes
        // from the XML rows (match_parent) + the 56dp min height above. Mutating
        // layout params during launch layout passes (with the old global-layout
        // listener re-running this on every view-count change) could keep the
        // window in a perpetual layout loop and the app never opened.
    }
    if (root is ViewGroup) for (i in 0 until root.childCount) normalizeButtons(root.getChildAt(i))
}


/** State for one expandable card summary, kept in the view tag. Writers must go
 *  through [setCardSummary] so the full text never reaches the TextView: the old
 *  flow set the full body first and collapsed it 200ms later, so every live
 *  update flashed the full RTL text and reflowed the card mid-scroll — the
 *  moving/ghosting text in the user's video (still present in 2.16.8). */
internal class CardTextState {
    var full: String = ""
    var expanded: Boolean = false
    var displayed: String? = null
    var scrolling: Boolean = false
    var render: () -> Unit = {}
}

internal fun MainActivity.setCardSummary(tv: TextView, text: String) {
    val st = tv.getTag(R.id.expandableTag) as? CardTextState
    if (st == null) { if (tv.text?.toString() != text) tv.text = text; return }
    if (st.full == text) return
    st.full = text
    st.render()
}

/** Collapse a card summary to its first [previewLines] lines (values first) with a
 *  bilingual Details toggle. Later text updates keep the expanded/collapsed state. */
internal fun MainActivity.makeExpandable(tv: TextView, previewLines: Int = 3) {
    val parent = tv.parent as? LinearLayout ?: return
    if (tv.getTag(R.id.expandableTag) is CardTextState) return
    val st = CardTextState()
    tv.setTag(R.id.expandableTag, st)
    st.full = tv.text?.toString() ?: ""
    var internal = false
    val toggle = TextView(this).apply {
        setTextColor(themeColor(R.attr.obdAccentText))
        textSize = 14f
        setPadding(0, dp(6f).toInt(), 0, dp(2f).toInt())
        isClickable = true; isFocusable = true
        visibility = View.GONE
    }
    // 2.16.8: diagnostics cards ghosted/doubled Arabic text while updating and
    // scrolling. Cause: every external update re-set the whole TextView text
    // (twice — once by the writer, once by render() collapsing it), forcing a
    // full re-layout of RTL text mid-scroll. Now: render only when the visible
    // text actually changes, coalesce bursts, and keep a stable minimum height
    // so the card does not resize under the scroll.
    tv.minLines = previewLines
    // Fixed line height + fixed minimum height: value updates never change
    // the card's height or line positions, so nothing moves under the finger.
    val lh = (tv.textSize * 1.45f).toInt().coerceAtLeast(1)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { tv.lineHeight = lh }
    tv.minHeight = lh * previewLines
    (tv.parent as? ViewGroup)?.clipToPadding = true
    (tv.parent as? ViewGroup)?.clipChildren = true
    fun render() {
        if (st.scrolling) return // paused while scrolling; idle callback re-renders
        val lines = st.full.lines().filter { it.isNotBlank() }
        val visible = if (st.expanded || lines.size <= previewLines) st.full
                      else lines.take(previewLines).joinToString("\n")
        if (visible != st.displayed) {
            st.displayed = visible
            internal = true
            tv.text = visible
            internal = false
            tv.invalidate()
        }
        val toggleVisible = lines.size > previewLines
        if ((toggle.visibility == View.VISIBLE) != toggleVisible)
            toggle.visibility = if (toggleVisible) View.VISIBLE else View.GONE
        val label = if (st.expanded) AppLanguage.t("إخفاء التفاصيل ▴", "Hide details ▴")
                    else AppLanguage.t("التفاصيل ▸", "Details ▸")
        if (toggle.text?.toString() != label) toggle.text = label
    }
    val pending = Runnable { render() }
    st.render = {
        tv.removeCallbacks(pending)
        tv.postDelayed(pending, 120)
    }
    toggle.setOnClickListener { st.expanded = !st.expanded; render() }
    // Pause live updates while the page is scrolling; apply once it settles.
    var anc: View? = tv.parent as? View
    while (anc != null && anc !is NestedScrollView) anc = anc.parent as? View
    (anc as? NestedScrollView)?.setOnScrollChangeListener { _, _, _, _, _ ->
        st.scrolling = true
        tv.removeCallbacks(pending)
        tv.postDelayed({ st.scrolling = false; render() }, 350)
    }
    tv.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) {
            if (internal) return
            val new = s?.toString() ?: ""
            if (new == st.full || new == st.displayed) return
            st.full = new
            // Legacy writer bypassed setCardSummary: collapse immediately,
            // no 200ms window showing the full text.
            render()
        }
    })
    parent.addView(toggle, parent.indexOfChild(tv) + 1)
    render()
}

/** Apply button normalisation + expandable summaries to the whole main layout.
 *  2.16.2 hotfix: no global-layout listener (it re-ran normalisation on every
 *  view-count change during launch and could loop layout forever), and every
 *  step is guarded so card cosmetics can never stop the app opening. */
internal fun MainActivity.setupCardText() {
    listOf(R.id.healthSummary, R.id.fuelSummary, R.id.maintSummary, R.id.probeSummary, R.id.batteryText)
        .forEach { id -> runCatching { findViewById<TextView>(id)?.let { makeExpandable(it) } } }
    runCatching { findViewById<View>(R.id.root)?.let { normalizeButtons(it) } }
}
