package com.obdreader.app.session

import android.content.Context
import com.obdreader.app.R

/** Private build only. The archive must already have a completed owner-issued pairing.
 * Keep the marker outside archive302.* so revocation never resets a previous choice. */
internal object PersonalTrips {
    private const val APPLIED="personal.trip.defaults.v1"
    private const val LOCATION="personal.trip.location.asked"
    fun build(ctx:Context)=ctx.resources.getBoolean(R.bool.personal_trip_defaults) && !Updater.isPrivateBeta(ctx)
    fun active(ctx:Context)=build(ctx) && AppPrefs.route(ctx).getBoolean(APPLIED,false)

    @Synchronized fun initialize(ctx:Context) {
        if(!build(ctx)||active(ctx)||!ArchiveSync.paired(ctx)) return
        // Write the marker first so a later restart cannot undo a manual opt-out.
        val p=AppPrefs.route(ctx)
        if(!p.edit().putBoolean(APPLIED,true).putBoolean(AppPrefs.AUTO_RECORD,true)
                .putBoolean(AppPrefs.ROUTE_YES,true).commit()) return
        ArchiveSync.enablePairedLocation(ctx)
        ZrvTelemetry.setEnabled(ctx,true)
    }

    @Synchronized fun needsLocation(ctx:Context):Boolean {
        if(!active(ctx)) return false
        val p=AppPrefs.route(ctx)
        if(p.getBoolean(LOCATION,false) || !p.getBoolean(AppPrefs.ROUTE_YES,false)) return false
        p.edit().putBoolean(LOCATION,true).apply()
        return !LocationFeed.permitted(ctx)
    }

    fun parseInvitation(bytes:ByteArray):String? {
        if(bytes.size !in 24..32) return null
        return String(bytes,Charsets.UTF_8).trim().lowercase().takeIf { it.matches(Regex("[0-9a-f]{24}")) }
    }
}
