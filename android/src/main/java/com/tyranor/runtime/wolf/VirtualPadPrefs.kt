package com.tyranor.runtime.wolf

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

internal class VirtualPadPrefs(private val context: Context) {
    companion object {
        private const val PREFS_NAME = "virtual-pad"
        private const val KEY_OPACITY = "opacity"
        private const val KEY_SIZE = "size"
        private const val KEY_POSITION = "position"
        private const val KEY_VIBRATION = "vibration"
        private const val KEY_PIXEL_SHARP = "pixelSharp"
        private const val KEY_FILL_SCREEN = "fillScreen"
        private const val KEY_SHOW_FPS = "showFps"
        private const val KEY_SWAP_GAMEPAD_AB = "swapGamepadAB"

        const val MIN_OPACITY = 30
        const val MAX_OPACITY = 100
        const val DEFAULT_OPACITY = 100

        const val MIN_SIZE = 75
        const val MAX_SIZE = 115
        const val DEFAULT_SIZE = 100

        const val MIN_POSITION = 0
        const val MAX_POSITION = 100
        const val DEFAULT_POSITION = 60

        const val DEFAULT_VIBRATION = true
        const val DEFAULT_PIXEL_SHARP = true
        const val DEFAULT_FILL_SCREEN = false
        const val DEFAULT_SHOW_FPS = false
        const val DEFAULT_SWAP_GAMEPAD_AB = false

        private const val DIALOG_BG_TOP = 0xf4101e2b.toInt()
        private const val DIALOG_BG_BOTTOM = 0xf40b1621.toInt()
        private const val DIALOG_BORDER = 0xff2f6573.toInt()
        private const val CARD_BG = 0xff162939.toInt()
        private const val CARD_BORDER = 0xff26445a.toInt()
        private const val MINT = 0xff5ef2c8.toInt()
        private const val MINT_DARK = 0xff0a1822.toInt()
        private const val LABEL_INK = 0xffeaf4fa.toInt()
        private const val MUTED_INK = 0xff86a5bc.toInt()
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var opacity: Int = prefs.getInt(KEY_OPACITY, DEFAULT_OPACITY).coerceIn(MIN_OPACITY, MAX_OPACITY)
        private set

    var size: Int = prefs.getInt(KEY_SIZE, DEFAULT_SIZE).coerceIn(MIN_SIZE, MAX_SIZE)
        private set

    var position: Int = prefs.getInt(KEY_POSITION, DEFAULT_POSITION).coerceIn(MIN_POSITION, MAX_POSITION)
        private set

    var vibration: Boolean = prefs.getBoolean(KEY_VIBRATION, DEFAULT_VIBRATION)
        private set

    var pixelSharp: Boolean = prefs.getBoolean(KEY_PIXEL_SHARP, DEFAULT_PIXEL_SHARP)
        private set

    var fillScreen: Boolean = prefs.getBoolean(KEY_FILL_SCREEN, DEFAULT_FILL_SCREEN)
        private set

    var showFps: Boolean = prefs.getBoolean(KEY_SHOW_FPS, DEFAULT_SHOW_FPS)
        private set

    var swapGamepadAB: Boolean = prefs.getBoolean(KEY_SWAP_GAMEPAD_AB, DEFAULT_SWAP_GAMEPAD_AB)
        private set

    val opacityAlpha: Float
        get() = opacity.coerceIn(MIN_OPACITY, MAX_OPACITY) / 100f

    @SuppressLint("SetTextI18n", "UseSwitchCompatOrMaterialCode")
    fun dialog(
        fastForwardEnabled: Boolean,
        fastForwardAvailable: Boolean,
        onFastForwardToggle: (Boolean) -> Unit,
        quickSaveAvailable: Boolean = false,
        hasQuickSave: Boolean = false,
        onQuickSave: () -> Boolean = { false },
        onQuickLoad: () -> Boolean = { false },
        onChange: () -> Unit
    ): AlertDialog {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        val stroke = dp(1).coerceAtLeast(1)

        fun cardBg(fill: Int = CARD_BG, border: Int = CARD_BORDER, radiusDp: Int = 12): GradientDrawable =
            GradientDrawable().apply {
                setColor(fill)
                setStroke(stroke, border)
                cornerRadius = radiusDp * d
            }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(14))
        }

