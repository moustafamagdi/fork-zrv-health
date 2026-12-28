package com.obdreader.app.session

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obdreader.app.obd.BackupFile
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class Recovery304Test {
    @Test fun recoverOnceAndRestoreProjectedArchiveTwice() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        check(android.os.Build.MODEL.contains("sdk",ignoreCase=true) && !ArchiveSync.enabled(ctx))
        val file=File(LogRecorder.folder(ctx),"OBD2Reader_2025-01-01_000000.csv")
        check(file.createNewFile())
        val dir=File(ctx.cacheDir,"synthetic304").apply { mkdirs() }
        val partial=File(dir,"OBD2Reader_2025-01-01_000004.csv")
        val another=File(dir,"OBD2Reader_2025-01-02_000004.csv")
        val copy=File(file.parentFile,another.name)
        check(!copy.exists())
        val p=AppPrefs.route(ctx)
        val marker="archive302.open."+file.name
        try {
            file.writeText("Time,Seconds,Engine RPM (rpm),Latitude,Longitude\n2025-01-01 00:00:04.000,4,800,1,2\n")
            partial.writeText("Time,Seconds,Engine RPM (rpm)\n2025-01-01 00:00:04.000,4,800\n")
            another.writeText(partial.readText().replace("01-01","01-02"))
            assertTrue(ArchiveSync.configure(ctx,"0".repeat(24),false))
            val capture=ArchiveSync.capture(ctx,false)!!
            p.edit().putString(marker,capture.generation+"|false").commit()
            repeat(2) { LogRecorder.recover(ctx) }
            assertFalse(p.contains(marker))
            assertEquals(1,ArchiveSync.count(ctx))
            val events=File(file.path+".events")
            assertEquals(1,events.readLines().size)
            val content=BackupFile.Contents(BackupFile.Info(1,"Cloudflare 304",1,false,false),
                emptyList(),0,listOf(partial,another))
            assertEquals(1,Backups.restore(ctx,content).drivesAdded)
            assertEquals(2,Backups.restore(ctx,content).drivesAlreadyThere)
            assertEquals(1,ArchiveSync.count(ctx))
            assertTrue("Latitude" in file.readText())
        } finally {
            ArchiveSync.revoke(ctx)
            listOf(file,partial,another,copy,File(file.path+".events")).forEach { it.delete() }
        }
    }
}
