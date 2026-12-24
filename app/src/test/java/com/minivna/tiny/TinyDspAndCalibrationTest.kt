package com.minivna.tiny

import com.minivna.tiny.client.MiniVnaTinyClient
import com.minivna.tiny.dsp.CalibrationBlocks
import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.dsp.DspConfig
import com.minivna.tiny.dsp.FilterMode
import com.minivna.tiny.dsp.S11BlockStandardInput
import com.minivna.tiny.dsp.S11Calibration
import com.minivna.tiny.dsp.S11ErrorTerms
import com.minivna.tiny.dsp.S11Point
import com.minivna.tiny.dsp.S21BlockStandardInput
import com.minivna.tiny.dsp.S21Calibration
import com.minivna.tiny.dsp.S21ErrorTerms
import com.minivna.tiny.dsp.TinyDsp
import com.minivna.tiny.dsp.TransmissionLineZizl
import com.minivna.tiny.dsp.wrapPhase180
import com.minivna.tiny.protocol.RawSample
import com.minivna.tiny.protocol.RawScanBlock
import com.minivna.tiny.protocol.ScanMode
import com.minivna.tiny.transport.SimCalStandard
import com.minivna.tiny.transport.SimulatedVnaTransport
import com.minivna.tiny.transport.VirtualDut
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

class TinyDspAndCalibrationTest {

    @Test
    fun `wrapPhase180 wraps into open-180 to 180 via plus or minus 360 deg`() {
        assertEquals(180.0, wrapPhase180(180.0), 1e-9)
        assertEquals(180.0, wrapPhase180(-180.0), 1e-9)
        assertEquals(-179.0, wrapPhase180(181.0), 1e-9)
        assertEquals(179.0, wrapPhase180(-181.0), 1e-9)
        assertEquals(180.0, wrapPhase180(540.0), 1e-9)
        assertEquals(0.0, wrapPhase180(-360.0), 1e-9)
    }

    @Test
    fun `switch-point peak suppression replaces glitch samples at 1_045 GHz and 1_525 GHz`() {
        val samples = listOf(
            RawSample(1_000_000_000L, 10.0, 0.0, 10.0, 0.0, 10.0, 10.0),
            RawSample(1_040_000_000L, 10.0, 0.0, 10.0, 0.0, 10.0, 10.0),
            RawSample(1_050_000_000L, 99.0, 0.0, 99.0, 0.0, 99.0, 99.0),
            RawSample(1_520_000_000L, 20.0, 0.0, 20.0, 0.0, 20.0, 20.0),
            RawSample(1_530_000_000L, 88.0, 0.0, 88.0, 0.0, 88.0, 88.0),
            RawSample(1_600_000_000L, 20.0, 0.0, 20.0, 0.0, 20.0, 20.0),
        )
        val cleaned = TinyDsp.suppressSwitchPoints(samples)
        assertEquals(10.0, cleaned[2].i, 0.0)
        assertEquals(1_050_000_000L, cleaned[2].frequencyHz)
        assertEquals(20.0, cleaned[4].i, 0.0)
        assertEquals(1_530_000_000L, cleaned[4].frequencyHz)
    }

    @Test
    fun `temperature and I Q compensation is OFF by default and matches Tiny formula when enabled`() {
        val defaultCfg = DspConfig()
        assertFalse("Temp & I/Q comp must default to OFF", defaultCfg.enableTempIqComp)
        val passthrough = TinyDsp.applyTempAndIqCompensation(1000.0, 2000.0, 30.0, defaultCfg)
        assertEquals(1000.0, passthrough.re, 1e-9)
        assertEquals(2000.0, passthrough.im, 1e-9)

        val enabledCfg = defaultCfg.copy(
            enableTempIqComp = true,
            tempCorrection = 0.011,
            gainCorrection = 1.05,
            phaseCorrectionDeg = 5.0,
        )
        val res = TinyDsp.applyTempAndIqCompensation(1000.0, 2000.0, 30.0, enabledCfg)
        val tcf = 1.0 - (40.0 - 30.0) * 0.011
        val iT = 1000.0 * tcf
        val qT = 2000.0 * tcf
        val rad = 5.0 * PI / 180.0
        val expectedQ = (qT * 1.05 - iT * sin(rad)) / cos(rad)
        assertTrue(abs(res.re - iT) < 1e-9)
        assertTrue(abs(res.im - expectedQ) < 1e-9)
    }

    @Test
    fun `linear calibration interpolation interpolates complex error terms`() {
        val pts = listOf(
            S11ErrorTerms(10_000_000L, Complex(0.0, 0.0), Complex(0.0, 0.0), Complex(1.0, 0.0)),
            S11ErrorTerms(20_000_000L, Complex(10.0, -4.0), Complex(2.0, 2.0), Complex(5.0, 8.0)),
        )
        val mid = TinyDsp.interpolateS11CalibrationPoint(pts, 12_500_000L)!!
        assertEquals(2.5, mid.e00.re, 1e-9)
        assertEquals(-1.0, mid.e00.im, 1e-9)
        assertEquals(2.0, mid.deltaE.re, 1e-9)
        assertEquals(2.0, mid.deltaE.im, 1e-9)
    }

