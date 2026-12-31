package com.obdreader.app.session


import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.obdreader.app.obd.AdapterTimeoutException
import com.obdreader.app.obd.CarCoverage
import com.obdreader.app.obd.ChargingStatus
import com.obdreader.app.obd.ElmParser
import com.obdreader.app.obd.LockedAdapters
import com.obdreader.app.obd.BleTransport
import com.obdreader.app.obd.BluetoothTransport
import com.obdreader.app.obd.DemoTransport
import com.obdreader.app.obd.RecordingTransport
import com.obdreader.app.obd.ReplayTransport
import com.obdreader.app.obd.ReplyRecorder
import com.obdreader.app.obd.ElmClient
import com.obdreader.app.obd.ModuleScan
import com.obdreader.app.obd.IgnitionOffException
import com.obdreader.app.obd.EngineLink
import com.obdreader.app.obd.MotionRecovery
import com.obdreader.app.obd.LinkEvent
import com.obdreader.app.obd.IgnitionWait
import com.obdreader.app.obd.IgnitionWatch
import com.obdreader.app.obd.LiveReads
import com.obdreader.app.obd.LivePollPlan
import com.obdreader.app.obd.SampleFreshness
import com.obdreader.app.obd.ReconnectLoop
import com.obdreader.app.obd.ObdException
import com.obdreader.app.obd.ObdProtocols
import com.obdreader.app.obd.ObdTransport
import com.obdreader.app.obd.Pid
import com.obdreader.app.obd.Boost
import com.obdreader.app.obd.Pids
import com.obdreader.app.obd.PollPace
import com.obdreader.app.obd.ReconnectPolicy
import com.obdreader.app.obd.DtcLibrary
import com.obdreader.app.obd.VehicleCatalog
import com.obdreader.app.obd.WifiTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The one connection to the car, shared by the phone screens, the Android Auto
 * screen and the background service. It lives for the whole app process, so it
 * survives the phone screen turning off, the app going to the background and
 * style changes.
 *
 * With "Reconnect automatically" on, a lost connection isn't the end: if the car goes
 * quiet (ignition off) the app keeps the adapter link and resumes the moment the car
 * answers again; if the link itself drops, it keeps reconnecting to the same adapter,
 * using the protocol that worked last time, until it gets through or 30 minutes pass.
 */
object ObdSession {

    enum class Phase { IDLE, CONNECTING, CONNECTED, WAITING, ERROR }

    data class Codes(
        val stored: List<String>,
        val pending: List<String>,
        val freezeFrame: com.obdreader.app.obd.FreezeFrame? = null,
        /** Permanent codes (service 0A); null when the car doesn't report them. Not counted in [total]: they stay after a repair until the car's own test passes. */
        val permanent: List<String>? = null,
        val readAt: Long = System.currentTimeMillis(),
    ) {
        val total: Int get() = stored.size + pending.size
    }

    data class State(
        val phase: Phase = Phase.IDLE,
        val linkDelayed:Boolean=false,
        val title: String = AppLanguage.t("غير متصل","Not connected"),
        val detail: String = IDLE_HINT,
        val adapterName: String? = null,
        val isDemo: Boolean = false,
        /** Latest values keyed by PID hex (e.g. "0C") or [VOLTAGE_KEY]; null means the car didn't answer. */
        val readings: Map<String, Double?> = emptyMap(),
        val sampledAt: Map<String, Long> = emptyMap(),
        /** Actual source of each displayed sample (e.g. ECU:66 for MAF displayed as 10). */
        val sampleSource: Map<String, String> = emptyMap(),
        val unsupported: Set<String> = emptySet(),
        /** Readings shown through a stand-in, with the stand-in's name ("11" to "Accelerator pedal"). */
        val standIns: Map<String, String> = emptyMap(),
        /** Whether the battery looks like it's charging, estimated from voltage and engine speed (null until known). */
        val charging: ChargingStatus.State? = null,
        val protocolCode: String? = null,
        val summary: String? = null,
        val vin: String? = null,
        val vinChecked: Boolean = false,
        /** The battery check from the engine starting during this connection, if it was caught. */
        val batteryCheck: com.obdreader.app.obd.BatteryCheck.Result? = null,
        val codes: Codes? = null,
        /** Readings per second over the last few seconds, for the Graphs tab. */
        val rate: Double = 0.0,
        /** The standard readings (service 01 PIDs) the car says it supports; null until known, or if the car won't say. */
        val supported: Set<Int>? = null,
        /** Names to use instead of a reading's usual one on this car (oxygen sensors on four-bank engines), by key. */
        val relabels: Map<String, String> = emptyMap(),
        /** The "codes recently cleared?" check, once read on this connection. */
        val cleared: com.obdreader.app.obd.ClearedCheck? = null,
    ) {
        val isConnected: Boolean get() = phase == Phase.CONNECTED
        fun freshReading(key: String, now: Long, maxAgeMs: Long = SampleFreshness.maxAge(key)): Double? =
            readings[key]?.takeIf { it.isFinite() && sampledAt[key]?.let { t -> now - t in 0L..maxAgeMs } == true }
        fun freshSample(key:String, now:Long) =
            SampleFreshness.reading(key, readings[key], sampledAt[key], sampleSource[key], now)
        fun voltageAt(now:Long) = SampleFreshness.voltage(freshSample("42",now),
            freshSample(VOLTAGE_KEY,now), supported?.contains(0x42) == true)
    }

    /** One timestamped reading, for live graphs and the recorder. */
    data class Sample(val key: String, val value: Double, val timeMs: Long, val source: String = "ECU_UNIDENTIFIED:$key", val connection: Int = -1)

    const val VOLTAGE_KEY = "VOLT"

    /**
     * Voltage to trust for alerts/health: control-module PID 42 first, then the adapter's
     * ATRV only when plausible (<=15.5 V). Generic ELM327 clones report an uncalibrated
     * 17.2 V on a healthy car, which must never drive a charging warning.
     */
    fun trustedVoltage(readings: Map<String, Double?>): Double? =
        readings["42"]?.takeIf { it in 8.0..16.0 }
            ?: readings[VOLTAGE_KEY]?.takeIf { it in 8.0..15.5 }
    val IDLE_HINT: String get() = AppLanguage.t("وصّل الأدابتر بالعربية وشغّل الكونتاكت، أو جرّب وضع العرض التجريبي.","Plug your adapter into the car and turn the ignition on, or try demo mode.")
    private const val MAX_LOG_LINES = 200
    /** Shown when the connection stopped over a problem in the app itself, not the adapter or the car. */
    val UNEXPECTED_ERROR: String get() = AppLanguage.t("حصلت مشكلة في البرنامج. دوس اتصال وحاول تاني، ولو استمرت شارك سجل الأدابتر من تبويب التشخيص.","Something went wrong in the app. Tap Connect to try again. If it keeps happening, share the adapter log from the Diagnostics tab with the developer.")
    private const val FIRST_CODE_CHECK_MS = 8_000L
    private const val MISSES_BEFORE_NA = 3
    /** How often the codes are read again while connected, so a new one shows up within half a minute. */
    private const val CODE_CHECK_MS = 30_000L

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    /**
     * The last trouble-code read, decoded. Live polling fills the log within seconds, so this is
     * kept separately and shown above the log, and included when the log is shared.
     */
    private val _codeLog = MutableStateFlow<List<String>>(emptyList())
    val codeLog: StateFlow<List<String>> = _codeLog.asStateFlow()

    /** The decoded codes followed by the raw adapter conversation, as shown and shared. */
    fun fullLog(codes: List<String> = _codeLog.value, lines: List<String> = _log.value): List<String> =
        com.obdreader.app.obd.LogWindow.join(codes, lines)

    private val _samples = MutableSharedFlow<Sample>(extraBufferCapacity = 512)
    /** Every reading as it arrives, with its time. */
    val samples: SharedFlow<Sample> = _samples.asSharedFlow()
    private val lostSamples = java.util.concurrent.atomic.AtomicLong()
    fun missedSampleCount(): Long = lostSamples.get()
    private fun emitSample(sample: Sample) {
        if (!_samples.tryEmit(sample.copy(connection = generation))) lostSamples.incrementAndGet()
    }
    fun isCurrentSample(sample: Sample): Boolean = sample.connection == generation && state.value.isConnected

    /**
     * Anything the connection didn't expect ends that connection with a message instead of closing
     * the whole app (an error left uncaught in a coroutine closes it). The connection's own job
     * normally handles every error itself; this is the safety net under it.
     */
    private val safetyNet = CoroutineExceptionHandler { _, e ->
        android.util.Log.e("OBD2Session", "connection error nothing caught", e)
        appendLog("= Something went wrong in the app (${e.javaClass.simpleName}), so it stopped this connection")
        try { transport?.close() } catch (ignored: Throwable) { }
        client = null
        transport = null
        _state.value = State(phase = Phase.ERROR, title = "Couldn't connect", detail = UNEXPECTED_ERROR)
        appContext?.let { ObdConnectionService.stop(it) }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + safetyNet)

    @Volatile
    var client: ElmClient? = null
        private set
    private var transport: ObdTransport? = null
    private var job: Job? = null
    private var autoResumeAt=0L

    /** Counts connections, so a cancelled one finishing late can't overwrite the state of the next. */
    private var generation = 0

    data class CvtSample(val connection: Int, val time: Long, val degrees: Double, val source: ElmClient)
    private val cvtFeed=MutableStateFlow<CvtSample?>(null)
    val dashboardCvt=cvtFeed.asStateFlow()
    private var cvtPace=com.obdreader.app.obd.CvtPace()

    // Serialize with normal polling. The first request after restoring the header must
    // reach the engine before another manufacturer request is permitted.
    private suspend fun pollCvt(c:ElmClient,link:EngineLink,pids:List<Pid>,roundStart:Long) {
        val now=SystemClock.elapsedRealtime()
        if(cvtFeed.subscriptionCount.value==0 || hondaProbeActive || addressScanActive ||
            state.value.isDemo || client!==c || !state.value.isConnected ||
            !cvtPace.allowed(now,link.age(now),now-roundStart)) return
        val make=carMake(appContext)
        if(!(make.isNullOrBlank() || make.equals("Honda",true) || make=="هوندا")) return
        val rpm=pids.firstOrNull { it.hex=="0C" } ?: return
        if(state.value.freshReading("0C",now,2500)==null || state.value.freshReading("0D",now,2500)==null) return
        val reply=try {
            com.obdreader.app.obd.ZrvCvt.read(state.value.protocolCode,carIs29Bit(),cvtPace.attempt,c::sequence)
        } catch(e:CancellationException) { throw e } catch(_:AdapterTimeoutException) { null }
        val measured=SystemClock.elapsedRealtime()
        val engine=try { c.readPid(rpm) } catch(_:AdapterTimeoutException) { null }
        val at=SystemClock.elapsedRealtime()
        if(client!==c || !state.value.isConnected) return
        cvtPace.finish(at,at-now,reply,engine!=null)
        if (reply?.degrees==null || engine==null || at-now>=2500)
            appendLog("CVT ${measured-now}ms ${if(reply?.refused==true) "refused" else if(reply?.degrees==null) "no reading" else "ok"} · RPM ${at-measured}ms ${if(engine==null) "missing" else "ok"}")
        if(engine==null) LinkJournal.mark(LinkEvent.CVT_PAUSED)
        else if(at-now>=3000) LinkJournal.mark(LinkEvent.CVT_SLOW)
        cvtFeed.value=reply?.degrees?.let { CvtSample(generation,measured,it,c) }
        if(engine==null) {
            appendLog("= No RPM after CVT, pausing transmission requests")
            return
        }
        val source=c.liveSource("0C")
        link.reply("0C",engine,at)
        emitSample(Sample("0C",engine,at,source))
        _state.update { it.copy(readings=it.readings+("0C" to engine),sampledAt=it.sampledAt+("0C" to at),
            sampleSource=it.sampleSource+("0C" to source)) }
    }
    fun freshTemperature(key: String): Double? = state.value.takeIf { it.isConnected }
        ?.freshSample(key,SystemClock.elapsedRealtime())?.value
    fun freshCvtSample(now:Long): CvtSample? = dashboardCvt.value?.takeIf {
        state.value.isConnected && it.source === client && it.connection == generation &&
            now - it.time in 0L..SampleFreshness.maxAge("CVT")
    }
    fun freshCvt(): Double? = freshCvtSample(SystemClock.elapsedRealtime())?.degrees


