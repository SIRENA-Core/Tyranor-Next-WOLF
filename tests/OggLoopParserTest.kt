package com.tyranor.runtime.wolf

import java.io.ByteArrayOutputStream
import java.io.File

// Standalone JVM test. Compile alongside OggLoopParser.kt.
fun main() {
    fun putInt32LE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }

    fun oggPage(
        payload: ByteArray,
        headerType: Int,
        serial: Int = 1,
        sequence: Int = 0,
        lacing: ByteArray? = null,
    ): ByteArray {
        val segments = lacing ?: run {
            val segs = ByteArrayOutputStream()
            var left = payload.size
            while (left >= 255) {
                segs.write(255)
                left -= 255
            }
            segs.write(left)
            segs.toByteArray()
        }
        val out = ByteArrayOutputStream()
        out.write("OggS".toByteArray(Charsets.US_ASCII))
        out.write(0) // version
        out.write(headerType)
        repeat(8) { out.write(0) } // granule position
        putInt32LE(out, serial)
        putInt32LE(out, sequence)
        putInt32LE(out, 0) // checksum (not validated by parser)
        out.write(segments.size)
        out.write(segments)
        out.write(payload)
        return out.toByteArray()
    }

    fun vorbisIdPacket(sampleRate: Int = 44100, channels: Int = 2, version: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(1)
        out.write("vorbis".toByteArray(Charsets.US_ASCII))
        putInt32LE(out, version)
        out.write(channels)
        putInt32LE(out, sampleRate)
        putInt32LE(out, 0) // bitrate max
        putInt32LE(out, 128000) // bitrate nominal
        putInt32LE(out, 0) // bitrate min
        out.write(0xB8) // blocksize
        out.write(1) // framing bit
        return out.toByteArray()
    }

    fun vorbisCommentPacket(comments: List<String>, vendor: String = "wolf-test"): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(3)
        out.write("vorbis".toByteArray(Charsets.US_ASCII))
        val vendorBytes = vendor.toByteArray(Charsets.UTF_8)
        putInt32LE(out, vendorBytes.size)
        out.write(vendorBytes)
        putInt32LE(out, comments.size)
        for (comment in comments) {
            val bytes = comment.toByteArray(Charsets.UTF_8)
            putInt32LE(out, bytes.size)
            out.write(bytes)
        }
        out.write(1) // framing bit
        return out.toByteArray()
    }

    fun syntheticOgg(sampleRate: Int, comments: List<String>, vendor: String = "wolf-test"): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(oggPage(vorbisIdPacket(sampleRate), headerType = 0x02, sequence = 0))
        out.write(oggPage(vorbisCommentPacket(comments, vendor), headerType = 0x00, sequence = 1))
        return out.toByteArray()
    }

    // 1. LOOPSTART only
    val startOnly = syntheticOgg(44100, listOf("TITLE=Battle", "LOOPSTART=44100"))
    check(OggLoopParser.parse(startOnly) == OggLoopPoints(loopStartMs = 1000L, loopEndMs = null))

    // 2. LOOPSTART + LOOPLENGTH
    val startAndLength = syntheticOgg(44100, listOf("LOOPSTART=44100", "LOOPLENGTH=88200"))
    check(OggLoopParser.parse(startAndLength) == OggLoopPoints(loopStartMs = 1000L, loopEndMs = 3000L))

    // 3. LOOPSTART + LOOPEND (48 kHz)
    val startAndEnd = syntheticOgg(48000, listOf("LOOPSTART=24000", "LOOPEND=144000"))
    check(OggLoopParser.parse(startAndEnd) == OggLoopPoints(loopStartMs = 500L, loopEndMs = 3000L))

    // 4. Case-insensitive tags, whitespace trimming, and LOOPLENGTH precedence over LOOPEND
    val mixedCase = syntheticOgg(
        44100,
        listOf("loopstart = 22050 ", "LoopLength=44100", "loopend=882000")
    )
    check(OggLoopParser.parse(mixedCase) == OggLoopPoints(loopStartMs = 500L, loopEndMs = 1500L))

    // 5. Invalid LOOPEND (<= LOOPSTART) falls back to loopEndMs = null
    val badEnd = syntheticOgg(44100, listOf("LOOPSTART=44100", "LOOPEND=22050"))
    check(OggLoopParser.parse(badEnd) == OggLoopPoints(loopStartMs = 1000L, loopEndMs = null))

    // 6. Multi-page continued comment packet (> 510 bytes)
    val longPadding = "COMMENT=" + "x".repeat(600)
    val commentPacket = vorbisCommentPacket(listOf(longPadding, "LOOPSTART=88200", "LOOPLENGTH=44100"))
    check(commentPacket.size > 510)
    val splitAt = 255 * 2
    val part1 = commentPacket.copyOfRange(0, splitAt)
    val part2 = commentPacket.copyOfRange(splitAt, commentPacket.size)
    val multiPage = ByteArrayOutputStream().apply {
        write(oggPage(vorbisIdPacket(44100), headerType = 0x02, sequence = 0))
        write(oggPage(part1, headerType = 0x00, sequence = 1, lacing = byteArrayOf(255.toByte(), 255.toByte())))
        write(oggPage(part2, headerType = 0x01, sequence = 2))
    }.toByteArray()
    check(OggLoopParser.parse(multiPage) == OggLoopPoints(loopStartMs = 2000L, loopEndMs = 3000L))

    // 7. No loop tags -> null
    check(OggLoopParser.parse(syntheticOgg(44100, listOf("ARTIST=Composer"))) == null)

    // 8. Negative or non-numeric LOOPSTART -> null
    check(OggLoopParser.parse(syntheticOgg(44100, listOf("LOOPSTART=-100"))) == null)
    check(OggLoopParser.parse(syntheticOgg(44100, listOf("LOOPSTART=abc"))) == null)

    // 9. Non-OGG / empty / garbage -> null
    check(OggLoopParser.parse(ByteArray(0)) == null)
    check(OggLoopParser.parse("RIFF....WAVEfmt ".toByteArray(Charsets.US_ASCII)) == null)
    check(OggLoopParser.parse("ID3\u0003\u0000\u0000\u0000".toByteArray(Charsets.US_ASCII)) == null)

    // 10. Non-Vorbis OGG (OpusHead) -> null
    val opusOgg = oggPage("OpusHead".toByteArray(Charsets.US_ASCII) + ByteArray(24), headerType = 0x02)
    check(OggLoopParser.parse(opusOgg) == null)

    // 11. Truncated OGG at every boundary -> safely null
    for (cut in listOf(4, 10, 26, 27, 35, 60, startAndLength.size - 1, startAndLength.size - 5)) {
        if (cut in 1 until startAndLength.size) {
            check(OggLoopParser.parse(startAndLength.copyOf(cut)) == null)
        }
    }

    // 12. Malformed comment header with huge vendor length -> safely null
    val badComment = ByteArrayOutputStream().apply {
        write(3)
        write("vorbis".toByteArray(Charsets.US_ASCII))
        putInt32LE(this, 0x7FFF_FFFF)
    }.toByteArray()
    val malformed = ByteArrayOutputStream().apply {
        write(oggPage(vorbisIdPacket(44100), headerType = 0x02, sequence = 0))
        write(oggPage(badComment, headerType = 0x00, sequence = 1))
    }.toByteArray()
    check(OggLoopParser.parse(malformed) == null)

    // 13. File overload (valid temp file and non-existent file)
    val tmp = File.createTempFile("wolf-ogg-loop-test-", ".ogg")
    try {
        tmp.writeBytes(startAndLength)
        check(OggLoopParser.parse(tmp) == OggLoopPoints(loopStartMs = 1000L, loopEndMs = 3000L))
    } finally {
        tmp.delete()
    }
    check(OggLoopParser.parse(File(tmp.parentFile, "does-not-exist-wolf-loop.ogg")) == null)

    println("OggLoopParserTest PASSED")
}
