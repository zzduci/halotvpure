package app.orchard.tv.ui.home

import android.graphics.SurfaceTexture
import app.orchard.tv.ui.components.VideoFrameTexture
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23])
class VideoFrameTextureTest {
    private fun attachPlayer(view: VideoFrameTexture, texture: SurfaceTexture) {
        val type = androidx.media3.exoplayer.ExoPlayer::class.java
        val player = java.lang.reflect.Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, _, _ -> null } as androidx.media3.exoplayer.ExoPlayer
        view.bind(player)
        view.onSurfaceTextureAvailable(texture, 16, 9)
    }

    @Test fun leavingHomeInvalidatesTheEarlierPlayersPendingReveal() {
        val view = VideoFrameTexture(RuntimeEnvironment.getApplication())
        val texture = SurfaceTexture(0)
        try {
            attachPlayer(view, texture)
            var shown = 0
            view.onNextBuffer { shown++ }
            view.dispatchWindowVisibilityChanged(android.view.View.INVISIBLE)
            view.bind(null)
            view.dispatchWindowVisibilityChanged(android.view.View.VISIBLE)
            view.onSurfaceTextureUpdated(texture)
            assertEquals(0, shown)
            view.onSurfaceTextureDestroyed(texture)
            attachPlayer(view, texture)
            view.onNextBuffer { shown++ }
            view.onSurfaceTextureUpdated(texture)
            assertEquals(1, shown)
        } finally { texture.release() }
    }
    @Test
    @Config(sdk = [28])
    fun recoveryIsOnlyForAReturnedPausedReadyDecoderAndWaitsForTheActualBuffer() {
        val controller = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup()
        val activity = controller.get()
        val view = VideoFrameTexture(activity)
        activity.setContentView(view)
        controller.visible()
        org.junit.Assert.assertTrue("texture must be attached", view.isAttachedToWindow)
        var state = androidx.media3.common.Player.STATE_BUFFERING
        var playing = false
        var listener: androidx.media3.common.Player.Listener? = null
        var rebound = 0
        val type = androidx.media3.exoplayer.ExoPlayer::class.java
        val player = java.lang.reflect.Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            when (method.name) {
                "getPlaybackState" -> state
                "getPlayWhenReady" -> playing
                "clearVideoSurface" -> { rebound++; null }
                "addListener" -> { listener = args[0] as androidx.media3.common.Player.Listener; null }
                else -> null
            }
        } as androidx.media3.exoplayer.ExoPlayer
        val texture = SurfaceTexture(0)
        fun waitForRetry() = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(2, java.util.concurrent.TimeUnit.SECONDS)
        fun notifyState() = listener!!.onEvents(player, androidx.media3.common.Player.Events(
            androidx.media3.common.FlagSet.Builder().add(androidx.media3.common.Player.EVENT_PLAYBACK_STATE_CHANGED).build()))
        try {
            view.bind(player)
            view.onSurfaceTextureAvailable(texture, 16, 9)
            var shown = 0
            view.onNextBuffer { shown++ }
            waitForRetry()
            assertEquals(0, rebound)
            view.onSurfaceTextureUpdated(texture)
            view.dispatchWindowVisibilityChanged(android.view.View.INVISIBLE)
            view.dispatchWindowVisibilityChanged(android.view.View.VISIBLE)
            waitForRetry()
            assertEquals(0, rebound)
            state = androidx.media3.common.Player.STATE_READY
            playing = true
            notifyState()
            waitForRetry()
            assertEquals(0, rebound)
            playing = false
            notifyState()
            waitForRetry()
            waitForRetry()
            assertEquals(1, rebound)
            assertEquals(1, shown)
            view.onSurfaceTextureUpdated(texture)
            assertEquals(2, shown)
            view.dispatchWindowVisibilityChanged(android.view.View.INVISIBLE)
            view.dispatchWindowVisibilityChanged(android.view.View.VISIBLE)
            view.forgetFrame()
            waitForRetry()
            assertEquals(1, rebound)
        } finally {
            view.bind(null)
            view.onSurfaceTextureDestroyed(texture)
            controller.pause().stop().destroy()
            texture.release()
        }
    }

    @Test fun onlyAnUpdatedLiveTextureCanReleaseTheCoverOnce() {
        val view = VideoFrameTexture(RuntimeEnvironment.getApplication())
        val texture = SurfaceTexture(0)
        try {
            attachPlayer(view, texture)
            var visible = 0
            view.onNextBuffer { visible++ }
            assertEquals(0, visible)
            val stale = SurfaceTexture(0)
            try { view.onSurfaceTextureUpdated(stale); assertEquals(0, visible) } finally { stale.release() }
            view.onSurfaceTextureUpdated(texture); view.onSurfaceTextureUpdated(texture)
            assertEquals(1, visible)
            view.onSurfaceTextureDestroyed(texture)
            view.onNextBuffer { visible++ }
            view.onSurfaceTextureUpdated(texture)
            assertEquals(1, visible)
        } finally { texture.release() }
    }
}
