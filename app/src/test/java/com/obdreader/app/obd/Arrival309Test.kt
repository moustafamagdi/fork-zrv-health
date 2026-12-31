package com.obdreader.app.obd

import java.util.zip.GZIPInputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class Arrival309Test {
    @get:Rule val temp=TemporaryFolder()
    private fun stopped() = Arrival().apply {
        for(i in 0L..12L) {
            reply("0C",750.0,i*1000)
            reply("0D",0.0,i*1000)
        }
        lost(15000)
    }

    @Test fun isolatedFixDoesNotPermanentlyDisarm() {
        val a=stopped()
        assertFalse(a.check(50000,12.0,50000,false))
        assertFalse(a.check(104999,null,0,false))
        assertTrue(a.check(105000,null,0,false))
        val b=stopped()
        assertFalse(b.check(105000,9.0,105000,false))
        assertTrue(b.check(107001,9.0,105000,false))
    }
    @Test fun sustainedMotionPreventsEndEvenAcrossRetries() {
        val a=stopped()
        for(i in 60L..65L) assertFalse(a.check(i*1000,12.0,i*1000,false))
        a.lost(80000)
        assertFalse(a.check(200000,null,0,false))
    }
    @Test fun irregularPollingAndTransportLossKeepOriginalDeadline() {
        val a=stopped()
        a.reply("0C",730.0,18900)
        a.reply("0D",0.0,19000)
        a.lost(21000)
        a.lost(35000)
        assertFalse(a.check(110999,null,0,false))
        assertTrue(a.check(111000,null,0,false))
    }
    @Test fun sensorSaturationDoesNotMaskOtherHotReadings() {
        val alt=CarCoverage.STAND_INS.single { it.forHex=="05" }.pid
        val standard=Pids.dashboard.single { it.hex=="05" }
        assertTrue(alt.decode(intArrayOf(1,255,0)).isNaN())
        assertTrue(alt.decode(intArrayOf(2,0,255)).isNaN())
        assertTrue(standard.decode(intArrayOf(255)).isNaN())
        assertEquals(118.0,alt.decode(intArrayOf(1,158,0)),0.0)
        assertEquals(120.0,standard.decode(intArrayOf(160)),0.0)
    }
    @Test fun replayAndManifestIgnoreSpikeWithoutEditingRawFile() {
        val f=temp.newFile()
        val text="Time,Seconds,Coolant (C)\n2025-01-01 01:00:00.000,0,215\n2025-01-01 01:00:01.000,1,115\n"
        f.writeText(text)
        val trip=TripReplay.read(text.lineSequence())!!
        assertNull(trip.frames.first().coolant)
        assertEquals(115.0,trip.frames.last().coolant!!,0.0)
        val zip=temp.newFile()
        assertEquals(115.0,RecordingArchive.encode(f,zip,false).coolant!!,0.0)
        assertEquals(text,GZIPInputStream(zip.inputStream()).bufferedReader().use { it.readText() })
        assertEquals(text,f.readText())
    }
    @Test fun retriedCheckpointKeepsItsDigestWhileRecorderAppends() {
        val csv=temp.newFile()
        csv.writeText("Time,Seconds,Engine RPM (rpm)\n")
        val queue=DriveCheckpoint.Queue(csv.length())
        fun append(i:Int) {
            csv.appendText("2025-01-01 00:00:0$i.000,$i,720\n")
            queue.offer(csv.length())
        }
        fun encode():String {
            val (start,end)=queue.next()!!
            val part=temp.newFile()
            DriveCheckpoint.write(csv,part,start,end,12)
            return RecordingArchive.encode(part,temp.newFile(),false).id
        }
        append(0)
        val original=encode()
        append(1)
        assertEquals(original,encode())
        queue.confirm(queue.next()!!)
        assertNotEquals(original,encode())
    }

    @Test fun lostReceiptRetriesOriginalRangeBeforeNewerRange() {
        val q=DriveCheckpoint.Queue(15)
        q.offer(100)
        val first=q.next()!!
        q.offer(220)
        assertEquals(first,q.next())
        assertFalse(DriveCheckpoint.validReceipt(2,1,true,1000))
        assertFalse(DriveCheckpoint.validReceipt(2,2,false,0))
        assertFalse(DriveCheckpoint.validReceipt(2,2,true,0))
        assertTrue(DriveCheckpoint.validReceipt(2,1,false,0))
        assertTrue(DriveCheckpoint.validReceipt(2,2,true,1000))
        q.confirm(first)
        assertEquals(100L to 220L,q.next())
        assertTrue(runCatching { q.confirm(first) }.isFailure)
        q.confirm(q.next()!!)
        assertNull(q.next())
    }
}
