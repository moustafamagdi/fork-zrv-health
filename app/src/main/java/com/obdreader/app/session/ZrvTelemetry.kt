package com.obdreader.app.session

import android.content.Context
import com.obdreader.app.obd.ElmParser
import com.obdreader.app.obd.Pids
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
 * Collects, per session: every standard Mode 01 reading the car reports (all Pids the app
 * decodes, plus the supported/unsupported PID lists), every Honda candidate probe raw +
 * decoded, DTCs, adapter/protocol info, app version, car profile, start/end context
 * (coolant/ambient/RPM/speed/voltage), duration and on-device inference scores.
 * Live-data sessions snapshot all readings every [LIVE_SNAPSHOT_MS] while connected and
 * queue a session chunk every [LIVE_CHUNK_MS] or on disconnect.
 * Never sends VIN, location, name or any personal field (server also rejects them).
 */
object ZrvTelemetry {
    const val BASE = "https://zrv-health-telemetry.moustafa-magdi.workers.dev"
    private const val QUEUE = "zrv_telemetry_queue.jsonl"
    private const val LIVE_SNAPSHOT_MS = 10_000L
    private const val LIVE_CHUNK_MS = 5 * 60_000L
    private const val BATCH = 400

    fun enabled(ctx: Context): Boolean =
        AppPrefs.of(ctx).getBoolean(AppPrefs.ZRV_TELEMETRY_OPTIN, false)

