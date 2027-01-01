package com.obdreader.app.session

import com.obdreader.app.obd.DriveClock
import com.obdreader.app.obd.SampleFreshness
import android.os.SystemClock
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.obdreader.app.obd.DtcLibrary
import com.obdreader.app.obd.Pids
import com.obdreader.app.obd.VinDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The last minute of every reading, kept for the Graphs tab so its history survives switching tabs. */
object LiveHistory {
    const val WINDOW_MS = 60_000L

    class Series {
        val times = ArrayDeque<Long>()
        val values = ArrayDeque<Double>()
    }

    private val series = mutableMapOf<String, Series>()
    private var started = false

    @Synchronized
    fun series(key: String): Series = series.getOrPut(key) { Series() }

    /** Starts collecting readings from [ObdSession]; safe to call more than once. */
    fun start() {
        if (started) return
        started = true
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            ObdSession.samples.collect { s ->
                synchronized(this@LiveHistory) {
                    val ser = series(s.key)
                    ser.times.addLast(s.timeMs)
                    ser.values.addLast(s.value)
                    while (ser.times.isNotEmpty() && s.timeMs - ser.times.first() > WINDOW_MS) {
                        ser.times.removeFirst(); ser.values.removeFirst()
                    }
                }
            }
        }
    }

    @Synchronized
    fun clear() = series.clear()
}

/**
 * Records a drive to a CSV file: one row every 200 ms with the latest value of every reading,
 * ready for Excel, Google Sheets or a data-logging tool.
 */
object LogRecorder {

    /** [withLocation]: the route is being saved into this drive's file too. */
    data class Recording(val file: File, val startedMs: Long, val rows: Int, val withLocation: Boolean = false)

    private const val ROW_MS = 200L

    private val _active = MutableStateFlow<Recording?>(null)
    val active: StateFlow<Recording?> = _active.asStateFlow()

    private var job: Job? = null
    private val policy = com.obdreader.app.obd.RecordingPolicy()

