package com.tyranor.runtime.wolf

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

object TextCodec {
    @JvmStatic
    fun decode(bytes: ByteArray, charsetName: String): String {
        val decoder = Charset.forName(charsetName).newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        return decoder.decode(ByteBuffer.wrap(bytes)).toString()
    }

    @JvmStatic
    fun decodeAuto(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val gbk = decode(bytes, "GBK")
        val sjis = decode(bytes, "windows-31j")
        fun inspect(text: String): Pair<Int, Int> {
            var bad = 0
            var kana = 0
            for (c in text) {
                val u = c.code
                if (u == 0xFFFD || (u in 0xE000..0xF8FF) || (u in 0xFF61..0xFF9F)) ++bad
                if (u in 0x3040..0x30FF) ++kana
            }
            return bad to kana
        }
        val (gbkBad, gbkKana) = inspect(gbk)
        val (sjisBad, sjisKana) = inspect(sjis)
        if (sjisKana > gbkKana && sjisBad == 0) return sjis
        if (gbkBad > sjisBad) return sjis
        var gbkShape = true
        var i = 0
        while (i < bytes.size) {
            val lead = bytes[i].toInt() and 0xFF
            if (lead < 0x80) { ++i; continue }
            if (lead in 0xA1..0xFE && i + 1 < bytes.size) {
                val trail = bytes[i + 1].toInt() and 0xFF
                if (trail in 0xA1..0xFE) { i += 2; continue }
            }
            gbkShape = false
            break
        }
        if (gbkShape) return gbk
        if (sjisBad == 0) return sjis
        return gbk
    }
}
