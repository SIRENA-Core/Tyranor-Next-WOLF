package com.tyranor.runtime.wolf

import java.io.File

object NativeSaveBridge {
    init {
        System.loadLibrary("wolf_android")
    }

    fun gameSaveDir(savesBaseDir: File, gameDir: File): File {
        val path = nativeGameSaveDir(
            savesBaseDir.path.toByteArray(Charsets.UTF_8),
            gameDir.path.toByteArray(Charsets.UTF_8),
        )
        return File(path)
    }

    fun slotFilePath(savesBaseDir: File, gameDir: File, slotKey: String): File {
        val path = nativeSlotFilePath(
            savesBaseDir.path.toByteArray(Charsets.UTF_8),
            gameDir.path.toByteArray(Charsets.UTF_8),
            slotKey.toByteArray(Charsets.UTF_8),
        )
        return File(path)
    }

    fun slotKeyForIndex(slotIndex: Int): String {
        require(slotIndex in 0..99) { "Slot index out of range: $slotIndex" }
        val number = if (slotIndex < 10) "0$slotIndex" else "$slotIndex"
        return "Save/SaveData$number.sav"
    }

    fun readWcsKey(wcsFile: File): String? {
        if (!wcsFile.isFile) return null
        return nativeReadWcsKey(wcsFile.path.toByteArray(Charsets.UTF_8))
    }

    fun exportSav(gameDir: File, cacheDir: File, wcsFile: File, savOutFile: File): Boolean {
        return nativeExportSav(
            gameDir.path.toByteArray(Charsets.UTF_8),
            cacheDir.path.toByteArray(Charsets.UTF_8),
            wcsFile.path.toByteArray(Charsets.UTF_8),
            savOutFile.path.toByteArray(Charsets.UTF_8),
        )
    }

    fun importSav(
        gameDir: File,
        cacheDir: File,
        savFile: File,
        wcsOutFile: File,
        slotKey: String,
    ): Boolean {
        return nativeImportSav(
            gameDir.path.toByteArray(Charsets.UTF_8),
            cacheDir.path.toByteArray(Charsets.UTF_8),
            savFile.path.toByteArray(Charsets.UTF_8),
            wcsOutFile.path.toByteArray(Charsets.UTF_8),
            slotKey.toByteArray(Charsets.UTF_8),
        )
    }

    @JvmStatic
    private external fun nativeGameSaveDir(savesBase: ByteArray, gameDir: ByteArray): String

    @JvmStatic
    private external fun nativeSlotFilePath(
        savesBase: ByteArray,
        gameDir: ByteArray,
        slotKey: ByteArray,
    ): String

    @JvmStatic
    private external fun nativeReadWcsKey(wcsPath: ByteArray): String?

    @JvmStatic
    private external fun nativeExportSav(
        gameDir: ByteArray,
        cacheDir: ByteArray,
        wcsPath: ByteArray,
        savOutPath: ByteArray,
    ): Boolean

    @JvmStatic
    private external fun nativeImportSav(
        gameDir: ByteArray,
        cacheDir: ByteArray,
        savPath: ByteArray,
        wcsOutPath: ByteArray,
        slotKey: ByteArray,
    ): Boolean
}
