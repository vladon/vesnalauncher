package dev.vladon.vesna.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

class FeedWeatherSourceTest {
    @Test
    fun citySearchEncodesOnlyTheExplicitQueryAndFiltersInvalidLocations() {
        val requests = mutableListOf<URL>()
        val source = OpenMeteoWeatherSource({ url ->
            requests += url
            response(url, """{"results":[{"name":"Paris","country":"France","latitude":48.85,"longitude":2.35},{"name":"Bad","latitude":91,"longitude":0},{"name":"Missing","country":"France"}]}""")
        })

        val cities = source.searchCities(" Paris, France ", "fr")

        assertEquals(1, cities.size)
        assertEquals(FeedWeatherCity("Paris", "France", 48.85, 2.35), cities.single())
        assertEquals("geocoding-api.open-meteo.com", requests.single().host)
        assertTrue(URLDecoder.decode(requests.single().query, "UTF-8").contains("name=Paris, France"))
        assertTrue(requests.single().query.contains("language=fr"))
    }

    @Test
    fun currentWeatherUsesSelectedCityCoordinatesAndParsesWmoSnapshot() {
        val city = FeedWeatherCity("Fixture City", "Fixture Country", 48.8566, 2.3522)
        val fetchedAt = Instant.parse("2027-01-02T08:16:00Z")
        var request: URL? = null
        val source = OpenMeteoWeatherSource({ url ->
            request = url
            response(url, """{"utc_offset_seconds":7200,"current":{"time":"2027-01-02T10:15","temperature_2m":-4.2,"weather_code":61}}""")
        }) { fetchedAt }

        val snapshot = source.currentWeather(city)

        assertEquals("api.open-meteo.com", request?.host)
        assertTrue(request?.query.orEmpty().contains("latitude=48.85660"))
        assertTrue(request?.query.orEmpty().contains("longitude=2.35220"))
        assertEquals(city, snapshot.city)
        assertEquals(-4.2, snapshot.temperatureC, 0.0)
        assertEquals(61, snapshot.weatherCode)
        assertEquals(LocalDateTime.parse("2027-01-02T10:15").toInstant(ZoneOffset.ofHours(2)), snapshot.observedAt)
        assertEquals(fetchedAt, snapshot.fetchedAt)
    }

    @Test
    fun redirectCannotForwardTheCityToAnotherHost() {
        val redirect = response(URL("https://geocoding-api.open-meteo.com/v1/search"), "", 302)
        val source = OpenMeteoWeatherSource({ redirect })

        assertThrows(IOException::class.java) { source.searchCities("Paris", "en") }
        assertFalse(redirect.instanceFollowRedirects)
    }

    @Test
    fun emptySearchIsLocalAndProviderFailureIsReported() {
        var requests = 0
        var status = 503
        var body = "{}"
        val source = OpenMeteoWeatherSource({ url ->
            requests++
            response(url, body, status)
        })

        assertThrows(IllegalArgumentException::class.java) { source.searchCities(" ", "en") }
        assertEquals(0, requests)
        assertThrows(IOException::class.java) { source.searchCities("Paris", "en") }
        assertEquals(1, requests)

        status = 200
        body = """{"results":[]}"""
        assertTrue(source.searchCities("??", "en").isEmpty())
        assertEquals(2, requests)
    }

    private fun response(url: URL, body: String, status: Int = 200) = object : HttpURLConnection(url) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getInputStream() = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
    }
}
