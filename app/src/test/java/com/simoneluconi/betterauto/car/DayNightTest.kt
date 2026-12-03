package com.simoneluconi.betterauto.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class DayNightTest {
    private fun at(utc: String) = Instant.parse(utc).toEpochMilli()

    // Rome: on 3 December the sun sets about 15:39 UTC and rises about 06:20 UTC; on 21 June it sets about 18:49 UTC
    private val lat = 41.9
    private val lon = 12.5

    @Test
    fun winterSunsetAndSunrise() {
        assertFalse(DayNight.sunDown(lat, lon, at("2026-12-03T15:25:00Z")))
        assertTrue(DayNight.sunDown(lat, lon, at("2026-12-03T15:55:00Z")))
        assertTrue(DayNight.sunDown(lat, lon, at("2026-12-04T06:05:00Z")))
        assertFalse(DayNight.sunDown(lat, lon, at("2026-12-04T06:35:00Z")))
    }

    @Test
    fun summerSunset() {
        assertFalse(DayNight.sunDown(lat, lon, at("2026-06-21T18:35:00Z")))
        assertTrue(DayNight.sunDown(lat, lon, at("2026-06-21T19:05:00Z")))
    }

    @Test
    fun noonIsHigh() {
        val altitude = DayNight.sunAltitude(lat, lon, at("2026-06-21T11:10:00Z"))
        // 90 - 41.9 + 23.4
        assertEquals(71.5, altitude, 1.0)
    }

    @Test
    fun scheduleAcrossMidnight() {
        assertTrue(DayNight.inSchedule(23 * 60, 20 * 60, 7 * 60))
        assertTrue(DayNight.inSchedule(3 * 60, 20 * 60, 7 * 60))
        assertFalse(DayNight.inSchedule(7 * 60, 20 * 60, 7 * 60))
        assertFalse(DayNight.inSchedule(12 * 60, 20 * 60, 7 * 60))
    }

    @Test
    fun carNightAlwaysBelieved() {
        assertTrue(DayNight.autoNight(true, carBelieved = false, place = null, nowMs = at("2026-12-03T10:00:00Z"), minuteOfDay = 660, nightFrom = 1200, nightUntil = 420))
    }

    @Test
    fun carDayOnlyFromABelievedCar() {
        val night = at("2026-12-03T21:00:00Z")
        val rome = SunPlace(lat, lon)
        // A Bytelink: "day" at 10 pm, never said "night" -> the sun
        assertTrue(DayNight.autoNight(false, carBelieved = false, place = rome, nowMs = night, minuteOfDay = 1320, nightFrom = 1200, nightUntil = 420))
        // A car that said "night" before: its "day" (a lit garage, its sensor) stands
        assertFalse(DayNight.autoNight(false, carBelieved = true, place = rome, nowMs = night, minuteOfDay = 1320, nightFrom = 1200, nightUntil = 420))
    }

    @Test
    fun noPlaceFallsBackToTheSchedule() {
        assertTrue(DayNight.autoNight(null, carBelieved = false, place = null, nowMs = 0, minuteOfDay = 21 * 60, nightFrom = 20 * 60, nightUntil = 7 * 60))
        assertFalse(DayNight.autoNight(null, carBelieved = false, place = null, nowMs = 0, minuteOfDay = 9 * 60, nightFrom = 20 * 60, nightUntil = 7 * 60))
    }

    @Test
    fun placeRoundedToATenth() {
        assertEquals(SunPlace(43.3, 11.3), SunPlace.rounded(43.31234, 11.27))
    }
}