        // Custom Styled Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), dp(12))
        }
        val titleView = TextView(context).apply {
            text = context.getString(R.string.pad_settings)
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        val tagView = TextView(context).apply {
            text = "WOLF"
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(MINT_DARK)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply {
                setColor(MINT)
                cornerRadius = 99 * d
            }
        }
        header.addView(titleView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(tagView)
        root.addView(header)

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun sectionCard(sectionTitle: String): LinearLayout {
            TextView(context).apply {
                text = sectionTitle
                textSize = 11f
                setTypeface(typeface, Typeface.BOLD)
                letterSpacing = 0.06f
                setTextColor(MINT)
                setPadding(dp(4), dp(2), 0, dp(6))
                content.addView(this)
            }
            return LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = cardBg()
                content.addView(
                    this,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(10) }
                )
            }
        }

        var dialogRef: AlertDialog? = null
        if (quickSaveAvailable) {
            val saveCard = sectionCard("✦ 即时存读档")
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            fun actionButton(label: String, enabled: Boolean, primary: Boolean): Button = Button(context).apply {
                text = label
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                isAllCaps = false
                isEnabled = enabled
                minHeight = dp(38)
                minimumHeight = dp(38)
                setTextColor(
                    when {
                        !enabled -> MUTED_INK
                        primary -> MINT_DARK
                        else -> LABEL_INK
                    }
                )
                background = when {
                    primary -> GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(0xff5ef2c8.toInt(), 0xff42ccb0.toInt())
                    ).apply { cornerRadius = 10 * d }
                    enabled -> cardBg(0xff203b4f.toInt(), 0xff3b7884.toInt(), 10)
                    else -> cardBg(0xff132330.toInt(), 0xff22384a.toInt(), 10)
                }
            }
            val saveBtn = actionButton("● 即时存档", enabled = true, primary = true)
            val loadBtn = actionButton("↺ 即时读档", enabled = hasQuickSave, primary = false)
            saveBtn.setOnClickListener {
                val ok = onQuickSave()
                if (ok) {
                    loadBtn.isEnabled = true
                    loadBtn.setTextColor(LABEL_INK)
                    loadBtn.background = cardBg(0xff203b4f.toInt(), 0xff3b7884.toInt(), 10)
                }
                Toast.makeText(
                    context,
                    if (ok) "已保存即时存档" else "即时存档失败",
                    Toast.LENGTH_SHORT
                ).show()
            }
            loadBtn.setOnClickListener {
                val ok = onQuickLoad()
                Toast.makeText(
                    context,
                    if (ok) "已读取即时存档" else "读取即时存档失败",
                    Toast.LENGTH_SHORT
                ).show()
                if (ok) dialogRef?.dismiss()
            }
            row.addView(saveBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(5)
            })
            row.addView(loadBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(5)
            })
            saveCard.addView(row)
        }

        val displayCard = sectionCard("✦ 画面与控制")
        val thumbTint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(MINT, 0xff8ea7bc.toInt())
        )
        val trackTint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(0xff266c63.toInt(), 0xff253b4d.toInt())
        )

        fun toggleRow(
            parent: LinearLayout,
            label: String,
            checked: Boolean,
            enabled: Boolean = true,
            onToggle: (Boolean) -> Unit
        ): Switch {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            val tv = TextView(context).apply {
                text = label
                textSize = 14f
                setTextColor(if (enabled) LABEL_INK else MUTED_INK)
            }
            val sw = Switch(context).apply {
                isEnabled = enabled
                isChecked = enabled && checked
                thumbTintList = thumbTint
                trackTintList = trackTint
                setOnCheckedChangeListener { _, isOn ->
                    onToggle(isOn)
                    onChange()
                }
            }
            row.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(sw)
            row.setOnClickListener { if (enabled) sw.toggle() }
            parent.addView(row)
            return sw
        }

        val fastForwardCheck = toggleRow(displayCard, "快进 2×", fastForwardEnabled, fastForwardAvailable) { enabled ->
            onFastForwardToggle(enabled)
        }
        val pixelSharpCheck = toggleRow(displayCard, "像素锐化（临近采样）", pixelSharp) { enabled ->
            pixelSharp = enabled
        }
        val fillScreenCheck = toggleRow(displayCard, "铺满画面（忽略原比例）", fillScreen) { enabled ->
            fillScreen = enabled
        }
        val showFpsCheck = toggleRow(displayCard, "显示 FPS", showFps) { enabled ->
            showFps = enabled
        }
        val swapGamepadABCheck = toggleRow(displayCard, "手柄交换 A / B", swapGamepadAB) { enabled ->
            swapGamepadAB = enabled
        }
        val hapticsCheck = toggleRow(displayCard, context.getString(R.string.pad_vibration), vibration) { enabled ->
            vibration = enabled
        }

        val padCard = sectionCard("✦ 虚拟按键布局")
        val mintTint = ColorStateList.valueOf(MINT)
        fun slider(
            labelTitle: String,
            low: Int,
            high: Int,
            value: Int,
            change: (Int) -> Unit
        ): SeekBar {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, 0)
            }
            val title = TextView(context).apply {
                text = labelTitle
                textSize = 13f
                setTextColor(LABEL_INK)
            }
            val pill = TextView(context).apply {
                textSize = 11f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setTextColor(MINT)
                setPadding(dp(8), dp(2), dp(8), dp(2))
                background = cardBg(0xff102230.toInt(), 0xff2b5968.toInt(), 99)
            }
            row.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(pill)
            padCard.addView(row)
            return SeekBar(context).apply {
                min = low
                max = high
                minimumHeight = dp(38)
                progressTintList = mintTint
                thumbTintList = mintTint
                progress = value.coerceIn(low, high)
                pill.text = "$progress%"
                contentDescription = "$labelTitle $progress%"
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onStartTrackingTouch(bar: SeekBar) = Unit
                    override fun onStopTrackingTouch(bar: SeekBar) = Unit
                    override fun onProgressChanged(bar: SeekBar, current: Int, user: Boolean) {
                        val clamped = current.coerceIn(low, high)
                        pill.text = "$clamped%"
                        bar.contentDescription = "$labelTitle $clamped%"
                        change(clamped)
                        onChange()
                    }
                })
                padCard.addView(this)
            }
        }

        val alphaBar = slider("按键透明度", MIN_OPACITY, MAX_OPACITY, opacity) { opacity = it }
        val zoomBar = slider("按键大小", MIN_SIZE, MAX_SIZE, size) { size = it }
        val verticalBar = slider("按键位置（高 → 低）", MIN_POSITION, MAX_POSITION, position) { position = it }

        root.addView(
            ScrollView(context).apply { addView(content) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        // Custom Bottom Action Row
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10), 0, 0)
        }
        val resetBtn = Button(context).apply {
            text = context.getString(R.string.pad_reset)
            textSize = 13f
            isAllCaps = false
            minHeight = dp(38)
            minimumHeight = dp(38)
            setPadding(dp(16), dp(6), dp(16), dp(6))
            setTextColor(MUTED_INK)
            background = cardBg(0xff142534.toInt(), 0xff29445a.toInt(), 10)
            setOnClickListener {
                if (fastForwardAvailable) fastForwardCheck.isChecked = false
                pixelSharpCheck.isChecked = DEFAULT_PIXEL_SHARP
                fillScreenCheck.isChecked = DEFAULT_FILL_SCREEN
                showFpsCheck.isChecked = DEFAULT_SHOW_FPS
                swapGamepadABCheck.isChecked = DEFAULT_SWAP_GAMEPAD_AB
                alphaBar.progress = DEFAULT_OPACITY
                zoomBar.progress = DEFAULT_SIZE
                verticalBar.progress = DEFAULT_POSITION
                hapticsCheck.isChecked = DEFAULT_VIBRATION
            }
        }
        val okBtn = Button(context).apply {
            text = context.getString(android.R.string.ok)
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            isAllCaps = false
            minHeight = dp(38)
            minimumHeight = dp(38)
            setPadding(dp(22), dp(6), dp(22), dp(6))
            setTextColor(MINT_DARK)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff5ef2c8.toInt(), 0xff42ccb0.toInt())
            ).apply { cornerRadius = 10 * d }
            setOnClickListener { dialogRef?.dismiss() }
        }
        footer.addView(resetBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(10)
        })
        footer.addView(okBtn)
        root.addView(footer)

        val dialog = AlertDialog.Builder(context)
            .setView(root)
            .create()
        dialogRef = dialog
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(
                GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(DIALOG_BG_TOP, DIALOG_BG_BOTTOM)
                ).apply {
                    cornerRadius = 18 * d
                    setStroke(stroke, DIALOG_BORDER)
                }
            )
        }
        return dialog
    }

    fun save() {
        prefs.edit()
            .putInt(KEY_OPACITY, opacity)
            .putInt(KEY_SIZE, size)
            .putInt(KEY_POSITION, position)
            .putBoolean(KEY_VIBRATION, vibration)
            .putBoolean(KEY_PIXEL_SHARP, pixelSharp)
            .putBoolean(KEY_FILL_SCREEN, fillScreen)
            .putBoolean(KEY_SHOW_FPS, showFps)
            .putBoolean(KEY_SWAP_GAMEPAD_AB, swapGamepadAB)
            .apply()
    }
}
