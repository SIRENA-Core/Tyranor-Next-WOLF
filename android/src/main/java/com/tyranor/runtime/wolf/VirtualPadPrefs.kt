package com.tyranor.runtime.wolf

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

internal class VirtualPadPrefs(private val context: Context) {
    companion object {
        private const val PREFS_NAME = "virtual-pad"
        private const val KEY_OPACITY = "opacity"
        private const val KEY_SIZE = "size"
        private const val KEY_POSITION = "position"
        private const val KEY_VIBRATION = "vibration"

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

    val opacityAlpha: Float
        get() = opacity.coerceIn(MIN_OPACITY, MAX_OPACITY) / 100f

    @SuppressLint("SetTextI18n")
    fun dialog(
        fastForwardEnabled: Boolean,
        fastForwardAvailable: Boolean,
        onFastForwardToggle: (Boolean) -> Unit,
        onChange: () -> Unit
    ): AlertDialog {
        val margin = (20f * context.resources.displayMetrics.density).toInt()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(margin, margin / 2, margin, 0)
        }

        val fastForwardCheck = CheckBox(context).apply {
            text = "快进 2×"
            textSize = 15f
            setTextColor(if (fastForwardAvailable) LABEL_INK else MUTED_INK)
            isEnabled = fastForwardAvailable
            isChecked = fastForwardAvailable && fastForwardEnabled
            setPadding(0, margin / 4, 0, margin / 4)
            setOnCheckedChangeListener { _, enabled ->
                onFastForwardToggle(enabled)
                onChange()
            }
            content.addView(this)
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
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
                setColor(DIALOG_BG)
                cornerRadius = margin.toFloat()
            })
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if (fastForwardAvailable) fastForwardCheck.isChecked = false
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
            .apply()
    }
}
