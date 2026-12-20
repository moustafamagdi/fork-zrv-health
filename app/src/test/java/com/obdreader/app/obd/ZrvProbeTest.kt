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
        assertTrue(result.decoded!!.contains("r29/d26"))
        assertTrue(result.decoded.contains("35"))
        assertTrue(result.decoded.contains("مرفوض"))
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
        data[10] = 63 // 63*2/255 = 0.494, the recorded ZR-V value (candidate d10)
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
            listOf("ATCP 18", "ATSH DA10F1", "ATCRA 18DAF110", "ATFCSH 18DA10F1", "ATAT0", "ATST FF", "ATFCSD 30010A", "ATFCSM 1"),
            ZrvProbe.setupCommands(0x10),
        )
        assertEquals(
            listOf("ATCP 18", "ATSH DA1EF1", "ATCRA 18DAF11E", "ATFCSH 18DA1EF1", "ATAT0", "ATST FF", "ATFCSD 30010A", "ATFCSM 1"),
            ZrvProbe.setupCommands(0x1E),
        )
        assertEquals(listOf("ATFCSM 0", "ATAT1", "ATST 32", "ATCRA", "ATSH 18DB33F1"), ZrvProbe.restoreCommands("18DB33F1"))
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

    @Test fun truncatedOdometerFromRealCarLogIsLabelledCut() {
        // Verbatim frames from the user's 2026-12-18 20:55 in-car run (ELM327 v2.1
        // clone, old ATFCSD 300000): the ECM reply stops at frame 4 = 31 data bytes,
        // before the odometer km at data bytes 40-42. Must read as cut, with counts.
        val lines = listOf(
            "01B", "0:622660801FFF", "1:F3FFF000000000", "2:00000000000000",
            "3:00006EB43B0201", "4:00040040008300",
        )
        val result = ZrvProbe.classify(probe("odo_ecm"), lines)
        assertEquals(ZrvProbe.Status.OK, result.status)
        assertTrue(result.decoded!!.contains("الرد اتقطع"))
        assertTrue(result.decoded.contains("31"))
        assertTrue(result.decoded.contains("43"))
        assertTrue(result.detail!!.contains("الرد اتقطع"))
        // And the shared log carries the same label.
        val log = ZrvProbe.logText("السياق", listOf(result), 0L)
        assertTrue(log.contains("الرد اتقطع"))
    }

    @Test fun truncatedMisfireFromRealCarLogIsLabelledCut() {
        // Same run: 222663 also stopped at 31 data bytes; counts live at data 31-38.
        val lines = listOf(
            "01B", "0:622663F33FFC", "1:3FF0E000010F02", "2:00000101000002",
            "3:00910000000000", "4:00000000000000",
        )
        val result = ZrvProbe.classify(probe("misfire"), lines)
        assertTrue(result.decoded!!.contains("الرد اتقطع"))
        assertTrue(result.decoded.contains("39"))
    }

    @Test fun fullLengthReplyIsNotLabelledCut() {
        val data = IntArray(48)
        data[40] = 0x00; data[41] = 0x45; data[42] = 0x3D
        val result = ZrvProbe.classify(probe("odo_ecm"), framed("622660" + hexOf(data)))
        assertFalse(result.decoded!!.contains("اتقطع"))
        assertEquals(null, result.detail)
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

    // ---- Verbatim frames from the user's 2026-12-18 20:55 in-car run ----
    // Context: coolant 51 C, RPM 993, PID42 14.34 V, ELM327 v2.1 clone.

    @Test fun realCvtFramePrimaryCandidateIs33RejectedIsMinus40() {
        val lines = listOf("01B", "0:6223019E48AF", "1:2000000003C400", "2:0000000E000000",
            "3:0000005C001A00", "4:5E79499100003F")
        val result = ZrvProbe.classify(probe("cvt_temp"), lines)
        assertEquals(ZrvProbe.Status.OK, result.status)
        assertTrue(result.decoded!!.contains("مؤكدة r29/d26): 33"))
        assertTrue(result.decoded.contains("مرفوض (r26/d23): -40"))
        assertTrue(result.decoded.contains("r25/d22): 26"))
        val data = ElmParser.extractData(lines, "622301")!!
        val cands = ZrvTelemetryLogic.cvtCandidates(data)
        assertEquals(33.0, cands[ZrvTelemetryLogic.CVT_PRIMARY]!!, 0.001)
        assertEquals(-40.0, cands[ZrvTelemetryLogic.CVT_REJECTED]!!, 0.001)
        val scores = ZrvTelemetryLogic.scoreCvtCandidates(
            cands.filterKeys { it != ZrvTelemetryLogic.CVT_SENSOR }, 51.0, null, false)
        assertEquals(ZrvTelemetryLogic.CVT_PRIMARY, scores.first().name)
        assertTrue(scores.first().score > scores.last().score)
    }

    @Test fun realKnockFrameCandidateOffset() {
        val lines = listOf("01B", "0:6226622B0033", "1:71600700000000", "2:3F000F26000000",
            "3:00000000000000", "4:01010000002800")
        val result = ZrvProbe.classify(probe("knock"), lines)
        assertTrue(result.decoded!!.contains("0.494"))
        assertTrue(result.decoded.contains("غير مؤكد"))
    }

    @Test fun realBatteryFrameCandidateNearPid42() {
        val lines = listOf("01B", "0:622681F80F80", "1:00000038700253", "2:426E0000000000",
            "3:00C08080141800", "4:00000000000000")
        val result = ZrvProbe.classify(probe("battery_block"), lines)
        assertTrue(result.decoded!!.contains("14.45"))
    }

    @Test fun realFuelPressureFrameShowsNoImplausibleValue() {
        val lines = listOf("01B", "0:62268EFE0000", "1:0000E003C803EB", "2:40006F00000000",
            "3:00000000000000", "4:00000000000000")
        val result = ZrvProbe.classify(probe("di_fuel_pressure"), lines)
        assertFalse(result.decoded!!.contains("573,470"))
        assertTrue(result.decoded.contains("غير مؤكد") || result.decoded.contains("مفيش مرشح"))
    }

    @Test fun realMode06FramesDecodeZeroMisfires() {
        val a2 = listOf("013", "0:46A20B240000", "1:0000FFFFA20C24", "2:00000000FFFF")
        val r2 = ZrvProbe.classify(probe("mode06_a2"), a2)
        assertTrue(r2.decoded!!.contains("TID 0B"))
        assertTrue(r2.decoded.contains("قيمة 0"))
        assertFalse(r2.decoded.contains("9216"))
        val a3 = listOf("013", "0:46A30B240001", "1:0000FFFFA30C24", "2:00010000FFFF")
        val r3 = ZrvProbe.classify(probe("mode06_a3"), a3)
        assertTrue(r3.decoded!!.contains("قيمة 1"))
        assertFalse(r3.decoded.contains("9216"))
    }

    @Test fun clusterProbesKnownNoResponseNeverRetry() {
        for (id in listOf("odo_cluster", "fuel_level", "outside_temp", "range", "maint_absent")) {
            val p = probe(id)
            assertTrue(id, p.knownNoResponse)
            assertTrue(id, p.nameAr.contains("لا رد"))
            assertFalse(id, ZrvProbe.worthRetry(p, ZrvProbe.classify(p, listOf("NO DATA"))))
            assertFalse(id, ZrvProbe.worthRetry(p, ZrvProbe.classify(p, emptyList())))
        }
        // Engine/TCM probes still retry once.
        assertTrue(ZrvProbe.worthRetry(probe("cvt_temp"), ZrvProbe.classify(probe("cvt_temp"), listOf("NO DATA"))))
    }

    @Test fun warmOdometerTruncatedShowsCandidateAndRetries() {
        val lines = listOf("01B", "0:622660801FFF", "1:F3FFF000000000", "2:00000000000000",
            "3:00006EDA3B2201", "4:00040040408300")
        val r = ZrvProbe.classify(probe("odo_ecm"), lines)
        assertTrue(r.decoded!!.contains("28,378"))
        assertTrue(r.detail!!.contains("فريم"))
        assertTrue(ZrvProbe.worthRetry(probe("odo_ecm"), r))
    }

    @Test fun warmMisfireTruncatedRetries() {
        val lines = listOf("01B", "0:622663F33FFC", "1:3FF0E0000E0F0F", "2:00000101000002",
            "3:00910000000000", "4:00000000000000")
        val r = ZrvProbe.classify(probe("misfire"), lines)
        assertTrue(r.detail!!.contains("اتقطع"))
        assertTrue(ZrvProbe.worthRetry(probe("misfire"), r))
    }

    @Test fun setupPacingVariantsAndTiming() {
        assertTrue(ZrvProbe.setupCommands(0x10, 1).contains("ATFCSD 30010A"))
        assertTrue(ZrvProbe.setupCommands(0x10, 2).contains("ATFCSD 30020A"))
        assertTrue(ZrvProbe.setupCommands(0x10, 3).contains("ATFCSD 300132"))
        assertTrue(ZrvProbe.setupCommands(0x10, 1).contains("ATAT0"))
        assertTrue(ZrvProbe.restoreCommands(null).contains("ATAT1"))
    }

    @Test fun cvtConfirmedWarm() {
        val lines = listOf("01B", "0:6223019E48AF", "1:2000000002E800", "2:00000008000000",
            "3:00000080001B00", "4:5D366F90000045")
        val r = ZrvProbe.classify(probe("cvt_temp"), lines)
        assertTrue(r.decoded!!.contains("مؤكدة"))
        assertTrue(r.decoded.contains("71"))
    }
}
