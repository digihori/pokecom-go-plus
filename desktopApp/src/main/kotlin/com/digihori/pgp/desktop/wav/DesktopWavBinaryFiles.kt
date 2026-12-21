package com.digihori.pgp.desktop.wav

/** Addressed Intel HEX export for a 16-bit binary transfer. No gap filling. */
internal object DesktopWavBinaryFiles {
    fun writeHex(address: Int, bytes: ByteArray): ByteArray = buildString {
        bytes.asList().chunked(16).forEachIndexed { index, chunk ->
            val at = address + index * 16
            val record = listOf(chunk.size, at ushr 8, at and 255, 0) + chunk.map { it.toInt() and 255 }
            append(':')
            record.forEach { append("%02X".format(it)) }
            appendLine("%02X".format((-record.sum()) and 255))
        }
        appendLine(":00000001FF")
    }.encodeToByteArray()
}
