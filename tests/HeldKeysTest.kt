package com.tyranor.runtime.wolf

import android.view.KeyEvent

// Standalone JVM test. Compile with HeldKeys.kt and the SDK android.jar on
// the classpath. All KeyEvent constants inline, so no emulator is required.
fun main() {
    val keys = HeldKeys()
    fun down(code: Int) = keys.press(code, repeat = false, menu = false)
    val confirm = 1 shl 10
    val up = 1 shl 8
    val left = 1 shl 4

    check(down(KeyEvent.KEYCODE_W) == 8)
    check(down(KeyEvent.KEYCODE_Z) == 5)
    check(keys.mask == (confirm or up) && keys.direction == 8)
    check(keys.press(KeyEvent.KEYCODE_Z, repeat = true, menu = true) == -1)
    check(keys.press(KeyEvent.KEYCODE_W, repeat = true, menu = false) == -1)
    check(keys.press(KeyEvent.KEYCODE_W, repeat = true, menu = true) == 8)
    check(down(KeyEvent.KEYCODE_ENTER) == 5)
    check(keys.release(KeyEvent.KEYCODE_Z) && keys.mask == (confirm or up))
    check(keys.release(KeyEvent.KEYCODE_W) && keys.direction == -1)
    check(keys.mask == confirm)

    keys.touches[1] = 4
    check(down(KeyEvent.KEYCODE_X) == 0)
    check(down(KeyEvent.KEYCODE_SHIFT_RIGHT) == 12)
    check(keys.mask == (left or confirm or (1 shl 11) or (1 shl 12)))
    check(keys.direction == 4)
    keys.touches.clear()
    check(keys.direction == -1)
    keys.touches[1] = 5
    check(keys.release(KeyEvent.KEYCODE_ENTER) && keys.mask and confirm != 0)
    keys.clear()
    check(keys.mask == 0 && keys.direction == -1 && keys.touches.isEmpty())
    check(!keys.release(KeyEvent.KEYCODE_X))
    check(keys.press(KeyEvent.KEYCODE_W, repeat = true, menu = true) == -1)
    check(down(KeyEvent.KEYCODE_VOLUME_UP) == null && keys.mask == 0)

    // Gamepad buttons: A (confirm), B/START (cancel/menu), X/Y/L1/R1 (shift).
    val cancel = 1 shl 11
    val shift = 1 shl 12
    check(down(KeyEvent.KEYCODE_BUTTON_A) == 5 && keys.mask == confirm)
    check(down(KeyEvent.KEYCODE_BUTTON_B) == 0 && keys.mask == (confirm or cancel))
    check(down(KeyEvent.KEYCODE_BUTTON_START) == 0)
    check(keys.release(KeyEvent.KEYCODE_BUTTON_B) && keys.mask and cancel != 0)
    check(keys.release(KeyEvent.KEYCODE_BUTTON_START) && keys.mask and cancel == 0)
    check(keys.release(KeyEvent.KEYCODE_BUTTON_A) && keys.mask == 0)

    for (code in listOf(
        KeyEvent.KEYCODE_BUTTON_X,
        KeyEvent.KEYCODE_BUTTON_Y,
        KeyEvent.KEYCODE_BUTTON_L1,
        KeyEvent.KEYCODE_BUTTON_R1
    )) {
        check(down(code) == 12 && keys.mask == shift)
        check(keys.press(code, repeat = true, menu = true) == -1)
        check(keys.release(code) && keys.mask == 0)
    }

    // Gamepad DPAD repeat in menus.
    check(down(KeyEvent.KEYCODE_DPAD_DOWN) == 2 && keys.direction == 2)
    check(keys.press(KeyEvent.KEYCODE_DPAD_DOWN, repeat = true, menu = true) == 2)
    check(keys.press(KeyEvent.KEYCODE_DPAD_DOWN, repeat = true, menu = false) == -1)
    check(keys.release(KeyEvent.KEYCODE_DPAD_DOWN) && keys.direction == -1)

    // Analog stick and hat deadzone, hysteresis, and release to center.
    check(!keys.updateAxis(HeldKeys.AXIS_STICK, 0.39f, -0.39f))
    check(keys.direction == -1 && keys.axisDirection == -1 && keys.mask == 0)
    check(keys.updateAxis(HeldKeys.AXIS_STICK, 0.8f, 0.1f))
    check(keys.direction == 6 && keys.axisDirection == 6 && keys.mask == (1 shl 6))
    // Diagonal hysteresis keeps right until vertical axis clearly dominates.
    check(!keys.updateAxis(HeldKeys.AXIS_STICK, 0.48f, 0.52f))
    check(keys.direction == 6)
    check(keys.updateAxis(HeldKeys.AXIS_STICK, 0.35f, 0.6f))
    check(keys.direction == 2 && keys.mask == (1 shl 2))
    // Hat overrides stick while active; releasing hat falls back to stick.
    check(keys.updateAxis(HeldKeys.AXIS_HAT, -1f, 0f))
    check(keys.direction == 4 && keys.axisDirection == 4 && keys.mask == ((1 shl 2) or (1 shl 4)))
    check(keys.updateAxis(HeldKeys.AXIS_HAT, 0f, 0f))
    check(keys.direction == 2 && keys.axisDirection == 2 && keys.mask == (1 shl 2))
    check(keys.updateAxis(HeldKeys.AXIS_STICK, 0f, 0f))
    check(keys.direction == -1 && keys.axisDirection == -1 && keys.mask == 0)
}
