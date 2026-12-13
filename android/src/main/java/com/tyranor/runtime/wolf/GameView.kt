package com.tyranor.runtime.wolf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.min

class GameView(private val host: LaunchActivity, root: File, private val quest: Boolean,
               audio: Boolean) : View(host) {
    companion object {
        init { System.loadLibrary("wolf_android") }
        private const val MINT = 0xff7ce4c2.toInt()
        private const val DARK = 0xff0d171f.toInt()
        private const val PANEL = 0xf21a2b39.toInt()
        private const val INK = 0xffeaf3f9.toInt()
        private const val MUTED = 0xff9db4c7.toInt()
    }

    private external fun open(folder: ByteArray, cacheFolder: ByteArray, quest: Boolean): Long
    private external fun render(handle: Long, image: Bitmap, time: Long, key: Int): ByteArray
    private external fun close(handle: Long)

    private var handle = open(root.path.toByteArray(Charsets.UTF_8),
        host.cacheDir.path.toByteArray(Charsets.UTF_8), quest)
    private val frame = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val pixels = Paint().apply { isFilterBitmap = false }
    private val screen = RectF(160f, 30f, 800f, 510f)
    private val targets = mutableListOf<Pair<RectF, Int>>()
    private val sound = if (audio) EffectsAudio() else null
    private var state = JSONObject()
    private var held = -1
    private var running = false
    private var scale = 1f
    private var dx = 0f
    private var dy = 0f
    private var lastMap = ""
    private val next = Runnable {
        update(if (held > 0 && held != 5 && held < 10 && !state.optBoolean("talking")
            && state.optJSONArray("options") == null && state.optString("message").isEmpty()) held else -1)
    }

    init {
        isFocusableInTouchMode = true
        requestFocus()
        keepScreenOn = true
    }

    fun resumeGame() {
        running = true
        update(-1)
    }

    fun pauseGame() {
        running = false
        held = -1
        removeCallbacks(next)
        sound?.pause()
    }

    fun release() {
        pauseGame()
        sound?.release()
        if (handle != 0L) close(handle)
        handle = 0
    }

    private fun update(key: Int) {
        if (!running || handle == 0L) return
        removeCallbacks(next)
        try {
            state = JSONObject(render(handle, frame, SystemClock.uptimeMillis(), key).decodeToString())
            if (state.optBoolean("quit")) {
                host.finish()
                return
            }
            val map = state.optString("map", "TitleMap.mps")
            if (map != lastMap) {
                Log.i("WolfRuntime", "Map $map")
                lastMap = map
            }
            if (key == 0) sound?.pause()
            state.optJSONArray("sounds")?.let { list ->
                for (i in 0 until list.length()) sound?.play(list.getJSONArray(i))
            }
            invalidate()
            if (state.optBoolean("active")) postOnAnimation(next)
            else if (state.has("map")) postDelayed(next, 180)
        } catch (e: Exception) {
            host.showError(e)
        }
    }

    private fun Canvas.label(s: String, x: Float, y: Float, size: Float, tint: Int, center: Boolean = false) {
        paint.color = tint
        paint.textSize = size
        paint.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        drawText(s, x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    private fun Canvas.box(rect: RectF, tint: Int, radius: Float = 9f) {
        paint.color = tint
        drawRoundRect(rect, radius, radius, paint)
    }

    private fun Canvas.control(x: Float, y: Float, key: Int, text: String, radius: Float) {
        val hit = RectF(x-radius, y-radius, x+radius, y+radius)
        targets.add(hit to key)
        val active = held == key
        box(hit, if (active) MINT else PANEL, radius)
        label(text, x, y, if (key == 0 || key == 5) 23f else 26f,
            if (active) DARK else if (key == 5) MINT else INK, true)
    }

    private fun Canvas.message(text: String) {
        paint.textSize = 17f
        paint.textAlign = Paint.Align.LEFT
        paint.color = INK
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, 564)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
        val top = 472f - layout.height
        box(RectF(174f, top-18, 786f, 498f), PANEL)
        paint.color = INK
        save()
        translate(196f, top)
        layout.draw(this)
        restore()
        label("▾", 764f, 480f, 18f, MINT, true)
    }

    private fun Canvas.menu(list: JSONArray) {
        val selected = state.optInt("selection")
        val count = list.length()
        val first = selected / 7 * 7
        val end = min(count, first + 7)
        val top = 480f - (end-first) * 49
        for (i in first until end) {
            val y = top + (i-first)*49
            val rect = RectF(265f, y, 695f, y+43)
            targets.add(rect to 100+i)
            val text = list.getString(i)
            val on = selected == i
            box(rect, if (on) MINT else PANEL)
            paint.textSize = 18f
            val fontSize = min(18f, 18f*396 / paint.measureText(text).coerceAtLeast(1f))
            label(text, 480f, y+21.5f, fontSize, if (on) DARK else INK, true)
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(DARK)
        targets.clear()
        scale = min(width / 960f, height / 540f)
        dx = (width - 960*scale)/2
        dy = (height - 540*scale)/2
        canvas.save()
        canvas.translate(dx,dy)
        canvas.scale(scale,scale)
        canvas.save()
        canvas.clipRect(screen)
        canvas.save()
        state.optJSONArray("transform")?.let {
            val zoom = it.getDouble(0).toFloat()
            canvas.translate(it.getInt(3)*2f, it.getInt(4)*2f)
            canvas.scale(zoom,zoom,screen.left+2*it.getInt(1),screen.top+2*it.getInt(2))
        }
        canvas.drawBitmap(frame, null, screen, pixels)
        canvas.restore()
        state.optJSONArray("pictures")?.let { pics ->
            for (i in 0 until pics.length()) {
                val pic = pics.getJSONArray(i)
                val x = 160f + pic.getInt(1)*2
                val y = 30f + pic.getInt(2)*2
                val lines = pic.getString(0).lines()
                lines.forEachIndexed { j, line ->
                    val cy = y + (j - (lines.size-1)/2f)*24
                    canvas.label(line, x+1, cy+1, 22f, DARK, true)
                    canvas.label(line, x, cy, 22f, INK, true)
                }
            }
        }
        val options = state.optJSONArray("options")
        val text = state.optString("message")
        val unsupported = state.optInt("unsupported")
        when {
            options != null -> canvas.menu(options)
            text.isNotEmpty() -> canvas.message(text)
            unsupported != 0 -> canvas.message("指令 $unsupported 暂未支持，按 X 结束事件")
        }
        canvas.restore()
        canvas.label("WOLF", 80f, 54f, 21f, MINT, true)
        canvas.label("RPG", 80f, 79f, 12f, MUTED, true)
        if (quest) canvas.label("任务调试", 80f, 111f, 14f, 0xffffc26c.toInt(), true)
        if (state.has("map")) {
            canvas.label(state.getString("map").removeSuffix(".mps"), 80f, 149f, 15f, INK, true)
            canvas.label("%d , %d".format(state.getInt("x"), state.getInt("y")), 80f, 174f, 14f, MUTED, true)
            canvas.label("%d G".format(state.getInt("gold")), 880f, 55f, 19f, MINT, true)
            canvas.label("队伍  %d 人".format(state.getInt("party")), 880f, 130f, 14f, MUTED, true)
            canvas.label(state.optString("item"), 880f, 91f, 11f, INK, true)
        }
        canvas.control(80f, 316f, 8, "↑", 26f)
        canvas.control(31f, 370f, 4, "←", 26f)
        canvas.control(129f, 370f, 6, "→", 26f)
        canvas.control(80f, 424f, 2, "↓", 26f)
        canvas.control(897f, 325f, 5, "Z", 40f)
        canvas.control(851f, 414f, 0, "X", 32f)
        canvas.label("确认", 897f, 267f, 13f, MUTED, true)
        canvas.label("返回", 851f, 465f, 13f, MUTED, true)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = (event.x-dx)/scale
        val y = (event.y-dy)/scale
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = targets.firstOrNull { it.first.contains(x,y) }?.second ?: -1
                if (held < 0 && screen.contains(x,y) && !state.has("options")) held = 5
                if (held >= 0) update(held)
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> {
                held = -1
                invalidate()
            }
        }
        return true
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        val key = when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_W -> 8
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_S -> 2
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_A -> 4
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_D -> 6
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_A -> 5
            KeyEvent.KEYCODE_X, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B -> 0
            else -> return super.onKeyDown(code, event)
        }
        if (event.repeatCount == 0 || key in listOf(2,4,6,8)) update(key)
        return true
    }
}

