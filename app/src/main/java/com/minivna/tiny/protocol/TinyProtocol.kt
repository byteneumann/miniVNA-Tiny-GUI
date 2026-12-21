package com.minivna.tiny.protocol

import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Scan mode supported by the miniVNA Tiny.
 */
enum class ScanMode {
    S11,
    S21,
}

/**
 * Response to firmware info command ("9\r").
 */
data class FirmwareInfo(
    val raw: String,
    val isTiny: Boolean,
)

/**
 * Response to supply voltage command ("8\r").
 */
data class SupplyVoltageReading(
    val raw: Int,
    val voltageV: Double,
)

/**
 * Response to temperature command ("10\r").
 */
data class TemperatureReading(
    val raw: Int,
    val tempC: Double,
)

/**
 * Decoded 12-byte quadrature sample at a single sweep frequency.
 */
data class RawSample(
    val frequencyHz: Long,
    val p1: Double,
    val p2: Double,
    val p3: Double,
    val p4: Double,
    val i: Double,
    val q: Double,
)

/**
 * Averaged raw sweep block returned by [com.minivna.tiny.client.MiniVnaTinyClient.scan].
 */
data class RawScanBlock(
    val mode: ScanMode,
    val startHz: Long,
    val stopHz: Long,
    val numSamples: Int,
    val overscans: Int = 1,
    val tempC: Double,
    val supplyV: Double? = null,
    val samples: List<RawSample>,
    val source: String = "unknown",
)

/**
 * Thrown when a command or raw payload violates the miniVNA Tiny TX safety allow-list.
 */
class UnsafeCommandException(message: String) : IllegalArgumentException(message)

/**
 * miniVNA Tiny wire protocol constants, command builders, binary decoders, and mandatory
 * two-layer TX safety allow-list.
 */
object TinyProtocol {
    const val FTDI_VENDOR_ID = 0x0403
    const val FT231X_PRODUCT_ID = 0x6015
    const val FT232R_PRODUCT_ID = 0x6001

    const val BAUD_RATE = 921600
    const val MIN_FREQ_HZ = 1_000_000L
    const val MAX_FREQ_HZ = 3_000_000_000L
    const val WIRE_FREQ_UNIT_HZ = 10L
    const val BYTES_PER_SAMPLE = 12

    val SWITCH_POINTS_HZ = listOf(1_045_000_000L, 1_525_000_000L)
    const val FW_PREFIX = "FW Tiny "

    // Wire-unit (10 Hz) bounds with 2% headroom for freq_correction.
    const val SAFE_MIN_WIRE_FREQ = 98_000L
    const val SAFE_MAX_WIRE_FREQ = 306_000_000L
    const val SAFE_MAX_SAMPLES = 25_000
    const val MAX_TX_PAYLOAD_BYTES = 64

    private val DIGITS_RE = Regex("^\\d{1,10}$")

