@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package app.orchard.tv.ui.components

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/** The cover may be removed once this window has latched a buffer from its current player. */
internal open class VideoFrameTexture(
    context: Context,
    private val onHidden: ((VideoFrameTexture) -> Unit)?,
) : TextureView(context), TextureView.SurfaceTextureListener {
    constructor(context: Context) : this(context, null)

    private var player: ExoPlayer? = null
    private var output: Surface? = null
    private var activeTexture: SurfaceTexture? = null
    private var retriedOutput = false
    private var retainedReturn = false
    private val readyListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (retainedReturn && (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) ||
                    events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED))) scheduleRecovery()
        }
    }
    private val recoverOutput = Runnable {
        val bound = player
        val target = output
        if (retainedReturn && !hidden && !currentBuffer && !retriedOutput && bound != null &&
            bound.playbackState == Player.STATE_READY && !bound.playWhenReady &&
            target?.isValid == true && afterUpdate != null && isAttachedToWindow) {
            // A retained, paused decoder may need its first frame requested again after HOME.
            // Keep the cover until the new buffer has actually been latched by this window.
            retriedOutput = true
            bound.clearVideoSurface(target)
            bound.setVideoSurface(target)
        }
    }

    private fun awaitBuffer(action: (() -> Unit)?) {
        afterUpdate = action
        scheduleRecovery()
    }

    private fun scheduleRecovery() {
        removeCallbacks(recoverOutput)
        val bound = player ?: return
        if (retainedReturn && afterUpdate != null && !hidden && !currentBuffer && !retriedOutput &&
            output != null && bound.playbackState == Player.STATE_READY && !bound.playWhenReady) {
            postDelayed(recoverOutput, 1800)
        }
    }
    private var resumeOnBuffer: (() -> Unit)? = null
    private var hidden = false
    private var currentBuffer = false
    private var afterUpdate: (() -> Unit)? = null

    init {
        isOpaque = true
        isFocusable = false
        isFocusableInTouchMode = false
        surfaceTextureListener = this
    }

    fun bind(next: ExoPlayer?) {
        if (player === next) return
        player?.removeListener(readyListener)
        output?.let { player?.clearVideoSurface(it) }
        forgetFrame()
        player = next
        next?.addListener(readyListener)
        output?.let { next?.setVideoSurface(it) }
    }

    fun forgetFrame() {
        removeCallbacks(recoverOutput)
        retriedOutput = false
        currentBuffer = false
        retainedReturn = false
        resumeOnBuffer = null
        afterUpdate = null
    }

    fun onNextBuffer(action: () -> Unit) {
        resumeOnBuffer = action
        if (!hidden && currentBuffer) {
            afterUpdate = null
            action()
        } else awaitBuffer(action)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        hidden = visibility != VISIBLE
        if (hidden) {
            retainedReturn = retainedReturn || currentBuffer
            currentBuffer = false
            retriedOutput = false
            awaitBuffer(null)
            onHidden?.invoke(this)
        } else if (player != null && output != null) {
            awaitBuffer(resumeOnBuffer)
        }
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        activeTexture = texture
        output = Surface(texture).also { player?.setVideoSurface(it) }
        awaitBuffer(resumeOnBuffer)
    }
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        if (hidden || player == null || output == null || texture !== activeTexture) return
        // The texture callback and Media3's submitted-frame notification can arrive in either order.
        retainedReturn = false
        currentBuffer = true
        val ready = afterUpdate ?: return
        awaitBuffer(null)
        ready()
    }
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        if (texture !== activeTexture) return true
        activeTexture = null
        retainedReturn = retainedReturn || currentBuffer
        currentBuffer = false
        retriedOutput = false
        awaitBuffer(null)
        output?.let { player?.clearVideoSurface(it); it.release() }
        output = null
        return true
    }
}