    fun connection(context: Context, state: ObdSession.State) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!state.isConnected) {
            policy.disconnected(now)
            return
        }
        val prefs = AppPrefs.route(context)
        if (policy.mayStart(now, state.isDemo, prefs.getBoolean(AppPrefs.AUTO_RECORD, true)) && _active.value == null)
            start(context, prefs.getBoolean(AppPrefs.ROUTE_YES, false))
    }

    private val columns: List<Pair<String, String>> =
        Pids.dashboard.map { it.hex to "${it.label} (${it.unit})" } + (com.obdreader.app.obd.Boost.KEY to "Boost (kPa)") + (ObdSession.VOLTAGE_KEY to "Battery (V)") +
            // G-force from the phone's motion sensor (blank until it has learned the mount, or with no sensor).
            (com.obdreader.app.obd.GForce.FORWARD_KEY to "Forward g (g)") + (com.obdreader.app.obd.GForce.SIDE_KEY to "Sideways g (g)")

    fun folder(context: Context): File = File(context.filesDir, "logs").apply { mkdirs() }

    /** Saved recordings, newest first. */
    fun saved(context: Context): List<File> =
        folder(context).listFiles { f -> f.extension == "csv" }?.sortedByDescending { it.lastModified() }.orEmpty()

    /** Starts recording; [withLocation] also saves the route (Latitude, Longitude) in this drive's file only. */
    @Synchronized fun start(context: Context, withLocation: Boolean = false) {
        if (_active.value != null) return
        // Reserve before activating route/service, so disk/full-name failure cannot leave either running.
        val stamp = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(Date())
        val file = try {
            com.obdreader.app.obd.DriveFileImport.reserve(folder(context), "OBD2Reader_$stamp")
        } catch (_: java.io.IOException) { null } ?: return
        policy.resume()
        val chosen = withLocation && AppPrefs.route(context).getBoolean(AppPrefs.ROUTE_YES, false)
        val located = policy.saveRoute(chosen, LocationFeed.permitted(context)) && LocationFeed.start(context)
        if (located) ObdConnectionService.start(context)
        val started = System.currentTimeMillis()
        val shareRecording = ArchiveSync.capture(context,ObdSession.state.value.isDemo)
        val startedMono = SystemClock.elapsedRealtime()
        val app = context.applicationContext
        val journal = AppPrefs.route(app)
        val marker = "archive302.open." + file.name
        journal.edit().putString(marker, (shareRecording?.generation ?: "-")+"|"+(shareRecording?.location == true)).apply()
        val correction = ZrvStore.correction(AppPrefs.of(app))
        context.getSharedPreferences("trip_edits", 0).edit().putString("car:" + file.name,
            AppPrefs.of(context).getString(com.obdreader.app.obd.CarProfiles.ACTIVE, null)).apply()
        _active.value = Recording(file, started, 0, located)
        val latest = mutableMapOf<String, Double>()
        val ticks = mutableMapOf<String,Long>()
        val origins = mutableMapOf<String,String>()
        val keys = columns.map { it.first } + listOf("CVT","FLOW")
        var fresh = false

        job = CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val out: BufferedWriter = file.bufferedWriter()
            val recording = coroutineContext[Job]
            val marks=java.util.concurrent.ConcurrentLinkedQueue<LinkJournal.Mark>()
            val eventClock=SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS",Locale.US)
            fun flushEvents() {
                while(true) {
                    val mark=marks.poll() ?: return
                    val ms=(mark.at-startedMono).coerceAtLeast(0)
                    out.write(eventClock.format(Date(started+ms))+","+String.format(Locale.US,"%.3f",ms/1000.0)+
                        ",".repeat(keys.size*3+1)+mark.type.code+(if(located) ",,," else ""))
                    out.newLine()
                    out.flush()
                }
            }
            try {
                out.write("Time,Seconds," + columns.joinToString(",") { csv(it.second) } + ",CVT temperature (C),Estimated fuel (L/h)," + keys.joinToString(",") { "Age ms " + it } + "," +
                    keys.joinToString(",") { "Source " + it } + ",Link event" + (if (located) ",Latitude,Longitude,Location accuracy (m)" else ""))
                out.newLine()
                out.flush()
                val checkpoints = com.obdreader.app.obd.DriveCheckpoint.Queue(file.length())
                LinkJournal.attach(marks)
                val temperature = launch { ObdSession.dashboardCvt.collect { } }
                val listener = launch {
                    ObdSession.samples.collect { s -> if (ObdSession.isCurrentSample(s)) synchronized(latest) {
                        latest[s.key] = s.value; ticks[s.key] = s.timeMs; origins[s.key] = s.source; fresh = true
                    } }
                }
                val stop = launch {
                    // Stop when the user disconnects; carry on through automatic reconnects.
                    var previous = ""
                    ObdSession.state.collect { s ->
                        val reason = when {
                            s.phase == ObdSession.Phase.WAITING && s.title == "Ignition off" -> "IGNITION"
                            s.phase == ObdSession.Phase.WAITING && s.title=="Bluetooth off" -> "BLUETOOTH"
                            s.phase == ObdSession.Phase.WAITING -> "LINK"
                            else -> s.phase.name
                        }
                        if (previous != reason) {
                            previous = reason
                            val seconds = (SystemClock.elapsedRealtime()-startedMono)/1000
                            runCatching { File(file.path+".events").apply {
                                if (length()<32768) appendText("$seconds $reason\n")
                            } }
                        }
                        if (!s.isConnected) synchronized(latest) { latest.clear(); ticks.clear(); origins.clear(); fresh=false }
                        if (s.phase == ObdSession.Phase.IDLE || s.phase == ObdSession.Phase.ERROR) recording?.cancel()
                    }
                }
                val clock = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                var rows = 0
                while (isActive) {
                    delay(ROW_MS)
                    if(rows>0) flushEvents()
                    val mono = SystemClock.elapsedRealtime()
                    val row = synchronized(latest) {
                        val state = ObdSession.state.value
                        if (!fresh || !state.isConnected) null else {
                            fresh = false
                            fun sample(key:String) = SampleFreshness.reading(key,latest[key],ticks[key],origins[key],mono)
                                ?: if (key in listOf("0C","10","0D") && !ticks.containsKey(key))
                                    state.freshSample(key,mono) else null
                            val rpm = sample("0C")?.value
                            keys.map { key -> when (key) {
                                "CVT" -> ObdSession.freshCvtSample(mono)?.let {
                                    SampleFreshness.reading(key,it.degrees,it.time,"HONDA_UDS:222301_INFERRED",mono)
                                }
                                "FLOW" -> if (SampleFreshness.running(rpm)) sample("10")?.let { maf ->
                                    SampleFreshness.reading("FLOW",com.obdreader.app.obd.FuelMath.flowLph(
                                        maf.value,sample("24")?.value,correction),maf.sampledAt,"ESTIMATED:MAF",mono)
                                } else null
                                ObdSession.VOLTAGE_KEY -> {
                                    val v = sample(key)
                                    if (state.supported?.contains(0x42) == true)
                                        v?.takeIf { it.source != "ADAPTER:ATRV" && it.value in 8.0..16.0 }
                                    else v
                                }
                                else -> sample(key)
                            } }
                        }
                    } ?: continue
                    val now = System.currentTimeMillis()
                    val values = row.map { it?.value }
                    out.write(clock.format(Date(now)) + "," + String.format(Locale.US, "%.3f", (mono - startedMono) / 1000.0) + "," +
                        values.take(columns.size).joinToString(",") { v -> v?.let { String.format(Locale.US, "%.2f", it) } ?: "" })
                    // Keep value, source, and timestamp from one snapshot; no second asynchronous read.
                    for (reading in values.drop(columns.size)) {
                        out.write("," + (reading?.let { String.format(Locale.US, "%.4f", it) } ?: ""))
                    }
                    out.write("," + row.joinToString(",") { it?.age(mono)?.toString() ?: "" })
                    out.write("," + row.joinToString(",") { it?.source?.let { csv(it) } ?: "" })
                    out.write(",") // Link event is populated only on separate non-sample rows.
                    if (located) {
                        // Blank when there's no recent fix, never an old position.
                        val fix = if (AppPrefs.route(context).getBoolean(AppPrefs.ROUTE_YES, false))
                            LocationFeed.current() else null
                        out.write(if (fix == null) ",,," else String.format(Locale.US, ",%.6f,%.6f,%s", fix.latitude, fix.longitude, fix.accuracyM?.let { String.format(Locale.US, "%.0f", it) } ?: ""))
                    }
                    out.newLine()
                    rows++
                    if (rows % 5 == 0) out.flush()
                    if (rows % 1500 == 0 && shareRecording != null) {
                        val end = file.length()
                        checkpoints.offer(end)
                        ArchiveSync.checkpoint(app,file,shareRecording,checkpoints,started)
                    }
                    _active.value = Recording(file, started, rows, located)
                }
                temperature.cancel(); listener.cancel(); stop.cancel()
            } finally {
                LinkJournal.detach(marks)
                if ((_active.value?.rows ?: 0)>0) flushEvents()
                out.flush()
                out.close()
                // Nothing was recorded (never connected): don't leave an empty file behind.
                if ((_active.value?.rows ?: 0) == 0) file.delete()
                if (located) LocationFeed.stop()
                // The service was only kept for the route: let it go if the car is disconnected too.
                if (located && !ObdSession.isActive) ObdConnectionService.stop(context)
                _active.value = null
                if (!file.isFile || shareRecording==null || ArchiveSync.closed(app,file,shareRecording))
                    journal.edit().remove(marker).apply()
            }
        }
    }

    // Keep the original bytes. A new connection gets a new time origin and consent snapshot.
    @Synchronized fun recover(app:Context) {
        val prefs = AppPrefs.route(app)
        val prefix = "archive302.open."
        for ((name,raw) in prefs.all) {
            if (!name.startsWith(prefix)) continue
            val base = name.removePrefix(prefix)
            if (!com.obdreader.app.obd.BackupFile.isDriveName(base)) continue
            val file = File(folder(app),base)
            if (_active.value?.file==file) continue
            val fields = raw.toString().split('|')
            if (file.isFile) {
                runCatching { File(file.path+".events").appendText("- RECOVERED\n") }
                if (fields.first()==ArchiveSync.capture(app,false)?.generation &&
                    ArchiveSync.status(app,file)=="local" &&
                    !ArchiveSync.enqueue(app,file,fields.getOrNull(1)=="true")) continue
            }
            prefs.edit().remove(name).apply()
        }
    }

    fun stop() {
        policy.stop()
        job?.cancel()
        job = null
    }

    private fun csv(s: String) = if (s.contains(',') || s.contains('"')) "\"" + s.replace("\"", "\"\"") + "\"" else s
}

