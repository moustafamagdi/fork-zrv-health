package com.obdreader.app.obd

import java.util.Locale
import kotlin.math.abs

/**
 * ZR-V Health summary: a transparent, rule-based health check for the petrol Honda ZR-V,
 * built only from standard readings verified on the car (see SUPPORTED_PIDS.md in the fork).
 *
 * Every item says why it got its state, with the actual value. Nothing is scored from the
 * adapter's own voltage (ATRV): the generic ELM327 this was built for reports 17.2 V on a
 * running car, so voltage comes from PID 42 (control module voltage) only.
 */
object ZrvHealth {

    enum class State(val label: String) {
        OK("سليم"), WATCH("راقب"), CHECK("يحتاج فحص"), UNKNOWN("بيانات غير كافية")
    }

    data class Item(val title: String, val state: State, val reason: String)

    data class Summary(val overall: State, val items: List<Item>) {
        /** One Arabic line per item, for the Diagnostics card. */
        fun lines(): List<String> = items.map { "${it.title}: ${it.state.label} — ${it.reason}" }
    }

    /**
     * [codesTotal] is the stored+pending trouble-code count, or null when codes haven't been read.
     * [readings] is the live readings map keyed by PID hex; coolant may arrive under "05"
     * (through the PID 67 stand-in) or "67" directly.
     */
    fun summarise(codesTotal: Int?, readings: Map<String, Double?>): Summary {
        val items = listOf(
            codes(codesTotal),
            coolant(readings["05"] ?: readings["67"]),
            voltage(readings["42"], readings["0C"]),
            fuelTrims(readings["06"], readings["07"]),
            lambda(readings["24"], readings["44"]),
        )
        val known = items.filter { it.state != State.UNKNOWN }
        val overall = when {
            known.size < 3 -> State.UNKNOWN
            known.any { it.state == State.CHECK } -> State.CHECK
            known.any { it.state == State.WATCH } -> State.WATCH
            else -> State.OK
        }
        return Summary(overall, items)
    }

    private fun codes(total: Int?): Item = when {
        total == null -> Item("أكواد الأعطال", State.UNKNOWN, "لسه ما اتقرتش من العربية")
        total == 0 -> Item("أكواد الأعطال", State.OK, "مافيش أكواد مخزنة أو pending")
        else -> Item("أكواد الأعطال", State.CHECK, "فيه $total كود عطل، شوف التفاصيل تحت")
    }

    private fun coolant(c: Double?): Item = when {
        c == null -> Item("حرارة مية التبريد", State.UNKNOWN, "القراءة مش واصلة")
        c >= 108 -> Item("حرارة مية التبريد", State.CHECK, "${fmt(c, 0)}°C، أعلى من الطبيعي")
        c >= 100 -> Item("حرارة مية التبريد", State.WATCH, "${fmt(c, 0)}°C، قرب الحد الأعلى")
        c < 75 -> Item("حرارة مية التبريد", State.OK, "${fmt(c, 0)}°C، العربية لسه بتسخّن")
        else -> Item("حرارة مية التبريد", State.OK, "${fmt(c, 0)}°C، في نطاق التشغيل")
    }

    private fun voltage(v: Double?, rpm: Double?): Item {
        val title = "فولت البطارية والشحن"
        if (v == null) return Item(title, State.UNKNOWN, "قراءة PID 42 مش واصلة")
        val running = (rpm ?: 0.0) > 400
        return if (running) when {
            v in 13.2..15.0 -> Item(title, State.OK, "${fmt(v, 2)}V والموتور شغال، الشحن طبيعي")
            v in 12.4..13.2 || v in 15.0..15.5 -> Item(title, State.WATCH, "${fmt(v, 2)}V والموتور شغال، بره النطاق المريح")
            else -> Item(title, State.CHECK, "${fmt(v, 2)}V والموتور شغال، الشحن محتاج فحص")
        } else when {
            v in 12.2..13.0 -> Item(title, State.OK, "${fmt(v, 2)}V والموتور واقف")
            v in 11.8..12.2 -> Item(title, State.WATCH, "${fmt(v, 2)}V والموتور واقف، البطارية ضعيفة شوية")
            v < 11.8 -> Item(title, State.CHECK, "${fmt(v, 2)}V والموتور واقف، البطارية ضعيفة")
            else -> Item(title, State.WATCH, "${fmt(v, 2)}V والموتور واقف، أعلى من المتوقع")
        }
    }

    private fun fuelTrims(short: Double?, long: Double?): Item {
        val title = "تصحيح البنزين (Fuel trims)"
        if (short == null || long == null) return Item(title, State.UNKNOWN, "القراءتين مش واصلين")
        val worst = maxOf(abs(short), abs(long))
        val values = "قصير ${fmt(short, 1)}% وطويل ${fmt(long, 1)}%"
        return when {
            worst <= 10 -> Item(title, State.OK, "$values، قريب من الصفر")
            worst <= 15 -> Item(title, State.WATCH, "$values، انحراف يستاهل متابعة")
            else -> Item(title, State.CHECK, "$values، انحراف كبير (تسريب هوا أو ضعف بنزين)")
        }
    }

    private fun lambda(actual: Double?, commanded: Double?): Item {
        val title = "خليط الهواء والبنزين (Lambda)"
        if (actual == null) return Item(title, State.UNKNOWN, "قراءة حساس الأكسجين مش واصلة")
        if (commanded == null) return when {
            actual in 0.97..1.03 -> Item(title, State.OK, "λ ${fmt(actual, 2)}، قريب من المثالي")
            actual in 0.94..1.06 -> Item(title, State.WATCH, "λ ${fmt(actual, 2)}، انحراف بسيط")
            else -> Item(title, State.CHECK, "λ ${fmt(actual, 2)}، انحراف واضح")
        }
        val diff = abs(actual - commanded)
        val values = "فعلي λ ${fmt(actual, 2)} والمطلوب ${fmt(commanded, 2)}"
        return when {
            diff <= 0.03 -> Item(title, State.OK, "$values، الخليط مضبوط")
            diff <= 0.06 -> Item(title, State.WATCH, "$values، فرق بسيط")
            else -> Item(title, State.CHECK, "$values، فرق واضح")
        }
    }

    private fun fmt(v: Double, decimals: Int): String = String.format(Locale.US, "%.${decimals}f", v)
}
