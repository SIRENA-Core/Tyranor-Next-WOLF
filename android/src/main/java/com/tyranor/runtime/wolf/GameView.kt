package com.tyranor.runtime.wolf

import android.widget.EditText

import android.text.InputFilter

import android.app.AlertDialog
import android.content.Context

import android.graphics.Insets
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.SoundPool
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.WindowInsets
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.min

class GameView(private val host: LaunchActivity, root: File, private val quest: Boolean,
               audio: Boolean, private var replay: DebugReplay? = null) : View(host) {
    companion object {
        init { System.loadLibrary("wolf_android") }
        private const val MINT = 0xffe8e4dc.toInt()
        private const val DARK = 0xff0f1013.toInt()
        private const val PANEL = 0xf2181a1e.toInt()
        private const val INK = 0xffeeece8.toInt()
        private const val MUTED = 0xff8b8f97.toInt()
        private const val PAD_FADE_OUT_MS = 220L
        private const val PAD_FADE_IN_MS = 160L
        private const val AXIS_REPEAT_INITIAL_MS = 350L
        private const val AXIS_REPEAT_INTERVAL_MS = 120L
    }

    private external fun open(folder: ByteArray, cacheFolder: ByteArray, quest: Boolean, replay: Boolean,
                              saveProfile: Int): Long
    private external fun render(handle: Long, image: Bitmap, time: Long, key: Int,
                                pointerX: Int, pointerY: Int, buttons: Int): ByteArray
    private external fun frameSize(handle: Long): Int
    private external fun replayCell(handle: Long, table: Int, row: Int, field: Int): Int
    private external fun replayGlobal(handle: Long, index: Int): Int
    private external fun replayActor(handle: Long, event: Int): IntArray
    private external fun fontInfo(handle: Long): ByteArray
    private external fun submitText(handle: Long, text: String)
    private external fun setHeldKeys(handle: Long, mask: Int)
    private external fun close(handle: Long)

    private var handle = open(root.path.toByteArray(Charsets.UTF_8),
        host.cacheDir.path.toByteArray(Charsets.UTF_8), quest, replay != null, replay?.saveProfile ?: -1)
    private val frame = frameSize(handle).let { size ->
        Bitmap.createBitmap(size ushr 16, size and 0xffff, Bitmap.Config.ARGB_8888)
    }
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val pixels = Paint().apply {
        isFilterBitmap = false
        isDither = false
    }
    private val aspect = frame.width.toFloat() / frame.height
    // The game's logical height stays 480. The frame, text and pointer share its transform.
    private val screen = RectF(0f, 0f, 480f * aspect, 480f)
    private val pad = PadPainter()
    private val preferences = VirtualPadPrefs(host)
    private var padDialog: AlertDialog? = null
    private var cutout = Insets.NONE
    private var play = PlayLayout(1, 1, aspect)
    private val unitX = screen.width() / frame.width
    private val unitY = screen.height() / frame.height
    private val windowImages = mutableMapOf<String, Bitmap?>()
    private val targets = mutableListOf<Pair<RectF, Int>>()
    // TAS can rewind the VM clock. MediaPlayer state is external to the VM.
    private val sound = if (audio && replay == null) EffectsAudio(host, root) else null
    private var state = JSONObject()
    private val heldKeys = HeldKeys()
    private val pointer = GamePointer()
    private var replayPointer = PointerSample.Outside
    private val touches = heldKeys.touches
    private val directionKeys = heldKeys.directionKeys
    private var debugWindows = false
    private var running = false
    private var lastTick = 0L
    private var gameTime = 0L
    private var speed = 1
    private var fastForward = false
    private var fastForwardHold = false
    private var fastForwardCarry = 0f
    private var scaleX = 1f
    private var scaleY = 1f
    private var dx = 0f
    private var dy = 0f
    private var fpsWindowStartMs = 0L
    private var fpsFrameCount = 0
    private var displayedFps = 0
    private var lastMap = ""
    private var wasOpening = false
    private var lastOpening = ""
    private var textDialogShowing = false
    private var latchedKey = -1
    private var latchedUntil = 0L
    private var controlsHidden = false
    private var controlsAnimStart = 0L
    private var controlsAnimFrom = 1f
    private var controlsAnimTo = 1f
    private var frameScheduled = false
    private val axisRepeat: Runnable = object : Runnable {
        override fun run() {
            if (!running || handle == 0L || padDialog != null || replay != null) return
            val dir = heldKeys.axisDirection
            if (dir < 0 || state.optJSONArray("options") == null) return
            update(dir)
            postDelayed(this, AXIS_REPEAT_INTERVAL_MS)
        }
    }
    private val next: Runnable = Runnable {
        frameScheduled = false
        val now = SystemClock.uptimeMillis()
        if (replay == null && speed == 1 && now - lastTick < 10L) {
            scheduleFrame()
            return@Runnable
        }
        val held = if (latchedKey == 0) -1 else heldKeys.direction
        update(if (latchedKey == 0 && state.optBoolean("canWalk")
            && state.optJSONArray("options") == null && state.optString("message").isEmpty()) 0
            else if (state.optBoolean("canWalk")
            && state.optJSONArray("options") == null && state.optString("message").isEmpty()) held else -1)
    }

    private fun scheduleFrame() {
        if (!frameScheduled) {
            frameScheduled = true
            postOnAnimation(next)
        }
    }

    private fun clearLatch() {
        latchedKey = -1
        latchedUntil = 0L
    }

    private fun latchMask(now: Long): Int {
        if (latchedKey < 0) return 0
        if (now >= latchedUntil || !state.optBoolean("canWalk") ||
            state.optJSONArray("options") != null || state.optString("message").isNotEmpty()) {
            clearLatch()
            return 0
        }
        return when (latchedKey) {
            0 -> 1 shl 11
            12 -> 1 shl 12
            else -> 0
        }
    }

    init {
        isFocusableInTouchMode = true
        requestFocus()
        keepScreenOn = true
        applyDisplayPrefs()
        loadFonts()
    }

    private fun applyDisplayPrefs() {
        pixels.isFilterBitmap = !preferences.pixelSharp
        pixels.isDither = false
        if (!preferences.showFps) {
            fpsWindowStartMs = 0L
            fpsFrameCount = 0
            displayedFps = 0
        }
    }

    private fun loadFonts() {
        val faces = arrayOfNulls<Typeface>(4)
        val specs = runCatching { JSONArray(fontInfo(handle).decodeToString()) }.getOrNull()
        for (i in 0 until 4) {
            val spec = specs?.optJSONObject(i) ?: continue
            val path = spec.optString("path", "")
            val name = spec.optString("name", "")
            faces[i] = if (path.isNotEmpty()) {
                runCatching { Typeface.createFromFile(File(path)) }.getOrNull()
            } else if (name.isNotEmpty()) {
                runCatching { Typeface.create(name, Typeface.NORMAL) }.getOrNull()
            } else null
            if (BuildConfig.DEBUG) Log.i("WolfRuntime",
                "Font $i name=$name path=$path loaded=${faces[i] != null}")
        }
        CaptionRaster.setFonts(faces)
    }

    fun resumeGame() {
        lastTick = SystemClock.uptimeMillis()
        fpsWindowStartMs = 0L
        fpsFrameCount = 0
        running = true
        if (padDialog != null) return
        sound?.resume()
        update(-1)
    }

    fun pauseGame() {
        running = false
        fpsWindowStartMs = 0L
        fpsFrameCount = 0
        clearHeldKeys()
        frameScheduled = false
        removeCallbacks(next)
        sound?.pause()
    }

    fun release() {
        pauseGame()
        padDialog?.dismiss()
        windowImages.clear()
        CaptionRaster.clearIcons()
        sound?.release()
        if (handle != 0L) close(handle)
        handle = 0
    }

    private fun stopReplay() {
        replay = null
        replayPointer = PointerSample.Outside
        speed = 1
        fastForward = false
        fastForwardHold = false
        fastForwardCarry = 0f
        if (handle != 0L) setHeldKeys(handle, 0)
        lastTick = SystemClock.uptimeMillis()
    }

    private fun showTextInput(maxLength: Int) {
        if (textDialogShowing || handle == 0L) return
        textDialogShowing = true
        val input = EditText(host)
        input.filters = arrayOf(InputFilter.LengthFilter(maxLength.coerceIn(1, 256)))
        input.setSingleLine(true)
        // Submitting can synchronously open another prompt. The old
        // dialog's later onDismiss must not submit that prompt as well.
        var submitted = false
        fun finish(text: String) {
            if (submitted || handle == 0L) return
            submitted = true
            textDialogShowing = false
            submitText(handle, text)
            update(-1)
        }
        val dialog = AlertDialog.Builder(host)
            .setTitle(R.string.wolf_text_input)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ -> finish(input.text.toString()) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish("") }
            .setOnCancelListener { finish("") }
            .create()
        dialog.setOnDismissListener { finish(input.text.toString()) }
        dialog.show()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        input.requestFocus()
    }

    private fun syncHeldKeys() {
        if (handle != 0L && replay == null) {
            val now = SystemClock.uptimeMillis()
            setHeldKeys(handle, heldKeys.mask or latchMask(now))
        }
    }

    private fun clearHeldKeys() {
        fastForwardHold = false
        fastForwardCarry = 0f
        clearLatch()
        cancelAxisRepeat()
        heldKeys.clear()
        pointer.clear()
        syncHeldKeys()
    }

    private fun scheduleAxisRepeat() {
        removeCallbacks(axisRepeat)
        if (heldKeys.axisDirection >= 0) postDelayed(axisRepeat, AXIS_REPEAT_INITIAL_MS)
    }

    private fun cancelAxisRepeat() {
        removeCallbacks(axisRepeat)
    }

    private fun setVirtualControlsHidden(hidden: Boolean) {
        if (controlsHidden == hidden) return
        controlsHidden = hidden
        controlsAnimFrom = currentControlsVisibility()
        controlsAnimTo = if (hidden) 0f else 1f
        controlsAnimStart = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    private fun currentControlsVisibility(): Float {
        if (controlsAnimFrom == controlsAnimTo) return controlsAnimTo
        val duration = if (controlsAnimTo < controlsAnimFrom) PAD_FADE_OUT_MS else PAD_FADE_IN_MS
        val elapsed = (SystemClock.uptimeMillis() - controlsAnimStart).coerceAtLeast(0L)
        if (elapsed >= duration) {
            controlsAnimFrom = controlsAnimTo
            return controlsAnimTo
        }
        val t = elapsed.toFloat() / duration
        val eased = 1f - (1f - t) * (1f - t)
        return controlsAnimFrom + (controlsAnimTo - controlsAnimFrom) * eased
    }

    private fun currentControlsAlpha(): Float =
        (currentControlsVisibility() * preferences.opacityAlpha).coerceIn(0f, 1f)

    private fun isFastForwardActive(): Boolean =
        replay == null && !quest && (speed > 1 || fastForward || fastForwardHold)

    private fun displaySpeedLabel(): String = when {
        replay != null || quest -> "1×"
        speed > 1 -> "${speed}×"
        fastForward || fastForwardHold -> VirtualPadPrefs.formatSpeed(preferences.fastForwardRate)
        else -> "1×"
    }

    private fun processFrameResult(time: Long): Int {
        if (state.optBoolean("quit")) {
            if (BuildConfig.DEBUG && replay != null) Log.e("WolfTAS","FAIL ${replay?.position} unexpected exit")
            host.finish()
            return -1
        }
        if (state.optBoolean("returnedToTitle")) sound?.stopAll()
        sound?.update(time)
        val opening = state.has("openingFrame")
        if (wasOpening && !opening) sound?.stopEffects()
        wasOpening = opening
        if (BuildConfig.DEBUG) logFrame(opening)
        val allowEffects = replay == null && !isFastForwardActive()
        state.optJSONArray("sounds")?.let { list ->
            for (i in 0 until list.length()) {
                val cue = list.getJSONArray(i)
                if (cue.optInt(4) != 2 || allowEffects) sound?.play(cue, time)
            }
        }
        if (replay == null && state.has("textInput")) {
            showTextInput(state.optInt("textInput", 32))
            return 0
        }
        return 1
    }

    private fun update(key: Int) {
        if (!running || handle == 0L || padDialog != null) return
        frameScheduled = false
        removeCallbacks(next)
        try {
            val now = SystemClock.uptimeMillis()
            var input = key
            var extraFastForwardStep = 0L
            var extraFastForwardCount = 0
            val script = if (BuildConfig.DEBUG) replay else null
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
                if (step == null) stopReplay() else if (step.text != null) {
                    submitText(handle, step.text)
                } else if (step.pointer != null) {
                    replayPointer = step.pointer
                } else if (step.heldMask >= 0) {
                    setHeldKeys(handle, step.heldMask)
                } else {
                    gameTime += step.milliseconds
                    input = step.key
                }
            } else if (script == null) {
                val elapsed = (now - lastTick).coerceAtLeast(0L)
                if (speed > 1) {
                    gameTime += minOf(500L, elapsed * speed)
                } else if ((fastForward || fastForwardHold) && !quest) {
                    val stepElapsed = elapsed.coerceAtMost(100L)
                    fastForwardCarry += preferences.fastForwardRate.coerceIn(1.5f, 4f)
                    val totalSteps = fastForwardCarry.toInt().coerceIn(1, 4)
                    fastForwardCarry -= totalSteps
                    gameTime += stepElapsed
                    extraFastForwardStep = stepElapsed
                    extraFastForwardCount = totalSteps - 1
                } else {
                    fastForwardCarry = 0f
                    gameTime += elapsed
                }
                syncHeldKeys()
            }
            lastTick = now
            val point = if (replay != null) replayPointer else pointer.read(gameTime)
            state = JSONObject(render(handle, frame, gameTime, input,
                point.x, point.y, point.buttons).decodeToString())
            val firstOutcome = processFrameResult(gameTime)
            if (firstOutcome < 0) return
            if (firstOutcome > 0 && extraFastForwardStep > 0L && extraFastForwardCount > 0) {
                for (stepIndex in 0 until extraFastForwardCount) {
                    if (!running || handle == 0L || padDialog != null || textDialogShowing) break
                    gameTime += extraFastForwardStep
                    syncHeldKeys()
                    val extraPoint = pointer.read(gameTime)
                    state = JSONObject(render(handle, frame, gameTime, -1,
                        extraPoint.x, extraPoint.y, extraPoint.buttons).decodeToString())
                    val outcome = processFrameResult(gameTime)
                    if (outcome < 0) return
                    if (outcome == 0) break
                }
            }
            invalidate()
            if (replay != null || state.optBoolean("active") || heldKeys.direction >= 0 || latchedKey >= 0) scheduleFrame()
            else if (state.has("map")) postDelayed(next, if (isFastForwardActive()) 90L else 180L)
        } catch (e: Exception) {
            if (BuildConfig.DEBUG && replay != null) Log.e("WolfTAS","FAIL ${replay?.position} ${e.message}")
            host.showError(e)
        }
    }

    private fun logFrame(opening: Boolean) {
        val map = state.optString("map", state.optString("startupMap"))
        if (map != lastMap) {
            Log.i("WolfRuntime", "Map $map size=" + frame.width + "x" + frame.height + " deferred=${state.optJSONArray("deferred")} parallel=${state.optJSONArray("parallelIssues")}")
            lastMap = map
        }
        if (opening) {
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
            lastOpening = ""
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

    // The session supplies validated filenames and vertical frame counts.
    // UI animation follows the same logical clock as replay and fast-forward.
    private fun Canvas.drawSkin(key: String, bounds: RectF? = null, origin: PointF? = null): Boolean {
        val spec = state.optJSONObject("windowArt")?.optJSONArray(key) ?: return false
        if (spec.length() < 2) return false
        val path = spec.optString(0, "")
        if (path.isEmpty()) return false
        val count = spec.optInt(1, 0)
        if (count !in 1..1024) return false
        if (!windowImages.containsKey(path)) {
            if (windowImages.size >= 8) windowImages.clear()
            windowImages[path] = try { BitmapFactory.decodeFile(path) } catch (_: Exception) { null }
            if (windowImages[path] == null) Log.w("WolfRuntime", "Cannot decode $key window image")
        }
        val image = windowImages[path] ?: return false
        if (image.width <= 0 || image.height <= 0 || image.height % count != 0) return false
        val w = image.width
        val h = image.height / count
        if (h <= 0) return false
        val start = (state.optInt("uiFrame") / 8 % count) * h
        if (origin != null) {
            val offset = state.optJSONArray("pauseOffset")
            val x = offset?.optInt(0, -1) ?: -1
            val y = offset?.optInt(1, -1) ?: -1
            val cx = if (x == -1) screen.centerX() else origin.x + x * unitX
            val anchor = if (y == -1) screen.bottom - (h + 2) * unitY else origin.y + y * unitY
            // Keep a visible prompt readable at the bottom edge. Never bring
            // a deliberately offscreen anchor back into the viewport.
            val top = if (screen.contains(cx, anchor)) min(anchor, screen.bottom - h * unitY) else anchor
            val half = w * unitX / 2
            drawBitmap(image, Rect(0, start, w, start + h), RectF(cx - half, top, cx + half, top + h * unitY), pixels)
            return true
        }
        requireNotNull(bounds)
        // Keep the corners at game resolution, stretch only the interior.
        val bx = min(w / 3, (bounds.width() / unitX / 2).toInt())
        val by = min(h / 3, (bounds.height() / unitY / 2).toInt())
        val srcX = intArrayOf(0, bx, w - bx, w)
        val srcY = intArrayOf(start, start + by, start + h - by, start + h)
        val dstX = floatArrayOf(bounds.left, bounds.left + bx * unitX, bounds.right - bx * unitX, bounds.right)
        val dstY = floatArrayOf(bounds.top, bounds.top + by * unitY, bounds.bottom - by * unitY, bounds.bottom)
        for (j in 0..2) for (i in 0..2) {
            if (srcX[i] == srcX[i + 1] || srcY[j] == srcY[j + 1]) continue
            drawBitmap(image, Rect(srcX[i], srcY[j], srcX[i + 1], srcY[j + 1]),
                RectF(dstX[i], dstY[j], dstX[i + 1], dstY[j + 1]), pixels)
        }
        return true
    }

    private fun Canvas.message(text: String) {
        val centered = state.optBoolean("centered")
        val layoutSpec = state.optJSONArray("messageLayout")
        val origin = layoutSpec?.takeUnless { it.getInt(0) == -1 && it.getInt(1) == -1 }
        val fontSize = layoutSpec?.optInt(2)?.takeIf { it > 0 }?.let { it * unitY }
        val lines = state.optJSONArray("messageRuns")
        if (!debugWindows && lines != null &&
            (origin != null || state.optBoolean("messageIcons") || state.optBoolean("messageStyled"))) {
            val size = fontSize ?: 20f
            val originX = origin?.getInt(0)?.takeUnless { it == -1 }
            val originY = origin?.getInt(1)?.takeUnless { it == -1 }
            val bare = originX == null && originY == null && state.optInt("face", -1) == 0 && state.has("openingFrame")
            val x = originX?.let { screen.left + it * unitX } ?: (screen.left + 14f)
            val wrapWidth = min(screen.width() - 76f, screen.right - x - 16f).coerceAtLeast(64f)
            paint.textAlign = Paint.Align.LEFT
            paint.textSize = size
            paint.color = android.graphics.Color.WHITE
            val rendered = mutableListOf<JSONArray>()
            for (i in 0 until lines.length()) {
                val row = lines.getJSONArray(i)
                if (originX == null || originY == null) rendered.addAll(CaptionRaster.wrap(row, paint, wrapWidth))
                else rendered.add(row)
            }
            val top = originY?.let { screen.top + it * unitY }
                ?: (screen.bottom - 16f - rendered.size * size * 1.2f)
            if (originX == null && originY == null && !bare) {
                window(RectF(screen.left + 4f, top - 10f, screen.right - 4f, screen.bottom - 4f))
            }
            for ((i, runs) in rendered.withIndex()) {
                val left = if (centered) screen.centerX() - CaptionRaster.measure(runs, paint) / 2 else x
                CaptionRaster.draw(this, runs, left, top + size * (0.1f + 1.2f * i), paint, true, 2f * unitY)
            }
            if (!bare) drawSkin("pause", origin = PointF(x, top))
            return
        }
        val bare = !debugWindows && state.optInt("face", -1) == 0 && state.has("openingFrame")
        val previousTypeface = paint.typeface
        paint.typeface = CaptionRaster.typeface(0)
        paint.textSize = if (debugWindows) 17f else fontSize ?: 17f
        paint.textAlign = Paint.Align.LEFT
        paint.color = INK
        val textWidth = (screen.width().toInt() - 76).coerceAtLeast(1)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, textWidth)
            .setAlignment(if (centered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false).build()
        val top = screen.bottom - 38f - layout.height
        if (!bare) {
            val bounds = RectF(14f, top - 18f, screen.right - 14f, screen.bottom - 12f)
            if (debugWindows) box(bounds, PANEL) else window(bounds)
        }
        paint.color = if (debugWindows) INK else android.graphics.Color.WHITE
        if (!debugWindows) paint.setShadowLayer(1f, 1f, 1f, android.graphics.Color.BLACK)
        save()
        translate(36f, top)
        layout.draw(this)
        restore()
        paint.clearShadowLayer()
        paint.typeface = previousTypeface
        if (debugWindows) label("▾", screen.right - 36f, screen.bottom - 30f, 18f, MINT, true)
        else if (!bare) drawSkin("pause", origin = PointF(36f, top))
    }

    private fun Canvas.window(bounds: RectF) {
        box(bounds, 0xe0000000.toInt(), 0f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = 0xffdcdcdc.toInt()
        drawRect(bounds, paint)
        paint.style = Paint.Style.FILL
    }

    private fun Canvas.menu(list: JSONArray) {
        val rows = state.optJSONArray("optionRuns")
        if (debugWindows || rows == null) return fallbackMenu(list)
        val selected = state.optInt("selection")
        val first = selected / 7 * 7
        val end = min(rows.length(), first + 7)
        val base = state.optInt("menuSize").takeIf { it > 0 }?.let { it * unitY } ?: 20f
        val step = base + 9f
        val pad = 9f
        val configured = state.optJSONObject("windowArt")?.optBoolean("configured") == true
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = base
        var widest = 0f
        for (i in first until end) widest = maxOf(widest, CaptionRaster.measure(rows.getJSONArray(i), paint))
        val inset = 5f
        val width = min(widest + 2 * inset, screen.width() - 28f)
        val size = base * min(1f, (width - 2 * inset) / widest.coerceAtLeast(1f))
        // Native menu positions use a normalized 640 x 480 coordinate space.
        val x = screen.left + state.optDouble("menuX", 320.0).toFloat() * screen.width() / 640f
        val height = (end - first) * step + pad * 2
        // Scripts can position the built-in choices offscreen and draw their own pictures.
        val top = if (state.has("menuY")) screen.top + state.getDouble("menuY").toFloat() else screen.bottom - height
        val left = x - width / 2
        val bounds = RectF(left - 8, top, left + width + 8, top + height)
        if (!RectF.intersects(bounds, screen)) return
        if (state.optBoolean("window") && !drawSkin("frame", bounds) && !configured) window(bounds)
        for (i in first until end) {
            val cy = top + pad + (i - first + 0.5f) * step
            val hit = RectF(left - 6, cy - step / 2, left + width + 6, cy + step / 2)
            if (hit.intersect(screen)) targets.add(hit to 100+i)
            if (selected == i) {
                val half = (base + 3f) / 2
                val cursor = RectF(left, cy - half, left + width, cy + half)
                if (!drawSkin("cursor", cursor) && !configured) box(cursor, 0xff14254d.toInt(), 2f)
            }
            paint.textSize = size
            val color = state.optJSONArray("colors")?.optInt(i, -1) ?: -1
            paint.color = if (color < 0) INK else color or 0xff000000.toInt()
            CaptionRaster.draw(this, rows.getJSONArray(i), left + inset, cy - size / 2, paint, false)
        }
    }

    private fun Canvas.fallbackMenu(list: JSONArray) {
        val selected = state.optInt("selection")
        val count = list.length()
        val first = selected / 7 * 7
        val end = min(count, first + 7)
        val step = 30f
        val last = screen.bottom - 26f
        val x = screen.centerX()
        val firstCenter = last - (end - first - 1) * step
        box(RectF(x-88, firstCenter-20, x+88, firstCenter+(end-first-1)*step+20), PANEL)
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

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val safe = insets.getInsets(WindowInsets.Type.displayCutout())
        if (safe != cutout) {
            cutout = safe
            arrange()
        }
        return super.onApplyWindowInsets(insets)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        arrange()
    }

    private fun arrange() {
        applyDisplayPrefs()
        if (width == 0 || height == 0) return
        play = PlayLayout(width, height, aspect, preferences.size, preferences.position,
            cutout.left, cutout.top, cutout.right, cutout.bottom)
        if (preferences.fillScreen) {
            dx = cutout.left.toFloat()
            dy = cutout.top.toFloat()
            scaleX = play.w / screen.width()
            scaleY = play.h / screen.height()
        } else {
            dx = play.gameX
            dy = play.gameY
            val fitScale = play.gameHeight / screen.height()
            scaleX = fitScale
            scaleY = fitScale
        }
        targets.clear()
        invalidate()
    }

    private fun configurePad() {
        if (padDialog != null || !running) return
        clearHeldKeys()
        removeCallbacks(next)
        sound?.pause()
        val dialog = preferences.dialog(
            activeSpeed = if (fastForward) preferences.fastForwardRate else 1f,
            fastForwardAvailable = replay == null && !quest,
            onSpeedSelect = { rate ->
                if (replay == null && !quest) {
                    fastForward = rate > 1f
                    fastForwardCarry = 0f
                    if (fastForward) sound?.stopEffects()
                }
            },
            quickSaveAvailable = replay == null && !quest && handle != 0L,
            hasQuickSave = handle != 0L && QuickSaveBridge.hasQuickSave(handle),
            onQuickSave = { handle != 0L && QuickSaveBridge.quickSave(handle) },
            onQuickLoad = {
                val ok = handle != 0L && QuickSaveBridge.quickLoad(handle)
                if (ok) {
                    sound?.stopAll()
                    lastMap = ""
                    lastOpening = ""
                }
                ok
            },
            onChange = ::arrange
        )
        padDialog = dialog
        dialog.setOnDismissListener {
            preferences.save()
            padDialog = null
            if (running && handle != 0L) resumeGame()
        }
        dialog.show()
    }

    private fun drawFastForwardBadge(canvas: Canvas) {
        if (!isFastForwardActive()) return
        val r = play.settings.r
        if (r <= 0f) return
        val cx = play.padX
        val cy = play.settings.y
        val halfH = r * 0.62f
        val halfW = min(play.debugWidth * 0.5f, r * 1.32f).coerceAtLeast(halfH * 1.45f)
        val rect = RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        canvas.box(rect, 0xd91c1e23.toInt(), halfH)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (r * 0.045f).coerceAtLeast(1f)
        paint.color = MINT
        canvas.drawRoundRect(rect, halfH, halfH, paint)
        paint.style = Paint.Style.FILL
        paint.isFakeBoldText = true
        canvas.label(displaySpeedLabel(), cx, cy, r * 0.70f, MINT, true)
        paint.isFakeBoldText = false
    }

    private fun feedback() {
        if (preferences.vibration) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun toggleWindows() {
        debugWindows = !debugWindows
        Log.i("WolfRuntime", "Debug windows=$debugWindows")
        invalidate()
    }

    private fun recordFpsFrame() {
        if (!preferences.showFps || !running || padDialog != null) return
        val now = SystemClock.uptimeMillis()
        if (fpsWindowStartMs == 0L) {
            fpsWindowStartMs = now
            fpsFrameCount = 0
            return
        }
        fpsFrameCount++
        val elapsed = now - fpsWindowStartMs
        if (elapsed >= 500L) {
            val instant = (fpsFrameCount * 1000f) / elapsed
            displayedFps = if (displayedFps == 0) {
                (instant + 0.5f).toInt()
            } else {
                (displayedFps * 0.4f + instant * 0.6f + 0.5f).toInt()
            }.coerceIn(0, 999)
            fpsWindowStartMs = now
            fpsFrameCount = 0
        }
    }

    private fun drawFpsBadge(canvas: Canvas) {
        if (!preferences.showFps) return
        val r = play.settings.r
        if (r <= 0f) return
        val halfH = r * 0.56f
        val cy = if (isFastForwardActive()) {
            play.settings.y + r * 0.62f + halfH + (r * 0.28f)
        } else {
            play.settings.y
        }
        val text = if (displayedFps > 0) "$displayedFps FPS" else "-- FPS"
        val previousTypeface = paint.typeface
        paint.typeface = Typeface.MONOSPACE
        paint.isFakeBoldText = false
        paint.textSize = r * 0.56f
        val textWidth = paint.measureText(text)
        val halfW = (textWidth * 0.5f + halfH * 0.72f).coerceAtLeast(halfH * 1.65f)
        val left = (play.padX - halfW).coerceAtLeast(cutout.left + 4f)
        val cx = left + halfW
        val rect = RectF(left, cy - halfH, left + halfW * 2f, cy + halfH)
        canvas.box(rect, 0xcc181a1e.toInt(), halfH)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (r * 0.04f).coerceAtLeast(1f)
        paint.color = 0xff343740.toInt()
        canvas.drawRoundRect(rect, halfH, halfH, paint)
        paint.style = Paint.Style.FILL
        canvas.label(text, cx, cy, r * 0.56f, 0xffc8c6c0.toInt(), true)
        paint.isFakeBoldText = false
        paint.typeface = previousTypeface
    }

    override fun onDraw(canvas: Canvas) {
        recordFpsFrame()
        canvas.drawColor(DARK)
        targets.clear()
        canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(scaleX, scaleY)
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
        canvas.restore()
        pad.draw(canvas, play, touches.values, currentControlsAlpha())
        drawFastForwardBadge(canvas)
        drawFpsBadge(canvas)
        if (controlsAnimFrom != controlsAnimTo) postInvalidateOnAnimation()
    }

    private fun point(event: MotionEvent, index: Int, buttons: Int): PointerSample =
        PointerSample.fromViewport(
            ((event.getX(index) - dx) / scaleX - screen.left) / screen.width(),
            ((event.getY(index) - dy) / scaleY - screen.top) / screen.height(),
            frame.width, frame.height, buttons
        )

    private fun buttons(event: MotionEvent, index: Int): Int =
        if (event.getToolType(index) == MotionEvent.TOOL_TYPE_MOUSE) event.buttonState and 7 else 1

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (padDialog != null) return true
        if (replay == null && event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) {
            val sample = when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_EXIT -> PointerSample.Outside
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE,
                MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE ->
                    point(event, 0, buttons(event, 0))
                else -> return super.onGenericMotionEvent(event)
            }
            if (pointer.hover(sample)) update(-1)
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_MOVE &&
            (event.source and InputDevice.SOURCE_CLASS_JOYSTICK) != 0) {
            val previousDir = heldKeys.direction
            val hatChanged = heldKeys.updateAxis(
                HeldKeys.AXIS_HAT,
                event.getAxisValue(MotionEvent.AXIS_HAT_X),
                event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            )
            val stickChanged = heldKeys.updateAxis(
                HeldKeys.AXIS_STICK,
                event.getAxisValue(MotionEvent.AXIS_X),
                event.getAxisValue(MotionEvent.AXIS_Y)
            )
            if (hatChanged || stickChanged) {
                val currentDir = heldKeys.direction
                if (heldKeys.axisDirection >= 0) {
                    setVirtualControlsHidden(true)
                    syncHeldKeys()
                    if (currentDir != previousDir) {
                        if (frameScheduled && state.optBoolean("canWalk")) invalidate()
                        else update(currentDir)
                    }
                    scheduleAxisRepeat()
                } else {
                    cancelAxisRepeat()
                    syncHeldKeys()
                    if (currentDir != previousDir) {
                        if (frameScheduled && state.optBoolean("canWalk")) invalidate()
                        else update(currentDir)
                    }
                }
            }
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (padDialog != null) return true
        val index = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = event.getX(index)
                val y = event.getY(index)
                val id = event.getPointerId(index)
                val button = play.hit(x, y)
                if (button == PlayLayout.SETTINGS) {
                    setVirtualControlsHidden(false)
                    configurePad()
                    return true
                }
                if (controlsHidden && event.getToolType(index) != MotionEvent.TOOL_TYPE_MOUSE) {
                    setVirtualControlsHidden(false)
                    if (button != null) return true
                }
                val key = button ?: targets.firstOrNull {
                    it.first.contains((x - dx) / scaleX, (y - dy) / scaleY)
                }?.second
                if (key != null) {
                    clearLatch()
                    touches[id] = key
                    if (button != null && key >= 0) feedback()
                    if (key == 0 || key == 12) {
                        if (state.optJSONArray("options") == null &&
                            state.optString("message").isEmpty()) {
                            latchedKey = key
                            latchedUntil = SystemClock.uptimeMillis() + 180L
                        }
                    }
                    syncHeldKeys()
                    if (key >= 0) {
                        if (key in directionKeys && frameScheduled && state.optBoolean("canWalk")) {
                            invalidate()
                        } else {
                            update(key)
                        }
                    }
                } else {
                    val down = point(event, index, buttons(event, index))
                    if (pointer.down(id, down)) {
                        if (BuildConfig.DEBUG && replay != null) {
                            Log.i("WolfTAS", "CANCEL ${replay?.position}")
                            stopReplay()
                        }
                        // Preserve tap-to-confirm unless the script polls the cursor.
                        val confirm = down.buttons == 1 && !state.has("options") &&
                            !state.optBoolean("usesPointer")
                        if (confirm) touches[id] = 5
                        update(if (confirm) 5 else -1)
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val id = event.getPointerId(i)
                    if (pointer.move(id, point(event, i, buttons(event, i)))) update(-1)
                    val previous = touches[id] ?: continue
                    if (previous != -1 && previous !in directionKeys) continue
                    val key = play.direction(event.getX(i), event.getY(i), previous) ?: -1
                    if (key == previous) continue
                    touches.remove(id)
                    touches[id] = key
                    syncHeldKeys()
                    if (key >= 0) {
                        feedback()
                        if (frameScheduled && state.optBoolean("canWalk")) invalidate()
                        else update(key)
                    } else if (previous in directionKeys) {
                        if (frameScheduled && state.optBoolean("canWalk")) invalidate()
                        else update(touches.values.lastOrNull { it in directionKeys } ?: -1)
                    } else invalidate()
                }
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                val id = event.getPointerId(index)
                val released = touches.remove(id)
                val pointerUp = pointer.up(id, point(event, index, 0))
                syncHeldKeys()
                if (pointerUp) update(-1)
                else if (released != null && released in directionKeys) {
                    if (frameScheduled && state.optBoolean("canWalk")) invalidate()
                    else update(touches.values.lastOrNull { it in directionKeys } ?: -1)
                } else if (latchedKey >= 0) {
                    scheduleFrame()
                    invalidate()
                } else invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                pointer.clear()
                touches.clear()
                syncHeldKeys()
                if (replay == null) update(-1) else invalidate()
            }
        }
        return true
    }

    private fun remapGamepadCode(code: Int): Int {
        if (!preferences.swapGamepadAB) return code
        return when (code) {
            KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_BUTTON_B
            KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BUTTON_A
            else -> code
        }
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (BuildConfig.DEBUG && code == KeyEvent.KEYCODE_F8) {
            if (event.repeatCount == 0) toggleWindows()
            return true
        }
        if (BuildConfig.DEBUG && !quest && (code == KeyEvent.KEYCODE_F6 || code == KeyEvent.KEYCODE_F7)) {
            if (event.repeatCount != 0) return true
            clearHeldKeys()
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
            if (replay != null || speed > 1) sound?.stopEffects()
            update(-1)
            return true
        }
        if (code == KeyEvent.KEYCODE_BUTTON_R1) {
            if (event.repeatCount != 0 || !running || handle == 0L || padDialog != null ||
                replay != null || quest) return true
            setVirtualControlsHidden(true)
            fastForward = !fastForward
            if (fastForward) sound?.stopEffects()
            update(-1)
            return true
        }
        if (code == KeyEvent.KEYCODE_BUTTON_L1) {
            if (event.repeatCount != 0 || !running || handle == 0L || padDialog != null ||
                replay != null || quest) return true
            setVirtualControlsHidden(true)
            if (!fastForwardHold) {
                fastForwardHold = true
                sound?.stopEffects()
                update(-1)
            }
            return true
        }
        val mappedCode = remapGamepadCode(code)
        val previousDir = heldKeys.direction
        val key = heldKeys.press(mappedCode, event.repeatCount != 0, state.optJSONArray("options") != null)
            ?: return super.onKeyDown(code, event)
        setVirtualControlsHidden(true)
        if (key >= 0) {
            if (event.repeatCount == 0 && key in directionKeys && previousDir == key) {
                syncHeldKeys()
            } else {
                update(key)
            }
        }
        return true
    }

    override fun onKeyUp(code: Int, event: KeyEvent): Boolean {
        if (code == KeyEvent.KEYCODE_BUTTON_R1) return true
        if (code == KeyEvent.KEYCODE_BUTTON_L1) {
            if (fastForwardHold) {
                fastForwardHold = false
                invalidate()
            }
            return true
        }
        val mappedCode = remapGamepadCode(code)
        val released = heldKeys.release(mappedCode) ||
            (mappedCode != code && heldKeys.release(code))
        if (!released) return super.onKeyUp(code, event)
        syncHeldKeys()
        return true
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) {
            requestFocus()
        } else {
            clearHeldKeys()
            invalidate()
        }
    }
}

