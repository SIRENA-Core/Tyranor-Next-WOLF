package com.tyranor.runtime.wolf

// Standalone JVM test. Compile alongside GamePointer.kt.
fun main() {
    val outside = PointerSample.Outside
    fun sample(x: Float, y: Float) = PointerSample.fromViewport(x, y, 320, 240, 1)
    val tiger = sample(54f / 320, 0.5f)
    check(tiger == PointerSample(54, 120, 1))
    check(sample(0f, 0f) == PointerSample(0, 0, 1))
    check(sample(0.999f, 0.999f) == PointerSample(319, 239, 1))
    check(sample(-0.001f, 0.5f) == outside && sample(0.5f, 1f) == outside)
    check(sample(Float.NaN, 0.5f) == outside)
    check(runCatching { PointerSample(-1, -1, 1) }.isFailure)
    check(runCatching { PointerSample(10, 0, 8) }.isFailure)

    val cursor = GamePointer()
    val horse = PointerSample(107, 120, 1)
    check(!cursor.down(1, outside))
    check(cursor.down(2, tiger) && !cursor.down(3, horse))
    check(cursor.read(0) == tiger && !cursor.move(3, horse))
    check(!cursor.up(3, horse) && !cursor.hover(horse))
    check(cursor.move(2, horse) && cursor.read(17) == horse)
    check(cursor.up(2, horse) && cursor.read(23) == horse.copy(buttons = 0))

    // Press and release in the same logical frame must still register once.
    check(cursor.down(7, tiger) && cursor.read(36) == tiger)
    check(cursor.up(7, tiger) && cursor.read(41) == tiger)
    check(cursor.read(50) == tiger && cursor.read(67).buttons == 0)

    check(cursor.down(2, horse) && cursor.move(2, outside))
    check(!cursor.move(2, horse) && cursor.read(77) == outside)
    check(cursor.hover(horse.copy(buttons = 6)) && cursor.read(84).buttons == 6)
    cursor.clear()
    check(cursor.read(101) == outside)
    check(cursor.down(3, tiger) && cursor.read(111) == tiger)
    check(cursor.up(3, tiger))
    cursor.clear()
    check(cursor.read(135) == outside)
}
