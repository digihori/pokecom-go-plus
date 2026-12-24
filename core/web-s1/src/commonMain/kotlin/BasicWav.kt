import com.digihori.pgp.core.wav.*
import com.digihori.pgp.core.api.*
import com.digihori.pgp.core.api.MachineBasicDialect.*
import com.digihori.pgp.core.rom.MachineId
import com.digihori.pgp.core.source.basic.*
import com.digihori.pgp.desktop.basic.DesktopOldBasicTransferAdapter
import com.digihori.pgp.desktop.basic.DesktopOldBasicTransferResult

internal fun <T> CodecResult<T>.verified(): T {
    check(this is CodecResult.Success && diagnostics.all { it.severity == CodecDiagnosticSeverity.INFO }) {
        diagnostics.joinToString { "${it.stage} ${it.code} ${it.message}" }
    }
    return value
}

internal fun compileBasic(id: MachineId, text: String): ByteArray {
    val program = BasicProgramCodec.compileProgram(text.encodeToByteArray(), id)
    require(program is BasicProgramCompileResult.Success) { "BASIC_COMPILE_ERROR: $program" }
    return program.bytes
}

private fun DesktopOldBasicTransferResult.image(): ByteArray {
    require(this is DesktopOldBasicTransferResult.Success) { "INVALID_OLD_BASIC" }
    return bytes
}

internal fun encodeBasicWav(id: MachineId, name: String, text: String): ByteArray {
    val dialect = MachineCatalog.require(id).basicDialect
    val program = compileBasic(id, text)
    require(program.size > 2) { "EMPTY_BASIC" }
    val raw = when (dialect) {
        OLD -> {
            val body = DesktopOldBasicTransferAdapter.toTransferBody(program).image()
            return OldWavCodec.encodeBasic(name, LogicalByteSequence(body)).verified().wav.bytes.copyBytes()
        }
        S1 -> S1BasicCodec.encode(name, S1BasicCodec.toTransferBody(program).verified()).verified().rawBytes
        S2 -> S2BasicCodec.encode(name, S2BasicCodec.toTransferBody(program).verified()).verified().rawBytes
    }
    // The physical FF follows the payload checksum only for modern BASIC.
    val signal = S1SignalEncoder.encode(RawTransferByteSequence(raw.copyBytes() + 0xff.toByte())).verified()
    return PcmWavWriter.write8BitMono(signal.sampleRate, signal.samples).verified().bytes.copyBytes()
}

internal data class BasicTape(val name: String, val text: String, val image: ByteArray)

internal fun decodeBasicWav(id: MachineId, bytes: ByteArray): BasicTape {
    val pcm = PcmNormalizer.normalize(PcmWavReader.read(WavByteSequence(bytes)).verified()).verified()
    val raw = if (MachineCatalog.require(id).basicDialect == OLD) OldSignalDecoder.decode(pcm).verified().rawBytes
        else S1SignalDecoder.decode(pcm).verified().rawBytes
    return decodeBasicRaw(id, raw)
}

internal fun decodeBasicRaw(id: MachineId, raw: RawTransferByteSequence): BasicTape {
    val dialect = MachineCatalog.require(id).basicDialect
    val (name, image) = if (dialect == OLD) {
        val payload = OldPayloadDecoder.decode(raw).verified()
        require(payload.type == OldPayloadType.BASIC) { "UNSUPPORTED_FORMAT" }
        payload.filename to DesktopOldBasicTransferAdapter.fromTransferBody(payload.body.copyBytes()).image()
    } else {
        if (dialect == S1) {
            val payload = S1BasicCodec.decode(raw).verified()
            require(!payload.passwordProtected) { "UNSUPPORTED_FORMAT" }
            payload.filename to S1BasicCodec.toProgramImage(payload.body).verified().copyBytes()
        } else {
            val payload = S2BasicCodec.decode(raw).verified()
            require(payload.type == S2BasicType.BASIC) { "UNSUPPORTED_FORMAT" }
            payload.filename to S2BasicCodec.toProgramImage(payload.body).verified().copyBytes()
        }
    }
    val decoded = BasicProgramCodec.detokenizeProgram(image, id)
    require(decoded is BasicProgramDecodeResult.Success) { "BASIC_DECODE_ERROR: $decoded" }
    val text = decoded.utf8Bytes.decodeToString(throwOnInvalidSequence = true)
    require(compileBasic(id, text).contentEquals(image)) { "BASIC_ROUND_TRIP_MISMATCH" }
    return BasicTape(name, text, image)
}
