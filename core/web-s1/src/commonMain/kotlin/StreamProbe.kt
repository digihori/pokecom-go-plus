import com.digihori.pgp.core.wav.*
import kotlin.random.Random

private fun body(n: Int) = ByteArray(n) { (73 * it + 128).toByte() }
private fun encode(n: Int) = S1BinaryCodec.encode("ROM", 0, LogicalByteSequence(body(n))).verified().rawBytes
private fun signal(raw: RawTransferByteSequence) = S1SignalEncoder.encode(raw).verified().samples.copySamples()

private fun checkStream(raw: RawTransferByteSequence, n: Int, rate: Int, error: CodecDiagnosticCode? = null) {
    val source = signal(raw)
    val frames = (source.size.toLong() * rate / 8000).toInt() + rate / 8
    val samples = ShortArray(frames) { source.getOrNull((it.toLong() * 8000 / rate).toInt()) ?: 0 }
    val reference = S1SignalDecoder.decode(rate, PcmSampleSequence(samples)).verified()
    check(reference.rawBytes.copyBytes().contentEquals(raw.copyBytes()))
    val pcm = ByteArray(frames * 4) { i ->
        if (i % 4 < 2) 0 else (samples[i / 4].toInt() shr (8 * (i % 2))).toByte()
    }
    val format = WavPcmFormat(rate, 2, 16)
    for (mode in 0..3) {
        val stream = S1BinaryStream(format, frames, 1)
        val random = Random(654)
        var pos = 0
        while (pos < frames) {
            val size = when (mode) {
                0 -> frames
                1 -> frames / 17 + if (pos < frames % 17 * (frames / 17 + 1)) 1 else 0
                2 -> random.nextInt(1, 4000)
                else -> if (rate == 8000) 1 else minOf(991, (frames - pos - 1).coerceAtLeast(1))
            }
            val end = minOf(pos + size, frames)
            stream.feed(pcm.copyOfRange(pos * 4, end * 4), pos)
            pos = end
        }
        val result = stream.finish()
        if (error == null) {
            val bin = result.verified()
            check(bin.filename == "ROM" && bin.startAddress == 0 && bin.endAddress == n - 1)
            check(bin.body.copyBytes().contentEquals(body(n)))
        } else {
            check(result is CodecResult.Failure && result.diagnostics.single().code == error)
            val index = result.diagnostics.single().range!!.offset
            val expected = reference.rawByteMappings.getOrNull(index)?.source?.offset ?: frames
            check(stream.errorFrame == expected) { "Error frame ${stream.errorFrame} != $expected" }
        }
    }
}

// Generate the 120-minute fixture in blocks; never allocate the complete recording.
private fun longRecording() {
    val raw = encode(65536).copyBytes()
    val frames = 7200 * 8000
    val stream = S1BinaryStream(WavPcmFormat(8000, 1, 8), frames)
    val silence = ByteArray(32000) { 128.toByte() }
    fun feed(bytes: ByteArray) = stream.feed(bytes, stream.processedFrames)
    repeat(500) { feed(silence) }
    for (start in raw.indices step 512) {
        val block = signal(RawTransferByteSequence(raw.copyOfRange(start, minOf(start + 512, raw.size))))
        val skip = if (start == 0) 0 else S1SignalEncoder.LEADER_SAMPLES
        feed(ByteArray(block.size - skip) { ((block[it + skip].toInt() shr 8) + 128).toByte() })
    }
    while (stream.processedFrames + silence.size <= frames) feed(silence)
    if (stream.processedFrames < frames) feed(silence.copyOf(frames - stream.processedFrames))
    val bin = stream.finish().verified()
    check(bin.startAddress == 0 && bin.endAddress == 65535 && bin.body.copyBytes().contentEquals(body(65536)))
}

internal fun streamProbe() {
    for (size in listOf(1, 119, 120, 121, 240)) checkStream(encode(size), size, 8000)
    for (rate in listOf(44100, 48000)) checkStream(encode(121), 121, rate)
    val bytes = encode(121).copyBytes()
    fun damaged(i: Int) = RawTransferByteSequence(bytes.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() })
    checkStream(damaged(139), 121, 44100, CodecDiagnosticCode.CHECKSUM_MISMATCH)
    checkStream(damaged(bytes.lastIndex), 121, 8000, CodecDiagnosticCode.CHECKSUM_MISMATCH)
    checkStream(damaged(bytes.lastIndex - 1), 121, 8000, CodecDiagnosticCode.MISSING_TERMINATOR)
    checkStream(RawTransferByteSequence(bytes.copyOf(bytes.size - 3)), 121, 8000, CodecDiagnosticCode.TRUNCATED_INPUT)
    check(S1BinaryCodec.encode("ROM", 1, LogicalByteSequence(body(65536))) is CodecResult.Failure)
    val cancelled = S1BinaryStream(WavPcmFormat(8000, 1, 8), 2)
    cancelled.feed(byteArrayOf(0), 0)
    cancelled.cancel()
    check(runCatching { cancelled.finish() }.isFailure)
    longRecording()
    println("S2 OK 57600000 frames 65536 bytes")
}
