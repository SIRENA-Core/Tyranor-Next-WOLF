package com.tyranor.runtime.wolf

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface

/** Controls are drawn in device pixels, independently of the game's logical resolution. */
internal class PadPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val arrow = Path()
    private val ink = 0xffe4e2dc.toInt()
    private val mutedInk = 0xffc8c6c0.toInt()
    private val ivory = 0xffe8e4dc.toInt()
    private val dark = 0xff141518.toInt()
    private val well = 0xff17181c.toInt()
    private val face = 0xff22242a.toInt()
    private val primaryFace = 0xff292c33.toInt()
    private val rim = 0xff363942.toInt()
    private val primaryRim = 0xffb8b4aa.toInt()

    fun draw(canvas: Canvas, layout: PlayLayout, pressed: Collection<Int>, controlsAlpha: Float = 1f) = with(canvas) {
        val alpha = controlsAlpha.coerceIn(0f, 1f)
        if (alpha > 0.005f) {
            val layer = if (alpha < 0.995f) {
                saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (alpha * 255f).toInt())
            } else -1
            val r = layout.radius
            save()
            translate(layout.padX, layout.padY)
            paint.color = well
            drawCircle(0f, 0f, r * 1.04f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (r * .014f).coerceAtLeast(1f)
            paint.color = 0xff262930.toInt()
            drawCircle(0f, 0f, r * 1.04f, paint)
            paint.style = Paint.Style.FILL
            paint.color = rim
            drawCircle(0f, 0f, r * .075f, paint)
            // Draw one upward chevron and rotate the entire key for the other directions.
            arrow.rewind()
            arrow.moveTo(-.122f * r, -.582f * r)
            arrow.lineTo(0f, -.704f * r)
            arrow.lineTo(.122f * r, -.582f * r)
            for (code in directions) {
                val active = code in pressed
                paint.color = if (active) ivory else face
                drawRoundRect(-r * .365f, -r, r * .365f, -r * .29f, r * .22f, r * .22f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (r * .012f).coerceAtLeast(1f)
                paint.color = if (active) ivory else rim
                drawRoundRect(-r * .365f, -r, r * .365f, -r * .29f, r * .22f, r * .22f, paint)
                paint.strokeWidth = r * .064f
                paint.color = if (active) dark else ink
                drawPath(arrow, paint)
                paint.style = Paint.Style.FILL
                rotate(90f)
            }
            restore()
            key(layout.confirm, "Z", pressed)
            key(layout.cancel, "X", pressed)
            key(layout.shift, "Shift", pressed)
            if (layer >= 0) restoreToCount(layer)
        }
        val settings = layout.settings
        save()
        translate(settings.x, settings.y)
        val s = settings.r
        paint.color = 0xff1c1e23.toInt()
        drawCircle(0f, 0f, s, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (s * .035f).coerceAtLeast(1f)
        paint.color = 0xff2f323b.toInt()
        drawCircle(0f, 0f, s, paint)
        paint.style = Paint.Style.FILL
        paint.color = mutedInk
        paint.strokeWidth = .076f * s
        for (i in -1..1) {
            val y = i * .335f * s
            drawLine(-s * .42f, y, s * .42f, y, paint)
            drawCircle(if (i == 0) -.16f * s else .16f * s, y, .118f * s, paint)
        }
        restore()
    }

    private val directions = intArrayOf(8, 6, 2, 4)

    private fun Canvas.key(k: PlayLayout.Key, label: String, pressed: Collection<Int>) {
        val active = k.code in pressed
        val r = k.r
        val w = k.halfBar + r
        val primary = k.code == 5
        save()
        translate(k.x, k.y)
        paint.color = when {
            active -> ivory
            primary -> primaryFace
            else -> face
        }
        drawRoundRect(-w, -r, w, r, r, r, paint)
        paint.color = when {
            active -> ivory
            primary -> primaryRim
            else -> rim
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (r * .026f).coerceAtLeast(1f)
        drawRoundRect(-w, -r, w, r, r, r, paint)
        paint.style = Paint.Style.FILL
        paint.color = when {
            active -> dark
            primary -> ivory
            else -> mutedInk
        }
        paint.textSize = if (k.code == 12) r * .78f else r * .82f
        drawText(label, 0f, -(paint.ascent() + paint.descent()) * .5f, paint)
        restore()
    }
}
