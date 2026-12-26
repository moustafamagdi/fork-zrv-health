package com.obdreader.app.obd

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Live readings several at a time, and the switch to one at a time for cars that refuse that. */
class LiveReadsTest {

    private val wanted = Pids.dashboard.filter { it.hex in setOf("0C", "0D", "05") }
    private val zrvFast = Pids.dashboard.filter { it.hex in setOf("0C", "0D", "11", "04", "0B", "0E") }

    /** The demo car, except that it answers [multi] requests for several readings only if asked to. */
    private class Car(private val multi: Boolean, private val awake: Boolean = true) : ObdTransport {
        override val name = "fake"
        val asked = mutableListOf<String>()
        private val demo = DemoTransport().also { it.open() }

        override fun open() {}
        override fun close() = demo.close()

        override fun exchange(command: String, timeoutMs: Long): String {
            asked += command
            val severalReadings = command.startsWith("01") && command.length > 4
            return when {
                !awake -> "NO DATA\r\r"
                severalReadings && !multi -> "NO DATA\r\r"
                else -> demo.exchange(command, timeoutMs)
            }
        }
    }

    @Test
    fun aCarThatAnswersSeveralAtOnceIsAskedOnce() = runBlocking {
        val car = Car(multi = true)
        val reads = LiveReads(startMulti = true)
        val values = reads.read(ElmClient(car), wanted)
        assertTrue(reads.multi)
        assertEquals(wanted.map { it.hex }.toSet(), values.keys)
        assertTrue(values.values.all { it != null })
        assertEquals(1, car.asked.size)
    }

    @Test
    fun aCarThatRefusesSeveralAtOnceSwitchesToOneAtATime() = runBlocking {
        val car = Car(multi = false)
        val reads = LiveReads(startMulti = true)
        val c = ElmClient(car)
        val first = reads.read(c, wanted)
        assertFalse(reads.multi)
        assertEquals(wanted.map { it.hex }.toSet(), first.keys)
        assertTrue(first.values.all { it != null })
        // From then on every reading is asked for on its own.
        car.asked.clear()
        reads.read(c, wanted)
        assertEquals(wanted.map { "01" + it.hex }, car.asked)
    }

    @Test
    fun aQuietCarDoesntLookLikeOneThatRefusesSeveralAtOnce() = runBlocking {
        // Ignition off: nothing answers, single or several. Keep asking several at a time.
        val reads = LiveReads(startMulti = true)
        val values = reads.read(ElmClient(Car(multi = true, awake = false)), wanted)
        assertTrue(reads.multi)
        assertTrue(values.values.all { it == null })
    }

    @Test
    fun aCarThatIsntOnCanIsAskedOneAtATimeFromTheStart() = runBlocking {
        val car = Car(multi = true)
        val reads = LiveReads(startMulti = false)
        val values = reads.read(ElmClient(car), wanted)
        assertNotNull(values["0C"])
        assertEquals(wanted.map { "01" + it.hex }, car.asked)
    }

    @Test
    fun aTruncatedMultiFrameAnswerStillGetsThrottleLoadManifoldAndTiming() = runBlocking {
        // The ZR-V clone adapter hands back only the first frame of the six-PID answer:
        // RPM and speed arrive, throttle/load/manifold/timing are cut off. Each missing
        // reading must be asked for on its own, and several-at-a-time switched off.
        val car = object : ObdTransport {
            override val name = "fake"
            val asked = mutableListOf<String>()
            private val demo = DemoTransport().also { it.open() }
            override fun open() {}
            override fun close() = demo.close()
            override fun exchange(command: String, timeoutMs: Long): String {
                asked += command
                val several = command.startsWith("01") && command.length > 4
                return if (several) "410C0BB80D00\r\r" else demo.exchange(command, timeoutMs)
            }
        }
        val reads = LiveReads(startMulti = true)
        val values = reads.read(ElmClient(car), zrvFast)
        assertFalse(reads.multi)
        for (hex in listOf("0C", "0D", "11", "04", "0B", "0E")) {
            assertNotNull("PID $hex", values[hex])
        }
        assertTrue(car.asked.containsAll(listOf("0111", "0104", "010B", "010E")))
    }
    @Test fun aSilentSingleIsNotRetriedAgainInTheSameRoundAfterMultiFallsBack() = runBlocking {
        val car = object : ObdTransport {
            override val name = "fake"
            val asked = mutableListOf<String>()
            private val demo = DemoTransport().also { it.open() }
            override fun open() {}
            override fun close() = demo.close()
            override fun exchange(command: String, timeoutMs: Long): String {
                asked += command
                return when {
                    command.startsWith("01") && command.length > 4 -> "410C0BB8\r\r"
                    command == "0105" -> "NO DATA\r\r"
                    else -> demo.exchange(command,timeoutMs)
                }
            }
        }
        val reads=LiveReads(startMulti=true)
        val values=reads.read(ElmClient(car),wanted+wanted.first())
        assertFalse(reads.multi)
        assertEquals(1,car.asked.count{it=="0105"})
        assertNullValue(values["05"])
        assertNotNull(values["0C"])
        assertNotNull(values["0D"])
    }

    private fun assertNullValue(value:Double?) = org.junit.Assert.assertNull(value)
}
