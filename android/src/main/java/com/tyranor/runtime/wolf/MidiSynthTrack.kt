package com.tyranor.runtime.wolf

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.Locale

/**
 * Software MIDI synthesizer track backed by TinySoundFont (tsf.h + tml.h)
 * streaming 44.1 kHz stereo 16-bit PCM to Android [AudioTrack].
 *
 * Supports RPG Maker / WOLF RPG CC#111 seamless loop-start markers and smooth
 * volume ramping (fade-in / fade-out). If no SoundFont (.sf2) is available or
 * native initialization fails, [start] returns `false` so callers can fall back
 * to [android.media.MediaPlayer] seamlessly.
 */
class MidiSynthTrack {
    companion object {
        init {
            System.loadLibrary("wolf_android")
        }

        private const val TAG = "WolfMidiSynth"
        private const val SAMPLE_RATE = 44100
        private const val CHANNELS = 2
        private const val FRAMES_PER_CHUNK = 512
        private const val THREAD_JOIN_TIMEOUT_MS = 500L
        private const val DEFAULT_SOUNDFONT_NAME = "soundfont.sf2"
        private const val SOUNDFONT_SUBDIR = "soundfont"
        private val MIDI_EXTENSIONS = setOf("mid", "midi", "smf")

        fun isMidiFile(file: File): Boolean =
            file.extension.lowercase(Locale.ROOT) in MIDI_EXTENSIONS

        /**
         * Locates a usable `.sf2` SoundFont file in priority order:
         * 1. `.sf2` files in `gameDir` (preferring `soundfont.sf2` if present)
         * 2. `soundfont.sf2` in `filesDir`, or `.sf2` files in `filesDir/soundfont`
         * 3. Optional bundled `.sf2` asset under `assets/soundfont` (extracted once to `filesDir`)
         */
        fun findSoundFont(context: Context, gameDir: File? = null): File? {
            findSf2InDirectory(gameDir)?.let { return it }

            val directFile = File(context.filesDir, DEFAULT_SOUNDFONT_NAME)
            if (directFile.isFile && directFile.length() > 0L) return directFile

            val appSoundFontDir = File(context.filesDir, SOUNDFONT_SUBDIR)
            findSf2InDirectory(appSoundFontDir)?.let { return it }

            return extractBundledSoundFont(context, appSoundFontDir)
        }

        private fun findSf2InDirectory(dir: File?): File? {
            if (dir == null || !dir.isDirectory) return null
            val candidates = dir.listFiles { file ->
                file.isFile && file.length() > 0L && file.extension.equals("sf2", ignoreCase = true)
            } ?: return null
            if (candidates.isEmpty()) return null
            return candidates.firstOrNull { it.name.equals(DEFAULT_SOUNDFONT_NAME, ignoreCase = true) }
                ?: candidates.minByOrNull { it.name.lowercase(Locale.ROOT) }
        }

        private fun extractBundledSoundFont(context: Context, targetDir: File): File? {
            val assetList = runCatching { context.assets.list(SOUNDFONT_SUBDIR) }.getOrNull()
                ?: return null
            val assetName = assetList
                .filter { it.endsWith(".sf2", ignoreCase = true) }
                .minByOrNull { it.lowercase(Locale.ROOT) }
                ?: return null
            val outFile = File(targetDir, assetName)
            if (outFile.isFile && outFile.length() > 0L) return outFile
            return runCatching {
                targetDir.mkdirs()
                val tmpFile = File(targetDir, "$assetName.tmp")
                context.assets.open("$SOUNDFONT_SUBDIR/$assetName").use { input ->
                    tmpFile.outputStream().use { output -> input.copyTo(output) }
                }
                if (tmpFile.length() <= 0L) {
                    tmpFile.delete()
                    return@runCatching null
                }
                if (!tmpFile.renameTo(outFile)) {
                    tmpFile.copyTo(outFile, overwrite = true)
                    tmpFile.delete()
                }
                outFile
            }.onFailure {
                Log.w(TAG, "Failed to extract bundled SoundFont asset $assetName", it)
            }.getOrNull()
        }
    }

    private external fun nativeOpen(sf2Path: String, midiPath: String, sampleRate: Int, loop: Boolean): Long
    private external fun nativeRender(handle: Long, pcmOut: ShortArray, frames: Int): Int
    private external fun nativeSetVolume(handle: Long, gain: Float)
    private external fun nativeClose(handle: Long)