    fun setEnabled(ctx: Context, on: Boolean) {
        AppPrefs.of(ctx).edit().putBoolean(AppPrefs.ZRV_TELEMETRY_OPTIN, on).apply()
        if (on) installId(ctx) else live = null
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

    private fun reading(
        tsMs: Long, elapsedS: Double, pid: String, kind: String, label: String?,
        value: Double?, unit: String?, raw: String?, decoded: String?,
    ): JSONObject = JSONObject().apply {
        put("ts", iso(tsMs)); put("elapsed_s", elapsedS); put("pid", pid.take(32))
        put("kind", kind)
        if (label != null) put("label", label.take(120))
        if (value != null && value.isFinite()) put("value", value)
        if (unit != null) put("unit", unit.take(16))
        if (raw != null) put("raw_hex", raw.take(512))
        if (decoded != null) put("decoded", decoded.take(512))
    }

    /** Every standard reading currently known, with label/unit, plus supported/unsupported lists. */
    private fun addStandard(
        out: JSONArray, tsMs: Long, elapsedS: Double,
        live: Map<String, Double?>, supported: Set<Int>?, unsupported: Set<String>,
    ) {
        val seen = mutableSetOf<String>()
        for (pid in Pids.all) {
            val v = live[pid.hex] ?: continue
            seen += pid.hex
            out.put(reading(tsMs, elapsedS, "01${pid.hex}", "standard", pid.label, v, pid.unit, null, null))
        }
        for ((key, v) in live) {
            if (v == null || key in seen) continue
            out.put(reading(tsMs, elapsedS, if (key.length == 2) "01$key" else key, "standard", key, v, null, null, null))
        }
        supported?.let {
            out.put(reading(tsMs, elapsedS, "01supported", "supported_pids", "Supported Mode 01 PIDs",
                it.size.toDouble(), "count", null,
                it.sorted().joinToString(",") { n -> String.format(Locale.US, "%02X", n) }))
        }
        if (unsupported.isNotEmpty()) {
            out.put(reading(tsMs, elapsedS, "01unsupp", "unsupported_pids", "Unsupported Mode 01 PIDs",
                unsupported.size.toDouble(), "count", null, unsupported.sorted().joinToString(",")))
        }
    }

    private fun addCodes(out: JSONArray, tsMs: Long, elapsedS: Double, codes: ObdSession.Codes?) {
        if (codes == null) return
        out.put(reading(tsMs, elapsedS, "dtc_stored", "dtc", "Stored DTCs",
            codes.stored.size.toDouble(), "count", null, codes.stored.joinToString(",")))
        out.put(reading(tsMs, elapsedS, "dtc_pending", "dtc", "Pending DTCs",
            codes.pending.size.toDouble(), "count", null, codes.pending.joinToString(",")))
        codes.permanent?.let {
            out.put(reading(tsMs, elapsedS, "dtc_perm", "dtc", "Permanent DTCs",
                it.size.toDouble(), "count", null, it.joinToString(",")))
        }
    }

    private fun contextJson(
        kind: String, start: Map<String, Double?>, end: Map<String, Double?>,
        state: ObdSession.State?, durationS: Double,
    ): JSONObject = JSONObject().apply {
        put("kind", kind); put("duration_s", durationS)
        fun ctx(m: Map<String, Double?>) = JSONObject().apply {
            put("coolant_c", (m["05"] ?: m["67"]) ?: JSONObject.NULL)
            put("ambient_c", (m["46"] ?: m["68"]) ?: JSONObject.NULL)
            put("rpm", m["0C"] ?: JSONObject.NULL)
            put("speed_kmh", m["0D"] ?: JSONObject.NULL)
            put("voltage_v", (m["42"] ?: m[ObdSession.VOLTAGE_KEY]) ?: JSONObject.NULL)
        }
        put("start", ctx(start)); put("end", ctx(end))
        if (state != null) {
            put("adapter", state.adapterName ?: JSONObject.NULL)
            put("protocol", state.protocolCode ?: JSONObject.NULL)
            put("adapter_summary", state.summary ?: JSONObject.NULL)
            put("demo", state.isDemo)
            put("supported_pids", JSONArray(state.supported?.sorted()?.map {
                String.format(Locale.US, "%02X", it) } ?: emptyList<String>()))
        }
    }

    private fun queueSession(
        ctx: Context, kind: String, startedMs: Long, endedMs: Long,
        readings: JSONArray, cold: Boolean?, ambient: Double?, coolant: Double?,
        appVersion: String, carProfile: String?, adapter: String?,
        inference: JSONObject, context: JSONObject,
    ) {
        val install = installId(ctx)
        val session = UUID.randomUUID().toString()
        val sessionJson = JSONObject().apply {
            put("install_id", install); put("session_id", session)
            put("started_at", iso(startedMs)); put("ended_at", iso(endedMs))
            put("kind", kind); put("duration_s", (endedMs - startedMs) / 1000.0)
            if (cold != null) put("cold_start", cold)
            if (ambient != null) put("ambient_c", ambient)
            if (coolant != null) put("coolant_start_c", coolant)
            put("app_version", appVersion)
            if (carProfile != null) put("car_profile", carProfile)
            if (adapter != null) put("adapter", adapter)
            put("inference", inference); put("context", context)
        }
        val readingsJson = JSONObject().apply {
            put("install_id", install); put("session_id", session); put("readings", readings)
        }
        File(ctx.filesDir, QUEUE).appendText(
            JSONObject().apply { put("session", sessionJson); put("readings", readingsJson) }.toString() + "\n")
    }

    /**
     * Record one probe run: all standard readings + every Honda probe raw/decoded + DTCs +
     * adapter/protocol + context + inference. Returns a summary, or null when opt-in is off.
     */
    fun recordProbeSession(
        ctx: Context,
        results: List<ZrvProbe.Result>,
        live: Map<String, Double>,
        appVersion: String,
        carProfile: String?,
        atMs: Long = System.currentTimeMillis(),
        state: ObdSession.State? = null,
    ): String? {
        if (!enabled(ctx)) return null
        val coolant = live["05"] ?: live["67"]
        val ambient = live["46"] ?: live["68"]
        val cold = ZrvTelemetryLogic.isColdStart(coolant, ambient)
        val readings = JSONArray()
        addStandard(readings, atMs, 0.0, live, state?.supported, state?.unsupported ?: emptySet())
        addCodes(readings, atMs, 0.0, state?.codes)

        var scores: List<ZrvTelemetryLogic.CandidateScore> = emptyList()
        for (probe in ZrvProbe.PROBES) {
            val r = results.firstOrNull { it.probeId == probe.id } ?: continue
            readings.put(reading(atMs, 0.0, probe.request, "honda_probe", probe.nameEn, null,
                r.status.name, r.raw.replace(" ", ""), r.decoded))
            r.detail?.let {
                readings.put(reading(atMs, 0.0, probe.request + "_note", "honda_probe_note",
                    probe.nameEn, null, null, null, it))
            }
            if (probe.id == "cvt_temp" && r.status == ZrvProbe.Status.OK) {
                val data = ElmParser.extractData(r.raw.split(" | "), probe.replyHeader)
                if (data != null) {
                    val cands = ZrvTelemetryLogic.cvtCandidates(data)
                    for ((k, v) in cands) readings.put(reading(atMs, 0.0, k, "cvt_candidate",
                        k, v, if (k == ZrvTelemetryLogic.CVT_SENSOR) "raw" else "C", null, null))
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
        queueSession(ctx, "probe", atMs, atMs, readings, cold, ambient, coolant, appVersion,
            carProfile, state?.adapterName, inference,
            contextJson("probe", live, live, state, 0.0))

        val tag = when (cold) { true -> AppLanguage.t("باردة","cold"); false -> AppLanguage.t("ساخنة","warm"); null -> AppLanguage.t("غير معروفة البرودة","unknown temperature state") }
        val best = scores.firstOrNull()?.let { AppLanguage.t(" · أقرب مرشح CVT: ${it.name} ‏${"%.0f".format(it.valueC)}° (ثقة ${"%.0f".format(it.score * 100)}%)"," · closest CVT candidate: ${it.name} ${"%.0f".format(it.valueC)}° (confidence ${"%.0f".format(it.score * 100)}%)") } ?: ""
        return AppLanguage.t("اتسجلت جلسة $tag محليًا (${readings.length()} قراءة)$best","Recorded a $tag session locally (${readings.length()} readings)$best")
    }

    // ---- Live-data sessions: snapshot everything every 10 s while connected ----

    private class LiveChunk(
        val startedMs: Long,
        val startReadings: Map<String, Double?>,
        val readings: JSONArray = JSONArray(),
        var lastSnapshotMs: Long = 0L,
        var lastState: ObdSession.State? = null,
        var codesRecorded: Boolean = false,
    )
    @Volatile private var live: LiveChunk? = null

    /**
     * Called from the UI render loop with each connection state. Throttled internally:
     * snapshots all readings every 10 s, queues a chunk every 5 min and on disconnect,
     * then tries an upload off the caller's thread via [uploadAsync].
     */
    fun observeLive(ctx: Context, s: ObdSession.State, appVersion: String, carProfile: String?) {
        if (!enabled(ctx) || s.isDemo) { live = null; return }
        val now = System.currentTimeMillis()
        if (!s.isConnected) {
            live?.let { flushLive(ctx, it, now, appVersion, carProfile); uploadAsync(ctx) }
            live = null
            return
        }
        val chunk = live ?: LiveChunk(now, s.readings).also { live = it }
        chunk.lastState = s
        if (now - chunk.lastSnapshotMs >= LIVE_SNAPSHOT_MS || chunk.readings.length() == 0) {
            chunk.lastSnapshotMs = now
            val elapsed = (now - chunk.startedMs) / 1000.0
            addStandard(chunk.readings, now, elapsed, s.readings, s.supported, s.unsupported)
            if (!chunk.codesRecorded && s.codes != null) {
                addCodes(chunk.readings, now, elapsed, s.codes); chunk.codesRecorded = true
            }
        }
        if (now - chunk.startedMs >= LIVE_CHUNK_MS) {
            flushLive(ctx, chunk, now, appVersion, carProfile)
            live = LiveChunk(now, s.readings)
            uploadAsync(ctx)
        }
    }

    private fun flushLive(ctx: Context, chunk: LiveChunk, endedMs: Long, appVersion: String, carProfile: String?) {
        if (chunk.readings.length() == 0) return
        val start = chunk.startReadings
        val end = chunk.lastState?.readings ?: start
        val coolant = start["05"] ?: start["67"]
        val ambient = start["46"] ?: start["68"]
        val cold = ZrvTelemetryLogic.isColdStart(coolant, ambient)
        val inference = JSONObject().apply {
            put("cold_start", cold ?: JSONObject.NULL)
            put("coolant_c", coolant ?: JSONObject.NULL)
            put("ambient_c", ambient ?: JSONObject.NULL)
            put("cvt_scores", JSONArray())
        }
        queueSession(ctx, "live", chunk.startedMs, endedMs, chunk.readings, cold, ambient, coolant,
            appVersion, carProfile, chunk.lastState?.adapterName, inference,
            contextJson("live", start, end, chunk.lastState, (endedMs - chunk.startedMs) / 1000.0))
    }

    private fun uploadAsync(ctx: Context) {
        val app = ctx.applicationContext
        Thread { try { uploadQueued(app) } catch (e: Exception) { } }.start()
    }

    /** Upload queued sessions in batches; keeps failures queued. Returns (sent, remaining). */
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
                val all = readingsBody.getJSONArray("readings")
                if (post("/v1/sessions", obj.getJSONObject("session")) == null) { keep += line; continue }
                var inserted = 0
                var ok = true
                var i = 0
                while (i < all.length() || (i == 0 && all.length() == 0)) {
                    val batch = JSONArray()
                    while (batch.length() < BATCH && i < all.length()) batch.put(all.get(i++))
                    val body = JSONObject().apply {
                        put("install_id", readingsBody.getString("install_id"))
                        put("session_id", readingsBody.getString("session_id"))
                        put("readings", batch)
                        put("replace", inserted == 0)
                    }
                    val n = post("/v1/readings", body)?.optInt("inserted", -1) ?: -1
                    if (n != batch.length()) { ok = false; break }
                    inserted += n
                    if (all.length() == 0) break
                }
                if (ok && inserted == all.length()) sent++ else keep += line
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
