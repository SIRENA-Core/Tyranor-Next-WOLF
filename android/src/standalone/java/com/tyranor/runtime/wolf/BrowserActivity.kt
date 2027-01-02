package com.tyranor.runtime.wolf

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors

class BrowserActivity : Activity() {
    private val root by lazy { Environment.getExternalStorageDirectory().canonicalFile }
    private val worker = Executors.newSingleThreadExecutor()
    private val recentStore by lazy { RecentGamesStore(this) }
    private var turn = 0
    private var backupBusy = false
    private lateinit var folder: File
    private lateinit var heading: TextView
    private lateinit var info: TextView
    private lateinit var action: Button
    private lateinit var list: ListView
    private lateinit var up: Button
    private lateinit var recentSection: LinearLayout
    private lateinit var recentRow: LinearLayout
    private lateinit var exportSavesButton: Button
    private lateinit var importSavesButton: Button
    private lateinit var clearCacheButton: Button
    private lateinit var pcSavControls: LinearLayout
    private lateinit var exportSavButton: Button
    private lateinit var importSavButton: Button
    private var cachedStats: CacheStats = CacheStats(0L, 0)
    private var pendingSavGameDir: File? = null
    private var pendingExportSlot: GameSaveSlot? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        folder = state?.getString("dir")?.let { File(it) } ?: File(root, "Games/WOLF")
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        val pad = dp(18)
        val gap = dp(10)
        val stroke = dp(1).coerceAtLeast(1)

