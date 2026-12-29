package com.obdreader.app.obd

import java.io.File
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.roundToLong

class Link305Test {
    @Test fun watchdog() {
        val l=EngineLink(0,setOf("0C","0D"))
        l.reply("0D",30.0,100)
        l.reply("0C",1200.0,100)
        l.reply("CVT",65.0,8900)
        l.reply("GLON",1.0,9050)
        assertFalse(l.restart(9099))
        assertTrue(l.restart(9100))
        l.pause(9300)
        assertFalse(l.restart(9500))
        l.reply("0D",0.0,9500)
        assertFalse(l.moving(9500))
        assertTrue(l.restart(30000))
        assertFalse(EngineLink(0,emptySet()).restart(30000))
    }

    @Test fun oneSignalCannotMaskTheOther() {
        val link=EngineLink(0,setOf("0C","0D"))
        link.reply("0D",0.0,100)
        assertNull(link.age(100))
        link.reply("0C",900.0,200)
        link.reply("0D",0.0,15300)
        link.completed(15300)
        assertTrue(link.restart(15300))
        link.reply("0C",900.0,15400)
        assertFalse(link.restart(15400))
    }

    @Test fun prioritizeEngineAfterTransmission() {
        val scheduler=CvtPace()
        val good=ZrvCvt.Reply(50.0)
        assertFalse(scheduler.allowed(0,null,100))
        assertFalse(scheduler.allowed(0,3000,100))
        scheduler.finish(10000,4000,good,true)
        assertFalse(scheduler.allowed(20000,200,100))
        assertTrue(scheduler.allowed(40000,200,100))
        scheduler.finish(44000,4000,good,true)
        assertFalse(scheduler.allowed(163999,200,100))
        assertTrue(scheduler.allowed(164000,200,100))
        scheduler.finish(165000,1000,good,false)
        assertFalse(scheduler.allowed(200000,200,100))
        scheduler.finish(300000,1000,ZrvCvt.Reply(refused=true),true)
        assertFalse(scheduler.allowed(600000,100,200))
    }

    @Test fun eventsSurviveArchiveWithoutInventingSamples() {
        val rows=listOf(
            "Time,Seconds,Speed (km/h),Engine RPM (rpm),Estimated fuel (L/h),Link event,Latitude,Longitude",
            "2025-01-01 12:00:00.000,0,50,1400,4,,1,2",
            "2025-01-01 12:00:05.000,5,,,,1,,",
            "2025-01-01 12:00:09.000,9,,,,2,,",
            "2025-01-01 12:00:30.000,30,40,1300,3,,1,2",
            "2025-01-01 12:00:30.200,30.2,,,,6,,")
        val input=File.createTempFile("synthetic",".csv")
        val output=File.createTempFile("archive",".gz")
        try {
            input.writeText(rows.joinToString("\n"))
            assertTrue(BackupFile.looksLikeDrive(input))
            assertFalse(RecordingArchive.encode(input,output,false).gps)
            val projected=java.util.zip.GZIPInputStream(output.inputStream()).bufferedReader().use { it.readLines() }
            assertFalse(projected.first().contains("Latitude"))
            val trip=TripReplay.read(projected.asSequence())!!
            assertEquals(2,trip.frames.size)
            assertEquals(listOf(1,2,6),trip.linkEvents.map { it.second.code })
            assertEquals(0.0,trip.fuelSeconds,.01)
            assertEquals(0.0,trip.distanceKm,.01)
        } finally { input.delete(); output.delete() }
    }

    @Test fun localReplay() {
        val paths=System.getenv("ZRV_305")?.split(File.pathSeparator) ?: return
        assertEquals(5,paths.size)
        var alerted=0
        var resets=0
        for(path in paths) {
            val trip=File(path).useLines { TripReplay.read(it)!! }
            val link=EngineLink(0,setOf("0D","0C"))
            val schedule=CvtPace()
            var polls=0
            var late=false
            var reset=false
            for(f in trip.frames) {
                val now=(f.time*1000).roundToLong()
                if(f.speed!=null && f.speedAge!=null) link.reply("0D",f.speed,now-f.speedAge)
                if(f.rpm!=null && f.rpmAge!=null) link.reply("0C",f.rpm,now-f.rpmAge)
                link.completed(now)
                late=link.delayed(now)
                if(schedule.allowed(now,link.age(now),200)) {
                    assertFalse(late)
                    polls++
                    schedule.finish(now,500,ZrvCvt.Reply(f.cvt),true)
                }
                reset=link.restart(now)
            }
            assertTrue(polls>0)
            if(late) alerted++
            if(reset) resets++
            println("Replay rows="+trip.frames.size+" delay="+late+" restart="+reset)
        }
        assertEquals(3,alerted)
        assertEquals(2,resets)
    }
}
