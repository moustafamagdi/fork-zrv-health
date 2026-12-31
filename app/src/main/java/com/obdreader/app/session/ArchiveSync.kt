package com.obdreader.app.session

import android.content.Context
import com.obdreader.app.obd.RecordingArchive
import com.obdreader.app.obd.DriveCheckpoint
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import org.json.JSONObject

/** Independent, owner-paired recording queue. References the immutable local CSV, never a route export. */
object ArchiveSync {
    private const val URL_ROOT="https://zrv-archive-302.moustafa-magdi.workers.dev"
    private const val KEY="archive302.key"
    private const val GPS="archive302.location"
    private const val PAIR="archive302.invite"
    private const val PREFIX="archive302.file."
    private val drainLock=Any()
    private var active:HttpURLConnection?=null
    private fun prefs(ctx:Context)=AppPrefs.route(ctx)
    fun enabled(ctx:Context)=!Updater.isPrivateBeta(ctx) && prefs(ctx).contains(KEY)
    internal fun paired(ctx:Context)=enabled(ctx) && !pairing(ctx) && !denied(ctx) &&
        prefs(ctx).getString(KEY,null)?.matches(Regex("[0-9a-f]{64}"))==true
    @Synchronized internal fun enablePairedLocation(ctx:Context) {
        if(paired(ctx)) prefs(ctx).edit().putBoolean(GPS,true).apply()
    }
    fun gps(ctx:Context)=enabled(ctx) && prefs(ctx).getBoolean(GPS,false)
    fun pairing(ctx:Context)=prefs(ctx).contains(PAIR)
    fun count(ctx:Context)=prefs(ctx).all.count { it.key.startsWith(PREFIX) && it.value.toString().startsWith("pending|") }
    private fun item(file:File)=PREFIX+file.name
    private fun stamp(file:File)="${file.length()}:${file.lastModified()}"
    fun status(ctx:Context,file:File):String {
        val parts=prefs(ctx).getString(item(file),null)?.split('|') ?: return "local"
        if (parts.getOrNull(1)!=stamp(file)) return "local"
        if (parts[0]=="sent" && System.currentTimeMillis()>(parts.getOrNull(3)?.toLongOrNull()?:0)+7776000000L) return "expired"
        return parts[0]
    }

    @Synchronized fun configure(ctx:Context,invite:String,location:Boolean):Boolean {
        if (Updater.isPrivateBeta(ctx)) return false
        val p=prefs(ctx)
        val edit=p.edit()
        if (!enabled(ctx) || pairing(ctx)) {
            if (!invite.matches(Regex("[0-9a-f]{24}"))) return false
            if (!enabled(ctx)) edit.putString(KEY,RecordingArchive.hex(ByteArray(32).also { SecureRandom().nextBytes(it) }))
            edit.putString(PAIR,invite)
        }
        if (!location && gps(ctx)) {
            active?.disconnect()
            for ((name,value) in p.all) if (name.startsWith(PREFIX) && value.toString().startsWith("pending|"))
                edit.putString(name,value.toString().substringBeforeLast('|')+"|false")
        }
        edit.remove("archive302.denied")
        if (!edit.putBoolean(GPS,location).commit()) return false
        TelemetryJob.schedule(ctx)
        return true
    }

    @Synchronized fun revoke(ctx:Context) {
        active?.disconnect()
        val p=prefs(ctx)
        val edit=p.edit()
        p.all.keys.filter { it.startsWith("archive302.") }.forEach { edit.remove(it) }
        edit.commit()
        if (!ZrvTelemetry.enabled(ctx)) TelemetryJob.cancel(ctx)
    }

    // Never transfer an in-progress recording across grants or add GPS consent retroactively.
    internal class Capture(val generation:String,val location:Boolean)
    @Synchronized internal fun capture(ctx:Context,demo:Boolean):Capture? {
        if (demo || !enabled(ctx)) return null
        return Capture(ZrvTelemetry.digest(prefs(ctx).getString(KEY,null) ?: return null),gps(ctx))
    }