    @Test
    fun `end-to-end Simulator and Client covers SOL, S11, S21 BPF, RLC, crystal, cable, generator, auto-IQ`() = runTest {
        val tr = SimulatedVnaTransport()
        tr.connect()
        val client = MiniVnaTinyClient(tr)

        val status = client.getDeviceStatus()
        assertEquals("SIMULATOR", status.firmware)
        assertTrue(status.isTiny)
        assertTrue(abs(status.voltageV - 4.98) < 0.05)
        assertEquals(42.5, status.tempC, 1e-9)

        val cfg = DspConfig(enableTempIqComp = true, filterMode = FilterMode.NONE, peakSuppression = true)

        // 1. S11 SOL calibration (1-200 MHz, 400 pts) covering 130-160 MHz antenna and 100-200 MHz auto-cal
        tr.calStandardOverride = SimCalStandard.OPEN
        val openBlock = client.scan(ScanMode.S11, 1_000_000L, 200_000_000L, 400)
        tr.calStandardOverride = SimCalStandard.SHORT
        val shortBlock = client.scan(ScanMode.S11, 1_000_000L, 200_000_000L, 400)
        tr.calStandardOverride = SimCalStandard.LOAD
        val loadBlock = client.scan(ScanMode.S11, 1_000_000L, 200_000_000L, 400)
        tr.calStandardOverride = null
        val s11Cal = TinyDsp.buildS11CalibrationPoints(openBlock, shortBlock, loadBlock, cfg)

        // Verify Load re-scan yields RL < -40 dB and Z ~ 50 Ohm
        val loadSweep = TinyDsp.computeS11Sweep(loadBlock, s11Cal, cfg)
        assertTrue(loadSweep.samples[150].returnLossDb < -40.0)
        assertTrue(abs(loadSweep.samples[150].r - 50.0) < 0.5)

        // Verify 145 MHz dipole antenna resonance (with interpolation on 130-160 MHz grid)
        tr.virtualDut = VirtualDut.ANTENNA_145MHZ
        val antRaw = client.scan(ScanMode.S11, 130_000_000L, 160_000_000L, 151)
        val antSweep = TinyDsp.computeS11Sweep(antRaw, s11Cal, cfg)
        val minSwrSample = antSweep.samples.minBy { it.swr }
        assertTrue(abs(minSwrSample.frequencyHz - 145_000_000L) <= 500_000L)
        assertTrue(minSwrSample.swr < 1.15)

        // Verify Touchstone & CSV export
        assertTrue(TinyDsp.exportTouchstoneS1p(antSweep).contains("# HZ S RI R 50"))
        assertTrue(TinyDsp.exportS11Csv(antSweep).startsWith("frequency_hz,rl_db,"))

        // 2. S21 Thru-Isolation calibration & 50 MHz BPF
        tr.calStandardOverride = SimCalStandard.ISO
        val tOpen = client.scan(ScanMode.S21, 40_000_000L, 60_000_000L, 201)
        tr.calStandardOverride = SimCalStandard.THRU
        val tLoop = client.scan(ScanMode.S21, 40_000_000L, 60_000_000L, 201)
        tr.calStandardOverride = null
        val s21Cal = TinyDsp.buildS21CalibrationPoints(tOpen, tLoop, cfg)

        tr.virtualDut = VirtualDut.BPF_50MHZ
        val bpfRaw = client.scan(ScanMode.S21, 40_000_000L, 60_000_000L, 201)
        val bpfSweep = TinyDsp.computeS21Sweep(bpfRaw, s21Cal, cfg)
        val bpfAnalysis = TinyDsp.analyzeS21Filter(bpfSweep.samples)!!
        assertTrue(abs(bpfAnalysis.peakFreqHz - 50_000_000L) <= 200_000L)
        assertTrue(abs(bpfAnalysis.peakLossDb - -1.5) < 0.25)
        assertTrue(abs(bpfAnalysis.bwHz!! - 4_000_000.0) < 350_000.0)

        // 3. Inductor 1 uH + SRF analysis
        tr.virtualDut = VirtualDut.INDUCTOR_1UH
        val indRaw = client.scan(ScanMode.S11, 1_000_000L, 150_000_000L, 300)
        val indSweep = TinyDsp.computeS11Sweep(indRaw, s11Cal, cfg)
        val indRes = TinyDsp.analyzeComponentAndResonance(indSweep.samples)!!
        assertEquals("Inductor", indRes.componentType)
        assertTrue(abs(indRes.primaryValue.value - 1e-6) < 0.2e-6)
        assertNotNull(indRes.srfHz)
        assertTrue(abs(indRes.srfHz!! - 112_540_000.0) < 2_500_000.0)
        val rlcPt = TinyDsp.analyzeRlcAtPoint(indSweep.samples[20])
        assertTrue(rlcPt.rp!! >= rlcPt.rs)

        // 4. 10 MHz crystal series/parallel resonance
        tr.virtualDut = VirtualDut.XTAL_10MHZ
        val xtalRaw = client.scan(ScanMode.S11, 9_950_000L, 10_080_000L, 400)
        val xtalSweep = TinyDsp.computeS11Sweep(xtalRaw, s11Cal, cfg)
        val xtalRes = TinyDsp.analyzeComponentAndResonance(xtalSweep.samples)!!
        assertTrue(abs(xtalRes.fSeriesHz - 10_000_000.0) < 5_000.0)
        assertNotNull(xtalRes.fParallelHz)
        assertTrue(abs(xtalRes.fParallelHz!! - 10_023_000.0) < 5_000.0)

        // 5. 3.5 m RG-58 coax cable length & one-way loss
        tr.virtualDut = VirtualDut.COAX_3M5_RG58
        val cableRaw = client.scan(ScanMode.S11, 1_000_000L, 120_000_000L, 800)
        val cableSweep = TinyDsp.computeS11Sweep(cableRaw, s11Cal, cfg)
        val cableRes = TinyDsp.analyzeCable(cableSweep.samples, velocityFactor = 0.66, knownLengthM = 3.5)!!
        assertTrue(cableRes.crossings.size >= 3)
        assertTrue(abs(cableRes.lengthM!! - 3.5) < 0.08)
        assertTrue(abs(cableRes.computedVf!! - 0.66) < 0.015)
        assertTrue(cableRes.crossings[0].oneWayLossDb > 0.1 && cableRes.crossings[0].oneWayLossDb < 2.0)

        // 6. Generator start / stop (12 dummy bytes drained cleanly)
        client.startGenerator(145_500_000L)
        assertEquals(145_500_000L, tr.generatorFreqHz)
        client.stopGenerator()
        assertEquals(0L, tr.generatorFreqHz)

        // 7. I/Q Auto-Calibration on 100-200 MHz open coax + overscan averaging + MA4 filter
        tr.virtualDut = VirtualDut.COAX_3M5_RG58
        val autoCalRaw = client.scan(ScanMode.S11, 100_000_000L, 200_000_000L, 200, overscans = 2)
        val autoCalRes = TinyDsp.runIqAutoCalibration(autoCalRaw, openBlock, shortBlock, loadBlock, cfg)
        assertTrue(autoCalRes.gainCorrection in 0.5..2.0)
        assertTrue(autoCalRes.phaseCorrectionDeg in -20.0..20.0)
        assertTrue(autoCalRes.minDiffMagnitude.isFinite())

        val averaged = TinyDsp.averageRawBlocks(listOf(openBlock, openBlock))
        assertEquals(2, averaged.overscans)
        val smoothed = TinyDsp.applyMovingAverage(openBlock.samples, FilterMode.MA4)
        assertEquals(openBlock.samples.size, smoothed.size)

        tr.disconnect()
    }

    @Test
    fun `uncalibrated S11 with real-device raw magnitudes is not clipped flat`() {
        val n = 200
        val samples = List(n) { k ->
            val f = (1e6 + (k * (3e9 - 1e6)) / (n - 1)).toLong()
            val m = 3e6 * (1e5 / 3e6).pow(k.toDouble() / (n - 1))
            RawSample(f, 0.0, 0.0, 0.0, 0.0, m, 0.0)
        }
        val block = RawScanBlock(
            mode = ScanMode.S11,
            startHz = samples.first().frequencyHz,
            stopHz = samples.last().frequencyHz,
            numSamples = n,
            tempC = 40.0,
            samples = samples,
        )
        val sw = TinyDsp.computeS11Sweep(block, null, DspConfig())
        val rl = sw.samples.map { it.returnLossDb }
        val swr = sw.samples.map { it.swr }
        assertTrue(rl.all { it.isFinite() })
        assertTrue("RL trace must show shape, not a flat 0 dB line", rl.max() - rl.min() > 20.0)
        assertTrue("uncalibrated SWR must stay bounded, got ${swr.max()}", swr.max() <= 25.0)
        assertTrue(sw.samples.all { it.swr.isFinite() && it.r.isFinite() && it.x.isFinite() })
    }