/** Sharing files and reports through Android's share sheet (email, Drive, messages and so on). */
object Exports {

    private fun authority(context: Context) = "${context.packageName}.files"

    /** [text]: the post's caption, for apps that take one (Instagram, X, WhatsApp and the like). */
    fun share(context: Context, file: File, mime: String, subject: String, text: String? = null) {
        val uri = FileProvider.getUriForFile(context, authority(context), file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            text?.let { putExtra(Intent.EXTRA_TEXT, it) }
            clipData = ClipData.newRawUri(subject, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, subject).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Deletes the temporary copies made for sharing, so a report or log isn't kept after it's been sent. */
    fun cleanUp(context: Context) {
        File(context.cacheDir, "exports").listFiles()?.forEach { it.delete() }
    }

    /** Keeps a copy of a picture in Pictures › OBD2 Reader, so it's in the gallery too (Android 10 and later). */
    fun saveToPictures(context: Context, file: File) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, file.name)
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/OBD2 Reader")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
        }
    }

    /**
     * Saves a copy of [file] to Downloads › OBD2 Reader (Android 10 and later). Returns false if
     * it couldn't, so the caller can let the user pick a folder instead.
     */
    fun saveToDownloads(context: Context, file: File, mime: String): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return false
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(android.provider.MediaStore.Downloads.MIME_TYPE, mime)
            put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/OBD2 Reader")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } != null
        } catch (e: Exception) {
            resolver.delete(uri, null, null); false
        }
    }

    fun exportFile(context: Context, name: String): File =
        File(File(context.cacheDir, "exports").apply { mkdirs() }, name)

    /**
     * The VIN lines for a report: the VIN from the user's plate if they entered one, and what the
     * car's engine computer sent when that's different, so a mechanic sees both.
     */
    fun vinLines(context: Context, carVin: String?): List<String> {
        val prefs = AppPrefs.of(context)
        val user = AppPrefs.userVin(prefs)
        // Hide VIN: the serial number (or the whole VIN) is left out, as the user chose.
        val mode = AppPrefs.vinPrivacy(prefs)
        if (mode == com.obdreader.app.obd.VinPrivacy.Mode.HIDDEN) return if (user != null || carVin != null) listOf("VIN: hidden (Hide VIN is on)") else emptyList()
        val show = { v: String -> com.obdreader.app.obd.VinPrivacy.mask(v, mode) }
        val note = if (mode == com.obdreader.app.obd.VinPrivacy.Mode.PARTIAL) " (last 6 hidden)" else ""
        return when {
            user != null -> listOfNotNull("VIN: ${show(user)}$note (from the VIN plate)",
                carVin?.takeIf { it != user }?.let { "VIN reported by the car's engine computer: ${show(it)}$note" })
            carVin != null -> listOf("VIN: ${show(carVin)}$note" + if (carVin.length == 17 && !VinDecoder.isValid(carVin)) " (fails its check digit, so it may not be this car's)" else "")
            else -> emptyList()
        }
    }

    /** The VINs the app knows (the car's and the one entered from the plate), for taking them out of logs. */
    fun knownVins(context: Context, carVin: String?): List<String> = listOfNotNull(carVin, AppPrefs.userVin(AppPrefs.of(context)))

    /** A plain-text report of the car's trouble codes with full explanations, for a mechanic or a forum post. */
    fun codeReport(context: Context, s: ObdSession.State, carLabel: String?): File {
        val codes = s.codes
        val stamp = SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date())
        val text = buildString {
            appendLine("OBD2 Reader trouble code report")
            appendLine("Date: $stamp")
            val info = ObdSession.vinFor(context)?.let { VinDecoder.decode(it) }
            val vehicle = listOfNotNull(info?.make, info?.modelYear?.let { "$it model year" }).joinToString(", ")
            if (vehicle.isNotEmpty()) appendLine("Vehicle: $vehicle")
            if (carLabel != null) appendLine("Car chosen in the app: $carLabel")
            vinLines(context, s.vin).forEach { appendLine(it) }
            s.summary?.let { appendLine("Adapter and protocol: $it") }
            com.obdreader.app.obd.BatteryCheck.parseHistory(AppPrefs.of(context).getString(AppPrefs.BATTERY_CHECKS, null)).firstOrNull()?.let {
                appendLine("Battery check: ${it.rating.label}. ${it.summary()}, ${SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(it.atMs))}")
            }
            // A used-car check: whether the codes look recently cleared (read with the codes).
            s.cleared?.let { c ->
                appendLine()
                c.reportLines().forEach { appendLine(it) }
            }
            appendLine()
            if (codes == null || codes.total == 0) {
                appendLine("No trouble codes stored or pending.")
                codes?.let { permanentLines(it).forEach { l -> appendLine(l) } }
                historyLines(context).forEach { appendLine(it) }
                return@buildString
            }
            appendLine("${codes.total} trouble codes (${codes.stored.size} stored, ${codes.pending.size} pending)")
            fun section(code: String, stored: Boolean) {
                val d = DtcLibrary.lookup(code, ObdSession.carMake(context), ObdSession.carYear(context), ObdSession.carModel(context), ObdSession.carEngine(context))
                appendLine()
                appendLine("$code  ${d.title}")
                appendLine("Status: " + if (stored) "Stored, check-engine light on" else "Pending, not yet confirmed")
                appendLine("Urgency: ${d.severity.label}. ${d.severity.advice}")
                if (d.system.isNotEmpty()) appendLine("Type: ${d.system}")
                appendLine("What it means: ${d.meaning}")
                if (d.symptoms.isNotEmpty()) { appendLine("You might notice:"); d.symptoms.forEach { appendLine("  - $it") } }
                if (d.causes.isNotEmpty()) { appendLine("Common causes:"); d.causes.forEach { appendLine("  - $it") } }
                if (d.checks.isNotEmpty()) { appendLine("What to check:"); d.checks.forEachIndexed { i, c -> appendLine("  ${i + 1}. $c") } }
                codes.freezeFrame?.takeIf { stored && it.code == code }?.let { f ->
                    appendLine("Freeze frame (the engine when this code was stored):")
                    f.lines().forEach { appendLine("  - $it") }
                }
            }
            codes.stored.forEach { section(it, true) }
            codes.pending.forEach { section(it, false) }
            permanentLines(codes).forEach { appendLine(it) }
            historyLines(context).forEach { appendLine(it) }
            appendLine()
            appendLine("Explanations are general guidance for generic OBD2 codes. Confirm with a mechanic before replacing parts.")
        }
        return exportFile(context, "OBD2Reader_codes_${SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())}.txt").apply { writeText(text) }
    }

    /** The report's permanent codes, when the car reports them. */
    private fun permanentLines(codes: ObdSession.Codes): List<String> {
        val p = codes.permanent ?: return emptyList()
        return listOf("", if (p.isEmpty()) "Permanent codes: none." else "Permanent codes: ${p.joinToString(", ")}. The engine computer keeps these until its own test shows the fault is fixed; no scan tool can clear them.")
    }

    /** The report's code history: this car's codes seen before, from the phone's history. */
    private fun historyLines(context: Context): List<String> {
        val all = com.obdreader.app.obd.CodeHistory.parse(AppPrefs.of(context).getString(AppPrefs.CODE_HISTORY, null))
        val mine = com.obdreader.app.obd.CodeHistory.forCar(all, ObdSession.historyCar(context))
        if (mine.isEmpty()) return emptyList()
        val day = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        return listOf("", "Code history (codes this phone has seen on this car):") + mine.map { e ->
            "  ${e.code}  ${com.obdreader.app.obd.CodeHistory.describe(e) { day.format(Date(it)) }}"
        }
    }

    /** The raw adapter conversation, for troubleshooting a stubborn adapter or car. The VIN is hidden as Hide VIN says. */
    fun adapterLog(context: Context, rawLines: List<String>, s: ObdSession.State): File {
        val lines = com.obdreader.app.obd.VinPrivacy.scrubLog(rawLines, AppPrefs.vinPrivacy(AppPrefs.of(context)), knownVins(context, s.vin))
        val text = buildString {
            appendLine("OBD2 Reader adapter log, ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())}")
            appendLine("State: ${s.title}. ${s.detail}")
            s.summary?.let { appendLine("Adapter and protocol: $it") }
            appendLine()
            appendLine("Recent connection events (epoch ms, locally retained)")
            appendLine(LinkJournal.history(context))
            lines.forEach { appendLine(it) }
        }
        return exportFile(context, "OBD2Reader_adapter_log.txt").apply { writeText(text) }
    }
}

