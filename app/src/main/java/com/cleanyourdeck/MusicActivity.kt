package com.cleanyourdeck

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

/** USB / pendrive / internal songs. */
class MusicActivity : Activity() {

    private val adapter = TrackAdapter()
    private lateinit var mini: MiniPlayer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_music)
        fitSystemBars(findViewById(R.id.root))

        findViewById<ListView>(R.id.list).apply {
            adapter = this@MusicActivity.adapter
            setOnItemClickListener { _, _, pos, _ -> MusicService.play(this@MusicActivity, this@MusicActivity.adapter.tracks, pos) }
        }
        findViewById<View>(R.id.btn_back).setOnClickListener { finish() }
        findViewById<View>(R.id.btn_shuffle).setOnClickListener { shuffle() }
        findViewById<View>(R.id.btn_folder).setOnClickListener { pickFolder() }
        findViewById<View>(R.id.btn_rescan).setOnClickListener { scan() }
        mini = MiniPlayer(this, findViewById(R.id.mini_player)) { adapter.notifyDataSetChanged() }

        show(MusicLibrary.tracks)
        if (hasAudioPermission()) scan() else requestAudioPermission()
    }

    override fun onStart() { super.onStart(); mini.start() }
    override fun onStop() { mini.stop(); super.onStop() }

    // Permissions

    private val audioPermission
        get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    private fun hasAudioPermission() = checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED

    private fun requestAudioPermission() {
        val perms = if (Build.VERSION.SDK_INT >= 33) arrayOf(audioPermission, Manifest.permission.POST_NOTIFICATIONS) else arrayOf(audioPermission)
        requestPermissions(perms, REQ_PERM)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        // Even without the permission, a folder picked by hand still works.
        if (requestCode == REQ_PERM) scan()
    }

    // Actions

    private fun scan() {
        findViewById<TextView>(R.id.song_count).text = "Looking for songs…"
        MusicLibrary.scan(this) { show(it) }
    }

    private fun show(tracks: List<Track>) {
        adapter.tracks = tracks
        val external = tracks.any { it.source != "Internal" }
        findViewById<TextView>(R.id.song_count).text = if (tracks.isEmpty()) "" else "${tracks.size} songs"
        findViewById<TextView>(R.id.source_label).text = if (external) "USB connected" else "This unit"
        findViewById<ImageView>(R.id.source_icon).setImageResource(if (external) R.drawable.ln_usb else R.drawable.ln_music)
        val empty = findViewById<TextView>(R.id.empty)
        empty.text = if (Prefs(this).musicFolder == null) "No songs found. Tap “Pick USB folder” and choose your pendrive."
                     else "No songs found. Is the pendrive plugged in?"
        empty.visibility = if (tracks.isEmpty()) View.VISIBLE else View.GONE
        findViewById<View>(R.id.list).visibility = if (tracks.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun shuffle() {
        val t = adapter.tracks
        if (t.isEmpty()) return
        MusicService.play(this, t.shuffled(), 0)
        Toast.makeText(this, "Shuffling ${t.size} songs", Toast.LENGTH_SHORT).show()
    }

    private fun pickFolder() {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_TREE)
        } catch (e: Exception) {
            Toast.makeText(this, "This head unit has no file picker. Tap Rescan instead.", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == REQ_TREE && resultCode == RESULT_OK && uri != null) {
            MusicLibrary.rememberFolder(this, uri)
            scan()
        }
    }

    // List

    private inner class TrackAdapter : BaseAdapter() {
        var tracks: List<Track> = emptyList()
            set(v) { field = v; notifyDataSetChanged() }

        override fun getCount() = tracks.size
        override fun getItem(position: Int) = tracks[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: LayoutInflater.from(this@MusicActivity).inflate(R.layout.item_track, parent, false)
            val t = tracks[position]
            val playing = t.uri == MusicService.currentUri
            val beige = getColor(R.color.beige)

            v.setBackgroundResource(if (playing) R.drawable.bg_row_active else R.drawable.bg_row)
            v.findViewById<TextView>(R.id.tr_num).apply {
                text = "%02d".format(position + 1)
                visibility = if (playing) View.INVISIBLE else View.VISIBLE
            }
            v.findViewById<View>(R.id.tr_note).visibility = if (playing) View.VISIBLE else View.GONE
            v.findViewById<TextView>(R.id.tr_title).apply {
                text = t.title
                setTextColor(if (playing) beige else getColor(R.color.text))
            }
            v.findViewById<TextView>(R.id.tr_sub).text = listOf(t.artist, t.source).filter { it.isNotEmpty() }.joinToString(" · ")
            v.findViewById<TextView>(R.id.tr_album).apply {
                text = t.album
                setTextColor(if (playing) beige else getColor(R.color.text_dim))
            }
            v.findViewById<TextView>(R.id.tr_time).apply {
                text = if (t.durationMs > 0) (t.durationMs / 1000).let { "%d:%02d".format(it / 60, it % 60) } else ""
                setTextColor(if (playing) beige else getColor(R.color.text_dim))
            }
            return v
        }
    }

    companion object {
        private const val REQ_PERM = 1
        private const val REQ_TREE = 2
    }
}