    @Test
    fun `narrowband noisy uncalibrated S11 with single glitch spike keeps noise visible and SWR bounded`() {
        val n = 300
        val samples = List(n) { k ->
            val f = (130e6 + (k * (160e6 - 130e6)) / (n - 1)).toLong()
            val m = if (k == 150) 5_000_000.0 else 1_500_000.0 + sin(k * 1.7) * 20_000.0
            val ph = 0.3 + cos(k * 0.9) * 0.15
            RawSample(f, 0.0, 0.0, 0.0, 0.0, m * cos(ph), m * sin(ph))
        }
        val block = RawScanBlock(
            mode = ScanMode.S11,
            startHz = samples.first().frequencyHz,
            stopHz = samples.last().frequencyHz,
            numSamples = n,
            tempC = 40.0,
            samples = samples,
        )
        val sw = TinyDsp.computeS11Sweep(block, null, DspConfig())
        val nonGlitchRl = sw.samples.filterIndexed { idx, _ -> idx != 150 }.map { it.returnLossDb }
        val rlSpan = nonGlitchRl.max() - nonGlitchRl.min()
        val swr = sw.samples.map { it.swr }
        val uVals = sw.samples.map { it.u }
        val vVals = sw.samples.map { it.v }

        assertTrue("expected visible dBFS noise span, got $rlSpan", rlSpan > 0.15 && rlSpan < 1.0)
        assertTrue("SWR must not spike on outlier, got ${swr.max()}", swr.max() <= 25.0)
        assertTrue(sw.samples.all { hypot(it.u, it.v) < 1.0 })
        assertTrue(uVals.max() - uVals.min() > 0.05)
        assertTrue(vVals.max() - vVals.min() > 0.05)
    }

    @Test
    fun `calibrated S11 SWR has no discontinuity near Gamma=1 and caps at 999_9`() {
        val cal = S11Calibration(
            calTempC = 40.0,
            startHz = 100_000_000L,
            stopHz = 200_000_000L,
            numSamples = 2,
            points = listOf(
                S11ErrorTerms(100_000_000L, Complex.ZERO, Complex.ZERO, Complex(-1.0, 0.0)),
                S11ErrorTerms(200_000_000L, Complex.ZERO, Complex.ZERO, Complex(-1.0, 0.0)),
            ),
        )
        val cfg = DspConfig(enableTempIqComp = false, peakSuppression = false)
        val samples = listOf(
            RawSample(100_000_000L, 0.0, 0.0, 0.0, 0.0, 0.99, 0.0),
            RawSample(150_000_000L, 0.0, 0.0, 0.0, 0.0, 0.99989, 0.0),
            RawSample(200_000_000L, 0.0, 0.0, 0.0, 0.0, 1.05, 0.0),
        )
        val block = RawScanBlock(
            mode = ScanMode.S11,
            startHz = 100_000_000L,
            stopHz = 200_000_000L,
            numSamples = 3,
            tempC = 40.0,
            samples = samples,
        )
        val sw = TinyDsp.computeS11Sweep(block, cal, cfg)
        assertTrue(sw.samples[0].swr < 250.0)
        assertEquals(999.9, sw.samples[1].swr, 0.0)
        assertEquals(999.9, sw.samples[2].swr, 0.0)
        assertTrue(sw.samples.all { it.swr <= 999.9 })
    }

    @Test
    fun `uncalibrated S21 uses ADC_FULL_SCALE so strong hardware signals stay at or below 0 dBFS`() {
        val samples = listOf(
            RawSample(10_000_000L, 0.0, 0.0, 0.0, 0.0, 3_000_000.0, 0.0),
            RawSample(50_000_000L, 0.0, 0.0, 0.0, 0.0, 150_000.0, 0.0),
        )
        val block = RawScanBlock(
            mode = ScanMode.S21,
            startHz = 10_000_000L,
            stopHz = 50_000_000L,
            numSamples = 2,
            tempC = 40.0,
            samples = samples,
        )
        val sw = TinyDsp.computeS21Sweep(block, null, DspConfig())
        assertTrue(sw.samples[0].transmissionLossDb < 0.0 && sw.samples[0].transmissionLossDb > -10.0)
        assertTrue(sw.samples[1].transmissionLossDb < sw.samples[0].transmissionLossDb)
        assertTrue(abs(sw.samples[0].mag - (3_000_000.0 / TinyDsp.ADC_FULL_SCALE)) < 1e-9)
    }

    @Test
    fun `FIR presets have exact lengths, preserve DC, and smooth noise`() {
        assertEquals(45, FilterMode.FIR_LP_300_10K_45.taps.size)
        assertEquals(45, FilterMode.FIR_LP_100_1K_45.taps.size)
        assertEquals(77, FilterMode.FIR_LP_250_1K_77.taps.size)
        assertEquals(77, FilterMode.FIR_LP_100_1K_77.taps.size)
        assertEquals(77, FilterMode.FIR_BP_4K_6K_20K_77.taps.size)

        val n = 200
        val constSamples = List(n) { k ->
            RawSample(1_000_000L + k * 100_000L, 0.0, 0.0, 0.0, 0.0, 1000.0, -500.0)
        }
        val lpModes = listOf(
            FilterMode.FIR_LP_300_10K_45,
            FilterMode.FIR_LP_100_1K_45,
            FilterMode.FIR_LP_250_1K_77,
            FilterMode.FIR_LP_100_1K_77,
        )
        for (mode in lpModes) {
            val tapSum = mode.taps.sum()
            val out = TinyDsp.applyFirFilter(constSamples, mode)
            assertTrue(abs(out[100].i - 1000.0 * tapSum) < 1e-6)
            assertTrue(abs(out[100].q - (-500.0 * tapSum)) < 1e-6)
            if (mode != FilterMode.FIR_LP_300_10K_45) {
                assertTrue(abs(tapSum - 1.0) < 1e-3)
            } else {
                assertTrue(abs(tapSum - 0.950126) < 1e-6)
            }
        }
        val bpSum = FilterMode.FIR_BP_4K_6K_20K_77.taps.sum()
        assertTrue(abs(bpSum) < 1e-4)

        val noisy = List(n) { k ->
            RawSample(1_000_000L + k * 100_000L, 0.0, 0.0, 0.0, 0.0, 1000.0 + (if (k % 2 == 0) 200.0 else -200.0), 0.0)
        }
        val bpOut = TinyDsp.applyFirFilter(noisy, FilterMode.FIR_BP_4K_6K_20K_77)
        assertTrue(bpOut.all { it.i.isFinite() && it.q.isFinite() })
        val lpOut = TinyDsp.applyFirFilter(noisy, FilterMode.FIR_LP_100_1K_77)
        assertTrue(abs(lpOut[100].i - 1000.0) < 20.0)
    }

