package com.obdreader.app.obd

import com.obdreader.app.session.AppLanguage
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

    enum class State(val labelAr: String, val labelEn: String) {
        OK("سليم", "OK"), WATCH("راقب", "Watch"), CHECK("يحتاج فحص", "Needs checking"),
        UNKNOWN("بيانات غير كافية", "Not enough data");
        val label: String get() = AppLanguage.t(labelAr, labelEn)
    }

    private fun t(ar: String, en: String) = AppLanguage.t(ar, en)

    data class Item(val title: String, val state: State, val reason: String)

    data class Summary(val overall: State, val items: List<Item>) {
        /** One line per item, for the Diagnostics card. */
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
        total == null -> Item(t("أكواد الأعطال","Trouble codes"), State.UNKNOWN, t("لسه ما اتقرتش من العربية","Not read from the car yet"))
        total == 0 -> Item(t("أكواد الأعطال","Trouble codes"), State.OK, t("مافيش أكواد مخزنة أو pending","No stored or pending codes"))
        else -> Item(t("أكواد الأعطال","Trouble codes"), State.CHECK, t("فيه $total كود عطل، شوف التفاصيل تحت","$total trouble code(s) — see details below"))
    }

    private fun coolant(c: Double?): Item = when {
        c == null -> Item(t("حرارة مية التبريد","Coolant temperature"), State.UNKNOWN, t("القراءة مش واصلة","Reading not arriving"))
        c >= 108 -> Item(t("حرارة مية التبريد","Coolant temperature"), State.CHECK, t("${fmt(c, 0)}°C، أعلى من الطبيعي","${fmt(c, 0)}°C, above normal"))
        c >= 100 -> Item(t("حرارة مية التبريد","Coolant temperature"), State.WATCH, t("${fmt(c, 0)}°C، قرب الحد الأعلى","${fmt(c, 0)}°C, near the upper limit"))
        c < 75 -> Item(t("حرارة مية التبريد","Coolant temperature"), State.OK, t("${fmt(c, 0)}°C، العربية لسه بتسخّن","${fmt(c, 0)}°C, still warming up"))
        else -> Item(t("حرارة مية التبريد","Coolant temperature"), State.OK, t("${fmt(c, 0)}°C، في نطاق التشغيل","${fmt(c, 0)}°C, in the operating range"))
    }

    private fun voltage(v: Double?, rpm: Double?): Item {
        val title = t("فولت البطارية والشحن","Battery and charging voltage")
        if (v == null) return Item(title, State.UNKNOWN, t("قراءة PID 42 مش واصلة","PID 42 reading not arriving"))
        val running = (rpm ?: 0.0) > 400
        return if (running) when {
            v in 13.2..15.0 -> Item(title, State.OK, t("${fmt(v, 2)}V والموتور شغال، الشحن طبيعي","${fmt(v, 2)}V with engine running, charging normally"))
            v in 12.4..13.2 || v in 15.0..15.5 -> Item(title, State.WATCH, t("${fmt(v, 2)}V والموتور شغال، بره النطاق المريح","${fmt(v, 2)}V with engine running, outside the comfortable range"))
            else -> Item(title, State.CHECK, t("${fmt(v, 2)}V والموتور شغال، الشحن محتاج فحص","${fmt(v, 2)}V with engine running, charging needs checking"))
        } else when {
            v in 12.2..13.0 -> Item(title, State.OK, t("${fmt(v, 2)}V والموتور واقف","${fmt(v, 2)}V with engine off"))
            v in 11.8..12.2 -> Item(title, State.WATCH, t("${fmt(v, 2)}V والموتور واقف، البطارية ضعيفة شوية","${fmt(v, 2)}V with engine off, battery a bit weak"))
            v < 11.8 -> Item(title, State.CHECK, t("${fmt(v, 2)}V والموتور واقف، البطارية ضعيفة","${fmt(v, 2)}V with engine off, battery weak"))
            else -> Item(title, State.WATCH, t("${fmt(v, 2)}V والموتور واقف، أعلى من المتوقع","${fmt(v, 2)}V with engine off, higher than expected"))
        }
    }

    private fun fuelTrims(short: Double?, long: Double?): Item {
        val title = t("تصحيح البنزين (Fuel trims)","Fuel trims")
        if (short == null || long == null) return Item(title, State.UNKNOWN, t("القراءتين مش واصلين","Both readings not arriving"))
        val worst = maxOf(abs(short), abs(long))
        val values = t("قصير ${fmt(short, 1)}% وطويل ${fmt(long, 1)}%","Short ${fmt(short, 1)}%, long ${fmt(long, 1)}%")
        return when {
            worst <= 10 -> Item(title, State.OK, t("$values، قريب من الصفر","$values, close to zero"))
            worst <= 15 -> Item(title, State.WATCH, t("$values، انحراف يستاهل متابعة","$values, deviation worth watching"))
            else -> Item(title, State.CHECK, t("$values، انحراف كبير (تسريب هوا أو ضعف بنزين)","$values, large deviation (air leak or weak fuel delivery)"))
        }
    }

    private fun lambda(actual: Double?, commanded: Double?): Item {
        val title = t("خليط الهواء والبنزين (Lambda)","Air-fuel mixture (lambda)")
        if (actual == null) return Item(title, State.UNKNOWN, t("قراءة حساس الأكسجين مش واصلة","Oxygen sensor reading not arriving"))
        if (commanded == null) return when {
            actual in 0.97..1.03 -> Item(title, State.OK, t("λ ${fmt(actual, 2)}، قريب من المثالي","λ ${fmt(actual, 2)}, close to ideal"))
            actual in 0.94..1.06 -> Item(title, State.WATCH, t("λ ${fmt(actual, 2)}، انحراف بسيط","λ ${fmt(actual, 2)}, slight deviation"))
            else -> Item(title, State.CHECK, t("λ ${fmt(actual, 2)}، انحراف واضح","λ ${fmt(actual, 2)}, clear deviation"))
        }
        val diff = abs(actual - commanded)
        val values = t("فعلي λ ${fmt(actual, 2)} والمطلوب ${fmt(commanded, 2)}","Actual λ ${fmt(actual, 2)}, commanded ${fmt(commanded, 2)}")
        return when {
            diff <= 0.03 -> Item(title, State.OK, t("$values، الخليط مضبوط","$values, mixture is correct"))
            diff <= 0.06 -> Item(title, State.WATCH, t("$values، فرق بسيط","$values, small difference"))
            else -> Item(title, State.CHECK, t("$values، فرق واضح","$values, clear difference"))
        }
    }

    private fun fmt(v: Double, decimals: Int): String = String.format(Locale.US, "%.${decimals}f", v)
}
