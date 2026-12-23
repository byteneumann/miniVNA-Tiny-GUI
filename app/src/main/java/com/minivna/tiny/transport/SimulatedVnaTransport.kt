package com.minivna.tiny.transport

import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.protocol.TinyProtocol
import com.minivna.tiny.protocol.UnsafeCommandException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class SimCalStandard {
    OPEN,
    SHORT,
    LOAD,
    THRU,
    ISO,
}

enum class VirtualDut(val id: String, val label: String) {
    ANTENNA_HF_MULTIBAND("antenna_hf_multiband", "HF Multiband Fan Dipole (40/20/15/10m)"),
    ANTENNA_145MHZ("antenna_145mhz", "2m Dipole Antenna (~145 MHz)"),
    ANTENNA_DISCONE("antenna_discone", "Wideband Discone (100 MHz–3 GHz)"),
    INDUCTOR_1UH("inductor_1uh", "1 µH Inductor (ESR 5Ω, Cp 2pF, SRF ~112.5 MHz)"),
    CAPACITOR_100PF("capacitor_100pf", "100 pF Capacitor (ESR 1.5Ω)"),
    XTAL_10MHZ("xtal_10mhz", "10 MHz Quartz Crystal (BVD model)"),
    COAX_3M5_RG58("coax_3m5_rg58", "3.5 m Open RG-58 Coax (VF=0.66)"),
    BPF_50MHZ("bpf_50mhz", "50 MHz Bandpass Filter (S21, 4 MHz BW)"),
}

/**
 * Wire-level miniVNA Tiny simulator for offline testing and Android Emulator verification.
 */
class SimulatedVnaTransport : VnaTransport {

    override val kind: String = "sim"

    @Volatile
    override var isConnected: Boolean = false
        private set

    private val _logFlow = MutableSharedFlow<WireLogEntry>(extraBufferCapacity = 256)
    override val logFlow: SharedFlow<WireLogEntry> = _logFlow.asSharedFlow()

    private val ioLock = Any()
    private val rxQueue = ArrayDeque<ByteArray>()
    private var rxHeadOffset = 0
    private var rxTotalBytes = 0
    private val txBuffer = StringBuilder()

    @Volatile
    var virtualDut: VirtualDut = VirtualDut.ANTENNA_145MHZ

    @Volatile
    var dutOverride: VirtualDut? = null

    @Volatile
    var calStandardOverride: SimCalStandard? = null

    @Volatile
    var tempC: Double = 42.5

    @Volatile
    var supplyV: Double = 4.98

    @Volatile
    var generatorFreqHz: Long = 0L
        private set

    private fun emitLog(dir: WireLogDir, bytes: Int, text: String, hex: String = "") {
        _logFlow.tryEmit(
            WireLogEntry(
                dir = dir,
                bytes = bytes,
                text = text,
                hex = hex,
            ),
        )
    }

    private fun clearBuffersLocked() {
        rxQueue.clear()
        rxHeadOffset = 0
        rxTotalBytes = 0
        txBuffer.clear()
    }

    override suspend fun connect() {
        isConnected = true
        synchronized(ioLock) { clearBuffersLocked() }
        emitLog(
            dir = WireLogDir.SYS,
            bytes = 0,
            text = "Connected to miniVNA Tiny Simulator (DUT=${virtualDut.id})",
        )
    }

    override suspend fun disconnect() {
        isConnected = false
        synchronized(ioLock) { clearBuffersLocked() }
        emitLog(dir = WireLogDir.SYS, bytes = 0, text = "Disconnected Simulator")
    }

    override suspend fun flushRx(quietMs: Long) {
        val dropped = synchronized(ioLock) {
            val d = rxTotalBytes
            rxQueue.clear()
            rxHeadOffset = 0
            rxTotalBytes = 0
            d
        }
        if (dropped > 0) {
            emitLog(
                dir = WireLogDir.SYS,
                bytes = dropped,
                text = "Flushed $dropped stale RX byte(s)",
            )
        }
    }

    override suspend fun write(bytes: ByteArray) {
        check(isConnected) { "Simulator not connected" }
        try {
            TinyProtocol.assertPayloadSafe(bytes)
        } catch (err: UnsafeCommandException) {
            emitLog(
                dir = WireLogDir.ERR,
                bytes = bytes.size,
                text = err.message ?: "BLOCKED unsafe TX payload",
                hex = TinyProtocol.toHexPreview(bytes),
            )
            throw err
        }

        emitLog(
            dir = WireLogDir.TX,
            bytes = bytes.size,
            text = TinyProtocol.toAsciiPreview(bytes),
            hex = TinyProtocol.toHexPreview(bytes),
        )
        synchronized(ioLock) {
            for (b in bytes) {
                txBuffer.append((b.toInt() and 0xFF).toChar())
            }
            processCommandsLocked()
        }
    }

