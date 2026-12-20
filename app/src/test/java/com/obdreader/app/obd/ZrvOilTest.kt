package com.obdreader.app.obd

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ZrvOilTest {
    // OBDb Civic 2015 DA10 and Accord 2012 DA11, ISO-TP payload prefixes,
    // presented in ELM headers-off form. Neither is a ZR-V sample.
    private val civic = listOf("0:622666FB8000","1:0000007C585601","2:FF003300680000")
    private val accord = listOf("0:622666FF0000","1:00000065484604","2:FF383301000000")

    @Test fun positionsExcludeServiceAndDid() {
        fun decode(lines: List<String>) = ZrvOil.decode(ElmParser.extractData(lines,"622666")!!)
        assertEquals(ZrvOil.Candidates(-40,64),decode(civic))
        assertEquals(ZrvOil.Candidates(16,-40),decode(accord))
        assertNull(decode(civic.take(2)))
        assertNull(ZrvOil.decode(IntArray(14)))
        val existing = ZrvProbe.PROBES.single { it.request == "222666" }
        assertTrue(ZrvProbe.classify(existing,civic).decoded!!.contains("d14 = 64"))
    }

    @Test fun allTargetsReadOnlyAndRestored() = runBlocking {
        val requests = mutableListOf<String>()
        val labels = ZrvOil.scan("A7",{ true },{}) { cmds, restore ->
            assertTrue((cmds.map { it.first } + restore).all { ReadOnlyGuard.isAllowed(it) })
            if (cmds.last().first == "015C") {
                assertTrue(restore.isEmpty())
                listOf(listOf("41 5C 80"))
            } else {
                assertEquals("222666",cmds.last().first)
                assertTrue(restore.containsAll(listOf("ATFCSM 0","ATCRA","ATAT1")))
                requests.add(cmds.single { it.first.startsWith("ATSH ") }.first)
                listOf(when(requests.size) { 1 -> civic; 2 -> listOf("NO DATA"); else -> accord })
            }
        }
        assertEquals(listOf("ATSH DA10F1","ATSH DA0EF1","ATSH DA11F1"),requests)
        assertTrue(labels.contains("88 °C") && labels.contains("d14 = 64") && labels.contains("d11 = 16"))
        assertTrue(labels.contains("NO DATA"))
    }

    @Test fun failedReadsDoNotBecomeTemperatures() = runBlocking {
        var i = 0
        val report = ZrvOil.scan("6",{ true },{}) { cmds, restore ->
            if (i > 0) {
                assertEquals("ATSP7",cmds.first().first)
                assertEquals("ATSP6",restore.last())
            }
            listOf(when(i++) {
                0 -> listOf("NO DATA")
                1 -> civic.take(2)
                2 -> listOf("7F 22 31")
                else -> listOf("622301FF")
            })
        }
        assertEquals(4,i)
        assertFalse(report.contains("°C"))
        assertTrue(report.contains("7F 22 31"))
    }

    @Test fun refusalAndDisconnectStopFurtherRequests() = runBlocking {
        var count = 0
        ZrvOil.scan("7",{ true },{}) { _,_ ->
            listOf(listOf(if (count++ == 0) "NO DATA" else "7F2233"))
        }
        assertEquals(2,count)
        count = 0
        assertTrue(runCatching {
            ZrvOil.scan("7",{ count == 0 },{}) { _,_ -> count++; emptyList() }
        }.isFailure)
        assertEquals(1,count)
    }
}
