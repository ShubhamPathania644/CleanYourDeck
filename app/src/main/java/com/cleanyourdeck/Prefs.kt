package com.cleanyourdeck

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("deck", Context.MODE_PRIVATE)

    private fun str(k: String) = sp.getString(k, null)
    private fun put(k: String, v: String?) = sp.edit().putString(k, v).apply()
    private fun bool(k: String, def: Boolean) = sp.getBoolean(k, def)
    private fun put(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()

    /** The head unit's own Bluetooth music app (auto-detected; long-press the tile to change). */
    var btMusicPkg: String?
        get() = str("bt_pkg")
        set(v) = put("bt_pkg", v)

    var home: String
        get() = str("home").orEmpty()
        set(v) = put("home", v)
    var work: String
        get() = str("work").orEmpty()
        set(v) = put("work", v)

    // Settings dialog
    /** Open Google Maps by itself when the car starts. */
    var mapsOnStart: Boolean
        get() = bool("maps_on_start", true)
        set(v) = put("maps_on_start", v)
    var avoidTolls: Boolean
        get() = bool("tolls", false)
        set(v) = put("tolls", v)
    var resumeMusicOnStart: Boolean
        get() = bool("resume_music", true)
        set(v) = put("resume_music", v)

    // USB / local music
    var musicFolder: String?
        get() = str("music_folder")
        set(v) = put("music_folder", v)
    var lastTrackUri: String?
        get() = str("last_track")
        set(v) = put("last_track", v)
    var lastTitle: String?
        get() = str("last_title")
        set(v) = put("last_title", v)
    var lastArtist: String?
        get() = str("last_artist")
        set(v) = put("last_artist", v)
    var lastAlbum: String?
        get() = str("last_album")
        set(v) = put("last_album", v)
    var songCount: Int
        get() = sp.getInt("song_count", 0)
        set(v) = sp.edit().putInt("song_count", v).apply()
}
