package com.obdreader.app.session

import java.io.File
import java.util.UUID

/** An old worker may finish its request, but can never claim a new grant or recreate deleted data. */
internal class ConsentQueue(private val directory: File, initial: String?) {
    class Rejected : Exception()
    private val drainLock = Any()
    private var grant = initial
    private var cancel: (() -> Unit)? = null

    @Synchronized fun current() = grant

    @Synchronized fun adopt(id: String) { check(grant == null); grant = id }

    @Synchronized fun change(next: String?) {
        grant = next
        runCatching { cancel?.invoke() }
        cancel = null
        directory.listFiles()?.filter { it.extension in setOf("json", "tmp", "rejected") }?.forEach { it.delete() }
    }

    @Synchronized fun append(token: String, data: String) {
        if (token != grant) return
        directory.mkdirs()
        // Preserve accepted events on overflow and refuse new entries until space is available.
        val used = directory.listFiles().orEmpty().sumOf { it.length() }
        if (used + data.toByteArray().size > 16L * 1024 * 1024) throw java.io.IOException("Queue full")
        val tmp = File.createTempFile("event", ".tmp", directory)
        try {
            tmp.writeText(data)
            if (!tmp.renameTo(File(directory, token + "-" + UUID.randomUUID() + ".json"))) throw java.io.IOException("Cannot persist event")
        } finally { tmp.delete() }
    }

    @Synchronized private fun pending(token: String) =
        directory.listFiles()?.filter { it.name.startsWith(token + "-") && it.extension == "json" }.orEmpty()

    @Synchronized fun rejected() = directory.listFiles()?.count { it.extension == "rejected" } ?: 0
    @Synchronized fun count() = grant?.let { pending(it).size } ?: 0

    fun <T> request(token: String, abort: () -> Unit, send: () -> T?): T? {
        synchronized(this) {
            if (token != grant) return null
            cancel = abort
        }
        return try { send() } finally {
            synchronized(this) { if (cancel === abort) cancel = null }
        }
    }

    fun drain(send: (String, String) -> Boolean): Pair<Int, Int> = synchronized(drainLock) {
        val token = current() ?: return 0 to 0
        var sent = 0
        for (file in pending(token)) {
            if (current() != token) break
            try {
                if (!send(token, file.readText())) break
                if (file.delete()) sent++
                if (sent >= 10) break
            } catch (_: Rejected) {
                file.renameTo(File(directory, file.nameWithoutExtension + ".rejected"))
            } catch (_: Exception) {
                // Back off on network failures.
                break
            }
        }
        sent to count()
    }
}
