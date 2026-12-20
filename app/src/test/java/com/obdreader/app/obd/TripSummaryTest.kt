package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import com.obdreader.app.session.AppLanguage
import org.junit.After
import org.junit.Before
import org.junit.Test

class TripSummaryTest {

    @Before fun english() { AppLanguage.setForTest("en") }
    @After fun arabicDefault() { AppLanguage.setForTest("ar") }
    private val trip = TripSummary(
        1000L, 2000L, 12.4, 1680, 1900, 220, 112.0, 46.5, 9.8,
        mapOf(DrivingScore.Style.EFFICIENCY to 72, DrivingScore.Style.EVERYDAY to 81, DrivingScore.Style.RACING to null),
    )

    @Test fun savesAndLoads() {
        assertEquals(trip, TripSummary.decode(trip.encode()))
    }

    @Test fun keepsItsCar() {
        val withCar = trip.copy(carId = "c1x2", car = "2018 Subaru Forester 2.5i; turbo=no")
        val back = TripSummary.decode(withCar.encode())!!
        assertEquals(withCar, back)
        assertEquals("c1x2", back.carId)
    }

    @Test fun olderDrivesHaveNoCar() {
        val back = TripSummary.decode(trip.encode())!!
        assertNull(back.car); assertNull(back.carId)
    }

    @Test fun oddCarValuesAreLeftOut() {
        val text = trip.encode() + ";carid=../x;car=%E0%A4"
        val back = TripSummary.decode(text)!!
        assertNull(back.carId)
        assertEquals("Mazda", TripSummary.decode(trip.encode() + ";car=%0AMazda%09")!!.car)
        assertEquals(80, TripSummary.cleanCar("x".repeat(200))!!.length)
        assertEquals("Mazda Tribute", TripSummary.cleanCar("\u202EMazda Tribute\u200B"))
    }

    @Test fun badTextLoadsAsNothing() {
        assertNull(TripSummary.decode("start=1;end=oops"))
        assertNull(TripSummary.decode(null))
    }

    @Test fun shortStopIsNotADrive() {
        assertTrue(trip.isDrive)
        assertFalse(trip.copy(distanceKm = 0.05, drivingSeconds = 10).isDrive)
    }

    @Test fun formats() {
        assertEquals("45 s", TripSummary.duration(45))
        assertEquals("28 min", TripSummary.duration(1680))
        assertEquals("1 h 12 min", TripSummary.duration(4320))
        assertEquals("12.4 km", TripSummary.distance(12.43))
        assertEquals("128 km", TripSummary.distance(128.2))
    }
}
