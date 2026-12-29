package com.obdreader.app.session

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obdreader.app.obd.LinkEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MotionJournal306Test {
    @Test fun retryBeforeRecorderStartsSurvivesNewSession() {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        check(android.os.Build.MODEL.contains("sdk",true) && !ObdSession.isActive)
        check(!ArchiveSync.enabled(app) && LogRecorder.saved(app).isEmpty())
        LinkJournal.begin(app,false)
        LinkJournal.mark(LinkEvent.MOTION_RETRY)
        assertTrue(LinkJournal.history(app).endsWith(" MOTION_RETRY"))
        LinkJournal.begin(app,false)
        assertTrue(LinkJournal.history(app).lines().dropLast(1).last().endsWith(" MOTION_RETRY"))
        val before=LinkJournal.history(app)
        LinkJournal.begin(app,true)
        LinkJournal.mark(LinkEvent.MOTION_RETRY)
        assertEquals(before,LinkJournal.history(app))
        assertNull(LogRecorder.active.value)
    }
}
