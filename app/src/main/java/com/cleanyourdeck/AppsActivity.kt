package com.cleanyourdeck

import android.app.Activity
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView

/**
 * All apps. With EXTRA_PICK set it returns the chosen package instead of launching it
 * (used to choose the head unit's Bluetooth music app).
 */
class AppsActivity : Activity() {

    private data class App(val pkg: String, val label: String, val info: ResolveInfo)

    private val iconCache = HashMap<String, Drawable>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_apps)
        fitSystemBars(findViewById(R.id.root))
        val pick = intent.getBooleanExtra(EXTRA_PICK, false)

        if (pick) {
            findViewById<TextView>(R.id.apps_title).text = "Choose an app"
            findViewById<TextView>(R.id.apps_sub).text = "for the Bluetooth music tile."
        }
        findViewById<View>(R.id.btn_back).setOnClickListener { finish() }
        findViewById<View>(R.id.btn_settings).setOnClickListener { Overlays.showSettings(this) }

        val apps = packageManager
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { App(it.activityInfo.packageName, it.loadLabel(packageManager).toString(), it) }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }

        findViewById<GridView>(R.id.grid).apply {
            adapter = object : BaseAdapter() {
                override fun getCount() = apps.size
                override fun getItem(p: Int) = apps[p]
                override fun getItemId(p: Int) = p.toLong()
                override fun getView(p: Int, convert: View?, parent: ViewGroup): View {
                    val v = convert ?: LayoutInflater.from(this@AppsActivity).inflate(R.layout.item_app, parent, false)
                    val app = apps[p]
                    v.findViewById<ImageView>(R.id.app_icon).setImageDrawable(iconCache.getOrPut(app.pkg) { app.info.loadIcon(packageManager) })
                    v.findViewById<TextView>(R.id.app_label).text = app.label
                    return v
                }
            }
            setOnItemClickListener { _, _, pos, _ ->
                val app = apps[pos]
                if (pick) setResult(RESULT_OK, Intent().putExtra(EXTRA_PACKAGE, app.pkg))
                else packageManager.getLaunchIntentForPackage(app.pkg)?.let { startActivity(it) }
                finish()
            }
        }
    }

    companion object {
        const val EXTRA_PICK = "pick"
        const val EXTRA_PACKAGE = "package"
    }
}
