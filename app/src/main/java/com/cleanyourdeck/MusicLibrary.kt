package com.cleanyourdeck

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.util.concurrent.Executors

data class Track(
    val uri: Uri,
    val title: String,
    val artist: String,
    val source: String,
    val album: String = "",
    val durationMs: Long = 0,
)

/**
 * Finds songs in two ways:
 * 1. MediaStore: internal storage plus any USB drive Android has indexed (Android 10+ lists each drive as a volume).
 * 2. A folder picked through the system file picker. Many head units never index the pendrive,
 *    but they can still open it through the picker, so this always works.
 */
object MusicLibrary {

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val audioExt = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma", "amr", "mka")

    @Volatile var tracks: List<Track> = emptyList()
        private set

    fun scan(context: Context, done: (List<Track>) -> Unit) {
        val app = context.applicationContext
        io.execute {
            val folder = Prefs(app).musicFolder?.let { runCatching { scanTree(app, Uri.parse(it)) }.getOrNull() }.orEmpty()
            val indexed = runCatching { scanMediaStore(app) }.getOrDefault(emptyList())
            // The same song can be both indexed and in the picked folder: keep the folder copy.
            val seen = folder.map { it.title.lowercase() }.toHashSet()
            val result = folder + indexed.filter { it.title.lowercase() !in seen }
            tracks = result
            Prefs(app).songCount = result.size
            main.post { done(result) }
        }
    }

    /** Resume the last song after the car starts (when that setting is on). */
    fun resumeLast(context: Context, prefs: Prefs) {
        val last = prefs.lastTrackUri ?: return
        scan(context) { list ->
            val i = list.indexOfFirst { it.uri.toString() == last }
            if (i >= 0) MusicService.play(context, list, i)
        }
    }

    private fun scanMediaStore(context: Context): List<Track> {
        val volumes = if (Build.VERSION.SDK_INT >= 29) MediaStore.getExternalVolumeNames(context).toList()
                      else listOf("external")
        val out = ArrayList<Track>()
        val proj = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION,
        )
        for (vol in volumes) {
            val base = MediaStore.Audio.Media.getContentUri(vol)
            val source = if (vol == "external" || vol == "external_primary") "Internal" else "USB"
            context.contentResolver.query(
                base, proj, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE",
            )?.use { c ->
                while (c.moveToNext()) {
                    val artist = c.getString(2)?.takeUnless { it == MediaStore.UNKNOWN_STRING }.orEmpty()
                    val album = c.getString(3)?.takeUnless { it == MediaStore.UNKNOWN_STRING }.orEmpty()
                    out += Track(ContentUris.withAppendedId(base, c.getLong(0)), c.getString(1) ?: "Unknown", artist, source, album, c.getLong(4))
                }
            }
        }
        return out
    }

    private fun scanTree(context: Context, tree: Uri): List<Track> {
        val out = ArrayList<Track>()
        val cr = context.contentResolver
        val proj = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        fun walk(docId: String, depth: Int) {
            if (depth > 8 || out.size >= 10_000) return
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            cr.query(children, proj, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0); val name = c.getString(1) ?: continue; val mime = c.getString(2).orEmpty()
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walk(id, depth + 1)
                    } else if (mime.startsWith("audio/") || name.substringAfterLast('.', "").lowercase() in audioExt) {
                        out += Track(DocumentsContract.buildDocumentUriUsingTree(tree, id), name.substringBeforeLast('.'), "", "Pendrive")
                    }
                }
            }
        }
        walk(DocumentsContract.getTreeDocumentId(tree), 0)
        return out.sortedBy { it.title.lowercase() }
    }

    fun rememberFolder(context: Context, tree: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Prefs(context).musicFolder = tree.toString()
    }
}