/**
 * Scores the current drive (see [DrivingScore]) from the live readings, in memory only: nothing
 * about the drive is saved. A new connection starts a new drive.
 */
object DriveScorer {

    private val score = com.obdreader.app.obd.DrivingScore()
    /** ZR-V Health v2: estimated fuel + usage severity for the current drive. */
    private val fuelTracker = com.obdreader.app.obd.FuelTripTracker()
    private var demoTrip = false
    private var connected = DriveClock()
    private val times = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun fresh(key: String, at: Long) = latest[key]?.takeIf {
        times[key]?.let { t -> at-t in 0L..SampleFreshness.maxAge(key) } == true
    }
    fun freshFlowSample(now:Long): SampleFreshness.Reading? {
        val state = ObdSession.state.value
        if (!state.isConnected || !SampleFreshness.running(fresh("0C",now)) ||
            !SampleFreshness.running(state.freshReading("0C",now))) return null
        val fuel = _liveFuel.value ?: return null
        return SampleFreshness.reading("FLOW",fuel.flowLph,fuel.flowAtMs,"ESTIMATED:MAF",now)
    }
    fun freshFlow(): Double? = freshFlowSample(SystemClock.elapsedRealtime())?.value

    data class LiveFuel(val flowLph: Double?, val tripLitres: Double, val tripAvgL100: Double?, val idleLitres: Double,
                        val coveragePct: Int? = null, val flowAtMs:Long? = null)
    private val _liveFuel = MutableStateFlow<LiveFuel?>(null)
    val liveFuel: StateFlow<LiveFuel?> = _liveFuel.asStateFlow()
    private val _results = MutableStateFlow<Map<com.obdreader.app.obd.DrivingScore.Style, com.obdreader.app.obd.DrivingScore.Result>>(emptyMap())
    val results: StateFlow<Map<com.obdreader.app.obd.DrivingScore.Style, com.obdreader.app.obd.DrivingScore.Result>> = _results.asStateFlow()

