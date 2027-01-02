package com.androidexplorer.util

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** Besedilo z zapomnjenim kodiranjem, da shranjevanje starejših datotek (npr. windows-1250) ne pokvari šumnikov. */
class TextDocument(val text: String, val charset: Charset, private val bom: Boolean) {
    fun encode(newText: String): ByteArray {
        // Če izvorno kodiranje kakšnega znaka ne podpira, raje shranimo kot UTF-8.
        val cs = if (charset.newEncoder().canEncode(newText)) charset else Charsets.UTF_8
        return (if (bom) BOM else ByteArray(0)) + newText.toByteArray(cs)
    }

    companion object {
        private val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

        fun decode(bytes: ByteArray): TextDocument {
            val bom = bytes.size >= 3 && bytes.copyOfRange(0, 3).contentEquals(BOM)
            val body = if (bom) bytes.copyOfRange(3, bytes.size) else bytes
            for (cs in listOf(Charsets.UTF_8, Charset.forName("windows-1250"))) {
                try {
                    return TextDocument(cs.newDecoder().decode(ByteBuffer.wrap(body)).toString(), cs, bom)
                } catch (_: CharacterCodingException) { }
            }
            return TextDocument(String(body, Charsets.ISO_8859_1), Charsets.ISO_8859_1, bom)
        }
    }
}
