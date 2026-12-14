package com.cleanyourdeck

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView

/**
 * Lays its single child out at the design size (1280 x 720 dp) and scales it to fit the
 * screen, centred. Head units come in 1024x600, 1280x720, 1920x720 and other sizes and
 * densities: this keeps every screen pixel-faithful to the design on all of them.
 * Touches are mapped through the scale automatically.
 */
class DesignCanvas @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {

    private val designW = 1280 * resources.displayMetrics.density
    private val designH = 720 * resources.displayMetrics.density

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val exactW = MeasureSpec.makeMeasureSpec(designW.toInt(), MeasureSpec.EXACTLY)
        val exactH = MeasureSpec.makeMeasureSpec(designH.toInt(), MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(exactW, exactH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val availW = (r - l - paddingLeft - paddingRight).toFloat()
        val availH = (b - t - paddingTop - paddingBottom).toFloat()
        val scale = minOf(availW / designW, availH / designH)
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.layout(0, 0, designW.toInt(), designH.toInt())
            c.pivotX = 0f; c.pivotY = 0f
            c.scaleX = scale; c.scaleY = scale
            c.translationX = paddingLeft + (availW - designW * scale) / 2f
            c.translationY = paddingTop + (availH - designH * scale) / 2f
        }
    }
}

/** Android 15+ draws apps edge to edge: keep content clear of the system bars. */
fun Activity.fitSystemBars(root: View) {
    if (Build.VERSION.SDK_INT < 30) return
    root.setOnApplyWindowInsetsListener { v, insets ->
        val bars = insets.getInsets(WindowInsets.Type.systemBars())
        v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        insets
    }
}

/** Beige on/off switch, as in the design (60 x 32). */
class Toggle @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var isOn = false
        set(v) { field = v; invalidate() }
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener { isOn = !isOn }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension((60 * d).toInt(), (32 * d).toInt())

    override fun onDraw(canvas: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        paint.color = context.getColor(if (isOn) R.color.beige else R.color.raised)
        canvas.drawRoundRect(rect, height / 2f, height / 2f, paint)
        if (!isOn) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = d
            paint.color = context.getColor(R.color.border_strong)
            canvas.drawRoundRect(rect, height / 2f, height / 2f, paint)
            paint.style = Paint.Style.FILL
        }
        val r = 12 * d
        val cx = if (isOn) width - 4 * d - r else 4 * d + r
        paint.color = context.getColor(if (isOn) R.color.bg else R.color.text_dim)
        canvas.drawCircle(cx, height / 2f, r, paint)
    }
}

/** Shows album art, or the music-note placeholder when there is none. */
fun ImageView.showArt(art: android.graphics.Bitmap?, placeholderPadding: Int) {
    if (art != null) {
        setPadding(0, 0, 0, 0)
        imageTintList = null
        scaleType = ImageView.ScaleType.CENTER_CROP
        setImageBitmap(art)
    } else {
        setPadding(placeholderPadding, placeholderPadding, placeholderPadding, placeholderPadding)
        imageTintList = context.getColorStateList(R.color.border_strong)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setImageResource(R.drawable.ln_music)
    }
}

fun MediaMetadata?.art(): android.graphics.Bitmap? =
    this?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
        ?: this?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        ?: this?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

fun MediaMetadata?.title(): CharSequence? =
    this?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: this?.description?.title

fun MediaMetadata?.artist(): CharSequence? =
    this?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: this?.description?.subtitle

fun MediaController?.isPlaying() = this?.playbackState?.state == PlaybackState.STATE_PLAYING

/**
 * The small player on the map, navigation and music screens
 * (layout/mini_player.xml). Follows whatever is playing, like the home screen.
 */
class MiniPlayer(private val activity: Activity, root: View, private val onChange: () -> Unit = {}) {
    private val art: ImageView = root.findViewById(R.id.mp_art)
    private val title: TextView = root.findViewById(R.id.mp_title)
    private val artist: TextView = root.findViewById(R.id.mp_artist)
    private val play: ImageView = root.findViewById(R.id.mp_play)
    private val nowPlaying = NowPlaying(activity) { render(it) }

    init {
        root.findViewById<View>(R.id.mp_prev).setOnClickListener { nowPlaying.controller?.transportControls?.skipToPrevious() }
        root.findViewById<View>(R.id.mp_next)?.setOnClickListener { nowPlaying.controller?.transportControls?.skipToNext() }
        play.setOnClickListener {
            if (nowPlaying.controller == null) MusicLibrary.resumeLast(activity, Prefs(activity)) else nowPlaying.togglePlay()
        }
    }

    fun start() { if (!nowPlaying.start()) render(null) }
    fun stop() = nowPlaying.stop()

    private fun render(c: MediaController?) {
        val md = c?.metadata
        val prefs = Prefs(activity)
        title.text = md.title() ?: prefs.lastTitle ?: "Nothing playing"
        artist.text = md.artist() ?: prefs.lastArtist ?: ""
        art.showArt(md.art(), (14 * activity.resources.displayMetrics.density).toInt())
        play.setImageResource(if (c.isPlaying()) R.drawable.ic_pause else R.drawable.ic_play)
        onChange()
    }
}

/** Ensures a view group never steals touches meant for the map below it. */
fun ViewGroup.passTouchesThrough() { isClickable = false; isFocusable = false }
