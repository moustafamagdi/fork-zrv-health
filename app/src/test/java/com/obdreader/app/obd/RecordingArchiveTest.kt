package com.obdreader.app.obd

import org.junit.Test
import org.junit.Assert.*
import java.io.File
import java.util.zip.GZIPInputStream

class RecordingArchiveTest {
    @Test fun projectionRetainsEverySampleAndExcludesGpsByDefault() {
        val file=File.createTempFile("OBD2Reader_2026-01-01_081500_",".csv")
        val zip=File.createTempFile("archive",".gz")
        try {
            val sample="Time,Seconds,Engine RPM (rpm),Coolant (°C),Oil temp (°C),CVT temperature (C),Age ms 0C,Source BOOST,Latitude,Longitude,Location accuracy (m)\n"+
                "2026-01-01 08:15:00.000,0,1000,80,,40,0,ESTIMATED:MAP-BARO,1,2,3\n"+
                "2026-01-01 08:15:00.200,0.200,900,81,,41,20,,,,\n"
            file.writeText(sample)
            val m=RecordingArchive.encode(file,zip,false)
            assertEquals(2,m.samples)
            assertEquals(950.0,m.rpm!!,0.0)
            assertNull(m.oil)
            assertEquals(81.0,m.coolant!!,0.0)
            fun text()=GZIPInputStream(zip.inputStream()).bufferedReader().use { it.readText() }
            assertEquals(sample.lines().dropLast(1).joinToString("\n",postfix="\n"){it.split(',').dropLast(3).joinToString(",")},text())
            assertEquals(m,RecordingArchive.encode(file,zip,false))
            assertTrue(RecordingArchive.encode(file,zip,true).gps)
            assertEquals(sample,text())
            file.writeText(sample.replace("Latitude","VIN"))
            assertThrows(IllegalArgumentException::class.java){ RecordingArchive.encode(file,zip,false) }
            file.writeText(sample.replace("ESTIMATED:MAP-BARO","unreviewed"))
            assertThrows(IllegalArgumentException::class.java){ RecordingArchive.encode(file,zip,false) }
        } finally { file.delete(); zip.delete() }
    }
    @Test fun localRoundTripWhenExplicitlyRequested() {
        val root=System.getenv("ZRV_LOCAL_FIXTURES")?:return
        val files=root.split(File.pathSeparator).map { File(it) }
        assertEquals(3,files.size)
        val tmp=File.createTempFile("offline",".gz")
        try {
            for (file in files) for(gps in listOf(false,true)) {
                val m=RecordingArchive.encode(file,tmp,gps)
                file.bufferedReader().use { raw ->
                    GZIPInputStream(tmp.inputStream()).bufferedReader().use { back ->
                        val columns=raw.readLine().split(',')
                        val keep=columns.indices.filter {gps || columns[it] !in setOf("Latitude","Longitude","Location accuracy (m)")}
                        check(back.readLine()==keep.joinToString(","){columns[it]})
                        repeat(m.samples) {
                            val row=raw.readLine().split(',')
                            check(back.readLine()==keep.joinToString(","){row[it]})
                        }
                        check(back.readLine()==null && raw.readLine()==null)
                    }
                }
            }
        } finally { tmp.delete() }
    }
}
