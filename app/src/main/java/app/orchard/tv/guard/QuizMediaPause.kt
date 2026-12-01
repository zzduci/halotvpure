package app.orchard.tv.guard

import android.annotation.TargetApi
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent

private const val TAG = "HaloQuizPause"

/** A quiz can request a pause from the app it interrupted. It never owns or resumes playback. */
internal object QuizMediaPause {
    @Volatile var lastOutcome = "not requested"
        private set

    fun note(message: String) {
        lastOutcome = message
        Log.i(TAG, message)
    }

    /** A timed rest may use a verified pause-capable session once, with no media-key fallback. */
    fun requestTimedRest(context: Context, targetPackage: String, listener: ComponentName, stillTarget: () -> Boolean) {
        if (Build.VERSION.SDK_INT < 21 || targetPackage.isBlank() || targetPackage == context.packageName) return
        runCatching {
            if (stillTarget()) SessionPause.timedRest(context.applicationContext, targetPackage, listener, stillTarget)
        }.onFailure { QuizMediaPause.note("rest: pause unavailable: ${it.javaClass.simpleName}") }
    }

    /** True only when no command was sent and a fresh lookup of the same player could help. */
    fun request(context: Context, targetPackage: String, listener: ComponentName?, stillTarget: () -> Boolean): Boolean {
        if (targetPackage.isBlank() || targetPackage == context.packageName) return false
        val app = context.applicationContext
        return runCatching {
            if (!stillTarget()) return false
            if (Build.VERSION.SDK_INT >= 21 && listener != null) {
                when (SessionPause.request(app, targetPackage, listener, stillTarget)) {
                    SessionOutcome.Finished -> return false
                    SessionOutcome.Recheck -> return true
                    SessionOutcome.NoSession -> Unit
                }
            }

            // A legacy player can expose a dedicated media-button receiver instead of a session.
            // Audio activity is only a gate; it is never used to choose the recipient.
            val audio = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            if (!audio.isMusicActive) {
                QuizMediaPause.note("legacy: no active audio")
                return true
            }
            val intent = Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(targetPackage)
                .addFlags(Intent.FLAG_EXCLUDE_STOPPED_PACKAGES)
            val receivers = app.packageManager.queryBroadcastReceivers(intent, 0)
                .mapNotNull { it.activityInfo }
                .filter { it.packageName == targetPackage && it.enabled && it.exported &&
                    (it.permission == null || app.packageManager.checkPermission(it.permission, app.packageName) == PackageManager.PERMISSION_GRANTED) }

            if (receivers.size != 1) {
                QuizMediaPause.note("legacy: no unique accessible media receiver")
                return receivers.isEmpty()
            }
            if (!stillTarget()) return false
            intent.component = ComponentName(targetPackage, receivers.single().name)
            sendPauseKeys { key -> app.sendBroadcast(Intent(intent).putExtra(Intent.EXTRA_KEY_EVENT, key)) }
            QuizMediaPause.note("legacy: targeted pause sent; playback unobserved")
            false
        }.getOrElse {
            QuizMediaPause.note("request unavailable: ${it.javaClass.simpleName}")
            false // A transport may already have consumed the command.
        }
    }
}

private inline fun sendPauseKeys(send: (KeyEvent) -> Unit) {
    val down = SystemClock.uptimeMillis()
    send(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
    send(KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
}

private enum class SessionOutcome { NoSession, Recheck, Finished }

/** Kept outside QuizMediaPause so Dalvik on Android 4.x never loads the session API. */
@TargetApi(21)
private object SessionPause {
    fun timedRest(context: Context, pkg: String, listener: ComponentName, stillTarget: () -> Boolean) {
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        val active = manager.getActiveSessions(listener).filter { controller ->
            controller.packageName == pkg &&
                controller.playbackState?.state in listOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING)
        }
        val player = active.singleOrNull() ?: run {
            QuizMediaPause.note("rest: no unique active media session")
            return
        }
        val actions = player.playbackState?.actions ?: 0L
        if (actions and PlaybackState.ACTION_PAUSE == 0L || !stillTarget()) {
            QuizMediaPause.note("rest: session unsupported or target changed")
            return
        }
        player.transportControls.pause()
        QuizMediaPause.note("rest: targeted session pause requested")
    }

    fun request(context: Context, pkg: String, listener: ComponentName, stillTarget: () -> Boolean): SessionOutcome {
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return SessionOutcome.NoSession
        val sessions = runCatching { manager.getActiveSessions(listener) }.getOrNull() ?: return SessionOutcome.NoSession
        val matching = sessions.filter { it.packageName == pkg }
        if (matching.isEmpty()) return SessionOutcome.NoSession
        // A known paused, stopped, or ambiguous target must not fall through to a broadcast.
        val player = matching.singleOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            // A foreground video can finish buffering just after the quiz covers it. A dedicated
            // pause is safe during buffering, but only when this package has a single session.
            ?: matching.singleOrNull()?.takeIf { it.playbackState?.state == PlaybackState.STATE_BUFFERING }
        if (player == null) {
            QuizMediaPause.note("session: no unambiguous playing or buffering target")
            return if (matching.any { it.playbackState?.state == PlaybackState.STATE_PLAYING ||
                        it.playbackState?.state == PlaybackState.STATE_BUFFERING }) SessionOutcome.Recheck
                   else SessionOutcome.Finished
        }
        if (!stillTarget()) return SessionOutcome.Finished
        val item = player.metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
        val queue = player.playbackState?.activeQueueItemId
        runCatching { player.transportControls.pause() }
            .onSuccess { QuizMediaPause.note("session: pause requested") }
            .onFailure { QuizMediaPause.note("session: transport request failed: ${it.javaClass.simpleName}") }
        // Some adapters accept a transport command without acting on it (or publish no actions).
        // Recheck the same active session/track once, and send only the idempotent PAUSE key.
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching {
                if (!stillTarget()) return@runCatching
                val present = manager.getActiveSessions(listener).filter { it.packageName == pkg }
                val same = present.firstOrNull { it.sessionToken == player.sessionToken }
                if (same?.playbackState?.state == PlaybackState.STATE_PAUSED) {
                    QuizMediaPause.note("session: paused after transport request")
                    return@runCatching
                }
                val active = present.singleOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                if (active == null || active.sessionToken != player.sessionToken || active.playbackState?.activeQueueItemId != queue ||
                    active.metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID) != item) {
                    QuizMediaPause.note("session: no matching playing item at recheck")
                    return@runCatching
                }
                var sent = true
                sendPauseKeys { if (!active.dispatchMediaButtonEvent(it)) sent = false }
                QuizMediaPause.note("session: still playing; pause key dispatched=$sent")
            }.onFailure { QuizMediaPause.note("session: recheck unavailable: ${it.javaClass.simpleName}") }
        }, 500L)
        return SessionOutcome.Finished
    }
}