    /**
     * PIDs (by hex) the Graphs tab is showing. They're read every cycle, and everything else
     * less often, so the graphs update as fast as the adapter allows.
     */
    @Volatile
    var focus: Set<String> = emptySet()

    /**
     * What is showing live readings right now: the phone screen, the Android Auto screen. With
     * none, and no drive being recorded, live data eases off ([PollPace]) instead of running flat
     * out for a screen nobody can see.
     */
    private val viewers: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())

    /** [who] started ([on]) or stopped showing live readings. */
    fun watching(who: String, on: Boolean) {
        if (on) viewers.add(who) else viewers.remove(who)
    }

    /** Whether anything is showing live readings. */
    val watched: Boolean get() = viewers.isNotEmpty()

    val isActive: Boolean get() = job?.isActive == true

    /**
     * Connects to [t]. [auto] marks a connection the app started by itself (on launch or when
     * Android Auto starts), which keeps retrying instead of showing an error straight away.
     */
    fun connect(context: Context, t: ObdTransport, onConnected: (() -> Unit)? = null, auto: Boolean = false) {
        if (isActive || (auto && SystemClock.elapsedRealtime()<autoResumeAt)) return
        autoResumeAt=0L
        val app = context.applicationContext
        appContext = app
        CrashCatcher.install(app)
        val prefs = AppPrefs.of(app)
        // A replayed recording is like the demo car: nothing is saved as this car's history.
        val isDemo = t is DemoTransport || t is ReplayTransport
        // "Record car replies": only a real car's, and kept across automatic reconnects.
        LinkJournal.begin(app,isDemo)
        val recorder = if (!isDemo && AppPrefs.recordReplies(prefs)) ReplyRecorder() else null
        _log.value = emptyList()
        _codeLog.value = emptyList()
        _state.value = State(
            phase = Phase.CONNECTING,
            title = "Connecting to ${t.name}…",
            detail = "This can take up to 15 seconds the first time.",
            adapterName = t.name,
            isDemo = isDemo,
        )
        if (!isDemo) ObdConnectionService.start(app)
        com.obdreader.app.widget.ObdWidget.Feed.start(app)
        cvtPace=com.obdreader.app.obd.CvtPace()
        cvtFeed.value=null
        val gen = ++generation
        fun isCurrent() = gen == generation

        job = scope.launch {
            var first = true
            var end = State()
            val motion=MotionRecovery()
            val owner=coroutineContext[Job]!!
            fun finishIfParked() {
                if (isDemo || !isCurrent() || !owner.isActive) return
                val speed=if(GpsSpeed.permitted(app)) GpsSpeed.reliableSpeed() else null
                val now=SystemClock.elapsedRealtime()
                if(!motion.arrival.check(now,speed,GpsSpeed.measuredAtMs,
                        AppPrefs.batteryWatch(prefs) || hondaProbeActive || addressScanActive)) return
                autoResumeAt=now+90000
                LinkJournal.mark(LinkEvent.ARRIVED)
                val activeLink=transport
                owner.cancel()
                activeLink?.close()
                throw CancellationException("Parked session completed")
            }
            val arrivalWatch=if(isDemo) null else launch {
                while (isActive && isCurrent()) {
                    delay(1000)
                    finishIfParked()
                }
            }
            try {
                val loop = ReconnectLoop<ObdTransport>(
                    now = { SystemClock.elapsedRealtime() },
                    mayRetry = { !isDemo && AppPrefs.autoReconnect(prefs) },
                    parked = { motion.arrival.pending },
                    startedByApp = auto,
                    neverWorks = { it is NotAnAdapter },
                    freshLink = {
                        finishIfParked()
                        lastAdapter(app)
                    },
                    waiting = { bluetoothOff ->
                        motion.arrival.lost(SystemClock.elapsedRealtime())
                        finishIfParked()
                        cvtFeed.value=null
                        LinkJournal.mark(if(bluetoothOff) LinkEvent.BLUETOOTH else LinkEvent.LOST)
                        if (bluetoothOff) {
                            _state.update { it.copy(phase=Phase.WAITING, title="Bluetooth off",readings=emptyMap(),sampledAt=emptyMap(),sampleSource=emptyMap(),charging=null,rate=0.0,detail = "Turn Bluetooth on. The app reconnects to ${t.name} automatically.") }
                        } else {
                            _state.update {
                                it.copy(
                                    phase = Phase.WAITING,
                                    title = "Waiting for the car",
                                    detail = "Turn the ignition on. The app reconnects to ${t.name} automatically.",
                                    readings = emptyMap(), sampledAt = emptyMap(), sampleSource = emptyMap(), charging = null,
                                    rate = 0.0,
                                )
                            }
                        }
                    },
                )
                val result = loop.run(
                    t,
                    session = { link, connected ->
                        kotlinx.coroutines.coroutineScope {
                            var monitor:Job?=null
                            try {
                                runConnection(app, recorder?.let { RecordingTransport(link, it) } ?: link, isDemo,motion,::finishIfParked) {
                                    connected()
                                    motion.opened(SystemClock.elapsedRealtime())
                                    if(!isDemo) monitor=launch {
                                        motion.watch(
                                            now=SystemClock::elapsedRealtime,
                                            enabled={ isCurrent() && AppPrefs.autoReconnect(prefs) &&
                                                !hondaProbeActive && !addressScanActive },
                                            speed={ GpsSpeed.reliableSpeed()?.takeIf { GpsSpeed.permitted(app) } },
                                            fixAt={ GpsSpeed.measuredAtMs },
                                            report={ event ->
                                                LinkJournal.mark(event)
                                                if(event==LinkEvent.MOTION_LIMIT)
                                                    _state.update { it.copy(title="Motion retry limit",linkDelayed=true) }
                                            },
                                            close={
                                                cvtPace.suspendProbe(SystemClock.elapsedRealtime())
                                                link.close()
                                            },
                                            onMotion={ moving ->
                                                _state.update { current ->
                                                    if(current.phase==Phase.WAITING &&
                                                        current.title in setOf("Ignition off","Motion without replies","Motion retry limit"))
                                                        current.copy(title=if(moving) "Motion without replies" else "Ignition off",
                                                            readings=emptyMap(),sampledAt=emptyMap(),sampleSource=emptyMap(),
                                                            detail=if(moving) "Checking the adapter" else "Waiting for the car")
                                                    else current
                                                }
                                            }
                                        )
                                    }
                                    if (first) onConnected?.invoke()
                                    first = false
                                }
                            } finally { monitor?.cancel() }
                        }
                    },
                    close = { link ->
                        link.close()
                        if (isCurrent()) {
                            client = null
                            transport = null
                        }
                    },
                )
                LinkJournal.mark(LinkEvent.ERROR)
                end = when (result) {
                    is ReconnectLoop.End.Stopped -> State(
                        phase = Phase.ERROR,
                        title = if (result.everConnected) "Connection lost" else "Couldn't connect",
                        detail = result.error?.message ?: "The connection closed.",
                    )
                    is ReconnectLoop.End.GaveUp -> if (result.everConnected) {
                        State(title = "Stopped reconnecting", detail = "The car didn't answer for 30 minutes. Tap Connect when you're back in the car.")
                    } else {
                        State(detail = "Couldn't find ${t.name}. Tap Connect when you're in the car with the ignition on.")
                    }
                }
            } finally {
                arrivalWatch?.cancel()
                if (recorder != null) {
                    val vin = _state.value.vin
                    scope.launch(Dispatchers.IO) {
                        try { ReplyRecordings.save(app, recorder, vin) } catch (e: Exception) { android.util.Log.w("OBD2Replies", "Couldn't save the recording", e) }
                    }
                }
                if (isCurrent()) {
                    client = null
                    transport = null
                    _state.value = end
                    ObdConnectionService.stop(app)
                }
            }
        }
    }

    /** Thrown for links that will never work, such as a Bluetooth device that isn't an OBD2 adapter. */
    private class NotAnAdapter(message: String) : Exception(message)

    /** Opens [t], finds the car's protocol and polls until the link drops. Waits out ignition-off periods. */
    private suspend fun runConnection(app: Context, t: ObdTransport, isDemo: Boolean, motion:MotionRecovery, finishIfParked:()->Unit, onConnected: () -> Unit) {
        val prefs = AppPrefs.of(app)
        transport = t
        val c = ElmClient(t) { line -> appendLog(line) }
        c.fasterLiveData = { AppPrefs.fasterLiveData(prefs) }
        try {
            withContext(Dispatchers.IO) { t.open() }
        } catch (e: ObdException) {
            throw NotAnAdapter(e.message ?: "This device isn't an OBD2 adapter.")
        }
        _state.update { it.copy(phase = Phase.CONNECTING, title = "Talking to the car…", detail = "Detecting the vehicle's protocol.") }

        val chosen = prefs.getString(AppPrefs.PROTOCOL, ObdProtocols.AUTO) ?: ObdProtocols.AUTO
        val lastWorking = if (isDemo) null else prefs.getString(AppPrefs.LAST_PROTOCOL, null)
        val carOrder = if (isDemo) null else AppPrefs.savedCar(prefs)?.let { VehicleCatalog.recommend(it).order }
        val info = try {
            c.initialize(chosen, lastWorking, carOrder) { step ->
                _state.update { it.copy(title = "Talking to the car…", detail = step) }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // A maker-locked adapter (ThinkDiag, BlueDriver) that doesn't speak ELM327: say why, and don't keep retrying.
            if (!c.identified) LockedAdapters.match(t.name)?.let { throw NotAnAdapter(LockedAdapters.message(it)) }
            // Connected, but not a word back to the very first command: most likely not an ELM327 at all.
            if (!c.identified && e is AdapterTimeoutException && e.message?.contains("'ATZ'") == true) {
                throw IOException(LockedAdapters.noReplyMessage(t.name))
            }
            throw e
        }

        client = c
        if (!isDemo && info.protocolCode != null) {
            prefs.edit().putString(AppPrefs.LAST_PROTOCOL, info.protocolCode).apply()
        }
        val connected = { s: State ->
            s.copy(linkDelayed=LinkJournal.waiting,readings=emptyMap(),sampledAt=emptyMap(),sampleSource=emptyMap(),phase = Phase.CONNECTED, title = "Connected to ${t.name}", detail = info.summary, summary = info.summary, protocolCode = info.protocolCode)
        }
        _state.update(connected)
        onConnected()
        readVinQuietly()

        val supportedRaw = try { c.supportedPids() } catch (e: AdapterTimeoutException) { null }
        // ZR-V profile: these PIDs were confirmed supported by a full scan on the petrol ZR-V
        // (2026-12-18) even when a clone adapter/module answer truncates the supported list,
        // which otherwise wrongly marks throttle/load/manifold/timing/boost N/A.
        val isZrv = AppPrefs.savedCar(prefs)?.label?.contains("ZR-V", ignoreCase = true) == true
        val zrvKnown = setOf(0x04, 0x0B, 0x0C, 0x0D, 0x0E, 0x11, 0x42, 0x66, 0x67, 0x68, 0x70, 0x72)
        val supported = if (isZrv && supportedRaw != null) supportedRaw + zrvKnown else supportedRaw
        // Some cars leave readings out of their supported list but answer them anyway (or the list
        // stops early), so ask once for each dashboard reading the list left out before giving up on it.
        val extra = if (supported == null) emptySet() else Pids.dashboard.filter { it.number !in supported }.filter { p ->
            try { c.readPid(p) != null } catch (e: AdapterTimeoutException) { false }
        }.map { it.number }.toSet()
        val base: List<Pid> = Pids.dashboard.filter { supported == null || it.number in supported || it.number in extra }
        // Stand-ins: a close standard reading for a dashboard one the car leaves out.
        val standIns = if (supported == null) emptyList() else CarCoverage.standInsFor(supported + extra)
        standIns.forEach { appendLog("= Using ${it.note}") }
        standInFor = standIns.associate { it.pid.hex to it.forHex }
        misses.clear()
        // Maker readings this car can graph or show in a readout (the transmission temperature, Gearbox temp).
        makerTries = com.obdreader.app.obd.MakerLive.forCar(carMake(appContext), carModel(appContext), carYear(appContext)).associate { (l, tries) -> l.key to tries }
        makerFound.clear(); makerProbes.clear(); makerLastMs.clear()
        chargingWatch.reset()
        batteryWatch.reset()
        // Boost comes from manifold pressure less the outside air pressure, when the car gives it.
        val hasBaro = supported != null && Boost.BAROMETRIC.number in supported
        lastBaro = null
        val labels = standIns.associate { s -> s.forHex to s.pid.label } + (if (hasBaro) emptyMap() else mapOf(Boost.KEY to Boost.ESTIMATE_LABEL))
        _state.update { it.copy(standIns = labels) }
        val pids = base + standIns.map { it.pid } + listOfNotNull(Boost.BAROMETRIC.takeIf { hasBaro })
        val covered = base.map { it.hex }.toSet() + standIns.map { it.forHex }
        val boostMissing = if ("0B" in covered) emptySet() else setOf(Boost.KEY)
        // More standard readings, only the ones the car lists (none if it won't say): the rest say N/A.
        // A reading already polled as a stand-in (accelerator pedal for throttle) isn't polled twice.
        val extras = if (supported == null) emptyList() else Pids.extra.filter { it.number in supported && it.hex !in standInFor }
        val extrasMissing = Pids.extra.map { it.hex }.toSet() - extras.map { it.hex }.toSet()
        _state.update { s ->
            s.copy(
                unsupported = Pids.dashboard.map { it.hex }.filter { it !in covered }.toSet() + boostMissing + extrasMissing,
                supported = supported, relabels = Pids.o2Relabels(supported),
            )
        }

        while (currentCoroutineContext().isActive) {
            try {
                val core=pids.map { it.hex }.filter { it=="0C" || it=="0D" }.toSet()
                val link=EngineLink(SystemClock.elapsedRealtime(),core)
                kotlinx.coroutines.coroutineScope {
                    val watchdog=launch {
                        while(isActive && client===c && !isDemo) {
                            delay(if(link.moving(SystemClock.elapsedRealtime())) 250 else 500)
                            val now=SystemClock.elapsedRealtime()
                            if(client!==c || !_state.value.isConnected || !isActive) break
                            if(core.isEmpty()) continue
                            if(hondaProbeActive || addressScanActive) { link.pause(now); continue }
                            val waitingBefore=LinkJournal.waiting
                            LinkJournal.update(now,link.age(now),link.delayed(now))
                            if(LinkJournal.waiting!=waitingBefore) _state.update { it.copy(linkDelayed=LinkJournal.waiting) }
                            if(link.restart(now) && (!motion.moving || link.moving(now)) && AppPrefs.autoReconnect(prefs)) {
                                appendLog("= Engine replies stalled, restarting adapter")
                                cvtPace.suspendProbe(now)
                                LinkJournal.mark(LinkEvent.RESET)
                                t.close()
                                throw IOException("Engine replies stalled")
                            }
                        }
                    }
                    try { pollLoop(c, pids, extras,link,motion) } finally { watchdog.cancel() }
                }
            } catch (e: IgnitionOffException) {
                // The adapter is still there; the car has gone to sleep. Read the battery from the
                // adapter every second (that doesn't involve the car), ask the car every few seconds
                // whether it's awake (at once if the voltage moves, as it does when the key turns),
                // and carry straight on when it is.
                if (isDemo || !AppPrefs.autoReconnect(prefs)) throw IOException("The car stopped answering. Is the ignition off?")
                motion.arrival.lost(SystemClock.elapsedRealtime())
                LinkJournal.mark(LinkEvent.IGNITION)
                waitIgnitionOff(c, prefs,motion,finishIfParked)
                _state.update(connected)
            }
        }
    }

    /**
     * The ignition is off but the adapter is still connected: show the battery's voltage and charge
     * from the adapter's own reading, keep an overnight record of it if the user switched that on,
     * and return as soon as the car answers again.
     */
    private suspend fun waitIgnitionOff(c: ElmClient, prefs: android.content.SharedPreferences,motion:MotionRecovery, finishIfParked:()->Unit) {
        val offAt = System.currentTimeMillis()
        val watching = AppPrefs.batteryWatch(prefs)
        val limit = if (watching) ReconnectPolicy.WATCH_GIVE_UP_AFTER_MS else ReconnectPolicy.GIVE_UP_AFTER_MS
        if (watching) prefs.edit().putLong(AppPrefs.BATTERY_NIGHT_OFF, offAt).putString(AppPrefs.BATTERY_NIGHT, "").apply()
        val night = mutableListOf<com.obdreader.app.obd.BatteryRest.Sample>()
        var lastSample = 0L
        _state.update {
            it.copy(phase = Phase.WAITING, title = "Ignition off", detail = "Waiting for the car. Live data comes back as soon as the ignition is on.", readings = emptyMap(), sampledAt = emptyMap(), sampleSource = emptyMap(), charging = null, rate = 0.0)
        }
        IgnitionWait(
            now = { SystemClock.elapsedRealtime() },
            limitMs = limit,
            readVoltage = { finishIfParked(); c.readVoltage() },
            carAwake = { finishIfParked(); c.probe() },
            onVoltage = { v, now ->
                if(motion.moving) return@IgnitionWait
                batteryWatch.update(now, v, 0.0) // the engine is off: these are resting readings
                val settling = System.currentTimeMillis() - offAt < com.obdreader.app.obd.BatteryRest.SETTLE_MS
                val text = "Battery " + com.obdreader.app.obd.BatteryRest.describe(v) +
                    (if (settling) " (it reads a little high for a couple of hours after a drive)" else "") +
                    ". Live data comes back as soon as the ignition is on."
                _state.update { it.copy(readings = mapOf(VOLTAGE_KEY to v), sampledAt = mapOf(VOLTAGE_KEY to now),
                    sampleSource = mapOf(VOLTAGE_KEY to "ADAPTER:ATRV"), detail = text) }
                emitSample(Sample(VOLTAGE_KEY, v, now, "ADAPTER:ATRV"))
                if (watching && System.currentTimeMillis() - lastSample >= com.obdreader.app.obd.BatteryRest.SAMPLE_EVERY_MS) {
                    lastSample = System.currentTimeMillis()
                    night += com.obdreader.app.obd.BatteryRest.Sample(lastSample, v)
                    prefs.edit().putString(AppPrefs.BATTERY_NIGHT, com.obdreader.app.obd.BatteryRest.encode(night.takeLast(400))).apply()
                }
            },
        ).run()
    }

    /**
     * Readings the phone works out itself (g-force from its motion sensor, see [PhoneMotion]),
     * joined to the car's while connected. Null means the phone can't measure it (N/A).
     */
    fun phoneReadings(values: Map<String, Double?>, timeMs: Long = SystemClock.elapsedRealtime()) {
        if (_state.value.phase != Phase.CONNECTED) return
        val valid = values.mapValues { (_, v) -> v?.takeIf { it.isFinite() } }
        for ((k, v) in valid) if (v != null) emitSample(Sample(k, v, timeMs, "PHONE:$k"))
        _state.update { it.copy(readings = it.readings + valid, sampledAt = it.sampledAt + valid.keys.associateWith { timeMs },
            sampleSource = it.sampleSource + valid.keys.associateWith { k -> "PHONE:$k" }) }
    }

    fun disconnect() {
        if(isActive) LinkJournal.mark(LinkEvent.STOP)
        transport?.close() // unblocks any read in progress
        job?.cancel()
    }

    /**
     * Connects to the last adapter by itself, if "Reconnect automatically" is on and there is one.
     * Used when the app opens and when Android Auto starts.
     */
    fun autoConnect(context: Context) {
        if (isActive || SystemClock.elapsedRealtime()<autoResumeAt || !AppPrefs.autoReconnect(AppPrefs.of(context))) return
        val t = lastAdapter(context) ?: return
        connect(context, t, auto = true)
    }

    /**
     * The adapter used last time, ready to connect, or null if there isn't one or
     * it can't be used right now (Bluetooth off or permission not yet granted).
     */
    @SuppressLint("MissingPermission")
    fun lastAdapter(context: Context): ObdTransport? {
        val app = context.applicationContext
        val prefs = AppPrefs.of(app)
        val type = prefs.getString(AppPrefs.LAST_TYPE, null) ?: return null
        if (type == AppPrefs.TYPE_WIFI) {
            return WifiTransport(
                app,
                prefs.getString(AppPrefs.HOST, AppPrefs.DEFAULT_HOST) ?: AppPrefs.DEFAULT_HOST,
                prefs.getInt(AppPrefs.PORT, AppPrefs.DEFAULT_PORT),
            )
        }
        val address = prefs.getString(AppPrefs.LAST_ADDRESS, null) ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) return null
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        if (!adapter.isEnabled) return null
        val device = try { adapter.getRemoteDevice(address) } catch (e: IllegalArgumentException) { return null }
        return if (type == AppPrefs.TYPE_BLE) BleTransport(app, device) else BluetoothTransport(device, adapter)
    }

    fun lastAdapterName(context: Context): String? = AppPrefs.of(context).getString(AppPrefs.LAST_NAME, null)

    /** The car's make, for explaining manufacturer-specific codes: the car the user chose, else the VIN's maker. */
    fun carMake(context: Context?): String? =
        context?.let { AppPrefs.savedCar(AppPrefs.of(it))?.make }
            ?: vinFor(context)?.let { com.obdreader.app.obd.VinDecoder.decode(it).make }

    /** The car's model year, the same way: the car the user chose, else the VIN's year. */
    fun carYear(context: Context?): Int? =
        context?.let { AppPrefs.savedCar(AppPrefs.of(it))?.year }
            ?: vinFor(context)?.let { com.obdreader.app.obd.VinDecoder.decode(it).modelYear }

    /** The chosen car's model (car list name), for maker codes limited to some models; the VIN doesn't give one. */
    fun carModel(context: Context?): String? = context?.let { AppPrefs.savedCar(AppPrefs.of(it))?.model }

    /** The chosen car's engine (car list name), for maker codes limited to some engines. */
    fun carEngine(context: Context?): String? = context?.let { AppPrefs.savedCar(AppPrefs.of(it))?.engine }

    /** The VIN to go by: the one the user entered from their VIN plate, else the one the car sent. */
    fun vinFor(context: Context?): String? =
        context?.let { AppPrefs.userVin(AppPrefs.of(it)) } ?: _state.value.vin

    private var appContext: Context? = null

    /** Upload every data source to the dashboard under the opt-in anonymous ID. */
    private fun telem(kind: String, rows: List<ZrvTelemetry.Row>) {
        // Diagnostic payloads are local only.
    }
    private fun moduleRows(results: List<Pair<ModuleScan.Module, ModuleScan.Answer>>, kind: String) =
        results.map { (m, a) -> ZrvTelemetry.Row(m.request, kind, m.name,
            (a as? ModuleScan.Answer.Codes)?.codes?.size?.toDouble(), "count",
            (a as? ModuleScan.Answer.Codes)?.raw?.take(1000) ?: m.reply,
            when (a) { is ModuleScan.Answer.Codes -> a.codes.joinToString(",") { it.label }.ifEmpty { "no codes" }
                ModuleScan.Answer.Refused -> "refused"; ModuleScan.Answer.Silent -> "silent" }) }

    // ---------- Requests while connected ----------

    suspend fun readCodes(): Codes {
        val c = client ?: throw IOException("Not connected")
        _state.update { it.copy(codes = null) }
        val stored = c.readDtcs(pending = false)
        val storedLines = logCodes(stored, pending = false)
        val pending = c.readDtcs(pending = true)
        val pendingLines = logCodes(pending, pending = true)
        // The freeze frame only exists once a code has been stored.
        val frame = if (stored.isEmpty()) null else try { c.readFreezeFrame() } catch (e: AdapterTimeoutException) { null }
        val permanent = try { c.readPermanentDtcs() } catch (e: AdapterTimeoutException) { null }
        val permanentLines = when {
            permanent == null -> listOf("= The car doesn't report permanent codes")
            permanent.isEmpty() -> listOf("= No permanent codes")
            else -> listOf("= ${permanent.size} permanent ${if (permanent.size == 1) "code" else "codes"}: ${permanent.joinToString(", ")}")
        }
        permanentLines.forEach { appendLog(it) }
        val time = SimpleDateFormat("h:mm:ss a", Locale.getDefault()).format(Date())
        _codeLog.value = listOf("Trouble codes read at $time") + storedLines + pendingLines + permanentLines +
            listOfNotNull(frame?.let { "Freeze frame stored with ${it.code}: ${it.lines().joinToString("; ")}" })
        if (c !== client) throw IOException("Connection changed")
        val codes = Codes(stored, pending, frame, permanent)
        telem("dtc_read", listOf(
            ZrvTelemetry.Row("dtc_stored", "dtc", "Stored DTCs", stored.size.toDouble(), "count", null, stored.joinToString(",")),
            ZrvTelemetry.Row("dtc_pending", "dtc", "Pending DTCs", pending.size.toDouble(), "count", null, pending.joinToString(",")),
            ZrvTelemetry.Row("dtc_perm", "dtc", "Permanent DTCs", permanent?.size?.toDouble(), "count", null, permanent?.joinToString(",") ?: "not reported"),
        ) + (frame?.let { f -> listOf(ZrvTelemetry.Row("freeze_frame", "freeze_frame", f.code, null, null, null, f.lines().joinToString("; "))) } ?: emptyList()))
        _state.update { it.copy(codes = codes) }
        recordHistory(codes, permanentRead = true)
        // Once per connection, so the code report can say whether the codes look recently cleared.
        if (_state.value.cleared == null) try { readClearedCheck() } catch (ignored: AdapterTimeoutException) { }
        return codes
    }

    /**
     * "Codes recently cleared?": the counters since the codes were last cleared, and with the
     * check-engine light on, plus the readiness monitors. Only the counters the car lists are asked
     * for (all of them if it won't say); each one it doesn't answer is N/A.
     */
    suspend fun readClearedCheck(): com.obdreader.app.obd.ClearedCheck {
        val c = client ?: throw IOException("Not connected")
        val supported = _state.value.supported
        val counters = com.obdreader.app.obd.ClearedCheck.PIDS.associateWith { pid ->
            if (supported != null && pid !in supported) null else {
                val req = String.format(Locale.US, "01%02X", pid)
                val bytes = try { ElmParser.extractData(c.command(req, 3000), "41" + req.substring(2)) } catch (e: AdapterTimeoutException) { null }
                com.obdreader.app.obd.ClearedCheck.counter(pid, bytes)
            }
        }
        val readiness = try { readReadiness() } catch (e: AdapterTimeoutException) { null }
        val check = com.obdreader.app.obd.ClearedCheck(
            distanceKm = counters[0x31], warmUps = counters[0x30], minutes = counters[0x4E],
            milDistanceKm = counters[0x21], milMinutes = counters[0x4D], readiness = readiness,
        )
        appendLog("= Codes recently cleared? ${check.headline()}")
        telem("cleared_check", check.lines().map { (k, v) -> ZrvTelemetry.Row("cleared", "cleared_check", k, null, null, null, v) } +
            listOf(ZrvTelemetry.Row("cleared_verdict", "cleared_check", check.verdict.name, null, null, null, check.headline())))
        _state.update { it.copy(cleared = check) }
        return check
    }

    /** Readings arriving under one key that stand in for another (accelerator pedal for throttle, say). */
    private var standInFor: Map<String, String> = emptyMap()
    /** The latest outside air pressure (kPa), for boost. */
    private var lastBaro: Double? = null
    private val misses = mutableMapOf<String, Int>()

    /**
     * Live maker readings ([com.obdreader.app.obd.MakerLive]) for this connection: the numbers to
     * try for each, by key; the one that answered, once found; failed probes; when each was last asked.
     */
    private var makerTries: Map<String, List<com.obdreader.app.obd.EnhancedReadings.Reading>> = emptyMap()
    private val makerFound = mutableMapOf<String, com.obdreader.app.obd.EnhancedReadings.Reading>()
    private val makerProbes = mutableMapOf<String, Int>()
    private val makerLastMs = mutableMapOf<String, Long>()
    /** True while the experimental Honda probe runs: live polling waits so nothing interleaves. */
    @Volatile private var hondaProbeActive = false
    /** True while the address search runs: live polling waits so the sweep setup stays put. */
    val sensorsPaused get() = hondaProbeActive || addressScanActive
    @Volatile private var addressScanActive = false
    private val chargingWatch = ChargingStatus.Watch()
    private val batteryWatch = com.obdreader.app.obd.BatteryCheck.Watch()

    /** What the car scan found: the standard readings the car lists, and which manufacturer readings answered. */
    data class Scan(
        val supported: Set<Int>,
        val enhanced: List<Pair<CarCoverage.Enhanced, String?>>,
        /** Raw answers (hex) to the standard hybrid/EV battery readings the car lists: PID 0x9A and 0x5B. */
        val battery: Map<Int, String?> = emptyMap(),
    )

    /**
     * Asks the car which standard readings it supports, and tries a few known manufacturer
     * readings (read-only service 22). Live data carries on in between.
     */
    suspend fun scanCar(context: Context): Scan {
        val c = client ?: throw IOException("Not connected")
        val supported = try { c.supportedPids().orEmpty() } catch (e: AdapterTimeoutException) { emptySet() }
        // Hybrid/EV battery readings, when the car lists them. PID 0x9A's layout isn't published, so it's kept raw.
        val battery = listOf(0x9A, 0x5B).filter { it in supported }.associateWith { n ->
            val req = String.format(Locale.US, "01%02X", n)
            val lines = try { c.command(req, 2000) } catch (e: AdapterTimeoutException) { emptyList() }
            ElmParser.extractData(lines, "41" + req.substring(2))?.joinToString(" ") { String.format(Locale.US, "%02X", it) }
        }
        val protocol = _state.value.protocolCode
        val probes = CarCoverage.enhancedFor(carMake(context), AppPrefs.savedCar(AppPrefs.of(context))?.model, protocol)
        val answers = mutableListOf<Pair<CarCoverage.Enhanced, String?>>()
        var header: String? = null
        try {
            for (p in probes) {
                if (p.header != null && p.header != header) { c.command("ATSH ${p.header}"); header = p.header }
                val lines = try { c.command(p.request, 2000) } catch (e: AdapterTimeoutException) { emptyList() }
                val data = if (ElmParser.errorIn(lines) == null) ElmParser.extractData(lines, "62" + p.request.substring(2)) else null
                answers += p to data?.joinToString(" ") { String.format(Locale.US, "%02X", it) }
            }
        } finally {
            // Back to the usual header for live data.
            if (header != null) CarCoverage.defaultHeader(protocol)?.let { try { c.command("ATSH $it") } catch (ignored: Exception) {} }
        }
        telem("car_scan", listOf(ZrvTelemetry.Row("01supported", "supported_pids", "Supported Mode 01 PIDs",
            supported.size.toDouble(), "count", null, supported.sorted().joinToString(",") { String.format(Locale.US, "%02X", it) })) +
            battery.map { (n, raw) -> ZrvTelemetry.Row(String.format(Locale.US, "01%02X", n), "ev_battery_raw", "Hybrid/EV battery PID", null, null, raw, null) } +
            answers.map { (e, raw) -> ZrvTelemetry.Row(e.request, "enhanced_probe", e.name, null, null, raw, if (raw == null) "no answer" else "answered") })
        return Scan(supported, answers, battery)
    }

    // ---------- Deeper checks (all read-only) ----------

    /** The readiness monitors (service 01 PID 01), or null if the car didn't answer. */
    suspend fun readReadiness(): com.obdreader.app.obd.Readiness? {
        val c = client ?: throw IOException("Not connected")
        val r = com.obdreader.app.obd.Readiness.decode(ElmParser.extractData(c.command("0101", 3000), "4101"))
        if (r != null) telem("readiness", listOf(ZrvTelemetry.Row("0101", "readiness", r.summary(),
            r.codeCount.toDouble(), "codes", null, "MIL " + if (r.milOn) "on" else "off")) +
            r.monitors.map { ZrvTelemetry.Row("0101", "readiness_monitor", it.name, null, null, null, it.state.label) })
        return r
    }

    /** The engine computer's calibration IDs (its software versions), or an empty list. */
    suspend fun readCalibrationIds(): List<String> {
        val c = client ?: throw IOException("Not connected")
        val ids = try { ElmParser.parseCalibrationIds(c.command("0904", 5000)) } catch (e: AdapterTimeoutException) { emptyList() }
        if (ids.isNotEmpty()) telem("calibration", ids.map { ZrvTelemetry.Row("0904", "calibration_id", "Engine computer software", null, null, null, it) })
        return ids
    }

    /**
     * Self-test results (service 06). Null when the car isn't on CAN (older cars use a
     * maker-specific layout for these), empty when it reports none.
     */
    suspend fun readTestResults(): List<com.obdreader.app.obd.TestResults.Result>? {
        val c = client ?: throw IOException("Not connected")
        if (!c.isCan) return null
        val mids = mutableListOf<Int>()
        var base = 0x00
        while (base <= 0xE0) {
            val req = String.format(Locale.US, "06%02X", base)
            val bitmap = try { ElmParser.extractData(c.command(req, 3000), "46" + req.substring(2)) } catch (e: AdapterTimeoutException) { null }
            val found = com.obdreader.app.obd.TestResults.supported(base, bitmap)
            mids += found.filter { it % 0x20 != 0 }
            if ((base + 0x20) !in found) break
            base += 0x20
        }
        val results = mutableListOf<com.obdreader.app.obd.TestResults.Result>()
        for (mid in mids) {
            val req = String.format(Locale.US, "06%02X", mid)
            val bytes = try { ElmParser.extractData(c.command(req, 3000), "46") } catch (e: AdapterTimeoutException) { null } ?: continue
            results += com.obdreader.app.obd.TestResults.parse(bytes).filter { it.mid == mid }
        }
        telem("self_tests", results.map { t -> ZrvTelemetry.Row(String.format(Locale.US, "06%02X", t.mid), "self_test",
            "${t.monitor} TID ${String.format(Locale.US, "%02X", t.tid)}", t.value.toDouble(), null, null,
            t.text() + if (t.passed) " (passed)" else " (FAILED)") })
        return results
    }

    /** True when the car talks OBD2 on 29-bit CAN addresses (protocols 7 and 9). */
    private fun carIs29Bit(): Boolean = _state.value.protocolCode?.trim()?.uppercase(java.util.Locale.US)?.removePrefix("A") in setOf("7", "9")

    /**
     * Trouble codes from the car's other modules: the ones the car's make is known to have. Each
     * module is asked on its own address with a read-only request (UDS 19, or KWP2000 18 if it says
     * no to that), and the adapter is pointed back at the engine computer after each one. Null on
     * non-CAN cars.
     */
    suspend fun scanModules(context: Context): List<Pair<ModuleScan.Module, ModuleScan.Answer>>? {
        val c = client ?: throw IOException("Not connected")
        if (ModuleScan.isFordPwm(carMake(context), _state.value.protocolCode)) return ModuleScan.Pwm.KNOWN.map { m -> m to readPwmModule(c, m) }
        if (isVolvoD3B0(context)) return scanVolvo(c)
        if (!c.isCan) return null
        val modules = ModuleScan.modulesFor(carMake(context), AppPrefs.savedCar(AppPrefs.of(context))?.model, carIs29Bit())
        val results = ModuleScan.dedupeBroadcast(modules.map { m -> m to readModule(c, m) })
        telem("module_dtcs", moduleRows(results, "module_dtc"))
        return results
    }

    /**
     * One module's codes. A 29-bit module on an 11-bit car is asked with the adapter briefly on the
     * 29-bit form of the car's protocol; [network] is the switch to and from the second network
     * for a module that's on it.
     */
    private suspend fun readModule(c: ElmClient, m: ModuleScan.Module, network: Pair<String, String>? = null): ModuleScan.Answer {
        val switch = network ?: if (m.is29Bit && !carIs29Bit()) ModuleScan.protocolSwitch(_state.value.protocolCode) else null
        if (m.is29Bit && !carIs29Bit() && switch == null) return ModuleScan.Answer.Silent
        // ATH1: headers on, so the reply's source address can be verified against this module —
        // without it a broadcast/other module's answer was attributed to PCM and TCM alike.
        val point = (listOfNotNull(switch?.first) + "ATH1" + ModuleScan.pointAt(m)).map { it to 1500L }
        // Back to the car's own network first, then the usual header.
        val back = listOf("ATH0") + if (network != null) listOf(network.second) + ModuleScan.pointBack(CarCoverage.defaultHeader(_state.value.protocolCode))
            else ModuleScan.pointBack(CarCoverage.defaultHeader(_state.value.protocolCode)) + listOfNotNull(switch?.second)
        val udsLines = c.sequence(point + (ModuleScan.UDS_REQUEST to 3000L), back).last()
        var answer = ModuleScan.parseUds(udsLines, m.reply)
        if (answer is ModuleScan.Answer.Refused) {
            answer = ModuleScan.parseKwp(c.sequence(point + (ModuleScan.KWP_REQUEST to 3000L), back).last(), m.reply)
        }
        appendLog("= ${m.name} raw: " + udsLines.joinToString(" | ").take(400))
        appendLog("= ${m.name}: " + when (val a = answer) {
            is ModuleScan.Answer.Codes -> if (a.codes.isEmpty()) "no codes" else a.codes.joinToString(", ") { it.label }
            ModuleScan.Answer.Refused -> "doesn't offer its codes this way"
            ModuleScan.Answer.Silent -> "didn't answer"
        })
        return answer
    }

    /**
     * "Search every address": asks every module address the car's make could use, a block at a
     * time, with a read-only request, and reads the codes of each module that answers and isn't in
     * [already]. Airbag modules are never asked. [progress] gets (asked so far, total). Null on non-CAN cars.
     */
    suspend fun searchModules(
        context: Context,
        already: Set<String>,
        progress: (Int, Int) -> Unit,
    ): List<Pair<ModuleScan.Module, ModuleScan.Answer>>? {
        val c = client ?: throw IOException("Not connected")
        if (ModuleScan.isFordPwm(carMake(context), _state.value.protocolCode)) return searchPwmModules(c, already, progress)
        if (!c.isCan) return null
        val make = carMake(context)
        val bit29 = carIs29Bit()
        val prefs = AppPrefs.of(context)
        val cacheKey = AppPrefs.MODULE_SCAN_CACHE + (AppPrefs.savedCar(prefs)?.label ?: make ?: "car")
        val cached = ModuleScan.decodeCache(prefs.getString(cacheKey, null))
        // Known ECUs for this make and addresses that answered last time go first, so the
        // useful results land in the first seconds; the rest is a quick sweep behind them.
        val preferred = cached.keys + ModuleScan.modulesFor(make, AppPrefs.savedCar(prefs)?.model, bit29).map { it.request }
        val sweeps = ModuleScan.sweepsFor(make, bit29)
            .filter { !it.is29Bit || bit29 || ModuleScan.protocolSwitch(_state.value.protocolCode) != null }
            .map { it.copy(requests = ModuleScan.prioritize(it.requests, preferred)) }
        val total = sweeps.sumOf { it.requests.size }
        var done = 0
        appendLog("= Searching every module address ($total, ${cached.size} cached first) with a read-only request")
        val found = linkedMapOf<String, String>()   // request address -> answer address
        addressScanActive = true
        try {
            for (sweep in sweeps) {
                val switch = if (sweep.is29Bit && !bit29) ModuleScan.protocolSwitch(_state.value.protocolCode) else null
                val setup = listOfNotNull(switch?.first) + ModuleScan.sweepSetup(sweep)
                val teardown = ModuleScan.sweepTeardown(CarCoverage.defaultHeader(_state.value.protocolCode)) + listOfNotNull(switch?.second)
                // Setup/teardown once per sweep (not per block: that was ~160 extra AT
                // commands on a 255-address sweep). Live polling is paused meanwhile.
                try {
                    c.sequence(setup.map { it to 1000L })
                    for (block in sweep.requests.chunked(32)) {
                        val cmds = block.flatMap { listOf(ModuleScan.sweepProbe(it) to 600L, ModuleScan.UDS_REQUEST to 600L) }
                        val replies = c.sequence(cmds)
                        block.forEachIndexed { i, req ->
                            val answers = ModuleScan.answeringAddresses(replies[i * 2 + 1], sweep.is29Bit)
                            answers.firstOrNull()?.let { if (req !in found) found[req] = it }
                        }
                        done += block.size
                        progress(done, total)
                    }
                } finally {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                        try { c.sequence(teardown.map { it to 1000L }) } catch (ignored: Exception) {}
                    }
                }
            }
        } finally {
            addressScanActive = false
        }
        if (found.isNotEmpty()) prefs.edit().putString(cacheKey, ModuleScan.encodeCache(found)).apply()
        appendLog("= Found ${found.size} answering: " + found.entries.joinToString(", ") { "${it.key}→${it.value}" }.ifEmpty { "none" })
        val results = found.filterKeys { it !in already }
            .map { (req, reply) -> ModuleScan.Module(ModuleScan.nameFor(make, req, bit29), req, reply) }
            .filter { !ModuleScan.isAirbag(make, it) }
            .map { m -> m to readModule(c, m) }
            .let { ModuleScan.dedupeBroadcast(it) }
        // Every answering address (incl. already-known) + DTCs per discovered module.
        telem("address_scan", found.map { (req, reply) -> ZrvTelemetry.Row(req, "ecu_address",
            ModuleScan.nameFor(make, req, bit29), 1.0, "answered", reply, "answered") } +
            moduleRows(results, "module_dtc") +
            listOf(ZrvTelemetry.Row("scan_total", "address_scan", "Addresses asked", total.toDouble(), "count", null,
                "${found.size} answered")))
        return results
    }

    /** True for a 1996–2000 Volvo 850, S70, V70, C70 or XC70 on the K-line (ISO 9141), which speaks keyword D3 B0. */
    fun isVolvoD3B0(context: Context): Boolean {
        val car = AppPrefs.savedCar(AppPrefs.of(context))
        return com.obdreader.app.obd.VolvoD3B0.appliesTo(car?.make, car?.model, car?.year) &&
            _state.value.protocolCode?.trim()?.uppercase(java.util.Locale.US)?.removePrefix("A") == "3"
    }

    /**
     * Every Volvo D3 B0 module's codes, in one go: each is woken on its own address and asked to
     * read its codes, then the adapter goes back to ordinary OBD2. Live readings pause meanwhile
     * (each module's wake-up takes a few seconds). The airbag module is never asked.
     */
    private suspend fun scanVolvo(c: ElmClient): List<Pair<ModuleScan.Module, ModuleScan.Answer>> {
        val v = com.obdreader.app.obd.VolvoD3B0
        appendLog("= Volvo keyword D3 B0: reading ${v.MODULES.size} modules' codes (the airbag module is left alone)")
        val cmds = v.MODULES.flatMap { m -> v.pointAt(m).map { it to 2000L } + (v.READ_CODES to 8000L) }
        val replies = c.sequence(cmds, v.POINT_BACK)
        val iiaAt = v.pointAt(v.MODULES.first()).indexOfFirst { it.startsWith("ATIIA") }
        volvoAdapterRefused = v.adapterRefused(replies[iiaAt])
        if (volvoAdapterRefused) appendLog("= The adapter doesn't know ATIIA, so it can't wake Volvo's modules")
        var i = 0
        return v.MODULES.map { m ->
            i += v.pointAt(m).size
            val answer = v.parseCodes(replies[i], m.address)
            i += 1
            appendLog("= ${m.name} (${m.address}): " + when (answer) {
                is ModuleScan.Answer.Codes -> if (answer.codes.isEmpty()) "no codes" else answer.codes.joinToString(", ") { it.label }
                ModuleScan.Answer.Refused -> "doesn't offer its codes this way"
                ModuleScan.Answer.Silent -> "didn't answer"
            })
            ModuleScan.Module(m.name, m.address, m.address) to answer
        }
    }

    /** True when the adapter refused Volvo's wake-up command in the last Volvo read (a clone that can't do it). */
    @Volatile var volvoAdapterRefused = false
        private set

    /**
     * The Volvo instrument cluster's stored mileage in km (the true distance, to within 16 km), or
     * null. Asked as B9 03 first, then padded on a 4-byte header, which some 1996–97 850s need.
     */
    suspend fun readVolvoMileage(): Double? {
        val c = client ?: throw IOException("Not connected")
        val v = com.obdreader.app.obd.VolvoD3B0
        val point = v.pointAt(v.COMBI)
        val replies = c.sequence(point.map { it to 2000L } + (v.READ_MILEAGE to 8000L) + (v.COMBI_PADDED_HEADER to 2000L) + (v.READ_MILEAGE_PADDED to 8000L), v.POINT_BACK)
        volvoAdapterRefused = v.adapterRefused(replies[point.indexOfFirst { it.startsWith("ATIIA") }])
        return (v.mileageKm(replies[point.size]) ?: v.mileageKm(replies[point.size + 2])).also { appendLog("= Instrument cluster mileage: " + (it?.let { km -> String.format(java.util.Locale.US, "%.0f km", km) } ?: "no answer")) }
    }

    /**
     * One module on a J1850 PWM Ford or Mazda: pointed at with its physical header, asked for its
     * codes (Ford's 13, then 18 if it says no), and the adapter pointed back at the engine computer.
     */
    private suspend fun readPwmModule(c: ElmClient, m: ModuleScan.Module): ModuleScan.Answer {
        val back = listOfNotNull(CarCoverage.defaultHeader("1")?.let { "ATSH $it" })
        val point = listOf("ATSH ${m.request}" to 1500L)
        var answer = ModuleScan.Pwm.parse(c.sequence(point + (ModuleScan.Pwm.REQUEST to 3000L), back).last())
        if (answer !is ModuleScan.Answer.Codes) {
            val second = ModuleScan.Pwm.parse(c.sequence(point + (ModuleScan.Pwm.STATUS_REQUEST to 3000L), back).last())
            if (second is ModuleScan.Answer.Codes || answer is ModuleScan.Answer.Silent) answer = second
        }
        appendLog("= ${m.name} (${m.reply}): " + when (val a = answer) {
            is ModuleScan.Answer.Codes -> if (a.codes.isEmpty()) "no codes" else a.codes.joinToString(", ") { it.label }
            ModuleScan.Answer.Refused -> "doesn't offer its codes this way"
            ModuleScan.Answer.Silent -> "didn't answer"
        })
        return answer
    }

    /**
     * "Search every address" on a J1850 PWM Ford or Mazda: every module address except the
     * airbag (restraints) range, asked with a short wait, a block at a time.
     */
    private suspend fun searchPwmModules(c: ElmClient, already: Set<String>, progress: (Int, Int) -> Unit): List<Pair<ModuleScan.Module, ModuleScan.Answer>> {
        val all = ModuleScan.Pwm.SEARCH
        appendLog("= Searching every J1850 module address (${all.size}, airbags left out) with a read-only request")
        val back = listOfNotNull("ATST 32", CarCoverage.defaultHeader("1")?.let { "ATSH $it" })
        val found = mutableListOf<Int>()
        var done = 0
        for (block in all.chunked(16)) {
            // A shorter wait than usual (about 150 ms): J1850 modules answer well within it.
            val cmds = listOf("ATST 25" to 1000L) + block.flatMap { listOf("ATSH ${ModuleScan.Pwm.header(it)}" to 1000L, ModuleScan.Pwm.REQUEST to 1000L) }
            val replies = c.sequence(cmds, back)
            block.forEachIndexed { i, addr -> if (ModuleScan.Pwm.answered(replies[1 + i * 2 + 1])) found += addr }
            done += block.size
            progress(done, all.size)
        }
        appendLog("= Found ${found.size} answering: " + found.joinToString(", ") { String.format(java.util.Locale.US, "%02X", it) }.ifEmpty { "none" })
        val results = found.map { ModuleScan.Pwm.module(it) }.filter { it.request !in already }.map { it to readPwmModule(c, it) }
        telem("address_scan", found.map { ZrvTelemetry.Row(ModuleScan.Pwm.header(it), "ecu_address",
            ModuleScan.Pwm.nameFor(it), 1.0, "answered", null, "answered") } + moduleRows(results, "module_dtc"))
        return results
    }

    /** The second network's result: the adapter can't reach it, or what answered there. */
    sealed class SecondNetworkResult {
        object AdapterCantReach : SecondNetworkResult()
        data class Found(val modules: List<Pair<ModuleScan.Module, ModuleScan.Answer>>) : SecondNetworkResult()
    }

    /**
     * Searches a Ford's or Mazda's second network (MS-CAN) for modules and reads their codes. Needs
     * an STN adapter (OBDLink and others): it's switched to the second network for each block of
     * requests and straight back to the car's own protocol after it, so live readings carry on in
     * between. Airbag modules are never asked.
     */
    suspend fun searchSecondNetwork(progress: (Int, Int) -> Unit): SecondNetworkResult {
        val c = client ?: throw IOException("Not connected")
        val net = ModuleScan.SecondNetwork
        if (!net.isStn(c.sequence(listOf(net.IDENTIFY to 1500L)).last())) {
            appendLog("= Second network: the adapter isn't an STN adapter, so it can't switch to pins 3 and 11")
            return SecondNetworkResult.AdapterCantReach
        }
        val own = net.protocolFrom(c.sequence(listOf(net.READ_PROTOCOL to 1500L)).last())
            ?: return SecondNetworkResult.AdapterCantReach.also { appendLog("= Second network: the adapter didn't say which protocol it's on") }
        val switch = net.SWITCH to net.switchBack(own)
        val sweep = net.SWEEP
        val defaultHeader = CarCoverage.defaultHeader(_state.value.protocolCode)
        val setup = listOf(switch.first) + ModuleScan.sweepSetup(sweep)
        val teardown = listOf(switch.second) + ModuleScan.sweepTeardown(defaultHeader)
        appendLog("= Searching the second network (MS-CAN, ${sweep.requests.size} addresses, airbags left out) with a read-only request")
        val found = linkedMapOf<String, String>()
        var done = 0
        for (block in sweep.requests.chunked(16)) {
            val cmds = setup.map { it to 1500L } + block.flatMap { listOf(ModuleScan.sweepProbe(it) to 1000L, ModuleScan.UDS_REQUEST to 1000L) }
            val replies = c.sequence(cmds, teardown)
            if (net.refused(replies[0])) {
                appendLog("= Second network: the adapter can't switch to it")
                return SecondNetworkResult.AdapterCantReach
            }
            block.forEachIndexed { i, req ->
                ModuleScan.answeringAddresses(replies[setup.size + i * 2 + 1], false).firstOrNull()?.let { if (req !in found) found[req] = it }
            }
            done += block.size
            progress(done, sweep.requests.size)
        }
        appendLog("= Second network: ${found.size} answering: " + found.entries.joinToString(", ") { "${it.key}→${it.value}" }.ifEmpty { "none" })
        val modules = found.map { (req, reply) -> ModuleScan.Module(net.nameFor(req), req, reply) }.filter { !ModuleScan.isAirbag(it) }
        val results = ModuleScan.dedupeBroadcast(modules.map { it to readModule(c, it, switch) })
        telem("address_scan_ms", found.map { (req, reply) -> ZrvTelemetry.Row(req, "ecu_address_ms",
            net.nameFor(req), 1.0, "answered", reply, "answered") } + moduleRows(results, "module_dtc"))
        return SecondNetworkResult.Found(results)
    }

    /**
     * Enhanced readings: each of [readings] asked once (readings that share a request share one
     * answer), giving its value, or null when the car didn't answer it.
     */
    suspend fun readEnhanced(readings: List<com.obdreader.app.obd.EnhancedReadings.Reading>): Map<com.obdreader.app.obd.EnhancedReadings.Reading, Double?> {
        val c = client ?: throw IOException("Not connected")
        if (!c.isCan) return readings.associateWith { null }
        val defaultHeader = CarCoverage.defaultHeader(_state.value.protocolCode)
        val out = linkedMapOf<com.obdreader.app.obd.EnhancedReadings.Reading, Double?>()
        // A reading listed under several numbers (see EnhancedReadings): once one answers, the rest aren't asked.
        val found = mutableSetOf<String>()
        for ((key, group) in readings.groupBy { it.header to it.request }) {
            val (header, request) = key
            val first = group.first()
            if (group.all { it.id in found }) { group.forEach { out[it] = null }; continue }
            // A 29-bit address (Honda's transmission computer, newer Nissans): on a car that talks OBD2 on
            // 11-bit addresses, the adapter switches to the 29-bit form of the same speed for it, then back.
            val wide = header != null && header.length == 8
            val switch = if (wide && !carIs29Bit()) ModuleScan.protocolSwitch(_state.value.protocolCode) else null
            if (wide && !carIs29Bit() && switch == null) { group.forEach { out[it] = null }; continue }
            val point = when {
                header == null -> emptyList()
                wide -> listOfNotNull(switch?.first) + ModuleScan.pointAt(ModuleScan.Module(first.module, header!!, first.reply ?: com.obdreader.app.obd.EnhancedReadings.replyFor(header)))
                else -> listOfNotNull("ATSH $header", first.reply?.let { "ATCRA $it" }, "ATFCSH $header", "ATFCSD 300000", "ATFCSM 1")
            }
            // A 29-bit address with another priority than the usual 18 (GM's newer transmission computers use
            // 14): the adapter's priority is put back afterwards, so the car's own 29-bit address works again.
            val priorityBack = if (wide && header?.startsWith("18") == false) "ATCP 18" else null
            val back = if (header == null) emptyList() else ModuleScan.pointBack(defaultHeader) + listOfNotNull(priorityBack, switch?.second)
            val lines = c.sequence(point.map { it to 1500L } + (request to 2000L), back).last()
            val data = if (ElmParser.errorIn(lines) != null) null else ElmParser.extractData(lines, first.replyHeader)
            group.forEach { r -> out[r] = data?.let { d -> try { r.decode(d)?.takeIf { !it.isNaN() && !it.isInfinite() } } catch (e: Exception) { null } }?.also { found += r.id } }
        }
        telem("enhanced_readings", out.map { (r, v) -> ZrvTelemetry.Row(r.request, "enhanced", "${r.module}: ${r.name}",
            v, null, r.header, v?.let { r.format(it) } ?: "no answer") })
        return out
    }

    /**
     * Module information for each of [modules]: the standard identifiers it answers (system, part
     * number, supplier, hardware, software, serial, VIN). A module that doesn't answer the first two
     * is skipped, so this stays quick. The engine computer's OBD2 name (service 09) is added too.
     * Airbag modules of [make]'s are never asked, even if they're in [modules].
     */
    suspend fun readModuleInfo(make: String?, modules: List<ModuleScan.Module>, progress: (Int, Int) -> Unit): List<Pair<ModuleScan.Module, List<Pair<String, String>>>> {
        val c = client ?: throw IOException("Not connected")
        if (!c.isCan) return emptyList()
        val asked = modules.filter { !ModuleScan.isAirbag(make, it) }
        val ids = com.obdreader.app.obd.EnhancedReadings.IDENTIFIERS
        val out = mutableListOf<Pair<ModuleScan.Module, List<Pair<String, String>>>>()
        asked.forEachIndexed { i, m ->
            val switch = if (m.is29Bit && !carIs29Bit()) ModuleScan.protocolSwitch(_state.value.protocolCode) else null
            if (!(m.is29Bit && !carIs29Bit() && switch == null)) {
                val point = (listOfNotNull(switch?.first) + ModuleScan.pointAt(m)).map { it to 1500L }
                val back = ModuleScan.pointBack(CarCoverage.defaultHeader(_state.value.protocolCode)) + listOfNotNull(switch?.second)
                fun answered(lines: List<String>) = lines.isNotEmpty() && ElmParser.errorIn(lines) == null
                val probe = c.sequence(point + ids.take(2).map { "22${it.did}" to 1500L }, back).drop(point.size)
                if (probe.any { answered(it) }) {
                    val rest = c.sequence(point + ids.drop(2).map { "22${it.did}" to 1500L }, back).drop(point.size)
                    val fields = (probe + rest).mapIndexedNotNull { k, lines ->
                        val id = ids[k]
                        com.obdreader.app.obd.EnhancedReadings.identifierText(ElmParser.extractData(lines, "62${id.did}"))?.let { id.name to it }
                    }.toMutableList()
                    if (m.request == "7E0" || m.request == "18DA10F1") {
                        ElmParser.parseEcuNames(c.command("090A")).firstOrNull()?.let { fields.add(0, "OBD2 name" to it) }
                    }
                    appendLog("= ${m.name}: " + fields.joinToString("; ") { "${it.first} ${it.second}" }.ifEmpty { "answered, no identifiers" })
                    out += m to fields
                }
            }
            progress(i + 1, asked.size)
        }
        telem("module_info", out.flatMap { (m, fields) -> fields.filter { !it.first.startsWith("VIN") }
            .map { (k, v) -> ZrvTelemetry.Row(m.request, "module_info", "${m.name}: $k", null, null, m.reply, v) } })
        return out
    }

    /** One custom reading's value now, or null when the car didn't give one. */
    suspend fun readCustom(r: com.obdreader.app.obd.CustomReading): Double? {
        val c = client ?: throw IOException("Not connected")
        val back = if (r.header == null) emptyList() else listOfNotNull(CarCoverage.defaultHeader(_state.value.protocolCode)?.let { "ATSH $it" })
        val cmds = listOfNotNull(r.header?.let { "ATSH $it" to 1500L }, r.request to 3000L)
        val lines = c.sequence(cmds, back).last()
        if (ElmParser.errorIn(lines) != null) return null
        val v = ElmParser.extractData(lines, r.replyHeader)?.let { r.value(it) }
        telem("custom_reading", listOf(ZrvTelemetry.Row(r.request, "custom", r.name, v, r.unit, r.header, v?.toString() ?: "no answer")))
        return v
    }

    suspend fun checkEngineOil(progress: (String) -> Unit): String {
        val c = client ?: throw IOException("Not connected")
        val id = generation
        fun ready(): Boolean {
            val s = state.value
            return client === c && id == generation && s.isConnected && !s.isDemo &&
                !addressScanActive && s.readings["0D"] == 0.0
        }
        check(ready() && !hondaProbeActive)
        hondaProbeActive = true
        try {
            return com.obdreader.app.obd.ZrvOil.scan(state.value.protocolCode, ::ready, progress, c::sequence)
        } finally {
            hondaProbeActive = false
        }
    }

    /**
     * ZR-V Health experimental Honda enhanced-PID probe (تجريبي): one parked-car pass over
     * [com.obdreader.app.obd.ZrvProbe.PROBES], read-only service 22/06 requests only. Live
     * polling pauses for the run; each probe is its own atomic sequence that points the adapter
     * at the module and always restores normal live-data addressing afterwards (even on cancel,
     * via [ElmClient.sequence]'s finally). One retry on timeout/NO DATA; a security-related
     * refusal aborts the rest. [progress] is called after each probe with the results so far.
     */
    suspend fun runHondaProbe(progress: (List<com.obdreader.app.obd.ZrvProbe.Result>) -> Unit): List<com.obdreader.app.obd.ZrvProbe.Result> {
        val c = client ?: throw IOException("Not connected")
        check(!hondaProbeActive)
        val probe = com.obdreader.app.obd.ZrvProbe
        val results = mutableListOf<com.obdreader.app.obd.ZrvProbe.Result>()
        hondaProbeActive = true
        try {
            var aborted = false
            for (p in probe.PROBES) {
                if (aborted) {
                    results += com.obdreader.app.obd.ZrvProbe.Result(p.id, com.obdreader.app.obd.ZrvProbe.Status.SKIPPED, null, "", 0, com.obdreader.app.session.AppLanguage.t("اتوقفت بعد رفض أمان من وحدة قبلها","Stopped after a security refusal from an earlier module"))
                    progress(results.toList())
                    continue
                }
                var result: com.obdreader.app.obd.ZrvProbe.Result? = null
                var attempt = 0
                while (attempt < if (p.minDataBytes >= 39) 3 else 2) {
                    attempt++
                    val target = p.target
                    // On an 11-bit car the adapter briefly switches to the 29-bit form of the
                    // same CAN speed (the ZR-V already talks 29-bit, so usually no switch).
                    val switch = if (target != null && !carIs29Bit()) ModuleScan.protocolSwitch(_state.value.protocolCode) else null
                    val setup = if (target == null) emptyList()
                        else listOfNotNull(switch?.first) + probe.setupCommands(target, attempt)
                    val restore = if (target == null) emptyList()
                        else probe.restoreCommands(CarCoverage.defaultHeader(_state.value.protocolCode)) + listOfNotNull(switch?.second)
                    val cmds = setup.map { it to 1500L } + (p.request to if (p.minDataBytes >= 39) 12000L else 6000L)
                    val lines = c.sequence(cmds, restore).last()
                    result = probe.classify(p, lines).copy(attempts = attempt)
                    if (!probe.worthRetry(p, result)) break
                }
                val final = result!!
                results += final
                appendLog("= Honda probe ${p.id} (${p.requestAddress ?: "functional"} ${p.request}): ${final.status}" +
                    (final.decoded?.let { " — $it" } ?: "") + (final.detail?.let { " — $it" } ?: ""))
                if (probe.isSecurityRefusal(final)) aborted = true
                progress(results.toList())
            }
        } finally {
            hondaProbeActive = false
        }
        return results
    }

    suspend fun readVin(): String? {
        val c = client ?: throw IOException("Not connected")
        val vin = c.readVin()
        _state.update { it.copy(vin = vin, vinChecked = true) }
        return vin
    }

    /** Reads the VIN once after connecting so the make and year appear without a tap. */
    private suspend fun readVinQuietly() {
        if (_state.value.vinChecked) return
        try {
            readVin()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Many pre-2005 cars don't report a VIN; it can still be read on request.
            _state.update { it.copy(vinChecked = true) }
        }
    }

    // ---------- Live data ----------

    /**
     * Reads live data until the link drops (IOException) or the car goes quiet
     * ([IgnitionOffException]). On CAN cars it asks for up to six PIDs per request, which is
     * several times faster; if the car doesn't support that, it falls back to one at a time.
     */
    private fun recordAdapterVoltage(value: Double, measuredAt: Long) {
        if (_state.value.freshReading("42", measuredAt, 15000L)?.let { it in 8.0..16.0 } == true) return
        _state.update { it.copy(readings = it.readings + (VOLTAGE_KEY to value),
            sampledAt = it.sampledAt + (VOLTAGE_KEY to measuredAt),
            sampleSource = it.sampleSource + (VOLTAGE_KEY to "ADAPTER:ATRV")) }
        emitSample(Sample(VOLTAGE_KEY, value, measuredAt, "ADAPTER:ATRV"))
    }

    /**
     * Reads [pids] over and over until cancelled. [extras] (more standard readings the car lists)
     * aren't read every cycle: the ones in [focus] (graphed, or in a Dashboard readout) are, and the
     * rest take turns, a request's worth on every slow turn, so they don't slow the Dashboard down.
     */
    val replies = com.obdreader.app.obd.ReplyWindow()
    private suspend fun pollLoop(c: ElmClient, pids: List<Pid>, extras: List<Pid>,link:EngineLink,motion:MotionRecovery) {
        c.strictLiveSources = true
        val watch = IgnitionWatch()
        val reads = LiveReads(startMulti = c.isCan, trace = ::appendLog)
        var cycle = 0
        val plan = LivePollPlan(pids, extras, standInFor)
        val hasModuleVoltage = (pids + extras).any { it.hex == "42" }
        var timeouts = 0
        val rateWindow = ArrayDeque<Long>()
        // Trouble codes are checked shortly after connecting and then every 30 seconds, so a code
        // that appears mid-drive shows up (and can raise an alert) without tapping Read codes.
        replies.reset()
        var nextCodeCheck = SystemClock.elapsedRealtime() + FIRST_CODE_CHECK_MS

        while (currentCoroutineContext().isActive) {
            // The experimental Honda probe points the adapter at other modules; live polling
            // waits it out (the probe restores normal addressing after every request anyway).
            while ((hondaProbeActive || addressScanActive) && currentCoroutineContext().isActive) delay(200)
            val roundStart = SystemClock.elapsedRealtime()
            val seen = watched
            // A tab's chosen readings only matter while it's on screen: in the background every
            // reading takes its usual turn, so the drive's score and alerts still get their readings.
            val focused = if (seen) focus else emptySet()
            val slowTurn = cycle % 5 == 0
            val wanted = plan.wanted(roundStart,cycle,focused,reads.multi)
                .sortedBy { when(it.hex) { "0D","0C" -> 0; "10","66" -> 1; else -> 2 } }
            var answered = 0
            val now = { SystemClock.elapsedRealtime() }
            // Capture the reply instant, before slower requests finish this poll cycle.
            val received = mutableMapOf<String, Long>()
            val origin = mutableMapOf<String, String>()
            val values = object : LinkedHashMap<String,Double?>() {
                override fun put(key: String, value: Double?): Double? {
                    if (value != null) {
                        val at=now()
                        received[key]=at
                        link.reply(key,value,at)
                        motion.arrival.reply(key,value,at)
                        if(key=="0C" || key=="0D") motion.engineReply(at)
                    }
                    return super.put(key,value)
                }
            }
            try {
                reads.read(c, wanted, values)
                timeouts = 0
            } catch (e: AdapterTimeoutException) {
                if (++timeouts >= 5) throw IOException("The adapter stopped responding.")
            }

            plan.completed(wanted,received,now())

            // Counted before missed replies are held back, so the ignition-off check sees every request.
            replies.add(now()-roundStart,wanted.size,wanted.count { values[it.hex]!=null })
            val asked = values.size
            // Maker readings on screen (Gearbox temp), every couple of seconds. They're
            // left out of the ignition-off check, like the extra readings: a car may never answer them.
            values.putAll(readMakerLive(focused))
            // Stand-in readings take the place of the dashboard reading they stand in for.
            standInFor.forEach { (from, to) -> if (from in values) {
                values[to] = values.remove(from)
                received[from]?.let { received[to] = it }
                origin[to] = c.liveSource(from)
            } }
            // A reading the car didn't answer keeps its last value for a couple of tries (one missed
            // reply is common); after that it's cleared, so the app says N/A instead of an old number.
            for (k in values.keys.toList()) {
                if (values[k] == null) {
                    val n = (misses[k] ?: 0) + 1
                    misses[k] = n
                    if (n < MISSES_BEFORE_NA) values.remove(k)
                } else {
                    misses.remove(k)
                }
            }
            // Battery voltage from PID 42 (module voltage), not uncalibrated clone ATRV.
            values["42"]?.takeIf { it in 8.0..16.0 }?.let {
                values[VOLTAGE_KEY] = it
                received["42"]?.let { t -> received[VOLTAGE_KEY] = t }
                origin[VOLTAGE_KEY] = c.liveSource("42")
            }
            // Outside air pressure is only kept for boost, which follows manifold pressure.
            values.remove(Boost.BAROMETRIC.hex)?.let { lastBaro = it }
            if ("0B" in values) {
                values[Boost.KEY] = values["0B"]?.let { Boost.from(it, lastBaro) }
                origin[Boost.KEY] = "ESTIMATED:MAP-BARO"
                received["0B"]?.let { received[Boost.KEY] = it }
            }
            val t = now()
            for ((k, v) in values.entries.sortedBy { received[it.key] ?: t }) {
                if (v != null) {
                    answered++
                    emitSample(Sample(k, v, received[k] ?: t, origin[k] ?: c.liveSource(k)))
                    rateWindow.addLast(t)
                }
            }
            while (rateWindow.isNotEmpty() && t - rateWindow.first() > 3000) rateWindow.removeFirst()
            val rate = rateWindow.size / 3.0
            if (values.isNotEmpty()) _state.update { it.copy(readings = it.readings + values, sampledAt = it.sampledAt + values.keys.associateWith { received[it] ?: t }, sampleSource = it.sampleSource + values.keys.associateWith { k -> origin[k] ?: c.liveSource(k) }, rate = rate) }

            // A cycle that only asked for extra readings doesn't count: a car can list one it then
            // never answers, and that mustn't look like the ignition going off.
            link.completed(now())
            if (wanted.any { it !in extras } && watch.cycle(answered, asked)) {
                if(motion.moving && !link.moving(now())) {
                    watch.reset()
                } else if(link.moving(now())) {
                    cvtPace.suspendProbe(now())
                    LinkJournal.mark(LinkEvent.RESET)
                    throw IOException("Engine replies lost during movement")
                } else throw IgnitionOffException()
            }

            // Charging status from the latest voltage and engine speed (held steady by the watch).
            _state.value.let { st ->
                val checkedAt = now()
                val voltage = st.voltageAt(checkedAt)
                val rpm = st.freshSample("0C",checkedAt)
                val pairAt = if (rpm != null && voltage != null) minOf(rpm.sampledAt,voltage.sampledAt) else null
                val charging = chargingWatch.update(checkedAt, voltage?.value, rpm?.value, pairAt)
                if (charging != st.charging) _state.update { it.copy(charging = charging) }
            }

            // Battery check: with the ignition on and the engine off, read the battery every turn,
            // so the dip while the engine starts is caught.
            val freshRpm = _state.value.freshReading("0C", now(), 3000L)
            val engineOff = freshRpm?.let { it < 300.0 } == true
            var voltNow: Double? = null
            if (engineOff && !slowTurn && !hasModuleVoltage) {
                voltNow = try { c.readVoltage() } catch (ignored: AdapterTimeoutException) { null }
                    ?.takeIf { it in 8.0..15.5 } // uncalibrated clone ATRV (17.2 V): ignore
                voltNow?.let { v -> recordAdapterVoltage(v, now()) }
            }
            if (hasModuleVoltage) voltNow = values["42"]?.takeIf { it in 8.0..16.0 }
            batteryWatch.update(now(), voltNow, freshRpm)?.copy(atMs = System.currentTimeMillis())?.let { result ->
                appendLog("= Battery check: ${result.summary()}, ${result.rating.label.lowercase(Locale.US)}")
                // The demo car's starts are shown but not kept, so they don't fill the real history.
                if (!_state.value.isDemo) appContext?.let { ctx ->
                    val prefs = AppPrefs.of(ctx)
                    prefs.edit().putString(AppPrefs.BATTERY_CHECKS, com.obdreader.app.obd.BatteryCheck.addToHistory(prefs.getString(AppPrefs.BATTERY_CHECKS, null), result)).apply()
                }
                telem("battery_check", listOf(
                    ZrvTelemetry.Row("battery_rest", "battery", "Resting voltage", result.restingV, "V", null, result.summary()),
                    ZrvTelemetry.Row("battery_crank", "battery", "Cranking voltage", result.crankingV, "V", null, result.rating.label)))
                _state.update { it.copy(batteryCheck = result) }
            }

            if (SystemClock.elapsedRealtime() >= nextCodeCheck) {
                nextCodeCheck = SystemClock.elapsedRealtime() + CODE_CHECK_MS
                try {
                    val stored = c.readDtcs(pending = false)
                    // Keep the freeze frame read earlier while its code is still stored.
                    val codes = Codes(stored, c.readDtcs(pending = true), _state.value.codes?.freezeFrame?.takeIf { it.code in stored }, _state.value.codes?.permanent)
                    _state.update { it.copy(codes = codes) }
                    recordHistory(codes, permanentRead = false)
                } catch (ignored: AdapterTimeoutException) {
                }
            }
            if (slowTurn && !hasModuleVoltage) {
                try {
                    c.readVoltage()?.takeIf { it in 8.0..15.5 }?.let { v ->
                        recordAdapterVoltage(v, now())
                        batteryWatch.update(now(), v, null)
                    }
                } catch (ignored: AdapterTimeoutException) {
                }
            }
            pollCvt(c,link,pids,roundStart)
            cycle++
            delay(PollPace.restMs(
                focused = focused.isNotEmpty(), watched = seen, recording = LogRecorder.active.value != null,
                roundMs = SystemClock.elapsedRealtime() - roundStart,
            ))
        }
    }

    /**
     * The live maker readings in [focused] that are due ([com.obdreader.app.obd.MakerLive.EVERY_MS]),
     * by key: the value, or null when the car didn't answer. Until one of a reading's numbers has
     * answered, each turn tries them all, best known first, and after
     * [com.obdreader.app.obd.MakerLive.PROBES] tries with no answer the reading says N/A for the rest
     * of the connection. Each read points the adapter at the module and back, so nothing else changes.
     */
    private suspend fun readMakerLive(focused: Set<String>): Map<String, Double?> {
        if (makerTries.isEmpty() || focused.isEmpty()) return emptyMap()
        val out = mutableMapOf<String, Double?>()
        for ((k, tries) in makerTries) {
            val t = SystemClock.elapsedRealtime()
            if (k !in focused || k in _state.value.unsupported || t - (makerLastMs[k] ?: 0L) < com.obdreader.app.obd.MakerLive.EVERY_MS) continue
            makerLastMs[k] = t
            if (k == com.obdreader.app.obd.MakerLive.TRANS_TEMP && tries.any { it.id == "honda.trans_temp" }) {
                out[k] = freshCvt()
                continue
            }
            val found = makerFound[k]
            val answer = readEnhanced(if (found != null) listOf(found) else tries).entries.firstOrNull { it.value != null }
            if (answer != null) {
                if (found == null) {
                    appendLog("= ${com.obdreader.app.obd.MakerLive.byKey(k)?.label}: answered at ${answer.key.header} ${answer.key.request}")
                    android.util.Log.i("OBD2Live", "maker reading $k answered at ${answer.key.header} ${answer.key.request}: ${answer.value}")
                }
                makerFound[k] = answer.key
                makerProbes.remove(k)
                out[k] = answer.value
            } else if (found == null && (makerProbes.merge(k, 1, Int::plus) ?: 0) >= com.obdreader.app.obd.MakerLive.PROBES) {
                appendLog("= ${com.obdreader.app.obd.MakerLive.byKey(k)?.label}: no answer from the car")
                android.util.Log.i("OBD2Live", "maker reading $k: no answer")
                _state.update { it.copy(unsupported = it.unsupported + k) }
            } else {
                out[k] = null
            }
        }
        return out
    }

    /**
     * Adds a code read to the phone's code history (not for the demo car, so it doesn't fill the
     * real history). Permanent codes count only when they were read this time.
     */
    private fun recordHistory(codes: Codes, permanentRead: Boolean) {
        if (_state.value.isDemo) return
        val ctx = appContext ?: return
        val prefs = AppPrefs.of(ctx)
        val seen = mapOf(
            com.obdreader.app.obd.CodeHistory.Kind.STORED to codes.stored,
            com.obdreader.app.obd.CodeHistory.Kind.PENDING to codes.pending,
            com.obdreader.app.obd.CodeHistory.Kind.PERMANENT to codes.permanent.takeIf { permanentRead },
        )
        val history = com.obdreader.app.obd.CodeHistory.parse(prefs.getString(AppPrefs.CODE_HISTORY, null))
        val updated = com.obdreader.app.obd.CodeHistory.record(history, historyCar(ctx), seen, System.currentTimeMillis())
        prefs.edit().putString(AppPrefs.CODE_HISTORY, com.obdreader.app.obd.CodeHistory.encode(updated)).apply()
    }

    /** The car a code history entry belongs to: the car chosen in the app, else "Your car". */
    fun historyCar(context: Context): String = AppPrefs.savedCar(AppPrefs.of(context))?.label ?: "Your car"

    /** Writes each decoded trouble code and its meaning under the raw reply, so the log reads on its own. */
    private fun logCodes(codes: List<String>, pending: Boolean): List<String> {
        val kind = if (pending) "pending" else "stored"
        val lines = if (codes.isEmpty()) listOf("= No $kind codes")
        else listOf("= ${codes.size} $kind ${if (codes.size == 1) "code" else "codes"}:") + codes.map { "=   " + DtcLibrary.logLine(it, carMake(appContext), carYear(appContext), carModel(appContext), carEngine(appContext)) }
        lines.forEach { appendLog(it) }
        return lines
    }

    private fun appendLog(line: String) {
        _log.update { com.obdreader.app.obd.LogWindow.append(it, line, MAX_LOG_LINES) }
    }
}
