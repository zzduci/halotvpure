package app.orchard.tv.weather

import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class ForecastRequestTest {
    private val url = "https://api.open-meteo.com/v1/forecast"
    private val forecast = """{"current":{"temperature_2m":20}}"""

    @Test fun timeoutRetriesOnceWithFreshHttps() {
        val attempts = mutableListOf<Pair<String, Boolean>>()
        val result = ForecastRequest.fetch(url) { address, fresh ->
            attempts += address to fresh
            if (!fresh) throw SocketTimeoutException()
            forecast
        }
        assertEquals(20, result.getJSONObject("current").getInt("temperature_2m"))
        assertEquals(listOf(url to false, url to true), attempts)
    }

    @Test fun timeoutNeverDowngradesToCleartext() {
        val attempts = mutableListOf<Pair<String, Boolean>>()
        assertThrows(SocketTimeoutException::class.java) {
            ForecastRequest.fetch(url) { address, fresh ->
                attempts += address to fresh
                throw SocketTimeoutException()
            }
        }
        assertEquals(listOf(url to false, url to true), attempts)
    }

    @Test fun tlsAndStatusErrorsDoNotSendAnInsecureRequest() {
        val attempts = mutableListOf<String>()
        assertThrows(SSLHandshakeException::class.java) {
            ForecastRequest.fetch(url) { address, _ ->
                attempts += address
                throw SSLHandshakeException("legacy TLS")
            }
        }
        assertEquals(listOf(url), attempts)
        attempts.clear()
        assertThrows(ForecastRequest.Status::class.java) {
            ForecastRequest.fetch(url) { address, _ ->
                attempts += address
                throw ForecastRequest.Status(429)
            }
        }
        assertEquals(listOf(url), attempts)
    }
}
