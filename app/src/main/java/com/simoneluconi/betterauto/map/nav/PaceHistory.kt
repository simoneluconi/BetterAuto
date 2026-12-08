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
 * The paces of the last [MAX_RECORDS] guided trips, kept on the phone. For now only gathered (and logged): once
 * enough real trips show the driver's pace is steady, a new trip's first arrival time can start from it instead of
 * Valhalla's own (slow for this driver: x0.59 to x0.70 on the road so far).
 */
object PaceHistory {
    fun add(context: Context, record: PaceRecord) {
        val prefs = prefs(context)
        val list = (runCatching { decode(prefs.getString(KEY, null)) }.getOrDefault(emptyList()) + record).takeLast(MAX_RECORDS)
        prefs.edit().putString(KEY, encode(list)).apply()
    }

    fun all(context: Context): List<PaceRecord> = runCatching { decode(prefs(context).getString(KEY, null)) }.getOrDefault(emptyList())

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
}
