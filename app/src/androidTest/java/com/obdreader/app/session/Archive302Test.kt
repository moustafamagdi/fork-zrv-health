package com.obdreader.app.session

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obdreader.app.obd.RecordingArchive
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class Archive302Test {
    @Test fun recordingCloseRequiresOriginalGrantAndGpsScope() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        check(android.os.Build.MODEL.contains("sdk",ignoreCase=true) && !ArchiveSync.enabled(ctx))
        val file=File.createTempFile("OBD2Reader_2026-01-01_000000_",".csv",LogRecorder.folder(ctx))
        val temp=File.createTempFile("project",".gz",ctx.cacheDir)
        try {
            file.writeText("Time,Seconds,Engine RPM (rpm),Age ms 0C,Source 0C,Source FLOW,Latitude,Longitude\n"+
                "2026-01-01 00:00:00.000,0,800,4,ECU:7E8:0C,ESTIMATED:MAF,1,2\n")
            assertFalse(ArchiveSync.enqueue(ctx,file))
            val code="0".repeat(24)
            assertTrue(ArchiveSync.configure(ctx,code,false))
            assertNull(ArchiveSync.capture(ctx,true))
            val capture=ArchiveSync.capture(ctx,false)
            assertTrue(ArchiveSync.configure(ctx,code,true))
            assertTrue(ArchiveSync.closed(ctx,file,capture))
            assertEquals("pending",ArchiveSync.status(ctx,file))
            assertEquals(1,ArchiveSync.count(ctx))
            assertTrue(AppPrefs.route(ctx).getString("archive302.file."+file.name,"")!!.endsWith("|false"))
            assertFalse(RecordingArchive.encode(file,temp,false).gps)
            assertTrue(RecordingArchive.encode(file,temp,true).gps)
            ArchiveSync.revoke(ctx)
            assertEquals(0,ArchiveSync.count(ctx))
            assertTrue(ArchiveSync.configure(ctx,code,false))
            assertFalse(ArchiveSync.closed(ctx,file,capture))
            assertTrue(file.isFile)
        } finally {
            ArchiveSync.revoke(ctx)
            temp.delete()
            file.delete()
        }
    }
}
