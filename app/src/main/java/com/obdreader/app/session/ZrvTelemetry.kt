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
 * Random per-consent UUID, device-only queue, upload to Cloudflare Worker when online.
 * Collects, per session: every standard Mode 01 reading the car reports (all Pids the app
 * decodes, plus the supported/unsupported PID lists), every Honda candidate probe raw +
 * decoded, DTCs, adapter/protocol info, app version, car profile, start/end context
 * (coolant/ambient/RPM/speed/voltage), duration and on-device inference scores.
 * Live-data sessions snapshot all readings every [LIVE_SNAPSHOT_MS] while connected and
 * queue a session chunk every [LIVE_CHUNK_MS] or on disconnect.
 * Never sends VIN, location, name or any personal field (server also rejects them).
 */
object ZrvTelemetry {
    // V3 review APK is local-first. Do not send real vehicle data to the live V2 Worker.
    // A separately verified, credential-provisioned ingestion endpoint is required before activation.
    val networkAvailable: Boolean get() = false
    private const val BASE = "https://zrv-health-telemetry.moustafa-magdi.workers.dev"
    private const val QUEUE = "zrv_telemetry_queue.jsonl"
    private const val LIVE_SNAPSHOT_MS = 10_000L
    private const val LIVE_CHUNK_MS = 60_000L
    private const val BATCH = 400

    private const val GRANT = "sharing_grant_v2"
    private const val RECORDS = "share_ownership_v2"
    private var instance: ConsentQueue? = null

    @Synchronized private fun queue(ctx: Context): ConsentQueue {
        instance?.let { return it }
        // No migration from the earlier, narrower disclosure. Both keys live in the
        // device-only preference file already excluded from cloud and device backup.
        File(ctx.filesDir, QUEUE).delete()
        AppPrefs.of(ctx).edit().remove(AppPrefs.ZRV_TELEMETRY_OPTIN).remove(AppPrefs.ZRV_INSTALL_ID).apply()
        return ConsentQueue(File(ctx.noBackupFilesDir, "sharing"), AppPrefs.route(ctx).getString(GRANT, null))
            .also { instance = it }
    }

    fun enabled(ctx: Context) = queue(ctx).current() != null
    private fun records(ctx: Context) = enabled(ctx) && AppPrefs.route(ctx).getBoolean(RECORDS, false)

    @Synchronized fun setEnabled(ctx: Context, on: Boolean, includeRecords: Boolean = false) {
        val next = if (on) UUID.randomUUID().toString() else null
        val q = queue(ctx)
        live = null
        q.change(null)
        val receipts = AppPrefs.route(ctx)
        receipts.edit().apply { receipts.all.keys.filter { it.startsWith("sync19:") }.forEach { remove(it) } }.apply()
        TelemetryJob.cancel(ctx)
        if (AppPrefs.route(ctx).edit().putString(GRANT, next).putBoolean(RECORDS, on && includeRecords).commit())
            q.change(next)
    }

    // Only local receipt intervals. Never include a filename, car name or route in a receipt.
    @Synchronized private fun receipt(ctx: Context, grant: String, start: Long, end: Long, status: String) {
        if (queue(ctx).current() != grant) return
        val p = AppPrefs.route(ctx)
        val keys = p.all.keys.filter { it.startsWith("sync19:") }.sortedDescending()
        val editor = p.edit().putString("sync19:$start","$end|$status")
        keys.drop(250).forEach { editor.remove(it) }
        editor.apply()
    }
    fun summaryStatus(ctx: Context, from: Long, until: Long): String {
        if (!records(ctx)) return "off"
        return AppPrefs.route(ctx).all.mapNotNull { (key,v) ->
            if (!key.startsWith("sync19:")) return@mapNotNull null
            val start = key.substringAfter(':').toLongOrNull() ?: return@mapNotNull null
            val end = v.toString().substringBefore('|').toLongOrNull() ?: return@mapNotNull null
            if (start < until && end > from) v.toString().substringAfter('|') else null
        }.singleOrNull() ?: "unknown"
    }

    fun rejectedCount(ctx: Context) = queue(ctx).rejected()
    fun lastSent(ctx: Context) = AppPrefs.route(ctx).getLong("sharing_last_sent", 0L)
    fun pendingCount(ctx: Context) = queue(ctx).count()

