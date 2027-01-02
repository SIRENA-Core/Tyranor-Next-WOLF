package com.tyranor.runtime.wolf

import android.view.KeyEvent
import kotlin.math.abs

// Preserve each physical key independently. Z and Enter can both hold confirm.
internal class HeldKeys {
    private val physical = LinkedHashMap<Int, Int>()
    private val axes = LinkedHashMap<Int, Int>()
    val touches = mutableMapOf<Int, Int>()
    val directionKeys = setOf(2, 4, 6, 8)

    val direction: Int
        get() = touches.values.lastOrNull { it in directionKeys }
            ?: axes.values.lastOrNull { it in directionKeys }
            ?: physical.values.lastOrNull { it in directionKeys } ?: -1

    val axisDirection: Int
        get() = axes.values.lastOrNull { it in directionKeys } ?: -1

    val mask: Int
        get() = wolfKeyMask(touches.values) or wolfKeyMask(axes.values) or wolfKeyMask(physical.values)

    // null delegates unrelated keys to View. -1 consumes a repeat without
    // injecting a new action. Walking uses the per-frame direction above.
    fun press(code: Int, repeat: Boolean, menu: Boolean): Int? {
        val key = when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_W -> 8
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_S -> 2
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_A -> 4
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_D -> 6
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_A -> 5
            KeyEvent.KEYCODE_X, KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_START -> 0
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT,
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1 -> 12
            else -> return null
        }
        if (repeat) return if (menu && key in directionKeys && code in physical) key else -1
        physical.remove(code)
        physical[code] = key
        return key
    }

    fun release(code: Int) = physical.remove(code) != null

    fun updateAxis(slot: Int, x: Float, y: Float): Boolean {
        val previous = axes[slot] ?: -1
        val next = axisToDirection(x, y, previous)
        if (next == previous) return false
        axes.remove(slot)
        if (next >= 0) axes[slot] = next
        return true
    }

    fun clear() {
        touches.clear()
        axes.clear()
        physical.clear()
    }

    private fun wolfKeyMask(keys: Iterable<Int>): Int {
        var mask = 0
        for (k in keys) {
            val wolf = when (k) {
                5 -> 10
                0 -> 11
                12, 2, 4, 6, 8 -> k
                else -> 0
            }
            if (wolf > 0) mask = mask or (1 shl wolf)
        }
        return mask
    }

    companion object {
        const val AXIS_STICK = 1
        const val AXIS_HAT = 2
        const val AXIS_DEADZONE = 0.4f
        private const val AXIS_HYSTERESIS = 0.1f

        fun axisToDirection(x: Float, y: Float, previous: Int = -1): Int {
            val ax = abs(x)
            val ay = abs(y)
            if (ax < AXIS_DEADZONE && ay < AXIS_DEADZONE) return -1
            val horizontal = if (x < 0f) 4 else 6
            val vertical = if (y < 0f) 8 else 2
            if (abs(ax - ay) < AXIS_HYSTERESIS && (previous == horizontal || previous == vertical)) {
                return previous
            }
            return if (ax >= ay) horizontal else vertical
        }
    }
}
