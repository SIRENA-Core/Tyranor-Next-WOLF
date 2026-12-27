package com.tyranor.runtime.wolf

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.*
import java.io.File
import java.util.concurrent.Executors

class BrowserActivity : Activity() {
    private val root by lazy { Environment.getExternalStorageDirectory().canonicalFile }
    private val worker = Executors.newSingleThreadExecutor()
    private var turn = 0
    private lateinit var folder: File
    private lateinit var heading: TextView
    private lateinit var info: TextView
    private lateinit var action: Button
    private lateinit var list: ListView
    private lateinit var up: Button

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        folder = state?.getString("dir")?.let { File(it) } ?: File(root, "Games/WOLF")
        val pad = (20 * resources.displayMetrics.density).toInt()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(14, 27, 43))
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, bars.bottom)
                insets
            }
        }
        fun label(size: Float, color: String) = TextView(this).apply {
            textSize = size
            setTextColor(Color.parseColor(color))
            setPadding(0, 0, 0, pad / 2)
            page.addView(this)
        }
        label(14f, "#62E5C9").text = getString(R.string.build_caption, BuildConfig.VERSION_NAME)
        heading = label(22f, "#FFFFFF").apply { maxLines = 2 }
        info = label(15f, "#C2D1DF")
        val controls = LinearLayout(this)
        page.addView(controls)
        up = Button(this).apply {
            text = getString(R.string.parent_folder)
            setOnClickListener { show(folder.parentFile ?: root) }
            controls.addView(this)
        }
        action = Button(this).apply {
            setTextColor(Color.rgb(14, 27, 43))
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(98, 229, 201))
            controls.addView(this, LinearLayout.LayoutParams(0, -2, 1f))
        }
        list = ListView(this)
        page.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(page)
    }

    override fun onResume() {
        super.onResume()
        show(folder)
    }

    private fun show(target: File) {
        val id = ++turn
        up.visibility = View.GONE
        action.visibility = View.GONE
        list.adapter = null
        if (!Environment.isExternalStorageManager()) {
            heading.text = getString(R.string.open_local)
            info.text = getString(R.string.grant_rationale)
            action.visibility = View.VISIBLE
            action.text = getString(R.string.grant_access)
            action.setOnClickListener {
                val settings = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + packageName))
                try {
                    startActivity(settings)
                } catch (_: android.content.ActivityNotFoundException) {
                    info.text = getString(R.string.grant_manually)
                }
            }
            return
        }
        heading.text = getString(R.string.reading)
        info.text = ""
        worker.execute {
            val dir = runCatching { target.canonicalFile }.getOrNull()
                ?.takeIf { it.toPath().startsWith(root.toPath()) && it.isDirectory } ?: root
            val playable = try { hasWolfData(dir) } catch (_: java.io.IOException) { false }
            val children = dir.listFiles()?.filter { !it.isHidden && it.isDirectory }
                ?.sortedBy { it.name.lowercase() }.orEmpty()
            runOnUiThread {
                if (turn != id || isFinishing || isDestroyed) return@runOnUiThread
                folder = dir
                heading.text = if (dir == root) getString(R.string.internal_storage) else dir.relativeTo(root).path
                up.visibility = if (dir == root) View.GONE else View.VISIBLE
                info.text = when {
                    playable -> getString(R.string.found_data)
                    children.isEmpty() -> getString(R.string.empty_dir)
                    else -> getString(R.string.select_dir)
                }
                action.visibility = View.VISIBLE
                action.text = if (playable) getString(R.string.start_game) else getString(R.string.refresh_folder)
                action.setOnClickListener {
                    if (playable) {
                        startActivity(Intent(this, LaunchActivity::class.java)
                            .putExtra("com.tyranor.runtime.extra.FOLDER_PATH", dir.path)
                            .putExtra("com.tyranor.runtime.extra.PROTOCOL_VERSION", 1))
                    } else show(dir)
                }
                list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, children.map { it.name })
                list.setOnItemClickListener { _, _, index, _ -> children.getOrNull(index)?.let { show(it) } }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("dir", folder.path)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        turn++
        worker.shutdownNow()
        super.onDestroy()
    }
}