    private fun iso(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    private fun reading(
        tsMs: Long, elapsedS: Double, pid: String, kind: String, label: String?,
        value: Double?, unit: String?, raw: String?, decoded: String?,
    ): JSONObject = JSONObject().apply {
        put("event_id", UUID.randomUUID().toString())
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
            put("protocol", state.protocolCode ?: JSONObject.NULL)
            put("demo", state.isDemo)
            put("supported_pids", JSONArray(state.supported?.sorted()?.map {
                String.format(Locale.US, "%02X", it) } ?: emptyList<String>()))
        }
    }

    @Synchronized private fun queueSession(
        ctx: Context, kind: String, startedMs: Long, endedMs: Long,
        readings: JSONArray, cold: Boolean?, ambient: Double?, coolant: Double?,
        appVersion: String, carProfile: String?, adapter: String?,
        inference: JSONObject, context: JSONObject,
    ) {
        if (!networkAvailable) return
        val install = queue(ctx).current() ?: return
        if (!ZrvTelemetryLogic.permitted(kind, true, records(ctx))) return
        val session = UUID.randomUUID().toString()
        val sessionJson = JSONObject().apply {
            put("schema_version", 2)
            put("install_id", install); put("session_id", session)
            put("started_at", iso(startedMs)); put("ended_at", iso(endedMs))
            put("kind", kind); put("duration_s", (endedMs - startedMs) / 1000.0)
            if (cold != null) put("cold_start", cold)
            if (ambient != null) put("ambient_c", ambient)
            if (coolant != null) put("coolant_start_c", coolant)
            put("app_version", appVersion)
            if (carProfile != null) put("car_profile", carProfile)
            if (adapter != null) put("adapter", "OBD")
            put("inference", inference); put("context", context)
        }
        val readingsJson = JSONObject().apply {
            put("install_id", install); put("session_id", session); put("readings", readings)
        }
        try {
            queue(ctx).append(install, JSONObject().apply {
                put("session", sessionJson); put("readings", readingsJson)
                if (kind=="trip") { put("localStart",startedMs); put("localEnd",endedMs) }
            }.toString())
            if (kind=="trip") receipt(ctx,install,startedMs,endedMs,"pending")
        } catch (_: java.io.IOException) {
            if (kind=="trip") receipt(ctx,install,startedMs,endedMs,"failed")
            android.util.Log.w("ZrvTelemetry", "Could not queue session")
        }
    }