private class EffectsAudio {
    private val pool = SoundPool.Builder().setMaxStreams(12).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build()).build()
    private val loaded = mutableMapOf<String, Int>()
    private val pending = mutableMapOf<Int, MutableList<JSONArray>>()

    init {
        pool.setOnLoadCompleteListener { _, id, status ->
            val queue = pending.remove(id)
            if (status == 0) queue?.forEach { emit(id,it) }
            else loaded.values.remove(id)
        }
    }

    fun play(effect: JSONArray) {
        val file = effect.getString(0)
        val id = loaded.getOrPut(file) {
            val sample = pool.load(file,1)
            if (sample == 0) return
            pending[sample] = mutableListOf()
            sample
        }
        val queue = pending[id]
        if (queue == null) emit(id,effect) else if (queue.size < 12) queue.add(effect)
    }

    private fun emit(id: Int, effect: JSONArray) {
        val gain = effect.getInt(1)/100f
        val pan = effect.getInt(3)/255f
        pool.play(id, gain*min(1f,1-pan), gain*min(1f,1+pan), 1, 0,
            (effect.getInt(2)/100f).coerceIn(0.5f,2f))
    }

    fun pause() {
        pending.values.forEach { it.clear() }
        pool.autoPause()
    }

    fun release() {
        pool.setOnLoadCompleteListener(null)
        pool.release()
    }
}
