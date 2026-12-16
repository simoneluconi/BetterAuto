package com.simoneluconi.betterauto.projection

import android.content.Context
import com.simoneluconi.betterauto.car.TouchArea
import com.simoneluconi.betterauto.car.TouchMap

/**
 * What the phone knows about each head unit's touches, by touch key (head unit, touchscreen and picture sizes): what
 * a calibration found, what the touches showed by themselves ([com.simoneluconi.betterauto.car.TouchSpace]), and the
 * calibrations the driver skipped (not asked again; "Calibrate touch" in the settings still does it).
 */
class TouchMemory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun calibrated(key: String): TouchMap? = TouchMap.decode(prefs.getString(MAP_PREFIX + key, null))

    fun calibrate(key: String, map: TouchMap) {
        prefs.edit().putString(MAP_PREFIX + key, map.encode()).putStringSet(SKIPPED, set(SKIPPED) - key).apply()
    }

    /** What the touches showed in an earlier session, one set of keys per area. */
    fun area(key: String): TouchArea = when (key) {
        in set(IN_FRAME) -> TouchArea.FRAME
        in set(IN_VISIBLE) -> TouchArea.VISIBLE
        else -> TouchArea.DECLARED
    }

    fun remember(key: String, area: TouchArea) {
        val set = when (area) {
            TouchArea.FRAME -> IN_FRAME
            TouchArea.VISIBLE -> IN_VISIBLE
            TouchArea.DECLARED -> return
        }
        prefs.edit().putStringSet(set, set(set) + key).apply()
    }

    fun skipped(key: String): Boolean = key in set(SKIPPED)

    fun skip(key: String) {
        prefs.edit().putStringSet(SKIPPED, set(SKIPPED) + key).apply()
    }

    /** Whether anything is known about this head unit's touches: then no calibration is offered. */
    fun knows(key: String): Boolean = calibrated(key) != null || area(key) != TouchArea.DECLARED || skipped(key)

    /** Everything, for every head unit: the next connection works it out again. */
    fun forget() {
        prefs.edit().clear().apply()
    }

    private fun set(name: String): Set<String> = prefs.getStringSet(name, emptySet())!!

    private companion object {
        const val PREFS = "touch"

        /** The head units whose touches came in the frame's space. */
        const val IN_FRAME = "in_frame"

        /** The head units whose touches came in the visible part's own pixels. */
        const val IN_VISIBLE = "in_visible"

        const val SKIPPED = "skipped"

        /** A calibrated head unit's map, one string per key. */
        const val MAP_PREFIX = "map:"
    }
}
