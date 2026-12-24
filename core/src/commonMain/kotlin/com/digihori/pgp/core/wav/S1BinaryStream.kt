package com.digihori.pgp.core.wav

import kotlin.math.abs
import kotlin.math.roundToInt

/** One BIN transfer. Supply contiguous PCM frames, never RIFF headers. Null channel mixes stereo. */
public class S1BinaryStream internal constructor(
    private val format: WavPcmFormat,
    private val totalFrames: Int,
    private val channel: Int?,
    private val loops: SignalLoops?,
) {
    public constructor(format: WavPcmFormat, totalFrames: Int, channel: Int? = null) :
        this(format, totalFrames, channel, null)

    init {
        require(format.sampleRate in listOf(8000, 16000, 24000, 32000, 44100, 48000))
        require(format.channelCount in 1..2 && format.bitsPerSample in listOf(8, 16))
        require(channel == null || channel in 0 until format.channelCount)
        require(totalFrames > 0)
    }

    private val width = format.bitsPerSample / 8
    private val stride = width * format.channelCount
    private val rate = if (format.sampleRate > 32000) 16000 else format.sampleRate
    private val filter = if (rate != format.sampleRate && loops == null) StreamingFir(format.sampleRate, ::appendBlock) else null
    private val tap = rate / 4000
    private val unit = rate / 500
    private val buffer = ShortArray(8192)
    private var used = 0
    private var base = 0
    private var cursor = tap
    private var leader = 0
    private var lastLoud = -tap
    private var locked = false
    private var closed = false
    private var failure: CodecResult.Failure? = null
    private val raw = ByteArray(19 + 65536 + 65535 / 120 + 3)
    private val positions = IntArray(raw.size)
    private var count = 0
    public var processedFrames: Int = 0
        private set

    /** First error only. Positions refer to the original PCM, including pre-roll. */
    public var errorFrame: Int? = null
        private set

    public fun cancel() { closed = true }

    // Called only for verified, all-channel, signed PCM zeros.
    internal fun feedSilence(frames: Int, firstFrame: Int) {
        check(!closed && format.bitsPerSample == 16 && filter != null)
        require(firstFrame == processedFrames && frames in 1..totalFrames - processedFrames)
        if (failure == null) filter.silence(frames)
        processedFrames += frames
    }

    public fun feed(bytes: ByteArray, firstFrame: Int) {
        check(!closed)
        require(firstFrame == processedFrames && bytes.isNotEmpty() && bytes.size % stride == 0)
        require(bytes.size / stride <= totalFrames - processedFrames)
        if (loops != null) {
            var offset = 0
            while (offset < bytes.size && failure == null) {
                val count = minOf(65536, (bytes.size - offset) / stride)
                // A pending leader or loud sample can still lock the decoder.
                val searching = !locked && leader == 0 && lastLoud < base + cursor - tap &&
                    (trailingQuiet >= used || (0 until used).all { abs(buffer[it].toInt()) < 1024 })
                // Only a locked decoder has a known next frame boundary.
                if (locked && count >= 16384) loops.pending(buffer, cursor, used)
                val n = loops.convert(bytes, offset, count, searching)
                appendBlock(loops.output, n)
                offset += count * stride
            }
            processedFrames += bytes.size / stride
            return
        }
        if (filter != null) {
            if (failure == null) filter.feed(bytes, stride, width, channel)
            processedFrames += bytes.size / stride
            return
        }
        var offset = 0
        while (offset < bytes.size && failure == null) {
            val first = PcmNormalizer.readSample(bytes, offset + (channel ?: 0) * width, format.bitsPerSample)
            val sample = if (channel == null && format.channelCount == 2) {
                (first + PcmNormalizer.readSample(bytes, offset + width, format.bitsPerSample)) / 2
            } else first
            append(sample.toShort())
            offset += stride
        }
        processedFrames += bytes.size / stride
    }

    public fun finish(): CodecResult<S1BinaryDecoding> {
        val signal = finishRaw()
        if (signal is CodecResult.Failure) return signal
        val result = S1BinaryCodec.decode((signal as CodecResult.Success).value)
        if (result is CodecResult.Failure) {
            val index = result.diagnostics.first().range?.offset ?: 0
            errorFrame = if (index < count) positions[index] else processedFrames
        }
        return result
    }

    // S1 and S2 BASIC use the same physical framing with different payload checks.
    internal fun finishRaw(): CodecResult<RawTransferByteSequence> {
        check(!closed)
        closed = true
        failure?.let { return it }
        if (processedFrames != totalFrames) return fail(CodecDiagnosticCode.TRUNCATED_INPUT, processedFrames)
        if (loops != null) appendBlock(loops.output, loops.finish(totalFrames))
        else filter?.finish()
        failure?.let { return it }
        drain(buffer.copyOf(used), true)
        failure?.let { return it }
        if (count == 0) return fail(CodecDiagnosticCode.SYNCHRONIZATION_LOST, 0)
        return CodecResult.Success(RawTransferByteSequence(raw.copyOf(count)))
    }

    private fun fail(code: CodecDiagnosticCode, frame: Int): CodecResult.Failure {
        errorFrame = frame
        return CodecResult.Failure(listOf(CodecDiagnostic(CodecDiagnosticSeverity.ERROR,
            CodecStage.SIGNAL_DECODE, code, "S1 BIN stream: $code",
            CodecDataRange(CodecDataKind.PCM_SAMPLES, frame, 0)))).also { failure = it }
    }

    private var trailingQuiet = 0
    private fun appendBlock(samples: ShortArray, size: Int) {
        var i = 0
        while (i < size && failure == null) {
            val n = minOf(size - i, buffer.size - used)
            trailingQuiet = if (loops?.silent ?: filter!!.isSilentBlock(samples)) trailingQuiet + n else 0
            samples.copyInto(buffer, used, i, i + n)
            used += n
            i += n
            if (used == buffer.size) compact()
        }
    }

    private fun append(sample: Short) {
        if (failure != null) return
        buffer[used++] = sample
        if (used < buffer.size) return
        compact()
    }

    private fun compact() {
        if (trailingQuiet >= used && !locked && lastLoud < base + cursor - tap) {
            leader = 0
            cursor = buffer.size - 33 * unit + 1
        } else drain(buffer, false)
        if (failure != null) return
        // Keep all taps for the next smoothed carrier test, even across compaction.
        val drop = cursor - 3 * tap
        check(drop > 0)
        buffer.copyInto(buffer, 0, drop, used)
        base += drop
        used -= drop
        cursor -= drop
    }

    // All integer products are below 2^53. Avoid boxed Long division in Kotlin/JS.
    private fun original(local: Int) = ((base + local).toDouble() * format.sampleRate / rate).toInt()

    private fun drain(pcm: ShortArray, eof: Boolean) {
        if (!eof) loops?.prepare(pcm)
        // nextStart probes up to 16.25 units ahead and needs another 16 for framing.
        while (failure == null && cursor < pcm.size && (eof || cursor + 33 * unit <= pcm.size)) {
            if (!locked) {
                // With no recent loud sample the difference cannot affect leader state.
                if (lastLoud < base + cursor - tap && abs(pcm[cursor].toInt()) < 1024) {
                    leader = 0
                    val limit = if (eof) pcm.size else pcm.size - 33 * unit + 1
                    do { cursor++ } while (cursor < limit && abs(pcm[cursor].toInt()) < 1024)
                    continue
                }
                val from = if (rate == format.sampleRate) cursor else maxOf(tap, cursor - 2 * tap + 1)
                var difference = 0
                for (i in from..cursor) difference += abs(pcm[i] - pcm[i - tap])
                difference /= cursor - from + 1
                if (abs(pcm[cursor].toInt()) >= 1024) lastLoud = base + cursor
                if (lastLoud < base + cursor - tap) leader = 0
                else if (difference <= 5120) leader++
                else {
                    locked = leader >= rate / 8
                    leader = 0
                }
                if (!locked) {
                    cursor++
                    continue
                }
                cursor -= tap / 2
            }
            val start = cursor
            if (loops != null && !eof && start + 1024 <= pcm.size && count < raw.size) {
                val fast = loops.regular(start)
                if (fast >= 0) {
                    positions[count] = original(start)
                    raw[count++] = fast.toByte()
                    cursor += 512
                    continue
                }
            }
            fun symbol(at: Int, i: Int) = S1SignalDecoder.symbol(pcm, at, i, unit.toDouble(), rate)
            val (units, end) = S1SignalDecoder.frameBounds(pcm, start, tap, unit.toDouble(), rate)
            // An apparent tail can extend indefinitely. Continue searching for a new leader,
            // keeping the bytes already received so a second transfer cannot replace them.
            if (count > 0 && start + unit <= pcm.size && symbol(start, 0) < 0 &&
                (start..minOf(end, pcm.size) - unit step unit).none { symbol(it, 0) >= 0 }) {
                locked = false
                leader = 0
                cursor++
                continue
            }
            if (end > pcm.size) {
                if ((start + 2 * tap until pcm.size).any { abs(pcm[it].toInt()) >= 1024 })
                    fail(CodecDiagnosticCode.TRUNCATED_INPUT, original(start))
                return
            }
            val bits = IntArray(units) { symbol(start, it) }
            val value = S1SignalDecoder.frameValue(bits)
            if (value == null) {
                if (bits.any { it == 0 }) {
                    fail(CodecDiagnosticCode.SYNCHRONIZATION_LOST, original(start))
                    return
                }
                locked = false
                leader = 0
                cursor++
                continue
            }
            if (count == raw.size) {
                fail(CodecDiagnosticCode.TRAILING_DATA, original(start))
                return
            }
            positions[count] = original(start)
            raw[count++] = value.toByte()
            cursor = end
        }
    }
}