private class EffectsAudio(private val context: Context, private val gameDir: File) {
    private val pool = SoundPool.Builder().setMaxStreams(12).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build()).build()
    private val tracks = Array(2) { BackgroundTrack(context, gameDir) }
    private val streams = mutableListOf<BackgroundTrack>()
    private val loaded = mutableMapOf<String, Int>()
    private val pending = mutableMapOf<Int, MutableList<JSONArray>>()
    private var pausedByHost = false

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
            val stream = BackgroundTrack(context, gameDir, loop = false)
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
        pausedByHost = false
    }

    fun pause() {
        pending.values.forEach { it.clear() }
        pool.autoPause()
        pausedByHost = true
        streams.forEach { it.pause() }
        tracks.forEach { it.pause() }
    }

    fun resume() {
        if (pausedByHost) {
            pool.autoResume()
            pausedByHost = false
        }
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
private class BackgroundTrack(
    private val context: Context,
    private val gameDir: File,
    private val loop: Boolean = true
) {
    companion object {
        private const val TICK_INTERVAL_MS = 16L
        private const val SWITCH_FADE_OUT_MS = 180L
    }

    val finished get() = player == null && outgoingPlayer == null && (midiTrack == null || midiTrack!!.finished)
    private val handler = Handler(Looper.getMainLooper())
    private var tickerScheduled = false
    private var fadingOut = false
    private var fadeStartMs = 0L
    private var fadeDurationMs = 0L
    private var fadeFromVolume = 1f
    private var fadeTargetVolume = 1f
    private var volume = 1f
    private var pan = 0f
    private var player: MediaPlayer? = null
    private var midiTrack: MidiSynthTrack? = null
    private var path = ""
    private var ready = false
    private var paused = false
    private var gain = 1f
    private var rate = 1f
    private var loopPoints: OggLoopPoints? = null
    private var seekingLoop = false
    private var outgoingPlayer: MediaPlayer? = null
    private var outgoingStartMs = 0L
    private var outgoingDurationMs = 0L
    private var outgoingFromVolume = 0f
    private var outgoingPan = 0f

    private val ticker: Runnable = object : Runnable {
        override fun run() {
            tickerScheduled = false
            if (paused) return
            val now = SystemClock.uptimeMillis()
            stepOutgoingFade(now)
            stepFade(now)
            pollLoopPoint()
            if (needsTicker()) scheduleTicker()
        }
    }

    fun update(@Suppress("UNUSED_PARAMETER") time: Long) {
        if (paused) return
        val now = SystemClock.uptimeMillis()
        stepOutgoingFade(now)
        stepFade(now)
        pollLoopPoint()
        if (needsTicker()) scheduleTicker()
    }

    private fun needsTicker(): Boolean {
        if (paused) return false
        return outgoingPlayer != null ||
            (player != null && fadeDurationMs > 0L) ||
            (player != null && ready && loopPoints?.loopEndMs != null)
    }

    private fun scheduleTicker() {
        if (!tickerScheduled && needsTicker()) {
            tickerScheduled = true
            handler.postDelayed(ticker, TICK_INTERVAL_MS)
        }
    }

    private fun cancelTicker() {
        tickerScheduled = false
        handler.removeCallbacks(ticker)
    }

    private fun smoothStep(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun stepFade(now: Long) {
        if (player == null || fadeDurationMs <= 0L || paused) return
        val elapsed = (now - fadeStartMs).coerceAtLeast(0L)
        if (elapsed >= fadeDurationMs) {
            if (fadingOut) {
                releaseCurrent()
                return
            }
            volume = fadeTargetVolume
            fadeDurationMs = 0L
            if (ready) setVolume()
            return
        }
        val progress = smoothStep(elapsed.toFloat() / fadeDurationMs)
        volume = (fadeFromVolume + (fadeTargetVolume - fadeFromVolume) * progress).coerceIn(0f, 1f)
        if (ready) setVolume()
    }

    private fun stepOutgoingFade(now: Long) {
        val outgoing = outgoingPlayer ?: return
        val elapsed = (now - outgoingStartMs).coerceAtLeast(0L)
        if (outgoingDurationMs <= 0L || elapsed >= outgoingDurationMs) {
            releaseOutgoing()
            return
        }
        val remaining = 1f - smoothStep(elapsed.toFloat() / outgoingDurationMs)
        val outVol = (outgoingFromVolume * remaining).coerceIn(0f, 1f)
        runCatching {
            outgoing.setVolume(outVol * min(1f, 1 - outgoingPan), outVol * min(1f, 1 + outgoingPan))
        }
    }

    private fun pollLoopPoint() {
        val current = player ?: return
        if (!ready || paused || seekingLoop) return
        val points = loopPoints ?: return
        val endMs = points.loopEndMs ?: return
        val position = runCatching {
            if (current.isPlaying) current.currentPosition.toLong() else -1L
        }.getOrDefault(-1L)
        if (position >= endMs) seekToLoopStart(current, points.loopStartMs)
    }

    private fun seekToLoopStart(current: MediaPlayer, loopStartMs: Long) {
        if (player !== current || !ready || paused || seekingLoop) return
        seekingLoop = true
        try {
            current.setOnSeekCompleteListener { source ->
                if (player !== source) return@setOnSeekCompleteListener
                seekingLoop = false
                if (ready && !paused) {
                    runCatching {
                        if (!source.isPlaying) source.start()
                    }
                }
            }
            current.seekTo(loopStartMs, MediaPlayer.SEEK_CLOSEST)
        } catch (failure: RuntimeException) {
            seekingLoop = false
            Log.w("WolfRuntime", "Failed to seek OGG loop point", failure)
        }
    }

    private fun setVolume() {
        player?.setVolume(volume * min(1f, 1 - pan), volume * min(1f, 1 + pan))
    }

    fun play(cue: JSONArray, @Suppress("UNUSED_PARAMETER") time: Long) {
        val now = SystemClock.uptimeMillis()
        val file = cue.getString(0)
        if (file.isEmpty()) {
            val duration = cue.optLong(5) * 1000 / 60
            val activeMidi = midiTrack
            if (activeMidi != null) {
                if (duration <= 0L) release() else activeMidi.fadeOutAndStop(duration)
                return
            }
            if (duration <= 0L || player == null) return release()
            fadeStartMs = now
            fadeDurationMs = duration
            fadeFromVolume = volume
            fadeTargetVolume = 0f
            fadingOut = true
            scheduleTicker()
            return
        }
        val duration = cue.optLong(5) * 1000 / 60
        val activeMidi = midiTrack
        if (path == file && activeMidi != null && !activeMidi.finished) {
            gain = cue.getInt(1) / 100f
            activeMidi.setVolume(gain, duration)
            return
        }
        if (path == file && player != null) {
            fadingOut = false
            pan = cue.getInt(3) / 255f
            gain = cue.getInt(1) / 100f
            rate = cue.getInt(2) / 100f
            if (duration > 0L) {
                fadeStartMs = now
                fadeDurationMs = duration
                fadeFromVolume = volume
                fadeTargetVolume = gain
                scheduleTicker()
            } else {
                fadeDurationMs = 0L
                volume = gain
            }
            applyPlayback()
            return
        }
        handoffOrReleaseCurrent(now)
        fadingOut = false
        pan = cue.getInt(3) / 255f
        gain = cue.getInt(1) / 100f
        rate = cue.getInt(2) / 100f
        val mediaFile = File(file)
        if (MidiSynthTrack.isMidiFile(mediaFile)) {
            val synth = MidiSynthTrack()
            if (synth.start(context, mediaFile, gameDir, loop = loop, volume = gain, fadeInMs = duration)) {
                midiTrack = synth
                path = file
                volume = gain
                ready = true
                if (paused) synth.pause()
                if (BuildConfig.DEBUG) Log.i("WolfRuntime", "MIDI synth playing file=${mediaFile.name} volume=$gain fade=$duration")
                return
            }
        }
        if (duration > 0L) {
            fadeStartMs = now
            fadeDurationMs = duration
            fadeFromVolume = 0f
            fadeTargetVolume = gain
            volume = 0f
        } else {
            fadeDurationMs = 0L
            volume = gain
        }
        val parsedLoop = if (loop && file.endsWith(".ogg", ignoreCase = true)) {
            OggLoopParser.parse(File(file))?.takeIf { it.loopStartMs > 0L || it.loopEndMs != null }
        } else null
        loopPoints = parsedLoop
        seekingLoop = false

        val next = MediaPlayer()
        player = next
        path = file
        try {
            next.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
            next.setDataSource(file)
            next.isLooping = loop && parsedLoop == null
            next.setOnCompletionListener { source ->
                if (source !== player) return@setOnCompletionListener
                val points = loopPoints
                if (loop && points != null) {
                    if (ready && !paused) seekToLoopStart(source, points.loopStartMs)
                } else if (!loop) {
                    releaseCurrent()
                }
            }
            val seekMs = cue.optLong(7)
            fun startPrepared(source: MediaPlayer) {
                if (player === source) {
                    ready = true
                    if (fadeDurationMs > 0L) fadeStartMs = SystemClock.uptimeMillis()
                    applyPlayback()
                    scheduleTicker()
                }
            }
            next.setOnPreparedListener { source ->
                if (player !== source) return@setOnPreparedListener
                val trackDuration = source.duration.toLong()
                val points = loopPoints
                if (points != null && trackDuration > 0L && points.loopStartMs >= trackDuration) {
                    loopPoints = null
                    source.isLooping = loop
                }
                if (seekMs > 0) {
                    source.setOnSeekCompleteListener {
                        it.setOnSeekCompleteListener(null)
                        startPrepared(it)
                    }
                    source.seekTo(seekMs, MediaPlayer.SEEK_CLOSEST)
                } else {
                    startPrepared(source)
                }
            }
            next.setOnErrorListener { source, what, extra ->
                if (source === player) {
                    Log.e("WolfRuntime", "Background playback failed ($what, $extra)")
                    releaseCurrent()
                }
                true
            }
            next.prepareAsync()
            scheduleTicker()
        } catch (failure: Exception) {
            releaseCurrent()
            throw failure
        }
    }

    private fun handoffOrReleaseCurrent(now: Long) {
        midiTrack?.let {
            it.release()
            midiTrack = null
            path = ""
            ready = false
        }
        val current = player ?: return
        if (loop && ready && !paused && volume > 0.01f) {
            releaseOutgoing()
            current.setOnPreparedListener(null)
            current.setOnCompletionListener(null)
            current.setOnSeekCompleteListener(null)
            current.setOnErrorListener(null)
            outgoingPlayer = current
            outgoingStartMs = now
            outgoingDurationMs = SWITCH_FADE_OUT_MS
            outgoingFromVolume = volume
            outgoingPan = pan
            player = null
            path = ""
            ready = false
            loopPoints = null
            seekingLoop = false
            fadeDurationMs = 0L
            fadingOut = false
        } else {
            releaseCurrent()
        }
    }

    private fun applyPlayback() {
        val current = player ?: return
        if (!ready || paused) return
        try {
            setVolume()
            current.playbackParams = PlaybackParams().setSpeed(rate).setPitch(rate)
            if (!current.isPlaying) current.start()
            if (BuildConfig.DEBUG) Log.i("WolfRuntime", "Background playing rate=$rate volume=$gain duration=${current.duration} loop=$loopPoints")
        } catch (failure: RuntimeException) {
            Log.e("WolfRuntime", "Cannot start background track", failure)
            releaseCurrent()
        }
    }

    fun pause() {
        if (!paused && fadeDurationMs > 0L) {
            val now = SystemClock.uptimeMillis()
            stepFade(now)
            if (fadeDurationMs > 0L) {
                fadeDurationMs = (fadeDurationMs - (now - fadeStartMs)).coerceAtLeast(0L)
                fadeFromVolume = volume
            }
        }
        paused = true
        seekingLoop = false
        cancelTicker()
        releaseOutgoing()
        midiTrack?.pause()
        if (ready) runCatching { player?.pause() }
    }

    fun resume() {
        if (!paused) return
        paused = false
        midiTrack?.resume()
        if (fadeDurationMs > 0L) fadeStartMs = SystemClock.uptimeMillis()
        applyPlayback()
        scheduleTicker()
    }

    private fun releaseOutgoing() {
        val outgoing = outgoingPlayer ?: return
        outgoingPlayer = null
        outgoingDurationMs = 0L
        runCatching { outgoing.release() }
        if (!needsTicker()) cancelTicker()
    }

    private fun releaseCurrent() {
        fadeDurationMs = 0L
        fadingOut = false
        loopPoints = null
        seekingLoop = false
        val previousMidi = midiTrack
        midiTrack = null
        previousMidi?.release()
        val previous = player
        player = null
        path = ""
        ready = false
        previous?.setOnPreparedListener(null)
        previous?.setOnCompletionListener(null)
        previous?.setOnSeekCompleteListener(null)
        previous?.setOnErrorListener(null)
        runCatching { previous?.release() }
        if (!needsTicker()) cancelTicker()
    }

    fun release() {
        cancelTicker()
        releaseOutgoing()
        releaseCurrent()
    }
}