    /**
     * Record one probe run: all standard readings + every Honda probe raw/decoded + DTCs +
     * adapter/protocol + context + inference. Returns a summary, or null when opt-in is off.
     */
    @Synchronized fun recordProbeSession(
        ctx: Context,
        results: List<ZrvProbe.Result>,
        live: Map<String, Double>,
        appVersion: String,
        carProfile: String?,
        atMs: Long = System.currentTimeMillis(),
        state: ObdSession.State? = null,
    ): String? {
        if (!networkAvailable || !enabled(ctx) || state?.isDemo == true) return null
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
     * snapshots all readings every 10 s, queues a chunk every minute and on disconnect,
     * then tries an upload off the caller's thread via [uploadAsync].
     */
    @Synchronized fun observeLive(ctx: Context, s: ObdSession.State, appVersion: String, carProfile: String?) {
        if (!networkAvailable || !enabled(ctx) || s.isDemo) { live = null; return }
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
            GpsSpeed.snapshotRows().forEach { r ->
                chunk.readings.put(reading(now, elapsed, r.pid, r.kind, r.label, r.value, r.unit, r.raw, r.decoded))
            }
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

    /** One generic reading row for [recordEvent]. */
    data class Row(val pid: String, val kind: String, val label: String? = null,
        val value: Double? = null, val unit: String? = null,
        val raw: String? = null, val decoded: String? = null)

    /**
     * Record any app data source (address scan, module DTCs, freeze frame, readiness,
     * self-tests, battery check, trips/scores/g-force, fuel/maintenance entries, enhanced
     * readings, module info, settings snapshot…) as its own session under the same opt-in
     * anonymous install ID, then upload. VIN/location/name are never included by callers
     * and are rejected server-side.
     */
    @Synchronized fun recordEvent(ctx: Context, kind: String, rows: List<Row>, state: ObdSession.State? = null, trip: com.obdreader.app.obd.TripSummary? = null) {
        if (state?.isDemo == true || rows.isEmpty() || !ZrvTelemetryLogic.permitted(kind, enabled(ctx), records(ctx))) return
        val now = System.currentTimeMillis()
        val readings = JSONArray()
        rows.forEach { readings.put(reading(now, 0.0, it.pid, it.kind, it.label, it.value, it.unit, it.raw, it.decoded)) }
        val prefs = AppPrefs.of(ctx)
        val live = state?.readings ?: emptyMap()
        val context = contextJson(kind, live, live, state, trip?.let { (it.endedAt-it.startedAt)/1000.0 } ?: 0.0).apply {
            put("settings", JSONObject().apply {
                put("language", AppLanguage.current(ctx))
                put("mph", AppPrefs.mph(prefs)); put("fahrenheit", AppPrefs.fahrenheit(prefs))
                put("pressure", AppPrefs.pressure(prefs).name)
                put("faster_live_data", AppPrefs.fasterLiveData(prefs))
                put("auto_reconnect", AppPrefs.autoReconnect(prefs))
            })
        }
        val version = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "unknown" } catch (e: Exception) { "unknown" }
        queueSession(ctx, kind, trip?.startedAt ?: now, trip?.endedAt ?: now, readings, null,
            live["46"] ?: live["68"], live["05"] ?: live["67"], version,
            AppPrefs.savedCar(prefs)?.label, state?.adapterName, JSONObject(), context)
        uploadAsync(ctx)
    }

    /** User-entered fuel/maintenance/odometer/calibration snapshot (no free-text notes). */
    fun recordUserData(ctx: Context) {
        if (!records(ctx)) return
        val prefs = AppPrefs.of(ctx)
        val rows = mutableListOf<Row>()
        ZrvStore.fuelPrice(prefs)?.let { rows += Row("fuel_price", "user_fuel", "Fuel price", it, "SAR/L") }
        ZrvStore.fillUps(prefs).forEach { f -> rows += Row("fillup", "user_fuel", "Fill-up", f.litres, "L", null,
            "at=${f.atMs};odo=${f.odometerKm};full=${f.fullTank};price=${f.pricePerLitre};est=${f.estTotalRaw};pred=${f.predictedLitres}") }
        ZrvStore.odometer(prefs)?.let { rows += Row("odometer", "user_odometer", "Odometer estimate", it.currentKm, "km", null,
            "base=${it.baseKm};added=${it.addedKm};at=${it.baseAtMs}") }
        ZrvStore.oilCalibration(prefs)?.let { rows += Row("oil_calibration", "user_maintenance", "Oil-life calibration",
            it.remainingKmAtEntry, "km remaining", null, "odo=${it.odometerAtEntry};at=${it.atMs}") }
        ZrvStore.maintItems(prefs).forEach { i -> rows += Row("maint_${i.id.name}", "user_maintenance", i.id.label,
            i.intervalKm.toDouble(), "km interval", null,
            "months=${i.intervalMonths};lastMs=${i.lastDoneMs};lastOdo=${i.lastDoneOdoKm}") }
        ZrvStore.maintHistory(prefs).forEach { h -> rows += Row("maint_hist_${h.id.name}", "user_maintenance", h.id.label,
            h.costSar, "SAR", null, "at=${h.atMs};odo=${h.odometerKm}") }
        ZrvStore.fuelLevel(prefs, 8.0)?.let { f ->
            rows += Row("fuel_level_est", "user_fuel", "Estimated fuel level", f.litres, "L", null, "percent=${f.percent};range_km=${f.rangeKm};pred_to_full=${com.obdreader.app.obd.FuelPrediction.litresToFull(f.litres)}")
        }
        recordEvent(ctx, "user_data", rows, ObdSession.state.value)
    }

    /** One finished trip: distance, speeds, scores, g-force, fuel, severity counters. */
    fun recordTrip(ctx: Context, t: com.obdreader.app.obd.TripSummary) {
        if (!records(ctx)) return
        val rows = mutableListOf(
            Row("trip_distance", "trip", "Distance", t.distanceKm, "km"),
            Row("trip_driving_s", "trip", "Driving time", t.drivingSeconds.toDouble(), "s"),
            Row("trip_connected_s", "trip", "Connected time", t.connectedSeconds.toDouble(), "s"),
            Row("trip_idle_s", "trip", "Idle time", t.idleSeconds.toDouble(), "s"),
            Row("trip_top_speed", "trip", "Top speed", t.topSpeed, "km/h"),
            Row("trip_avg_speed", "trip", "Average speed", t.averageSpeed, "km/h"),
            Row("trip_0_100", "trip", "Best 0-100", t.best0to100, "s"),
            Row("trip_fuel", "trip", "Fuel used estimate", t.fuelLitres, "L"),
            Row("trip_fuel_idle", "trip", "Fuel idling estimate", t.fuelIdleLitres, "L"),
            Row("trip_cold_start", "trip", "Cold start", if (t.coldStart) 1.0 else 0.0, null),
            Row("trip_high_load_s", "trip", "High-load seconds", t.highLoadSeconds.toDouble(), "s"),
            Row("trip_hot_s", "trip", "Coolant >=100C seconds", t.hotSeconds.toDouble(), "s"),
            Row("trip_cvt_s", "trip", "CVT sampled seconds", t.cvtSeconds.toDouble(), "s"),
            Row("trip_cvt_hot_s", "trip", "CVT >=100C seconds", t.cvtHotSeconds.toDouble(), "s"),
            Row("trip_cvt_vhot_s", "trip", "CVT >=110C seconds", t.cvtVeryHotSeconds.toDouble(), "s"),
        )
        t.scores.forEach { (style, score) -> rows += Row("score_${style.name}", "driving_score", style.name, score?.toDouble(), "/100") }
        t.motion?.let { m -> rows += listOf(
            Row("g_brake", "gforce", "Peak braking", m.peakBrake, "g"),
            Row("g_accel", "gforce", "Peak acceleration", m.peakAccel, "g"),
            Row("g_side", "gforce", "Peak cornering", m.peakSide, "g"),
            Row("harsh_brakes", "gforce", "Harsh brakes", m.harshBrakes.toDouble(), "count"),
            Row("harsh_accels", "gforce", "Harsh starts", m.harshAccels.toDouble(), "count"),
            Row("harsh_corners", "gforce", "Harsh corners", m.harshCorners.toDouble(), "count")) }
        rows += GpsSpeed.snapshotRows()
        recordEvent(ctx, "trip", rows, ObdSession.state.value, t)
    }

    private fun uploadAsync(ctx: Context) {
        if (networkAvailable && enabled(ctx)) TelemetryJob.schedule(ctx.applicationContext)
    }

    fun uploadQueued(ctx: Context): Pair<Int, Int> {
        val q = queue(ctx)
        if (!networkAvailable) return 0 to q.count()
        val result = q.drain { token, line ->
            val obj = try { JSONObject(line) } catch (_: org.json.JSONException) { throw ConsentQueue.Rejected() }
            fun mark(state: String) {
                if (obj.has("localStart")) receipt(ctx,token,obj.getLong("localStart"),obj.getLong("localEnd"),state)
            }
            try {
                val readings = obj.getJSONObject("readings")
                val all = readings.getJSONArray("readings")
                if (post(q, token, "/v1/sessions", obj.getJSONObject("session")) == null) return@drain false
                var i = 0
                while (i < all.length()) {
                    val batch = JSONArray()
                    var bytes = 0
                    while (batch.length() < BATCH && i < all.length()) {
                        val row = all.get(i)
                        val size = row.toString().toByteArray(Charsets.UTF_8).size + 1
                        if (batch.length() > 0 && bytes + size > 250_000) break
                        bytes += size
                        batch.put(row)
                        i++
                    }
                    val body = JSONObject().apply {
                        put("install_id", token)
                        put("session_id", readings.getString("session_id"))
                        put("readings", batch)
                        put("replace", i == batch.length())
                    }
                    if (post(q, token, "/v1/readings", body)?.optInt("inserted", -1) != batch.length())
                        return@drain false
                }
                mark("sent")
                true
            } catch (e: ConsentQueue.Rejected) {
                mark("failed")
                throw e
            }
        }
        if (result.first > 0 && enabled(ctx))
            AppPrefs.route(ctx).edit().putLong("sharing_last_sent", System.currentTimeMillis()).apply()
        return result
    }

    /** POSTs and returns the parsed JSON reply on 2xx, else null. */
    private fun post(q: ConsentQueue, token: String, path: String, body: JSONObject): JSONObject? {
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        return q.request(token, { conn.disconnect() }) {
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 10000; conn.readTimeout = 15000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                if (q.current() != token) return@request null
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode in setOf(400, 413, 422)) throw ConsentQueue.Rejected()
                if (conn.responseCode in 200..299)
                    JSONObject(conn.inputStream.bufferedReader().readText()) else null
            } catch (e: ConsentQueue.Rejected) { throw e }
            catch (_: Exception) { null } finally { conn.disconnect() }
        }
    }
}