    private fun pushRxBytesLocked(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        rxQueue.addLast(bytes)
        rxTotalBytes += bytes.size
    }

    private fun processCommandsLocked() {
        while (true) {
            val bufStr = txBuffer.toString()
            val firstCr = bufStr.indexOf('\r')
            if (firstCr == -1) break
            val cmd = bufStr.substring(0, firstCr)

            when (cmd) {
                "9" -> {
                    txBuffer.delete(0, firstCr + 1)
                    pushRxBytesLocked("SIMULATOR\r\n".toByteArray(Charsets.US_ASCII))
                }

                "8" -> {
                    txBuffer.delete(0, firstCr + 1)
                    val raw = ((supplyV * 1024.0) / 6.0).roundToInt()
                    pushRxBytesLocked(byteArrayOf((raw and 0xFF).toByte(), ((raw ushr 8) and 0xFF).toByte()))
                }

                "10" -> {
                    txBuffer.delete(0, firstCr + 1)
                    val raw = (tempC * 10.0).roundToInt()
                    pushRxBytesLocked(byteArrayOf((raw and 0xFF).toByte(), ((raw ushr 8) and 0xFF).toByte()))
                }

                "7", "6", "21" -> {
                    val parts = bufStr.split('\r')
                    if (parts.size < 6) break
                    val start10 = parts[1].toLongOrNull() ?: 0L
                    val stop10 = parts[2].toLongOrNull() ?: 0L
                    val numSamples = (parts[3].toIntOrNull() ?: 1).coerceIn(1, TinyProtocol.SAFE_MAX_SAMPLES)
                    txBuffer.clear()
                    txBuffer.append(parts.drop(5).joinToString("\r"))

                    if (cmd == "21") {
                        generatorFreqHz = start10 * 10L
                        pushRxBytesLocked(
                            generateScanBytes("7", start10 * 10.0, stop10 * 10.0, 1),
                        )
                    } else if (cmd == "7" && start10 == 0L && stop10 == 0L && numSamples == 1) {
                        generatorFreqHz = 0L
                        pushRxBytesLocked(generateScanBytes("7", 0.0, 0.0, 1))
                    } else {
                        pushRxBytesLocked(
                            generateScanBytes(cmd, start10 * 10.0, stop10 * 10.0, numSamples),
                        )
                    }
                }

                else -> {
                    txBuffer.delete(0, firstCr + 1)
                }
            }
        }
    }

    private fun evaluateVirtualReflectionGamma(f: Double): Complex {
        if (f <= 0.0) return Complex.ZERO
        when (calStandardOverride) {
            SimCalStandard.OPEN -> return Complex(1.0, 0.0)
            SimCalStandard.SHORT -> return Complex(-1.0, 0.0)
            SimCalStandard.LOAD -> return Complex(0.0, 0.0)
            else -> Unit
        }
        val z0 = Complex(50.0, 0.0)
        val activeDut = dutOverride ?: virtualDut
        return when (activeDut) {
            VirtualDut.ANTENNA_145MHZ -> {
                val f0 = 145_000_000.0
                val bw = 9_500_000.0
                val q = f0 / bw
                val r = 52.0 + 14.0 * ((f - f0) / 10_000_000.0).pow(2)
                val x = 52.0 * q * (f / f0 - f0 / f)
                val z = Complex(r, x)
                (z - z0) / (z + z0)
            }

            VirtualDut.ANTENNA_HF_MULTIBAND -> {
                // Parallel 4-branch fan dipole (40m / 20m / 15m / 10m); 10m trimmed high for parallel loading
                var yTotal = Complex.ZERO
                for (b in HF_MULTIBAND_BRANCHES) {
                    val f0 = b[0]
                    val r0 = b[1]
                    val q = b[2]
                    val zBranch = Complex(r0, r0 * q * (f / f0 - f0 / f))
                    yTotal = yTotal + (Complex.ONE / zBranch)
                }
                val z = Complex.ONE / yTotal
                (z - z0) / (z + z0)
            }

            VirtualDut.ANTENNA_DISCONE -> {
                val fc = 75_000_000.0
                val u = f / fc
                val u2 = u * u
                val u4 = u2 * u2
                val rBase = 4.0 + 48.0 * (u4 / (1.0 + u4))
                val env = (u2 / (1.0 + u2)) / (1.0 + 0.12 * u)
                val phase = 2.0 * PI * (f / 175_000_000.0)
                val r = rBase + 9.0 * env * cos(phase)
                val xLow = -65.0 / (u + 0.6 * u * u2)
                val xGap = 2.0 * PI * f * 1.5e-9
                val x = xLow + 11.0 * env * sin(phase) + xGap
                val z = Complex(r, x)
                (z - z0) / (z + z0)
            }

            VirtualDut.INDUCTOR_1UH -> {
                val w = 2.0 * PI * f
                val zl = Complex(5.0, w * 1e-6)
                val zc = Complex(0.0, -1.0 / (w * 2e-12))
                val z = (zl * zc) / (zl + zc)
                (z - z0) / (z + z0)
            }

            VirtualDut.CAPACITOR_100PF -> {
                val w = 2.0 * PI * f
                val z = Complex(1.5, -1.0 / (w * 100e-12))
                (z - z0) / (z + z0)
            }

            VirtualDut.XTAL_10MHZ -> {
                val w = 2.0 * PI * f
                val rm = 18.0
                val lm = 12e-3
                val cm = 21.1086e-15
                val c0 = 4.5e-12
                val zm = Complex(rm, w * lm - 1.0 / (w * cm))
                val z0c = Complex(0.0, -1.0 / (w * c0))
                val z = (zm * z0c) / (zm + z0c)
                (z - z0) / (z + z0)
            }

            VirtualDut.COAX_3M5_RG58 -> {
                val lenM = 3.5
                val vf = 0.66
                val c = 299792458.0
                val tau = (2.0 * lenM) / (c * vf)
                val oneWayDb = 0.15 * sqrt(max(f, 1e6) / 1e8) * lenM
                val mag = 10.0.pow(-(2.0 * oneWayDb) / 20.0)
                Complex.fromPolar(mag, -2.0 * PI * f * tau)
            }

            else -> Complex(0.2, -0.1)
        }
    }

