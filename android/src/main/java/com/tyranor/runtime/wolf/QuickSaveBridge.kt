package com.tyranor.runtime.wolf

object QuickSaveBridge {
    init {
        System.loadLibrary("wolf_android")
    }

    fun quickSave(handle: Long): Boolean {
        if (handle == 0L) return false
        return nativeQuickSave(handle)
    }

    fun quickLoad(handle: Long): Boolean {
        if (handle == 0L) return false
        return nativeQuickLoad(handle)
    }

    fun hasQuickSave(handle: Long): Boolean {
        if (handle == 0L) return false
        return nativeHasQuickSave(handle)
    }

    @JvmStatic
    private external fun nativeQuickSave(handle: Long): Boolean

    @JvmStatic
    private external fun nativeQuickLoad(handle: Long): Boolean

    @JvmStatic
    private external fun nativeHasQuickSave(handle: Long): Boolean
}
