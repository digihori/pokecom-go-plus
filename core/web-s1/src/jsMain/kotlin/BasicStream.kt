@file:OptIn(ExperimentalJsExport::class)

import com.digihori.pgp.core.rom.MachineId
import com.digihori.pgp.core.wav.*

@JsExport
class BasicStream(model: String, rate: Int, channels: Int, bits: Int,
                  private val frames: Int, channel: Int?) {
    private val id = MachineId(model)
    private val stride = channels * (bits / 8)
    init {
        require(rate in listOf(8000,16000,24000,32000,44100,48000))
        require(channels in 1..2 && bits in listOf(8,16) && frames > 0)
        require(channel == null || channel in 0 until channels)
    }
    private val old = if (basicFormat(model) == "OLD") OldBasicStream(rate,channels,bits,channel) else null
    private val modern = if (old == null) S1BinaryStream(WavPcmFormat(rate,channels,bits),frames,channel) else null
    private var next = 0
    private var closed = false
    val errorFrame: Int? get() = old?.errorFrame ?: modern?.errorFrame

    fun feed(bytes: ByteArray, firstFrame: Int) {
        check(!closed)
        require(firstFrame == next && bytes.isNotEmpty() && bytes.size % stride == 0 &&
            bytes.size / stride <= frames - next) { "INVALID_INPUT" }
        if (old != null) old.feed(bytes) else modern!!.feed(bytes, firstFrame)
        next += bytes.size / stride
    }
    // Share the demodulated transfer across dialect checks. No PCM is replayed.
    private var transfer: RawTransferByteSequence? = null
    fun finishSignal(): Int {
        check(!closed)
        closed = true
        check(next == frames || modern?.errorFrame != null) { "TRUNCATED_INPUT" }
        val raw = old?.finish() ?: modern!!.finishRaw().verified()
        transfer = raw
        return raw.unsignedByteAt(0)
    }
    // OLD BASIC and BIN use the same incremental signal path.
    internal fun finishOldBin(): BinResult {
        require(old != null && finishSignal() == 0x62) { "UNSUPPORTED_FORMAT" }
        val raw = checkNotNull(transfer)
        // PC-1245 can send one extra 0F after the declared transfer. Never
        // trim an in-band byte, a checksum or arbitrary trailing data.
        val payload = if (raw.size >= 19) {
            val size = raw.unsignedByteAt(16) * 256 + raw.unsignedByteAt(17) + 1
            val end = 19 + size + size / OldTransferChecksum.CHUNK_SIZE
            if (raw.size == end + 1 && raw.unsignedByteAt(end) == 0x0f)
                RawTransferByteSequence(raw.copyBytes().copyOf(end))
            else raw
        } else raw
        val bin = OldPayloadDecoder.decode(payload).verified()
        return BinResult(bin.filename, requireNotNull(bin.startAddress),
            requireNotNull(bin.endAddress), bin.body.copyBytes())
    }

    fun finish(): BasicResult {
        finishSignal()
        return interpret(id.value)
    }
    fun interpret(model: String): BasicResult {
        require((basicFormat(model) == "OLD") == (old != null)) { "UNSUPPORTED_FORMAT" }
        val tape = decodeBasicRaw(MachineId(model), checkNotNull(transfer))
        return BasicResult(tape.name,tape.text,tape.image.size)
    }
    fun cancel() {
        closed = true
        transfer = null
        modern?.cancel()
    }
}
