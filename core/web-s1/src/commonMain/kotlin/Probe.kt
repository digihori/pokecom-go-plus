import com.digihori.pgp.core.wav.*

fun main() {
    basicProbe()
    streamProbe()
    for (size in listOf(1, 119, 120, 121, 240, 256)) {
        val start = if (size == 256) 0xff00 else 0x8123
        val input = ByteArray(size) { (it * 73 + 128).toByte() }
        val raw = S1BinaryCodec.encode(if (size == 256) "BINTEST" else "S1TEST", start, LogicalByteSequence(input)).verified().rawBytes
        val signal = S1SignalEncoder.encode(raw).verified()
        val wav = PcmWavWriter.write8BitMono(signal.sampleRate, signal.samples).verified().bytes
        val pcm = PcmNormalizer.normalize(PcmWavReader.read(wav).verified()).verified()
        val restored = S1SignalDecoder.decode(pcm).verified()
        val bin = S1BinaryCodec.decode(restored.rawBytes).verified()
        val bytes = bin.body.copyBytes()
        check(bytes.contentEquals(input))
        check(bin.filename == (if (size == 256) "BINTEST" else "S1TEST") && bin.startAddress == start && bin.endAddress == start + size - 1)
        println("$size ${signal.samples.size} ${bin.filename} ${bin.startAddress} ${bin.endAddress} ${bytes.toHexString()}")
    }
}
