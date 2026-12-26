package com.obdreader.app.obd

import java.io.File
import java.io.IOException
import java.io.FileOutputStream
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Files remain in their existing format. Comparison and copying are byte-exact, not metadata-based. */
object DriveFileImport {
    private fun digest(file: File): ByteArray {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                hash.update(buffer, 0, n)
            }
        }
        return hash.digest()
    }

    fun sameContent(a: File, b: File): Boolean =
        a.isFile && b.isFile && a.length() == b.length() && digest(a).contentEquals(digest(b))

    /** Reserve the recording name atomically before starting the writer. */
    fun reserve(folder: File, stem: String): File? {
        for (n in 1..999) {
            val f = File(folder, stem + (if (n == 1) "" else "_$n") + ".csv")
            if (f.createNewFile()) return f
        }
        return null
    }

    /** Copy to same directory, fsync, verify bytes, then atomically rename; never replace a file. */
    fun copyVerified(source: File, destination: File) {
        if (destination.exists()) throw IOException("Recording already exists")
        val part = File.createTempFile("zrv-import-", ".part", destination.parentFile)
        try {
            source.inputStream().buffered().use { input ->
                FileOutputStream(part).use { out -> input.copyTo(out); out.fd.sync() }
            }
            if (!sameContent(source, part)) throw IOException("Recording copy failed verification")
            // Reserve the destination to prevent another importer/recorder racing this one.
            if (!destination.createNewFile()) throw IOException("Recording already exists")
            try {
                Files.move(part.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: Exception) {
                destination.delete()
                throw e
            }
        } finally {
            part.delete()
        }
    }
}
