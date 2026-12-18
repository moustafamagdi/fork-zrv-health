package com.obdreader.app.session

import android.content.Context
import com.obdreader.app.obd.ElmParser
import com.obdreader.app.obd.ZrvProbe
import com.obdreader.app.obd.ZrvTelemetryLogic
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * ZR-V Health telemetry client (opt-in, default OFF).
 * Anonymous per-install UUID, local queue file, upload to Cloudflare Worker when online.
 * Never sends VIN, location, name or any personal field (server also rejects them).
 */
object ZrvTelemetry {
    const val BASE = "https://zrv-health-telemetry.moustafa-magdi.workers.dev"
    private const val QUEUE = "zrv_telemetry_queue.jsonl"

    fun enabled(ctx: Context): Boolean =
        AppPrefs.of(ctx).getBoolean(AppPrefs.ZRV_TELEMETRY_OPTIN, false)

    fun setEnabled(ctx: Context, on: Boolean) {
        AppPrefs.of(ctx).edit().putBoolean(AppPrefs.ZRV_TELEMETRY_OPTIN, on).apply()
        if (on) installId(ctx)
    }

    fun installId(ctx: Context): String {
        val prefs = AppPrefs.of(ctx)
        prefs.getString(AppPrefs.ZRV_INSTALL_ID, null)?.let { return it }
        val id = UUID.randomUUID().toString()
        prefs.edit().putString(AppPrefs.ZRV_INSTALL_ID, id).apply()
        return id
    }

    fun pendingCount(ctx: Context): Int =
        File(ctx.filesDir, QUEUE).takeIf { it.exists() }?.readLines()?.count { it.isNotBlank() } ?: 0

    private fun iso(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    /**
     * Record one probe run as a telemetry session (standard context readings + every probe
     * result with raw hex + CVT candidates), tag cold/warm, score candidates on-device,
     * queue locally. Returns Arabic summary, or null when opt-in is off.
     */
    fun recordProbeSession(
        ctx: Context,
        results: List<ZrvProbe.Result>,
        live: Map<String, Double>,
        appVersion: String,
        carProfile: String?,
        atMs: Long = System.currentTimeMillis(),
    ): String? {
        if (!enabled(ctx)) return null
        val install = installId(ctx)
        val session = UUID.randomUUID().toString()
        val coolant = live["05"] ?: live["67"]
        val ambient = live["46"]
        val cold = ZrvTelemetryLogic.isColdStart(coolant, ambient)

        val readings = JSONArray()
        fun add(pid: String, value: Double?, unit: String?, raw: String? = null, elapsed: Double = 0.0) {
            if (!ZrvTelemetryLogic.telemetryPidValid(pid)) return
            readings.put(JSONObject().apply {
                put("ts", iso(atMs)); put("elapsed_s", elapsed); put("pid", pid)
                if (value != null) put("value", value)
                if (unit != null) put("unit", unit)
                if (raw != null) put("raw_hex", raw.take(256))
            })
        }
        // Standard context readings present at run time.
        val units = mapOf("0C" to "rpm", "0D" to "km/h", "05" to "C", "67" to "C", "42" to "V", "46" to "C", "0F" to "C", "04" to "%", "11" to "%")
        for ((pid, unit) in units) live[pid]?.let { add("01$pid", it, unit) }

        var scores: List<ZrvTelemetryLogic.CandidateScore> = emptyList()
        for (probe in ZrvProbe.PROBES) {
            val r = results.firstOrNull { it.probeId == probe.id } ?: continue
            add(probe.request, null, probe.id, r.raw.replace(" ", "").take(256))
            if (probe.id == "cvt_temp" && r.status == ZrvProbe.Status.OK) {
                val data = ElmParser.extractData(r.raw.split(" | "), probe.replyHeader)
                if (data != null) {
                    val cands = ZrvTelemetryLogic.cvtCandidates(data)
                    for ((k, v) in cands) add(k, v, if (k == ZrvTelemetryLogic.CVT_SENSOR) "raw" else "C")
                    scores = ZrvTelemetryLogic.scoreCvtCandidates(
                        cands.filterKeys { it != ZrvTelemetryLogic.CVT_SENSOR }, coolant, ambient, cold)
                }
            }
        }

        val inference = JSONObject().apply {
            put("cold_start", cold ?: JSONObject.NULL)
            put("coolant_c", coolant ?: JSONObject.NULL)
            put("ambient_c", ambient ?: JSONObject.NULL)
            put("cvt_scores", JSONArray().apply {
                for (s in scores) put(JSONObject().apply {
                    put("candidate", s.name); put("value_c", s.valueC)
                    put("score", s.score); put("reason", s.reasonAr)
                })
            })
        }
        val sessionJson = JSONObject().apply {
            put("install_id", install); put("session_id", session)
            put("started_at", iso(atMs))
            if (cold != null) put("cold_start", cold)
            if (ambient != null) put("ambient_c", ambient)
            if (coolant != null) put("coolant_start_c", coolant)
            put("app_version", appVersion)
            if (carProfile != null) put("car_profile", carProfile)
            put("inference", inference)
        }
        val readingsJson = JSONObject().apply {
            put("install_id", install); put("session_id", session); put("readings", readings)
        }
        File(ctx.filesDir, QUEUE).appendText(
            JSONObject().apply { put("session", sessionJson); put("readings", readingsJson) }.toString() + "\n")

        val tag = when (cold) { true -> "باردة"; false -> "ساخنة"; null -> "غير معروفة البرودة" }
        val best = scores.firstOrNull()?.let { " · أقرب مرشح CVT: ${it.name} ‏${"%.0f".format(it.valueC)}° (ثقة ${"%.0f".format(it.score * 100)}%)" } ?: ""
        return "اتسجلت جلسة $tag محليًا (${readings.length()} قراءة)$best"
    }

    /** Upload queued sessions; keeps failures queued for the next try. Returns (sent, remaining). */
    fun uploadQueued(ctx: Context): Pair<Int, Int> {
        val file = File(ctx.filesDir, QUEUE)
        if (!file.exists()) return 0 to 0
        val lines = file.readLines().filter { it.isNotBlank() }
        val keep = mutableListOf<String>()
        var sent = 0
        for (line in lines) {
            try {
                val obj = JSONObject(line)
                val readingsBody = obj.getJSONObject("readings")
                val expected = readingsBody.getJSONArray("readings").length()
                // Require the server to confirm every reading row was inserted;
                // a bare 2xx hid the 2.8.0 failure where readings stayed at 0.
                val inserted = if (post("/v1/sessions", obj.getJSONObject("session")) != null)
                    post("/v1/readings", readingsBody)?.optInt("inserted", -1) else null
                if (inserted == expected) sent++ else keep += line
            } catch (e: Exception) { keep += line }
        }
        if (keep.isEmpty()) file.delete() else file.writeText(keep.joinToString("\n") + "\n")
        return sent to keep.size
    }

    /** POSTs and returns the parsed JSON reply on 2xx, else null. */
    private fun post(path: String, body: JSONObject): JSONObject? {
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10000; conn.readTimeout = 15000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode in 200..299)
                JSONObject(conn.inputStream.bufferedReader().readText()) else null
        } catch (e: Exception) { null } finally { conn.disconnect() }
    }
}