    private val _topSpeed = MutableStateFlow<Double?>(null)
    /** The highest speed since the app connected (ignition-off pauses don't reset it), in km/h. */
    val topSpeed: StateFlow<Double?> = _topSpeed.asStateFlow()

    private val _lastTrip = MutableStateFlow<com.obdreader.app.obd.TripSummary?>(null)
    /** The drive that just ended (when the connection closes), for the trip summary. */
    val lastTrip: StateFlow<com.obdreader.app.obd.TripSummary?> = _lastTrip.asStateFlow()
    private var tripStart = 0L
    private var sampleLossStart = 0L
    private var tripEnded = true
    /** When the ignition went off during this drive with the adapter still connected, while it's off. */
    private var ignitionWait=false
    private var offSince: Long? = null
    private var appContext: Context? = null

    fun learningReady(): Boolean {
        if (tripEnded) return true
        val elapsed = connected.elapsed(SystemClock.elapsedRealtime())
        return ObdSession.missedSampleCount() == sampleLossStart &&
            (elapsed<5000L || fuelTracker.coveredUntil(elapsed) && DriveClock.reliable(elapsed, score.result(com.obdreader.app.obd.DrivingScore.Style.values().first()).connectedSeconds*1000L, fuelTracker.pairedMs))
    }

    private fun newTrip(demo: Boolean) {
        if (!demo && appContext?.let { ZrvStore.recover(it) } == false) return
        demoTrip = demo
        LinkJournal.resetReport()
        sampleLossStart = ObdSession.missedSampleCount()
        appContext?.let { ZrvStore.beginDrive(AppPrefs.of(it), demo) }
        connected = DriveClock(); times.clear()
        score.reset(); fuelTracker.reset(); latest.clear(); _topSpeed.value = null; _liveFuel.value = null; publish(force = true)
        PhoneMotion.newDrive()
        tripStart = System.currentTimeMillis(); tripEnded = false; offSince = null
    }

