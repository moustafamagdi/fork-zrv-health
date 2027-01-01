package com.obdreader.app.session

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obdreader.app.obd.FillUp
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.net.URL
import kotlin.concurrent.thread

/** Run only in disposable CI emulator with an actual loopback Worker fixture. */
@RunWith(AndroidJUnit4::class)
class FuelSyncLifecycleTest {
    private fun control(path:String):JSONObject =
        JSONObject(URL("http://127.0.0.1:18883/test/"+path).readText())
    @Test fun upgradeConsentRetryCorrectionsExpiryAndRevocation() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        check(android.os.Build.MODEL.contains("sdk",true))
        val p=AppPrefs.of(ctx)
        val route=AppPrefs.route(ctx)
        assertEquals("baseline-309",p.getString("fuel_upgrade_fixture",null))
        val original=ZrvStore.fillUps(p)
        assertEquals(2,original.size)
        assertEquals(21.1,original.last().litres,0.001)
        assertTrue(PersonalTrips.build(ctx))
        assertTrue(ArchiveSync.paired(ctx))
        assertTrue(ArchiveSync.gps(ctx))
        assertEquals("0".repeat(64),route.getString("archive302.key",null))
        assertFalse(ArchiveSync.fuelEnabled(ctx))
        assertFalse(ArchiveSync.drain(ctx))
        assertEquals(0,control("status").getInt("requests"))
        ArchiveSync.revoke(ctx)
        assertEquals(original,ZrvStore.fillUps(p))
        assertFalse(ArchiveSync.setFuelEnabled(ctx,true))
        assertTrue(ArchiveSync.configure(ctx,"a".repeat(24),false))
        assertFalse(ArchiveSync.drain(ctx))
        assertTrue(ArchiveSync.paired(ctx))
        assertFalse(ArchiveSync.fuelEnabled(ctx))
        assertEquals(0,control("status").getInt("requests"))
        assertTrue(ArchiveSync.setFuelEnabled(ctx,true))
        assertEquals(Triple(2,0,0),ArchiveSync.fuelCounts(ctx))
        control("drop")
        assertTrue(ArchiveSync.drain(ctx))
        assertEquals(2,ArchiveSync.fuelCounts(ctx).first)
        assertEquals(1,control("status").getInt("latest"))
        assertFalse(ArchiveSync.drain(ctx))
        assertEquals(Triple(0,2,0),ArchiveSync.fuelCounts(ctx))
        assertEquals(2,control("status").getInt("latest"))
        assertEquals(3,control("status").getInt("requests"))
        assertTrue(ZrvStore.correctLastFill(p,original.last(),21.2))
        assertEquals(Triple(1,1,0),ArchiveSync.fuelCounts(ctx))
        assertFalse(ArchiveSync.drain(ctx))
        assertEquals(3,control("status").getJSONArray("rows").length())
        assertEquals(2,control("status").getInt("latest"))
        assertTrue(ArchiveSync.setFuelEnabled(ctx,false))
        control("expire")
        assertEquals(0,control("status").getInt("latest"))
        assertTrue(ArchiveSync.setFuelEnabled(ctx,true))
        assertEquals(Triple(0,2,0),ArchiveSync.fuelCounts(ctx))
        assertFalse(ArchiveSync.drain(ctx))
        assertEquals(0,control("status").getInt("latest"))
        assertEquals(4,control("status").getInt("requests"))
        val added=FillUp(System.currentTimeMillis()-2000,19.7,42300.0,true,2.0,30.0)
        assertTrue(ZrvStore.addFillUp(p,added))
        assertEquals(Triple(1,2,0),ArchiveSync.fuelCounts(ctx))
        control("hold")
        val running=thread { ArchiveSync.drain(ctx) }
        val until=System.currentTimeMillis()+5000
        while(!control("status").getBoolean("inFlight") && System.currentTimeMillis()<until) Thread.sleep(50)
        assertTrue(control("status").getBoolean("inFlight"))
        assertTrue(ArchiveSync.setFuelEnabled(ctx,false))
        running.join(10000)
        assertFalse(running.isAlive)
        assertFalse(ArchiveSync.fuelEnabled(ctx))
        assertTrue(ArchiveSync.setFuelEnabled(ctx,true))
        assertEquals(Triple(1,2,0),ArchiveSync.fuelCounts(ctx))
        assertFalse(ArchiveSync.drain(ctx))
        assertEquals(Triple(0,3,0),ArchiveSync.fuelCounts(ctx))
        assertEquals(1,control("status").getInt("latest"))
        val now=ZrvStore.fillUps(p).last()
        assertTrue(ZrvStore.correctLastFill(p,now,19.8))
        assertFalse(ArchiveSync.drain(ctx))
        assertEquals(2,control("status").getJSONArray("rows").length())
        assertEquals(1,control("status").getInt("latest"))
        ArchiveSync.revoke(ctx)
        assertFalse(ArchiveSync.fuelEnabled(ctx))
        assertFalse(ArchiveSync.enabled(ctx))
        assertEquals(3,ZrvStore.fillUps(p).size)
        assertTrue(route.all.keys.none { it.startsWith("archive302.") })
    }
}
