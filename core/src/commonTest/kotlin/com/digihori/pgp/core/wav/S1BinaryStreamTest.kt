package com.digihori.pgp.core.wav

import kotlin.test.*

class S1BinaryStreamTest {
    private val format = WavPcmFormat(8000, 1, 8)
    private val data = ByteArray(121) { it.toByte() }

    private fun fixture(): ByteArray {
        val raw = assertIs<CodecResult.Success<S1BinaryEncoding>>(
            S1BinaryCodec.encode("TEST", 123, LogicalByteSequence(data))).value.rawBytes
        val signal = assertIs<CodecResult.Success<S1SignalEncoding>>(S1SignalEncoder.encode(raw)).value
        val wav = assertIs<CodecResult.Success<WavEncoding>>(PcmWavWriter.write8BitMono(8000, signal.samples)).value
        return assertIs<CodecResult.Success<WavPcmData>>(PcmWavReader.read(wav.bytes)).value.copyData()
    }

    @Test fun eofAndTruncation() {
        val pcm = fixture()
        for (missing in listOf(0, 88, 256)) {
            val n = pcm.size - missing
            for (size in listOf(1, 8191, 8192, 8193, n)) {
                val stream = S1BinaryStream(format, n)
                for (i in 0 until n step size) stream.feed(pcm.copyOfRange(i, minOf(n, i + size)), i)
                val result = stream.finish()
                if (missing == 0) {
                    assertContentEquals(data, assertIs<CodecResult.Success<S1BinaryDecoding>>(result).value.body.copyBytes())
                } else {
                    assertEquals(CodecDiagnosticCode.TRUNCATED_INPUT, result.diagnostics.single().code)
                    assertEquals(pcm.size - 256, stream.errorFrame)
                }
            }
        }
    }

    @Test fun invalidBoundariesAndCancellation() {
        val stream = S1BinaryStream(WavPcmFormat(48000, 2, 16), 2)
        assertFailsWith<IllegalArgumentException> { stream.feed(ByteArray(3), 0) }
        assertFailsWith<IllegalArgumentException> { stream.feed(ByteArray(4), 1) }
        assertFailsWith<IllegalArgumentException> { stream.feed(ByteArray(12), 0) }
        stream.feed(ByteArray(4), 0)
        assertFailsWith<IllegalArgumentException> { stream.feed(ByteArray(4), 0) }
        stream.cancel()
        assertFailsWith<IllegalStateException> { stream.finish() }
        val retry = S1BinaryStream(format, 2)
        retry.feed(ByteArray(1), 0)
        assertEquals(CodecDiagnosticCode.TRUNCATED_INPUT, retry.finish().diagnostics.single().code)
    }

    @Test fun silenceAndSecondTransferAreNotValid() {
        val pcm = fixture()
        for (input in listOf(ByteArray(32000) { 128.toByte() }, pcm + ByteArray(10000) { 128.toByte() } + pcm)) {
            val stream = S1BinaryStream(format, input.size)
            stream.feed(input, 0)
            assertIs<CodecResult.Failure>(stream.finish())
        }
    }

    @Test fun blockedFirMatchesWholeRecordingAtEverySample() {
        val random = kotlin.random.Random(789)
        for (rate in listOf(44100, 48000)) {
            for (n in listOf(1, 33, 8159, 8160, 8161, 98077)) {
                val input = ShortArray(n) { i ->
                    when {
                        i in 8400..49100 -> 0
                        i > 65000 -> if (i % 3 == 0) 123 else -9876
                        else -> random.nextInt(-32768, 32768).toShort()
                    }
                }
                val expected = HighRateSignalInput(rate, PcmSampleSequence(input)).samples.copySamples()
                for (step in listOf(1, 8191, n)) {
                    var written = 0
                    val actual = ShortArray(expected.size)
                    val fir = StreamingFir(rate) { block, size ->
                        block.copyInto(actual, written, 0, size)
                        written += size
                    }
                    for (i in 0 until n step step) {
                        val count = minOf(n - i, step)
                        if (i >= 8400 && i + count <= 49101) {
                            fir.silence(count)
                        } else {
                            val bytes = ByteArray(count * 2) { k ->
                                (input[i + k / 2].toInt() shr (8 * (k % 2))).toByte()
                            }
                            fir.feed(bytes, 2, 2, 0)
                        }
                    }
                    fir.finish()
                    assertEquals(expected.size, written)
                    assertContentEquals(expected, actual, "rate=$rate length=$n step=$step")
                }
            }
        }
    }
}
