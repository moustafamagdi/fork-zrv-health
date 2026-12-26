package com.obdreader.app.obd

import org.junit.Assert.*
import org.junit.Test

class CanLiveReplyTest {
    @Test fun selectsAddressedEngineNotTransmission() {
        val lines = listOf("7E9 04 41 0C 0F A0 00 00 00","7E8 04 41 0C 1A F8 00 00 00")
        val r=CanLiveReply.enginePid(lines,3,0x0C,2)!!
        assertEquals("7E8",r.ecu)
        assertEquals(listOf(0x1A,0xF8),r.payload.toList())
        assertNull(CanLiveReply.enginePid(lines.take(1),3,0x0C,2))
        assertNull(CanLiveReply.enginePid(listOf("410C1AF8"),3,0x0C,2))
        assertNull(CanLiveReply.enginePid(lines + "7E804410C1BF8000000",3,0x0C,2))
    }

    @Test fun validates29bitAndRejectsIncompleteOrCrossEcu() {
        val first="18DAF11010094168010A0B0C"
        val good="18DAF110210D0E0F00000000"
        val wrong="18DAF11E210D0E0F00000000"
        assertEquals(listOf(1,10,11,12,13,14,15),CanLiveReply.enginePid(listOf(first,good),8,0x68,7)!!.payload.toList())
        assertNull(CanLiveReply.enginePid(listOf(first,wrong),8,0x68,7))
        assertNull(CanLiveReply.enginePid(listOf(first,good.replace("21","22")),8,0x68,7))
    }
}
