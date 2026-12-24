import com.digihori.pgp.core.wav.*
import kotlin.math.abs

// Streaming counterpart of OldSignalDecoder.decodeSignal. Delay the start
// test until its middle half is available, even when a feed ends mid-nibble.
internal class OldBasicStream(private val inputRate: Int, private val channels: Int,
                              private val bits: Int, private val channel: Int?) {
    private val rate = if (inputRate > 32000) 16000 else inputRate
    private val filter = if (rate == inputRate) null else StreamingFir(inputRate, ::block)
    private val tap = rate / 4000
    private val unit = rate / 500
    private val lookahead = unit * 3 / 4
    private val threshold = 20 * 256
    private val window = ShortArray(128) // 3 taps of history + lookahead <= 72
    private var received = 0
    private var cursor = 0
    private var start = -1
    private var level = 0
    private var quiet = 0
    private var syncing = true
    private var syncCount = 0
    private var gap = 0
    private var mask = 1
    private var value = 0
    private var qualified = false
    private var frame = -1
    private val raw = ByteArray(81920) // 16-bit program plus header and checksums
    private var count = 0
    var errorFrame: Int? = null
        private set

    fun feed(bytes: ByteArray) {
        val width = bits / 8
        val stride = channels * width
        if (filter != null) return filter.feed(bytes, stride, width, channel)
        var i = 0
        while (i < bytes.size) {
            val first = PcmNormalizer.readSample(bytes, i + (channel ?: 0) * width, bits)
            val mono = if (channel == null && channels == 2)
                (first + PcmNormalizer.readSample(bytes, i + width, bits)) / 2 else first
            append(mono.toShort())
            i += stride
        }
    }
    private fun block(samples: ShortArray, size: Int) {
        for (i in 0 until size) append(samples[i])
    }
    private fun sample(i: Int) = window[i and 127].toInt()
    private fun append(x: Short) {
        window[received and 127] = x
        received++
        if (received - cursor >= lookahead) step(cursor++)
    }
    private fun step(i: Int) {
        if (start < 0) {
            if (abs(sample(i) - (if (i == 0) 0 else sample(i - 1))) <= threshold) return
            start = i
        }
        val from = if (filter == null) i else maxOf(start, i - 2 * tap + 1)
        var difference = 0
        for (j in from..i) difference += abs(sample(j) - (if (j - tap >= start) sample(j - tap) else 0))
        if (difference / (i - from + 1) > threshold) {
            level = 0
            quiet = 0
        } else if (quiet > 3) level = 1 else quiet++

        if (syncing) {
            if (gap > 0) gap--
            else if (level == 0) {
                val first = i + unit / 4
                val end = minOf(received, i + lookahead)
                if (first < end && (first until end).none { abs(sample(it)) > threshold }) return
                syncing = false
                gap = unit * 3 / 2
                if (mask == 1) frame = i
            } else if (++syncCount > 1000 && mask == 16) {
                qualified = true
                mask = 1
                value = 0
                frame = -1
            }
        } else if (--gap == 0) {
            gap = unit
            if (level != 0) value = value or mask
            mask *= 2
            if (mask == 16 || mask == 256) {
                syncing = true
                syncCount = 0
            }
            if (mask == 256) {
                if (qualified) {
                    if (count == raw.size) fail("LIMIT_EXCEEDED")
                    raw[count++] = value.toByte()
                }
                mask = 1
                value = 0
                frame = -1
            }
        }
    }
    private fun fail(code: String): Nothing {
        errorFrame = (maxOf(0, frame).toDouble() * inputRate / rate).toInt()
        error("SIGNAL_DECODE $code")
    }
    fun finish(): RawTransferByteSequence {
        filter?.finish()
        while (cursor < received) step(cursor++)
        if (count == 0 || frame >= 0 || !syncing || mask != 1) fail("SYNCHRONIZATION_LOST")
        return RawTransferByteSequence(raw.copyOf(count))
    }
}