    @Synchronized internal fun closed(ctx:Context,file:File,started:Capture?):Boolean {
        if (started==null || capture(ctx,false)?.generation!=started.generation) return false
        return enqueue(ctx,file,started.location)
    }

    @Synchronized fun enqueue(ctx:Context,file:File,permitGps:Boolean=true):Boolean {
        if (!enabled(ctx)||!file.isFile||file.extension!="csv"||file.parentFile!=LogRecorder.folder(ctx)||
            LogRecorder.active.value?.file==file) return false
        if (status(ctx,file)=="sent") return true
        if (!prefs(ctx).edit().putString(item(file),"pending|${stamp(file)}|${permitGps && gps(ctx)}").commit()) return false
        TelemetryJob.schedule(ctx)
        return true
    }

    private class Refused(val code:Int):IOException()
    private fun post(ctx:Context,key:String,path:String,data:ByteArray,id:String?=null,seq:Int?=null,
                     includesLocation:Boolean=false):JSONObject {
        val conn=URL(URL_ROOT+path).openConnection() as HttpURLConnection
        synchronized(this) {
            if (key!=prefs(ctx).getString(KEY,null) || (includesLocation && !gps(ctx))) throw IOException()
            active=conn
        }
        try {
            conn.instanceFollowRedirects=false
            conn.connectTimeout=10000
            conn.readTimeout=20000
            conn.requestMethod="POST"
            conn.doOutput=true
            conn.setRequestProperty("Authorization","Bearer $key")
            conn.setRequestProperty("Content-Type",if(path=="/begin") "application/json" else "application/octet-stream")
            if (id!=null) conn.setRequestProperty("X-Drive",id)
            val digest=RecordingArchive.hex(MessageDigest.getInstance("SHA-256").digest(data))
            if (seq!=null) {
                conn.setRequestProperty("X-Part",seq.toString())
                conn.setRequestProperty("X-Digest",digest)
            }
            conn.setFixedLengthStreamingMode(data.size)
            if (key!=prefs(ctx).getString(KEY,null) || (includesLocation && !gps(ctx))) throw IOException()
            conn.outputStream.use { it.write(data) }
            val code=conn.responseCode
            if(code!=200) throw Refused(code)
            val result=JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            if(id!=null && result.getString("id")!=id) throw IOException()
            if(seq!=null && (result.getInt("seq")!=seq || result.getString("digest")!=digest)) throw IOException()
            return result
        } finally {
            synchronized(this) { if(active===conn) active=null }
            conn.disconnect()
        }
    }

    // One retry of an earlier range alongside the new range, never beyond the daily cap.
    private val checkpointBusy=java.util.concurrent.atomic.AtomicBoolean()
    internal fun checkpoint(ctx:Context,file:File,grant:Capture,queue:DriveCheckpoint.Queue,session:Long) {
        if (!paired(ctx) || !checkpointBusy.compareAndSet(false,true)) return
        kotlin.concurrent.thread(name="Drive checkpoint", isDaemon=true) {
            try {
                repeat(2) {
                    val range=queue.next() ?: return@thread
                    synchronized(drainLock) {
                        val p=prefs(ctx)
                        val day=System.currentTimeMillis()/86400000
                        val used=if(p.getLong("archive302.day",0)==day) p.getInt("archive302.used",0) else 0
                        val key=p.getString(KEY,null) ?: return@thread
                        if(used>=24 || !paired(ctx) || ZrvTelemetry.digest(key)!=grant.generation ||
                            status(ctx,file) in setOf("sent","pending")) return@thread
                        val tmp=File(ctx.cacheDir,"checkpoint.csv")
                        try {
                            DriveCheckpoint.write(file,tmp,range.first,range.second,session)
                            if(!p.edit().putLong("archive302.day",day).putInt("archive302.used",used+1).commit()) return@thread
                            send(ctx,key,tmp,grant.location && gps(ctx),stamp(tmp),true)
                            queue.confirm(range)
                        } finally { tmp.delete() }
                    }
                }
            } catch (_:Exception) {
                // Leave this exact range first in line. The final file has a durable queue.
            } finally { checkpointBusy.set(false) }
        }
    }

