package app.orchard.tv.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Test

class FilmKeyFrameSeekTest {
    @Test fun fractionalKeyframeTimestampsSeekIntoTheSameGroup() {
        val syncSamplesUs = listOf(0L, 8_333_333L, 16_666_666L, 25_000_000L)
        for (sampleUs in syncSamplesUs) {
            val resumeUs = FilmKeyFrame.resumePositionMs(sampleUs) * 1_000L
            assertEquals(sampleUs, syncSamplesUs.last { it <= resumeUs })
            assertEquals(true, resumeUs - sampleUs in 0L..999L)
        }
    }

    @Test fun exactMillisecondsStayExactAndPrerollStartsAtZero() {
        assertEquals(25_000L, FilmKeyFrame.resumePositionMs(25_000_000L))
        assertEquals(0L, FilmKeyFrame.resumePositionMs(-500L))
    }
}
