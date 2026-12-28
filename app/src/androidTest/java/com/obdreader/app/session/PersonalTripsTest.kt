package com.obdreader.app.session

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PersonalTripsTest {
    @Test fun ownerActivationRequiresCompletedPairingAndRespectsLaterOptOut() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        check(android.os.Build.MODEL.contains("sdk",ignoreCase=true))
        check(!ArchiveSync.enabled(ctx) && !ZrvTelemetry.hasGrant(ctx))
        val p=AppPrefs.route(ctx)
        check(!PersonalTrips.active(ctx))
        assertNull(PersonalTrips.parseInvitation(ByteArray(33)))
        assertNull(PersonalTrips.parseInvitation("invalid".toByteArray()))
        val code="ab".repeat(12)
        assertEquals(code, PersonalTrips.parseInvitation((code.uppercase()+"\r\n").toByteArray()))
        try {
            PersonalTrips.initialize(ctx)
            assertFalse(PersonalTrips.active(ctx))
            p.edit().putString("archive302.key","0".repeat(64)).putString("archive302.invite",code).commit()
            PersonalTrips.initialize(ctx)
            assertFalse(PersonalTrips.active(ctx))
            p.edit().remove("archive302.invite").commit()
            PersonalTrips.initialize(ctx)
            val personal=PersonalTrips.build(ctx)
            assertEquals(personal,PersonalTrips.active(ctx))
            assertEquals(personal,ZrvTelemetry.enabled(ctx))
            assertEquals(personal,ArchiveSync.gps(ctx))
            if(personal) {
                assertTrue(p.getBoolean(AppPrefs.AUTO_RECORD,false))
                assertTrue(p.getBoolean(AppPrefs.ROUTE_YES,false))
                ArchiveSync.configure(ctx,"",false)
                ZrvTelemetry.setEnabled(ctx,false)
                p.edit().putBoolean(AppPrefs.AUTO_RECORD,false).putBoolean(AppPrefs.ROUTE_YES,false).commit()
                PersonalTrips.initialize(ctx)
                assertFalse(ZrvTelemetry.enabled(ctx))
                assertFalse(ArchiveSync.gps(ctx))
                assertFalse(p.getBoolean(AppPrefs.AUTO_RECORD,true))
                assertFalse(p.getBoolean(AppPrefs.ROUTE_YES,true))
            }
        } finally {
            ArchiveSync.revoke(ctx)
            ZrvTelemetry.setEnabled(ctx,false)
            p.edit().remove("personal.trip.defaults.v1").remove(AppPrefs.AUTO_RECORD).remove(AppPrefs.ROUTE_YES).commit()
        }
    }
}
