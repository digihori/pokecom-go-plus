import com.digihori.pgp.core.wav.*
import com.digihori.pgp.core.api.*
import com.digihori.pgp.core.rom.MachineId

internal fun basicProbe() {
    val models = MachineCatalog.definitions
    check(models.size == 14)
    for (machine in models) {
        val id = machine.id
        checkBasicDialect(id, machine.basicDialect)
        val source = "10 PRINT \"HELLO\"\n20 A=1+2\n30 END\n"
        val original = compileBasic(id, source)
        val wav = encodeBasicWav(id, "TEST", source)
        val restored = decodeBasicWav(id, wav)
        check(restored.name == "TEST" && original.contentEquals(restored.image))
        check(encodeBasicWav(id, restored.name, restored.text).contentEquals(wav))
        check(runCatching { decodeBasicWav(id, wav.copyOf(wav.size - 1)) }.isFailure)
        val damaged = corruptChecksum(wav, machine.basicDialect == MachineBasicDialect.OLD)
        val error = runCatching { decodeBasicWav(id, damaged) }.exceptionOrNull()
        check(error?.message?.contains("CHECKSUM_MISMATCH") == true) { "$id: $error" }
        val longSource = (1..24).joinToString("\n") { "${it * 10} PRINT \"LINE$it\"" }
        val multi = decodeBasicWav(id, encodeBasicWav(id, "LONG", longSource))
        check(multi.image.size > 242 && multi.image.contentEquals(compileBasic(id, longSource)))
        if (id.value == "pc-1360k") {
            val japanese = "10 PRINT \"日本語\"\n20 END"
            check("日本語" in decodeBasicWav(id, encodeBasicWav(id, "JPN", japanese)).text)
        }
        val wrong = MachineId(if (machine.basicDialect == MachineBasicDialect.S1) "pc-1360" else "pc-1350")
        check(runCatching { decodeBasicWav(wrong, wav) }.isFailure)
        println("BASIC ${id.value} ${machine.basicDialect} ${wav.size} ${original.toHexString()} ${restored.text.encodeToByteArray().toHexString()}")
    }
}

private fun corruptChecksum(wav: ByteArray, old: Boolean): ByteArray {
    val pcm = PcmNormalizer.normalize(PcmWavReader.read(WavByteSequence(wav)).verified()).verified()
    val bytes = if (old) OldSignalDecoder.decode(pcm).verified().rawBytes.copyBytes()
        else S1SignalDecoder.decode(pcm).verified().rawBytes.copyBytes()
    val index = if (old) bytes.lastIndex else bytes.lastIndex - 1
    bytes[index] = (bytes[index].toInt() xor 1).toByte()
    val raw = RawTransferByteSequence(bytes)
    val samples = if (old) OldSignalEncoder.encode(raw).verified().samples
        else S1SignalEncoder.encode(raw).verified().samples
    return PcmWavWriter.write8BitMono(8000, samples).verified().bytes.copyBytes()
}

// Compare the token image as well as the displayed BASIC. A literal keyword
// can look identical to a single machine token after detokenization.
private fun checkBasicDialect(id: MachineId, dialect: MachineBasicDialect) {
    val old = dialect == MachineBasicDialect.OLD
    val small = id.value in setOf("pc-1260", "pc-1261", "pc-1401", "pc-1402")
    val codes = when {
        old -> listOf(0x19, 0x1a, 0x4b, 0x4c)
        small -> listOf(0xfb, 0xfc, 0xfd, 0xfe)
        else -> listOf(0xfb, 0xfc, 0xfa, 0xf9)
    }
    val symbols = if (old) "\\PI\\SQR\\EX\\BX" else "\\PI\\SQR\\INS\\BX"
    val source = "10 PRINT \"${symbols}A¥\"\n20 REM PRINT ${symbols}Z\n30 END"
    fun roundTrip(text: String): BasicTape {
        val image = compileBasic(id, text)
        val wav = encodeBasicWav(id, "BASIC01", text)
        val tape = decodeBasicWav(id, wav)
        check(tape.name == "BASIC01" && image.contentEquals(tape.image)) { id.value }
        check(image.contentEquals(compileBasic(id, tape.text))) { "$id: ${tape.text}" }
        check(wav.contentEquals(encodeBasicWav(id, tape.name, tape.text)))
        return tape
    }
    val tape = roundTrip(source)
    check(tape.image.map { it.toInt() and 255 }.windowed(4).count { it == codes } == 2) { id.value }
    check("A¥" in tape.text && "REM PRINT" in tape.text)
    val chain = roundTrip("10 CHAIN \"T\"").image
    if (dialect == MachineBasicDialect.S1) {
        val literal = "CHAIN".encodeToByteArray().toList()
        check(chain.toList().windowed(literal.size).contains(literal) == small) { id.value }
    }
    if (dialect == MachineBasicDialect.S2) {
        val refs = roundTrip("10 ON A GOSUB 0,65535:IF A=1 THEN 100\n100 PRINT \"漢字ｱ\"")
        check("漢字ｱ" in refs.text && "65535" in refs.text)
    }
}