/** Keep the entire FIR window contiguous. Only the two recording edges use extension. */
internal class StreamingFir(private val rate: Int, private val emit: (ShortArray, Int) -> Unit) {
    private val kernels = highRateKernels(rate)
    private val input = ShortArray(8192)
    private val result = ShortArray(4096)
    private val zeros = ShortArray(4096)
    private var quiet = true
    private var used = 32
    private var received = 0
    private var output = 0
    private var phase = 0
    // 64 outputs span at most 189 input steps plus the 65 taps.
    private val cache = arrayOfNulls<Entry>(512)
    private val next = IntArray(128)
    private class Entry {
        var tag = 0
        val samples = ShortArray(254)
        val values = ShortArray(64)
        var phase = -1
    }

    fun isSilentBlock(samples: ShortArray) = samples === zeros

    fun silence(frames: Int) {
        var left = frames
        while (left > 0) {
            val count = minOf(left, input.size - used)
            input.fill(0, used, used + count)
            used += count
            received += count
            left -= count
            if (used == input.size) {
                // An earlier block can still contribute to the next FIR window.
                val onlyZeros = count >= 254
                flush(false)
                if (onlyZeros) quiet = true
            }
        }
    }

    fun feed(bytes: ByteArray, stride: Int, width: Int, channel: Int?) {
        var offset = 0
        quiet = false
        val target = input
        val selected = (channel ?: 0) * width
        while (offset < bytes.size) {
            val count = minOf((bytes.size - offset) / stride, target.size - used)
            var i = used
            val end = i + count
            var j = offset + selected
            if (channel == null && stride == 2 * width) {
                while (i < end) {
                    val a = PcmNormalizer.readSample(bytes, j, width * 8)
                    val b = PcmNormalizer.readSample(bytes, j + width, width * 8)
                    target[i++] = ((a + b) / 2).toShort()
                    j += stride
                }
            } else if (width == 2) {
                while (i < end) {
                    target[i++] = ((bytes[j].toInt() and 255) or (bytes[j + 1].toInt() shl 8)).toShort()
                    j += stride
                }
            } else {
                while (i < end) {
                    target[i++] = (((bytes[j].toInt() and 255) - 128) shl 8).toShort()
                    j += stride
                }
            }
            if (received == 0) target.fill(target[32], 0, 32)
            received += count
            offset += count * stride
            used = end
            if (used == target.size) flush(false)
        }
    }