    private fun send(ctx:Context,key:String,file:File,withLocation:Boolean,expected:String,partial:Boolean=false):Long {
        val tmp=File(ctx.cacheDir,"archive302.tmp")
        try {
            val m=RecordingArchive.encode(file,tmp,withLocation)
            require(stamp(file)==expected && (!partial || m.parts<=2))
            val meta=JSONObject().put("started",m.started).put("parts",m.parts).put("samples",m.samples)
                .put("gps",if(m.gps)1 else 0).put("duration",m.duration).put("rpm",m.rpm)
                .put("coolant",m.coolant).put("cvt",m.cvt).put("oil",m.oil)
            var ack=post(ctx,key,"/begin",meta.toString().toByteArray(),m.id,includesLocation=m.gps)
            val next=ack.getInt("next")
            fun checkReceipt(position:Int) {
                if(!DriveCheckpoint.validReceipt(m.parts,position,ack.getBoolean("complete"),
                        ack.optLong("received",0))) throw IOException("Unexpected archive receipt")
            }
            checkReceipt(next)
            RandomAccessFile(tmp,"r").use { source ->
                source.seek(next.toLong()*RecordingArchive.CHUNK)
                for(i in next until m.parts) {
                    val bytes=ByteArray(minOf(RecordingArchive.CHUNK.toLong(),source.length()-source.filePointer).toInt())
                    source.readFully(bytes)
                    ack=post(ctx,key,"/part",bytes,m.id,i,m.gps)
                    checkReceipt(i+1)
                }
            }
            if(!ack.getBoolean("complete") || stamp(file)!=expected) throw IOException()
            return ack.getLong("received")*1000L
        } finally { tmp.delete() }
    }

    fun drain(ctx:Context):Boolean=synchronized(drainLock) {
        val p=prefs(ctx)
        if(!enabled(ctx)) return false
        val key=p.getString(KEY,null)?:return false
        val invite=p.getString(PAIR,null)
        if(invite!=null) {
            if (denied(ctx)) return false
            try {
                val result=post(ctx,key,"/pair",invite.toByteArray())
                if(result.getString("device")!=ZrvTelemetry.digest(key)) return true
                synchronized(this) {
                    if(key!=p.getString(KEY,null)||invite!=p.getString(PAIR,null)) return true
                    p.edit().remove(PAIR).remove("archive302.denied").commit()
                }
                PersonalTrips.initialize(ctx)
            } catch(e:Refused) {
                if(e.code==403 && invite==p.getString(PAIR,null)) {
                    p.edit().putBoolean("archive302.denied",true).apply()
                    return false
                }
                return true
            }
        }
        for ((name,value) in p.all.filter { it.key.startsWith(PREFIX) && it.value.toString().startsWith("pending|") }.entries.take(5)) {
            val file=File(LogRecorder.folder(ctx),name.removePrefix(PREFIX))
            val fields=value.toString().split('|')
            val status=try {
                require(file.parentFile==LogRecorder.folder(ctx) && file.isFile && stamp(file)==fields[1])
                val at=send(ctx,key,file,fields[2]=="true" && gps(ctx),fields[1])
                "sent|${fields[1]}|${fields[2]}|$at"
            } catch(e:IllegalArgumentException) {
                "invalid|${fields[1]}"
            } catch(e:Refused) {
                when(e.code) {
                    410 -> "expired|${fields[1]}"
                    400,409,413 -> "invalid|${fields[1]}"
                    else -> return true
                }
            }
            synchronized(this) {
                if(key==p.getString(KEY,null) && p.getString(name,null)==value &&
                    !p.edit().putString(name,status).commit()) return true
            }
        }
        count(ctx)>0
    }
    fun denied(ctx:Context)=prefs(ctx).getBoolean("archive302.denied",false)
}
