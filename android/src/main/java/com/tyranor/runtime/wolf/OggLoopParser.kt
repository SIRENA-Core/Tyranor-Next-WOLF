package com.tyranor.runtime.wolf

import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.Locale

data class OggLoopPoints(
    val loopStartMs: Long,
    val loopEndMs: Long?,
)

object OggLoopParser {
    private const val OGG_HEADER_SIZE = 27
    private const val VORBIS_ID_MIN_SIZE = 30
    private const val VORBIS_HEADER_PREFIX_SIZE = 7
    private const val MAX_SCAN_BYTES = 1024 * 1024
    private const val MAX_PACKET_BYTES = 512 * 1024
    private const val MAX_TAG_BYTES = 256

    fun parse(file: File): OggLoopPoints? {
        if (!file.isFile) return null
        return runCatching {
            BufferedInputStream(file.inputStream()).use { parse(it) }
        }.getOrNull()
    }

    fun parse(bytes: ByteArray): OggLoopPoints? {
        if (bytes.size < OGG_HEADER_SIZE) return null
        return runCatching {
            parse(ByteArrayInputStream(bytes))
        }.getOrNull()
    }

    fun parse(input: InputStream): OggLoopPoints? {
        val reader = BoundedReader(input, MAX_SCAN_BYTES)
        val header = ByteArray(OGG_HEADER_SIZE)
        val packetBuffer = ByteArrayOutputStream()
        var targetSerial: Int? = null
        var sampleRate: Long? = null
        var packetIndex = 0

        while (true) {
            if (!reader.readFully(header, 0, OGG_HEADER_SIZE)) return null
            if (header[0] != 'O'.code.toByte() ||
                header[1] != 'g'.code.toByte() ||
                header[2] != 'g'.code.toByte() ||
                header[3] != 'S'.code.toByte() ||
                header[4] != 0.toByte()
            ) {
                return null
            }
            val headerType = header[5].toInt() and 0xFF
            val serial = readInt32LE(header, 14)
            val segmentCount = header[26].toInt() and 0xFF
            val segments = ByteArray(segmentCount)
            if (segmentCount > 0 && !reader.readFully(segments, 0, segmentCount)) return null

            if (targetSerial == null) {
                targetSerial = serial
            } else if (serial != targetSerial) {
                var skipBytes = 0
                for (b in segments) skipBytes += b.toInt() and 0xFF
                if (!reader.skipFully(skipBytes)) return null
                continue
            }

            if ((headerType and 0x01) == 0 && packetBuffer.size() > 0) {
                packetBuffer.reset()
            }

            for (seg in segments) {
                val segLen = seg.toInt() and 0xFF
                if (segLen > 0) {
                    if (packetBuffer.size() + segLen > MAX_PACKET_BYTES) return null
                    val chunk = ByteArray(segLen)
                    if (!reader.readFully(chunk, 0, segLen)) return null
                    packetBuffer.write(chunk)
                }
                if (segLen < 255) {
                    val packet = packetBuffer.toByteArray()
                    packetBuffer.reset()
                    when (packetIndex) {
                        0 -> {
                            sampleRate = parseIdentificationHeader(packet) ?: return null
                            packetIndex = 1
                        }
                        1 -> {
                            return parseCommentHeader(packet, sampleRate ?: return null)
                        }
                        else -> return null
                    }
                }
            }
        }
    }

    private fun parseIdentificationHeader(packet: ByteArray): Long? {
        if (packet.size < VORBIS_ID_MIN_SIZE) return null
        if (!hasVorbisHeader(packet, 1)) return null
        val version = readUInt32LE(packet, 7)
        if (version != 0L) return null
        val channels = packet[11].toInt() and 0xFF
        if (channels <= 0) return null
        val sampleRate = readUInt32LE(packet, 12)
        if (sampleRate <= 0L) return null
        return sampleRate
    }

