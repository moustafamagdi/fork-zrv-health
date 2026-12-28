package com.obdreader.app.obd

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DriveFileImportTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun sameLengthDifferentBytesAreNotDuplicates() {
        val first = temp.newFile().apply { writeText("x,y\n1,2") }
        val second = temp.newFile().apply { writeText("x,y\n2,1") }
        assertFalse(DriveFileImport.sameContent(first, second))
        val copy = File(temp.root,"copy.csv")
        DriveFileImport.copyVerified(first, copy)
        assertTrue(DriveFileImport.sameContent(first, copy))
        try {
            DriveFileImport.copyVerified(second, copy); fail("Must not overwrite")
        } catch (_: java.io.IOException) { }
        assertTrue(DriveFileImport.sameContent(first, copy))
    }

    @Test fun legacyLineEndingsOnly() {
        val a=temp.newFile().apply { writeText("x,y\n1,2\r\n") }
        val b=temp.newFile().apply { writeText("x,y\n1,2\n") }
        assertTrue(DriveFileImport.sameRecording(a,b))
        assertFalse(DriveFileImport.sameContent(a,b))
        b.writeText("x,y\n1,3\n")
        assertFalse(DriveFileImport.sameRecording(a,b))
    }

    @Test fun repeatedRecordingTimestampDoesNotOverwrite() {
        val a = DriveFileImport.reserve(temp.root, "OBD2Reader_2026-12-26_080000")!!
        a.writeText("first")
        val b = DriveFileImport.reserve(temp.root, "OBD2Reader_2026-12-26_080000")!!
        assertNotEquals(a,b)
        assertEquals("first", a.readText())
        assertTrue(BackupFile.isDriveName(b.name))
    }
}
