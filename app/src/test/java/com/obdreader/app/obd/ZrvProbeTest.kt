package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ZR-V Health experimental Honda probe: decoding, classification, header commands. */
class ZrvProbeTest {

    private fun probe(id: String) = ZrvProbe.PROBES.first { it.id == id }

    /** Frames a hex payload the way the adapter prints an ISO-TP multi-frame reply (ATH0, ATS0). */
    private fun framed(hex: String): List<String> =
        hex.chunked(14).mapIndexed { i, chunk -> "${i.toString(16).uppercase()}:$chunk" }

    private fun hexOf(bytes: IntArray): String = bytes.joinToString("") { "%02X".format(it) }

    @Test fun odometerDecodesFromResearchOffset() {
        // Research: response bytes 43-45 u24 km (17,725 recorded), run time bytes 46-47.
        val data = IntArray(48)
        data[40] = 0x00; data[41] = 0x45; data[42] = 0x3D // 17,725
        data[43] = 0x0E; data[44] = 0x10 // 3,600 s
        val result = ZrvProbe.classify(probe("odo_ecm"), framed("622660" + hexOf(data)))
        assertEquals(ZrvProbe.Status.OK, result.status)
        assertTrue(result.decoded!!.contains("17,725"))
        assertTrue(result.decoded.contains("3600"))
    }

    @Test fun fuelLevelDecodesLitres() {
        // Research: response bytes 12-13 u16 /100 litres (52.2 recorded, 57 L tank).
        val data = IntArray(57)
        data[9] = 0x14; data[10] = 0x64 // 5,220 -> 52.2 L
        val result = ZrvProbe.classify(probe("fuel_level"), framed("627029" + hexOf(data)))
        assertEquals(ZrvProbe.Status.OK, result.status)
        assertTrue(result.decoded!!.contains("52.2"))
    }

    @Test fun cvtShowsBothByteCandidatesAndSensorByte() {
        val data = IntArray(30)
        data[6] = 0x02; data[7] = 0xEE // input shaft 750 rpm
        data[22] = 200 // sensor-voltage byte (response byte 25)
        data[23] = 110 // OBDb candidate: 110-40 = 70 C
        data[26] = 75 // other candidate: 75-40 = 35 C
        val result = ZrvProbe.classify(probe("cvt_temp"), framed("622301" + hexOf(data)))
        assertEquals(ZrvProbe.Status.OK, result.status)
        assertTrue(result.decoded!!.contains("70"))
        assertTrue(result.decoded.contains("35"))
        assertTrue(result.decoded.contains("200"))
        assertTrue(result.decoded.contains("750"))
    }

    @Test fun misfireCountersDecode() {
        val data = IntArray(42)
        data[34] = 3 // cylinder 2 low byte (data 31..38 = 4 x u16)
        val result = ZrvProbe.classify(probe("misfire"), framed("622663" + hexOf(data)))
        assertEquals(ZrvProbe.Status.OK, result.status)
        assertTrue(result.decoded!!.contains("سلندر 2: 3"))
        assertTrue(result.decoded.contains("سلندر 1: 0"))
    }

    @Test fun knockDecodes() {
        val data = IntArray(16)
        data[7] = 63 // 63*2/255 = 0.494, the recorded ZR-V value
        val result = ZrvProbe.classify(probe("knock"), listOf("622662" + hexOf(data)))
        assertEquals(ZrvProbe.Status.OK, result.status)
        assertTrue(result.decoded!!.contains("0.494"))
    }

    @Test fun classificationOfRefusalsAndAdapterFailures() {
        val p = probe("odo_ecm")
        assertEquals(ZrvProbe.Status.TIMEOUT, ZrvProbe.classify(p, emptyList()).status)
        assertEquals(ZrvProbe.Status.NO_DATA, ZrvProbe.classify(p, listOf("NO DATA")).status)
        assertEquals(ZrvProbe.Status.BUFFER_FULL, ZrvProbe.classify(p, listOf("BUFFER FULL")).status)
        assertEquals(ZrvProbe.Status.ADAPTER_REFUSED, ZrvProbe.classify(p, listOf("?")).status)
        assertEquals(ZrvProbe.Status.MALFORMED, ZrvProbe.classify(p, listOf("DEADBEEF")).status)

        val nrc = ZrvProbe.classify(p, listOf("7F2231"))
        assertEquals(ZrvProbe.Status.NEGATIVE, nrc.status)
        assertTrue(nrc.detail!!.contains("31"))
        assertFalse(ZrvProbe.isSecurityRefusal(nrc))
        assertFalse(ZrvProbe.worthRetry(nrc))

        val security = ZrvProbe.classify(probe("fuel_level"), listOf("7F2233"))
        assertEquals(ZrvProbe.Status.NEGATIVE, security.status)
        assertTrue(ZrvProbe.isSecurityRefusal(security))
    }

    @Test fun retryOnlyOnTimeoutOrNoData() {
        val p = probe("cvt_temp")
        assertTrue(ZrvProbe.worthRetry(ZrvProbe.classify(p, emptyList())))
        assertTrue(ZrvProbe.worthRetry(ZrvProbe.classify(p, listOf("NO DATA"))))
        assertFalse(ZrvProbe.worthRetry(ZrvProbe.classify(p, listOf("BUFFER FULL"))))
    }

    @Test fun headerCommandSequence() {
        assertEquals(
            listOf("ATCP 18", "ATSH DA10F1", "ATCRA 18DAF110", "ATFCSH 18DA10F1", "ATFCSD 300000", "ATFCSM 1"),
            ZrvProbe.setupCommands(0x10),
        )
        assertEquals(
            listOf("ATCP 18", "ATSH DA1EF1", "ATCRA 18DAF11E", "ATFCSH 18DA1EF1", "ATFCSD 300000", "ATFCSM 1"),
            ZrvProbe.setupCommands(0x1E),
        )
        assertEquals(listOf("ATFCSM 0", "ATCRA", "ATSH 18DB33F1"), ZrvProbe.restoreCommands("18DB33F1"))
    }

    @Test fun everyProbeRequestIsReadOnly() {
        for (p in ZrvProbe.PROBES) {
            assertTrue(p.request, ReadOnlyGuard.isAllowed(p.request))
            assertTrue(p.request, p.request.startsWith("22") || p.request.startsWith("06"))
        }
        for (cmd in ZrvProbe.setupCommands(0x10) + ZrvProbe.restoreCommands("18DB33F1")) {
            assertTrue(cmd, ReadOnlyGuard.isAllowed(cmd))
        }
    }

    @Test fun logCarriesRawAndCredit() {
        val results = listOf(
            ZrvProbe.classify(probe("odo_ecm"), listOf("NO DATA")),
            ZrvProbe.Result("fuel_level", ZrvProbe.Status.SKIPPED, null, "", 0),
        )
        val log = ZrvProbe.logText("السياق: RPM 750", results, 0L)
        assertTrue(log.contains("NO DATA"))
        assertTrue(log.contains("18DA10F1"))
        assertTrue(log.contains("obdb.clutch.engineering"))
        assertTrue(log.contains("CC BY-SA 4.0"))
    }
}
