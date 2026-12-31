package com.obdreader.app.obd

import java.io.File
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

/** Accept the recorder and replay schemas only. Rebuild the projection before compression. */
internal object RecordingArchive {
    const val CHUNK = 98304
    data class Manifest(val id:String,val started:String,val samples:Int,val duration:Double,
        val gps:Boolean,val rpm:Double?,val coolant:Double?,val cvt:Double?,val oil:Double?,val parts:Int)

    private val numeric = setOf("Seconds","Engine RPM (rpm)","Engine RPM","Speed (km/h)","Throttle body (%)",
        "Engine load (%)","Coolant (°C)","Coolant (C)","Intake air (°C)","Manifold pressure (kPa)",
        "MAF airflow (g/s)","Timing advance (°)","Fuel level (%)","Ambient air (°C)","Oil temp (°C)",
        "Oil temp (C)","Boost (kPa)","Battery (V)","Forward g (g)","Sideways g (g)","CVT temperature (C)",
        "Estimated fuel (L/h)","Part","Checkpoint","Link event")
    private val location = setOf("Latitude","Longitude","Location accuracy (m)")
    private val provenance = Regex("(Age ms|Source) ([A-F0-9]{2}|BOOST|VOLT|GLON|GLAT|CVT|FLOW)")
    private val source = Regex("ECU:[A-Fa-f0-9]{3,8}:[A-F0-9]{2}|ECU_UNIDENTIFIED:[A-Z0-9_]{2,12}|PHONE:(GLON|GLAT)|HONDA_UDS:222301_INFERRED|ESTIMATED:MAF|ESTIMATED:MAP-BARO|ADAPTER:ATRV")
    private val time = Regex("20[0-9]{2}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}([.][0-9]{1,3})?")
    private val stamp = Regex("OBD2Reader_(20[0-9]{2}-[0-9]{2}-[0-9]{2})_([0-9]{2})([0-9]{2})([0-9]{2})")
    fun hex(bytes:ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    fun encode(file:File, out:File, includeGps:Boolean):Manifest {
        require(file.length() in 1..256L*1024*1024)
        val hash = MessageDigest.getInstance("SHA-256")
        var started = ""
        var rows = 0
        var gps = false
        var duration = 0.0
        var sum = 0.0
        var count = 0
        var coolant:Double? = null
        var cvt:Double? = null
        var oil:Double? = null
        file.bufferedReader().use { input ->
            val header = requireNotNull(input.readLine()).removePrefix("\uFEFF").split(',')
            require(header.size in 2..100 && header.distinct().size==header.size && "Seconds" in header)
            require(header.all { it=="Time" || it in numeric || it in location || provenance.matches(it) })
            gps = includeGps && "Latitude" in header && "Longitude" in header
            val keep = header.indices.filter { gps || header[it] !in location }
            val sources = header.map { it.startsWith("Source ") }
            if ("Time" !in header) {
                val m = requireNotNull(stamp.find(file.name)).groupValues
                started = "${m[1]} ${m[2]}:${m[3]}:${m[4]}"
            }
            GZIPOutputStream(DigestOutputStream(out.outputStream().buffered(),hash)).bufferedWriter().use { writer ->
                writer.write(keep.joinToString(",") { header[it] })
                writer.write("\n")
                while (true) {
                    val line = input.readLine() ?: break
                    require(line.length<=8192)
                    val cells = line.split(',')
                    require(cells.size==header.size)
                    for (i in keep) {
                        val v = cells[i]
                        if (header[i]=="Time") {
                            require(time.matches(v))
                            if (rows==0) started=v
                        } else if (v.isEmpty()) continue
                        else if (sources[i]) require(source.matches(v))
                        else {
                            require(v.length<=32)
                            val n=v.toDouble()
                            require(n.isFinite())
                            when (header[i]) {
                                "Link event" -> require(LinkEvent.parse(v)!=null)
                                "Seconds" -> duration=maxOf(duration,n)
                                "Engine RPM","Engine RPM (rpm)" -> {sum+=n;count++}
                                "Coolant (C)","Coolant (°C)" -> if(CoolantReading.usable(n)) coolant=maxOf(coolant?:n,n)
                                "CVT temperature (C)" -> cvt=maxOf(cvt?:n,n)
                                "Oil temp (C)","Oil temp (°C)" -> oil=maxOf(oil?:n,n)
                            }
                        }
                    }
                    writer.write(keep.joinToString(",") { cells[it] })
                    writer.write("\n")
                    require(++rows<=2000000)
                }
            }
        }
        require(rows>0 && out.length()<=128L*CHUNK)
        return Manifest(hex(hash.digest()),started,rows,duration,gps,if(count==0)null else sum/count,
            coolant,cvt,oil,((out.length()+CHUNK-1)/CHUNK).toInt())
    }
}
