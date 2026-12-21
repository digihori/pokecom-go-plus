package com.digihori.pgp.core.source.machine

import kotlin.test.*

class MachineCodeFileParserTest {
    private val eof = ":00000001FF"
    private val record = ":04C000001234567828"

    private fun image(text: String, ext: String = "hex") =
        assertIs<PgpMemoryDumpParseResult.Success>(MachineCodeFileParser.parse(text, ext)).image
    private fun error(text: String, ext: String = "hex") =
        assertIs<PgpMemoryDumpParseResult.Failure>(MachineCodeFileParser.parse(text, ext)).error

    @Test fun onlyHexAcceptsBothFormats() {
        val dump = "C000: 12345678"
        val intel = "$record\n$eof"
        for (result in listOf(image(dump, "DMP"), image(dump), image(intel, "HEX"), image(intel, "ihx"))) {
            val segment = result.segments.single()
            assertEquals(0xc000, segment.startAddress)
            assertContentEquals(byteArrayOf(0x12, 0x34, 0x56, 0x78), segment.copyBytes())
        }
        error(intel, "dmp")
        error(dump, "IHX")
        error(dump, "bin")
        error("12345678")
        error("$record\n$dump\n$eof")
    }

    @Test fun preservesOriginalLineNumbersAndGaps() {
        val text = "\uFEFF # heading\r\n; comment\r\n\r  ${record.lowercase()}\n:0100000001FE\n$eof"
        val parts = image(text).segments
        assertEquals(listOf(0, 0xc000), parts.map { it.startAddress })
        assertEquals(listOf(5, 4), parts.map { it.sourceLine })
        assertEquals(PgpMemoryDumpError.Overlap(5, 4, 0xc000), error(text.replace(":0100000001FE", record)))
    }

    @Test fun segmentBaseAndEntryMetadata() {
        val data = ":020000020100FB\n:0100000001FE\n:020000040000FA\n$record"
        val parts = image("$data\n:0400000300000000F9\n:0400000500000000F7\n$eof").segments
        assertEquals(listOf(0x1000, 0xc000), parts.map { it.startAddress })
        assertIs<PgpMemoryDumpError.AddressOverflow>(error(":020000020FFFEE\n:0100100001EE\n$eof"))
    }

    @Test fun rejectsMalformedOrIncompleteRecords() {
        for (text in listOf(eof, record, "$record\n$eof\n$record", ":04C000001234567829\n$eof",
            ":03C000001234567829\n$eof", ":020000040001F9\n$record\n$eof",
            ":00000005FB\n$record\n$eof", ":00000006FA\n$record\n$eof")) error(text)
    }
}
