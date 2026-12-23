package com.minivna.tiny.client

import com.minivna.tiny.protocol.FirmwareInfo
import com.minivna.tiny.protocol.RawSample
import com.minivna.tiny.protocol.RawScanBlock
import com.minivna.tiny.protocol.ScanMode
import com.minivna.tiny.protocol.SupplyVoltageReading
import com.minivna.tiny.protocol.TemperatureReading
import com.minivna.tiny.protocol.TinyProtocol
import com.minivna.tiny.transport.VnaTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class DeviceStatus(
    val firmware: String,
    val isTiny: Boolean,
    val voltageV: Double,
    val tempC: Double,
)

/**
 * Mutex-serialized client for miniVNA Tiny over [VnaTransport] (USB OTG FTDI or Simulator).
 */
class MiniVnaTinyClient(
    @Volatile var transport: VnaTransport,
) {
    private val mutex = Mutex()

    suspend fun getFirmwareInfo(): FirmwareInfo = mutex.withLock {
        withContext(Dispatchers.IO) {
            transport.flushRx(25L)
            transport.write(TinyProtocol.buildAsciiCommand(TinyProtocol.cmdGetFirmwareInfo()))
            val line = transport.readLine(5_000L)
            val isTiny = line.startsWith(TinyProtocol.FW_PREFIX) ||
                (transport.kind == "sim" && line == "SIMULATOR")
            FirmwareInfo(raw = line, isTiny = isTiny)
        }
    }

    suspend fun getSupplyVoltage(): SupplyVoltageReading = mutex.withLock {
        withContext(Dispatchers.IO) {
            transport.flushRx(20L)
            transport.write(TinyProtocol.buildAsciiCommand(TinyProtocol.cmdGetSupplyVoltage()))
            val bytes = transport.readExact(2, 5_000L)
            TinyProtocol.decodeSupplyVoltage(bytes)
        }
    }

    suspend fun getTemperature(): TemperatureReading = mutex.withLock {
        withContext(Dispatchers.IO) {
            transport.flushRx(20L)
            transport.write(TinyProtocol.buildAsciiCommand(TinyProtocol.cmdGetTemperature()))
            val bytes = transport.readExact(2, 5_000L)
            TinyProtocol.decodeTemperature(bytes)
        }
    }

    suspend fun getDeviceStatus(): DeviceStatus {
        val fw = getFirmwareInfo()
        val supply = getSupplyVoltage()
        val temp = getTemperature()
        return DeviceStatus(
            firmware = fw.raw,
            isTiny = fw.isTiny,
            voltageV = supply.voltageV,
            tempC = temp.tempC,
        )
    }

    /**
     * Perform an S11 or S21 sweep with optional running overscan averaging.
     * Reads temperature and optional supply voltage before scanning, flushes RX before every command,
     * and sends post-scan RF park (`"7\r0\r0\r1\r0\r"` + 12-byte drain) when [parkAfterScan] is true.
     */
    suspend fun scan(
        mode: ScanMode = ScanMode.S11,
        startHz: Long,
        stopHz: Long,
        numSamples: Int = 400,
        overscans: Int = 1,
        freqCorrection: Double = 1.0,
        parkAfterScan: Boolean = true,
        onProgress: ((percent: Double, pass: Int, totalPasses: Int) -> Unit)? = null,
    ): RawScanBlock = mutex.withLock {
        withContext(Dispatchers.IO) {
            val nOverscans = overscans.coerceAtLeast(1)
            val nSamples = numSamples.coerceIn(2, TinyProtocol.SAFE_MAX_SAMPLES)

            transport.flushRx(20L)
            transport.write(TinyProtocol.buildAsciiCommand(TinyProtocol.cmdGetTemperature()))
            val tempBytes = transport.readExact(2, 5_000L)
            val tempC = TinyProtocol.decodeTemperature(tempBytes).tempC

            val supplyV: Double? = try {
                transport.flushRx(15L)
                transport.write(TinyProtocol.buildAsciiCommand(TinyProtocol.cmdGetSupplyVoltage()))
                val supBytes = transport.readExact(2, 3_000L)
                TinyProtocol.decodeSupplyVoltage(supBytes).voltageV
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                null
            }

            val cmdLines = when (mode) {
                ScanMode.S21 -> TinyProtocol.cmdScanTransmission(startHz, stopHz, nSamples, freqCorrection)
                ScanMode.S11 -> TinyProtocol.cmdScanReflection(startHz, stopHz, nSamples, freqCorrection)
            }
            val cmdBytes = TinyProtocol.buildAsciiCommand(cmdLines)
            val expectedBytes = nSamples * TinyProtocol.BYTES_PER_SAMPLE
            val timeoutMs = TinyProtocol.computeScanTimeoutMs(expectedBytes)

            val freqs = LongArray(nSamples)
            val sumP1 = DoubleArray(nSamples)
            val sumP2 = DoubleArray(nSamples)
            val sumP3 = DoubleArray(nSamples)
            val sumP4 = DoubleArray(nSamples)
            val sumI = DoubleArray(nSamples)
            val sumQ = DoubleArray(nSamples)

            try {
                for (pass in 0 until nOverscans) {
                    currentCoroutineContext().ensureActive()
                    transport.flushRx(20L)
                    transport.write(cmdBytes)
                    val rx = transport.readExact(expectedBytes, timeoutMs) { received, total ->
                        val overall = ((pass.toDouble() + received.toDouble() / total.toDouble()) / nOverscans.toDouble()) * 100.0
                        onProgress?.invoke(overall, pass + 1, nOverscans)
                    }
                    val samples = TinyProtocol.decodeScanSamples(rx, startHz, stopHz, nSamples)
                    for (idx in 0 until nSamples) {
                        val s = samples[idx]
                        if (pass == 0) freqs[idx] = s.frequencyHz
                        sumP1[idx] += s.p1
                        sumP2[idx] += s.p2
                        sumP3[idx] += s.p3
                        sumP4[idx] += s.p4
                        sumI[idx] += s.i
                        sumQ[idx] += s.q
                    }
                }

                if (parkAfterScan) {
                    currentCoroutineContext().ensureActive()
                    transport.flushRx(10L)
                    transport.write(TinyProtocol.buildAsciiCommand(TinyProtocol.cmdGeneratorStop()))
                    transport.readExact(TinyProtocol.BYTES_PER_SAMPLE, 3_000L)
                }
            } catch (ce: CancellationException) {
                if (parkAfterScan && transport.isConnected) {
                    withContext(NonCancellable + Dispatchers.IO) {
                        runCatching {
                            transport.flushRx(30L)
                            transport.write(TinyProtocol.buildAsciiCommand(TinyProtocol.cmdGeneratorStop()))
                            transport.readExact(TinyProtocol.BYTES_PER_SAMPLE, 1_500L)
                        }
                    }
                }
                throw ce
            }

            val invN = 1.0 / nOverscans.toDouble()
            val averagedSamples = List(nSamples) { idx ->
                RawSample(
                    frequencyHz = freqs[idx],
                    p1 = sumP1[idx] * invN,
                    p2 = sumP2[idx] * invN,
                    p3 = sumP3[idx] * invN,
                    p4 = sumP4[idx] * invN,
                    i = sumI[idx] * invN,
                    q = sumQ[idx] * invN,
                )
            }
            RawScanBlock(
                mode = mode,
                startHz = startHz,
                stopHz = stopHz,
                numSamples = nSamples,
                overscans = nOverscans,
                tempC = tempC,
                supplyV = supplyV,
                samples = averagedSamples,
                source = transport.kind,
            )
        }
    }

    suspend fun startGenerator(freqHz: Long, freqCorrection: Double = 1.0) = mutex.withLock {
        withContext(Dispatchers.IO) {
            transport.flushRx(20L)
            transport.write(TinyProtocol.buildAsciiCommand(TinyProtocol.cmdGeneratorStart(freqHz, freqCorrection)))
            // Firmware returns 1 dummy 12-byte sample; drain it cleanly
            transport.readExact(TinyProtocol.BYTES_PER_SAMPLE, 5_000L)
        }
    }

    suspend fun stopGenerator() = mutex.withLock {
        withContext(Dispatchers.IO) {
            transport.flushRx(20L)
            transport.write(TinyProtocol.buildAsciiCommand(TinyProtocol.cmdGeneratorStop()))
            transport.readExact(TinyProtocol.BYTES_PER_SAMPLE, 5_000L)
        }
    }
}
