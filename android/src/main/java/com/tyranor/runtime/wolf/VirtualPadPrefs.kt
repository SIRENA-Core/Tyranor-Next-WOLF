package com.tyranor.runtime.wolf

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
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

        private const val DIALOG_BG = 0xff192c39.toInt()
        private const val LABEL_INK = 0xffeaf3f9.toInt()
        private const val MUTED_INK = 0xff9db4c7.toInt()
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

    @SuppressLint("SetTextI18n")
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
        val margin = (20f * context.resources.displayMetrics.density).toInt()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(margin, margin / 2, margin, margin / 2)
        }

        var dialogRef: AlertDialog? = null
        if (quickSaveAvailable) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, margin / 2)
            }
            val gap = (8f * context.resources.displayMetrics.density).toInt()
            fun actionButton(label: String, enabled: Boolean): Button = Button(context).apply {
                text = label
                textSize = 14f
                isAllCaps = false
                isEnabled = enabled
                setTextColor(if (enabled) LABEL_INK else MUTED_INK)
                background = GradientDrawable().apply {
                    setColor(0xff243b4d.toInt())
                    cornerRadius = (8f * context.resources.displayMetrics.density)
                }
            }
            val saveBtn = actionButton("即时存档", true)
            val loadBtn = actionButton("即时读档", hasQuickSave)
            saveBtn.setOnClickListener {
                val ok = onQuickSave()
                if (ok) {
                    loadBtn.isEnabled = true
                    loadBtn.setTextColor(LABEL_INK)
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
                marginEnd = gap / 2
            })
            row.addView(loadBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = gap / 2
            })
            content.addView(row)
        }

        fun toggle(
            label: String,
            checked: Boolean,
            enabled: Boolean = true,
            onToggle: (Boolean) -> Unit
        ): CheckBox = CheckBox(context).apply {
            text = label
            textSize = 15f
            setTextColor(if (enabled) LABEL_INK else MUTED_INK)
            isEnabled = enabled
            isChecked = enabled && checked
            setPadding(0, margin / 5, 0, margin / 5)
            setOnCheckedChangeListener { _, isOn ->
                onToggle(isOn)
                onChange()
            }
            content.addView(this)
        }

        val fastForwardCheck = toggle("快进 2×", fastForwardEnabled, fastForwardAvailable) { enabled ->
            onFastForwardToggle(enabled)
        }
        val pixelSharpCheck = toggle("像素锐化（临近采样）", pixelSharp) { enabled ->
            pixelSharp = enabled
        }
        val fillScreenCheck = toggle("铺满画面（忽略原比例）", fillScreen) { enabled ->
            fillScreen = enabled
        }
        val showFpsCheck = toggle("显示 FPS", showFps) { enabled ->
            showFps = enabled
        }
        val swapGamepadABCheck = toggle("手柄交换 A / B", swapGamepadAB) { enabled ->
            swapGamepadAB = enabled
        }

        fun slider(
            labelText: (Int) -> String,
            low: Int,
            high: Int,
            value: Int,
            change: (Int) -> Unit
        ): SeekBar {
            val label = TextView(context).apply {
                textSize = 15f
                setTextColor(LABEL_INK)
                setPadding(0, margin / 3, 0, 0)
                content.addView(this)
            }
            return SeekBar(context).apply {
                min = low
                max = high
                minimumHeight = (margin * 2.4f).toInt()
                progress = value.coerceIn(low, high)
                label.text = labelText(progress)
                contentDescription = label.text
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onStartTrackingTouch(bar: SeekBar) = Unit
                    override fun onStopTrackingTouch(bar: SeekBar) = Unit
                    override fun onProgressChanged(bar: SeekBar, current: Int, user: Boolean) {
                        val clamped = current.coerceIn(low, high)
                        label.text = labelText(clamped)
                        bar.contentDescription = label.text
                        change(clamped)
                        onChange()
                    }
                })
                content.addView(this)
            }
        }

        val alphaBar = slider({ "按键透明度　$it%" }, MIN_OPACITY, MAX_OPACITY, opacity) {
            opacity = it
        }
        val zoomBar = slider({ context.getString(R.string.pad_size, it) }, MIN_SIZE, MAX_SIZE, size) {
            size = it
        }
        val verticalBar = slider(
            { context.getString(R.string.pad_position, it) },
            MIN_POSITION,
            MAX_POSITION,
            position
        ) {
            position = it
        }
        val hapticsCheck = CheckBox(context).apply {
            setText(R.string.pad_vibration)
            textSize = 15f
            setTextColor(LABEL_INK)
            isChecked = vibration
            setOnCheckedChangeListener { _, enabled -> vibration = enabled }
            content.addView(this)
        }

        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.pad_settings)
            .setView(ScrollView(context).apply { addView(content) })
            .setNeutralButton(R.string.pad_reset, null)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialogRef = dialog
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
                setColor(DIALOG_BG)
                cornerRadius = margin.toFloat()
            })
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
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