    private fun evaluateVirtualTransmissionS21(f: Double): Complex {
        when (calStandardOverride) {
            SimCalStandard.THRU -> return Complex(1.0, 0.0)
            SimCalStandard.ISO -> return Complex(1e-4, 0.0)
            else -> Unit
        }
        val activeDut = dutOverride ?: virtualDut
        return when (activeDut) {
            VirtualDut.BPF_50MHZ -> {
                val f0 = 50_000_000.0
                val bw = 4_000_000.0
                val u = (2.0 * (f - f0)) / bw
                val ilLinear = 10.0.pow(-1.5 / 20.0)
                val denom = Complex(1.0 - u * u, 1.4142 * u)
                Complex(ilLinear, 0.0) / denom
            }

            else -> Complex(0.5, -0.2)
        }
    }

    private fun generateScanBytes(
        cmd: String,
        startHz: Double,
        stopHz: Double,
        numSamples: Int,
    ): ByteArray {
        val out = ByteArray(numSamples * TinyProtocol.BYTES_PER_SAMPLE)
        val denom = if (numSamples > 1) (numSamples - 1).toDouble() else 1.0

        for (idx in 0 until numSamples) {
            val f = if (numSamples > 1) startHz + (idx * (stopHz - startHz)) / denom else startHz
            val prevF = if (idx > 0) startHz + ((idx - 1) * (stopHz - startHz)) / denom else f

            var m = if (cmd == "7") {
                val e00 = Complex.fromPolar(15000.0, -2.0 * PI * f * 1.5e-9)
                val e11 = Complex.fromPolar(0.08, -2.0 * PI * f * 0.8e-9)
                val tracking = Complex.fromPolar(220000.0, -2.0 * PI * f * 2.2e-9)
                val deltaE = (e00 * e11) - tracking
                val gamma = evaluateVirtualReflectionGamma(f)
                (e00 - (gamma * deltaE)) / (Complex.ONE - (gamma * e11))
            } else {
                val eIso = Complex.fromPolar(120.0, 0.4 - 2.0 * PI * f * 0.5e-9)
                val eThru = Complex.fromPolar(180000.0, -2.0 * PI * f * 3.0e-9)
                val s21 = evaluateVirtualTransmissionS21(f)
                eIso + (s21 * eThru)
            }

            // Inject switch-point glitch at 1.045 GHz and 1.525 GHz to validate peak suppression
            if (idx in 2 until (numSamples - 1)) {
                for (fSw in TinyProtocol.SWITCH_POINTS_HZ) {
                    val fSwD = fSw.toDouble()
                    if (prevF <= fSwD && f > fSwD) {
                        m = m.scale(1.45)
                        break
                    }
                }
            }

            // Tiny deterministic ADC dither
            val safeRe = if (m.re.isFinite()) m.re else 0.0
            val safeIm = if (m.im.isFinite()) m.im else 0.0
            val jitter = sin(idx * 12.9898) * 18.0
            val iVal = (safeRe + jitter).roundToInt()
            val qVal = (safeIm - jitter * 0.7).roundToInt()
            val mid = 1_000_000
            val p1 = (mid + iVal).coerceIn(0, 0xFFFFFF)
            val p2 = (mid - iVal).coerceIn(0, 0xFFFFFF)
            val p3 = (mid + qVal).coerceIn(0, 0xFFFFFF)
            val p4 = (mid - qVal).coerceIn(0, 0xFFFFFF)

            // Interleaved [p1, p3, p2, p4] 24-bit little-endian
            val o = idx * TinyProtocol.BYTES_PER_SAMPLE
            out[o] = (p1 and 0xFF).toByte()
            out[o + 1] = ((p1 ushr 8) and 0xFF).toByte()
            out[o + 2] = ((p1 ushr 16) and 0xFF).toByte()
            out[o + 3] = (p3 and 0xFF).toByte()
            out[o + 4] = ((p3 ushr 8) and 0xFF).toByte()
            out[o + 5] = ((p3 ushr 16) and 0xFF).toByte()
            out[o + 6] = (p2 and 0xFF).toByte()
            out[o + 7] = ((p2 ushr 8) and 0xFF).toByte()
            out[o + 8] = ((p2 ushr 16) and 0xFF).toByte()
            out[o + 9] = (p4 and 0xFF).toByte()
            out[o + 10] = ((p4 ushr 8) and 0xFF).toByte()
            out[o + 11] = ((p4 ushr 16) and 0xFF).toByte()
        }
        return out
    }