    @Test
    fun `ZIZL transmission line transform matches quarter-wave formula and de-embeds cleanly`() {
        val freqHz = 100_000_000.0
        val vfHf = 0.66
        val lenQuarterFt = (TransmissionLineZizl.TL_SL * vfHf) / (4.0 * 100.0)
        val zIn = TransmissionLineZizl.transformImpedanceZizl(
            zLoad = Complex(25.0, 0.0),
            freqHz = freqHz,
            lenFt = lenQuarterFt,
            z0Hf = 50.0,
            vfHf = vfHf,
            k0 = 0.0,
            k1 = 0.0,
            k2 = 0.0,
        )
        assertTrue("expected 100 ohm, got ${zIn.re}", abs(zIn.re - 100.0) < 1e-6)
        assertTrue("expected 0 j, got ${zIn.im}", abs(zIn.im) < 1e-6)

        val dutZ = Complex(37.5, -24.2)
        val rg58 = TransmissionLineZizl.COAX_TL_PRESETS.first { it.id == "rg58" }
        val measZ = TransmissionLineZizl.transformImpedanceZizl(
            zLoad = dutZ,
            freqHz = 145_000_000.0,
            lenFt = 10.0,
            z0Hf = rg58.z0Hf,
            vfHf = rg58.vfHf,
            k0 = rg58.k0,
            k1 = rg58.k1,
            k2 = rg58.k2,
        )
        val recoveredZ = TransmissionLineZizl.deembedImpedanceZizl(
            zMeasured = measZ,
            freqHz = 145_000_000.0,
            lenFt = 10.0,
            z0Hf = rg58.z0Hf,
            vfHf = rg58.vfHf,
            k0 = rg58.k0,
            k1 = rg58.k1,
            k2 = rg58.k2,
        )
        assertTrue("re mismatch: ${recoveredZ.re}", abs(recoveredZ.re - dutZ.re) < 1e-6)
        assertTrue("im mismatch: ${recoveredZ.im}", abs(recoveredZ.im - dutZ.im) < 1e-6)
    }

    @Test
    fun `simulator excludes cal standards from VirtualDut and models multiband HF and discone antennas`() = runTest {
        assertTrue(VirtualDut.entries.none { it.id.startsWith("cal_") })

        val tr = SimulatedVnaTransport()
        tr.connect()
        val client = MiniVnaTinyClient(tr)
        val cfg = DspConfig(enableTempIqComp = false, filterMode = FilterMode.NONE, peakSuppression = true)

        // Multiband HF fan dipole calibrated on 1-40 MHz
        tr.calStandardOverride = SimCalStandard.OPEN
        val hfOpen = client.scan(ScanMode.S11, 1_000_000L, 40_000_000L, 400)
        tr.calStandardOverride = SimCalStandard.SHORT
        val hfShort = client.scan(ScanMode.S11, 1_000_000L, 40_000_000L, 400)
        tr.calStandardOverride = SimCalStandard.LOAD
        val hfLoad = client.scan(ScanMode.S11, 1_000_000L, 40_000_000L, 400)
        tr.calStandardOverride = null
        val hfCal = TinyDsp.buildS11CalibrationPoints(hfOpen, hfShort, hfLoad, cfg)

        tr.virtualDut = VirtualDut.ANTENNA_HF_MULTIBAND
        val hfRaw = client.scan(ScanMode.S11, 1_000_000L, 40_000_000L, 400)
        val hfSweep = TinyDsp.computeS11Sweep(hfRaw, hfCal, cfg)
        assertTrue("Expected passive |Γ| < 1 on HF multiband", hfSweep.samples.all { it.mag < 1.0 })
        val hfResonances = TinyDsp.detectS11Resonances(hfSweep.samples)
        assertEquals("Expected 4 resonances on fan dipole, got ${hfResonances.map { it.frequencyHz / 1e6 }}", 4, hfResonances.size)
        val expectedMhz = listOf(7.1, 14.2, 21.2, 28.5)
        expectedMhz.zip(hfResonances).forEach { (targetMhz, res) ->
            val actualMhz = res.frequencyHz / 1e6
            assertTrue("Expected resonance near $targetMhz MHz, got $actualMhz MHz", abs(actualMhz - targetMhz) <= 0.5)
            assertTrue("Expected SWR < 1.4 near $targetMhz MHz, got ${res.swr}", res.swr < 1.4)
        }

        // Wideband discone calibrated on 20-3000 MHz
        tr.calStandardOverride = SimCalStandard.OPEN
        val dOpen = client.scan(ScanMode.S11, 20_000_000L, 3_000_000_000L, 300)
        tr.calStandardOverride = SimCalStandard.SHORT
        val dShort = client.scan(ScanMode.S11, 20_000_000L, 3_000_000_000L, 300)
        tr.calStandardOverride = SimCalStandard.LOAD
        val dLoad = client.scan(ScanMode.S11, 20_000_000L, 3_000_000_000L, 300)
        tr.calStandardOverride = null
        val dCal = TinyDsp.buildS11CalibrationPoints(dOpen, dShort, dLoad, cfg)

        tr.virtualDut = VirtualDut.ANTENNA_DISCONE
        val dRaw = client.scan(ScanMode.S11, 20_000_000L, 3_000_000_000L, 300)
        val dSweep = TinyDsp.computeS11Sweep(dRaw, dCal, cfg)
        assertTrue("Expected passive |Γ| < 1 on discone", dSweep.samples.all { it.mag < 1.0 })
        val lowBand = dSweep.samples.filter { it.frequencyHz in 20_000_000L..40_000_000L }
        assertTrue("Expected low-band SWR > 10.0 below cutoff, got ${lowBand.map { it.swr }}", lowBand.all { it.swr > 10.0 })
        val passBand = dSweep.samples.filter { it.frequencyHz in 120_000_000L..2_500_000_000L }
        val maxPassSwr = passBand.maxOf { it.swr }
        assertTrue("Expected broadband SWR < 2.0 across 120-2500 MHz, got $maxPassSwr", maxPassSwr < 2.0)

        tr.disconnect()
    }

