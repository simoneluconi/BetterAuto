package com.simoneluconi.betterauto.map.nav

import org.junit.Assert.assertEquals
import org.junit.Test

class PaceHistoryTest {
    private fun record(ratio: Double, arrived: Boolean = true, km: Double = 20.0, carGps: Double = 1.0) =
        PaceRecord("2026-12-16", km, 30 * ratio, 30.0, arrived, carGps)

    @Test
    fun theUsualPaceIsTheMiddleOneOfTheTripsThatCount() {
        val records = listOf(record(0.6), record(0.8), record(0.7))
        assertEquals(0.7, PaceHistory.usualRatio(records)!!, 1e-9)
        // An even number: the two in the middle
        assertEquals(0.75, PaceHistory.usualRatio(records + record(0.9))!!, 1e-9)
    }

    @Test
    fun tripsThatSayNothingAreLeftOut() {
        val records = listOf(
            record(0.6), record(0.7), record(0.65),
            record(0.2, arrived = false), record(1.4, km = 2.0), record(1.4, carGps = 0.0),
        )
        assertEquals(0.65, PaceHistory.usualRatio(records)!!, 1e-9)
    }

    @Test
    fun tooFewTripsGiveNothing() {
        assertEquals(null, PaceHistory.usualRatio(emptyList()))
        assertEquals(null, PaceHistory.usualRatio(listOf(record(0.6))))
        assertEquals(null, PaceHistory.usualRatio(listOf(record(0.6), record(0.7))))
        // Two that count among others that don't are still two
        assertEquals(null, PaceHistory.usualRatio(listOf(record(0.6), record(0.7), record(0.2, arrived = false))))
    }

    @Test
    fun onlyTheLastTenAreLooked() {
        val records = List(10) { record(0.9) } + List(10) { record(0.6) }
        assertEquals(0.6, PaceHistory.usualRatio(records)!!, 1e-9)
    }
}
