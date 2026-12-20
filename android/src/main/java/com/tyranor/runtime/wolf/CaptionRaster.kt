package com.tyranor.runtime.wolf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.RectF
import android.util.LruCache
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil

/** Rasterize at game resolution. The native picture stack handles position, blending and zoom. */
object CaptionRaster {
    private val icons = object : LruCache<String, Bitmap>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        override fun create(key: String): Bitmap? =
            try { BitmapFactory.decodeFile(key) } catch (_: Exception) { null }
    }
    private val failedIcons = LruCache<String, Boolean>(128)

    fun clearIcons() {
        icons.evictAll()
        failedIcons.evictAll()
    }

    private fun icon(path: String): Bitmap? {
        if (failedIcons.get(path) != null) return null
        val bitmap = icons.get(path)
        if (bitmap == null) failedIcons.put(path, true)
        return bitmap
    }

    fun measure(runs: JSONArray, paint: Paint): Float {
        var width = 0f
        for (i in 0 until runs.length()) {
            val run = runs.get(i)
            width += when (run) {
                is String -> paint.measureText(run)
                is JSONObject -> paint.textSize
                else -> 0f
            }
        }
        return width
    }

    fun wrap(runs: JSONArray, paint: Paint, maxWidth: Float): List<JSONArray> {
        val lines = mutableListOf<JSONArray>()
        var current = JSONArray()
        var width = 0f
        val text = StringBuilder()
        fun flushText() {
            if (text.isNotEmpty()) {
                current.put(text.toString())
                text.setLength(0)
            }
        }
        fun nextLine() {
            flushText()
            if (current.length() > 0) lines.add(current)
            current = JSONArray()
            width = 0f
        }
        fun addWidth(w: Float) {
            if (width + w > maxWidth && (current.length() > 0 || text.isNotEmpty())) nextLine()
            width += w
        }
        for (i in 0 until runs.length()) {
            val run = runs.get(i)
            if (run is String) {
                var at = 0
                while (at < run.length) {
                    val cp = run.codePointAt(at)
                    val count = Character.charCount(cp)
                    val glyph = run.substring(at, at + count)
                    addWidth(paint.measureText(glyph))
                    text.append(glyph)
                    at += count
                }
                flushText()
            } else if (run is JSONObject) {
                addWidth(paint.textSize)
                current.put(run)
            }
        }
        nextLine()
        if (lines.isEmpty()) lines.add(JSONArray())
        return lines
    }

    // The core supplies text or a validated icon path. A missing icon keeps
    // its advance so a following count or column stays in place.
    fun draw(canvas: Canvas, runs: JSONArray, left: Float, top: Float, paint: Paint,
             outline: Boolean, stroke: Float = 2f) {
        var x = left
        val y = top + (paint.textSize - paint.ascent() - paint.descent()) / 2f
        val color = paint.color
        for (i in 0 until runs.length()) {
            val run = runs.get(i)
            if (run is JSONObject) {
                val path = run.optString("icon", "")
                if (path.isNotEmpty()) icon(path)?.let {
                    canvas.drawBitmap(it, null, RectF(x, top, x + paint.textSize, top + paint.textSize), null)
                }
                x += paint.textSize
                continue
            }
            if (run !is String) continue
            paint.color = Color.BLACK
            if (outline) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = stroke
                canvas.drawText(run, x, y, paint)
                paint.style = Paint.Style.FILL
            } else {
                canvas.drawText(run, x + 1, y + 1, paint)
            }
            paint.color = color
            canvas.drawText(run, x, y, paint)
            x += paint.measureText(run)
        }
    }

    @JvmStatic
    fun render(bytes: ByteArray): Bitmap {
        val spec = JSONArray(bytes.decodeToString())
        var width = spec.getInt(0).coerceAtLeast(1)
        val height = spec.getInt(1).coerceAtLeast(1)
        val rows = spec.getJSONArray(2)
        val paint = Paint()
        fun prepare(row: JSONArray) {
            paint.textSize = row.getInt(1).toFloat()
            paint.letterSpacing = row.getInt(5) / paint.textSize
            paint.isAntiAlias = row.getBoolean(7)
        }
        for (i in 0 until rows.length()) {
            val row = rows.getJSONArray(i)
            prepare(row)
            val right = measure(row.getJSONArray(0), paint) + row.getInt(2)
            width = maxOf(width, ceil(right).toInt())
        }
        require(width <= 8192 && height <= 8192 && width * height <= 2 * 1024 * 1024)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for (i in 0 until rows.length()) {
            val row = rows.getJSONArray(i)
            prepare(row)
            val runs = row.getJSONArray(0)
            val x = row.getInt(2) + (width - measure(runs, paint)) * row.getInt(4) / 2f
            paint.color = Color.BLACK or row.getInt(8)
            draw(canvas, runs, x, row.getInt(3).toFloat(), paint, row.getBoolean(6))
        }
        return bitmap
    }
}