    @Test
    fun `simulator 2m antenna on VHF detects ~145 MHz resonance both uncalibrated and calibrated`() = runTest {
        val tr = SimulatedVnaTransport()
        tr.connect()
        tr.virtualDut = VirtualDut.ANTENNA_145MHZ
        val client = MiniVnaTinyClient(tr)
        val cfg = DspConfig(enableTempIqComp = false, filterMode = FilterMode.NONE, peakSuppression = true)

        // Uncalibrated VHF sweep (e.g., USB cal paused in Simulator mode)
        val raw = client.scan(ScanMode.S11, 100_000_000L, 180_000_000L, 300)
        val uncalSweep = TinyDsp.computeS11Sweep(raw, s11Cal = null, cfg = cfg)
        val uncalRes = TinyDsp.detectS11Resonances(uncalSweep.samples)
        assertTrue(
            "Expected resonance near 145 MHz uncalibrated, got ${uncalRes.map { it.frequencyHz / 1e6 }}",
            uncalRes.any { abs(it.frequencyHz / 1e6 - 145.0) <= 5.0 },
        )

        // Calibrated Simulator SOL sweep
        tr.calStandardOverride = SimCalStandard.OPEN
        val open = client.scan(ScanMode.S11, 100_000_000L, 180_000_000L, 300)
        tr.calStandardOverride = SimCalStandard.SHORT
        val short = client.scan(ScanMode.S11, 100_000_000L, 180_000_000L, 300)
        tr.calStandardOverride = SimCalStandard.LOAD
        val load = client.scan(ScanMode.S11, 100_000_000L, 180_000_000L, 300)
        tr.calStandardOverride = null
        val simCal = TinyDsp.buildS11CalibrationPoints(open, short, load, cfg)

        val calSweep = TinyDsp.computeS11Sweep(raw, s11Cal = simCal, cfg = cfg)
        val calRes = TinyDsp.detectS11Resonances(calSweep.samples)
        assertTrue(
            "Expected resonance near 145 MHz calibrated, got ${calRes.map { it.frequencyHz / 1e6 }}",
            calRes.any { abs(it.frequencyHz / 1e6 - 145.0) <= 2.0 },
        )

        tr.disconnect()
    }

    @Test
    fun `simulator dutOverride simulates 3_5m coax while 2m antenna remains selected`() = runTest {
        val tr = SimulatedVnaTransport()
        tr.connect()
        tr.virtualDut = VirtualDut.ANTENNA_145MHZ
        val client = MiniVnaTinyClient(tr)
        val cfg = DspConfig(enableTempIqComp = false, filterMode = FilterMode.NONE, peakSuppression = true)

        tr.calStandardOverride = SimCalStandard.OPEN
        val open = client.scan(ScanMode.S11, 1_000_000L, 120_000_000L, 400)
        tr.calStandardOverride = SimCalStandard.SHORT
        val short = client.scan(ScanMode.S11, 1_000_000L, 120_000_000L, 400)
        tr.calStandardOverride = SimCalStandard.LOAD
        val load = client.scan(ScanMode.S11, 1_000_000L, 120_000_000L, 400)
        tr.calStandardOverride = null
        val s11Cal = TinyDsp.buildS11CalibrationPoints(open, short, load, cfg)

        // Override simulates coax without mutating virtualDut
        tr.dutOverride = VirtualDut.COAX_3M5_RG58
        val coaxRaw = client.scan(ScanMode.S11, 1_000_000L, 120_000_000L, 800)
        tr.dutOverride = null
        assertEquals(VirtualDut.ANTENNA_145MHZ, tr.virtualDut)

        val coaxSweep = TinyDsp.computeS11Sweep(coaxRaw, s11Cal, cfg)
        val cableResult = TinyDsp.analyzeCable(coaxSweep.samples, velocityFactor = 0.66)
        assertNotNull(cableResult)
        assertTrue("Expected coax crossings, got ${cableResult!!.crossings.size}", cableResult.crossings.size >= 2)
        assertNotNull(cableResult.lengthM)
        assertTrue("Expected ~3.5 m coax length, got ${cableResult.lengthM}", abs(cableResult.lengthM!! - 3.5) < 0.25)

        // After clearing override, 2m antenna behavior is restored
        val antRaw = client.scan(ScanMode.S11, 130_000_000L, 160_000_000L, 151)
        val antSweep = TinyDsp.computeS11Sweep(antRaw, s11Cal, cfg)
        val minSwrSample = antSweep.samples.minBy { it.swr }
        assertTrue(abs(minSwrSample.frequencyHz - 145_000_000L) <= 1_000_000L)

        tr.disconnect()
    }