    fun finish() {
        if (received == 0) return
        flush(true)
    }

    private fun flush(final: Boolean) {
        val limit = if (final) (received.toLong() * 16000 / rate).toInt() - output else Int.MAX_VALUE
        var pos = 0
        var n = 0
        while (n + 64 <= limit && pos + 254 <= used) {
            val step = phase + 64 * rate
            val length = (phase + 63 * rate) / 16000 + 65
            if (!quiet) block(pos, length, n)
            pos += step / 16000
            phase = step % 16000
            n += 64
        }
        if (final) {
            while (n < limit) {
                val weights = kernels[(output + n) % kernels.size]
                var value = 0.0
                if (!quiet) for (i in weights.indices) value += input[minOf(pos + i, used - 1)] * weights[i]
                result[n++] = rounded(value)
                phase += rate
                pos += phase / 16000
                phase %= 16000
            }
        } else {
            input.copyInto(input, 0, pos, used)
            used -= pos
        }
        output += n
        if (n > 0) emit(if (quiet) zeros else result, n)
    }

    private fun rounded(value: Double) = value.roundToInt().coerceIn(-32768, 32767).toShort()

    private fun block(pos: Int, length: Int, dest: Int) {
        val src = input
        // Hash only selects a candidate. Compare every contributing sample before reuse.
        var hash = phase
        var j = 0
        while (j < length) {
            hash = (hash xor src[pos + j].toInt()) * 16777619
            j += 5
        }
        val set = (hash xor (hash ushr 16)) and 127
        for (way in 0..3) {
            val candidate = cache[4 * set + way] ?: break
            if (candidate.phase != phase || candidate.tag != hash) continue
            val prev = candidate.samples
            j = 0
            while (j < length && prev[j] == src[pos + j]) j++
            if (j == length) {
                candidate.values.copyInto(result, dest)
                return
            }
        }
        val slot = 4 * set + next[set]
        next[set] = (next[set] + 1) and 3
        val entry = cache[slot] ?: Entry().also { cache[slot] = it }
        entry.tag = hash
        entry.phase = phase
        src.copyInto(entry.samples, 0, pos, pos + length)
        var at = pos
        var fraction = phase
        var k = (output + dest) % kernels.size
        for (i in 0 until 64) {
            val weights = kernels[k]
            var sum = 0.0
            j = 0
            while (j < 65) {
                sum += src[at + j] * weights[j]
                j++
            }
            result[dest + i] = rounded(sum)
            if (++k == kernels.size) k = 0
            fraction += rate
            at += fraction / 16000
            fraction %= 16000
        }
        result.copyInto(entry.values, 0, dest, dest + 64)
    }
}

/** Optional bounded 16-bit high-rate operations. Each transfer owns its buffers. */
internal interface SignalLoops {
    val output: ShortArray
    val silent: Boolean
    fun convert(bytes: ByteArray, offset: Int, frames: Int, searching: Boolean): Int
    fun finish(total: Int): Int
    fun pending(pcm: ShortArray, start: Int, end: Int)
    fun prepare(pcm: ShortArray)
    fun regular(start: Int): Int
}
