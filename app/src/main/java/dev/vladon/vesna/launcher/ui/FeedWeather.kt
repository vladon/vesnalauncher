package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import java.util.Locale

internal data class FeedWeatherCity(
    val name: String,
    val country: String,
    val latitude: Double,
    val longitude: Double,
) {
    val displayName: String get() = listOf(name, country).filter(String::isNotBlank).joinToString(", ")
}

internal data class FeedWeatherSnapshot(
    val city: FeedWeatherCity,
    val temperatureC: Double,
    val weatherCode: Int,
    val observedAt: Instant,
    val fetchedAt: Instant,
)

private fun JSONObject.toCity(): FeedWeatherCity? {
    val city = FeedWeatherCity(
        name = optString("name").trim(),
        country = optString("country").trim(),
        latitude = optDouble("latitude", Double.NaN),
        longitude = optDouble("longitude", Double.NaN),
    )
    return city.takeIf { it.isValid() }
}

private fun FeedWeatherCity.isValid() =
    name.isNotBlank() && latitude.isFinite() && longitude.isFinite() &&
        latitude in -90.0..90.0 && longitude in -180.0..180.0

/** Open-Meteo's public geocoding and current-weather endpoints; no account or device location. */
internal class OpenMeteoWeatherSource(
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val now: () -> Instant = Instant::now,
) {
    fun searchCities(query: String, language: String): List<FeedWeatherCity> {
        val name = query.trim()
        require(name.length >= 2)
        val locale = language.lowercase(Locale.ROOT).takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "en"
        val url = URL(
            "https://geocoding-api.open-meteo.com/v1/search?name=${encode(name)}&count=5&language=${encode(locale)}&format=json",
        )
        val results = request(url).optJSONArray("results") ?: return emptyList()
        return buildList {
            for (index in 0 until results.length()) {
                val candidate = results.optJSONObject(index)?.toCity() ?: continue
                add(candidate)
            }
        }.distinctBy { it.name to it.latitude to it.longitude }
    }

    fun currentWeather(city: FeedWeatherCity): FeedWeatherSnapshot {
        require(city.isValid())
        val latitude = String.format(Locale.ROOT, "%.5f", city.latitude)
        val longitude = String.format(Locale.ROOT, "%.5f", city.longitude)
        val url = URL(
            "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude&current=temperature_2m,weather_code&timezone=auto",
        )
        val response = request(url)
        val current = response.optJSONObject("current") ?: throw IOException("Missing current weather")
        val temperature = current.optDouble("temperature_2m", Double.NaN)
        val code = current.optInt("weather_code", -1)
        if (!temperature.isFinite() || code !in 0..99) throw IOException("Invalid current weather")
        val time = current.optString("time")
        val observedAt = try {
            LocalDateTime.parse(time).toInstant(ZoneOffset.ofTotalSeconds(response.optInt("utc_offset_seconds", 0)))
        } catch (error: DateTimeParseException) {
            throw IOException("Invalid observation time", error)
        } catch (error: RuntimeException) {
            throw IOException("Invalid observation time", error)
        }
        return FeedWeatherSnapshot(city, temperature, code, observedAt, now())
    }

    private fun request(url: URL): JSONObject {
        val connection = openConnection(url)
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        return try {
            if (connection.responseCode !in 200..299) throw IOException("Weather provider returned HTTP ${connection.responseCode}")
            JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val body = StringBuilder()
                val buffer = CharArray(4096)
                var length = 0
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    length += count
                    if (length > MAX_RESPONSE_CHARS) throw IOException("Weather response too large")
                    body.append(buffer, 0, count)
                }
                body.toString()
            })
        } catch (error: JSONException) {
            throw IOException("Invalid weather response", error)
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    private companion object {
        const val TIMEOUT_MILLIS = 5_000
        const val MAX_RESPONSE_CHARS = 64 * 1024
    }
}

internal class FeedWeatherStore(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("feed_weather", Context.MODE_PRIVATE))

    val city: FeedWeatherCity? get() = preferences.getString(CITY_KEY, null)?.let(::decodeCity)
    val snapshot: FeedWeatherSnapshot? get() = preferences.getString(SNAPSHOT_KEY, null)?.let(::decodeSnapshot)

    fun selectCity(city: FeedWeatherCity): Boolean {
        if (!city.isValid()) return false
        val editor = preferences.edit().putString(CITY_KEY, city.toJson().toString())
        if (this.city != city) editor.remove(SNAPSHOT_KEY)
        return editor.commit()
    }

    fun saveSnapshot(snapshot: FeedWeatherSnapshot): Boolean {
        if (city != snapshot.city || !snapshot.temperatureC.isFinite() || snapshot.weatherCode !in 0..99) return false
        return preferences.edit().putString(
            SNAPSHOT_KEY,
            JSONObject()
                .put("city", snapshot.city.toJson())
                .put("temperatureC", snapshot.temperatureC)
                .put("weatherCode", snapshot.weatherCode)
                .put("observedAt", snapshot.observedAt.toEpochMilli())
                .put("fetchedAt", snapshot.fetchedAt.toEpochMilli())
                .toString(),
        ).commit()
    }

    fun removeCity(): Boolean = preferences.edit().clear().commit()

    private fun decodeCity(encoded: String): FeedWeatherCity? = try {
        JSONObject(encoded).toCity()
    } catch (_: JSONException) {
        null
    }

    private fun decodeSnapshot(encoded: String): FeedWeatherSnapshot? = try {
        val data = JSONObject(encoded)
        val city = data.optJSONObject("city")?.toCity() ?: return null
        val temperature = data.optDouble("temperatureC", Double.NaN)
        val code = data.optInt("weatherCode", -1)
        val observedAt = data.optLong("observedAt", 0)
        val fetchedAt = data.optLong("fetchedAt", 0)
        if (!temperature.isFinite() || code !in 0..99 || observedAt <= 0 || fetchedAt <= 0) return null
        FeedWeatherSnapshot(city, temperature, code, Instant.ofEpochMilli(observedAt), Instant.ofEpochMilli(fetchedAt))
    } catch (_: JSONException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    private fun FeedWeatherCity.toJson() = JSONObject()
        .put("name", name)
        .put("country", country)
        .put("latitude", latitude)
        .put("longitude", longitude)

    private companion object {
        const val CITY_KEY = "city"
        const val SNAPSHOT_KEY = "snapshot"
    }
}