    fun clampFrequencyHz(freqHz: Long): Long = freqHz.coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ)

    fun clampFrequencyHz(freqHz: Double): Long {
        if (!freqHz.isFinite()) return MIN_FREQ_HZ
        return freqHz.roundToLong().coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ)
    }

    /**
     * Wire frequency unit is 10 Hz: round((freq_hz * freq_correction) / 10.0).
     * Accepts 0 for generator stop.
     */
    fun encodeWireFrequency(freqHz: Long, freqCorrection: Double = 1.0): String {
        if (freqHz == 0L) return "0"
        val scaled = ((freqHz.toDouble() * freqCorrection) / WIRE_FREQ_UNIT_HZ.toDouble()).roundToLong()
        return max(0L, scaled).toString()
    }

    private fun isWireFreq(s: String): Boolean {
        if (!DIGITS_RE.matches(s)) return false
        val v = s.toLongOrNull() ?: return false
        return v in SAFE_MIN_WIRE_FREQ..SAFE_MAX_WIRE_FREQ
    }

    /**
     * Returns null if [lines] is an allowed miniVNA Tiny command, otherwise a reason string.
     *
     * Allowed:
     * - `["9"]` firmware, `["8"]` supply voltage, `["10"]` temperature
     * - `["7"|"6", start, stop, n, "0"|""]` scans (`98_000 <= start <= stop <= 306_000_000`, `1 <= n <= 25000`)
     * - `["7", "0", "0", "1", "0"]` generator stop / post-scan RF park
     * - `["21", f, f, "1", "0"]` CW generator start
     */
    fun checkCommandSafety(lines: List<String>): String? {
        if (lines.isEmpty()) return "empty command"
        val cmd = lines[0]

        if (cmd == "9" || cmd == "8" || cmd == "10") {
            return if (lines.size == 1) null else "command \"$cmd\" takes no arguments"
        }

        if (cmd == "6" || cmd == "7") {
            if (lines.size != 5) return "scan \"$cmd\" needs exactly 4 argument lines"
            val a = lines[1]
            val b = lines[2]
            val n = lines[3]
            val last = lines[4]
            if (cmd == "7" && a == "0" && b == "0" && n == "1" && last == "0") {
                return null
            }
            if (!isWireFreq(a) || !isWireFreq(b)) {
                return "scan frequencies must be $SAFE_MIN_WIRE_FREQ..$SAFE_MAX_WIRE_FREQ (10 Hz units)"
            }
            if (b.toLong() < a.toLong()) {
                return "scan stop must be >= start"
            }
            val nVal = if (DIGITS_RE.matches(n)) n.toLongOrNull() else null
            if (nVal == null || nVal < 1L || nVal > SAFE_MAX_SAMPLES.toLong()) {
                return "sample count must be 1..$SAFE_MAX_SAMPLES"
            }
            if (last != "0" && last != "") {
                return "scan 5th line must be \"0\" or empty"
            }
            return null
        }

        if (cmd == "21") {
            if (lines.size != 5) return "generator \"21\" needs exactly 4 argument lines"
            val a = lines[1]
            val b = lines[2]
            val n = lines[3]
            val last = lines[4]
            if (!isWireFreq(a) || a != b) {
                return "generator frequency lines must be equal and in range"
            }
            if (n != "1" || last != "0") {
                return "generator lines 4/5 must be \"1\" and \"0\""
            }
            return null
        }

        return "command \"$cmd\" is not on the Tiny allow-list (firmware/bootloader commands are blocked)"
    }

    fun assertCommandSafe(lines: List<String>) {
        val reason = checkCommandSafety(lines)
        if (reason != null) {
            val formatted = lines.joinToString(", ") { "\"$it\"" }
            throw UnsafeCommandException("BLOCKED unsafe command [$formatted]: $reason")
        }
    }

    /**
     * Last-line defense in the transport layer before writing bytes over USB/Serial.
     */
    fun assertPayloadSafe(bytes: ByteArray) {
        if (bytes.isEmpty()) {
            throw UnsafeCommandException("BLOCKED empty TX payload")
        }
        if (bytes.size > MAX_TX_PAYLOAD_BYTES) {
            throw UnsafeCommandException("BLOCKED oversized TX payload (${bytes.size} bytes)")
        }
        if (bytes[bytes.size - 1] != 0x0D.toByte()) {
            throw UnsafeCommandException("BLOCKED TX payload not CR-terminated")
        }
        for (i in bytes.indices) {
            val b = bytes[i].toInt() and 0xFF
            if (b != 0x0D && (b < 0x30 || b > 0x39)) {
                val hex = b.toString(16).padStart(2, '0')
                throw UnsafeCommandException("BLOCKED TX payload contains non-digit byte 0x$hex")
            }
        }
        val body = String(bytes, 0, bytes.size - 1, Charsets.US_ASCII)
        assertCommandSafe(body.split('\r'))
    }

    /**
     * Encode an array of command line strings as CR-terminated (0x0D) US-ASCII bytes.
     * Throws [UnsafeCommandException] if the command is not on the safety allow-list.
     */
    fun buildAsciiCommand(lines: List<String>): ByteArray {
        assertCommandSafe(lines)
        val joined = lines.joinToString(separator = "\r", postfix = "\r")
        return joined.toByteArray(Charsets.US_ASCII)
    }

    fun formatCommandForLog(lines: List<String>): String =
        lines.joinToString(separator = "") { "$it\\r" }

    fun cmdGetFirmwareInfo(): List<String> = listOf("9")

    fun cmdGetSupplyVoltage(): List<String> = listOf("8")

    fun cmdGetTemperature(): List<String> = listOf("10")

    fun cmdScanReflection(
        startHz: Long,
        stopHz: Long,
        numSamples: Int,
        freqCorrection: Double = 1.0,
    ): List<String> = listOf(
        "7",
        encodeWireFrequency(startHz, freqCorrection),
        encodeWireFrequency(stopHz, freqCorrection),
        numSamples.toString(),
        "0",
    )

    fun cmdScanTransmission(
        startHz: Long,
        stopHz: Long,
        numSamples: Int,
        freqCorrection: Double = 1.0,
    ): List<String> = listOf(
        "6",
        encodeWireFrequency(startHz, freqCorrection),
        encodeWireFrequency(stopHz, freqCorrection),
        numSamples.toString(),
        "0",
    )

    fun cmdGeneratorStart(freqHz: Long, freqCorrection: Double = 1.0): List<String> {
        val f10 = encodeWireFrequency(clampFrequencyHz(freqHz), freqCorrection)
        return listOf("21", f10, f10, "1", "0")
    }

    /**
     * Generator stop / post-scan RF park command: "7\r0\r0\r1\r0\r" (returns 12 dummy bytes).
     */
    fun cmdGeneratorStop(): List<String> = listOf("7", "0", "0", "1", "0")

    fun decodeSupplyVoltage(bytes: ByteArray): SupplyVoltageReading {
        require(bytes.size >= 2) { "Expected 2 bytes for supply voltage" }
        val raw = (bytes[0].toInt() and 0xFF) + ((bytes[1].toInt() and 0xFF) shl 8)
        return SupplyVoltageReading(raw = raw, voltageV = (raw * 6.0) / 1024.0)
    }

    fun decodeTemperature(bytes: ByteArray): TemperatureReading {
        require(bytes.size >= 2) { "Expected 2 bytes for temperature" }
        val raw = (bytes[0].toInt() and 0xFF) + ((bytes[1].toInt() and 0xFF) shl 8)
        return TemperatureReading(raw = raw, tempC = raw / 10.0)
    }

    /**
     * Decode one 12-byte raw sample.
     * Interleaved little-endian uint24 fields: [p1 (0..2), p3 (3..5), p2 (6..8), p4 (9..11)].
     * I = (p1 - p2) / 2.0, Q = (p3 - p4) / 2.0.
     */
    fun decodeRawSample(bytes: ByteArray, offset: Int = 0, frequencyHz: Long = 0L): RawSample {
        require(offset >= 0 && offset + BYTES_PER_SAMPLE <= bytes.size) {
            "Insufficient bytes for 12-byte sample at offset $offset"
        }
        val p1 = (bytes[offset].toInt() and 0xFF) +
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) +
            ((bytes[offset + 2].toInt() and 0xFF) shl 16)
        val p3 = (bytes[offset + 3].toInt() and 0xFF) +
            ((bytes[offset + 4].toInt() and 0xFF) shl 8) +
            ((bytes[offset + 5].toInt() and 0xFF) shl 16)
        val p2 = (bytes[offset + 6].toInt() and 0xFF) +
            ((bytes[offset + 7].toInt() and 0xFF) shl 8) +
            ((bytes[offset + 8].toInt() and 0xFF) shl 16)
        val p4 = (bytes[offset + 9].toInt() and 0xFF) +
            ((bytes[offset + 10].toInt() and 0xFF) shl 8) +
            ((bytes[offset + 11].toInt() and 0xFF) shl 16)
        return RawSample(
            frequencyHz = frequencyHz,
            p1 = p1.toDouble(),
            p2 = p2.toDouble(),
            p3 = p3.toDouble(),
            p4 = p4.toDouble(),
            i = (p1 - p2) / 2.0,
            q = (p3 - p4) / 2.0,
        )
    }

    fun decodeScanSamples(
        bytes: ByteArray,
        startHz: Long,
        stopHz: Long,
        numSamples: Int,
    ): List<RawSample> {
        val expected = numSamples * BYTES_PER_SAMPLE
        require(bytes.size >= expected) {
            "Expected $expected bytes for $numSamples samples, got ${bytes.size}"
        }
        val denom = if (numSamples > 1) (numSamples - 1).toDouble() else 1.0
        return List(numSamples) { idx ->
            val frequencyHz = if (numSamples > 1) {
                (startHz.toDouble() + (idx.toDouble() * (stopHz - startHz).toDouble()) / denom).roundToLong()
            } else {
                startHz
            }
            decodeRawSample(bytes, idx * BYTES_PER_SAMPLE, frequencyHz)
        }
    }

    fun computeScanTimeoutMs(remainingBytes: Int): Long =
        max(5_000L, (1L + remainingBytes.toLong() / 307L) * 1_000L)

    fun toAsciiPreview(bytes: ByteArray, maxLen: Int = 72): String {
        val count = minOf(bytes.size, maxLen)
        val sb = StringBuilder(count + 8)
        for (idx in 0 until count) {
            when (val b = bytes[idx].toInt() and 0xFF) {
                13 -> sb.append("\\r")
                10 -> sb.append("\\n")
                in 32..126 -> sb.append(b.toChar())
                else -> sb.append('.')
            }
        }
        if (bytes.size > maxLen) sb.append("...")
        return sb.toString()
    }

    fun toHexPreview(bytes: ByteArray, maxLen: Int = 16): String {
        val count = minOf(bytes.size, maxLen)
        val hex = (0 until count).joinToString(" ") { idx ->
            (bytes[idx].toInt() and 0xFF).toString(16).padStart(2, '0')
        }
        return if (bytes.size > maxLen) "$hex ..." else hex
    }
}
