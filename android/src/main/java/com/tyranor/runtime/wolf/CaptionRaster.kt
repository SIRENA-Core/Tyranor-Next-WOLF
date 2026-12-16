package com.tyranor.runtime.wolf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONArray
import kotlin.math.ceil

/** Rasterize at game resolution. The native picture stack handles position, blending and zoom. */
object CaptionRaster {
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
            val right = paint.measureText(row.getString(0)) + row.getInt(2)
            width = maxOf(width, ceil(right).toInt())
        }
        require(width <= 8192 && height <= 8192 && width * height <= 2 * 1024 * 1024)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for (i in 0 until rows.length()) {
            val row = rows.getJSONArray(i)
            prepare(row)
            val text = row.getString(0)
            val align = row.getInt(4)
            val x = row.getInt(2) + (width - paint.measureText(text)) * align / 2f
            val y = row.getInt(3) + (paint.textSize - paint.ascent() - paint.descent()) / 2f
            paint.color = Color.BLACK
            if (row.getBoolean(6)) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f
                canvas.drawText(text, x, y, paint)
                paint.style = Paint.Style.FILL
            } else {
                canvas.drawText(text, x + 1, y + 1, paint)
            }
            paint.color = Color.BLACK or row.getInt(8)
            canvas.drawText(text, x, y, paint)
        }
        return bitmap
    }
}
