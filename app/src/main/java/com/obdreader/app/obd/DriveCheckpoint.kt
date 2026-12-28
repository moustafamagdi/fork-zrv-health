package com.obdreader.app.obd

import java.io.File
import java.io.RandomAccessFile

internal object DriveCheckpoint {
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
