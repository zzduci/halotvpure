package app.orchard.tv

import android.content.Context
import android.content.Intent
import app.orchard.tv.guard.invalidConfigExtra
import app.orchard.tv.update.LegacyInstallerFile
import app.orchard.tv.wallpaper.Aerial
import app.orchard.tv.wallpaper.AerialQuality
import app.orchard.tv.wallpaper.AerialStream
import app.orchard.tv.wallpaper.DailyImage
import app.orchard.tv.weather.Cities
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AuditRegressionTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun configChecksTheWholeRequestBeforeMutatingAnySetting() {
        val intent = Intent().putExtra("guard_off_in_standby", true).putExtra("halo_guard_recovery", "false")
        assertEquals("halo_guard_recovery", invalidConfigExtra(intent))
        intent.putExtra("halo_guard_recovery", false)
        assertNull(invalidConfigExtra(intent.putExtra("soft_clock", "auto")))
        assertEquals("soft_clock", invalidConfigExtra(intent.putExtra("soft_clock", "yes")))
    }

    @Test fun citySelectionRejectsInvalidLocationsAndBreaksPopulationTiesBySeat() {
        fun place(name: String, lat: Double, pop: Int, seat: Boolean) = JSONObject()
            .put("name", name).put("latitude", lat).put("longitude", 5.0).put("population", pop)
            .put("feature_code", if (seat) "PPLA" else "PPL")
        val results = JSONArray().put(place("small", 1.0, 1, true)).put(place("town", 2.0, 500, false))
            .put(place("city", 3.0, 500, true)).put(place("invalid", 100.0, 5000, true))
        assertEquals("city", Cities.geocoded(results, "fallback")?.third)
        assertNull(Cities.geocoded(JSONArray().put(JSONObject().put("name", "missing")), "fallback"))
    }

    @Test fun replacementOnlyRemovesOlderInstallerHandoffs() {
        val app = RuntimeEnvironment.getApplication()
        val dir = app.getDir("installer_handoff", Context.MODE_PRIVATE)
        val old = File(dir, "HaloTV-from-" + (BuildConfig.VERSION_CODE - 1) + ".apk")
        val current = File(dir, "HaloTV-from-" + BuildConfig.VERSION_CODE + ".apk")
        val legacy = File(dir, "HaloTV.apk")
        val partial = File(dir, "apk-preparing.part")
        listOf(old, current, legacy, partial).forEach { it.writeText("example") }
        LegacyInstallerFile.afterReplacement(app)
        assertFalse(legacy.exists())
        assertFalse(old.exists())
        assertTrue(current.exists())
        assertTrue(partial.exists())
    }

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test fun paddedJpegIsKeptButPartialAndUnrelatedDataAreRejected() {
        val file = tmp.newFile("daily.jpg")
        RuntimeEnvironment.getApplication().assets.open("welcome_horizon.jpg").use { file.writeBytes(it.readBytes()) }
        val original = file.readBytes()
        assertTrue(DailyImage.valid(file))
        file.appendBytes(byteArrayOf(0, 10, 32))
        assertTrue(DailyImage.valid(file))
        file.appendBytes(byteArrayOf(42))
        assertFalse(DailyImage.valid(file))
        file.writeBytes(original.copyOf(original.size - 2))
        assertFalse(DailyImage.valid(file))
    }

    @Test fun aerialUsesTheChosenStreamAndKeepsItsCacheIdentity() {
        val film = Aerial("test-film", "Example", "", "https://example.org/hd", "https://example.org/4k",
            "https://example.org/dv", emptyList())
        val item = AerialStream.mediaItem(film, AerialQuality.Uhd)
        assertEquals(film.uhd, item.localConfiguration!!.uri.toString())
        assertEquals("test-film@4k", item.localConfiguration!!.customCacheKey)
        assertEquals(film.id, item.mediaId)
    }

    @Test fun catalogRetriesTransientFailureAndPropagatesCancellation() {
        runBlocking {
            var tries = 0
            assertEquals("ready", readHomeCatalog(0) { if (++tries == 1) throw IOException(); "ready" })
            assertEquals(2, tries)
            assertNull(readHomeCatalog<String>(0) { throw IOException() })
            assertThrows(CancellationException::class.java) {
                runBlocking { readHomeCatalog<String>(0) { throw CancellationException() } }
            }
        }
    }
}