    @Test
    fun `six-block calibration sweeps continuously across seams and enforces strict 100pct coverage`() = runTest {
        val tr = SimulatedVnaTransport()
        tr.connect()
        val client = MiniVnaTinyClient(tr)
        val cfg = DspConfig(enableTempIqComp = false, filterMode = FilterMode.NONE, peakSuppression = true)

        val s11Inputs = mutableListOf<S11BlockStandardInput>()
        val s21Inputs = mutableListOf<S21BlockStandardInput>()
        val loadBlocks = mutableMapOf<String, RawScanBlock>()
        for (def in CalibrationBlocks.ALL) {
            tr.calStandardOverride = SimCalStandard.SHORT
            val s = client.scan(ScanMode.S11, def.startHz, def.stopHz, 120)
            tr.calStandardOverride = SimCalStandard.OPEN
            val o = client.scan(ScanMode.S11, def.startHz, def.stopHz, 120)
            tr.calStandardOverride = SimCalStandard.LOAD
            val l = client.scan(ScanMode.S11, def.startHz, def.stopHz, 120)
            loadBlocks[def.id] = l
            s11Inputs.add(S11BlockStandardInput(def.id, open = o, short = s, load = l))

            tr.calStandardOverride = SimCalStandard.ISO
            val iso = client.scan(ScanMode.S21, def.startHz, def.stopHz, 80)
            tr.calStandardOverride = SimCalStandard.THRU
            val thru = client.scan(ScanMode.S21, def.startHz, def.stopHz, 80)
            s21Inputs.add(S21BlockStandardInput(def.id, topen = iso, loop = thru))
        }
        tr.calStandardOverride = null

        val fullS11Cal = TinyDsp.buildS11CalibrationFromBlocks(s11Inputs, cfg)!!
        assertEquals(CalibrationBlocks.ALL.map { it.id }, fullS11Cal.calibratedBlockIds())
        assertTrue(fullS11Cal.coversRange(1_000_000L, 3_000_000_000L))

        val seamRanges = listOf(
            20_000_000L to 40_000_000L,
            80_000_000L to 120_000_000L,
            250_000_000L to 350_000_000L,
            950_000_000L to 1_100_000_000L,
            1_900_000_000L to 2_100_000_000L,
        )
        tr.calStandardOverride = SimCalStandard.LOAD
        for ((startHz, stopHz) in seamRanges) {
            val rawLoad = client.scan(ScanMode.S11, startHz, stopHz, 61)
            val sweep = TinyDsp.computeS11Sweep(rawLoad, fullS11Cal, cfg)
            assertTrue("Expected calibrated seam sweep $startHz..$stopHz", sweep.calibrated)
            assertTrue("Expected passive |Γ| < 1", sweep.samples.all { it.mag < 1.0 })
            assertTrue(
                "Expected load RL < -35 dB across seam $startHz..$stopHz, worst=${sweep.samples.maxOf { it.returnLossDb }}",
                sweep.samples.all { it.returnLossDb < -35.0 },
            )
        }
        tr.calStandardOverride = null

        // Strict coverage: partial blocks (hf + vhf, missing low_vhf) must NOT calibrate gap or crossing sweeps
        val partialInputs = s11Inputs.filter { it.blockId == "hf" || it.blockId == "vhf" }
        val partialS11Cal = TinyDsp.buildS11CalibrationFromBlocks(partialInputs, cfg)!!
        assertTrue(partialS11Cal.coversRange(1_000_000L, 30_000_000L))
        assertTrue(partialS11Cal.coversRange(100_000_000L, 300_000_000L))
        assertTrue(!partialS11Cal.coversRange(50_000_000L, 52_000_000L))
        assertTrue(!partialS11Cal.coversRange(25_000_000L, 35_000_000L))
        assertTrue(!partialS11Cal.coversRange(10_000_000L, 200_000_000L))

        val gapRaw = client.scan(ScanMode.S11, 50_000_000L, 52_000_000L, 11)
        assertTrue(!TinyDsp.computeS11Sweep(gapRaw, partialS11Cal, cfg).calibrated)
        val crossRaw = client.scan(ScanMode.S11, 25_000_000L, 35_000_000L, 11)
        assertTrue(!TinyDsp.computeS11Sweep(crossRaw, partialS11Cal, cfg).calibrated)
        val spanGapRaw = client.scan(ScanMode.S11, 10_000_000L, 200_000_000L, 2)
        assertTrue(!TinyDsp.computeS11Sweep(spanGapRaw, partialS11Cal, cfg).calibrated)
        val insideHf = TinyDsp.computeS11Sweep(loadBlocks["hf"]!!, partialS11Cal, cfg)
        assertTrue(insideHf.calibrated)

        // Same strict check for S21
        val partialS21Cal = TinyDsp.buildS21CalibrationFromBlocks(
            s21Inputs.filter { it.blockId == "hf" || it.blockId == "vhf" },
            cfg,
        )!!
        val s21GapRaw = client.scan(ScanMode.S21, 50_000_000L, 52_000_000L, 11)
        assertTrue(!TinyDsp.computeS21Sweep(s21GapRaw, partialS21Cal, cfg).calibrated)
        val s21InsideRaw = client.scan(ScanMode.S21, 10_000_000L, 20_000_000L, 11)
        assertTrue(TinyDsp.computeS21Sweep(s21InsideRaw, partialS21Cal, cfg).calibrated)

        // Per-block preprocessing isolation: MA10 filter must not shift the start of block 2 using block 1
        val maCfg = DspConfig(enableTempIqComp = false, filterMode = FilterMode.MA10, peakSuppression = false)
        val isolatedCal = TinyDsp.buildS11CalibrationFromBlocks(s11Inputs.take(2), maCfg)!!
        val block2Only = TinyDsp.buildS11CalibrationPoints(
            s11Inputs[1].open,
            s11Inputs[1].short,
            s11Inputs[1].load,
            maCfg,
        )
        val seg2 = isolatedCal.segments[1]
        assertEquals(block2Only.points.first().e00.re, seg2.points.first().e00.re, 1e-12)
        assertEquals(block2Only.points.first().e00.im, seg2.points.first().e00.im, 1e-12)

        tr.disconnect()
    }

    @Test
    fun `runIqAutoCalibration rejects empty or singular blocks cleanly`() {
        val cfg = DspConfig()
        val empty = RawScanBlock(ScanMode.S11, 100_000_000L, 200_000_000L, 0, 1, 40.0, 5.0, emptyList())
        val valid = RawScanBlock(
            ScanMode.S11,
            100_000_000L,
            200_000_000L,
            2,
            1,
            40.0,
            5.0,
            listOf(
                RawSample(100_000_000L, 0.0, 0.0, 0.0, 0.0, 100.0, 0.0),
                RawSample(200_000_000L, 0.0, 0.0, 0.0, 0.0, 100.0, 0.0),
            ),
        )
        var threwEmpty = false
        try {
            TinyDsp.runIqAutoCalibration(empty, valid, valid, valid, cfg)
        } catch (_: IllegalArgumentException) {
            threwEmpty = true
        }
        assertTrue("Expected empty block rejection", threwEmpty)

        var threwSingular = false
        try {
            TinyDsp.runIqAutoCalibration(valid, valid, valid, valid, cfg)
        } catch (_: IllegalStateException) {
            threwSingular = true
        }
        assertTrue("Expected singular identical SOL standards rejection", threwSingular)
    }

    @Test
    fun `calibration cached segment lookup handles unsorted and inverted segment bounds safely`() {
        val segLow = com.minivna.tiny.dsp.S11CalSegment(
            blockId = "low",
            calTempC = 40.0,
            startHz = 30_000_000L,
            stopHz = 1_000_000L, // inverted bounds
            numSamples = 2,
            points = listOf(
                S11ErrorTerms(1_000_000L, Complex.ZERO, Complex.ZERO, Complex(-1.0, 0.0)),
                S11ErrorTerms(30_000_000L, Complex.ZERO, Complex.ZERO, Complex(-1.0, 0.0)),
            ),
        )
        val segHigh = com.minivna.tiny.dsp.S11CalSegment(
            blockId = "high",
            calTempC = 40.0,
            startHz = 30_000_000L,
            stopHz = 100_000_000L,
            numSamples = 2,
            points = listOf(
                S11ErrorTerms(30_000_000L, Complex.ZERO, Complex.ZERO, Complex(-1.0, 0.0)),
                S11ErrorTerms(100_000_000L, Complex.ZERO, Complex.ZERO, Complex(-1.0, 0.0)),
            ),
        )
        val cal = S11Calibration(
            calTempC = 40.0,
            startHz = 1_000_000L,
            stopHz = 100_000_000L,
            numSamples = 4,
            points = emptyList(),
            segments = listOf(segHigh, segLow),
        )
        assertTrue(cal.coversRange(1_000_000L, 100_000_000L))
        val raw = RawScanBlock(
            mode = ScanMode.S11,
            startHz = 5_000_000L,
            stopHz = 60_000_000L,
            numSamples = 2,
            tempC = 40.0,
            samples = listOf(
                RawSample(5_000_000L, 0.0, 0.0, 0.0, 0.0, 0.2, 0.0),
                RawSample(60_000_000L, 0.0, 0.0, 0.0, 0.0, 0.2, 0.0),
            ),
        )
        val sweep = TinyDsp.computeS11Sweep(raw, cal, DspConfig())
        assertTrue(sweep.calibrated)
        assertTrue(sweep.samples.all { it.mag.isFinite() })
    }

