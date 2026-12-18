package com.simoneluconi.betterauto.map.nav

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * One guided trip's pace: how long the driver took ([realMin]) for what Valhalla said ([valhallaMin]) over [km] on the
 * route. [arrived]: it ended at the destination (not cut short, the car not left). [carGpsShare]: how much of it the
 * car's own GPS saw (0 for a bench drive). No places: only how the driver keeps to the times.
 */
data class PaceRecord(
    val date: String,
    val km: Double,
    val realMin: Double,
    val valhallaMin: Double,
    val arrived: Boolean,
    val carGpsShare: Double,
) {
    val ratio: Double get() = if (valhallaMin > 0) realMin / valhallaMin else 1.0
}

/**
 * The paces of the last [MAX_RECORDS] guided trips, kept on the phone. A new trip's arrival time starts from the
 * driver's usual pace ([usualRatio]) instead of Valhalla's own (slow for this driver: x0.59 to x0.70 on the road so
 * far, and no free routing source has the traffic Google Maps counts), and goes over to the trip's own as it is driven.
 */
object PaceHistory {
    fun add(context: Context, record: PaceRecord) {
        val prefs = prefs(context)
        val list = (runCatching { decode(prefs.getString(KEY, null)) }.getOrDefault(emptyList()) + record).takeLast(MAX_RECORDS)
        prefs.edit().putString(KEY, encode(list)).apply()
    }

    fun all(context: Context): List<PaceRecord> = runCatching { decode(prefs(context).getString(KEY, null)) }.getOrDefault(emptyList())

    /**
     * The pace this driver usually keeps, as real time over Valhalla's: the middle one of the last [USUAL_TRIPS] trips
     * that reached their destination, were long enough to tell and were mostly seen by the car's own GPS (a bench drive
     * or an estimate says nothing); null with fewer than [USUAL_MIN_TRIPS] of them.
     */
    internal fun usualRatio(records: List<PaceRecord>): Double? {
        val ratios = records.filter { it.arrived && it.km >= USUAL_MIN_KM && it.carGpsShare >= USUAL_MIN_CAR_GPS }
            .takeLast(USUAL_TRIPS).map { it.ratio }.sorted()
        if (ratios.size < USUAL_MIN_TRIPS) return null
        val mid = ratios.size / 2
        return if (ratios.size % 2 == 1) ratios[mid] else (ratios[mid - 1] + ratios[mid]) / 2
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("trip_pace", Context.MODE_PRIVATE)

    internal fun encode(list: List<PaceRecord>): String = JSONArray().apply {
        list.forEach { r ->
            put(
                JSONObject().put("date", r.date).put("km", r.km).put("real", r.realMin).put("valhalla", r.valhallaMin)
                    .put("arrived", r.arrived).put("carGps", r.carGpsShare),
            )
        }
    }.toString()

    internal fun decode(json: String?): List<PaceRecord> {
        if (json.isNullOrBlank()) return emptyList()
        val array = JSONArray(json)
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            PaceRecord(o.getString("date"), o.getDouble("km"), o.getDouble("real"), o.getDouble("valhalla"), o.getBoolean("arrived"), o.getDouble("carGps"))
        }
    }

    private const val KEY = "history"
    private const val MAX_RECORDS = 40
    private const val USUAL_TRIPS = 10
    // Three: with two, one odd trip (a jam, a detour) would set the pace by itself
    private const val USUAL_MIN_TRIPS = 3
    private const val USUAL_MIN_KM = 5.0
    private const val USUAL_MIN_CAR_GPS = 0.5
}
