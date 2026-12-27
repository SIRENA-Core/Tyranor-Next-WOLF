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
}
