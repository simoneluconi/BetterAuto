package com.simoneluconi.betterauto.car

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.edit
import com.simoneluconi.betterauto.EventLog
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Day or night for the Auto theme, when the car can't be taken at its word. Its "night" always is: no adapter makes
 * one up. Its "day" is believed only from a head unit that has said "night" at least once (remembered per head unit):
 * a Bytelink adapter says "day" all the time, even at 10 pm. Otherwise the sun decides, night from sunset to sunrise,
 * at the last place known (rounded to a tenth of a degree, ~10 km: the sun's times hardly change over that, and no
 * more is kept of where the car was); with no place ever known, the schedule's hours.
 */
object DayNight {
    /** Auto's answer. [minuteOfDay]: local time, for the schedule. Pure. */
    fun autoNight(
        carNight: Boolean?, carBelieved: Boolean, place: SunPlace?, nowMs: Long,
        minuteOfDay: Int, nightFrom: Int, nightUntil: Int,
    ): Boolean = when {
        carNight == true -> true
        carNight == false && carBelieved -> false
        place != null -> sunDown(place.latitude, place.longitude, nowMs)
        else -> inSchedule(minuteOfDay, nightFrom, nightUntil)
    }

    /** Night between [from] and [until] (minutes after midnight), across midnight when [from] comes later. */
    fun inSchedule(minuteOfDay: Int, from: Int, until: Int): Boolean =
        if (from <= until) minuteOfDay in from until until else minuteOfDay >= from || minuteOfDay < until

    /** The sun is below the horizon, as sunset and sunrise are reckoned (refraction and its disc: -0.833°). */
    fun sunDown(latitude: Double, longitude: Double, nowMs: Long): Boolean = sunAltitude(latitude, longitude, nowMs) < SUNSET_ALTITUDE

    /** The sun's altitude in degrees (the usual low-precision formulas, well within a minute of the real times). */
    fun sunAltitude(latitude: Double, longitude: Double, nowMs: Long): Double {
        val n = nowMs / 86_400_000.0 + 2440587.5 - 2451545.0
        val meanLongitude = norm(280.460 + 0.9856474 * n)
        val anomaly = rad(norm(357.528 + 0.9856003 * n))
        val ecliptic = rad(meanLongitude + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly))
        val obliquity = rad(23.439 - 0.0000004 * n)
        val rightAscension = atan2(cos(obliquity) * sin(ecliptic), cos(ecliptic))
        val declination = asin(sin(obliquity) * sin(ecliptic))
        val siderealDeg = norm(280.46061837 + 360.98564736629 * n)
        val hourAngle = rad(siderealDeg + longitude) - rightAscension
        val lat = rad(latitude)
        return deg(asin(sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(hourAngle)))
    }

    private fun norm(degrees: Double) = degrees - 360.0 * floor(degrees / 360.0)
    private fun rad(degrees: Double) = degrees * PI / 180.0
    private fun deg(radians: Double) = radians * 180.0 / PI

    private const val SUNSET_ALTITUDE = -0.833

    // --- What is remembered between sessions ---

    /** Whether [headUnit]'s "day" can be believed: it has said "night" before. */
    fun believed(context: Context, headUnit: String?): Boolean =
        headUnit != null && headUnit in prefs(context).getStringSet(KEY_BELIEVED, emptySet()).orEmpty()

    /** The car said "night": from now on its "day" is believed too. */
    fun carSaidNight(context: Context, headUnit: String?) {
        if (headUnit == null || believed(context, headUnit)) return
        val p = prefs(context)
        p.edit { putStringSet(KEY_BELIEVED, p.getStringSet(KEY_BELIEVED, emptySet()).orEmpty() + headUnit) }
        EventLog.log("Theme: this head unit says when it is night, its day is believed from now on")
    }

    /** A place seen (the car's GPS, the phone's): kept rounded, for the sun's times. */
    fun rememberPlace(context: Context, latitude: Double, longitude: Double) {
        val place = SunPlace.rounded(latitude, longitude)
        if (place == lastPlace) return
        lastPlace = place
        prefs(context).edit { putString(KEY_PLACE, "${place.latitude},${place.longitude}") }
    }

    /** The last place known: remembered, else the phone's own last fix (no new one is asked for). */
    fun place(context: Context): SunPlace? {
        lastPlace?.let { return it }
        prefs(context).getString(KEY_PLACE, null)?.split(',')?.mapNotNull { it.toDoubleOrNull() }
            ?.takeIf { it.size == 2 }?.let { (lat, lon) -> return SunPlace(lat, lon).also { lastPlace = it } }
        return phoneLastFix(context)?.also { rememberPlace(context, it.latitude, it.longitude) }
    }

    private fun phoneLastFix(context: Context): SunPlace? {
        val granted = listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
            .any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (!granted) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return runCatching {
            lm.allProviders.mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        }.getOrNull()?.let { SunPlace.rounded(it.latitude, it.longitude) }
    }

    @Volatile
    private var lastPlace: SunPlace? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("day_night", Context.MODE_PRIVATE)

    private const val KEY_BELIEVED = "believed_head_units"
    private const val KEY_PLACE = "place"
}

/** A place for the sun's times only. */
data class SunPlace(val latitude: Double, val longitude: Double) {
    companion object {
        fun rounded(latitude: Double, longitude: Double) =
            SunPlace((latitude * 10).roundToInt() / 10.0, (longitude * 10).roundToInt() / 10.0)
    }
}
