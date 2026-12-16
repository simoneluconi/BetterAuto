package com.simoneluconi.betterauto.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchCalibrationTest {
    /** The OpenAuto box of issue #4: 1920x1080 asked, 360 px of margins, 1920x720 shown. */
    private val box = Viewport.centered(1920, 1080, 1920, 720)

    /** A Bytelink dongle: a 1280x720 picture shown whole, a 1024x600 touchscreen declared. */
    private val bytelink = Viewport.full(1280, 720)

    private fun near(expected: Pair<Float, Float>, actual: Pair<Float, Float>) {
        assertEquals(expected.first, actual.first, 1f)
        assertEquals(expected.second, actual.second, 1f)
    }

    @Test
    fun onlyCarsThatLeaveADoubtAreAsked() {
        // Google's way: a touchscreen as large as the part shown (the Desktop Head Unit with margins)
        assertFalse(TouchCalibration.needed(1920, 720, box))
        assertFalse(TouchCalibration.needed(1280, 720, bytelink))
        assertFalse(TouchCalibration.needed(0, 0, box))
        assertTrue(TouchCalibration.needed(1920, 1080, box))
        assertTrue(TouchCalibration.needed(1024, 600, bytelink))
    }

    @Test
    fun targetsLieInsideTheVisiblePart() {
        val targets = TouchCalibration.targets(box)
        near(384f to 360f, targets[0])
        near(1536f to 720f, targets[1])
    }

    @Test
    fun boxSendingVisiblePixelsIsFound() {
        val targets = TouchCalibration.targets(box)
        // The finger a little off each target, in the 1920x720 the box shows
        val raw = listOf(targets[0].first + 12 to targets[0].second - 180 - 9, targets[1].first - 15 to targets[1].second - 180 + 11)
        val result = TouchCalibration.solve(targets, raw, 1920, 1080, box)
        assertNotNull(result)
        assertEquals(TouchArea.VISIBLE, result!!.area)
        // A known way is exact: the targets themselves land where they are
        near(targets[0], result.map.toFrame(targets[0].first, targets[0].second - 180))
    }

    @Test
    fun boxSendingFramePixelsKeepsTheDeclared() {
        val targets = TouchCalibration.targets(box)
        val result = TouchCalibration.solve(targets, targets, 1920, 1080, box)
        assertEquals(TouchArea.DECLARED, result!!.area)
    }

    @Test
    fun bytelinkSendingFramePixelsIsFound() {
        val targets = TouchCalibration.targets(bytelink)
        assertEquals(TouchArea.FRAME, TouchCalibration.solve(targets, targets, 1024, 600, bytelink)!!.area)
    }

    @Test
    fun bytelinkSendingItsOwnPixelsKeepsTheDeclared() {
        val targets = TouchCalibration.targets(bytelink)
        val raw = targets.map { it.first * 1024 / 1280 to it.second * 600 / 720 }
        assertEquals(TouchArea.DECLARED, TouchCalibration.solve(targets, raw, 1024, 600, bytelink)!!.area)
    }

    @Test
    fun anUnknownWayIsMeasured() {
        // A digitizer reporting 0..4095 on each axis, its origin 100 units in
        val targets = TouchCalibration.targets(box)
        fun raw(p: Pair<Float, Float>) = 100 + p.first * 4000 / 1920 to 100 + (p.second - 180) * 4000 / 720
        val result = TouchCalibration.solve(targets, targets.map(::raw), 4096, 4096, box)
        assertNotNull(result)
        assertNull(result!!.area)
        val middle = 960f to 540f
        near(middle, result.map.toFrame(raw(middle).first, raw(middle).second))
    }

    @Test
    fun tapsThatMakeNoSenseAreAskedAgain() {
        val targets = TouchCalibration.targets(box)
        // Twice the same place (the second circle missed)
        assertNull(TouchCalibration.solve(targets, listOf(400f to 200f, 405f to 198f), 1920, 1080, box))
        // The second tap up and left of the first: no touchscreen runs backwards
        assertNull(TouchCalibration.solve(targets, listOf(1500f to 600f, 300f to 100f), 1920, 1080, box))
    }

    @Test
    fun mapsSurviveTheMemory() {
        val map = TouchMap(0.48f, 12.5f, 1.25f, -180f)
        assertEquals(map, TouchMap.decode(map.encode()))
        assertNull(TouchMap.decode("1,2,3"))
        assertNull(TouchMap.decode(null))
    }
}
