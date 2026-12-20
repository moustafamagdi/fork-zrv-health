package com.obdreader.app.session

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ConsentQueueTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun revokeDuringSessionCancelsNextBatchEvenAfterReenable() {
        val queue = ConsentQueue(temp.root, "first")
        queue.append("first", "session")
        var calls = 0
        var cancelled = false
        queue.drain { token, _ ->
            queue.request(token, { cancelled = true }) {
                calls++
                queue.change(null)
                queue.change("second")
                true
            }
            queue.request(token, {}) { calls++; true } == true
        }
        queue.append("first", "stale")
        assertTrue(cancelled)
        assertEquals(1, calls)
        assertEquals(0, ConsentQueue(temp.root, "second").count())
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    @Test fun failedSendSurvivesRestartAndAppendDuringSendIsRetained() {
        val queue = ConsentQueue(temp.root, "grant")
        queue.append("grant", "A")
        assertEquals(0 to 1, queue.drain { _, _ -> false })
        val restarted = ConsentQueue(temp.root, "grant")
        assertEquals(1 to 1, restarted.drain { token, _ -> restarted.append(token, "B"); true })
        assertEquals(1 to 0, restarted.drain { _, body -> body == "B" })
        restarted.change(null)
        assertEquals(0 to 0, restarted.drain { _, _ -> error("opted out") })
    }
    @Test fun quarantineRejectedEventsUntilDiscard() {
        val q = ConsentQueue(temp.root, "first")
        q.append("first", "bad")
        q.append("first", "good")
        assertEquals(1 to 0, q.drain { _, event -> if (event == "bad") throw ConsentQueue.Rejected() else true })
        assertEquals(1, q.rejected())
        q.change(null)
        assertEquals(0, q.rejected())
    }
}
