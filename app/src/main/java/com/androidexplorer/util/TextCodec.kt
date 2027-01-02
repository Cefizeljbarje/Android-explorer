package com.androidexplorer.util

import com.androidexplorer.fs.decodeStrict
import java.nio.charset.Charset

/** Besedilo skupaj s kodiranjem, da se datoteka shrani enako, kot je bila prebrana. */
class DecodedText(val text: String, val charset: Charset, val bom: ByteArray) {
    val label: String get() = when (charset.name().lowercase()) { "windows-1250" -> "Windows-1250"; else -> charset.name() }
}

object TextCodec {
    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    private val LE_BOM = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
    private val BE_BOM = byteArrayOf(0xFE.toByte(), 0xFF.toByte())

    fun decode(b: ByteArray): DecodedText {
        fun starts(bom: ByteArray) = b.size >= bom.size && bom.indices.all { b[it] == bom[it] }
        fun cut(bom: ByteArray, cs: Charset) = DecodedText(String(b, bom.size, b.size - bom.size, cs), cs, bom)
        return when {
            starts(UTF8_BOM) -> cut(UTF8_BOM, Charsets.UTF_8)
            starts(LE_BOM) -> cut(LE_BOM, Charsets.UTF_16LE)
            starts(BE_BOM) -> cut(BE_BOM, Charsets.UTF_16BE)
            else -> decodeStrict(b, Charsets.UTF_8)?.let { DecodedText(it, Charsets.UTF_8, ByteArray(0)) }
                // Starejše datoteke iz Windows: srednjeevropska kodna stran (č, š, ž).
                ?: Charset.forName("windows-1250").let { DecodedText(String(b, it), it, ByteArray(0)) }
        }
    }

    /** Če znakov ni mogoče zapisati v izvirnem kodiranju, uporabi UTF-8. */
    fun encode(text: String, charset: Charset, bom: ByteArray): Pair<ByteArray, Charset> =
        if (charset.newEncoder().canEncode(text)) (bom + text.toByteArray(charset)) to charset
        else text.toByteArray(Charsets.UTF_8) to Charsets.UTF_8
}
