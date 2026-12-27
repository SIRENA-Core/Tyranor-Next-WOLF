package com.tyranor.runtime.wolf

import kotlin.math.abs

// Standalone JVM test. Compile alongside PlayLayout.kt and GamePointer.kt.
fun main() {
    val fourThree = 4f / 3
    val phone = PlayLayout(2400, 1080, fourThree, leftInset = 110)
    check(phone.gameHeight == 1080f && phone.gameWidth == 1440f && phone.gameX == 535f)
    check(phone.gameX - 110 == PlayLayout(2290, 1080, fourThree).gameX)
    check(phone.radius * .75f > 144 && phone.confirm.r * 2 > 190 && phone.cancel.r * 2 > 175)
    check(phone.hit(phone.padX, phone.padY) == -1)
    check(phone.direction(phone.padX, phone.padY + 130, -1) == 2)
    check(phone.direction(phone.padX + 90, phone.padY + 96, 6) == 6)
    check(phone.direction(phone.padX + 120, phone.padY + 82, 2) == 6)
    check(phone.direction(phone.padX - 240, phone.padY, 6) == 4)
    check(phone.direction(phone.padX + 300, phone.padY, 6) == null)
    check(phone.hit(phone.confirm.x + phone.confirm.r + 7, phone.confirm.y) == 5)
    check(phone.hit(phone.shift.x - phone.shift.halfBar, phone.shift.y) == 12)
    val windows = listOf(2400 to 1080, 2290 to 1080, 1920 to 1080, 1280 to 720,
        2048 to 1536, 2520 to 1080, 1080 to 1920)
    for ((width, height) in windows) for (aspect in listOf(fourThree, 16f / 9, 1f)) {
        for (pos in listOf(0, 60, 100)) {
            var last = 0f
            for (zoom in 75..115) {
                val layout = PlayLayout(width, height, aspect, zoom, pos, 0, 20, 65, 10)
                with(layout) {
                    check(radius > last)
                    last = radius
                    check(gameY >= 20 && gameY + gameHeight <= height - 10 + .01f)
                    check(abs(gameWidth / gameHeight - aspect) < .0001f)
                    check(padX - 1.04f * radius > 0 && padX + 1.04f * radius < gameX)
                    check(padY > radius + 20 && padY + radius <= height - 10)
                    check(hit(padX - radius, padY) == 4 && hit(padX + radius, padY) == 6)
                    check(hit(padX, padY - radius) == 8 && hit(padX, padY + radius) == 2)
                    check(hit(gameX + .01f, padY) == null && hit(gameX + gameWidth - .01f, padY) == null)
                    check(settings.y + settings.r * 1.28f < shift.y - shift.r)
                    for (key in listOf(settings, shift, confirm, cancel)) {
                        check(key.x - key.r - key.halfBar > gameX + gameWidth)
                        check(key.x + key.r + key.halfBar < width - 65)
                        check(key.y - key.r > 20 && key.y + key.r < height - 10)
                        check(hit(key.x, key.y) == key.code)
                    }
                }
            }
        }
    }
}
