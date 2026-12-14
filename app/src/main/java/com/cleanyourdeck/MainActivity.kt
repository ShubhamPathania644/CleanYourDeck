package com.cleanyourdeck

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var nowPlaying: NowPlaying
    private val ui = Handler(Looper.getMainLooper())
    private var userSeeking = false
    private val density by lazy { resources.displayMetrics.density }

    private val tick = object : Runnable {
        override fun run() { renderProgress(); ui.postDelayed(this, 500) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        fitSystemBars(findViewById(R.id.root))
        prefs = Prefs(this)
        nowPlaying = NowPlaying(this) { render(it) }

        // Tiles
        tile(R.id.tile_map, R.drawable.ln_navigation, "Map", "Let’s go somewhere").apply {
            setBackgroundResource(R.drawable.bg_tile_primary)
            findViewById<View>(R.id.tile_accessory).visibility = View.VISIBLE
            setOnClickListener { openMap(null) }
        }
        tile(R.id.tile_bt, R.drawable.ln_bluetooth, "Bluetooth music", "").apply {
            setOnClickListener { openBluetoothMusic() }
            setOnLongClickListener { pickBluetoothApp(); true }
        }
        tile(R.id.tile_music, R.drawable.ln_usb, "USB / Local music", "").apply {
            setOnClickListener { startActivity(Intent(this@MainActivity, MusicActivity::class.java)) }
        }
        tile(R.id.tile_apps, R.drawable.ln_grid, "All apps", "Everything else").apply {
            setOnClickListener { startActivity(Intent(this@MainActivity, AppsActivity::class.java)) }
        }
        place(R.id.btn_home, "home", "Home", R.drawable.ln_house)
        place(R.id.btn_work, "work", "Work", R.drawable.ln_briefcase)

        findViewById<View>(R.id.btn_settings).setOnClickListener { Overlays.showSettings(this) { renderPlaces() } }
        findViewById<View>(R.id.clock_row).setOnLongClickListener { Overlays.showSettings(this) { renderPlaces() }; true }
        findViewById<View>(R.id.bt_status).setOnClickListener { startSafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }

        // Player
        findViewById<View>(R.id.np_prev).setOnClickListener { nowPlaying.controller?.transportControls?.skipToPrevious() }
        findViewById<View>(R.id.np_next).setOnClickListener { nowPlaying.controller?.transportControls?.skipToNext() }
        findViewById<View>(R.id.np_play).setOnClickListener {
            if (nowPlaying.controller == null) MusicLibrary.resumeLast(this, prefs) else nowPlaying.togglePlay()
        }
        findViewById<View>(R.id.np_shuffle).setOnClickListener { ownControls()?.sendCustomAction(MusicService.ACTION_SHUFFLE, null) }
        findViewById<View>(R.id.np_repeat).setOnClickListener { ownControls()?.sendCustomAction(MusicService.ACTION_REPEAT, null) }
        findViewById<View>(R.id.np_card).setOnClickListener { openNowPlayingApp() }
        findViewById<SeekBar>(R.id.np_seek).setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser) findViewById<TextView>(R.id.np_elapsed).text = time(p.toLong())
            }
            override fun onStartTrackingTouch(s: SeekBar) { userSeeking = true }
            override fun onStopTrackingTouch(s: SeekBar) {
                userSeeking = false
                nowPlaying.controller?.transportControls?.seekTo(s.progress.toLong())
            }
        })

        askBluetoothPermissionOnce()
        onCarStart()
    }

    override fun onStart() {
        super.onStart()
        if (!nowPlaying.start()) render(null)
        ui.post(tick)
        renderTiles(); renderPlaces(); renderStatus(); renderTopBar()
    }

    override fun onStop() {
        nowPlaying.stop()
        ui.removeCallbacks(tick)
        super.onStop()
    }

    /** Home screen: Back does nothing. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {}

    private fun onCarStart() {
        if (startHandled) return
        startHandled = true
        // Only right after boot, not each time the launcher process restarts.
        if (SystemClock.elapsedRealtime() > 5 * 60_000) return
        if (prefs.resumeMusicOnStart) MusicLibrary.resumeLast(applicationContext, prefs)
        // Give the home screen a moment to draw, then bring Google Maps up front.
        if (prefs.mapsOnStart) ui.postDelayed({ openMap(null) }, 1500)
    }

    // Now playing

    private enum class Source(val label: String, val icon: Int, val line: String) {
        BLUETOOTH("Bluetooth", R.drawable.ln_bluetooth, "Bluetooth · from your phone"),
        USB("USB", R.drawable.ln_usb, "USB · from your pendrive"),
        YOUTUBE("YouTube", R.drawable.ic_play, "YouTube"),
        OTHER("", R.drawable.ln_music, ""),
    }

    private fun sourceOf(pkg: String): Source = when {
        pkg == packageName -> Source.USB
        "youtube" in pkg -> Source.YOUTUBE
        pkg == prefs.btMusicPkg || "bluetooth" in pkg || pkg.endsWith(".bt") || "btmusic" in pkg -> Source.BLUETOOTH
        else -> Source.OTHER
    }

    private fun render(c: MediaController?) {
        val md = c?.metadata
        val empty = c == null || md == null
        val src = c?.let { sourceOf(it.packageName) }
        val appLabel = c?.let { appLabel(it.packageName) }

        text(R.id.np_eyebrow, if (empty) "Ready when you are" else "Now playing")
        text(R.id.np_source, when {
            empty -> "USB"
            src == Source.OTHER -> appLabel ?: ""
            else -> src!!.label
        })
        findViewById<ImageView>(R.id.np_source_icon).setImageResource(if (empty) R.drawable.ln_usb else src!!.icon)

        if (empty) {
            val hasLast = prefs.lastTitle != null
            text(R.id.np_kicker, if (hasLast) "Last played from USB" else "Your drive, your soundtrack")
            text(R.id.np_title, prefs.lastTitle ?: "Nothing playing")
            text(R.id.np_artist, prefs.lastArtist ?: "")
            text(R.id.np_album, prefs.lastAlbum ?: "")
            text(R.id.np_line, if (hasLast) "Nothing playing. Pick up where you left off." else "Play from your phone over Bluetooth, or plug in a pendrive.")
            text(R.id.np_status, "Ready to play")
            findViewById<ImageView>(R.id.np_art).showArt(null, (100 * density).toInt())
        } else {
            text(R.id.np_kicker, "Your drive, your soundtrack")
            text(R.id.np_title, md.title() ?: "Playing")
            text(R.id.np_artist, md.artist() ?: "")
            text(R.id.np_album, md?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "")
            text(R.id.np_line, if (src == Source.OTHER) appLabel ?: "" else src!!.line)
            text(R.id.np_status, if (c.isPlaying()) "Playing in your car" else "Paused")
            findViewById<ImageView>(R.id.np_art).showArt(md.art(), (100 * density).toInt())
        }
        findViewById<ImageButton>(R.id.np_play).setImageResource(if (c.isPlaying()) R.drawable.ic_pause else R.drawable.ic_play)

        // Shuffle / repeat only work with our own USB player; other apps don't expose them.
        val own = c?.packageName == packageName
        fun mode(id: Int, on: Boolean) = findViewById<ImageButton>(id).apply {
            isEnabled = own
            alpha = if (own) 1f else 0.35f
            imageTintList = getColorStateList(if (own && on) R.color.beige else R.color.text_dim)
        }
        mode(R.id.np_shuffle, MusicService.shuffle)
        mode(R.id.np_repeat, MusicService.repeatOne)
        renderProgress()
    }

    private fun renderProgress() {
        val c = nowPlaying.controller
        val seek = findViewById<SeekBar>(R.id.np_seek)
        val duration = c?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val state = c?.playbackState
        if (duration <= 0 || state == null) {
            seek.isEnabled = false; seek.max = 1; seek.progress = 0
            text(R.id.np_elapsed, "0:00"); text(R.id.np_total, if (duration > 0) time(duration) else "")
            return
        }
        var pos = state.position
        if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0) {
            pos += ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
        }
        pos = pos.coerceIn(0, duration)
        seek.isEnabled = state.actions and PlaybackState.ACTION_SEEK_TO != 0L
        seek.max = duration.toInt()
        if (!userSeeking) { seek.progress = pos.toInt(); text(R.id.np_elapsed, time(pos)) }
        text(R.id.np_total, time(duration))
    }

    private fun time(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

    private fun ownControls() = nowPlaying.controller?.takeIf { it.packageName == packageName }?.transportControls

    private fun openNowPlayingApp() {
        if (!NowPlaying.hasPermission(this)) {
            toast("Turn on “CleanYourDeck now playing” to see Bluetooth songs here")
            if (!startSafely(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) toast("This head unit hides that setting. Run: scripts/carclean.sh setup")
            return
        }
        val pkg = nowPlaying.controller?.packageName
        if (pkg == null || pkg == packageName) startActivity(Intent(this, MusicActivity::class.java)) else launch(pkg)
    }

    // Tiles and places

    private fun tile(id: Int, icon: Int, title: String, sub: String): View = findViewById<View>(id).apply {
        findViewById<ImageView>(R.id.tile_icon).setImageResource(icon)
        findViewById<TextView>(R.id.tile_title).text = title
        findViewById<TextView>(R.id.tile_sub).text = sub
    }

    private fun renderTiles() {
        val device = connectedPhoneName()
        findViewById<View>(R.id.tile_bt).apply {
            findViewById<TextView>(R.id.tile_sub).text = device ?: "Not connected"
            findViewById<View>(R.id.tile_dot).visibility = if (device != null) View.VISIBLE else View.GONE
        }
        val songs = prefs.songCount
        findViewById<View>(R.id.tile_music).findViewById<TextView>(R.id.tile_sub).text =
            if (songs > 0) "$songs songs, all yours" else "Pendrive or this unit"
    }

    private fun place(id: Int, key: String, label: String, icon: Int) {
        findViewById<View>(id).apply {
            findViewById<ImageView>(R.id.place_icon).setImageResource(icon)
            findViewById<TextView>(R.id.place_label).text = label
            setOnClickListener { openMap(key) }
            setOnLongClickListener { Overlays.showPlaces(this@MainActivity) { renderPlaces() }; true }
        }
    }

    private fun renderPlaces() {
        for ((id, key) in listOf(R.id.btn_home to "home", R.id.btn_work to "work")) {
            val address = if (key == "home") prefs.home else prefs.work
            findViewById<View>(id).apply {
                findViewById<TextView>(R.id.place_time).text = if (address.isBlank()) "Set" else ""
                findViewById<View>(R.id.place_chevron).visibility = if (address.isBlank()) View.GONE else View.VISIBLE
            }
        }
    }

    /**
     * The map is the Google Maps app itself: no API key, its own offline maps and voice
     * navigation. Home / Work start turn-by-turn straight away.
     */
    private fun openMap(placeKey: String?) {
        if (placeKey == null) {
            packageManager.getLaunchIntentForPackage(MAPS)?.let { if (startSafely(it)) return }
            if (!startSafely(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")))) toast("Google Maps is not installed")
            return
        }
        val address = if (placeKey == "home") prefs.home else prefs.work
        if (address.isBlank()) { Overlays.showPlaces(this) { renderPlaces() }; return }
        val q = Uri.encode(address)
        val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q" + if (prefs.avoidTolls) "&avoid=t" else "")).setPackage(MAPS)
        if (!startSafely(nav) && !startSafely(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q")))) toast("Google Maps is not installed")
    }

    // Bluetooth music app

    private fun openBluetoothMusic() {
        val pkg = prefs.btMusicPkg ?: findBluetoothApp()?.also { prefs.btMusicPkg = it }
        if (pkg != null && packageManager.getLaunchIntentForPackage(pkg) != null) { launch(pkg); return }
        toast("Long-press to choose your Bluetooth music app")
        startSafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    }

    /** Head units ship their own BT music app under vendor names (com.syu.bt, ...): guess it. */
    private fun findBluetoothApp(): String? {
        val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        fun score(pkg: String, label: String): Int {
            val p = pkg.lowercase(); val l = label.lowercase()
            return when {
                "bt music" in l || "btmusic" in p || "bluetooth music" in l -> 3
                "a2dp" in p || ("bluetooth" in l && "music" in l) -> 2
                p.endsWith(".bt") || "bluetooth" in p || l == "bluetooth" || l == "bt" -> 1
                else -> 0
            }
        }
        return apps.map { it.activityInfo.packageName to score(it.activityInfo.packageName, it.loadLabel(packageManager).toString()) }
            .filter { it.second > 0 }.maxByOrNull { it.second }?.first
    }

    private fun pickBluetoothApp() {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(this, AppsActivity::class.java).putExtra(AppsActivity.EXTRA_PICK, true), REQ_PICK_BT)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_BT && resultCode == RESULT_OK) prefs.btMusicPkg = data?.getStringExtra(AppsActivity.EXTRA_PACKAGE)
    }

    // Top bar and status strip

    private fun renderTopBar() {
        text(R.id.bt_name, connectedPhoneName() ?: "Bluetooth")
        findViewById<ImageView>(R.id.wifi).alpha = if (online()) 1f else 0.35f
    }

    private fun renderStatus() {
        val on = online()
        findViewById<ImageView>(R.id.status_icon).imageTintList = if (on) null else getColorStateList(R.color.text_dim)
        text(R.id.status_text, if (on) "Connected. Ready for the road." else "Offline. Google Maps offline areas still work.")
    }

    private fun online(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Name of the phone connected over Bluetooth, if Android lets us read it. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun connectedPhoneName(): String? {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return null
        return runCatching {
            val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return null
            if (!adapter.isEnabled) return null
            // BluetoothDevice.isConnected() is hidden API; it is the only way to ask without
            // the head unit's private profiles, and works on the AOSP-based units we target.
            val isConnected = BluetoothDevice::class.java.getMethod("isConnected")
            adapter.bondedDevices.firstOrNull { isConnected.invoke(it) == true }?.name
        }.getOrNull()
    }

    private fun askBluetoothPermissionOnce() {
        if (Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) return
        val sp = getSharedPreferences("deck", MODE_PRIVATE)
        if (sp.getBoolean("asked_bt", false)) return
        sp.edit().putBoolean("asked_bt", true).apply()
        requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_BT)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQ_BT) { renderTopBar(); renderTiles() }
    }

    // Helpers

    private fun text(id: Int, s: CharSequence) { findViewById<TextView>(id).text = s }

    private fun appLabel(pkg: String): String? =
        runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()

    private fun launch(pkg: String) {
        packageManager.getLaunchIntentForPackage(pkg)?.let { startSafely(it) } ?: toast("$pkg is not installed")
    }

    private fun startSafely(intent: Intent): Boolean = try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (e: ActivityNotFoundException) { false } catch (e: SecurityException) { false }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    companion object {
        private const val REQ_PICK_BT = 1
        private const val REQ_BT = 2
        private const val MAPS = "com.google.android.apps.maps"
        /** Per process: so start-up actions run once per boot. */
        private var startHandled = false
    }
}
