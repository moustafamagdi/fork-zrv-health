package com.obdreader.app.obd

import java.io.File
import java.io.RandomAccessFile

internal object DriveCheckpoint {
    /** Single recorder adds immutable byte ranges. The sender advances only on a final receipt.
     * Keep a bounded backlog. The full local CSV, queued separately, remains authoritative. */
    class Queue(private var offset:Long) {
        private val ends=ArrayDeque<Long>()
        @Synchronized fun offer(end:Long) {
            if(end>(ends.lastOrNull() ?: offset) && ends.size<24) ends.addLast(end)
        }
        @Synchronized fun next():Pair<Long,Long>? = ends.firstOrNull()?.let { offset to it }
        @Synchronized fun confirm(range:Pair<Long,Long>) {
            check(next()==range)
            offset=ends.removeFirst()
        }
    }

    fun validReceipt(parts:Int,next:Int,complete:Boolean,received:Long)=
        parts in 1..128 && next in 0..parts && (if(complete) next==parts && received>0 else next<parts && received==0L)

    fun write(input:File,out:File,start:Long,end:Long,session:Long) {
        val header=input.bufferedReader().use { requireNotNull(it.readLine()) }
        require(start>0 && end-start in 1L..4_000_000L && end<=input.length())
        val bytes=ByteArray((end-start).toInt())
        RandomAccessFile(input,"r").use { it.seek(start); it.readFully(bytes) }
        require(bytes.last()==10.toByte())
        out.bufferedWriter().use { writer ->
            writer.appendLine("$header,Checkpoint")
            bytes.decodeToString().lineSequence().filter { it.isNotEmpty() }.forEach {
                writer.appendLine("$it,$session")
            }
        }
    }
}
