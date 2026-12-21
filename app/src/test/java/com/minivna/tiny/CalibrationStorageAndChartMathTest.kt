package com.minivna.tiny

import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.dsp.DspConfig
import com.minivna.tiny.dsp.FilterMode
import com.minivna.tiny.protocol.RawSample
import com.minivna.tiny.protocol.RawScanBlock
import com.minivna.tiny.protocol.ScanMode
import com.minivna.tiny.storage.CalibrationProfile
import com.minivna.tiny.storage.CalibrationStorage
import com.minivna.tiny.storage.RawCalSet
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
    fun `calibration storage serializes and reloads raw standards and DSP config from file`() {
        val sampleOpen = RawScanBlock(
            mode = ScanMode.S11,
            startHz = 1_000_000L,
            stopHz = 500_000_000L,
            numSamples = 2,
            overscans = 2,
            tempC = 41.2,
            supplyV = 4.98,
            samples = listOf(
                RawSample(1_000_000L, 100.0, 20.0, 50.0, 10.0, 40.0, 20.0),
                RawSample(500_000_000L, 90.0, 30.0, 45.0, 15.0, 30.0, 15.0),
            ),
            source = "usb",
        )
        val profile = CalibrationProfile(
            dspConfig = DspConfig(
                enableTempIqComp = true,
                gainCorrection = 1.04,
                phaseCorrectionDeg = -2.4,
                filterMode = FilterMode.FIR_LP_100_1K_45,
                z0 = Complex(50.0, 0.0),
            ),
            rawCal = RawCalSet(open = sampleOpen),
            genPresetsMhz = listOf(7.05, 145.5),
        )

        val dir = Files.createTempDirectory("minivna_cal_test").toFile()
        try {
            val file = File(dir, "cal.json")
            CalibrationStorage.saveToFile(file, profile)
            val loaded = CalibrationStorage.loadFromFile(file)

            assertEquals(true, loaded.dspConfig.enableTempIqComp)
            assertEquals(1.04, loaded.dspConfig.gainCorrection, 1e-9)
            assertEquals(-2.4, loaded.dspConfig.phaseCorrectionDeg, 1e-9)
            assertEquals(FilterMode.FIR_LP_100_1K_45, loaded.dspConfig.filterMode)
            assertEquals(listOf(7.05, 145.5), loaded.genPresetsMhz)
            assertNotNull(loaded.rawCal.open)
            assertNull(loaded.rawCal.short)
            val openBlock = loaded.rawCal.open!!
            assertEquals("usb", openBlock.source)
            assertEquals(4.98, openBlock.supplyV!!, 1e-6)
            assertEquals(500_000_000L, openBlock.stopHz)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `legacy calibration JSON without genPresetsMhz imports cleanly with defaults`() {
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
        val parsed = CalibrationStorage.deserializeCalibrationJson(legacyJson)
        assertEquals(false, parsed.dspConfig.enableTempIqComp)
        assertEquals(FilterMode.MA4, parsed.dspConfig.filterMode)
        assertTrue(parsed.genPresetsMhz.isNotEmpty())
    }

    @Test
    fun `chart math computes softMax SWR range, niceStep, and dynamic tick precision`() {
        assertEquals(2.0, ChartMath.niceStep(10.0, 5), 1e-9)
        assertEquals("1.234", ChartMath.formatAxisTick(1.2344, 0.15))
        assertEquals("1.25", ChartMath.formatAxisTick(1.25, 2.0))
        assertEquals("12", ChartMath.formatAxisTick(12.0, 20.0))
        assertEquals("0", ChartMath.formatAxisTick(-0.0001, 1.0))

        // Dip + high spike: p10 < softMax (20), so max is capped at 20 (+8% pad)
        val swrValues = List(20) { i -> if (i < 15) 1.5 + i * 0.2 else 999.9 }
        val range = ChartMath.computeAxisRange(
            listOf(AxisSeriesInput(AxisSide.RIGHT, swrValues, fixedMin = 1.0, softMax = 20.0)),
            AxisSide.RIGHT,
        )!!
        assertEquals(1.0, range.min, 1e-9)
        assertTrue("Expected softMax range near 21.52, got ${range.max}", range.max < 25.0)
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

        // Symmetric 8% padding on [-50, 150] (pad = 16) gives [-66, 166] -> 66 / 232
        val crossRange = ChartMath.computeAxisRange(
            listOf(AxisSeriesInput(AxisSide.RIGHT, listOf(-50.0, 150.0), includeZero = true)),
            AxisSide.RIGHT,
        )!!
        val crossFrac = ChartMath.normalizedZeroFraction(crossRange)!!
        assertEquals(66.0 / 232.0, crossFrac, 1e-6)

        assertNull(ChartMath.normalizedZeroFraction(AxisRange(10.0, 50.0)))
        assertNull(ChartMath.normalizedZeroFraction(AxisRange(-50.0, -10.0)))
        assertNull(ChartMath.normalizedZeroFraction(AxisRange(0.0, 50.0)))
        assertNull(ChartMath.normalizedZeroFraction(AxisRange(-50.0, 0.0)))
    }
}
