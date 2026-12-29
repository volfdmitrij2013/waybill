package ru.waybill

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class Geo(private val city: String) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** Геокодер: Nominatim, при неудаче — Photon. Возвращает (широта, долгота). */
    suspend fun geocode(addressRaw: String): Pair<Double, Double>? = withContext(Dispatchers.IO) {
        val a = addressRaw.trim()
        if (a.isEmpty()) return@withContext null
        val variants = listOf(
            if (city.isBlank()) a else "$city, $a",
            a
        ).distinct()
        for (v in variants) {
            nominatim(v)?.let { return@withContext it }
            delay(1100)
        }
        for (v in variants) {
            photon(v)?.let { return@withContext it }
        }
        null
    }

    private fun nominatim(q: String): Pair<Double, Double>? {
        val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=1&countrycodes=ru&accept-language=ru&q=" +
            URLEncoder.encode(q, "UTF-8")
        val body = get(url) ?: return null
        return try {
            val arr = JSONArray(body)
            if (arr.length() == 0) null else {
                val o = arr.getJSONObject(0)
                o.getDouble("lat") to o.getDouble("lon")
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun photon(q: String): Pair<Double, Double>? {
        val url = "https://photon.komoot.io/api/?limit=1&q=" + URLEncoder.encode(q, "UTF-8")
        val body = get(url) ?: return null
        return try {
            val feats = JSONObject(body).optJSONArray("features") ?: return null
            if (feats.length() == 0) null else {
                val c = feats.getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates")
                c.getDouble(1) to c.getDouble(0)
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Длина маршрута по дорогам, км. Основной сервер OSRM, запасной — FOSSGIS. */
    suspend fun routeKm(a: Pair<Double, Double>, b: Pair<Double, Double>): Double? =
        withContext(Dispatchers.IO) {
            val path = "${a.second},${a.first};${b.second},${b.first}"
            val hosts = listOf(
                "https://router.project-osrm.org/route/v1/driving/",
                "https://routing.openstreetmap.de/routed-car/route/v1/driving/"
            )
            for (h in hosts) {
                val body = get(h + path + "?overview=false") ?: continue
                try {
                    val routes = JSONObject(body).optJSONArray("routes")
                    if (routes != null && routes.length() > 0) {
                        val d = routes.getJSONObject(0).optDouble("distance", 0.0)
                        if (d > 0.0) return@withContext d / 1000.0
                    }
                } catch (e: Exception) {
                }
            }
            null
        }

    private fun get(url: String): String? = try {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "WaybillApp/2.0 (personal use)")
            .build()
        client.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
    } catch (e: Exception) {
        null
    }
}
