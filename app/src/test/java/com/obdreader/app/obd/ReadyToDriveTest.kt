package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadyToDriveTest {
    @Test fun engineOff() =
        assertEquals(ReadyToDrive.State.ENGINE_OFF, ReadyToDrive.evaluate(0.0, 16.0, 15.0, 12.1).state)

    @Test fun coldFastIdleWaitsBriefly() =
        assertEquals(ReadyToDrive.State.WAIT, ReadyToDrive.evaluate(1400.0, 16.0, 15.0, 14.4).state)

    @Test fun coldSettledIdleMovesGently() =
        assertEquals(ReadyToDrive.State.READY_GENTLE, ReadyToDrive.evaluate(1000.0, 25.0, 18.0, 14.4, rpmStable = true).state)

    @Test fun warmCoolantColdCvtStillGentle() =
        assertEquals(ReadyToDrive.State.READY_GENTLE, ReadyToDrive.evaluate(750.0, 72.0, 30.0, 14.5).state)

    @Test fun fullyWarm() =
        assertEquals(ReadyToDrive.State.FULLY_WARM, ReadyToDrive.evaluate(740.0, 88.0, 65.0, 14.6).state)

    @Test fun lowVoltageCaution() =
        assertEquals(ReadyToDrive.State.CAUTION, ReadyToDrive.evaluate(750.0, 88.0, 65.0, 12.2).state)

    @Test fun extremeTrimCaution() =
        assertEquals(ReadyToDrive.State.CAUTION, ReadyToDrive.evaluate(750.0, 88.0, 65.0, 14.5, longTrimPct = 24.0).state)
}