    private val stateLock = Object()

    @Volatile
    var finished: Boolean = true
        private set

    @Volatile
    var currentPath: String = ""
        private set

    val isPlaying: Boolean
        get() = !finished && !paused && renderThread != null

    private var renderThread: Thread? = null
    private var audioTrack: AudioTrack? = null
    private var nativeHandle: Long = 0L

    @Volatile
    private var stopRequested: Boolean = false

    @Volatile
    private var paused: Boolean = false

    private var currentVolume: Float = 1f
    private var fadeFromVolume: Float = 1f
    private var fadeTargetVolume: Float = 1f
    private var fadeStartMs: Long = 0L
    private var fadeDurationMs: Long = 0L
    private var fadeStopOnComplete: Boolean = false

    /**
     * Starts streaming synthesis for [midiFile].
     * Returns `true` if TinySoundFont playback started, or `false` if no SoundFont
     * is available or initialization failed (caller should fall back to MediaPlayer).
     */
    fun start(
        context: Context,
        midiFile: File,
        gameDir: File? = null,
        loop: Boolean = true,
        volume: Float = 1f,
        fadeInMs: Long = 0L,
        soundFontFile: File? = null
    ): Boolean {
        stop()

        if (!midiFile.isFile || midiFile.length() <= 0L) return false
        val sf2 = soundFontFile?.takeIf { it.isFile && it.length() > 0L }
            ?: findSoundFont(context, gameDir)
            ?: return false

        val handle = nativeOpen(sf2.absolutePath, midiFile.absolutePath, SAMPLE_RATE, loop)
        if (handle == 0L) {
            Log.w(TAG, "nativeOpen failed for ${midiFile.name} with ${sf2.name}")
            return false
        }

        val minBufferBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufferBytes <= 0) {
            nativeClose(handle)
            return false
        }
        val chunkBytes = FRAMES_PER_CHUNK * CHANNELS * 2
        val bufferBytes = maxOf(minBufferBytes, chunkBytes * 4)

        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to create AudioTrack for MIDI synth", e)
            nativeClose(handle)
            return false
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            nativeClose(handle)
            return false
        }

        val clampedTarget = volume.coerceIn(0f, 1f)
        val initialVolume = if (fadeInMs > 0L) 0f else clampedTarget
        nativeSetVolume(handle, initialVolume)

        synchronized(stateLock) {
            nativeHandle = handle
            audioTrack = track
            currentPath = midiFile.absolutePath
            stopRequested = false
            paused = false
            finished = false
            currentVolume = initialVolume
            fadeFromVolume = initialVolume
            fadeTargetVolume = clampedTarget
            fadeStartMs = SystemClock.uptimeMillis()
            fadeDurationMs = fadeInMs.coerceAtLeast(0L)
            fadeStopOnComplete = false
        }

        try {
            track.play()
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Failed to start AudioTrack", e)
            synchronized(stateLock) {
                audioTrack = null
                nativeHandle = 0L
                finished = true
                currentPath = ""
            }
            runCatching { track.release() }
            nativeClose(handle)
            return false
        }

        val thread = Thread({ renderLoop(handle, track) }, "WolfMidiSynth").apply {
            isDaemon = true
        }
        synchronized(stateLock) {
            renderThread = thread
        }
        thread.start()
        return true
    }

    fun setVolume(volume: Float, fadeDurationMs: Long = 0L) {
        val target = volume.coerceIn(0f, 1f)
        synchronized(stateLock) {
            if (finished || nativeHandle == 0L) return
            val now = SystemClock.uptimeMillis()
            updateFadeLocked(now)
            fadeStopOnComplete = false
            if (fadeDurationMs <= 0L) {
                currentVolume = target
                fadeFromVolume = target
                fadeTargetVolume = target
                this.fadeDurationMs = 0L
            } else {
                fadeFromVolume = currentVolume
                fadeTargetVolume = target
                fadeStartMs = now
                this.fadeDurationMs = fadeDurationMs
            }
        }
    }

    fun fadeOutAndStop(fadeOutMs: Long) {
        if (fadeOutMs <= 0L) {
            stop()
            return
        }
        synchronized(stateLock) {
            if (finished || nativeHandle == 0L) return
            val now = SystemClock.uptimeMillis()
            updateFadeLocked(now)
            fadeFromVolume = currentVolume
            fadeTargetVolume = 0f
            fadeStartMs = now
            fadeDurationMs = fadeOutMs
            fadeStopOnComplete = true
            if (paused) {
                stopRequested = true
                stateLock.notifyAll()
            }
        }
    }

    fun pause() {
        synchronized(stateLock) {
            if (paused || finished) return
            val now = SystemClock.uptimeMillis()
            updateFadeLocked(now)
            if (fadeDurationMs > 0L) {
                fadeDurationMs = (fadeDurationMs - (now - fadeStartMs)).coerceAtLeast(0L)
                fadeFromVolume = currentVolume
            }
            paused = true
            runCatching { audioTrack?.pause() }
        }
    }

    fun resume() {
        synchronized(stateLock) {
            if (!paused || finished) return
            paused = false
            if (fadeDurationMs > 0L) {
                fadeStartMs = SystemClock.uptimeMillis()
            }
            runCatching { audioTrack?.play() }
            stateLock.notifyAll()
        }
    }

    fun stop() {
        val threadToJoin: Thread?
        val trackToStop: AudioTrack?
        synchronized(stateLock) {
            stopRequested = true
            paused = false
            threadToJoin = renderThread
            trackToStop = audioTrack
            stateLock.notifyAll()
        }
        if (trackToStop != null) {
            runCatching { trackToStop.pause() }
            runCatching { trackToStop.flush() }
            runCatching { trackToStop.stop() }
        }
        if (threadToJoin != null && threadToJoin !== Thread.currentThread()) {
            try {
                threadToJoin.join(THREAD_JOIN_TIMEOUT_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        synchronized(stateLock) {
            if (renderThread === threadToJoin) {
                renderThread = null
            }
            finished = true
            currentPath = ""
        }
    }

    fun release() {
        stop()
    }

    private fun renderLoop(handle: Long, track: AudioTrack) {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
        val pcmBuffer = ShortArray(FRAMES_PER_CHUNK * CHANNELS)
        var lastAppliedVolume = -1f

        try {
            while (!stopRequested) {
                var shouldStop = false
                var gainToApply: Float
                synchronized(stateLock) {
                    while (paused && !stopRequested) {
                        try {
                            stateLock.wait()
                        } catch (_: InterruptedException) {
                            stopRequested = true
                            break
                        }
                    }
                    if (stopRequested) {
                        shouldStop = true
                        gainToApply = 0f
                    } else {
                        val completedStopFade = updateFadeLocked(SystemClock.uptimeMillis())
                        if (completedStopFade) {
                            shouldStop = true
                        }
                        gainToApply = currentVolume
                    }
                }
                if (shouldStop) break

                if (gainToApply != lastAppliedVolume) {
                    nativeSetVolume(handle, gainToApply)
                    lastAppliedVolume = gainToApply
                }

                val renderedFrames = nativeRender(handle, pcmBuffer, FRAMES_PER_CHUNK)
                if (renderedFrames <= 0) break

                val sampleCount = renderedFrames * CHANNELS
                var offset = 0
                while (offset < sampleCount && !stopRequested && !paused) {
                    val written = track.write(
                        pcmBuffer,
                        offset,
                        sampleCount - offset,
                        AudioTrack.WRITE_BLOCKING
                    )
                    if (written <= 0) {
                        if (stopRequested || paused) break
                        Log.w(TAG, "AudioTrack write returned $written")
                        stopRequested = true
                        break
                    }
                    offset += written
                }
            }
        } finally {
            synchronized(stateLock) {
                if (audioTrack === track) audioTrack = null
                if (nativeHandle == handle) nativeHandle = 0L
                if (renderThread === Thread.currentThread()) renderThread = null
                finished = true
                currentPath = ""
            }
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
            nativeClose(handle)
        }
    }

    private fun updateFadeLocked(now: Long): Boolean {
        if (fadeDurationMs <= 0L) return false
        val elapsed = (now - fadeStartMs).coerceAtLeast(0L)
        if (elapsed >= fadeDurationMs) {
            currentVolume = fadeTargetVolume
            fadeDurationMs = 0L
            return fadeStopOnComplete
        }
        val t = (elapsed.toFloat() / fadeDurationMs).coerceIn(0f, 1f)
        val smooth = t * t * (3f - 2f * t)
        currentVolume = (fadeFromVolume + (fadeTargetVolume - fadeFromVolume) * smooth).coerceIn(0f, 1f)
        return false
    }
}
