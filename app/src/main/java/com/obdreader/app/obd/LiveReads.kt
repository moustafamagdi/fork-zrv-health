package com.obdreader.app.obd

/**
 * One round of live readings. On CAN cars it asks for several readings in one request, which is
 * several times faster; if the car doesn't support that, it switches to one at a time for the rest
 * of the connection.
 */
class LiveReads(startMulti: Boolean, private val trace:((String)->Unit)?=null) {
    private suspend fun <T> request(ids:String, missing:(T)->String?, read:suspend ()->T):T {
        val at=now()
        try {
            val result=read()
            val elapsed=now()-at
            val absent=missing(result)
            if(absent!=null || elapsed>=1500) trace?.invoke("PID $ids ${elapsed}ms "+(absent?.let { "no value $it" } ?: "slow"))
            return result
        } catch(e:java.util.concurrent.CancellationException) { throw e }
        catch(e:Exception) {
            trace?.invoke("PID $ids ${now()-at}ms ${e.javaClass.simpleName}")
            throw e
        }
    }
    private suspend fun single(c:ElmClient,p:Pid)=request(p.hex,{if(it==null) p.hex else null}) { c.readPid(p) }

    /** Whether readings are asked for several at a time. */
    var multi: Boolean = startMulti
        private set

    /** Readings that answered neither several-at-a-time nor on their own; not retried every round. */
    private val silent = mutableMapOf<String,Long>()
    private fun now() = System.nanoTime()/1_000_000L

    /**
     * Reads [wanted] into [values], each one's value by hex (null for one the car didn't answer).
     * Throws [AdapterTimeoutException] if the adapter stops replying; [values] then keeps the
     * readings that came before.
     */
    suspend fun read(c: ElmClient, wanted: List<Pid>, values: MutableMap<String, Double?> = mutableMapOf()): MutableMap<String, Double?> {
        val attemptedSingle = mutableSetOf<String>()
        val unique = wanted.distinctBy { it.hex }
        if (multi) {
            for (chunk in unique.chunked(ElmClient.MAX_MULTI_PIDS)) {
                val got = request(chunk.joinToString("+") { it.hex },{ result ->
                    chunk.filterNot { it in result }.joinToString("+") { it.hex }.ifEmpty { null }
                }) { c.readPids(chunk) }
                if (got.isEmpty() && chunk.size > 1) {
                    // Either the car is quiet (ignition off) or it doesn't support multi-PID
                    // requests. If a single request works, it's the latter: switch to one at a time.
                    attemptedSingle += chunk.first().hex
                    val single = single(c,chunk.first())
                    if (single != null) {
                        multi = false
                        values[chunk.first().hex] = single
                        break
                    }
                }
                for (p in chunk) values[p.hex] = got[p]
            }
            // A partial answer is not proof the rest don't exist: clone adapters can hand back
            // only the first frame(s) of a multi-frame reply (on the ZR-V that kept RPM and
            // speed and silently dropped throttle/load/manifold/timing every round). Ask for
            // each missing reading on its own; if one answers that way, several-at-a-time
            // can't be trusted on this adapter, so switch to one at a time for the connection.
            if (multi) {
                var filled = false
                for (p in unique) {
                    if (values[p.hex] != null) { silent.remove(p.hex); continue }
                    if (p.hex in attemptedSingle) continue
                    if (silent[p.hex]?.let { now()-it < 30_000L } == true) continue
                    attemptedSingle += p.hex
                    val single = single(c,p)
                    if (single != null) { values[p.hex] = single; filled = true } else silent[p.hex] = now()
                }
                if (filled) multi = false
            }
        }
        if (!multi) {
            for (p in unique) if (p.hex !in attemptedSingle && (p.hex !in values || values[p.hex] == null)) values[p.hex] = single(c,p)
        }
        return values
    }
}
