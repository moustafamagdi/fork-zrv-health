package com.obdreader.app.session

import android.content.Context
import android.os.SystemClock
import com.obdreader.app.obd.LinkEvent
import java.util.concurrent.ConcurrentLinkedQueue

internal object LinkJournal {
    private const val HISTORY="link305.history"
    data class Mark(val at:Long,val type:LinkEvent)
    private var sink:ConcurrentLinkedQueue<Mark>?=null
    private var context:Context?=null
    private var last:LinkEvent?=null
    var delays=0
        private set
    var recoveries=0
        private set
    var arrived=false
        private set
    fun resetReport() { delays=0; recoveries=0; arrived=false }
    @Volatile var waiting=false
        private set
    @Volatile var restoredAt=-1L
        private set
    @Volatile var lastCore:Long?=null
        private set
    @Synchronized fun begin(app:Context,demo:Boolean) {
        context=if(demo) null else app.applicationContext
        waiting=false
        lastCore=null
        restoredAt=-1
        last=null
        resetReport()
        mark(LinkEvent.START)
    }
    @Synchronized fun attach(q:ConcurrentLinkedQueue<Mark>) { sink=q }
    @Synchronized fun detach(q:ConcurrentLinkedQueue<Mark>) { if(sink===q) sink=null }
    fun history(ctx:Context)=AppPrefs.route(ctx).getString(HISTORY,"").orEmpty()
    @Synchronized fun mark(type:LinkEvent) {
        val app=context ?: return
        if(last==type) return
        if(type==LinkEvent.LATE) delays++
        if(type==LinkEvent.RESUMED) recoveries++
        if(type==LinkEvent.ARRIVED) arrived=true
        val now=SystemClock.elapsedRealtime()
        if(type in listOf(LinkEvent.MOTION_RETRY,LinkEvent.MOTION_LIMIT,LinkEvent.LATE,LinkEvent.RESET,LinkEvent.LOST,LinkEvent.BLUETOOTH,LinkEvent.IGNITION)) waiting=true
        if(type==LinkEvent.RESUMED) {
            waiting=false
            restoredAt=now
        }
        last=type
        sink?.let { if(it.size<128) it.add(Mark(now,type)) }
        val record=System.currentTimeMillis().toString()+" "+type.name
        val recent=(history(app).lines().filter { it.isNotBlank() }.takeLast(95)+record).joinToString("\n")
        val edit=AppPrefs.route(app).edit().putString(HISTORY,recent)
        if(type==LinkEvent.MOTION_RETRY || type==LinkEvent.MOTION_LIMIT || type==LinkEvent.RESET) {
            if(!edit.commit()) android.util.Log.w("EngineLink","Could not persist recovery event")
        } else edit.apply()
    }
    fun update(now:Long,age:Long?,late:Boolean) {
        if(age!=null) lastCore=now-age
        if(late && !waiting) mark(LinkEvent.LATE)
        if(waiting && age!=null && age in 0L..2500L) mark(LinkEvent.RESUMED)
    }
    fun status(now:Long):String? {
        val age=lastCore?.let { (now-it).coerceAtLeast(0)/1000 }
        return when {
            waiting -> AppLanguage.t("⚠ تأخر بيانات المحرك","⚠ Engine data delayed")+
                (age?.let { " · $it s" } ?: "")
            restoredAt>=0 && now-restoredAt in 0..6000L -> AppLanguage.t("✓ رجعت بيانات المحرك","✓ Engine data restored")
            age!=null -> (if(age<=2) AppLanguage.t("الاتصال جيد","Link OK") else AppLanguage.t("تحديث بطيء","Slow updates"))+
                AppLanguage.t(" · عمر بيانات السرعة والدوران "," · Speed and RPM age ")+age+" s"
            else -> null
        }
    }
}
