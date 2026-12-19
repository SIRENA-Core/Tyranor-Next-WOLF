package com.tyranor.runtime.wolf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.SoundPool
import android.media.MediaPlayer
import android.media.PlaybackParams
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
               audio: Boolean, private var replay: DebugReplay? = null) : View(host) {
    companion object {
        init { System.loadLibrary("wolf_android") }
        private const val MINT = 0xff7ce4c2.toInt()
        private const val DARK = 0xff0d171f.toInt()
        private const val PANEL = 0xf21a2b39.toInt()
        private const val INK = 0xffeaf3f9.toInt()
        private const val MUTED = 0xff9db4c7.toInt()
    }

    private external fun open(folder: ByteArray, cacheFolder: ByteArray, quest: Boolean, replay: Boolean,
                              saveProfile: Int): Long
    private external fun render(handle: Long, image: Bitmap, time: Long, key: Int): ByteArray
    private external fun frameSize(handle: Long): Int
    private external fun replayCell(handle: Long, table: Int, row: Int, field: Int): Int
    private external fun replayGlobal(handle: Long, index: Int): Int
    private external fun replayActor(handle: Long, event: Int): IntArray
    private external fun close(handle: Long)

    private var handle = open(root.path.toByteArray(Charsets.UTF_8),
        host.cacheDir.path.toByteArray(Charsets.UTF_8), quest, replay != null, replay?.saveProfile ?: -1)
    private val frame = frameSize(handle).let { size ->
        Bitmap.createBitmap(size ushr 16, size and 0xffff, Bitmap.Config.ARGB_8888)
    }
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val pixels = Paint().apply { isFilterBitmap = false }
    private val screen = RectF(160f, 30f, 800f, 510f)
    private val unitX = screen.width() / frame.width
    private val unitY = screen.height() / frame.height
    private val targets = mutableListOf<Pair<RectF, Int>>()
    // TAS can rewind the VM clock. MediaPlayer state is external to the VM.
    private val sound = if (audio && replay == null) EffectsAudio() else null
    private var state = JSONObject()
    private var held = -1
    private var running = false
    private var lastTick = 0L
    private var gameTime = 0L
    private var speed = 1
    private var scale = 1f
    private var dx = 0f
    private var dy = 0f
    private var lastMap = ""
    private var lastOpening = ""
    private val next = Runnable {
        update(if (held > 0 && held != 5 && held < 10 && state.optBoolean("canWalk")
            && state.optJSONArray("options") == null && state.optString("message").isEmpty()) held else -1)
    }

    init {
        isFocusableInTouchMode = true
        requestFocus()
        keepScreenOn = true
    }

    fun resumeGame() {
        lastTick = SystemClock.uptimeMillis()
        running = true
        sound?.resume()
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

    private fun stopReplay() {
        replay = null
        speed = 1
        lastTick = SystemClock.uptimeMillis()
    }

    private fun update(key: Int) {
        if (!running || handle == 0L) return
        removeCallbacks(next)
        try {
            val now = SystemClock.uptimeMillis()
            var input = key
            val script = replay
            if (script != null && key >= 0) {
                Log.i("WolfTAS","CANCEL ${script.position}")
                stopReplay()
                input = -1
            } else if (script != null && state.length() > 0) {
                val step = try {
                    script.next(state,
                        readCell = { table, row, field -> replayCell(handle, table, row, field) },
                        readGlobal = { index -> replayGlobal(handle, index) },
                        readActor = { event -> replayActor(handle, event) })
                } catch (e: Exception) {
                    Log.e("WolfTAS","FAIL ${script.position} ${e.message}")
                    null
                }
                if (step == null) stopReplay() else {
                    gameTime += step.milliseconds
                    input = step.key
                }
            } else if (script == null) {
                val elapsed = (now-lastTick).coerceAtLeast(0)
                gameTime += if (speed == 1) elapsed else minOf(500L,elapsed*speed)
            }
            lastTick = now
            state = JSONObject(render(handle, frame, gameTime, input).decodeToString())
            if (state.optBoolean("quit")) {
                if (replay != null) Log.e("WolfTAS","FAIL ${replay?.position} unexpected exit")
                host.finish()
                return
            }
            val map = state.optString("map", state.optString("startupMap"))
            if (map != lastMap) {
                Log.i("WolfRuntime", "Map $map size=" + frame.width + "x" + frame.height + " deferred=${state.optJSONArray("deferred")} parallel=${state.optJSONArray("parallelIssues")}")
                lastMap = map
            }
            val time = gameTime
            if (state.optBoolean("returnedToTitle")) sound?.stopAll()
            sound?.update(time)
            if (state.has("openingFrame")) {
                val layers = state.optJSONArray("layers")
                val issue = state.optJSONArray("issue")
                val eventId = state.optInt("event", -1)
                val face = if (state.optString("message").isEmpty()) -1 else state.optInt("face", -1)
                val position = if (state.has("map")) {
                    " x=${state.getInt("x")} y=${state.getInt("y")} walk=${state.optBoolean("canWalk")}"
                } else ""
                val status = "layers=$layers event=$eventId face=$face saved=${state.optInt("saved")}" +
                    " loaded=${state.optInt("loaded")}$position issue=$issue"
                if (lastOpening != status) {
                    Log.i("WolfRuntime", "Opening frame=" + state.getInt("openingFrame") + " " + status)
                    lastOpening = status
                }
            } else {
                if (lastOpening.isNotEmpty()) sound?.stopEffects()
                lastOpening = ""
            }
            state.optJSONArray("sounds")?.let { list ->
                for (i in 0 until list.length()) {
                    val cue = list.getJSONArray(i)
                    if (cue.optInt(4) != 2 || replay == null && speed == 1) sound?.play(cue, time)
                }
            }
            invalidate()
            if (replay != null || state.optBoolean("active")) postOnAnimation(next)
            else if (state.has("map")) postDelayed(next, 180)
        } catch (e: Exception) {
            if (replay != null) Log.e("WolfTAS","FAIL ${replay?.position} ${e.message}")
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
        val centered = state.optBoolean("centered")
        state.optJSONArray("messageLayout")?.let { layout ->
            val x = layout.getInt(0) * unitX
            val y = layout.getInt(1) * unitY
            val size = layout.getInt(2).takeIf { it > 0 }?.let { it * unitY } ?: 17f
            val left = if (centered) screen.centerX() else screen.left + x
            text.lines().forEachIndexed { i, line ->
                val cy = screen.top + y + size * (0.6f + 1.2f*i)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f * unitY
                label(line, left, cy, size, 0xff000000.toInt(), centered)
                paint.style = Paint.Style.FILL
                label(line, left, cy, size, 0xffffffff.toInt(), centered)
            }
            return
        }
        val bare = state.optInt("face", -1) == 0 && state.has("openingFrame")
        paint.textSize = 17f
        paint.textAlign = Paint.Align.LEFT
        paint.color = INK
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, 564)
            .setAlignment(if (centered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false).build()
        val top = 472f - layout.height
        if (!bare) box(RectF(174f, top-18, 786f, 498f), PANEL)
        paint.color = INK
        save()
        translate(196f, top)
        layout.draw(this)
        restore()
        if (!bare) label("▾", 764f, 480f, 18f, MINT, true)
    }

    private fun Canvas.menu(list: JSONArray) {
        val selected = state.optInt("selection")
        val count = list.length()
        val first = selected / 7 * 7
        val end = min(count, first + 7)
        val step = 30f
        val last = screen.bottom - 26f
        val menuX = state.optDouble("menuX", -1.0).toFloat()
        val menuY = state.optDouble("menuY", -1.0).toFloat()
        val x = if (state.has("menuX")) screen.left + menuX else screen.centerX()
        val firstCenter = if (!state.has("menuY")) last - (end - first - 1) * step
            else screen.top + menuY + step / 2
        if (state.optBoolean("window")) {
            box(RectF(x-88, firstCenter-20, x+88, firstCenter+(end-first-1)*step+20), PANEL)
        }
        for (i in first until end) {
            val center = firstCenter + (i - first) * step
            val rect = RectF(x-78, center - 14f, x+78, center + 14f)
            targets.add(RectF(x-130, center - step/2, x+130, center + step/2) to 100+i)
            val text = list.getString(i)
            val on = selected == i
            if (on) {
                paint.color = 0xff26375d.toInt()
                drawRect(rect, paint)
            }
            paint.textSize = 20f
            val fontSize = min(20f, 20f * 150f / paint.measureText(text).coerceAtLeast(1f))
            val color = state.optJSONArray("colors")?.optInt(i, -1) ?: -1
            label(text, x, center, fontSize, if (color < 0) INK else color or 0xff000000.toInt(), true)
        }
    }

    private fun Canvas.invisibleControls() {
        targets.add(RectF(35f, 290f, 125f, 350f) to 8)
        targets.add(RectF(0f, 340f, 80f, 400f) to 4)
        targets.add(RectF(80f, 340f, 160f, 400f) to 6)
        targets.add(RectF(35f, 390f, 125f, 450f) to 2)
        targets.add(RectF(820f, 275f, 960f, 375f) to 5)
        targets.add(RectF(810f, 375f, 930f, 485f) to 0)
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
        canvas.drawBitmap(frame, null, screen, pixels)
        state.optJSONArray("pictures")?.let { pics ->
            for (i in 0 until pics.length()) {
                val pic = pics.getJSONArray(i)
                val x = screen.left + pic.getInt(1)*unitX
                val y = screen.top + pic.getInt(2)*unitY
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
        state.optJSONArray("screenFlash")?.let {
            canvas.drawColor(android.graphics.Color.argb(it.getInt(3), it.getInt(0), it.getInt(1), it.getInt(2)))
        }
        canvas.restore()
        canvas.invisibleControls()
        if (replay != null || speed > 1) {
            canvas.label(if (replay != null) "TAS" else "${speed}×", 78f, 58f, 19f, MINT, true)
            canvas.label("F7  STOP", 78f, 82f, 13f, INK, true)
        }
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
        if (BuildConfig.DEBUG && !quest && (code == KeyEvent.KEYCODE_F6 || code == KeyEvent.KEYCODE_F7)) {
            if (event.repeatCount != 0) return true
            when {
                replay != null -> {
                    Log.i("WolfTAS","CANCEL ${replay?.position}")
                    stopReplay()
                }
                code == KeyEvent.KEYCODE_F6 -> speed = if (speed >= 8) 1 else speed * 2
                speed > 1 -> stopReplay()
                state.has("openingFrame") && !state.optBoolean("canWalk") && !state.has("options") ->
                    replay = DebugReplay("auto 18000", live = true)
            }
            held = -1
            if (replay != null || speed > 1) sound?.stopEffects()
            update(-1)
            return true
        }
        val key = when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_W -> 8
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_S -> 2
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_A -> 4
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_D -> 6
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_A -> 5
            KeyEvent.KEYCODE_X, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B -> 0
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> 12
            else -> return super.onKeyDown(code, event)
        }
        if (event.repeatCount == 0 || key in listOf(2,4,6,8)) update(key)
        return true
    }
}

private class EffectsAudio {
    private val pool = SoundPool.Builder().setMaxStreams(12).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build()).build()
    private val tracks = Array(2) { BackgroundTrack() }
    private val streams = mutableListOf<BackgroundTrack>()
    private val loaded = mutableMapOf<String, Int>()
    private val pending = mutableMapOf<Int, MutableList<JSONArray>>()

    init {
        pool.setOnLoadCompleteListener { _, id, status ->
            val queue = pending.remove(id)
            if (status == 0) queue?.forEach { emit(id,it) }
            else loaded.values.remove(id)
        }
    }

    fun update(time: Long) {
        tracks.forEach { it.update(time) }
        streams.removeAll { it.finished }
        streams.forEach { it.update(time) }
    }

    fun play(effect: JSONArray, time: Long) {
        val channel = effect.optInt(4, 2)
        if (channel in tracks.indices) {
            tracks[channel].play(effect, time)
            return
        }
        val file = effect.getString(0)
        if (file.isEmpty()) return stopEffects()
        // Event audio can include a full song on the SE channel.
        if (effect.optBoolean(6) || effect.optLong(5) > 0 || effect.optLong(7) > 0) {
            if (streams.size >= 12) streams.removeAt(0).release()
            val stream = BackgroundTrack(loop = false)
            streams.add(stream)
            stream.play(effect, time)
            return
        }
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

    fun stopEffects() {
        streams.forEach { it.release() }
        streams.clear()
        pending.values.forEach { it.clear() }
        pool.autoPause()
    }

    fun pause() {
        pending.values.forEach { it.clear() }
        pool.autoPause()
        streams.forEach { it.pause() }
        tracks.forEach { it.pause() }
    }

    fun resume() {
        streams.forEach { it.resume() }
        tracks.forEach { it.resume() }
    }

    fun stopAll() {
        stopEffects()
        tracks.forEach { it.release() }
    }

    fun release() {
        stopAll()
        pool.setOnLoadCompleteListener(null)
        pool.release()
    }
}

// BGM and BGS stream independently. SoundPool truncates long clips.
private class BackgroundTrack(private val loop: Boolean = true) {
    val finished get() = player == null
    private var fadingOut = false
    private var fadeStart = 0L
    private var fadeDuration = 0L
    private var volume = 1f
    private var pan = 0f
    private var player: MediaPlayer? = null
    private var path = ""
    private var ready = false
    private var paused = false
    private var gain = 1f
    private var rate = 1f

    fun update(time: Long) {
        if (fadeDuration <= 0 || paused) return
        val left = fadeDuration - (time - fadeStart)
        if (left <= 0 && fadingOut) return release()
        val remaining = (left.toFloat() / fadeDuration).coerceIn(0f, 1f)
        volume = gain * (if (fadingOut) remaining else 1f - remaining)
        if (left <= 0) fadeDuration = 0
        if (ready) setVolume()
    }

    private fun setVolume() {
        player?.setVolume(volume*min(1f,1-pan), volume*min(1f,1+pan))
    }

    fun play(cue: JSONArray, time: Long) {
        val file = cue.getString(0)
        if (file.isEmpty()) {
            fadeDuration = cue.optLong(5) * 1000 / 60
            if (fadeDuration <= 0 || player == null) return release()
            fadeStart = time
            fadingOut = true
            gain = volume
            return
        }
        if (path != file) release()
        fadingOut = false
        fadeStart = time
        fadeDuration = cue.optLong(5) * 1000 / 60
        pan = cue.getInt(3)/255f
        gain = cue.getInt(1) / 100f
        volume = if (fadeDuration > 0) 0f else gain
        rate = cue.getInt(2) / 100f
        if (path == file) return applyPlayback()
        val next = MediaPlayer()
        player = next
        path = file
        try {
            next.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
            next.setDataSource(file)
            next.isLooping = loop
            if (!loop) next.setOnCompletionListener { if (it === player) release() }
            val seekMs = cue.optLong(7)
            fun startPrepared(source: MediaPlayer) {
                if (player === source) {
                    ready = true
                    applyPlayback()
                }
            }
            next.setOnPreparedListener { source ->
                if (player !== source) return@setOnPreparedListener
                if (seekMs > 0) {
                    source.setOnSeekCompleteListener { startPrepared(it) }
                    source.seekTo(seekMs, MediaPlayer.SEEK_CLOSEST)
                } else {
                    startPrepared(source)
                }
            }
            next.setOnErrorListener { source, what, extra ->
                if (source === player) {
                    Log.e("WolfRuntime", "Background playback failed ($what, $extra)")
                    release()
                }
                true
            }
            next.prepareAsync()
        } catch (failure: Exception) {
            release()
            throw failure
        }
    }

    private fun applyPlayback() {
        val current = player ?: return
        if (!ready || paused) return
        try {
            setVolume()
            current.playbackParams = PlaybackParams().setSpeed(rate).setPitch(rate)
            current.start()
            Log.i("WolfRuntime", "Background playing rate=$rate volume=$gain duration=${current.duration}")
        } catch (failure: RuntimeException) {
            Log.e("WolfRuntime", "Cannot start background track", failure)
            release()
        }
    }

    fun pause() {
        paused = true
        if (ready) player?.pause()
    }

    fun resume() {
        paused = false
        applyPlayback()
    }

    fun release() {
        fadeDuration = 0
        val previous = player
        player = null
        path = ""
        ready = false
        previous?.release()
    }
}