    /**
     * Sums up the drive that ended at [endedAt] and keeps it as the last drive on the phone straight
     * away, so its summary (and its drive card, with the route) is there even if the app wasn't on
     * screen when the drive ended.
     */
    private fun endTrip(endedAt: Long) {
        if (tripEnded) return
        tripEnded = true
        _liveFuel.value = null
        if (demoTrip) return
        val all = com.obdreader.app.obd.DrivingScore.Style.values().associateWith { score.result(it) }
        // The car it was driven in (switching cars needs the app disconnected, so it's the same car all drive).
        val prefs = appContext?.let { AppPrefs.of(it) }
        val car = prefs?.let { AppPrefs.savedCar(it)?.label }
        val carId = if (prefs != null && car != null) CarGarage.load(prefs).active else null
        val baseTrip = com.obdreader.app.obd.TripSummary.from(all.values.first(), all, tripStart, maxOf(endedAt, tripStart), PhoneMotion.drive(), carId, car)
        // ZR-V Health v2: attach estimated fuel/usage, advance the estimated odometer and the
        // calibration total. Demo/replay drives never touch the real car's numbers.
        val fuel = fuelTracker.snapshot()
        val correction = prefs?.let { ZrvStore.correction(it) } ?: 1.0
        val connectedMs = connected.elapsed(SystemClock.elapsedRealtime())
        val reliableFuel = fuelTracker.coveredUntil(connectedMs) && ObdSession.missedSampleCount() == sampleLossStart &&
            DriveClock.reliable(connectedMs,baseTrip.connectedSeconds*1000L,fuelTracker.pairedMs)
        val trip = baseTrip.copy(
            linkDelays=LinkJournal.delays, linkResumes=LinkJournal.recoveries, autoEnded=LinkJournal.arrived,
            connectedSeconds = (connectedMs/1000).toInt(),
            fuelLitres = fuel.litresRaw.takeIf { reliableFuel && it > 0 }?.times(correction),
            fuelIdleLitres = fuel.idleLitresRaw.takeIf { reliableFuel && it > 0 }?.times(correction),
            fuelCoveragePct = connectedMs.takeIf { it > 0 }?.let {
                (100.0 * minOf(baseTrip.connectedSeconds*1000L,fuelTracker.pairedMs) / it).toInt().coerceIn(0,100)
            },
            fuelObservedRawLitres = fuel.litresRaw,
            fuelEstimatorVersion = "v3-maf",
            coldStart = fuel.coldStart, highLoadSeconds = fuel.highLoadSeconds, hotSeconds = fuel.hotSeconds,
            cvtSeconds = fuel.cvtSeconds, cvtHotSeconds = fuel.cvtHotSeconds, cvtVeryHotSeconds = fuel.cvtVeryHotSeconds,
        )
        val context = appContext ?: return
        if (!ZrvStore.finishDrive(context,trip,fuel.litresRaw,reliableFuel)) {
            android.widget.Toast.makeText(context, AppLanguage.t("تعذر حفظ الرحلة. راجع مساحة التخزين وأعد فتح التطبيق.","Drive save incomplete. Check storage and reopen the app."),android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (!trip.isDrive) return
        appContext?.let { ZrvTelemetry.recordTrip(it, trip) }
        _lastTrip.value = trip
    }

    private var started = false
    private val latest = java.util.concurrent.ConcurrentHashMap<String, Double>()
    private var lastPublish = 0L

    /** Sets the redline used by the Racing score (from the car the user chose). */
    fun setRedline(rpm: Float) { score.redline = rpm }

    /** Where the last drive is kept, so its summary can still be shown after the app was closed. */
    const val PREF_LAST_TRIP = "last_trip"
    /** Every drive's summary (no location), newest first: see [com.obdreader.app.obd.TripHistory]. */
    const val PREF_TRIP_HISTORY = "trip_history"

    fun start(context: Context? = null) {
        context?.let { appContext = it.applicationContext; PhoneMotion.start(it) }
        if (started) return
        started = true
        appContext?.let { ZrvStore.recover(it) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope.launch(Dispatchers.IO) {
            val ctx = appContext ?: return@launch
            if ((ZrvTelemetry.enabled(ctx) && ZrvTelemetry.pendingCount(ctx)>0) || ArchiveSync.pairing(ctx) || ArchiveSync.count(ctx)>0 || ArchiveSync.fuelCounts(ctx).first>0) TelemetryJob.schedule(ctx)
        }
        scope.launch {
            var last: ObdSession.Phase? = null
            ObdSession.state.collect { s ->
                if (s.phase != last) appContext?.let { LogRecorder.connection(it, s) }
                if (s.phase == ObdSession.Phase.CONNECTING && (last == null || last == ObdSession.Phase.IDLE || last == ObdSession.Phase.ERROR)) {
                    newTrip(s.isDemo)
                }
                // Back from ignition off: the same drive after a short stop, a new one after a long one.
                if (s.phase == ObdSession.Phase.CONNECTED) {
                    if (tripEnded) newTrip(s.isDemo)
                    if (offSince != null) sampleLossStart = -1
                    offSince = null
                }
                connected.transition(s.isConnected, SystemClock.elapsedRealtime())
                if (last == ObdSession.Phase.CONNECTED && !s.isConnected) {
                    score.interruptSamples(); fuelTracker.interruptSamples()
                    latest.clear(); times.clear(); _liveFuel.value = null
                }
                if (s.phase == ObdSession.Phase.WAITING && offSince == null && last == ObdSession.Phase.CONNECTED) {
                    ignitionWait=s.title=="Ignition off"
                    offSince = System.currentTimeMillis()
                }
                if(s.phase==ObdSession.Phase.WAITING) {
                    if(!ignitionWait && s.title=="Ignition off") offSince=System.currentTimeMillis()
                    ignitionWait=s.title=="Ignition off"
                }
                // The drive ends when the connection closes (Disconnect, or the car stayed off).
                val wasOn = last == ObdSession.Phase.CONNECTED || last == ObdSession.Phase.WAITING
                if ((wasOn || offSince!=null) && (s.phase == ObdSession.Phase.IDLE || s.phase == ObdSession.Phase.ERROR)) {
                    endTrip(offSince ?: System.currentTimeMillis())
                    offSince = null
                }
                last = s.phase
            }
        }
        // It also ends once the ignition has been off for a while with the adapter still connected
        // (many cars keep the OBD2 port powered). Before, only Disconnect ended a drive, so one that
        // ended with the car simply switched off never got its summary.
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(15_000)
                val off = offSince ?: continue
                if (ignitionWait && !tripEnded && com.obdreader.app.obd.TripRules.endedByIgnitionOff(off, System.currentTimeMillis())) endTrip(off)
            }
        }
        scope.launch {
            ObdSession.samples.collect { s ->
                if (tripEnded || !ObdSession.isCurrentSample(s) || ObdSession.state.value.isDemo != demoTrip) return@collect
                val at = s.timeMs
                latest[s.key] = s.value
                times[s.key] = at
                if (s.key == "0C" && !SampleFreshness.running(s.value)) {
                    fuelTracker.interruptSamples()
                    _liveFuel.value = _liveFuel.value?.copy(flowLph=null,flowAtMs=null)
                }
                val gps = if (demoTrip) null else GpsSpeed.reliableSpeed()
                val fallback = s.key == "10" && gps != null && (times["0D"]?.let { at-it > 2000 } ?: true)
                if (s.key == "0D" || fallback) {
                    score.update(at, if (fallback) gps else s.value, fresh("0C",at), fresh("11",at),
                        fresh("04",at), fresh("05",at), fresh("5C",at), DriveClock.MAX_MS)
                    _topSpeed.value = score.topSpeed
                    publish()
                }
                // Airflow has its own clock. A late speed reply must not discard fuel.
                if (s.key == "10") {
                    val speed = if (fallback) gps else fresh("0D",at)
                    val pairedBefore = fuelTracker.pairedMs
                    fuelTracker.update(at, s.value, fresh("24",at), speed, fresh("0C",at),
                        fresh("04",at), fresh("70",at), fresh("05",at),
                        ObdSession.freshCvt() ?: fresh(com.obdreader.app.obd.MakerLive.TRANS_TEMP,at), DriveClock.MAX_MS)
                    fuelTracker.observeCoverage(connected.elapsed(at),fuelTracker.pairedMs > pairedBefore)
                    val snap = fuelTracker.snapshot()
                    if (!demoTrip) appContext?.let { ZrvStore.sample(AppPrefs.of(it), snap.litresRaw, s.timeMs, fuelTracker.pairedKm) }
                    val correction = appContext?.let { ZrvStore.correction(AppPrefs.of(it)) } ?: 1.0
                    _liveFuel.value = LiveFuel(
                        if ((fresh("0C",at) ?: 0.0)>400) com.obdreader.app.obd.FuelMath.flowLph(s.value, fresh("24",at), correction) else null,
                        snap.litresRaw * correction, snap.avgL100(correction), snap.idleLitresRaw * correction,
                        connected.elapsed(at).takeIf { it > 0 }?.let { elapsed ->
                            (100.0 * fuelTracker.pairedMs / elapsed).toInt().coerceIn(0,100)
                        }, at,
                    )
                    _topSpeed.value = score.topSpeed
                    publish()
                }
            }
        }
    }

    private fun publish(force: Boolean = false) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastPublish < 500) return
        lastPublish = now
        _results.value = com.obdreader.app.obd.DrivingScore.Style.values().associateWith { score.result(it) }
    }
}
