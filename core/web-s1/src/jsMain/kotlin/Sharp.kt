@file:OptIn(ExperimentalJsExport::class)

import com.digihori.pgp.core.api.MachineBasicDialect
import com.digihori.pgp.core.api.MachineCatalog
import com.digihori.pgp.core.rom.MachineId
import com.digihori.pgp.core.wav.*

@JsExport
fun basicModels(): Array<String> = MachineCatalog.definitions.map { it.id.value }.toTypedArray()

@JsExport
fun basicFormat(model: String): String = MachineCatalog.require(MachineId(model)).basicDialect.name

@JsExport
fun encodeBasic(model: String, name: String, text: String): ByteArray =
    encodeBasicWav(MachineId(model), name, text)

@JsExport
class BasicResult(val name: String, val text: String, val size: Int)

@JsExport
fun decodeBasic(model: String, wav: ByteArray): BasicResult {
    val tape = decodeBasicWav(MachineId(model), wav)
    return BasicResult(tape.name, tape.text, tape.image.size)
}

private fun requireS1Bin(model: String) {
    require(MachineCatalog.require(MachineId(model)).basicDialect != MachineBasicDialect.OLD) {
        "UNSUPPORTED_FORMAT"
    }
}

@JsExport
fun encodeBin(model: String, name: String, startAddress: Int, bytes: ByteArray): ByteArray {
    if (model == "pc-1245") {
        require(name.length <= 7 && name.all { it in 'A'..'Z' || it in '0'..'9' }) { "INVALID_NAME" }
        require(startAddress in 0..65535 && bytes.size in 1..(65536 - startAddress)) { "ADDRESS_RANGE" }
        return OldWavCodec.encodeBinary(name, startAddress, LogicalByteSequence(bytes))
            .verified().wav.bytes.copyBytes()
    }
    requireS1Bin(model)
    require(name.length <= 7) { "INVALID_NAME" }
    val raw = S1BinaryCodec.encode(name, startAddress, LogicalByteSequence(bytes)).verified().rawBytes
    val signal = S1SignalEncoder.encode(raw).verified()
    return PcmWavWriter.write8BitMono(signal.sampleRate, signal.samples).verified().bytes.copyBytes()
}

@JsExport
class BinResult(val name: String, val startAddress: Int, val endAddress: Int, val bytes: ByteArray)

@JsExport
class BinStream(model: String, rate: Int, channels: Int, bits: Int, frames: Int, channel: Int?) {
    private val old = if (model == "pc-1245") BasicStream(model, rate, channels, bits, frames, channel) else null
    init { if (old == null) requireS1Bin(model) }
    private val loops = if (old == null && rate in listOf(44100, 48000) && bits == 16)
        createSignal(rate, channels, channel ?: -1) else null
    private val decoder = if (old != null) null else S1BinaryStream(WavPcmFormat(rate, channels, bits), frames, channel, loops)
    val accelerated: Boolean get() = loops != null
    val errorFrame: Int? get() = old?.errorFrame ?: decoder?.errorFrame
    private val frameBytes = channels * (bits / 8)
    private val checkSilence = loops == null && rate > 32000 && bits == 16
    fun feed(pcm: ByteArray, firstFrame: Int) {
        if (old != null) return old.feed(pcm, firstFrame)
        val decoder = checkNotNull(decoder)
        if (checkSilence && pcm.size >= 1024 && pcm.size % frameBytes == 0 && allZero(pcm)) {
            decoder.feedSilence(pcm.size / frameBytes, firstFrame)
        } else decoder.feed(pcm, firstFrame)
    }
    fun cancel() { old?.cancel(); decoder?.cancel() }
    fun finish(): BinResult {
        if (old != null) return old.finishOldBin()
        val bin = checkNotNull(decoder).finish().verified()
        return BinResult(bin.filename, bin.startAddress, bin.endAddress, bin.body.copyBytes())
    }
}


// No copy. The OR test covers every bit, including the sign bit and both channels.
private fun allZero(pcm: ByteArray): Boolean {
    if (pcm.asDynamic().byteOffset % 4 != 0 || pcm.size % 4 != 0) {
        return pcm.all { it == 0.toByte() }
    }
    val words: IntArray = js("new Int32Array(pcm.buffer, pcm.byteOffset, pcm.byteLength / 4)")
    var i = 0
    while (i + 8 <= words.size) {
        if ((words[i] or words[i+1] or words[i+2] or words[i+3] or
             words[i+4] or words[i+5] or words[i+6] or words[i+7]) != 0) return false
        i += 8
    }
    while (i < words.size) if (words[i++] != 0) return false
    return true
}

// The local package embeds the module. Development builds and restricted browsers
// use the Kotlin implementation. Never change implementation mid-transfer.
private fun createSignal(rate: Int, channels: Int, channel: Int): WasmSignal? {
    val base64 = "__SHARP_SIGNAL_WASM__"
    val instance: dynamic = js("""(function (encoded) {
        if (typeof WebAssembly === 'undefined' || typeof atob !== 'function') return null;
        try {
            var raw = atob(encoded), bytes = new Uint8Array(raw.length);
            for (var i=0;i<raw.length;i++) bytes[i]=raw.charCodeAt(i);
            return new WebAssembly.Instance(new WebAssembly.Module(bytes)).exports;
        } catch (e) { return null; }
    })(base64)""")
    return if (instance == null) null else WasmSignal(instance, rate, channels, channel)
}

private class WasmSignal(
    private val api: dynamic, private val rate: Int, private val channels: Int, private val channel: Int,
) : SignalLoops {
    private val memory = api.memory.buffer
    private val input = byteView(memory, api.pcmPtr())
    override val output: ShortArray = shortView(memory, api.outPtr(), 24576)
    private val scan = shortView(memory, api.scanPtr(), 8192)
    override val silent: Boolean get() = api.isSilent() != 0

    init {
        val kernels = highRateKernels(rate)
        val weights = doubleView(memory, api.kernelPtr(), kernels.size * 65)
        kernels.forEachIndexed { i, kernel -> kernel.copyInto(weights, i * 65) }
        api.configure(kernels.size)
    }

    override fun convert(bytes: ByteArray, offset: Int, frames: Int, searching: Boolean): Int {
        val size = frames * channels * 2
        input.set(if (size == bytes.size) bytes else bytes.asDynamic().subarray(offset, offset + size))
        return api.convert(rate, frames, channels, channel, if (searching) 1 else 0)
    }

    override fun finish(total: Int): Int = api.finishPcm(rate, total)
    override fun pending(pcm: ShortArray, start: Int, end: Int) {
        pcm.copyInto(scan, 0, start, end)
        api.pending(end - start)
    }
    override fun prepare(pcm: ShortArray) { pcm.copyInto(scan) }
    override fun regular(start: Int): Int = api.regular(start)
}

private fun byteView(buffer: dynamic, offset: Int): dynamic = js("new Int8Array(buffer, offset, 262144)")
private fun shortView(buffer: dynamic, offset: Int, size: Int): ShortArray = js("new Int16Array(buffer, offset, size)")
private fun doubleView(buffer: dynamic, offset: Int, size: Int): DoubleArray = js("new Float64Array(buffer, offset, size)")
