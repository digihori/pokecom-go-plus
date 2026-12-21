package com.digihori.pgp.core.source.machine

/** DMP and IHX are strict. Only HEX allows content detection. */
public object MachineCodeFileParser {
    public fun parse(source: String, extension: String): PgpMemoryDumpParseResult {
        val text = source.removePrefix("\uFEFF")
        val intel = when (extension.lowercase()) {
            "dmp" -> false
            "ihx" -> true
            "hex" -> text.lineSequence().map { it.trimStart() }.firstOrNull { !ignored(it) }?.startsWith(':') == true
            else -> return failure(1, "Unsupported machine code file extension")
        }
        // SC61 can append the DOS EOF marker to a dump.
        return if (intel) parseIntelHex(text) else PgpMemoryDumpParser.parse(text.trimEnd().removeSuffix("\u001a"))
    }

    private fun ignored(line: String): Boolean = line.isEmpty() || line.startsWith(';') || line.startsWith('#')

    private fun failure(line: Int, reason: String): PgpMemoryDumpParseResult.Failure =
        PgpMemoryDumpParseResult.Failure(PgpMemoryDumpError.Syntax(line, 1, reason))

    private fun parseIntelHex(text: String): PgpMemoryDumpParseResult {
        val segments = mutableListOf<AddressedMemorySegmentData>()
        var base = 0
        var eof = false
        var number = 0
        for (raw in text.lineSequence()) {
            number++
            val line = raw.trim()
            if (ignored(line)) continue
            if (eof) return failure(number, "Intel HEX record after EOF")
            if (!line.startsWith(':') || line.length !in 11..521 || line.length % 2 == 0 ||
                line.drop(1).any { it !in "0123456789abcdefABCDEF" }
            ) return failure(number, "Invalid Intel HEX record")
            val record = line.drop(1).chunked(2).map { it.toInt(16) }
            val count = record[0]
            if (record.size != count + 5) return failure(number, "Intel HEX length mismatch")
            if (record.sum() % 256 != 0) return failure(number, "Intel HEX checksum mismatch")
            val address = record[1] * 256 + record[2]
            val type = record[3]
            if (type != 0 && address != 0) return failure(number, "Invalid Intel HEX control address")
            when (type) {
                0 -> if (count > 0) {
                    segments += AddressedMemorySegmentData(base + address, ByteArray(count) { record[4 + it].toByte() }, number)
                }
                1 -> {
                    if (count != 0) return failure(number, "Invalid Intel HEX EOF")
                    eof = true
                }
                2, 4 -> {
                    if (count != 2) return failure(number, "Invalid Intel HEX base address")
                    val value = record[4] * 256 + record[5]
                    if (type == 4 && value != 0 || type == 2 && value > 0xFFF) {
                        return failure(number, "Intel HEX base exceeds 16 bits")
                    }
                    base = if (type == 2) value * 16 else 0
                }
                // Entry points are metadata. Loading never starts execution.
                3, 5 -> if (count != 4) return failure(number, "Invalid Intel HEX entry point")
                else -> return failure(number, "Unsupported Intel HEX record type $type")
            }
        }
        if (!eof) return failure(number, "Missing Intel HEX EOF")
        return when (val result = AddressedMemoryImageFactory.create(segments)) {
            is AddressedMemoryImageCreateResult.Success -> PgpMemoryDumpParseResult.Success(result.image)
            AddressedMemoryImageCreateResult.Empty -> PgpMemoryDumpParseResult.Failure(PgpMemoryDumpError.Empty)
            is AddressedMemoryImageCreateResult.InvalidSegment -> PgpMemoryDumpParseResult.Failure(
                PgpMemoryDumpError.AddressOverflow(segments[result.segmentIndex].sourceLine, result.startAddress, result.size)
            )
            is AddressedMemoryImageCreateResult.Overlap -> PgpMemoryDumpParseResult.Failure(
                PgpMemoryDumpError.Overlap(segments[result.segmentIndex].sourceLine,
                    segments[result.previousSegmentIndex].sourceLine, result.address)
            )
        }
    }
}