    @Test
    fun `transmission line zizl guards extreme attenuation and invalid inputs without NaN`() {
        val extreme = TransmissionLineZizl.deembedImpedanceZizl(
            zMeasured = Complex(50.0, 10.0),
            freqHz = 3_000_000_000.0,
            lenFt = 100_000.0,
            z0Hf = 50.0,
            vfHf = 0.66,
            k0 = 5.0,
            k1 = 5.0,
            k2 = 5.0,
        )
        assertTrue("Expected finite de-embedded Re, got ${extreme.re}", extreme.re.isFinite())
        assertTrue("Expected finite de-embedded Im, got ${extreme.im}", extreme.im.isFinite())

        var threwInvalidZ0 = false
        try {
            TransmissionLineZizl.transformImpedanceZizl(
                zLoad = Complex(50.0, 0.0),
                freqHz = 10_000_000.0,
                lenFt = 10.0,
                z0Hf = 0.0,
                vfHf = 0.66,
                k0 = 0.0,
                k1 = 0.0,
                k2 = 0.0,
            )
        } catch (_: IllegalArgumentException) {
            threwInvalidZ0 = true
        }
        assertTrue("Expected z0Hf <= 0 rejection", threwInvalidZ0)
    }

    @Test
    fun `calibrated S21 filter with deep stopband computes non-zero passband Rs Xs Z and NaN below -120 dB`() {
        val cal = S21Calibration(
            calTempC = 40.0,
            startHz = 1_000_000L,
            stopHz = 40_000_000L,
            numSamples = 2,
            points = listOf(
                S21ErrorTerms(1_000_000L, Complex.ZERO, Complex.ONE),
                S21ErrorTerms(40_000_000L, Complex.ZERO, Complex.ONE),
            ),
        )
        // Sample 0: series 50 ohm resistor -> S21 = 100 / (100 + 50) = 2/3
        // Sample 1: reactive passband point -> S21 = 0.5 - 0.3j
        // Sample 2: deep stopband below 1e-6 -> Z must be NaN (never 0.0)
        val samples = listOf(
            RawSample(1_000_000L, 0.0, 0.0, 0.0, 0.0, 2.0 / 3.0, 0.0),
            RawSample(20_000_000L, 0.0, 0.0, 0.0, 0.0, 0.5, -0.3),
            RawSample(40_000_000L, 0.0, 0.0, 0.0, 0.0, 5e-7, 0.0),
        )
        val block = RawScanBlock(
            mode = ScanMode.S21,
            startHz = 1_000_000L,
            stopHz = 40_000_000L,
            numSamples = samples.size,
            tempC = 40.0,
            samples = samples,
        )
        val cfg = DspConfig(enableTempIqComp = false, peakSuppression = false)
        val sw = TinyDsp.computeS21Sweep(block, cal, cfg)
        assertTrue(sw.calibrated)

        val p0 = sw.samples[0]
        assertEquals(50.0, p0.r, 1e-6)
        assertEquals(0.0, p0.x, 1e-6)
        assertEquals(50.0, p0.zMag, 1e-6)

        val s21Pt1 = Complex(0.5, -0.3)
        val expectedZ1 = Complex(100.0, 0.0) * ((Complex.ONE - s21Pt1) / s21Pt1)
        val p1 = sw.samples[1]
        assertEquals(expectedZ1.re, p1.r, 1e-6)
        assertEquals(expectedZ1.im, p1.x, 1e-6)
        assertEquals(expectedZ1.abs(), p1.zMag, 1e-6)

        val p2 = sw.samples[2]
        assertTrue("Expected NaN Rs below 1e-6, got ${p2.r}", p2.r.isNaN())
        assertTrue("Expected NaN Xs below 1e-6, got ${p2.x}", p2.x.isNaN())
        assertTrue("Expected NaN |Z| below 1e-6, got ${p2.zMag}", p2.zMag.isNaN())
    }

    @Test
    fun `uncalibrated S21 emits NaN impedance and exports blank CSV impedance cells`() {
        val samples = listOf(
            RawSample(10_000_000L, 0.0, 0.0, 0.0, 0.0, 1_500_000.0, -250_000.0),
            RawSample(20_000_000L, 0.0, 0.0, 0.0, 0.0, 800_000.0, 100_000.0),
        )
        val block = RawScanBlock(
            mode = ScanMode.S21,
            startHz = 10_000_000L,
            stopHz = 20_000_000L,
            numSamples = samples.size,
            tempC = 40.0,
            samples = samples,
        )
        val sw = TinyDsp.computeS21Sweep(block, null, DspConfig())
        assertFalse(sw.calibrated)
        assertTrue(sw.samples.all { it.r.isNaN() && it.x.isNaN() && it.zMag.isNaN() })

        val csv = TinyDsp.exportS21Csv(sw)
        assertFalse("CSV must not contain literal NaN", csv.contains("NaN"))
        val rows = csv.lineSequence().toList()
        assertEquals(3, rows.size)
        val cols = rows[1].split(',')
        assertEquals("", cols[3])
        assertEquals("", cols[4])
        assertEquals("", cols[5])
    }

