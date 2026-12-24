package com.minivna.tiny

import com.minivna.tiny.dsp.CalScopeMode
import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.dsp.DspConfig
import com.minivna.tiny.dsp.FilterMode
import com.minivna.tiny.protocol.RawSample
import com.minivna.tiny.protocol.RawScanBlock
import com.minivna.tiny.protocol.ScanMode
import com.minivna.tiny.storage.CalibrationProfile
import com.minivna.tiny.storage.CalibrationStorage
import com.minivna.tiny.storage.RawCalSet
import com.minivna.tiny.storage.S11BlockRawCal
import com.minivna.tiny.storage.S21BlockRawCal
import com.minivna.tiny.ui.charts.AxisRange
import com.minivna.tiny.ui.charts.AxisSeriesInput
import com.minivna.tiny.ui.charts.AxisSide
import com.minivna.tiny.ui.charts.ChartMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CalibrationStorageAndChartMathTest {

    @Test
    fun `calibration storage serializes and reloads v2 block and custom raw standards and DSP config from file`() {
        val sampleOpen = RawScanBlock(
            mode = ScanMode.S11,
            startHz = 1_000_000L,
            stopHz = 30_000_000L,
            numSamples = 2,
            overscans = 2,
            tempC = 41.2,
            supplyV = 4.98,
            samples = listOf(
                RawSample(1_000_000L, 100.0, 20.0, 50.0, 10.0, 40.0, 20.0),
                RawSample(30_000_000L, 90.0, 30.0, 45.0, 15.0, 30.0, 15.0),
            ),
            source = "usb",
        )
        val s21Loop = sampleOpen.copy(mode = ScanMode.S21, startHz = 100_000_000L, stopHz = 300_000_000L)
        val customLoad = sampleOpen.copy(stopHz = 50_000_000L)
        val profile = CalibrationProfile(
            dspConfig = DspConfig(
                enableTempIqComp = true,
                gainCorrection = 1.04,
                phaseCorrectionDeg = -2.4,
                filterMode = FilterMode.FIR_LP_100_1K_45,
                z0 = Complex(50.0, 0.0),
            ),
            rawCal = RawCalSet(
                s11Mode = CalScopeMode.BLOCKS,
                s21Mode = CalScopeMode.CUSTOM,
                s11Blocks = mapOf("hf" to S11BlockRawCal(open = sampleOpen)),
                s21Blocks = mapOf("vhf" to S21BlockRawCal(loop = s21Loop)),
                s11Custom = S11BlockRawCal(load = customLoad),
            ),
            genPresetsMhz = listOf(7.05, 145.5),
        )

        val dir = Files.createTempDirectory("minivna_cal_test").toFile()
        try {
            val file = File(dir, "cal_v2.json")
            CalibrationStorage.saveToFile(file, profile)
            val loaded = CalibrationStorage.loadFromFile(file)

            assertEquals(true, loaded.dspConfig.enableTempIqComp)
            assertEquals(1.04, loaded.dspConfig.gainCorrection, 1e-9)
            assertEquals(-2.4, loaded.dspConfig.phaseCorrectionDeg, 1e-9)
            assertEquals(FilterMode.FIR_LP_100_1K_45, loaded.dspConfig.filterMode)
            assertEquals(listOf(7.05, 145.5), loaded.genPresetsMhz)
            assertEquals(CalScopeMode.BLOCKS, loaded.rawCal.s11Mode)
            assertEquals(CalScopeMode.CUSTOM, loaded.rawCal.s21Mode)
            val hfBlock = loaded.rawCal.s11Blocks["hf"]
            assertNotNull(hfBlock?.open)
            assertNull(hfBlock?.short)
            assertEquals("usb", hfBlock!!.open!!.source)
            assertEquals(4.98, hfBlock.open!!.supplyV!!, 1e-6)
            assertEquals(30_000_000L, hfBlock.open!!.stopHz)
            assertNotNull(loaded.rawCal.s21Blocks["vhf"]?.loop)
            assertEquals(50_000_000L, loaded.rawCal.s11Custom.load!!.stopHz)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `legacy v1 calibration JSON without schemaVersion 2 is rejected`() {
        val legacyJson = """
            {
              "dspConfig": {
                "enableTempIqComp": false,
                "filterMode": "ma4"
              },
              "rawCal": {
                "open": null,
                "short": null,
                "load": null,
                "topen": null,
                "loop": null
              }
            }
        """.trimIndent()
        var threw = false
        try {
            CalibrationStorage.deserializeCalibrationJson(legacyJson)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Expected schemaVersion != 2 to throw IllegalArgumentException", threw)

        val dir = Files.createTempDirectory("minivna_cal_legacy_test").toFile()
        try {
            val file = File(dir, "legacy.json")
            file.writeText(legacyJson, Charsets.UTF_8)
            val loaded = CalibrationStorage.loadFromFile(file)
            assertTrue(!loaded.rawCal.hasAny())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `chart math computes softMax SWR range, niceStep, and dynamic tick precision`() {
        assertEquals(2.0, ChartMath.niceStep(10.0, 5), 1e-9)
        assertEquals("1.234", ChartMath.formatAxisTick(1.2344, 0.15))
        assertEquals("1.25", ChartMath.formatAxisTick(1.25, 2.0))
        assertEquals("12", ChartMath.formatAxisTick(12.0, 20.0))
        assertEquals("0", ChartMath.formatAxisTick(-0.0001, 1.0))

        // Dip + high spike: p10 < softMax (20), so max is capped at 20 (+22% auto top headroom)
        val swrValues = List(20) { i -> if (i < 15) 1.5 + i * 0.2 else 999.9 }
        val range = ChartMath.computeAxisRange(
            listOf(AxisSeriesInput(AxisSide.RIGHT, swrValues, fixedMin = 1.0, softMax = 20.0)),
            AxisSide.RIGHT,
        )!!
        assertEquals(1.0, range.min, 1e-9)
        assertEquals(20.0 + 19.0 * ChartMath.AUTO_TOP_PAD_FRACTION, range.max, 1e-9)
        assertTrue("Expected softMax range near 24.18, got ${range.max}", range.max < 25.0)

        // Fixed max adds zero top headroom
        val fixedRange = ChartMath.computeAxisRange(
            listOf(AxisSeriesInput(AxisSide.LEFT, listOf(-20.0, -2.0), fixedMin = -30.0, fixedMax = 0.0)),
            AxisSide.LEFT,
        )!!
        assertEquals(-30.0, fixedRange.min, 1e-9)
        assertEquals(0.0, fixedRange.max, 1e-9)
    }

    @Test
    fun `chart math includeZero keeps y=0 inside axis range and computes normalized zero fraction`() {
        val posRange = ChartMath.computeAxisRange(
            listOf(AxisSeriesInput(AxisSide.RIGHT, listOf(20.0, 100.0), includeZero = true)),
            AxisSide.RIGHT,
        )!!
        assertTrue("Expected min < 0.0 for all-positive includeZero, got ${posRange.min}", posRange.min < 0.0)
        assertTrue("Expected max > 100.0, got ${posRange.max}", posRange.max > 100.0)
        val posFrac = ChartMath.normalizedZeroFraction(posRange)!!
        assertTrue("Expected 0 fraction strictly in (0, 1), got $posFrac", posFrac > 0.0 && posFrac < 1.0)

        val negRange = ChartMath.computeAxisRange(
            listOf(AxisSeriesInput(AxisSide.RIGHT, listOf(-100.0, -20.0), includeZero = true)),
            AxisSide.RIGHT,
        )!!
        assertTrue("Expected min < -100.0, got ${negRange.min}", negRange.min < -100.0)
        assertTrue("Expected max > 0.0 for all-negative includeZero, got ${negRange.max}", negRange.max > 0.0)
        val negFrac = ChartMath.normalizedZeroFraction(negRange)!!
        assertTrue("Expected 0 fraction strictly in (0, 1), got $negFrac", negFrac > 0.0 && negFrac < 1.0)

        // Asymmetric 8% bottom / 22% top marker headroom on [-50, 150] (span = 200) gives [-66, 194] -> 66 / 260
        val crossRange = ChartMath.computeAxisRange(
            listOf(AxisSeriesInput(AxisSide.RIGHT, listOf(-50.0, 150.0), includeZero = true)),
            AxisSide.RIGHT,
        )!!
        assertEquals(-66.0, crossRange.min, 1e-9)
        assertEquals(194.0, crossRange.max, 1e-9)
        val crossFrac = ChartMath.normalizedZeroFraction(crossRange)!!
        assertEquals(66.0 / 260.0, crossFrac, 1e-6)

        assertNull(ChartMath.normalizedZeroFraction(AxisRange(10.0, 50.0)))
        assertNull(ChartMath.normalizedZeroFraction(AxisRange(-50.0, -10.0)))
        assertNull(ChartMath.normalizedZeroFraction(AxisRange(0.0, 50.0)))
        assertNull(ChartMath.normalizedZeroFraction(AxisRange(-50.0, 0.0)))
    }

    @Test
    fun `calibration storage hardens JSON against unknown blocks descending freqs and oversized arrays`() {
        val descendingJson = """
            {
              "schemaVersion": 2,
              "calType": "S11",
              "dspConfig": {
                "gainCorrection": 999.0,
                "freqCorrection": 2.0,
                "filterMode": "none"
              },
              "rawCal": {
                "s11Mode": "blocks",
                "s21Mode": "blocks",
                "s11Blocks": {
                  "unknown_evil_key": {
                    "open": {
                      "mode": "S11",
                      "startHz": 1000000,
                      "stopHz": 2000000,
                      "numSamples": 1,
                      "tempC": 40.0,
                      "samples": [
                        { "frequencyHz": 1000000, "p1": 0, "p2": 0, "p3": 0, "p4": 0, "i": 1, "q": 0 }
                      ]
                    }
                  },
                  "hf": {
                    "open": {
                      "mode": "S11",
                      "startHz": 30000000,
                      "stopHz": 1000000,
                      "numSamples": 2,
                      "tempC": 40.0,
                      "samples": [
                        { "frequencyHz": 30000000, "p1": 0, "p2": 0, "p3": 0, "p4": 0, "i": 2, "q": 0 },
                        { "frequencyHz": 1000000, "p1": 0, "p2": 0, "p3": 0, "p4": 0, "i": 1, "q": 0 }
                      ]
                    }
                  }
                }
              },
              "genPresetsMhz": [14.15, 9999.0, -5.0]
            }
        """.trimIndent()
        val loaded = CalibrationStorage.deserializeCalibrationJson(descendingJson)
        assertNull(loaded.rawCal.s11Blocks["unknown_evil_key"])
        val hfOpen = loaded.rawCal.s11Blocks["hf"]?.open
        assertNotNull(hfOpen)
        assertEquals(1_000_000L, hfOpen!!.startHz)
        assertEquals(30_000_000L, hfOpen.stopHz)
        assertEquals(1_000_000L, hfOpen.samples.first().frequencyHz)
        assertEquals(30_000_000L, hfOpen.samples.last().frequencyHz)
        assertTrue("gainCorrection must be clamped or defaulted", loaded.dspConfig.gainCorrection in 0.1..10.0)
        assertTrue("freqCorrection must be clamped or defaulted", loaded.dspConfig.freqCorrection in 0.98..1.02)
        assertEquals(listOf(14.15), loaded.genPresetsMhz)

        val tooManySamples = StringBuilder()
        tooManySamples.append("""{"schemaVersion":2,"rawCal":{"s11Custom":{"open":{"mode":"S11","startHz":1000000,"stopHz":2000000,"numSamples":25001,"tempC":40.0,"samples":[""")
        for (i in 0..25_000) {
            if (i > 0) tooManySamples.append(',')
            tooManySamples.append("""{"freqHz":${1_000_000L + i},"i":1,"q":0}""")
        }
        tooManySamples.append("]}}}}")
        var threwCap = false
        try {
            CalibrationStorage.deserializeCalibrationJson(tooManySamples.toString())
        } catch (_: IllegalArgumentException) {
            threwCap = true
        }
        assertTrue("Expected sample cap rejection > 25000", threwCap)
    }

    @Test
    fun `streaming calibration writer round-trips identically to serializeCalibrationJson`() {
        val sampleOpen = RawScanBlock(
            mode = ScanMode.S11,
            startHz = 1_000_000L,
            stopHz = 30_000_000L,
            numSamples = 2,
            overscans = 2,
            tempC = 41.2,
            supplyV = 4.98,
            samples = listOf(
                RawSample(1_000_000L, 100.0, 20.0, 50.0, 10.0, 40.0, 20.0),
                RawSample(30_000_000L, 90.0, 30.0, 45.0, 15.0, 30.0, 15.0),
            ),
            source = "usb",
        )
        val profile = CalibrationProfile(rawCal = RawCalSet(s11Blocks = mapOf("hf" to S11BlockRawCal(open = sampleOpen))))
        val sw = java.io.StringWriter()
        CalibrationStorage.writeCalibrationJson(sw, profile)
        assertEquals(CalibrationStorage.serializeCalibrationJson(profile), sw.toString())
    }

    @Test
    fun `chart math softAbsMax clamps stopband impedance poles and formats k and M ticks`() {
        assertEquals("10k", ChartMath.formatAxisTick(10_000.0, 20_000.0))
        assertEquals("-25k", ChartMath.formatAxisTick(-25_000.0, 50_000.0))
        assertEquals("2.5M", ChartMath.formatAxisTick(2_500_000.0, 5_000_000.0))
        assertEquals("9500", ChartMath.formatAxisTick(9_500.0, 10_000.0))

        // 1. Filter passband 10..200 ohm with stopband spikes -10M..+50M ohm
        val filterVals = List(18) { i -> 10.0 + i * 10.0 } + listOf(-10_000_000.0, 50_000_000.0)
        val clampedRange = ChartMath.computeAxisRange(
            listOf(AxisSeriesInput(AxisSide.RIGHT, filterVals, softAbsMax = 2000.0, includeZero = true)),
            AxisSide.RIGHT,
        )!!
        assertEquals(-2000.0 - 4000.0 * ChartMath.AUTO_BOTTOM_PAD_FRACTION, clampedRange.min, 1e-6)
        assertEquals(2000.0 + 4000.0 * ChartMath.AUTO_TOP_PAD_FRACTION, clampedRange.max, 1e-6)

        // 2. Normal 10..150 ohm sweep is completely unaffected by softAbsMax = 2000
        val normalRange = ChartMath.computeAxisRange(
            listOf(AxisSeriesInput(AxisSide.RIGHT, listOf(10.0, 80.0, 150.0), softAbsMax = 2000.0)),
            AxisSide.RIGHT,
        )!!
        assertEquals(10.0 - 140.0 * ChartMath.AUTO_BOTTOM_PAD_FRACTION, normalRange.min, 1e-6)
        assertEquals(150.0 + 140.0 * ChartMath.AUTO_TOP_PAD_FRACTION, normalRange.max, 1e-6)

        // 3. All-high-impedance 10k ohm trace with a single 50M ohm spike stays around 10k-12k ohm
        val highZVals = List(19) { 10_000.0 } + listOf(50_000_000.0)
        val highZRange = ChartMath.computeAxisRange(
            listOf(AxisSeriesInput(AxisSide.RIGHT, highZVals, softAbsMax = 2000.0)),
            AxisSide.RIGHT,
        )!!
        assertTrue("Expected high-Z cap above 10k, got ${highZRange.max}", highZRange.max > 10_000.0)
        assertTrue("Expected single 50M spike to be capped below 20k, got ${highZRange.max}", highZRange.max < 20_000.0)
    }
}
