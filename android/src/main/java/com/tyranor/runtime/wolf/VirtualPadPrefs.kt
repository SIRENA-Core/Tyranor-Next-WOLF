package com.tyranor.runtime.wolf

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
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
        private const val KEY_FAST_FORWARD_RATE = "fastForwardRate"

        val SPEED_OPTIONS = floatArrayOf(1f, 1.5f, 2f, 3f, 4f)
        const val DEFAULT_FAST_FORWARD_RATE = 2f

        fun formatSpeed(rate: Float): String =
            if (rate == rate.toInt().toFloat()) "${rate.toInt()}×" else "${rate}×"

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

        private const val SURFACE = 0xf5181a1e.toInt()
        private const val SURFACE_BORDER = 0xff2b2e35.toInt()
        private const val BUTTON_FILL = 0xff23262c.toInt()
        private const val BUTTON_DISABLED = 0xff1c1e23.toInt()
        private const val DIVIDER = 0xff262930.toInt()
        private const val ACCENT = 0xffe8e4dc.toInt()
        private const val ACCENT_DARK = 0xff141518.toInt()
        private const val INK = 0xffeeece8.toInt()
        private const val MUTED = 0xff8b8f97.toInt()
        private const val DISABLED_INK = 0xff545861.toInt()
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

    var fastForwardRate: Float = prefs.getFloat(KEY_FAST_FORWARD_RATE, DEFAULT_FAST_FORWARD_RATE)
        .let { saved ->
            SPEED_OPTIONS.firstOrNull { opt -> opt > 1f && kotlin.math.abs(opt - saved) < 0.01f }
                ?: DEFAULT_FAST_FORWARD_RATE
        }
        private set

    val opacityAlpha: Float
        get() = opacity.coerceIn(MIN_OPACITY, MAX_OPACITY) / 100f

    @SuppressLint("SetTextI18n", "UseSwitchCompatOrMaterialCode")
    fun dialog(
        activeSpeed: Float,
        fastForwardAvailable: Boolean,
        onSpeedSelect: (Float) -> Unit,
        quickSaveAvailable: Boolean = false,
        hasQuickSave: Boolean = false,
        onQuickSave: () -> Boolean = { false },
        onQuickLoad: () -> Boolean = { false },
        onChange: () -> Unit
    ): AlertDialog {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        val stroke = dp(1).coerceAtLeast(1)

        fun flatBg(fill: Int, radiusDp: Int = 8): GradientDrawable = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radiusDp * d
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(14))
        }

        TextView(context).apply {
            text = context.getString(R.string.pad_settings)
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(INK)
            setPadding(0, 0, 0, dp(12))
            root.addView(this)
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun addDivider() {
            View(context).apply {
                setBackgroundColor(DIVIDER)
                content.addView(
                    this,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, stroke).apply {
                        topMargin = dp(8)
                        bottomMargin = dp(8)
                    }
                )
            }
        }

        var dialogRef: AlertDialog? = null
        if (quickSaveAvailable) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            fun stateButton(label: String, enabled: Boolean): Button = Button(context).apply {
                text = label
                textSize = 13f
                isAllCaps = false
                isEnabled = enabled
                minHeight = dp(38)
                minimumHeight = dp(38)
                setTextColor(if (enabled) INK else DISABLED_INK)
                background = flatBg(if (enabled) BUTTON_FILL else BUTTON_DISABLED)
            }
            val saveBtn = stateButton("即时存档", enabled = true)
            val loadBtn = stateButton("即时读档", enabled = hasQuickSave)
            saveBtn.setOnClickListener {
                val ok = onQuickSave()
                if (ok) {
                    loadBtn.isEnabled = true
                    loadBtn.setTextColor(INK)
                    loadBtn.background = flatBg(BUTTON_FILL)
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
                marginEnd = dp(4)
            })
            row.addView(loadBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(4)
            })
            content.addView(row)
            addDivider()
        }

        val thumbTint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(ACCENT, 0xff7c8088.toInt())
        )
        val trackTint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(0xff5a5d64.toInt(), 0xff2b2e35.toInt())
        )

        fun toggleRow(
            label: String,
            checked: Boolean,
            enabled: Boolean = true,
            onToggle: (Boolean) -> Unit
        ): Switch {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(5), 0, dp(5))
            }
            val tv = TextView(context).apply {
                text = label
                textSize = 14f
                setTextColor(if (enabled) INK else DISABLED_INK)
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
            content.addView(row)
            return sw
        }

        var selectedSpeed = if (fastForwardAvailable) activeSpeed else 1f
        val speedButtons = mutableListOf<Pair<Float, Button>>()
        fun refreshSpeedButtons() {
            for ((rate, btn) in speedButtons) {
                val active = fastForwardAvailable && kotlin.math.abs(selectedSpeed - rate) < 0.01f
                btn.isEnabled = fastForwardAvailable
                btn.setTextColor(
                    when {
                        !fastForwardAvailable -> DISABLED_INK
                        active -> ACCENT_DARK
                        else -> INK
                    }
                )
                btn.background = flatBg(
                    when {
                        !fastForwardAvailable -> BUTTON_DISABLED
                        active -> ACCENT
                        else -> BUTTON_FILL
                    },
                    6
                )
            }
        }
        TextView(context).apply {
            text = "游戏倍速"
            textSize = 13f
            setTextColor(if (fastForwardAvailable) INK else DISABLED_INK)
            setPadding(0, dp(2), 0, dp(6))
            content.addView(this)
        }
        val speedRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(6))
        }
        for ((index, rate) in SPEED_OPTIONS.withIndex()) {
            val btn = Button(context).apply {
                text = formatSpeed(rate)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                isAllCaps = false
                minHeight = dp(34)
                minimumHeight = dp(34)
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(4), dp(2), dp(4), dp(2))
                setOnClickListener {
                    selectedSpeed = rate
                    if (rate > 1f) fastForwardRate = rate
                    refreshSpeedButtons()
                    onSpeedSelect(rate)
                    onChange()
                }
            }
            speedButtons.add(rate to btn)
            speedRow.addView(
                btn,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index < SPEED_OPTIONS.lastIndex) marginEnd = dp(5)
                }
            )
        }
        refreshSpeedButtons()
        content.addView(speedRow)

        val pixelSharpCheck = toggleRow("像素锐化（临近采样）", pixelSharp) { enabled ->
            pixelSharp = enabled
        }
        val fillScreenCheck = toggleRow("铺满画面（忽略原比例）", fillScreen) { enabled ->
            fillScreen = enabled
        }
        val showFpsCheck = toggleRow("显示 FPS", showFps) { enabled ->
            showFps = enabled
        }
        val swapGamepadABCheck = toggleRow("手柄交换 A / B", swapGamepadAB) { enabled ->
            swapGamepadAB = enabled
        }
        val hapticsCheck = toggleRow(context.getString(R.string.pad_vibration), vibration) { enabled ->
            vibration = enabled
        }

        addDivider()

        val sliderTint = ColorStateList.valueOf(ACCENT)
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
                setTextColor(INK)
            }
            val valueView = TextView(context).apply {
                textSize = 12f
                typeface = Typeface.MONOSPACE
                setTextColor(MUTED)
            }
            row.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(valueView)
            content.addView(row)
            return SeekBar(context).apply {
                min = low
                max = high
                minimumHeight = dp(36)
                progressTintList = sliderTint
                thumbTintList = sliderTint
                progress = value.coerceIn(low, high)
                valueView.text = "$progress%"
                contentDescription = "$labelTitle $progress%"
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onStartTrackingTouch(bar: SeekBar) = Unit
                    override fun onStopTrackingTouch(bar: SeekBar) = Unit
                    override fun onProgressChanged(bar: SeekBar, current: Int, user: Boolean) {
                        val clamped = current.coerceIn(low, high)
                        valueView.text = "$clamped%"
                        bar.contentDescription = "$labelTitle $clamped%"
                        change(clamped)
                        onChange()
                    }
                })
                content.addView(this)
            }
        }

        val alphaBar = slider("按键透明度", MIN_OPACITY, MAX_OPACITY, opacity) { opacity = it }
        val zoomBar = slider("按键大小", MIN_SIZE, MAX_SIZE, size) { size = it }
        val verticalBar = slider("按键位置（高 → 低）", MIN_POSITION, MAX_POSITION, position) { position = it }

        root.addView(
            ScrollView(context).apply { addView(content) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val resetBtn = Button(context).apply {
            text = context.getString(R.string.pad_reset)
            textSize = 13f
            isAllCaps = false
            minHeight = dp(36)
            minimumHeight = dp(36)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setTextColor(MUTED)
            background = flatBg(Color.TRANSPARENT)
            setOnClickListener {
                if (fastForwardAvailable) {
                    selectedSpeed = 1f
                    fastForwardRate = DEFAULT_FAST_FORWARD_RATE
                    refreshSpeedButtons()
                    onSpeedSelect(1f)
                }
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
            minHeight = dp(36)
            minimumHeight = dp(36)
            setPadding(dp(20), dp(4), dp(20), dp(4))
            setTextColor(ACCENT_DARK)
            background = flatBg(ACCENT)
            setOnClickListener { dialogRef?.dismiss() }
        }
        footer.addView(resetBtn)
        footer.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        footer.addView(okBtn)
        root.addView(footer)

        val dialog = AlertDialog.Builder(context)
            .setView(root)
            .create()
        dialogRef = dialog
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(
                GradientDrawable().apply {
                    setColor(SURFACE)
                    cornerRadius = 12 * d
                    setStroke(stroke, SURFACE_BORDER)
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
            .putFloat(KEY_FAST_FORWARD_RATE, fastForwardRate)
            .apply()
    }
}
