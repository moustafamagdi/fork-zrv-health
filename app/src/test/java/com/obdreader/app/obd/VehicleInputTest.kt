package com.obdreader.app.obd

import org.junit.Assert.*
import org.junit.Test

class VehicleInputTest {
    @Test fun bothLanguages() {
        for (s in listOf("١٢٫٥", "۱۲.۵", "12,5", " 12.5 ")) assertEquals(12.5, VehicleInput.parse(s))
    }
    @Test fun rejectGroupingAndNonFinite() {
        for (s in listOf("", "1,500", "2٬500", "2,2.2", "1e9", "NaN", "Infinity", "-1", "1 000"))
            assertNull(s, VehicleInput.parse(s))
    }
    @Test fun reviewOutliers() {
        assertTrue(VehicleInput.needsReview(57.1, null, null))
        assertTrue(VehicleInput.needsReview(null, 800.0, 810.0))
        assertFalse(VehicleInput.needsReview(57.0, 810.0, 810.0))
    }
}