        fun roundedBg(fill: Int, border: Int, radiusDp: Int, fillEnd: Int? = null): GradientDrawable =
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                if (fillEnd != null) intArrayOf(fill, fillEnd) else intArrayOf(fill, fill)
            ).apply {
                cornerRadius = radiusDp * density
                if (border != Color.TRANSPARENT) setStroke(stroke, border)
            }

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(9, 19, 28), Color.rgb(15, 31, 45), Color.rgb(11, 22, 34))
            )
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, bars.bottom + dp(8))
                insets
            }
        }

        // Top Brand + Quick Tools Header Card
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = roundedBg(Color.rgb(18, 37, 54), Color.rgb(42, 86, 108), 16, Color.rgb(14, 29, 44))
        }
        page.addView(
            heroCard,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = gap
            }
        )

        val crest = TextView(this).apply {
            text = "W"
            textSize = 20f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(9, 19, 28))
            background = roundedBg(Color.rgb(94, 242, 200), Color.rgb(164, 255, 228), 12, Color.rgb(66, 206, 178))
        }
        heroCard.addView(crest, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) })

        val brandCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val brandTitle = TextView(this).apply {
            text = "WOLF RPG"
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            letterSpacing = 0.06f
        }
        val brandVersion = TextView(this).apply {
            text = "RUNTIME · ${BuildConfig.VERSION_NAME}"
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#6EEBC9"))
        }
        brandCol.addView(brandTitle)
        brandCol.addView(brandVersion)
        heroCard.addView(brandCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        fun toolChip(textRes: Int, accentBorder: Boolean = false, onClick: () -> Unit): Button = Button(this).apply {
            text = getString(textRes)
            textSize = 12f
            isAllCaps = false
            minHeight = dp(34)
            minimumHeight = dp(34)
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setTextColor(Color.parseColor("#E6F4FA"))
            background = roundedBg(
                Color.rgb(24, 48, 70),
                if (accentBorder) Color.rgb(84, 170, 152) else Color.rgb(46, 78, 106),
                20
            )
            setOnClickListener { onClick() }
        }

        val toolsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        exportSavesButton = toolChip(R.string.export_saves) { beginExportSaves() }
        importSavesButton = toolChip(R.string.import_saves) { beginImportSaves() }
        clearCacheButton = Button(this).apply {
            text = getString(R.string.clear_cache_with_size, CacheManager.formatBytes(0L))
            textSize = 12f
            isAllCaps = false
            minHeight = dp(34)
            minimumHeight = dp(34)
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setTextColor(Color.parseColor("#F5D393"))
            background = roundedBg(Color.rgb(42, 36, 26), Color.rgb(122, 96, 52), 20)
            setOnClickListener { beginClearCache() }
        }
        toolsRow.addView(exportSavesButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        toolsRow.addView(importSavesButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        toolsRow.addView(clearCacheButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val toolsScroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(toolsRow)
        }
        heroCard.addView(toolsScroller)

        // Recent Games Shelf
        recentSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, 0, 0, gap)
        }
        page.addView(recentSection)

        TextView(this).apply {
            text = "✦  ${getString(R.string.recent_games)}"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            letterSpacing = 0.05f
            setTextColor(Color.parseColor("#6EEBC9"))
            setPadding(dp(2), 0, 0, dp(6))
            recentSection.addView(this)
        }
        recentRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        recentSection.addView(
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(recentRow)
            }
        )

        // Current Directory / Game Ready Card
        val dirCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = roundedBg(Color.rgb(16, 33, 49), Color.rgb(36, 68, 92), 14)
        }
        page.addView(
            dirCard,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = gap
            }
        )

        val dirTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dirMeta = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        heading = TextView(this).apply {
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
        }
        info = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#9CB8CE"))
            setPadding(0, dp(2), 0, 0)
        }
        dirMeta.addView(heading)
        dirMeta.addView(info)
        dirTop.addView(dirMeta, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })

        up = Button(this).apply {
            text = "↑ ${getString(R.string.parent_folder)}"
            textSize = 13f
            isAllCaps = false
            minHeight = dp(38)
            minimumHeight = dp(38)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            setTextColor(Color.parseColor("#DCEBF6"))
            background = roundedBg(Color.rgb(28, 52, 74), Color.rgb(52, 86, 114), 10)
            setOnClickListener { show(folder.parentFile ?: root) }
            dirTop.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(8)
            })
        }
        action = Button(this).apply {
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            isAllCaps = false
            minHeight = dp(38)
            minimumHeight = dp(38)
            setPadding(dp(18), dp(6), dp(18), dp(6))
            setTextColor(Color.rgb(9, 22, 32))
            background = roundedBg(Color.rgb(94, 242, 200), Color.rgb(162, 255, 226), 10, Color.rgb(68, 212, 182))
            dirTop.addView(this)
        }
        dirCard.addView(dirTop)

        pcSavControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(10), 0, 0)
        }
        dirCard.addView(pcSavControls)
        exportSavButton = toolChip(R.string.export_pc_sav, accentBorder = true) { beginExportNativeSav() }
        importSavButton = toolChip(R.string.import_pc_sav, accentBorder = true) { beginImportNativeSav() }
        pcSavControls.addView(
            exportSavButton,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        )
        pcSavControls.addView(
            importSavButton,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) }
        )

        list = ListView(this).apply {
            divider = null
            dividerHeight = dp(6)
            clipToPadding = false
            setPadding(0, 0, 0, dp(8))
        }
        page.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(page)
    }

    override fun onResume() {
        super.onResume()
        refreshCacheStats()
        show(folder)
    }

    private fun show(target: File) {
        val id = ++turn
        up.visibility = View.GONE
        action.visibility = View.GONE
        pcSavControls.visibility = View.GONE
        list.adapter = null
        if (!Environment.isExternalStorageManager()) {
            recentSection.visibility = View.GONE
            heading.text = getString(R.string.open_local)
            info.text = getString(R.string.grant_rationale)
            action.visibility = View.VISIBLE
            action.text = getString(R.string.grant_access)
            action.setOnClickListener {
                val settings = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + packageName)
                )
                try {
                    startActivity(settings)
                } catch (_: ActivityNotFoundException) {
                    info.text = getString(R.string.grant_manually)
                }
            }
            return
        }
        heading.text = getString(R.string.reading)
        info.text = ""
        worker.execute {
            val recent = recentStore.loadExisting()
            val dir = runCatching { target.canonicalFile }.getOrNull()
                ?.takeIf { it.toPath().startsWith(root.toPath()) && it.isDirectory } ?: root
            val playable = try { hasWolfData(dir) } catch (_: java.io.IOException) { false }
            val children = dir.listFiles()?.filter { !it.isHidden && it.isDirectory }
                ?.sortedBy { it.name.lowercase() }.orEmpty()
            val childPlayable = children.map { child ->
                try { hasWolfData(child) } catch (_: java.io.IOException) { false }
            }
            runOnUiThread {
                if (turn != id || isFinishing || isDestroyed) return@runOnUiThread
                renderRecentGames(recent)
                folder = dir
                heading.text = if (dir == root) getString(R.string.internal_storage) else dir.relativeTo(root).path
                up.visibility = if (dir == root) View.GONE else View.VISIBLE
                info.text = when {
                    playable -> getString(R.string.found_data)
                    children.isEmpty() -> getString(R.string.empty_dir)
                    else -> getString(R.string.select_dir)
                }
                action.visibility = View.VISIBLE
                action.text = if (playable) "▶  ${getString(R.string.start_game)}" else getString(R.string.refresh_folder)
                action.setOnClickListener {
                    if (playable) {
                        launchGame(dir)
                    } else {
                        show(dir)
                    }
                }
                pcSavControls.visibility = if (playable) View.VISIBLE else View.GONE
                val d = resources.displayMetrics.density
                list.adapter = object : BaseAdapter() {
                    override fun getCount(): Int = children.size
                    override fun getItem(position: Int): File = children[position]
                    override fun getItemId(position: Int): Long = position.toLong()
                    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                        val isGame = childPlayable.getOrElse(position) { false }
                        val row = LinearLayout(this@BrowserActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding((14 * d).toInt(), (11 * d).toInt(), (14 * d).toInt(), (11 * d).toInt())
                            background = GradientDrawable().apply {
                                setColor(if (isGame) Color.rgb(20, 44, 58) else Color.rgb(16, 30, 44))
                                setStroke(
                                    (1 * d).toInt().coerceAtLeast(1),
                                    if (isGame) Color.rgb(58, 148, 132) else Color.rgb(32, 54, 74)
                                )
                                cornerRadius = 11 * d
                            }
                        }
                        val nameView = TextView(this@BrowserActivity).apply {
                            text = children[position].name
                            textSize = 15f
                            setTypeface(typeface, if (isGame) Typeface.BOLD else Typeface.NORMAL)
                            setTextColor(if (isGame) Color.WHITE else Color.parseColor("#D4E4F0"))
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        }
                        row.addView(nameView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                        val badge = TextView(this@BrowserActivity).apply {
                            text = if (isGame) "▶ WOLF" else "›"
                            textSize = if (isGame) 11f else 18f
                            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                            setTextColor(if (isGame) Color.rgb(9, 22, 32) else Color.parseColor("#6D8AA4"))
                            if (isGame) {
                                setPadding((8 * d).toInt(), (3 * d).toInt(), (8 * d).toInt(), (3 * d).toInt())
                                background = GradientDrawable().apply {
                                    setColor(Color.rgb(94, 242, 200))
                                    cornerRadius = 99 * d
                                }
                            }
                        }
                        row.addView(badge)
                        return row
                    }
                }
                list.setOnItemClickListener { _, _, index, _ -> children.getOrNull(index)?.let { show(it) } }
            }
        }
    }

    private fun renderRecentGames(entries: List<RecentGame>) {
        recentRow.removeAllViews()
        if (entries.isEmpty()) {
            recentSection.visibility = View.GONE
            return
        }
        recentSection.visibility = View.VISIBLE
        val density = resources.displayMetrics.density
        val padH = (12 * density).toInt()
        val padV = (8 * density).toInt()
        val margin = (8 * density).toInt()
        val minW = (132 * density).toInt()
        val maxW = (220 * density).toInt()
        val stroke = (1 * density).toInt().coerceAtLeast(1)

        for ((index, entry) in entries.withIndex()) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumWidth = minW
                setPadding(padH, padV, padH, padV)
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(Color.rgb(22, 46, 66), Color.rgb(16, 33, 50))
                ).apply {
                    setStroke(stroke, Color.rgb(58, 134, 128))
                    cornerRadius = 12 * density
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { launchRecentGame(entry) }
            }
            val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val title = TextView(this).apply {
                text = entry.name
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = maxW
            }
            val rootPrefix = root.path.trimEnd(File.separatorChar) + File.separatorChar
            val relPath = when {
                entry.path == root.path -> getString(R.string.internal_storage)
                entry.path.startsWith(rootPrefix) -> entry.path.removePrefix(rootPrefix)
                else -> entry.path
            }
            val subtitle = TextView(this).apply {
                text = relPath
                textSize = 11f
                setTextColor(Color.parseColor("#8FB4CE"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.START
                maxWidth = maxW
            }
            textCol.addView(title)
            textCol.addView(subtitle)
            card.addView(textCol, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = (10 * density).toInt()
            })
            val playDot = TextView(this).apply {
                text = "▶"
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(9, 22, 32))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(94, 242, 200))
                    cornerRadius = 99 * density
                }
            }
            val dotSize = (24 * density).toInt()
            card.addView(playDot, LinearLayout.LayoutParams(dotSize, dotSize))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (index < entries.lastIndex) marginEnd = margin
            }
            recentRow.addView(card, lp)
        }
    }

    private fun launchRecentGame(entry: RecentGame) {
        val dir = File(entry.path)
        worker.execute {
            val playable = try {
                dir.isDirectory && hasWolfData(dir)
            } catch (_: java.io.IOException) {
                false
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (playable) {
                    launchGame(dir, entry.name)
                } else {
                    Toast.makeText(this, getString(R.string.recent_game_missing), Toast.LENGTH_SHORT).show()
                    show(folder)
                }
            }
        }
    }

    private fun launchGame(dir: File, displayName: String? = null) {
        recentStore.record(dir, displayName)
        startActivity(
            Intent(this, LaunchActivity::class.java)
                .putExtra("com.tyranor.runtime.extra.FOLDER_PATH", dir.path)
                .putExtra("com.tyranor.runtime.extra.PROTOCOL_VERSION", 1)
        )
    }

    private fun setBackupBusy(busy: Boolean) {
        backupBusy = busy
        exportSavesButton.isEnabled = !busy
        importSavesButton.isEnabled = !busy
        clearCacheButton.isEnabled = !busy
        exportSavButton.isEnabled = !busy
        importSavButton.isEnabled = !busy
    }

    private fun refreshCacheStats() {
        worker.execute {
            val stats = CacheManager.inspect(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                cachedStats = stats
                clearCacheButton.text = getString(
                    R.string.clear_cache_with_size,
                    CacheManager.formatBytes(stats.bytes)
                )
            }
        }
    }

    private fun beginClearCache() {
        if (backupBusy) return
        if (cachedStats.bytes <= 0L && cachedStats.entries == 0) {
            Toast.makeText(this, getString(R.string.clear_cache_empty), Toast.LENGTH_SHORT).show()
            return
        }
        val sizeText = CacheManager.formatBytes(cachedStats.bytes)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.clear_cache_confirm_title)
            .setMessage(getString(R.string.clear_cache_confirm_message, sizeText))
            .setPositiveButton(R.string.clear_cache_confirm_action) { _, _ -> performClearCache() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun performClearCache() {
        if (backupBusy) return
        setBackupBusy(true)
        worker.execute {
            val freed = CacheManager.clear(this)
            val updated = CacheManager.inspect(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                setBackupBusy(false)
                cachedStats = updated
                clearCacheButton.text = getString(
                    R.string.clear_cache_with_size,
                    CacheManager.formatBytes(updated.bytes)
                )
                val message = if (freed > 0L) {
                    getString(R.string.clear_cache_success, CacheManager.formatBytes(freed))
                } else {
                    getString(R.string.clear_cache_empty)
                }
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun beginExportSaves() {
        if (backupBusy) return
        setBackupBusy(true)
        worker.execute {
            val hasSaves = SaveBackupManager.hasExportableSaves(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                setBackupBusy(false)
                if (!hasSaves) {
                    Toast.makeText(this, getString(R.string.export_saves_empty), Toast.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/zip"
                    putExtra(Intent.EXTRA_TITLE, SaveBackupManager.defaultBackupFileName())
                }
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, REQUEST_EXPORT_SAVES)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(this, getString(R.string.saf_unavailable), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun beginImportSaves() {
        if (backupBusy) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
            )
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_IMPORT_SAVES)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, getString(R.string.saf_unavailable), Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQUEST_EXPORT_SAVES -> performExportSaves(uri)
            REQUEST_IMPORT_SAVES -> performImportSaves(uri)
            REQUEST_EXPORT_SAV -> performExportNativeSav(uri)
            REQUEST_IMPORT_SAV -> promptImportNativeSavSlot(uri)
        }
    }

    private fun beginExportNativeSav() {
        if (backupBusy) return
        val gameDir = folder
        setBackupBusy(true)
        worker.execute {
            val slots = SaveBackupManager.listGameSaveSlots(this, gameDir)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                setBackupBusy(false)
                if (slots.isEmpty()) {
                    Toast.makeText(this, getString(R.string.export_pc_sav_empty), Toast.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                val labels = slots.map { it.displayName }.toTypedArray()
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(R.string.export_pc_sav_pick_slot)
                    .setItems(labels) { _, which ->
                        val chosen = slots.getOrNull(which) ?: return@setItems
                        pendingSavGameDir = gameDir
                        pendingExportSlot = chosen
                        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "application/octet-stream"
                            putExtra(Intent.EXTRA_TITLE, chosen.displayName)
                        }
                        try {
                            @Suppress("DEPRECATION")
                            startActivityForResult(intent, REQUEST_EXPORT_SAV)
                        } catch (_: ActivityNotFoundException) {
                            pendingSavGameDir = null
                            pendingExportSlot = null
                            Toast.makeText(this, getString(R.string.saf_unavailable), Toast.LENGTH_SHORT).show()
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    private fun beginImportNativeSav() {
        if (backupBusy) return
        pendingSavGameDir = folder
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_IMPORT_SAV)
        } catch (_: ActivityNotFoundException) {
            pendingSavGameDir = null
            Toast.makeText(this, getString(R.string.saf_unavailable), Toast.LENGTH_SHORT).show()
        }
    }

    private fun performExportNativeSav(uri: Uri) {
        val gameDir = pendingSavGameDir ?: folder
        val slot = pendingExportSlot ?: return
        pendingSavGameDir = null
        pendingExportSlot = null
        if (backupBusy) return
        setBackupBusy(true)
        worker.execute {
            val result = SaveBackupManager.exportNativeSav(this, gameDir, slot, uri)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                setBackupBusy(false)
                val message = when (result) {
                    is NativeSavExportResult.Success -> getString(R.string.export_pc_sav_success, result.displayName)
                    is NativeSavExportResult.Error -> getString(R.string.export_pc_sav_failed, result.detail)
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun promptImportNativeSavSlot(uri: Uri) {
        val gameDir = pendingSavGameDir ?: folder
        pendingSavGameDir = null
        if (backupBusy) return
        setBackupBusy(true)
        worker.execute {
            val existingKeys = SaveBackupManager.listGameSaveSlots(this, gameDir).map { it.key }.toSet()
            val docName = SaveBackupManager.resolveDocumentName(this, uri)
            val suggested = SaveBackupManager.suggestSlotIndexFromName(docName)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                setBackupBusy(false)
                val indices = ArrayList<Int>()
                if (suggested != null) indices.add(suggested)
                for (i in 1..20) {
                    if (i != suggested) indices.add(i)
                }
                if (suggested != 0) indices.add(0)

                val keys = indices.map { NativeSaveBridge.slotKeyForIndex(it) }
                val labels = keys.map { key ->
                    val name = key.substringAfterLast('/')
                    if (key in existingKeys) {
                        getString(R.string.pc_sav_slot_occupied, name)
                    } else {
                        name
                    }
                }.toTypedArray()

                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(R.string.import_pc_sav_pick_slot)
                    .setItems(labels) { _, which ->
                        val chosenKey = keys.getOrNull(which) ?: return@setItems
                        performImportNativeSav(gameDir, uri, chosenKey)
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    private fun performImportNativeSav(gameDir: File, uri: Uri, slotKey: String) {
        if (backupBusy) return
        setBackupBusy(true)
        worker.execute {
            val result = SaveBackupManager.importNativeSav(this, gameDir, uri, slotKey)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                setBackupBusy(false)
                val message = when (result) {
                    is NativeSavImportResult.Success -> getString(R.string.import_pc_sav_success, result.displayName)
                    is NativeSavImportResult.Error -> getString(R.string.import_pc_sav_failed, result.detail)
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun performExportSaves(uri: Uri) {
        if (backupBusy) return
        setBackupBusy(true)
        worker.execute {
            val result = SaveBackupManager.exportSaves(this, uri)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                setBackupBusy(false)
                val message = when (result) {
                    is SaveExportResult.Success -> getString(R.string.export_saves_success, result.count)
                    SaveExportResult.Empty -> getString(R.string.export_saves_empty)
                    is SaveExportResult.Error -> getString(R.string.export_saves_failed, result.detail)
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun performImportSaves(uri: Uri) {
        if (backupBusy) return
        setBackupBusy(true)
        worker.execute {
            val result = SaveBackupManager.importSaves(this, uri)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                setBackupBusy(false)
                val message = when (result) {
                    is SaveImportResult.Success -> getString(R.string.import_saves_success, result.count)
                    SaveImportResult.Empty -> getString(R.string.import_saves_empty)
                    SaveImportResult.UnsafeArchive -> getString(R.string.import_saves_unsafe)
                    is SaveImportResult.Error -> getString(R.string.import_saves_failed, result.detail)
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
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

    companion object {
        private const val REQUEST_EXPORT_SAVES = 1001
        private const val REQUEST_IMPORT_SAVES = 1002
        private const val REQUEST_EXPORT_SAV = 1003
        private const val REQUEST_IMPORT_SAV = 1004
    }
}