    @Test
    fun `cable analysis rejects phase jitter near zero, avoids upward crossing fallback, and handles short 2_5m Hyperflex 5`() {
        fun makeCoaxSamples(
            lenM: Double,
            vf: Double,
            startHz: Long,
            stopHz: Long,
            n: Int,
            jitterDeg: Double = 0.0,
        ): List<S11Point> {
            val tau = (2.0 * lenM) / (TinyDsp.SPEED_OF_LIGHT_MPS * vf)
            return List(n) { idx ->
                val f = startHz + ((stopHz - startHz) * idx.toDouble() / (n - 1)).toLong()
                val truePhaseDeg = -360.0 * f.toDouble() * tau
                val jitter = if (jitterDeg > 0.0) jitterDeg * sin(idx * 2.3) else 0.0
                val phaseDeg = wrapPhase180(truePhaseDeg + jitter)
                val gamma = Complex.fromPolar(0.92, phaseDeg * PI / 180.0)
                S11Point(
                    frequencyHz = f,
                    rawI = gamma.re,
                    rawQ = gamma.im,
                    rawMag = gamma.abs(),
                    rawPhaseDeg = phaseDeg,
                    gamma = gamma,
                    u = gamma.re,
                    v = gamma.im,
                    magRaw = gamma.abs(),
                    mag = gamma.abs(),
                    returnLossDb = 20.0 * log10(gamma.abs()),
                    phaseDeg = phaseDeg,
                    swr = (1.0 + gamma.abs()) / (1.0 - gamma.abs()),
                    r = 50.0,
                    x = 0.0,
                    zMag = 50.0,
                )
            }
        }

        // 1. 2.5 m Hyperflex 5 (VF=0.87) over 1-120 MHz with +/-2 deg jitter around 0 deg
        val jittered = makeCoaxSamples(2.5, 0.87, 1_000_000L, 120_000_000L, 600, jitterDeg = 2.0)
        val jitterRes = TinyDsp.analyzeCable(jittered, velocityFactor = 0.87)
        assertNotNull(jitterRes)
        assertNotNull("Expected valid length with jitter", jitterRes!!.lengthM)
        assertTrue("Expected ~2.50 m, got ${jitterRes.lengthM}", abs(jitterRes.lengthM!! - 2.5) < 0.08)

        // 2. 2.5 m Hyperflex 5 (VF=0.87) over 1-100 MHz (only 1 downward 0 deg crossing at ~52.16 MHz, 2 wraps)
        val shortSpan = makeCoaxSamples(2.5, 0.87, 1_000_000L, 100_000_000L, 500)
        val shortRes = TinyDsp.analyzeCable(shortSpan, velocityFactor = 0.87)
        assertNotNull(shortRes)
        assertNotNull("Expected valid length via -180/+180 wrap fallback", shortRes!!.lengthM)
        assertTrue("Expected ~2.50 m via wrap fallback, got ${shortRes.lengthM}", abs(shortRes.lengthM!! - 2.5) < 0.08)

        // 3. Upward-only noise jitter across 0 deg must NOT return a bogus cable length
        val upwardJitterOnly = List(100) { idx ->
            val f = 1_000_000L + idx * 1_000_000L
            // Repeatedly step -2 deg -> +2 deg (and drop back cleanly without crossing 0 downwards after arming)
            val phaseDeg = if (idx % 2 == 0) -2.0 else 2.0
            val gamma = Complex.fromPolar(0.9, phaseDeg * PI / 180.0)
            S11Point(
                frequencyHz = f,
                rawI = gamma.re,
                rawQ = gamma.im,
                rawMag = gamma.abs(),
                rawPhaseDeg = phaseDeg,
                gamma = gamma,
                u = gamma.re,
                v = gamma.im,
                magRaw = gamma.abs(),
                mag = gamma.abs(),
                returnLossDb = -0.9,
                phaseDeg = phaseDeg,
                swr = 19.0,
                r = 50.0,
                x = 0.0,
                zMag = 50.0,
            )
        }
        val upwardRes = TinyDsp.analyzeCable(upwardJitterOnly, velocityFactor = 0.66)
        assertNotNull(upwardRes)
        assertEquals(null, upwardRes!!.lengthM)
    }

    @Test
    fun `RLC analysis classifies capacitor with low SRF correctly and solves ESL-compensated C`() {
        fun makeZSamples(
            startHz: Long,
            stopHz: Long,
            n: Int,
            impedanceAt: (Double) -> Complex,
        ): List<S11Point> {
            val z0 = Complex(50.0, 0.0)
            return List(n) { idx ->
                val f = startHz + ((stopHz - startHz) * idx.toDouble() / (n - 1)).toLong()
                val z = impedanceAt(f.toDouble())
                val g = (z - z0) / (z + z0)
                val mag = g.abs().coerceAtMost(0.9999)
                val phaseDeg = wrapPhase180(g.argDeg())
                S11Point(
                    frequencyHz = f,
                    rawI = g.re,
                    rawQ = g.im,
                    rawMag = mag,
                    rawPhaseDeg = phaseDeg,
                    gamma = g,
                    u = g.re,
                    v = g.im,
                    magRaw = mag,
                    mag = mag,
                    returnLossDb = 20.0 * log10(mag.coerceAtLeast(1e-6)),
                    phaseDeg = phaseDeg,
                    swr = if (mag >= 0.998) 999.9 else (1.0 + mag) / (1.0 - mag),
                    r = z.re.coerceAtLeast(0.0),
                    x = z.im,
                    zMag = hypot(z.re.coerceAtLeast(0.0), z.im),
                )
            }
        }

        // 1. 3.3 nF capacitor with 15 nH ESL (SRF ~22.63 MHz) swept 1-150 MHz
        val cap3n3 = makeZSamples(1_000_000L, 150_000_000L, 500) { f ->
            val w = 2.0 * PI * f
            Complex(1.0, w * 15e-9 - 1.0 / (w * 3.3e-9))
        }
        val res3n3 = TinyDsp.analyzeComponentAndResonance(cap3n3)!!
        assertEquals("Capacitor", res3n3.componentType)
        assertTrue(
            "Expected C within 5% of 3.3 nF, got ${res3n3.primaryValue.value}",
            abs(res3n3.primaryValue.value - 3.3e-9) / 3.3e-9 < 0.05,
        )
        assertNotNull(res3n3.srfHz)
        val expectedCapSrf = 1.0 / (2.0 * PI * kotlin.math.sqrt(15e-9 * 3.3e-9))
        assertTrue("Expected SRF near $expectedCapSrf, got ${res3n3.srfHz}", abs(res3n3.srfHz!! - expectedCapSrf) / expectedCapSrf < 0.02)
        assertNotNull(res3n3.parasiticEslH)
        assertTrue(
            "Expected ESL within 10% of 15 nH, got ${res3n3.parasiticEslH}",
            abs(res3n3.parasiticEslH!! - 15e-9) / 15e-9 < 0.10,
        )

        // 2. 22 pF capacitor (ESR = 0.5 ohm) swept 1-150 MHz
        val cap22p = makeZSamples(1_000_000L, 150_000_000L, 400) { f ->
            val w = 2.0 * PI * f
            Complex(0.5, -1.0 / (w * 22e-12))
        }
        val res22p = TinyDsp.analyzeComponentAndResonance(cap22p)!!
        assertEquals("Capacitor", res22p.componentType)
        assertTrue(
            "Expected C within 3% of 22 pF, got ${res22p.primaryValue.value}",
            abs(res22p.primaryValue.value - 22e-12) / 22e-12 < 0.03,
        )

        // 3. 100 nH inductor with 10 pF parallel Cp (SRF ~159.15 MHz) swept 1-200 MHz
        val ind100n = makeZSamples(1_000_000L, 200_000_000L, 500) { f ->
            val w = 2.0 * PI * f
            val zl = Complex(1.5, w * 100e-9)
            val zc = Complex(0.0, -1.0 / (w * 10e-12))
            (zl * zc) / (zl + zc)
        }
        val res100n = TinyDsp.analyzeComponentAndResonance(ind100n)!!
        assertEquals("Inductor", res100n.componentType)
        assertTrue(
            "Expected L within 5% of 100 nH, got ${res100n.primaryValue.value}",
            abs(res100n.primaryValue.value - 100e-9) / 100e-9 < 0.05,
        )
        assertNotNull(res100n.parasiticCpF)
        assertTrue(
            "Expected Cp within 10% of 10 pF, got ${res100n.parasiticCpF}",
            abs(res100n.parasiticCpF!! - 10e-12) / 10e-12 < 0.10,
        )

        // 4. Lossless analyzeRlcAtPoint returns finite Xp
        val losslessPt = cap22p[50].copy(r = 0.0, x = -50.0, zMag = 50.0)
        val rlcPt = TinyDsp.analyzeRlcAtPoint(losslessPt)
        assertEquals(-50.0, rlcPt.xp!!, 1e-9)
    }
}
