package com.simoneluconi.betterauto.map.nav

import com.simoneluconi.betterauto.map.MapFix
import com.simoneluconi.betterauto.settings.RoutePreferences
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The server answered that there is no such route (a 4xx): asking again the same won't help. */
internal class RouteRefused(message: String) : IOException(message)

/** Asks the routing server ([RouteServer]) for a route and hands back its answer as text ([NavRoute] reads it). */
internal object RouteRequester {
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    /** The answer's text for a route from [from] through [places]; [RouteRefused] when the server says there is none. */
    suspend fun request(
        server: String?, from: MapFix, places: List<Destination>, language: String, preferences: RoutePreferences, alternates: Int,
    ): String {
        val start = JSONObject().put("lat", from.latitude).put("lon", from.longitude)
        // Leave the way the car points, not behind it
        from.bearing?.let { start.put("heading", it.toInt()).put("heading_tolerance", 45) }
        val locations = JSONArray().put(start)
        // Every stop a "break": a leg of its own, with an arrival
        places.forEach { locations.put(JSONObject().put("lat", it.latitude).put("lon", it.longitude).put("type", "break")) }
        val body = JSONObject()
            .put("locations", locations)
            .put("costing", "auto")
            .put("directions_options", JSONObject().put("language", language).put("units", "kilometers"))
            // Which lanes to take before a maneuver, where the map data says
            .put("turn_lanes", true)
        RouteServer.costingOptions(preferences)?.let { body.put("costing_options", JSONObject().put("auto", it)) }
        // Other ways only from one place to another: Valhalla has none through stops
        if (alternates > 0 && places.size == 1) body.put("alternates", alternates)
        val text = body.toString()
        val request = Request.Builder().url(RouteServer.routeUrl(server))
            .header("User-Agent", "BetterAuto (https://github.com/simoneluconi/BetterAuto)")
            .post(text.toRequestBody("application/json".toMediaType()))
            .build()
        return client.newCall(request).await()
    }

    /** The answer's text; the request is dropped as soon as nobody waits for it (the trip changed meanwhile). */
    private suspend fun Call.await(): String = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                val text = runCatching {
                    response.use { r ->
                        val body = r.body?.string().orEmpty()
                        when {
                            r.isSuccessful -> body
                            // Too many requests is the server's state, not the route's
                            r.code in 400..499 && r.code != 429 -> throw RouteRefused("HTTP ${r.code}")
                            else -> throw IOException("HTTP ${r.code}")
                        }
                    }
                }
                text.fold({ continuation.resume(it) }, { continuation.resumeWithException(it) })
            }
        })
    }
}
