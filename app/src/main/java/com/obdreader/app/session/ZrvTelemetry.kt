package com.obdreader.app.session

import android.content.Context
import com.obdreader.app.obd.TripSummary
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import org.json.JSONObject

/** Opt-in trip summaries only. Old grant IDs are never used as bearer credentials. */
object ZrvTelemetry {
    private const val ENDPOINT = "https://zrv-sync-301.moustafa-magdi.workers.dev/v3/trip"
    private const val GRANT = "sharing_grant_v2"
    private const val KEY = "summary_capability_301"
    private const val LAST = "summary_sent_301"
    private var instance: ConsentQueue? = null

    @Synchronized private fun queue(ctx: Context): ConsentQueue {
        instance?.let { return it }
        return ConsentQueue(File(ctx.noBackupFilesDir,"sharing"), AppPrefs.route(ctx).getString(GRANT,null))
            .also { instance = it }
    }

    fun hasGrant(ctx: Context) = queue(ctx).current() != null
    fun enabled(ctx: Context) = !Updater.isPrivateBeta(ctx) && hasGrant(ctx) &&
        AppPrefs.route(ctx).getString(KEY,null)?.matches(Regex("[a-f0-9]{64}")) == true

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    internal fun digest(text: String) = hex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))

    @Synchronized fun setEnabled(ctx: Context, on: Boolean): Boolean {
        if (Updater.isPrivateBeta(ctx) && on) return false
        val q = queue(ctx)
        val p = AppPrefs.route(ctx)
        val editor = p.edit()
        if (on) {
            if (enabled(ctx)) return true
            val id = q.current() ?: UUID.randomUUID().toString()
            val key = hex(ByteArray(32).also { SecureRandom().nextBytes(it) })
            if (!editor.putString(GRANT,id).putString(KEY,key).commit()) {
                p.edit().remove(KEY).commit()
                return false
            }
            if (q.current() == null) q.adopt(id)
            if (q.count() > 0) TelemetryJob.schedule(ctx)
            return true
        }
        if (!ArchiveSync.enabled(ctx)) TelemetryJob.cancel(ctx)
        q.change(null)
        p.all.keys.filter { it.startsWith("sync19:") }.forEach { editor.remove(it) }
        return editor.remove(GRANT).remove(KEY).remove(LAST).remove("share_ownership_v2").commit()
    }

    @Synchronized private fun receipt(ctx: Context, grant: String, start: Long, end: Long, status: String) {
        if (queue(ctx).current() != grant) return
        val p = AppPrefs.route(ctx)
        val keys = p.all.keys.filter { it.startsWith("sync19:") }.sortedDescending()
        val editor = p.edit().putString("sync19:$start","$end|$status")
        keys.drop(250).forEach { editor.remove(it) }
        if (status == "sent") editor.putLong(LAST,System.currentTimeMillis())
        editor.apply()
    }

    fun summaryStatus(ctx: Context, from: Long, until: Long): String {
        if (!enabled(ctx)) return "off"
        return AppPrefs.route(ctx).all.mapNotNull { (key,v) ->
            if (!key.startsWith("sync19:")) return@mapNotNull null
            val start = key.substringAfter(':').toLongOrNull() ?: return@mapNotNull null
            val end = v.toString().substringBefore('|').toLongOrNull() ?: return@mapNotNull null
            if (start < until && end > from) v.toString().substringAfter('|') else null
        }.singleOrNull() ?: "unknown"
    }

    fun rejectedCount(ctx: Context) = queue(ctx).rejected()
    fun lastSent(ctx: Context) = AppPrefs.route(ctx).getLong(LAST,0L)
    fun pendingCount(ctx: Context) = queue(ctx).count()

    // Compatibility for diagnostic producers. These rows never enter the sync queue.
    data class Row(val pid: String, val kind: String, val label: String? = null,
        val value: Double? = null, val unit: String? = null, val raw: String? = null, val decoded: String? = null)

    private val fields = setOf("distance","driving_s","connected_s","idle_s","avg_speed","top_speed",
        "fuel","fuel_idle","hot_s","cvt_s","cvt_hot_s","cvt_vhot_s")

    @Synchronized fun recordTrip(ctx: Context, t: TripSummary) {
        if (!enabled(ctx) || ObdSession.state.value.isDemo || !t.isDrive) return
        val grant = queue(ctx).current() ?: return
        val values = JSONObject()
        fun add(name: String, number: Number?) {
            if (number != null && number.toDouble().isFinite() && number.toDouble() >= 0) values.put(name,number)
        }
        add("distance",t.distanceKm)
        add("driving_s",t.drivingSeconds)
        add("connected_s",t.connectedSeconds)
        add("idle_s",t.idleSeconds)
        add("top_speed",t.topSpeed)
        add("avg_speed",t.averageSpeed)
        add("fuel",t.fuelLitres)
        add("fuel_idle",t.fuelIdleLitres)
        add("hot_s",t.hotSeconds)
        add("cvt_s",t.cvtSeconds)
        add("cvt_hot_s",t.cvtHotSeconds)
        add("cvt_vhot_s",t.cvtVeryHotSeconds)
        val obj = JSONObject().put("localStart",t.startedAt).put("localEnd",t.endedAt).put("summary301",values)
        try {
            queue(ctx).append(grant,obj.toString())
            receipt(ctx,grant,t.startedAt,t.endedAt,"pending")
            TelemetryJob.schedule(ctx)
        } catch (_: java.io.IOException) {
            receipt(ctx,grant,t.startedAt,t.endedAt,"failed")
        }
    }

    internal fun payload(obj: JSONObject, grant: String): JSONObject {
        val values = JSONObject()
        val current = obj.optJSONObject("summary301")
        if (current != null) {
            for (field in fields) (current.opt(field) as? Number)?.let { values.put(field,it) }
        } else {
            val session = obj.getJSONObject("session")
            val readings = obj.getJSONObject("readings")
            if (session.optString("kind") != "trip" || session.optString("install_id") != grant ||
                readings.optString("install_id") != grant || session.getString("session_id") != readings.getString("session_id"))
                throw ConsentQueue.Rejected()
            val rows = readings.getJSONArray("readings")
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val pid = row.optString("pid")
                if (pid.startsWith("trip_") && pid.drop(5) in fields)
                    (row.opt("value") as? Number)?.let { values.put(pid.drop(5),it) }
            }
        }
        val start = obj.getLong("localStart")
        val end = obj.getLong("localEnd")
        if (!values.has("distance") || end < start) throw ConsentQueue.Rejected()
        return JSONObject().put("day",start/86400000L).put("event",digest("$grant/$start/$end")).put("values",values)
    }

    fun uploadQueued(ctx: Context): Pair<Int,Int> {
        val q = queue(ctx)
        if (!enabled(ctx)) return 0 to q.count()
        return q.drain { grant,line ->
            val key = AppPrefs.route(ctx).getString(KEY,null) ?: return@drain false
            val obj = try { JSONObject(line) } catch (_: org.json.JSONException) { throw ConsentQueue.Rejected() }
            val body = try { payload(obj,grant) } catch (_: org.json.JSONException) { throw ConsentQueue.Rejected() }
            val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
            q.request(grant,{ conn.disconnect() }) {
                try {
                    conn.requestMethod = "POST"
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = 10000
                    conn.readTimeout = 15000
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type","application/json")
                    conn.setRequestProperty("Authorization","Bearer $key")
                    conn.setRequestProperty("X-Installation",digest(key))
                    val bytes = body.toString().toByteArray()
                    conn.setFixedLengthStreamingMode(bytes.size)
                    if (q.current() != grant) return@request false
                    conn.outputStream.use { it.write(bytes) }
                    val code = conn.responseCode
                    if (code in setOf(400,409,413,422)) {
                        receipt(ctx,grant,obj.getLong("localStart"),obj.getLong("localEnd"),"failed")
                        throw ConsentQueue.Rejected()
                    }
                    if (code != 200) return@request false
                    val ack = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    if (ack.optString("event") != body.getString("event") || ack.opt("stored") !is Boolean) return@request false
                    receipt(ctx,grant,obj.getLong("localStart"),obj.getLong("localEnd"),"sent")
                    true
                } finally { conn.disconnect() }
            } == true
        }
    }
}
