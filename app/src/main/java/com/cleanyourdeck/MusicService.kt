package com.cleanyourdeck

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Plays local and USB music in the background. It publishes a MediaSession, so the
 * steering-wheel buttons, the home screen's now-playing bar and the system media
 * controls all work.
 */
class MusicService : Service() {

    private lateinit var session: MediaSession
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var prepared = false
    private var index = 0
    private var failures = 0
    private var resumeOnGain = false

    private val focus: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> { resumeOnGain = false; pause() }
                    // Calls, Bluetooth music starting: pause and come back afterwards.
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { val was = isPlaying(); pause(); resumeOnGain = was }
                    // Maps voice guidance: duck instead of pausing.
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player?.setVolume(0.25f, 0.25f)
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        player?.setVolume(1f, 1f)
                        if (resumeOnGain) play()
                        resumeOnGain = false
                    }
                }
            }
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, "CleanYourDeck").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = play()
                override fun onPause() = pause()
                override fun onSkipToNext() = playIndex(index + 1)
                override fun onSkipToPrevious() {
                    // Like most players: restart the song unless we are in its first 3 seconds.
                    if (prepared && (player?.currentPosition ?: 0) > 3000) player?.seekTo(0) else playIndex(index - 1)
                }
                override fun onSeekTo(pos: Long) { if (prepared) player?.seekTo(pos.toInt()); updateState() }
                override fun onStop() = stopEverything()
                override fun onCustomAction(action: String, extras: Bundle?) {
                    when (action) {
                        ACTION_SHUFFLE -> setShuffle(!shuffle)
                        ACTION_REPEAT -> { repeatOne = !repeatOne; updateState() }
                    }
                }
            })
            setSessionActivity(
                PendingIntent.getActivity(this@MusicService, 0, Intent(this@MusicService, MusicActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            )
            isActive = true
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Music", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Go foreground straight away, as startForegroundService requires.
        startForegroundCompat()
        when (intent?.action) {
            ACTION_PLAY_INDEX -> playIndex(intent.getIntExtra(EXTRA_INDEX, 0))
            ACTION_TOGGLE -> if (isPlaying()) pause() else play()
            ACTION_NEXT -> playIndex(index + 1)
            ACTION_PREV -> playIndex(index - 1)
            else -> if (player == null) stopEverything()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        player?.release()
        audio.abandonAudioFocusRequest(focus)
        session.release()
        super.onDestroy()
    }

    private fun playIndex(i: Int) {
        val q = queue
        if (q.isEmpty()) return stopEverything()
        index = ((i % q.size) + q.size) % q.size
        val track = q[index]
        currentUri = track.uri
        player?.release()
        prepared = false
        Prefs(this).apply {
            lastTrackUri = track.uri.toString()
            lastTitle = track.title
            lastArtist = track.artist.ifEmpty { null }
            lastAlbum = track.album.ifEmpty { null }
        }
        session.isActive = true
        val mp = MediaPlayer()
        player = mp
        mp.setAudioAttributes(attrs)
        mp.setOnPreparedListener { if (player === mp) { prepared = true; failures = 0; play() } }
        mp.setOnCompletionListener { if (player === mp) playIndex(if (repeatOne) index else index + 1) }
        mp.setOnErrorListener { _, _, _ -> if (player === mp) main.post { skipBroken() }; true }
        try {
            mp.setDataSource(this, track.uri)
            mp.prepareAsync()
        } catch (e: Exception) {
            // The pendrive was removed or the file cannot be read. Post, so we never recurse.
            main.post { if (player === mp) skipBroken() }
        }
        updateMetadata(track)
        updateState()
    }

    private fun skipBroken() {
        failures++
        if (failures >= queue.size.coerceAtMost(20)) stopEverything()   // the USB drive is gone
        else playIndex(index + 1)
    }

    private fun play() {
        val p = player ?: return playIndex(index)
        if (!prepared) return
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        p.start()
        updateState()
    }

    private fun pause() {
        if (isPlaying()) player?.pause()
        updateState()
    }

    private fun isPlaying() = prepared && player?.isPlaying == true

    private fun stopEverything() {
        main.removeCallbacksAndMessages(null)
        player?.release(); player = null; prepared = false
        audio.abandonAudioFocusRequest(focus)
        session.isActive = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updateMetadata(t: Track, art: Bitmap? = null, fetchArt: Boolean = true) {
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, t.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, t.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, t.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, t.durationMs)
                .putLong(MediaMetadata.METADATA_KEY_TRACK_NUMBER, (index + 1).toLong())
                .putLong(MediaMetadata.METADATA_KEY_NUM_TRACKS, queue.size.toLong())
                .apply { if (art != null) putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art) }
                .build()
        )
        if (fetchArt) loadArt(t)
    }

    /** Reads the cover embedded in the file (off the main thread) and adds it, plus the real duration. */
    private fun loadArt(t: Track) {
        artLoader.execute {
            var cover: Bitmap? = null
            var duration = t.durationMs
            runCatching {
                MediaMetadataRetriever().apply {
                    setDataSource(this@MusicService, t.uri)
                    embeddedPicture?.let { bytes ->
                        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                        cover = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    }
                    if (duration <= 0) duration = extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                    release()
                }
            }
            main.post {
                if (queue.getOrNull(index)?.uri == t.uri && (cover != null || duration != t.durationMs)) {
                    updateMetadata(t.copy(durationMs = duration), cover, fetchArt = false)
                }
            }
        }
    }

    /** Shuffle keeps the current song playing and reorders the rest; off restores the order. */
    private fun setShuffle(on: Boolean) {
        val current = queue.getOrNull(index)
        shuffle = on
        if (on) {
            original = queue
            queue = listOfNotNull(current) + queue.filter { it != current }.shuffled()
            index = 0
        } else if (original.isNotEmpty()) {
            queue = original
            index = current?.let { queue.indexOf(it) }?.takeIf { it >= 0 } ?: 0
        }
        updateState()
    }

    private fun updateState() {
        val state = when {
            isPlaying() -> PlaybackState.STATE_PLAYING
            player != null && !prepared -> PlaybackState.STATE_BUFFERING
            else -> PlaybackState.STATE_PAUSED
        }
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP
                )
                .setState(state, if (prepared) (player?.currentPosition ?: 0).toLong() else 0L, 1f)
                .build()
        )
        startForegroundCompat()
    }

    private fun startForegroundCompat() {
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(NOTIF_ID, n)
    }

    private fun buildNotification(): Notification {
        val t = queue.getOrNull(index)
        fun action(icon: Int, title: String, act: String) = Notification.Action.Builder(
            Icon.createWithResource(this, icon), title,
            PendingIntent.getService(this, act.hashCode(), Intent(this, MusicService::class.java).setAction(act), PendingIntent.FLAG_IMMUTABLE),
        ).build()
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ln_music)
            .setContentTitle(t?.title ?: "CleanYourDeck")
            .setContentText(t?.artist?.ifEmpty { t.source } ?: "")
            .setContentIntent(session.controller.sessionActivity)
            .setOngoing(true)
            .addAction(action(R.drawable.ic_prev, "Previous", ACTION_PREV))
            .addAction(action(if (isPlaying()) R.drawable.ic_pause else R.drawable.ic_play, "Play/Pause", ACTION_TOGGLE))
            .addAction(action(R.drawable.ic_next, "Next", ACTION_NEXT))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    companion object {
        private const val CHANNEL = "music"
        private const val NOTIF_ID = 7
        private const val ACTION_PLAY_INDEX = "play_index"
        private const val ACTION_TOGGLE = "toggle"
        private const val ACTION_NEXT = "next"
        private const val ACTION_PREV = "prev"
        private const val EXTRA_INDEX = "index"

        const val ACTION_SHUFFLE = "com.cleanyourdeck.SHUFFLE"
        const val ACTION_REPEAT = "com.cleanyourdeck.REPEAT"

        /** The queue lives in memory: it can hold thousands of songs, too many for an Intent. */
        @Volatile var queue: List<Track> = emptyList()
            private set
        private var original: List<Track> = emptyList()
        /** The song now playing, so lists can highlight it. */
        @Volatile var currentUri: android.net.Uri? = null
            private set
        var shuffle = false
            private set
        var repeatOne = false
            private set
        private val artLoader = java.util.concurrent.Executors.newSingleThreadExecutor()

        fun play(context: Context, tracks: List<Track>, index: Int) {
            shuffle = false
            original = emptyList()
            queue = tracks
            context.startForegroundService(
                Intent(context, MusicService::class.java).setAction(ACTION_PLAY_INDEX).putExtra(EXTRA_INDEX, index)
            )
        }
    }
}
