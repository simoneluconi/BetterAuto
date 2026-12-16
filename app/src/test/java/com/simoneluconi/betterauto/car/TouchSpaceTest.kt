package com.simoneluconi.betterauto.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchSpaceTest {
    private val frame720 = Viewport.full(1280, 720)

    /** 1920x1080 with 360 px of margins, as the OpenAuto box and the Desktop Head Unit's marginheight ask. */
    private val margins1080 = Viewport.centered(1920, 1080, 1920, 720)

    private fun TouchSpace.touch(x: Int, y: Int) = observe(intArrayOf(x), intArrayOf(y))

    @Test
    fun touchesInsideTheDeclaredScreenKeepItsSpace() {
        val space = TouchSpace(1024, 600, frame720)
        assertFalse(space.touch(71, 51))
        assertFalse(space.touch(1024, 600))
        assertEquals(TouchArea.DECLARED, space.area)
    }

    @Test
    fun aTouchBeyondTheDeclaredScreenSwitchesToTheFrameForGood() {
        // The Bytelink: 1024x600 declared, the settings button at the bottom of the bar touched at y 668
        val space = TouchSpace(1024, 600, frame720)
        assertTrue(space.touch(71, 668))
        assertEquals(TouchArea.FRAME, space.area)
        assertFalse(space.touch(71, 51))
        assertEquals(TouchArea.FRAME, space.area)
    }

    @Test
    fun aRememberedHeadUnitStartsWhereItWas() {
        assertEquals(TouchArea.FRAME, TouchSpace(1024, 600, frame720, TouchArea.FRAME).area)
        assertEquals(TouchArea.VISIBLE, TouchSpace(1920, 1080, margins1080, TouchArea.VISIBLE).area)
    }

    @Test
    fun aTouchOutsideTheFrameTooIsNotEvidence() {
        val space = TouchSpace(1024, 600, frame720)
        assertFalse(space.touch(2000, 900))
        assertEquals(TouchArea.DECLARED, space.area)
    }

    @Test
    fun aTouchscreenAsLargeAsTheFrameNeverSwitchesWithoutMargins() {
        val space = TouchSpace(1280, 720, frame720)
        assertFalse(space.touch(1300, 700))
        assertFalse(space.touch(10, 10))
        assertEquals(TouchArea.DECLARED, space.area)
    }

    @Test
    fun aTouchscreenAsLargeAsTheVisiblePartIsKeptWhateverComes() {
        // The Desktop Head Unit: 1920x720 declared, a click in the bottom margin comes at y 820, in the top one at -80
        val space = TouchSpace(1920, 720, margins1080)
        assertFalse(space.touch(960, 820))
        assertFalse(space.touch(100, -80))
        assertEquals(TouchArea.DECLARED, space.area)
        // Not even what an older version remembered from such a click
        assertEquals(TouchArea.DECLARED, TouchSpace(1920, 720, margins1080, TouchArea.FRAME).area)
    }

    @Test
    fun aTouchInTheFramesHiddenMarginMeansTheVisiblePartsPixels() {
        // The OpenAuto box: 1920x1080 declared, touches in the 1920x720 it shows. The middle proves nothing,
        // the home button at the top of the bar (y 58) can't be in the frame, whose first 180 rows are never shown
        val space = TouchSpace(1920, 1080, margins1080)
        assertFalse(space.touch(990, 669))
        assertEquals(TouchArea.DECLARED, space.area)
        assertTrue(space.touch(1830, 58))
        assertEquals(TouchArea.VISIBLE, space.area)
    }

    @Test
    fun aTouchBeyondTheVisiblePartIsNoEvidenceOfIt() {
        // Low in the frame, beyond the 720 rows of the visible part: the frame after all, nothing learnt
        val space = TouchSpace(1920, 1080, margins1080)
        assertFalse(space.touch(990, 860))
        assertEquals(TouchArea.DECLARED, space.area)
    }
}
