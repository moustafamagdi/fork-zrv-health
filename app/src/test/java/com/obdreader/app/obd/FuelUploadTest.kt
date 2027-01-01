package com.obdreader.app.obd

import org.junit.Assert.*
import org.junit.Test

class FuelUploadTest {
    private val now=1798800000000L
    private val fill=FillUp(now-1000,25.1,42000.0,true,null,12.0,
        pairedKm=300.0,coverageEpoch="12345678-abcd-abcd-abcd-123456789abc",
        litresSource="pump")
    @Test fun stableIdentityAndContentReceipt() {
        val initial=FuelUpload.record(fill,0,now)!!
        assertEquals(initial,FuelUpload.record(fill,0,now))
        val changed=FuelUpload.record(fill.copy(litres=25.2,paidSar=58.71),1,now)!!
        assertEquals(initial.id,changed.id)
        assertNotEquals(initial.digest,changed.digest)
        assertTrue(initial.body.contains("\"litres\":25.1"))
        assertTrue(initial.body.contains("\"odometer_km\":42000.0"))
        assertFalse(initial.body.contains("paid_sar"))
        assertFalse(initial.body.contains("12345678-abcd"))
        assertTrue(changed.body.contains("\"paid_sar\":58.71"))
        assertFalse(initial.body.contains("NaN"))
    }
    @Test fun backfillIncludesBothAndCorrectionRetainsOneLogicalId() {
        val earlier=fill.copy(atMs=now-1000000,litres=26.4,odometerKm=41700.0)
        val records=FuelUpload.records(listOf(earlier,fill.copy(litres=25.2)),listOf(fill),now)
        assertEquals(2,records.size)
        assertEquals(0,records.first().revision)
        assertEquals(1,records.last().revision)
        assertNotEquals(records.first().id,records.last().id)
        assertTrue(FuelUpload.records(listOf(fill,fill),emptyList(),now).isEmpty())
    }
    @Test fun samePairingPauseKeepsExactAckAfterCloudRetentionExpires() {
        val initial=FuelUpload.record(fill,0,now)!!
        val savedMarker="sent|${initial.digest}"
        val afterRetention=now+181L*86400000L
        val unchanged=FuelUpload.record(fill,0,afterRetention)!!
        assertEquals("sent",FuelUpload.status(unchanged,savedMarker))
        val correction=FuelUpload.record(fill.copy(litres=25.2),1,afterRetention)!!
        assertNull(FuelUpload.status(correction,savedMarker))
        val newer=FuelUpload.record(fill.copy(atMs=afterRetention-1000),0,afterRetention)!!
        assertNotEquals(initial.id,newer.id)
        assertNull(FuelUpload.status(newer,null))
        assertEquals("held",FuelUpload.status(initial,"held|${initial.digest}"))
        assertNull(FuelUpload.status(initial,"unknown|${initial.digest}"))
    }
    @Test fun invalidOptionalValuesExcludedAndInvalidRequiredValuesRejected() {
        assertNull(FuelUpload.record(fill.copy(litres=Double.NaN),0,now))
        assertNull(FuelUpload.record(fill.copy(atMs=0),0,now))
        assertNull(FuelUpload.record(fill,-1,now))
        val record=FuelUpload.record(fill.copy(odometerKm=Double.POSITIVE_INFINITY,
            paidSar=0.0,coverageEpoch="not-a-uuid",litresSource="private"),0,now)!!
        assertFalse(record.body.contains("odometer_km"))
        assertFalse(record.body.contains("paid_sar"))
        assertFalse(record.body.contains("coverage"))
        assertFalse(record.body.contains("private"))
    }
}