    private fun parseCommentHeader(packet: ByteArray, sampleRate: Long): OggLoopPoints? {
        if (packet.size < VORBIS_HEADER_PREFIX_SIZE + 8) return null
        if (!hasVorbisHeader(packet, 3)) return null
        var offset = VORBIS_HEADER_PREFIX_SIZE

        val vendorLength = readUInt32LE(packet, offset)
        offset += 4
        if (vendorLength > packet.size - offset) return null
        offset += vendorLength.toInt()

        if (offset + 4 > packet.size) return null
        val commentCount = readUInt32LE(packet, offset)
        offset += 4

        var loopStart: Long? = null
        var loopLength: Long? = null
        var loopEnd: Long? = null

        var i = 0L
        while (i < commentCount) {
            if (offset + 4 > packet.size) return null
            val len = readUInt32LE(packet, offset)
            offset += 4
            if (len > packet.size - offset) return null
            val commentLen = len.toInt()
            if (commentLen in 1..MAX_TAG_BYTES) {
                val comment = String(packet, offset, commentLen, Charsets.UTF_8)
                val eq = comment.indexOf('=')
                if (eq > 0 && eq < comment.length - 1) {
                    val key = comment.substring(0, eq).trim().uppercase(Locale.ROOT)
                    if (key == "LOOPSTART" || key == "LOOPLENGTH" || key == "LOOPEND") {
                        val value = comment.substring(eq + 1).trim().toLongOrNull()
                        if (value != null) {
                            when (key) {
                                "LOOPSTART" -> loopStart = value
                                "LOOPLENGTH" -> loopLength = value
                                "LOOPEND" -> loopEnd = value
                            }
                        }
                    }
                }
            }
            offset += commentLen
            i++
        }

        val startSamples = loopStart?.takeIf { it >= 0L } ?: return null
        val endSamples = when {
            loopLength != null && loopLength > 0L && startSamples <= Long.MAX_VALUE - loopLength ->
                startSamples + loopLength
            loopEnd != null && loopEnd > startSamples ->
                loopEnd
            else -> null
        }

        val loopStartMs = samplesToMs(startSamples, sampleRate) ?: return null
        val loopEndMs = endSamples?.let { samplesToMs(it, sampleRate) }?.takeIf { it > loopStartMs }
        return OggLoopPoints(loopStartMs = loopStartMs, loopEndMs = loopEndMs)
    }

    private fun samplesToMs(samples: Long, sampleRate: Long): Long? {
        if (samples < 0L || sampleRate <= 0L) return null
        val half = sampleRate / 2L
        if (samples > (Long.MAX_VALUE - half) / 1000L) return null
        return (samples * 1000L + half) / sampleRate
    }

    private fun hasVorbisHeader(packet: ByteArray, type: Int): Boolean {
        return packet.size >= VORBIS_HEADER_PREFIX_SIZE &&
            (packet[0].toInt() and 0xFF) == type &&
            packet[1] == 'v'.code.toByte() &&
            packet[2] == 'o'.code.toByte() &&
            packet[3] == 'r'.code.toByte() &&
            packet[4] == 'b'.code.toByte() &&
            packet[5] == 'i'.code.toByte() &&
            packet[6] == 's'.code.toByte()
    }

    private fun readInt32LE(data: ByteArray, offset: Int): Int {
        return (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun readUInt32LE(data: ByteArray, offset: Int): Long {
        return readInt32LE(data, offset).toLong() and 0xFFFF_FFFFL
    }

    private class BoundedReader(private val input: InputStream, private var remaining: Int) {
        fun readFully(buffer: ByteArray, offset: Int, length: Int): Boolean {
            if (length > remaining) return false
            var pos = offset
            var left = length
            while (left > 0) {
                val read = input.read(buffer, pos, left)
                if (read <= 0) return false
                pos += read
                left -= read
                remaining -= read
            }
            return true
        }

        fun skipFully(length: Int): Boolean {
            if (length > remaining) return false
            var left = length
            val scratch = ByteArray(minOf(length, 4096))
            while (left > 0) {
                val chunk = minOf(left, scratch.size)
                val read = input.read(scratch, 0, chunk)
                if (read <= 0) return false
                left -= read
                remaining -= read
            }
            return true
        }
    }
}
