package com.minivna.tiny.transport

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.SystemClock
import com.hoho.android.usbserial.driver.FtdiSerialDriver
import com.hoho.android.usbserial.driver.ProbeTable
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.minivna.tiny.protocol.TinyProtocol
import com.minivna.tiny.protocol.UnsafeCommandException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Android USB Host API serial transport using `usb-serial-for-android` [FtdiSerialDriver].
 *
 * Configured for miniVNA Tiny (FTDI FT231X 0x0403:0x6015, optional FT232R 0x0403:0x6001)
 * at 921600 baud, 8N1, no flow control, with 200 ms post-open settle time and RX draining.
 */
class UsbOtgFtdiTransport(
    private val usbManager: UsbManager,
    private val targetDevice: UsbDevice? = null,
) : VnaTransport {

    override val kind: String = "usb"

    @Volatile
    override var isConnected: Boolean = false
        private set

    private val _logFlow = MutableSharedFlow<WireLogEntry>(extraBufferCapacity = 256)
    override val logFlow: SharedFlow<WireLogEntry> = _logFlow.asSharedFlow()

    @Volatile
    private var usbConnection: UsbDeviceConnection? = null
    @Volatile
    private var serialPort: UsbSerialPort? = null
    private val rxQueue = ArrayDeque<Byte>()
    private val queueLock = Any()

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

    override suspend fun connect() {
        withContext(Dispatchers.IO) {
            if (isConnected) return@withContext

            val prober = createTinyProber()
            val drivers = prober.findAllDrivers(usbManager)
            val driver = if (targetDevice != null) {
                drivers.firstOrNull { it.device.deviceId == targetDevice.deviceId }
            } else {
                drivers.firstOrNull()
            } ?: throw IllegalStateException("No miniVNA Tiny FTDI USB device found")

            val device = driver.device
            if (!usbManager.hasPermission(device)) {
                throw SecurityException("USB permission not granted for ${device.deviceName}")
            }

            val connection = usbManager.openDevice(device)
                ?: throw IOException("Unable to open USB device connection for ${device.deviceName}")

            val port = driver.ports.firstOrNull() ?: run {
                connection.close()
                throw IOException("FTDI driver exposed no serial ports")
            }

            try {
                port.open(connection)
                port.setParameters(
                    TinyProtocol.BAUD_RATE,
                    8,
                    UsbSerialPort.STOPBITS_1,
                    UsbSerialPort.PARITY_NONE,
                )
                usbConnection = connection
                serialPort = port
                synchronized(queueLock) { rxQueue.clear() }
                isConnected = true

                // Post-open settle delay (200 ms) and initial RX drain guarded for safe cleanup on cancellation
                delay(POST_OPEN_SETTLE_MS)
                flushRx(30L)
            } catch (t: Throwable) {
                runCatching { port.close() }
                runCatching { connection.close() }
                usbConnection = null
                serialPort = null
                isConnected = false
                throw t
            }

            val vid = device.vendorId.toString(16).padStart(4, '0')
            val pid = device.productId.toString(16).padStart(4, '0')
            emitLog(
                dir = WireLogDir.SYS,
                bytes = 0,
                text = "Opened USB FTDI @ ${TinyProtocol.BAUD_RATE} 8N1 (VID=0x$vid PID=0x$pid)",
            )
        }
    }

    override suspend fun disconnect() {
        withContext(NonCancellable + Dispatchers.IO) {
            val wasConnected = isConnected || serialPort != null || usbConnection != null
            isConnected = false
            runCatching { serialPort?.close() }
            runCatching { usbConnection?.close() }
            serialPort = null
            usbConnection = null
            synchronized(queueLock) { rxQueue.clear() }
            if (wasConnected) {
                emitLog(dir = WireLogDir.SYS, bytes = 0, text = "Disconnected USB FTDI port")
            }
        }
    }

    override suspend fun flushRx(quietMs: Long) {
        withContext(Dispatchers.IO) {
            val port = serialPort ?: return@withContext
            var dropped = 0
            synchronized(queueLock) {
                dropped += rxQueue.size
                rxQueue.clear()
            }

            // Purge both TX and RX hardware buffers (param 1 = TX, param 2 = RX in usb-serial-for-android 3.8.1)
            runCatching { port.purgeHwBuffers(true, true) }

            val scratch = ByteArray(4096)
            val readTimeout = quietMs.coerceIn(10L, 50L).toInt()
            repeat(5) {
                currentCoroutineContext().ensureActive()
                val n = try {
                    port.read(scratch, readTimeout)
                } catch (_: IOException) {
                    0
                }
                if (n > 0) {
                    dropped += n
                } else {
                    return@repeat
                }
            }

            if (dropped > 0) {
                emitLog(
                    dir = WireLogDir.SYS,
                    bytes = dropped,
                    text = "Flushed $dropped stale RX byte(s)",
                )
            }
        }
    }

    override suspend fun write(bytes: ByteArray) {
        val port = serialPort
        if (!isConnected || port == null) {
            throw IOException("USB serial port is not connected")
        }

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

        withContext(Dispatchers.IO) {
            port.write(bytes, USB_IO_TIMEOUT_MS)
        }
        emitLog(
            dir = WireLogDir.TX,
            bytes = bytes.size,
            text = TinyProtocol.toAsciiPreview(bytes),
            hex = TinyProtocol.toHexPreview(bytes),
        )
    }

    override suspend fun readExact(
        numBytes: Int,
        timeoutMs: Long,
        onProgress: ((received: Int, total: Int) -> Unit)?,
    ): ByteArray {
        val port = serialPort
        if (!isConnected || port == null) {
            throw IOException("USB serial port is not connected")
        }
        if (numBytes == 0) return ByteArray(0)

        return withContext(Dispatchers.IO) {
            val out = ByteArray(numBytes)
            var offset = 0
            var lastProgressBucket = -1
            var deadline = SystemClock.elapsedRealtime() +
                maxOf(timeoutMs, TinyProtocol.computeScanTimeoutMs(numBytes))
            val readBuf = ByteArray(READ_BUFFER_SIZE)

            fun reportProgressIfNeeded() {
                if (onProgress != null) {
                    val pct = (offset * 100) / numBytes
                    if (pct >= lastProgressBucket + 5 || offset == numBytes) {
                        lastProgressBucket = pct
                        onProgress(offset, numBytes)
                    }
                }
            }

            while (offset < numBytes) {
                currentCoroutineContext().ensureActive()

                val drainedFromQueue = synchronized(queueLock) {
                    var count = 0
                    while (offset < numBytes && rxQueue.isNotEmpty()) {
                        out[offset++] = rxQueue.removeFirst()
                        count++
                    }
                    count
                }
                if (drainedFromQueue > 0) {
                    reportProgressIfNeeded()
                    if (offset >= numBytes) break
                }

                val remainingMs = deadline - SystemClock.elapsedRealtime()
                if (remainingMs <= 0L) {
                    throw IOException("USB RX timeout after receiving $offset/$numBytes bytes")
                }

                val chunkTimeout = minOf(READ_CHUNK_TIMEOUT_MS, remainingMs).toInt().coerceAtLeast(10)
                val readCount = port.read(readBuf, chunkTimeout)
                if (readCount > 0) {
                    val take = minOf(readCount, numBytes - offset)
                    System.arraycopy(readBuf, 0, out, offset, take)
                    offset += take
                    if (readCount > take) {
                        synchronized(queueLock) {
                            for (idx in take until readCount) {
                                rxQueue.addLast(readBuf[idx])
                            }
                        }
                    }
                    // Refresh deadline on forward progress
                    deadline = SystemClock.elapsedRealtime() +
                        maxOf(timeoutMs, TinyProtocol.computeScanTimeoutMs(numBytes - offset))
                    reportProgressIfNeeded()
                }
            }

            emitLog(
                dir = WireLogDir.RX,
                bytes = numBytes,
                text = "$numBytes binary byte(s)",
                hex = TinyProtocol.toHexPreview(out),
            )
            out
        }
    }

    override suspend fun readLine(timeoutMs: Long): String {
        val port = serialPort
        if (!isConnected || port == null) {
            throw IOException("USB serial port is not connected")
        }

        return withContext(Dispatchers.IO) {
            val deadline = SystemClock.elapsedRealtime() + timeoutMs
            val readBuf = ByteArray(512)
            var result: String? = null

            while (result == null) {
                currentCoroutineContext().ensureActive()

                val lineRaw = synchronized(queueLock) {
                    val lfIdx = rxQueue.indexOfFirst { it == 0x0A.toByte() }
                    if (lfIdx != -1) {
                        val raw = ByteArray(lfIdx + 1)
                        for (i in 0..lfIdx) {
                            raw[i] = rxQueue.removeFirst()
                        }
                        raw
                    } else {
                        null
                    }
                }

                if (lineRaw != null) {
                    val text = buildString(lineRaw.size) {
                        for (b in lineRaw) {
                            val c = b.toInt() and 0xFF
                            if (c != 13 && c != 10) {
                                append(c.toChar())
                            }
                        }
                    }
                    emitLog(
                        dir = WireLogDir.RX,
                        bytes = lineRaw.size,
                        text = text,
                        hex = TinyProtocol.toHexPreview(lineRaw),
                    )
                    result = text
                } else {
                    val remainingMs = deadline - SystemClock.elapsedRealtime()
                    if (remainingMs <= 0L) {
                        throw IOException("Timeout waiting for ASCII line response")
                    }
                    val chunkTimeout = minOf(READ_CHUNK_TIMEOUT_MS, remainingMs).toInt().coerceAtLeast(10)
                    val readCount = port.read(readBuf, chunkTimeout)
                    if (readCount > 0) {
                        synchronized(queueLock) {
                            for (idx in 0 until readCount) {
                                rxQueue.addLast(readBuf[idx])
                            }
                        }
                    }
                }
            }
            result
        }
    }

    companion object {
        private const val POST_OPEN_SETTLE_MS = 200L
        private const val USB_IO_TIMEOUT_MS = 1000
        private const val READ_CHUNK_TIMEOUT_MS = 250L
        private const val READ_BUFFER_SIZE = 16384

        fun createTinyProbeTable(): ProbeTable = ProbeTable().apply {
            addProduct(
                TinyProtocol.FTDI_VENDOR_ID,
                TinyProtocol.FT231X_PRODUCT_ID,
                FtdiSerialDriver::class.java,
            )
            addProduct(
                TinyProtocol.FTDI_VENDOR_ID,
                TinyProtocol.FT232R_PRODUCT_ID,
                FtdiSerialDriver::class.java,
            )
        }

        fun createTinyProber(): UsbSerialProber = UsbSerialProber(createTinyProbeTable())

        fun isTinyCompatibleDevice(device: UsbDevice): Boolean {
            if (device.vendorId != TinyProtocol.FTDI_VENDOR_ID) return false
            return device.productId == TinyProtocol.FT231X_PRODUCT_ID ||
                device.productId == TinyProtocol.FT232R_PRODUCT_ID
        }
    }
}
