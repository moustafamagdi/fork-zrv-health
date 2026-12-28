package com.obdreader.app.session

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obdreader.app.obd.TripSummary
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class Sync301Test {
    @Test fun offlineConsentProjectionAndRevocation() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(android.os.Build.MODEL.contains("sdk",ignoreCase=true) && !ZrvTelemetry.hasGrant(ctx))
        val trip = TripSummary(1767254400000,1767255300000,25.0,893,900,7,null,null,null,
            emptyMap(),car="PRIVATE",fuelLitres=1.5)
        ZrvTelemetry.recordTrip(ctx,trip)
        assertEquals(0,ZrvTelemetry.pendingCount(ctx))
        assertTrue(ZrvTelemetry.setEnabled(ctx,true))
        try {
            ZrvTelemetry.recordTrip(ctx,trip)
            val file = File(ctx.noBackupFilesDir,"sharing").listFiles()!!.single()
            val grant = file.name.take(36)
            val obj = JSONObject(file.readText())
            val data = ZrvTelemetry.payload(obj,grant)
            assertEquals(1.5,data.getJSONObject("values").getDouble("fuel"),0.0)
            assertEquals(25.0,data.getJSONObject("values").getDouble("distance"),0.0)
            assertEquals(setOf("day","values","event"),data.keys().asSequence().toSet())
            assertFalse(data.toString().contains(grant))
            assertFalse(file.readText().contains("PRIVATE"))
            obj.getJSONObject("summary301").put("lat",1).put("raw","PRIVATE")
            assertFalse(ZrvTelemetry.payload(obj,grant).toString().contains("lat"))
            assertEquals(data.getString("event"),ZrvTelemetry.payload(obj,grant).getString("event"))
        } finally {
            assertTrue(ZrvTelemetry.setEnabled(ctx,false))
        }
        assertFalse(ZrvTelemetry.enabled(ctx))
        assertEquals(0,ZrvTelemetry.pendingCount(ctx))
    }
}
