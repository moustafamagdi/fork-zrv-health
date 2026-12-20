package com.obdreader.app.obd

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class VehicleJournalTest {
    @Test fun comparableFillsIncludePartialCosts() {
        val start = FillUp(1L, 20.0, 100.0, true, 2.0, 0.0, 21.0)
        val partial = start.copy(atMs = 2, litres = 5.0, fullTank = false)
        val end = start.copy(atMs = 3, odometerKm = 300.0, predictedLitres = 17.0)
        val stats = VehicleJournal.stats(listOf(end, partial, start))
        assertEquals(2, stats.samples)
        assertEquals(2.0, stats.medianError)
        assertEquals(25.0, stats.cost100)
        assertNull(VehicleJournal.stats(listOf(start, end.copy(odometerKm = 80.0))).cost100)
        assertNull(VehicleJournal.stats(listOf(start, partial.copy(pricePerLitre = null), end)).cost100)
    }
    @Test fun gapsAreNotRecordedTime() {
        val stats = VehicleJournal.recording(sequenceOf("time,elapsed", "a,0.5,3", "b,6.0,0", "c,6.5,0"))
        assertEquals(1, stats.gaps)
        assertEquals(1.0, stats.seconds, 0.01)
    }
    @Test fun codesWithPartialCoverage() {
        val no = emptyList<String>()
        assertEquals("partial", VehicleJournal.coverage(no, no, null))
        assertEquals("none", VehicleJournal.coverage(no, no, no))
        assertEquals("reported", VehicleJournal.coverage(no, no, listOf("P0123")))
        assertEquals("reported", VehicleJournal.coverage(listOf("P0123"), listOf("P0456"), null))
    }
    @Test fun removeLocalRouteKeepsReadingsAndTimestamp() {
        val folder = Files.createTempDirectory("routeTest").toFile()
        val file = folder.resolve("OBD2Reader_2026-01-01_112233.csv")
        file.writeText("Time,RPM,Latitude,Longitude\n0,900,12,13\n")
        val outline = folder.resolve(RouteOutline.nameFor(file.name))
        outline.writeText("cached")
        val before = file.lastModified()
        VehicleJournal.removeRoute(file)
        assertEquals("Time,RPM\n0,900\n", file.readText())
        assertEquals(before, file.lastModified())
        assertFalse(outline.exists())
        file.delete()
        folder.delete()
    }
}