    private fun readFromQueueLocked(numBytes: Int): ByteArray {
        val out = ByteArray(numBytes)
        var dst = 0
        while (dst < numBytes) {
            val head = rxQueue.first()
            val avail = head.size - rxHeadOffset
            val take = minOf(avail, numBytes - dst)
            System.arraycopy(head, rxHeadOffset, out, dst, take)
            dst += take
            rxHeadOffset += take
            rxTotalBytes -= take
            if (rxHeadOffset >= head.size) {
                rxQueue.removeFirst()
                rxHeadOffset = 0
            }
        }
        return out
    }

    override suspend fun readExact(
        numBytes: Int,
        timeoutMs: Long,
        onProgress: ((received: Int, total: Int) -> Unit)?,
    ): ByteArray {
        check(isConnected) { "Simulator not connected" }
        val out = synchronized(ioLock) {
            check(rxTotalBytes >= numBytes) {
                "Simulator RX underflow: expected $numBytes, got $rxTotalBytes"
            }
            readFromQueueLocked(numBytes)
        }
        onProgress?.invoke(numBytes, numBytes)
        emitLog(
            dir = WireLogDir.RX,
            bytes = out.size,
            text = "${out.size} binary byte(s)",
            hex = TinyProtocol.toHexPreview(out),
        )
        return out
    }

    override suspend fun readLine(timeoutMs: Long): String {
        check(isConnected) { "Simulator not connected" }
        val raw = synchronized(ioLock) {
            var totalBeforeLf = -1
            var scanned = 0
            for (chunkIdx in 0 until rxQueue.size) {
                val chunk = rxQueue[chunkIdx]
                val start = if (chunkIdx == 0) rxHeadOffset else 0
                for (i in start until chunk.size) {
                    if (chunk[i] == 0x0A.toByte()) {
                        totalBeforeLf = scanned + (i - start) + 1
                        break
                    }
                }
                if (totalBeforeLf != -1) break
                scanned += chunk.size - start
            }
            check(totalBeforeLf != -1) { "Simulator RX: no ASCII line available" }
            readFromQueueLocked(totalBeforeLf)
        }
        val text = buildString(raw.size) {
            for (b in raw) {
                val c = b.toInt() and 0xFF
                if (c != 13 && c != 10) append(c.toChar())
            }
        }
        emitLog(
            dir = WireLogDir.RX,
            bytes = raw.size,
            text = text,
            hex = TinyProtocol.toHexPreview(raw),
        )
        return text
    }

    companion object {
        private val HF_MULTIBAND_BRANCHES = arrayOf(
            doubleArrayOf(7_100_000.0, 52.0, 12.0),
            doubleArrayOf(14_200_000.0, 48.0, 12.0),
            doubleArrayOf(21_200_000.0, 55.0, 11.0),
            doubleArrayOf(28_900_000.0, 54.0, 10.0),
        )
    }
}
