package com.obdreader.app.obd

import java.io.File
import org.junit.Test
import org.junit.Assert.*
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.util.zip.GZIPInputStream

class Journey304Test {
    @get:Rule val temp=TemporaryFolder()

    @Test fun checkpointBoundaries() {
        val csv=temp.newFile()
        csv.writeText("Time,Seconds,Engine RPM (rpm),Latitude,Longitude\n")
        val start=csv.length()
        csv.appendText("2025-01-01 01:00:00.123,1,900,22,33\n")
        val end=csv.length()
        csv.appendText("2025-01-01 01:00:01.123,2,800,22,33\n")
        val chunk=temp.newFile()
        DriveCheckpoint.write(csv,chunk,start,end,123)
        val zip=temp.newFile()
        val m=RecordingArchive.encode(chunk,zip,false)
        assertEquals(1,m.samples)
        assertFalse(m.gps)
        val raw=GZIPInputStream(zip.inputStream()).bufferedReader().use { it.readText() }
        assertTrue(raw.contains("Checkpoint"))
        assertFalse(raw.contains("Latitude"))
        assertTrue(runCatching { DriveCheckpoint.write(csv,chunk,start,end-1,123) }.isFailure)
    }

    @Test fun changesNeedThreeComparableValues() {
        val normal=JourneyTrend(1200.0,8.0,85.0,null)
        val high=normal.copy(fuel=10.0,coolant=96.0,cvt=60.0)
        assertNull(high.changes(listOf(normal,normal)).fuel)
        val change=high.changes(listOf(normal,normal,normal.copy(fuel=18.0)))
        assertEquals(25.0,change.fuel!!,.001)
        assertEquals(11.0,change.coolant!!,.001)
        assertNull(change.cvt)
    }

    @Test fun localRecordings() {
        val files=System.getenv("ZRV_FOUR_FILES")?.split(File.pathSeparator) ?: return
        assertEquals(4,files.size)
        val backup=File(File(files.first()).parentFile,"archive.zip")
        if(backup.exists()) {
            val recovered=backup.inputStream().use { BackupFile.read(it,temp.newFolder()) }
            assertTrue(recovered.settings.isEmpty())
            assertEquals(3,recovered.drives.size)
            assertFalse(recovered.info.hasRoutes)
            assertEquals(files.take(3).map { File(it).readLines().size }.sorted(),recovered.drives.map { it.readLines().size }.sorted())
        }
        val earlier=mutableListOf<JourneyTrend>()
        for (path in files) {
            val csv=File(path)
            val trip=csv.useLines { TripReplay.read(it)!! }
            val m=RecordingArchive.encode(csv,temp.newFile(),false)
            assertFalse(m.gps)
            assertEquals(m.samples,trip.frames.size)
            val q=TripQuality(trip)
            val lost=trip.frames.zipWithNext().sumOf { (a,b) -> (b.time-a.time).takeIf { it>2 } ?: 0.0 }
            assertTrue(trip.fuelSeconds<=trip.duration-lost+0.001)
            val review=JourneyReview(trip,q)
            assertEquals(trip.duration-lost,review.measured,.001)
            assertEquals(lost<trip.duration*.1,review.eligible)
            val trend=JourneyTrend.from(trip)
            assertEquals(q.coverage { it.coolant }.fraction>=.9,trend.coolant!=null)
            assertEquals(q.coverage { it.cvt }.fraction>=.9,trend.cvt!=null)
            assertNull(trend.changes(earlier).fuel)
            if(review.eligible) earlier.add(trend)
            println("startup ${review.first} ready=${review.ready} move=${review.move?.time} eligible=${review.eligible}")
            println("replay ${m.samples} seconds=${trip.duration} gaps=$lost paired=${q.quality} consumption=${trip.consumption}")
        }
    }
}
