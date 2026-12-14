package com.cleanyourdeck

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService

/**
 * Exists only so Android lets us list other apps' media sessions.
 * It does not read or store any notification.
 */
class MediaListenerService : NotificationListenerService()

/**
 * Follows the "best" active media session on the head unit: the Bluetooth music app
 * (AVRCP from your phone), Spotify, YouTube, or our own USB player. All of them publish
 * a MediaSession, so one code path gives play, pause and skip for every source.
 */
class NowPlaying(private val context: Context, private val onChange: (MediaController?) -> Unit) {

    private val msm = context.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(context, MediaListenerService::class.java)
    private val main = Handler(Looper.getMainLooper())

    var controller: MediaController? = null
        private set

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        choose(list.orEmpty())
    }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            // A paused source may hand over to one that just started playing.
            val all = runCatching { msm.getActiveSessions(component) }.getOrDefault(emptyList())
            if (state?.state != PlaybackState.STATE_PLAYING && all.any { isPlaying(it) }) choose(all)
            else onChange(controller)
        }
        override fun onMetadataChanged(metadata: MediaMetadata?) = onChange(controller)
        override fun onSessionDestroyed() = choose(runCatching { msm.getActiveSessions(component) }.getOrDefault(emptyList()))
    }

    /** Returns false if the user still has to grant notification access. */
    fun start(): Boolean {
        if (!hasPermission(context)) return false
        return try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, component, main)
            choose(msm.getActiveSessions(component))
            true
        } catch (e: SecurityException) {
            false
        }
    }

    fun stop() {
        runCatching { msm.removeOnActiveSessionsChangedListener(sessionsListener) }
        controller?.unregisterCallback(callback)
    }

    fun togglePlay() {
        val c = controller ?: return
        if (isPlaying(c)) c.transportControls.pause() else c.transportControls.play()
    }

    private fun choose(sessions: List<MediaController>) {
        val best = sessions.firstOrNull { isPlaying(it) } ?: sessions.firstOrNull()
        if (best?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = best
            best?.registerCallback(callback, main)
        }
        onChange(controller)
    }

    private fun isPlaying(c: MediaController) = c.playbackState?.state == PlaybackState.STATE_PLAYING

    companion object {
        fun hasPermission(context: Context): Boolean {
            val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            return enabled?.contains(context.packageName) == true
        }
    }
}
