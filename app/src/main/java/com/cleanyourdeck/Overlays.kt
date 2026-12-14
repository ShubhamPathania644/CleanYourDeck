package com.cleanyourdeck

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Settings and Home/Work panels. They are drawn inside the screen's 1280 x 720 canvas
 * (not as system dialogs), so they scale with the design on every head unit.
 */
object Overlays {

    /** The 1280 x 720 frame inside a screen's DesignCanvas. */
    fun canvasOf(activity: Activity): FrameLayout =
        (activity.findViewById<ViewGroup>(R.id.root)).getChildAt(0) as FrameLayout

    private fun add(activity: Activity, layout: Int): View {
        val container = canvasOf(activity)
        val v = LayoutInflater.from(activity).inflate(layout, container, false)
        container.addView(v)
        return v
    }

    private fun remove(activity: Activity, v: View) {
        activity.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
        (v.parent as? ViewGroup)?.removeView(v)
    }

    fun showSettings(activity: Activity, onSaved: () -> Unit = {}) {
        val prefs = Prefs(activity)
        val v = add(activity, R.layout.overlay_settings)

        fun row(id: Int, label: String, value: Boolean): Toggle {
            val r = v.findViewById<View>(id)
            r.findViewById<TextView>(R.id.row_label).text = label
            val t = r.findViewById<Toggle>(R.id.row_toggle)
            t.isOn = value
            r.setOnClickListener { t.isOn = !t.isOn }
            return t
        }
        val maps = row(R.id.row_maps, "Open Google Maps when the car starts", prefs.mapsOnStart)
        val tolls = row(R.id.row_tolls, "Avoid tolls on Home / Work routes", prefs.avoidTolls)
        val resume = row(R.id.row_resume, "Resume USB music when the car starts", prefs.resumeMusicOnStart)

        val close = { remove(activity, v) }
        v.setOnClickListener { close() }                       // tap outside the panel
        v.findViewById<View>(R.id.set_close).setOnClickListener { close() }
        v.findViewById<View>(R.id.set_cancel).setOnClickListener { close() }
        v.findViewById<View>(R.id.set_places).setOnClickListener { showPlaces(activity) }
        v.findViewById<View>(R.id.set_save).setOnClickListener {
            prefs.mapsOnStart = maps.isOn
            prefs.avoidTolls = tolls.isOn
            prefs.resumeMusicOnStart = resume.isOn
            close()
            onSaved()
        }
    }

    fun showPlaces(activity: Activity, onSaved: () -> Unit = {}) {
        val prefs = Prefs(activity)
        val v = add(activity, R.layout.overlay_places)
        val home = v.findViewById<EditText>(R.id.place_home).apply { setText(prefs.home) }
        val work = v.findViewById<EditText>(R.id.place_work).apply { setText(prefs.work) }
        val close = { remove(activity, v) }
        v.setOnClickListener { close() }
        v.findViewById<View>(R.id.places_cancel).setOnClickListener { close() }
        v.findViewById<View>(R.id.places_save).setOnClickListener {
            prefs.home = home.text.toString().trim()
            prefs.work = work.text.toString().trim()
            close()
            onSaved()
        }
    }
}
