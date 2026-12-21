package com.minivna.tiny

import com.minivna.tiny.client.MiniVnaTinyClient
import com.minivna.tiny.protocol.ScanMode
import com.minivna.tiny.protocol.TinyProtocol
import com.minivna.tiny.protocol.UnsafeCommandException
import com.minivna.tiny.transport.SimulatedVnaTransport
import com.minivna.tiny.transport.WireLogDir
import com.minivna.tiny.transport.WireLogEntry
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs

class TinyProtocolAndSafetyTest {

    @Test
    fun `wire frequency encoding uses 10 Hz units and unsigned integers`() {
        assertEquals("100000", TinyProtocol.encodeWireFrequency(1_000_000L))
        assertEquals("14550000", TinyProtocol.encodeWireFrequency(145_500_000L))
        assertEquals("300000000", TinyProtocol.encodeWireFrequency(3_000_000_000L))
        assertEquals("0", TinyProtocol.encodeWireFrequency(0L))
    }

    @Test
    fun `ASCII command builders emit CR-terminated US-ASCII`() {
        val s11 = TinyProtocol.buildAsciiCommand(TinyProtocol.cmdScanReflection(1_000_000L, 10_000_000L, 100))
        assertEquals("7\r100000\r1000000\r100\r0\r", String(s11, Charsets.US_ASCII))

        val s21 = TinyProtocol.buildAsciiCommand(TinyProtocol.cmdScanTransmission(40_000_000L, 60_000_000L, 200))
        assertEquals("6\r4000000\r6000000\r200\r0\r", String(s21, Charsets.US_ASCII))

        val genOn = TinyProtocol.buildAsciiCommand(TinyProtocol.cmdGeneratorStart(100_000_000L))
        assertEquals("21\r10000000\r10000000\r1\r0\r", String(genOn, Charsets.US_ASCII))

        val genOff = TinyProtocol.buildAsciiCommand(TinyProtocol.cmdGeneratorStop())
        assertEquals("7\r0\r0\r1\r0\r", String(genOff, Charsets.US_ASCII))
    }

    @Test
    fun `binary decoders handle supply, temperature, and interleaved p1 p3 p2 p4 samples`() {
        // Supply: raw = 850 -> 850*6/1024 = 4.98046875 V
        val supBytes = byteArrayOf((850 and 0xFF).toByte(), ((850 ushr 8) and 0xFF).toByte())
        val sup = TinyProtocol.decodeSupplyVoltage(supBytes)
        assertEquals(850, sup.raw)
        assertTrue(abs(sup.voltageV - 4.98046875) < 1e-6)

        // Temp: raw = 425 -> 42.5 C
        val tempBytes = byteArrayOf((425 and 0xFF).toByte(), ((425 ushr 8) and 0xFF).toByte())
        val temp = TinyProtocol.decodeTemperature(tempBytes)
        assertEquals(42.5, temp.tempC, 1e-9)

        // 12-byte [p1, p3, p2, p4] uint24 LE
        val p1 = 1_200_000
        val p3 = 950_000
        val p2 = 800_000
        val p4 = 1_050_000
        val buf = byteArrayOf(
            (p1 and 0xFF).toByte(), ((p1 ushr 8) and 0xFF).toByte(), ((p1 ushr 16) and 0xFF).toByte(),
            (p3 and 0xFF).toByte(), ((p3 ushr 8) and 0xFF).toByte(), ((p3 ushr 16) and 0xFF).toByte(),
            (p2 and 0xFF).toByte(), ((p2 ushr 8) and 0xFF).toByte(), ((p2 ushr 16) and 0xFF).toByte(),
            (p4 and 0xFF).toByte(), ((p4 ushr 8) and 0xFF).toByte(), ((p4 ushr 16) and 0xFF).toByte(),
        )
        val s = TinyProtocol.decodeRawSample(buf, 0)
        assertEquals(p1.toDouble(), s.p1, 0.0)
        assertEquals(p2.toDouble(), s.p2, 0.0)
        assertEquals(p3.toDouble(), s.p3, 0.0)
        assertEquals(p4.toDouble(), s.p4, 0.0)
        assertEquals(200_000.0, s.i, 0.0)
        assertEquals(-50_000.0, s.q, 0.0)
        assertEquals(40_000L, TinyProtocol.computeScanTimeoutMs(12_000))
        assertEquals(5_000L, TinyProtocol.computeScanTimeoutMs(12))
    }

    @Test
    fun `safety allow-list passes valid capture bytes and blocks bootloader and unknown commands`() {
        val validPayloads = listOf(
            "9\r",
            "10\r",
            "8\r",
            "7\r100001\r300003753\r785\r\r",
            "6\r100001\r300003753\r785\r\r",
            "7\r0\r0\r1\r0\r",
        )
        for (payload in validPayloads) {
            TinyProtocol.assertPayloadSafe(payload.toByteArray(Charsets.US_ASCII))
        }

        TinyProtocol.buildAsciiCommand(TinyProtocol.cmdGeneratorStart(100_000_000L))
        TinyProtocol.buildAsciiCommand(TinyProtocol.cmdGeneratorStop())

        val badCommands = listOf(
            listOf("99"),
            listOf("2", "0", "0", "0", "0", "0", "0"),
            listOf("5"),
            listOf("7", "100000", "400000000", "10", "0"),
            listOf("21", "1000000", "1000001", "1", "0"),
            listOf("9", "9"),
        )
        for (bad in badCommands) {
            try {
                TinyProtocol.buildAsciiCommand(bad)
                fail("Expected BLOCKED unsafe command for $bad")
            } catch (e: UnsafeCommandException) {
                assertTrue(e.message!!.contains("BLOCKED"))
            }
        }

        val badPayloads = listOf(
            "99\r",
            "9\r99\r",
            "9\n",
            "9",
            "7\r100000\r200000\r10\r0\r".repeat(3), // > 64 bytes
            "9A\r",
        )
        for (bad in badPayloads) {
            try {
                TinyProtocol.assertPayloadSafe(bad.toByteArray(Charsets.US_ASCII))
                fail("Expected BLOCKED unsafe payload for $bad")
            } catch (e: UnsafeCommandException) {
                assertTrue(e.message!!.contains("BLOCKED"))
            }
        }
    }

    @Test
    fun `transport write enforces second-layer safety allow-list and logs ERR on blocked payload`() = runTest {
        val tr = SimulatedVnaTransport()
        tr.connect()
        val captured = mutableListOf<WireLogEntry>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            tr.logFlow.take(1).collect { captured.add(it) }
        }
        try {
            tr.write("99\r".toByteArray(Charsets.US_ASCII))
            fail("Transport write must reject bootloader command 99\\r")
        } catch (e: UnsafeCommandException) {
            assertTrue(e.message!!.contains("BLOCKED"))
        }
        job.join()
        assertEquals(1, captured.size)
        assertEquals(WireLogDir.ERR, captured[0].dir)
        tr.disconnect()
    }

    @Test
    fun `client scan sends post-scan RF park command 7 0 0 1 0 by default`() = runTest {
        val tr = SimulatedVnaTransport()
        tr.connect()
        val client = MiniVnaTinyClient(tr)
        client.startGenerator(100_000_000L)
        assertEquals(100_000_000L, tr.generatorFreqHz)
        client.scan(mode = ScanMode.S11, startHz = 1_000_000L, stopHz = 10_000_000L, numSamples = 20)
        assertEquals(0L, tr.generatorFreqHz)
        tr.disconnect()
    }
}
