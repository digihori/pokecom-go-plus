@file:OptIn(ExperimentalJsExport::class)
import com.digihori.pgp.core.wav.*

/** High-rate S1 BIN. Direct mode never retries through the FIR decoder. */
@JsExport
class DirectBinStream(model: String, private val rate: Int, private val channels: Int, bits: Int,
                      private val frames: Int, private val channel: Int) {
    init {
        require(basicFormat(model) != "OLD" && rate in listOf(44100,48000) && bits == 16)
        require(channels in 1..2 && channel in 0 until channels && frames>0)
    }
    private val api = directInstance()
    private val input = directBytes(api.memory.buffer, api.inputPtr(), 262144)
    val accelerated = true
    val direct = true
    private var received = 0
    private var closed = false
    private var error = 0
    var errorFrame: Int? = null
        private set

    fun feed(pcm: ByteArray, firstFrame: Int) {
        check(!closed)
        val stride = 2 * channels
        require(firstFrame == received && pcm.isNotEmpty() && pcm.size % stride == 0)
        require(pcm.size / stride <= frames - received)
        var offset = 0
        while (offset < pcm.size && error == 0) {
            val size = minOf(pcm.size - offset, 65536 * stride)
            input.asDynamic().set(pcm.asDynamic().subarray(offset, offset + size))
            error = api.push(rate, channels, channel, received + offset / stride, size / stride)
            if (error != 0) errorFrame = api.errorAt()
            offset += size
        }
        received += pcm.size / stride
    }
    fun cancel() { closed = true }
    fun finish(): BinResult {
        check(!closed)
        closed = true
        if (error == 0 && received != frames) { errorFrame = received; error("TRUNCATED_INPUT") }
        val n: Int = api.finishDirect(rate)
        if (n <= 0) {
            errorFrame = api.errorAt()
            error(when (-n) { 2 -> "TRUNCATED_INPUT"; 3 -> "TRAILING_DATA"; else -> "SYNCHRONIZATION_LOST" })
        }
        val decoded = S1BinaryCodec.decode(RawTransferByteSequence(directBytes(api.memory.buffer,api.rawPtr(),n)))
        if (decoded is CodecResult.Failure) {
            val index = decoded.diagnostics.first().range?.offset ?: 0
            errorFrame = if (index in 0 until n) api.offset(index) else received
        }
        val bin = decoded.verified()
        return BinResult(bin.filename,bin.startAddress,bin.endAddress,bin.body.copyBytes())
    }
}

private fun directBytes(buffer: dynamic, offset: Int, size: Int): ByteArray = js("new Int8Array(buffer,offset,size)")
private fun directInstance(): dynamic {
    val text = "__DIRECT_WASM__"
    return js("""(function(encoded) {
        var raw=atob(encoded), data=new Uint8Array(raw.length);
        for (var i=0;i<raw.length;i++) data[i]=raw.charCodeAt(i);
        return new WebAssembly.Instance(new WebAssembly.Module(data)).exports;
    })(text)""")
}
