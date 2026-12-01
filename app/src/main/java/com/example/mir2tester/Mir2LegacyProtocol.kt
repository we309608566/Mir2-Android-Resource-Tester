package com.example.mir2tester

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/**
 * Port of Delphi EDcode.pas / Grobal2.pas legacy packet envelope.
 * The in-memory phase-one server uses this same envelope locally; it opens no socket.
 */
object Mir2LegacyProtocol {
    private val legacyCharset: Charset = Charset.forName("GBK")

    data class DefaultMessage(
        val recog: Int = 0,
        val ident: Int,
        val param: Int = 0,
        val tag: Int = 0,
        val series: Int = 0
    )

    data class Packet(val sequence: Int, val message: DefaultMessage, val body: ByteArray) {
        fun bodyText(): String = String(body, legacyCharset)
    }

    object Id {
        const val CM_QUERY_CHR = 100
        const val CM_NEW_CHR = 101
        const val CM_DEL_CHR = 102
        const val CM_SEL_CHR = 103
        const val CM_SELECT_SERVER = 104
        const val CM_LOGIN_NOTICE_OK = 1018
        const val CM_ID_PASSWORD = 2001
        const val CM_ADD_NEW_USER = 2002
        const val CM_WALK = 3011
        const val CM_RUN = 3013

        const val SM_LOGON = 50
        const val SM_NEW_MAP = 51
        const val SM_BACKSTEP = 9
        const val SM_WALK = 11
        const val SM_RUN = 13
        const val SM_SEND_NOTICE = 658
        const val SM_QUERY_CHR = 520
        const val SM_NEW_CHR_SUCCESS = 521
        const val SM_NEW_CHR_FAIL = 522
        const val SM_DEL_CHR_SUCCESS = 523
        const val SM_DEL_CHR_FAIL = 524
        const val SM_START_PLAY = 525
        const val SM_PASSWD_FAIL = 503
        const val SM_NEWID_SUCCESS = 504
        const val SM_NEWID_FAIL = 505
        const val SM_QUERY_CHR_FAIL = 527
        const val SM_PASS_OK_SELECT_SERVER = 529
        const val SM_SELECT_SERVER_OK = 530
    }

    /** TDefaultMessage is packed: Int32 Recog + four UInt16 fields = 12 bytes. */
    fun encodeMessage(message: DefaultMessage): ByteArray {
        return ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(message.recog)
            .putShort(message.ident.toShort())
            .putShort(message.param.toShort())
            .putShort(message.tag.toShort())
            .putShort(message.series.toShort())
            .array()
    }

    fun decodeMessage(bytes: ByteArray): DefaultMessage {
        require(bytes.size >= 12) { "TDefaultMessage requires 12 decoded bytes" }
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return DefaultMessage(
            recog = b.int,
            ident = b.short.toInt() and 0xffff,
            param = b.short.toInt() and 0xffff,
            tag = b.short.toInt() and 0xffff,
            series = b.short.toInt() and 0xffff
        )
    }

    fun encodeText(text: String): ByteArray = text.toByteArray(legacyCharset)

    /**
     * Delphi SendSocket frame: '#' + sequence digit (1..9) + encoded message +
     * encoded body + '!'. Message and body are independently 6-bit encoded.
     */
    fun frame(sequence: Int, message: DefaultMessage, body: ByteArray = ByteArray(0)): String {
        val seq = ((sequence - 1).coerceAtLeast(0) % 9) + 1
        val msgText = encode6Bit(encodeMessage(message))
        val bodyText = encode6Bit(body)
        return "#$seq$msgText$bodyText!"
    }

    fun decodeFrame(frame: String): Packet {
        require(frame.length >= 18 && frame.first() == '#' && frame.last() == '!') {
            "Invalid legacy packet frame"
        }
        val sequence = frame[1].digitToIntOrNull() ?: throw IllegalArgumentException("Invalid packet sequence")
        val encoded = frame.substring(2, frame.length - 1)
        require(encoded.length >= 16) { "Packet is missing encoded TDefaultMessage" }
        val msgBytes = decode6Bit(encoded.substring(0, 16))
        val bodyBytes = decode6Bit(encoded.substring(16))
        return Packet(sequence, decodeMessage(msgBytes), bodyBytes)
    }

    /** Exact OLDMODE bit packing used by EDcode.pas (each six-bit value is offset by $3C). */
    fun encode6Bit(source: ByteArray): String {
        val out = StringBuilder((source.size * 4 + 2) / 3)
        var restCount = 0
        var rest = 0
        for (byte in source) {
            val ch = byte.toInt() and 0xff
            val made = (rest or (ch ushr (2 + restCount))) and 0x3f
            val nextRest = ((ch shl (8 - (2 + restCount))) ushr 2) and 0x3f
            restCount += 2
            if (restCount < 6) {
                out.append((made + 0x3c).toChar())
                rest = nextRest
            } else {
                out.append((made + 0x3c).toChar())
                out.append((nextRest + 0x3c).toChar())
                restCount = 0
                rest = 0
            }
        }
        if (restCount > 0) out.append((rest + 0x3c).toChar())
        return out.toString()
    }

    /** Exact inverse of EDcode.pas Decode6BitBuf in OLDMODE. */
    fun decode6Bit(source: String): ByteArray {
        val out = ByteArrayOutputStream()
        val masks = intArrayOf(0, 0, 0xfc, 0xf8, 0xf0, 0xe0, 0xc0)
        var bitPos = 2
        var madeBits = 0
        var tmp = 0
        for (char in source) {
            val ch = char.code - 0x3c
            require(ch in 0..0x3f) { "Invalid legacy 6-bit character" }
            if (madeBits + 6 >= 8) {
                val decoded = (tmp or ((ch and 0x3f) ushr (6 - bitPos))) and 0xff
                out.write(decoded)
                madeBits = 0
                if (bitPos < 6) bitPos += 2 else {
                    bitPos = 2
                    continue
                }
            }
            tmp = (ch shl bitPos) and masks[bitPos]
            madeBits += 8 - bitPos
        }
        return out.toByteArray()
    }
}
