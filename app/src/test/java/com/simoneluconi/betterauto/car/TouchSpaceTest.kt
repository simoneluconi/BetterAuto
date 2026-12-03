package com.simoneluconi.betterauto.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchSpaceTest {
    private fun touch(space: TouchSpace, x: Int, y: Int) = space.size(intArrayOf(x), intArrayOf(y), 1280, 720)

    @Test
    fun touchesInsideTheDeclaredScreenKeepItsSpace() {
        val space = TouchSpace(1024, 600)
        assertEquals(1024 to 600, touch(space, 71, 51))
        assertEquals(1024 to 600, touch(space, 1024, 600))
        assertFalse(space.inFrame)
    }

    @Test
    fun aTouchBeyondTheDeclaredScreenSwitchesToTheFrameForGood() {
        // The Bytelink: 1024x600 declared, the settings button at the bottom of the bar touched at y 668
        val space = TouchSpace(1024, 600)
        assertEquals(1280 to 720, touch(space, 71, 668))
        assertTrue(space.inFrame)
        assertEquals(1280 to 720, touch(space, 71, 51))
    }

    @Test
    fun aRememberedHeadUnitStartsInTheFrame() {
        // Last session showed it: the first touch, in the middle, is not scaled
        val space = TouchSpace(1024, 600, inFrame = true)
        assertEquals(1280 to 720, touch(space, 640, 360))
    }

    @Test
    fun aTouchOutsideTheFrameTooIsNotEvidence() {
        val space = TouchSpace(1024, 600)
        assertEquals(1024 to 600, touch(space, 2000, 900))
        assertFalse(space.inFrame)
    }

    @Test
    fun aTouchscreenAsLargeAsTheFrameNeverSwitches() {
        val space = TouchSpace(1280, 720)
        assertEquals(1280 to 720, touch(space, 1300, 700))
        assertFalse(space.inFrame)
    }
}
