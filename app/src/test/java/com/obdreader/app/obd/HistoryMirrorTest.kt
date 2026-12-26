package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryMirrorTest {
    @Test fun migrationAndRestore() {
        assertEquals(HistoryMirror.Action.IMPORT_LEGACY, HistoryMirror.action("old", null, null))
        assertEquals(HistoryMirror.Action.CURRENT, HistoryMirror.action("same", "same", null))
        assertEquals(HistoryMirror.Action.IMPORT_LEGACY, HistoryMirror.action("restored", "same", null))
    }

    @Test fun resumeAfterInterruptedDualWrite() {
        assertEquals(HistoryMirror.Action.FINISH_MIRROR, HistoryMirror.action("old", "new", "old"))
        assertEquals(HistoryMirror.Action.FINISH_MIRROR, HistoryMirror.action("new", "new", "old"))
        assertEquals(HistoryMirror.Action.CONFLICT, HistoryMirror.action("different", "new", "old"))
    }
}
