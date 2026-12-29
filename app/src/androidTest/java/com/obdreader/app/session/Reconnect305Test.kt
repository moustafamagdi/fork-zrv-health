package com.obdreader.app.session

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obdreader.app.MainActivity
import com.obdreader.app.obd.*
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith

/** Exercise the normal startup, socket, recorder and retry path on a clean offline AVD. */
@RunWith(AndroidJUnit4::class)
class Reconnect305Test {
    @Test fun movingAdapterGoesSilent() {
        val runner=InstrumentationRegistry.getInstrumentation()
        val app=runner.targetContext
        check(android.os.Build.MODEL.contains("sdk",true) && !ArchiveSync.enabled(app))
        check(LogRecorder.saved(app).isEmpty() && !ObdSession.isActive)
        val server=ServerSocket(0,2,InetAddress.getByName("127.0.0.1"))
        val count=AtomicInteger()
        val freeze=java.util.concurrent.atomic.AtomicBoolean()
        // On an isolated emulator, exercise the same transport with a responsive adapter
        // and an unresponsive ECU. No Android provider or real location is modified.
        val gpsCase=InstrumentationRegistry.getArguments().getString("gps306")=="true"
        val speed=if(gpsCase) 0 else 42
        DemoTestHooks.fixedSpeed=speed
        thread(isDaemon=true) {
            runCatching {
                while(!server.isClosed) {
                    val socket=server.accept()
                    val first=count.incrementAndGet()==1
                    thread(isDaemon=true) {
                        runCatching {
                            socket.use {
                                val demo=DemoTransport()
                                demo.open()
                                val reader=it.getInputStream().bufferedReader()
                                val writer=it.getOutputStream()
                                while(true) {
                                    val cmd=reader.readLine() ?: break
                                    if(first && freeze.get()) {
                                        if(!gpsCase) continue
                                        if(!cmd.startsWith("AT")) {
                                            writer.write("NO DATA\r\r>".toByteArray())
                                            writer.flush()
                                            continue
                                        }
                                    }
                                    val reply=demo.exchange(cmd,1000)
                                    writer.write((reply+">").toByteArray())
                                    writer.flush()
                                }
                            }
                        }
                    }
                }
            }
        }
        val prefs=AppPrefs.of(app)
        check(!prefs.contains(AppPrefs.LAST_TYPE))
        prefs.edit().putString(AppPrefs.LAST_TYPE,AppPrefs.TYPE_WIFI).putString(AppPrefs.HOST,"127.0.0.1")
            .putInt(AppPrefs.PORT,server.localPort).putBoolean(AppPrefs.AUTO_RECONNECT,true).commit()
        AppPrefs.route(app).edit().putBoolean(AppPrefs.AUTO_RECORD,true).commit()
        val activity=runner.startActivitySync(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun awaitStep(name:String,condition:()->Boolean) {
            repeat(350) { if(condition()) return; Thread.sleep(100) }
            fail(name+" phase "+ObdSession.state.value.phase+" sockets "+count.get()+" events "+LinkJournal.history(app))
        }
        try {
            awaitStep("first speed") { ObdSession.state.value.readings["0D"]==speed.toDouble() && (LogRecorder.active.value?.rows ?: 0)>0 }
            val file=LogRecorder.active.value!!.file
            freeze.set(true)
            if(gpsCase) {
                awaitStep("ignition wait") { ObdSession.state.value.title=="Ignition off" }
                Thread.sleep(3000)
                assertEquals(1,count.get())
                // Do not mix stationary emulator provider callbacks with synthetic motion.
                runner.runOnMainSync { GpsSpeed.stop() }
                val listener=GpsSpeed::class.java.getDeclaredField("listener").apply { isAccessible=true }
                    .get(GpsSpeed) as android.location.LocationListener
                repeat(22) {
                    runner.runOnMainSync {
                        listener.onLocationChanged(android.location.Location("gps").apply {
                            elapsedRealtimeNanos=android.os.SystemClock.elapsedRealtimeNanos()
                            this.speed=17f/3.6f
                            speedAccuracyMetersPerSecond=0.5f
                        })
                    }
                    check(GpsSpeed.reliableSpeed()?.let { it in 16.0..18.0 }==true) { "Synthetic fix unavailable" }
                    Thread.sleep(500)
                }
                assertTrue("GPS permitted="+GpsSpeed.permitted(app)+" state="+ObdSession.state.value.title+
                    " events="+LinkJournal.history(app),LinkJournal.history(app).contains("MOTION_RETRY"))
            }
            awaitStep("reconnected") { count.get()>=2 && LinkJournal.history(app).contains("RESUMED") &&
                ObdSession.state.value.readings["0D"]==speed.toDouble() }
            assertEquals(file,LogRecorder.active.value?.file)
            Thread.sleep(800)
            runner.runOnMainSync { ObdSession.disconnect() }
            awaitStep("closed") { LogRecorder.active.value==null }
            val replay=file.useLines { TripReplay.read(it)!! }
            assertTrue(replay.linkEvents.any { it.second==LinkEvent.RESUMED })
            assertTrue(replay.linkEvents.any { it.second==LinkEvent.LOST })
            if(gpsCase) {
                assertTrue(replay.linkEvents.any { it.second==LinkEvent.MOTION_RETRY })
                assertFalse(replay.frames.any { (it.speed ?: 0.0)>0 })
                assertEquals(2,count.get())
                Thread.sleep(1500)
                assertFalse(ObdSession.isActive)
                assertEquals(2,count.get())
            }
            assertEquals(1,LogRecorder.saved(app).size)
            assertTrue(BackupFile.looksLikeDrive(file))
            val projected=java.io.File.createTempFile("archive",".gz",app.cacheDir)
            try { assertFalse(RecordingArchive.encode(file,projected,false).gps) } finally { projected.delete() }
        } finally {
            runner.runOnMainSync { ObdSession.disconnect(); activity.finish() }
            server.close()
            DemoTestHooks.fixedSpeed=null
            prefs.edit().remove(AppPrefs.LAST_TYPE).remove(AppPrefs.PORT).remove(AppPrefs.HOST).commit()
        }
    }
}
