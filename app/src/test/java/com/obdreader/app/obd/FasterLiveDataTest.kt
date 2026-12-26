package com.obdreader.app.obd

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Faster live data": on CAN cars, live requests tell the adapter how many answers to expect, and
 * never at the cost of a reading.
 */
class FasterLiveDataTest {

    private val rpm = Pids.dashboard.first { it.hex == "0C" }
    private val wanted = Pids.dashboard.filter { it.hex in setOf("0C", "0D", "05") }

    /**
     * The demo car (CAN, 11-bit 500 kbaud) behind an adapter. [counts] says what the adapter does with
     * a request that ends in a count: answers it properly, doesn't know it ("?"), or stops after the
     * first answer it gets, which may not hold everything ([cutShort]).
     */
    private class Adapter(private val counts: String = "ok", private val can: Boolean = true) : ObdTransport {
        override val name = "fake"
        val asked = mutableListOf<String>()
        private val demo = DemoTransport().also { it.open() }

        override fun open() {}
        override fun close() = demo.close()

        override fun exchange(command: String, timeoutMs: Long): String {
            asked += command
            if (!can && command == "ATDPN") return "A3\r\r"
            val counted = command.startsWith("01") && command.length % 2 == 1
            return when {
                !counted -> demo.exchange(command, timeoutMs)
                counts == "?" -> "?\r\r"
                // Only the first reading in the answer (as if the rest came in a frame it didn't wait for).
                counts == "cutShort" -> demo.exchange(command.dropLast(1), timeoutMs).let { r ->
                    val line = r.trim()
                    if (line.length > 8) line.substring(0, 8) + "\r\r" else r
                }
                else -> demo.exchange(command, timeoutMs)
            }
        }
    }

    private suspend fun connected(adapter: Adapter, on: Boolean = true) =
        ElmClient(adapter).also { it.initialize(); it.fasterLiveData = { on }; adapter.asked.clear() }

    @Test
    fun theFirstRequestGoesTheNormalWayThenWithACount() = runBlocking {
        val adapter = Adapter()
        val c = connected(adapter)
        assertNotNull(c.readPid(rpm))
        assertNotNull(c.readPid(rpm))
        assertNotNull(c.readPid(rpm))
        assertEquals(listOf("010C", "010C1", "010C1"), adapter.asked)
    }

    @Test
    fun strictProductionModeDoesNotStopAtFirstEcu() = runBlocking {
        val adapter = Adapter()
        val c = connected(adapter)
        c.strictLiveSources = true
        repeat(3) { assertNotNull(c.readPid(rpm)) }
        assertEquals(listOf("010C","010C","010C"), adapter.asked)
    }

    @Test
    fun severalReadingsAtOnceAreCountedToo() = runBlocking {
        val adapter = Adapter()
        val c = connected(adapter)
        val request = "01" + wanted.joinToString("") { it.hex }
        assertEquals(wanted.size, c.readPids(wanted).size)
        assertEquals(wanted.size, c.readPids(wanted).size)
        assertEquals(listOf(request, request + "1"), adapter.asked)
    }

    @Test
    fun offMeansNoCount() = runBlocking {
        val adapter = Adapter()
        val c = connected(adapter, on = false)
        repeat(3) { assertNotNull(c.readPid(rpm)) }
        assertEquals(listOf("010C", "010C", "010C"), adapter.asked)
    }

    @Test
    fun carsThatArentOnCanAreNeverCounted() = runBlocking {
        val adapter = Adapter(can = false)
        val c = connected(adapter)
        repeat(3) { c.readPid(rpm) }
        assertTrue(adapter.asked.all { it == "010C" })
    }

    @Test
    fun anAdapterThatDoesntKnowCountsLosesNoReadings() = runBlocking {
        val adapter = Adapter(counts = "?")
        val c = connected(adapter)
        val pids = Pids.dashboard.filter { it.hex in setOf("0C", "0D", "05", "11", "04") }
        // Every reading still comes back, every time.
        repeat(4) { for (p in pids) assertNotNull("${p.hex} lost", c.readPid(p)) }
        // After three requests came back short when counted, nothing is counted any more.
        adapter.asked.clear()
        for (p in pids) c.readPid(p)
        assertTrue(adapter.asked.toString(), adapter.asked.all { it.length == 4 })
    }

    @Test
    fun aCountedAnswerThatHoldsFewerReadingsIsAskedAgainAndThatRequestIsNoLongerCounted() = runBlocking {
        val adapter = Adapter(counts = "cutShort")
        val c = connected(adapter)
        val request = "01" + wanted.joinToString("") { it.hex }
        assertEquals(wanted.size, c.readPids(wanted).size)
        assertEquals(wanted.size, c.readPids(wanted).size)
        assertEquals(wanted.size, c.readPids(wanted).size)
        assertEquals(listOf(request, request + "1", request, request), adapter.asked)
    }

    @Test
    fun aQuietCarDoesntStopTheCounting() = runBlocking {
        val adapter = object : ObdTransport {
            override val name = "fake"
            val asked = mutableListOf<String>()
            var awake = true
            private val demo = DemoTransport().also { it.open() }
            override fun open() {}
            override fun close() = demo.close()
            override fun exchange(command: String, timeoutMs: Long): String {
                asked += command
                return if (!awake && command.startsWith("01")) "NO DATA\r\r" else demo.exchange(command, timeoutMs)
            }
        }
        val c = ElmClient(adapter).also { it.initialize(); it.fasterLiveData = { true } }
        assertNotNull(c.readPid(rpm))
        adapter.awake = false
        assertEquals(null, c.readPid(rpm)) // asked counted, then the normal way: still nothing
        adapter.awake = true
        adapter.asked.clear()
        assertNotNull(c.readPid(rpm))
        assertEquals(listOf("010C1"), adapter.asked)
    }

    @Test
    fun theCountComesOffForEverythingThatReadsRequests() {
        assertEquals("010C", ElmParser.withoutAnswerCount("010C1"))
        assertEquals("010C0DA6", ElmParser.withoutAnswerCount("010C0DA62"))
        assertEquals("010C", ElmParser.withoutAnswerCount("010C"))
        assertEquals("ATSP6", ElmParser.withoutAnswerCount("ATSP6"))
        assertEquals("22F190", ElmParser.withoutAnswerCount("22F190"))
        assertEquals("0902", ElmParser.withoutAnswerCount("0902"))
    }

    @Test
    fun framesAreCountedFromTheReply() {
        assertEquals(1, ElmParser.frameCount(listOf("410C1AF8")))
        assertEquals(2, ElmParser.frameCount(listOf("410C1AF8", "410C1AF0")))
        assertEquals(3, ElmParser.frameCount(listOf("00E", "0: 41 0C 1A F8 0D 32", "1: 05 7B 11 40 04 33", "2: 00 00 00 00 00 00")))
        assertEquals(0, ElmParser.frameCount(listOf("NO DATA")))
        assertEquals(0, ElmParser.frameCount(listOf("?")))
    }
}
