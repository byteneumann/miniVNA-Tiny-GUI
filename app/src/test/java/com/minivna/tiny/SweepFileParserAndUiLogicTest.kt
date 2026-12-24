package com.minivna.tiny

import com.minivna.tiny.dsp.CalScopeMode
import com.minivna.tiny.dsp.CalibrationBlocks
import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.dsp.ComponentResonanceAnalysis
import com.minivna.tiny.dsp.PrimaryComponentValue
import com.minivna.tiny.dsp.S11Point
import com.minivna.tiny.dsp.S11SweepResult
import com.minivna.tiny.dsp.S21Point
import com.minivna.tiny.dsp.S21SweepResult
import com.minivna.tiny.dsp.TinyDsp
import com.minivna.tiny.dsp.TransmissionLineZizl
import com.minivna.tiny.dsp.XCrossing
import com.minivna.tiny.protocol.RawSample
import com.minivna.tiny.protocol.RawScanBlock
import com.minivna.tiny.protocol.ScanMode
import com.minivna.tiny.storage.AppPreferences
import com.minivna.tiny.storage.CalibrationProfile
import com.minivna.tiny.storage.CalibrationStorage
import com.minivna.tiny.storage.DEFAULT_GEN_PRESETS
import com.minivna.tiny.storage.DEFAULT_HAM_BAND_PRESETS
import com.minivna.tiny.storage.ImportedSweep
import com.minivna.tiny.storage.RawCalSet
import com.minivna.tiny.storage.S11BlockRawCal
import com.minivna.tiny.storage.S21BlockRawCal
import com.minivna.tiny.storage.StorageMediaType
import com.minivna.tiny.storage.StorageSettings
import com.minivna.tiny.storage.SweepFileParser
import com.minivna.tiny.storage.findHamBandPreset
import com.minivna.tiny.storage.isDefaultGenPreset
import com.minivna.tiny.storage.mergeWithDefaultGenPresets
import com.minivna.tiny.format.RfFormatters
import com.minivna.tiny.ui.charts.AxisSide
import com.minivna.tiny.ui.charts.BadgeRect
import com.minivna.tiny.ui.charts.ChartMath
import com.minivna.tiny.ui.charts.HorizontalPillInput
import com.minivna.tiny.ui.components.SelectAllFieldState
import com.minivna.tiny.ui.components.onSelectAllFocusChanged
import com.minivna.tiny.ui.components.onSelectAllValueChange
import com.minivna.tiny.ui.components.syncExternalText
import com.minivna.tiny.ui.screens.GEN_MINUS_STEPS
import com.minivna.tiny.ui.screens.GEN_NUDGE_ROWS
import com.minivna.tiny.ui.screens.GEN_PLUS_STEPS
import com.minivna.tiny.ui.screens.assignS11Axes
import com.minivna.tiny.ui.screens.assignS21Axes
import com.minivna.tiny.ui.screens.buildAntennaChartData
import com.minivna.tiny.ui.screens.buildRlcResonanceAnnotations
import com.minivna.tiny.ui.screens.buildS11ChartData
import com.minivna.tiny.ui.screens.computeZizlApplyState
import com.minivna.tiny.ui.screens.findMatchingCoaxVfPreset
import com.minivna.tiny.ui.screens.formatS11SelectedSegments
import com.minivna.tiny.ui.screens.formatS11SelectedValues
import com.minivna.tiny.ui.screens.s11TraceColor
import com.minivna.tiny.ui.theme.DarkVnaPalette
import com.minivna.tiny.ui.theme.LightVnaPalette
import com.minivna.tiny.viewmodel.AmateurBands
import com.minivna.tiny.viewmodel.DbScaleMode
import com.minivna.tiny.viewmodel.ImpedanceScaleMode
import com.minivna.tiny.viewmodel.LandscapeSide
import com.minivna.tiny.viewmodel.MultiBandEntryResult
import com.minivna.tiny.viewmodel.MultiBandStatus
import com.minivna.tiny.viewmodel.OrientationRestoreTracker
import com.minivna.tiny.viewmodel.RlcDisplayMode
import com.minivna.tiny.viewmodel.S11TraceKey
import com.minivna.tiny.viewmodel.S21TraceKey
import com.minivna.tiny.viewmodel.SwrScaleMode
import com.minivna.tiny.viewmodel.TempSample
import com.minivna.tiny.viewmodel.ThermalStability
import com.minivna.tiny.viewmodel.ThermalState
import com.minivna.tiny.viewmodel.ThermalStatus
import com.minivna.tiny.viewmodel.VnaTab
import com.minivna.tiny.viewmodel.VnaUiState
import com.minivna.tiny.viewmodel.applyMinSwrTracking
import com.minivna.tiny.viewmodel.findMinSwrIndex
import com.minivna.tiny.viewmodel.formatMultiBandHeadline
import com.minivna.tiny.viewmodel.formatMultiBandSubline
import com.minivna.tiny.viewmodel.formatSwrCompact
import com.minivna.tiny.viewmodel.launchExclusiveJob
import com.minivna.tiny.viewmodel.moveMarkerIfAllowed
import com.minivna.tiny.viewmodel.toggleMinSwrMarkerId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log10

class SweepFileParserAndUiLogicTest {

    @Test
    fun `chart math drag threshold and speed-reduced stepping behave cleanly`() {
        assertFalse(ChartMath.hasExceededDragThreshold(0f, 10f))
        assertFalse(ChartMath.hasExceededDragThreshold(-9.9f, 10f))
        assertTrue(ChartMath.hasExceededDragThreshold(10f, 10f))
        assertTrue(ChartMath.hasExceededDragThreshold(-12f, 10f))

        // Speed reduction 0.35x moves 100px finger drag by 35px
        val stepped = ChartMath.stepReducedDragX(
            currentX = 200f,
            fingerDeltaX = 100f,
            minX = 40f,
            maxX = 500f,
        )
        assertEquals(235f, stepped, 1e-4f)

        // Clamped at edges and immediately responsive when reversing direction
        val clampedRight = ChartMath.stepReducedDragX(
            currentX = 490f,
            fingerDeltaX = 100f,
            minX = 40f,
            maxX = 500f,
        )
        assertEquals(500f, clampedRight, 1e-4f)

        val reversed = ChartMath.stepReducedDragX(
            currentX = clampedRight,
            fingerDeltaX = -20f,
            minX = 40f,
            maxX = 500f,
        )
        assertEquals(493f, reversed, 1e-4f)
    }

    @Test
    fun `compact frequency formatter uses three decimals and SWR formatter uses one decimal`() {
        assertEquals("—", RfFormatters.formatFreqCompact(null as Long?))
        assertEquals("500Hz", RfFormatters.formatFreqCompact(500L))
        assertEquals("50.500k", RfFormatters.formatFreqCompact(50_500L))
        assertEquals("14.175M", RfFormatters.formatFreqCompact(14_175_000L))
        assertEquals("2.450G", RfFormatters.formatFreqCompact(2_450_000_000L))
        assertEquals("50.500 kHz", RfFormatters.formatFreq(50_500L))
        assertEquals("14.175 MHz", RfFormatters.formatFreq(14_175_000L))
        assertEquals("2.450 GHz", RfFormatters.formatFreq(2_450_000_000L))
        assertEquals("1.0", RfFormatters.formatSwr(1.0))
        assertEquals("1.6", RfFormatters.formatSwr(1.576))
        assertEquals("12.3", RfFormatters.formatSwr(12.34))
    }

    @Test
    fun `s11 marker formatting separates labels from values with half-spaces`() {
        val pt = makeS11Point(14_150_000L, 0.20, -0.10)
        val formatted = formatS11SelectedValues(
            pt = pt,
            activeTraces = setOf(
                S11TraceKey.SWR,
                S11TraceKey.RETURN_LOSS,
                S11TraceKey.R,
                S11TraceKey.X,
                S11TraceKey.Z_MAG,
                S11TraceKey.RAW_MAG,
            ),
        )
        val hs = RfFormatters.HALF_SPACE
        assertTrue(formatted.contains("SWR${hs}1.6"))
        assertTrue(formatted.contains("RL${hs}"))
        assertTrue(formatted.contains("R${hs}"))
        assertTrue(formatted.contains("X${hs}"))
        assertTrue(formatted.contains("|Z|${hs}"))
        assertTrue(formatted.contains("Raw${hs}"))
        // Distinct properties are separated by regular ASCII spaces
        assertTrue(formatted.contains("dB R${hs}"))
        assertFalse(formatted.contains("SWR "))
        assertFalse(formatted.contains("RL "))
    }

    @Test
    fun `enum name codec round-trips non-empty and empty sets`() {
        val original = listOf("RETURN_LOSS", "SWR", "R")
        val encoded = AppPreferences.encodeEnumNames(original)
        assertEquals(setOf("RETURN_LOSS", "SWR", "R"), AppPreferences.decodeEnumNames(encoded))

        val emptyEncoded = AppPreferences.encodeEnumNames(emptyList())
        assertTrue(AppPreferences.decodeEnumNames(emptyEncoded).isEmpty())
    }

    @Test
    fun `coax preset lookup matches numeric VF and returns null for custom VF`() {
        val rg58 = findMatchingCoaxVfPreset("0.66")
        assertNotNull(rg58)
        assertEquals("0.66", rg58!!.vf)

        val rg58ZeroPad = findMatchingCoaxVfPreset(" 0.660 ")
        assertNotNull(rg58ZeroPad)
        assertEquals("0.66", rg58ZeroPad!!.vf)

        val lmr400 = findMatchingCoaxVfPreset("0.85")
        assertNotNull(lmr400)
        assertEquals("0.85", lmr400!!.vf)

        assertNull(findMatchingCoaxVfPreset("0.79"))
        assertNull(findMatchingCoaxVfPreset(""))
    }

    @Test
    fun `touchstone s1p round-trips RI export and parses MA and DB formats`() {
        val s11Sweep = S11SweepResult(
            calibrated = true,
            tempC = 38.5,
            supplyV = 5.0,
            startHz = 7_000_000L,
            stopHz = 7_200_000L,
            samples = listOf(
                makeS11Point(7_000_000L, 0.2, -0.1),
                makeS11Point(7_100_000L, 0.05, 0.02),
                makeS11Point(7_200_000L, -0.3, 0.15),
            ),
        )
        val exportedS1p = TinyDsp.exportTouchstoneS1p(s11Sweep)
        val imported = SweepFileParser.parse(exportedS1p, "antenna_40m.s1p")
        assertTrue(imported is ImportedSweep.S11)
        val loaded = (imported as ImportedSweep.S11).sweep
        assertEquals(3, loaded.samples.size)
        assertEquals(7_000_000L, loaded.startHz)
        assertEquals(7_200_000L, loaded.stopHz)
        assertEquals(38.5, loaded.tempC, 0.05)
        assertEquals(0.05, loaded.samples[1].u, 1e-4)
        assertEquals(0.02, loaded.samples[1].v, 1e-4)

        val maS1p = """
            ! MA format test
            # MHZ S MA R 50
            14.0  0.50  0.0
            14.2  0.10 -90.0 ! inline comment
        """.trimIndent()
        val parsedMa = SweepFileParser.parse(maS1p, "test.S1P") as ImportedSweep.S11
        assertEquals(14_000_000L, parsedMa.sweep.samples[0].frequencyHz)
        assertEquals(0.50, parsedMa.sweep.samples[0].u, 1e-4)
        assertEquals(0.0, parsedMa.sweep.samples[0].v, 1e-4)
        assertEquals(3.0, parsedMa.sweep.samples[0].swr, 1e-3)
        assertEquals(14_200_000L, parsedMa.sweep.samples[1].frequencyHz)
        assertEquals(0.0, parsedMa.sweep.samples[1].u, 1e-4)
        assertEquals(-0.10, parsedMa.sweep.samples[1].v, 1e-4)

        val dbS1p = """
            # GHZ S DB R 50
            0.145 -20.0 0.0
        """.trimIndent()
        val parsedDb = SweepFileParser.parse(dbS1p) as ImportedSweep.S11
        assertEquals(145_000_000L, parsedDb.sweep.samples[0].frequencyHz)
        assertEquals(-20.0, parsedDb.sweep.samples[0].returnLossDb, 1e-3)
    }

    @Test
    fun `csv parser round-trips S11 and S21 exports and parses semicolon CSV`() {
        val s11Sweep = S11SweepResult(
            calibrated = true,
            tempC = 40.0,
            supplyV = 5.0,
            startHz = 10_000_000L,
            stopHz = 20_000_000L,
            samples = listOf(
                makeS11Point(10_000_000L, 0.12, -0.04),
                makeS11Point(20_000_000L, -0.20, 0.08),
            ),
        )
        val s11Csv = TinyDsp.exportS11Csv(s11Sweep)
        val importedS11 = SweepFileParser.parse(s11Csv, "miniVNA_S11.csv") as ImportedSweep.S11
        assertEquals(2, importedS11.sweep.samples.size)
        assertEquals(10_000_000L, importedS11.sweep.samples[0].frequencyHz)
        assertEquals(0.12, importedS11.sweep.samples[0].u, 1e-4)
        assertEquals(-0.04, importedS11.sweep.samples[0].v, 1e-4)

        val s21Sweep = S21SweepResult(
            calibrated = true,
            tempC = 40.0,
            supplyV = 5.0,
            startHz = 14_000_000L,
            stopHz = 14_350_000L,
            samples = listOf(
                S21Point(14_000_000L, 10.0, 0.0, 10.0, 0.0, 0.5, -6.0206, -15.0, 50.0, 12.0, 51.42),
                S21Point(14_350_000L, 20.0, 0.0, 20.0, 0.0, 0.89125, -1.0, -5.0, 12.0, 4.0, 12.65),
            ),
        )
        val s21Csv = TinyDsp.exportS21Csv(s21Sweep)
        val importedS21 = SweepFileParser.parse(s21Csv, "miniVNA_S21.csv") as ImportedSweep.S21
        assertEquals(2, importedS21.sweep.samples.size)
        assertEquals(14_000_000L, importedS21.sweep.samples[0].frequencyHz)
        assertEquals(-6.0206, importedS21.sweep.samples[0].transmissionLossDb, 1e-3)
        assertEquals(-15.0, importedS21.sweep.samples[0].phaseDeg, 1e-3)

        val semicolonCsv = """
            Freq_MHz;RL_dB;Phase_deg
            7.000;14.0;-25.0
            7.100;-20.0;0.0
        """.trimIndent()
        val parsedSemi = SweepFileParser.parse(semicolonCsv, "external.csv") as ImportedSweep.S11
        assertEquals(7_000_000L, parsedSemi.sweep.samples[0].frequencyHz)
        assertEquals(-14.0, parsedSemi.sweep.samples[0].returnLossDb, 1e-3)
        assertEquals(-25.0, parsedSemi.sweep.samples[0].phaseDeg, 1e-2)
        assertEquals(-20.0, parsedSemi.sweep.samples[1].returnLossDb, 1e-3)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `sweep file parser rejects empty content`() {
        SweepFileParser.parse("   \n  ", "empty.s1p")
    }

    @Test
    fun `default generator ham band presets are protected and merge cleanly`() {
        assertTrue(DEFAULT_HAM_BAND_PRESETS.any { it.bandLabel == "40m" })
        assertTrue(DEFAULT_HAM_BAND_PRESETS.any { it.bandLabel == "2m VHF" })
        assertTrue(DEFAULT_HAM_BAND_PRESETS.any { it.bandLabel == "70cm UHF" })
        assertEquals("20m", findHamBandPreset(14.15)?.bandLabel)
        assertNull(findHamBandPreset(144.3))
        assertTrue(isDefaultGenPreset(7.1))
        assertTrue(isDefaultGenPreset(145.5))
        assertFalse(isDefaultGenPreset(144.3))

        // Custom preset list merges with defaults, deduplicates, filters out-of-range/NaN, and sorts
        val merged = mergeWithDefaultGenPresets(listOf(435.0, 145.5, 14.15, 3.5, 3500.0, Double.NaN))
        DEFAULT_GEN_PRESETS.forEach { def -> assertTrue(merged.contains(def)) }
        assertTrue(merged.contains(3.5))
        assertTrue(merged.contains(435.0))
        assertFalse(merged.contains(3500.0))
        assertEquals(merged.sorted(), merged)
        assertEquals(DEFAULT_GEN_PRESETS.size + 2, merged.size)
    }

    @Test
    fun `generator frequency input formatter keeps 3 decimals on kHz steps and trims sub-kHz zeros`() {
        assertEquals("145.500", RfFormatters.formatGenFreqInput(145_500_000L))
        assertEquals("100.001", RfFormatters.formatGenFreqInput(100_001_000L))
        assertEquals("100.00025", RfFormatters.formatGenFreqInput(100_000_250L))
        assertEquals("1.000", RfFormatters.formatGenFreqInput(500_000L))
        assertEquals("3000.000", RfFormatters.formatGenFreqInput(3_500_000_000L))
    }

    @Test
    fun `generator minus and plus step rows align with exact negated deltas`() {
        assertEquals(5, GEN_MINUS_STEPS.size)
        assertEquals(5, GEN_PLUS_STEPS.size)
        assertEquals(listOf(GEN_PLUS_STEPS, GEN_MINUS_STEPS), GEN_NUDGE_ROWS)
        for (i in GEN_MINUS_STEPS.indices) {
            assertEquals(-GEN_MINUS_STEPS[i].second, GEN_PLUS_STEPS[i].second)
        }
        assertEquals("-10M", GEN_MINUS_STEPS[0].first)
        assertEquals("+10M", GEN_PLUS_STEPS[0].first)
        assertEquals("-1k", GEN_MINUS_STEPS[4].first)
        assertEquals("+1k", GEN_PLUS_STEPS[4].first)
    }

    @Test
    fun `rlc display mode enum includes split plot smith and info`() {
        assertEquals(
            listOf(RlcDisplayMode.SPLIT, RlcDisplayMode.PLOT, RlcDisplayMode.SMITH, RlcDisplayMode.INFO),
            RlcDisplayMode.entries,
        )
        assertEquals(RlcDisplayMode.INFO, VnaUiState().rlcDisplayMode)
    }

    @Test
    fun `vna ui state reports zizl active only when enabled with nonzero metric length`() {
        assertFalse(VnaUiState(zizlEnabled = false, zizlLenM = "3.5").isZizlActive)
        assertFalse(VnaUiState(zizlEnabled = true, zizlLenM = "0.0").isZizlActive)
        assertFalse(VnaUiState(zizlEnabled = true, zizlLenM = "").isZizlActive)
        assertTrue(VnaUiState(zizlEnabled = true, zizlLenM = "3.8").isZizlActive)
    }

    @Test
    fun `computeZizlApplyState tracks unconfigured ready applied and modified states`() {
        val baseOff = VnaUiState(zizlEnabled = false, zizlPresetId = "rg58", zizlLenM = "0.0")
        val unconfigured = computeZizlApplyState(
            state = baseOff,
            draftPresetId = baseOff.zizlPresetId,
            draftLenM = "0.0",
            draftZ0 = baseOff.zizlZ0Hf,
            draftVf = baseOff.zizlVfHf,
            draftK0 = baseOff.zizlK0,
            draftK1 = baseOff.zizlK1,
            draftK2 = baseOff.zizlK2,
        )
        assertFalse(unconfigured.hasValidLen)
        assertFalse(unconfigured.canApply)
        assertFalse(unconfigured.canDisable)
        assertFalse(unconfigured.isDirty)

        val ready = computeZizlApplyState(
            state = baseOff,
            draftPresetId = baseOff.zizlPresetId,
            draftLenM = "3.8",
            draftZ0 = baseOff.zizlZ0Hf,
            draftVf = baseOff.zizlVfHf,
            draftK0 = baseOff.zizlK0,
            draftK1 = baseOff.zizlK1,
            draftK2 = baseOff.zizlK2,
        )
        assertTrue(ready.hasValidLen)
        assertTrue(ready.isDirty)
        assertTrue(ready.canApply)
        assertFalse(ready.canDisable)

        val active = VnaUiState(zizlEnabled = true, zizlPresetId = "rg58", zizlLenM = "3.8")
        val applied = computeZizlApplyState(
            state = active,
            draftPresetId = active.zizlPresetId,
            draftLenM = "3.8",
            draftZ0 = active.zizlZ0Hf,
            draftVf = active.zizlVfHf,
            draftK0 = active.zizlK0,
            draftK1 = active.zizlK1,
            draftK2 = active.zizlK2,
        )
        assertTrue(applied.hasValidLen)
        assertFalse(applied.isDirty)
        assertFalse(applied.canApply)
        assertTrue(applied.canDisable)

        val modified = computeZizlApplyState(
            state = active,
            draftPresetId = active.zizlPresetId,
            draftLenM = "5.0",
            draftZ0 = active.zizlZ0Hf,
            draftVf = active.zizlVfHf,
            draftK0 = active.zizlK0,
            draftK1 = active.zizlK1,
            draftK2 = active.zizlK2,
        )
        assertTrue(modified.hasValidLen)
        assertTrue(modified.isDirty)
        assertTrue(modified.canApply)
        assertTrue(modified.canDisable)
    }

    @Test
    fun `zizl metric k conversion round-trips accurately`() {
        val originalFt = 0.35
        val metric = TransmissionLineZizl.kPer100FtTo100M(originalFt)
        assertEquals(1.1483, metric, 1e-3)
        assertEquals(originalFt, TransmissionLineZizl.kPer100MTo100Ft(metric), 1e-9)
        assertEquals("0.131", TransmissionLineZizl.formatMetricK(0.04))
        assertEquals("1.148", TransmissionLineZizl.formatMetricK(0.35))
        assertEquals("0.0033", TransmissionLineZizl.formatMetricK(0.001))
    }

    @Test
    fun `marker hit radius is large enough for easy touch-down selection`() {
        assertTrue("Expected >= 44dp hit radius, got ${ChartMath.MARKER_HIT_RADIUS_DP}", ChartMath.MARKER_HIT_RADIUS_DP >= 44f)
    }

    @Test
    fun `storage settings manage independent per-media-type folders`() {
        val defaults = StorageSettings()
        assertFalse(defaults.hasAnyCustom())
        assertEquals("Pictures / miniVNA-Tiny (Default)", defaults.pathFor(StorageMediaType.SCREENSHOTS))
        assertEquals("Downloads / miniVNA-Tiny (Default)", defaults.pathFor(StorageMediaType.SWEEP_EXPORTS))
        assertEquals("Downloads / miniVNA-Tiny (Default)", defaults.pathFor(StorageMediaType.CALIBRATION_EXPORTS))

        val withShots = defaults.withFolder(
            StorageMediaType.SCREENSHOTS,
            "content://com.android.externalstorage.documents/tree/primary%3APictures%2FShots",
            "Internal Storage / Pictures / Shots",
        )
        assertTrue(withShots.hasAnyCustom())
        assertTrue(withShots.isCustom(StorageMediaType.SCREENSHOTS))
        assertFalse(withShots.isCustom(StorageMediaType.SWEEP_EXPORTS))
        assertEquals("Internal Storage / Pictures / Shots", withShots.pathFor(StorageMediaType.SCREENSHOTS))
        assertEquals("Downloads / miniVNA-Tiny (Default)", withShots.pathFor(StorageMediaType.SWEEP_EXPORTS))

        val withCal = withShots.withFolder(
            StorageMediaType.CALIBRATION_EXPORTS,
            "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FCal",
            "Internal Storage / Documents / Cal",
        )
        assertEquals("Internal Storage / Documents / Cal", withCal.pathFor(StorageMediaType.CALIBRATION_EXPORTS))
        assertEquals("Downloads / miniVNA-Tiny (Default)", withCal.pathFor(StorageMediaType.SWEEP_EXPORTS))

        val resetShots = withCal.withFolder(StorageMediaType.SCREENSHOTS, null, null)
        assertFalse(resetShots.isCustom(StorageMediaType.SCREENSHOTS))
        assertTrue(resetShots.isCustom(StorageMediaType.CALIBRATION_EXPORTS))
    }

    @Test
    fun `thermal stability evaluates rate-based states and calibration drift warnings`() {
        // Empty history -> UNKNOWN
        assertEquals(ThermalState.UNKNOWN, ThermalStability.evaluate(emptyList()).state)
        assertEquals("—", ThermalStability.formatSummary(ThermalStatus()))

        // Single sample (insufficient rate span) -> UNKNOWN (live temperature still shown)
        val singleSample = ThermalStability.evaluate(listOf(TempSample(0L, 46.5)))
        assertEquals(ThermalState.UNKNOWN, singleSample.state)
        assertNull(singleSample.rateCPerMin)
        assertEquals("46.5 °C · Unknown", ThermalStability.formatSummary(singleSample))

        // |dT/dt| >= 0.5 C/min -> WARMING (including fast rates >= 2.0 C/min)
        val exactWarm2Pos = ThermalStability.evaluate(listOf(TempSample(0L, 25.0), TempSample(60_000L, 27.0)))
        assertEquals(ThermalState.WARMING, exactWarm2Pos.state)
        assertEquals(2.0, exactWarm2Pos.rateCPerMin!!, 1e-6)

        val fastWarmPos = ThermalStability.evaluate(listOf(TempSample(0L, 25.0), TempSample(60_000L, 28.5)))
        assertEquals(ThermalState.WARMING, fastWarmPos.state)
        assertEquals("28.5 °C +3.5 K/min", ThermalStability.formatSummary(fastWarmPos))

        val fastWarmNeg = ThermalStability.evaluate(listOf(TempSample(0L, 40.0), TempSample(60_000L, 37.5)))
        assertEquals(ThermalState.WARMING, fastWarmNeg.state)
        assertEquals(-2.5, fastWarmNeg.rateCPerMin!!, 1e-6)

        // 0.5 <= |dT/dt| < 2.0 C/min -> WARMING
        val exactWarmPos = ThermalStability.evaluate(listOf(TempSample(0L, 42.0), TempSample(120_000L, 43.0)))
        assertEquals(ThermalState.WARMING, exactWarmPos.state)
        assertEquals(0.5, exactWarmPos.rateCPerMin!!, 1e-6)

        val warmPos = ThermalStability.evaluate(listOf(TempSample(0L, 38.0), TempSample(60_000L, 39.2)))
        assertEquals(ThermalState.WARMING, warmPos.state)
        assertEquals("39.2 °C +1.2 K/min", ThermalStability.formatSummary(warmPos))

        val warmNeg = ThermalStability.evaluate(listOf(TempSample(0L, 42.0), TempSample(60_000L, 41.0)))
        assertEquals(ThermalState.WARMING, warmNeg.state)
        assertEquals("41.0 °C -1.0 K/min", ThermalStability.formatSummary(warmNeg))

        // 0.2 <= |dT/dt| < 0.5 C/min -> READY
        val exactReadyPos = ThermalStability.evaluate(listOf(TempSample(0L, 0.0), TempSample(60_000L, 0.2)))
        assertEquals(ThermalState.READY, exactReadyPos.state)
        assertEquals(0.2, exactReadyPos.rateCPerMin!!, 1e-12)

        val readyPos = ThermalStability.evaluate(listOf(TempSample(0L, 45.0), TempSample(120_000L, 45.7)))
        assertEquals(ThermalState.READY, readyPos.state)
        assertEquals("45.7 °C · Ready", ThermalStability.formatSummary(readyPos))

        val readyNeg = ThermalStability.evaluate(listOf(TempSample(0L, 45.0), TempSample(120_000L, 44.4)))
        assertEquals(ThermalState.READY, readyNeg.state)
        assertEquals("44.4 °C · Ready", ThermalStability.formatSummary(readyNeg))

        // |dT/dt| < 0.2 C/min -> STABLE
        val stableZero = ThermalStability.evaluate(listOf(TempSample(0L, 42.5), TempSample(120_000L, 42.5)))
        assertEquals(ThermalState.STABLE, stableZero.state)
        assertEquals("42.5 °C · Stable", ThermalStability.formatSummary(stableZero))

        val stableSmallPos = ThermalStability.evaluate(listOf(TempSample(0L, 46.8), TempSample(120_000L, 47.1)))
        assertEquals(ThermalState.STABLE, stableSmallPos.state)
        assertEquals(0.15, stableSmallPos.rateCPerMin!!, 1e-6)

        val stableSmallNeg = ThermalStability.evaluate(listOf(TempSample(0L, 47.0), TempSample(120_000L, 46.8)))
        assertEquals(ThermalState.STABLE, stableSmallNeg.state)
        assertEquals(-0.1, stableSmallNeg.rateCPerMin!!, 1e-6)

        // Short span (20 s) meets minimum window and classifies STABLE
        val stableShortSpan = ThermalStability.evaluate(listOf(TempSample(0L, 47.0), TempSample(20_000L, 47.0)))
        assertEquals(ThermalState.STABLE, stableShortSpan.state)

        // CALIBRATION_WARNING: |T - T_cal| > 2.0 (strict >)
        val calBoundary = ThermalStability.evaluate(
            history = listOf(TempSample(0L, 45.0), TempSample(120_000L, 45.0)),
            s11CalTempC = 43.0,
            s21CalTempC = 47.0,
        )
        assertFalse(calBoundary.s11CalTempWarning)
        assertFalse(calBoundary.s21CalTempWarning)
        assertFalse(calBoundary.calibrationWarning)
        assertNull(ThermalStability.formatCalWarningSummary(calBoundary))
        assertEquals(43.0, calBoundary.activeCalTempC!!, 1e-9)

        val calWarnS11Pos = ThermalStability.evaluate(
            history = listOf(TempSample(0L, 47.1), TempSample(120_000L, 47.1)),
            s11CalTempC = 45.0,
            s21CalTempC = 46.0,
        )
        assertTrue(calWarnS11Pos.s11CalTempWarning)
        assertFalse(calWarnS11Pos.s21CalTempWarning)
        assertTrue(calWarnS11Pos.calibrationWarning)
        assertEquals(45.0, calWarnS11Pos.activeCalTempC!!, 1e-9)
        assertEquals(2.1, calWarnS11Pos.maxCalDeltaC!!, 1e-6)
        assertEquals("Cal drift >2°C: S11 +2.1°C (cal @ 45.0°C)", ThermalStability.formatCalWarningSummary(calWarnS11Pos))

        val calWarnS21Neg = ThermalStability.evaluate(
            history = listOf(TempSample(0L, 42.5), TempSample(120_000L, 42.5)),
            s11CalTempC = 43.0,
            s21CalTempC = 45.0,
        )
        assertFalse(calWarnS21Neg.s11CalTempWarning)
        assertTrue(calWarnS21Neg.s21CalTempWarning)
        assertTrue(calWarnS21Neg.calibrationWarning)
        assertEquals(45.0, calWarnS21Neg.activeCalTempC!!, 1e-9)
        assertEquals(-2.5, calWarnS21Neg.maxCalDeltaC!!, 1e-6)
        assertEquals("Cal drift >2°C: S21 -2.5°C (cal @ 45.0°C)", ThermalStability.formatCalWarningSummary(calWarnS21Neg))

        val calWarnBoth = ThermalStability.evaluate(
            history = listOf(TempSample(0L, 48.0), TempSample(120_000L, 48.0)),
            s11CalTempC = 45.5,
            s21CalTempC = 44.0,
        )
        assertTrue(calWarnBoth.s11CalTempWarning && calWarnBoth.s21CalTempWarning)
        assertEquals(4.0, calWarnBoth.maxCalDeltaC!!, 1e-6)
        assertEquals("Cal drift >2°C: S11 +2.5°C, S21 +4.0°C", ThermalStability.formatCalWarningSummary(calWarnBoth))

        // Rolling 45-min (2700 s) window pruning
        var hist = emptyList<TempSample>()
        hist = ThermalStability.appendSample(hist, 0L, 25.0)
        hist = ThermalStability.appendSample(hist, 600_000L, 42.0)
        hist = ThermalStability.appendSample(hist, 2_710_000L, 47.2)
        assertEquals(2, hist.size)
        assertEquals(600_000L, hist.first().timestampMs)
    }

    @Test
    fun `thermal plot series duration buckets tick steps fitted model axis ranges and console log work accurately`() {
        val history = listOf(
            TempSample(1_000L, 20.3),
            TempSample(121_000L, 31.4),
            TempSample(601_000L, 42.8),
            TempSample(1_201_000L, 46.3),
            TempSample(1_321_000L, 46.5),
        )
        val series = ThermalStability.buildPlotSeries(history)
        assertEquals(5, series.size)
        assertEquals(0.0, series[0].elapsedSec, 1e-9)
        assertEquals(ThermalState.UNKNOWN, series[0].state)
        assertNull(series[0].rateCPerMin)
        assertEquals(120.0, series[1].elapsedSec, 1e-9)
        assertEquals(5.55, series[1].rateCPerMin!!, 1e-6)
        assertEquals(ThermalState.WARMING, series[1].state)
        assertEquals(1320.0, series[4].elapsedSec, 1e-9)
        assertEquals(0.1, series[4].rateCPerMin!!, 1e-6)
        assertEquals(ThermalState.STABLE, series[4].state)

        assertEquals(600.0, ThermalStability.computePlotDurationSec(120.0), 1e-9)
        assertEquals(600.0, ThermalStability.computePlotDurationSec(600.0), 1e-9)
        assertEquals(1200.0, ThermalStability.computePlotDurationSec(900.0), 1e-9)
        assertEquals(1800.0, ThermalStability.computePlotDurationSec(1500.0), 1e-9)
        assertEquals(2700.0, ThermalStability.computePlotDurationSec(2400.0), 1e-9)
        assertEquals(3600.0, ThermalStability.computePlotDurationSec(3000.0), 1e-9)

        assertEquals(2, ThermalStability.computeTimeTickStepMin(600.0))
        assertEquals(5, ThermalStability.computeTimeTickStepMin(1200.0))
        assertEquals(10, ThermalStability.computeTimeTickStepMin(1800.0))
        assertEquals(15, ThermalStability.computeTimeTickStepMin(2700.0))

        // Axis range helpers
        assertEquals(20.0 to 50.0, ThermalStability.computeTempAxisRange(emptyList()))
        assertEquals(20.0 to 50.0, ThermalStability.computeTempAxisRange(listOf(20.3, 47.2)))
        assertEquals(10.0 to 60.0, ThermalStability.computeTempAxisRange(listOf(15.0, 52.0)))

        assertEquals(0.01 to 10.0, ThermalStability.computeRateAxisRange(emptyList()))
        assertEquals(0.01 to 10.0, ThermalStability.computeRateAxisRange(listOf(0.05, 8.6)))
        assertEquals(0.01 to 1.0, ThermalStability.computeRateAxisRange(listOf(0.1, 0.3)))
        assertEquals(0.01 to 10.0, ThermalStability.computeRateAxisRange(listOf(-1.2, 2.4)))
        assertEquals(0.01 to 100.0, ThermalStability.computeRateAxisRange(listOf(0.2, 14.5)))

        assertEquals(listOf(0.01, 0.1, 1.0), ThermalStability.computeLogRateTicks(0.01, 1.0))
        assertEquals(listOf(0.01, 0.1, 1.0, 10.0), ThermalStability.computeLogRateTicks(0.01, 10.0))
        assertEquals(0.0, ThermalStability.normalizedLogRateFraction(0.0, 0.01, 10.0), 1e-9)
        assertEquals(1.0 / 3.0, ThermalStability.normalizedLogRateFraction(0.1, 0.01, 10.0), 1e-9)
        assertEquals(2.0 / 3.0, ThermalStability.normalizedLogRateFraction(-1.0, 0.01, 10.0), 1e-9)
        assertEquals(1.0, ThermalStability.normalizedLogRateFraction(10.0, 0.01, 10.0), 1e-9)

        // Updated 0-30 min heating pass fit accuracy
        assertEquals(20.30, ThermalStability.fittedModelTempC(0.0), 0.01)
        assertEquals(42.78, ThermalStability.fittedModelTempC(600.0), 0.01)
        assertEquals(46.26, ThermalStability.fittedModelTempC(1200.0), 0.01)
        assertEquals(47.22, ThermalStability.fittedModelTempC(1800.0), 0.01)
        assertEquals(47.596, ThermalStability.fittedModelTempC(10_000.0), 0.005)
        assertEquals(ThermalStability.MODEL_EQUILIBRIUM_C, ThermalStability.fittedModelTempC(10_000.0), 1e-3)

        assertEquals(8.596, ThermalStability.fittedModelRateCPerMin(0.0), 0.01)
        assertEquals(1.825, ThermalStability.fittedModelRateCPerMin(240.0), 0.01)
        assertEquals(0.478, ThermalStability.fittedModelRateCPerMin(720.0), 0.01)
        assertEquals(0.194, ThermalStability.fittedModelRateCPerMin(1140.0), 0.01)
        assertEquals(0.048, ThermalStability.fittedModelRateCPerMin(1800.0), 0.01)

        // 10s-sampled progression: WARMING (1m & 6m) -> READY (15m) -> STABLE (21m & 30m)
        var simHistory = emptyList<TempSample>()
        fun sampleAtMinute(min: Int): ThermalStatus {
            val endSec = min * 60
            val startSec = if (simHistory.isEmpty()) 0 else ((simHistory.last().timestampMs / 1000L).toInt() + 10)
            for (s in startSec..endSec step 10) {
                simHistory = ThermalStability.appendSample(
                    simHistory,
                    s * 1000L,
                    ThermalStability.fittedModelTempC(s.toDouble()),
                )
            }
            return ThermalStability.evaluate(simHistory)
        }
        assertEquals(ThermalState.WARMING, sampleAtMinute(1).state)
        assertEquals(ThermalState.WARMING, sampleAtMinute(6).state)
        assertEquals(ThermalState.READY, sampleAtMinute(15).state)
        assertEquals(ThermalState.STABLE, sampleAtMinute(21).state)
        assertEquals(ThermalState.STABLE, sampleAtMinute(30).state)

        val logNoRate = ThermalStability.formatConsoleLogLine(0.0, ThermalStatus(24.0, ThermalState.UNKNOWN, null))
        assertEquals("THERMAL t=0s T=24.0C dT=-- state=UNKNOWN", logNoRate)
        val logWithRate = ThermalStability.formatConsoleLogLine(180.0, ThermalStatus(34.4, ThermalState.WARMING, 1.35))
        assertEquals("THERMAL t=180s T=34.4C dT=+1.35C/m state=WARMING", logWithRate)
        val logCalWarn = ThermalStability.formatConsoleLogLine(
            1800.0,
            ThermalStatus(
                tempC = 47.2,
                state = ThermalState.STABLE,
                rateCPerMin = 0.05,
                s11CalTempC = 44.5,
                s11CalDeltaC = 2.7,
                s11CalTempWarning = true,
            ),
        )
        assertEquals("THERMAL t=1800s T=47.2C dT=+0.05C/m state=STABLE CAL_WARN(dT=+2.7C)", logCalWarn)
    }

    @Test
    fun `thermal usability palettes map unknown neutral warming orange ready lime stable emerald and cal warn red`() {
        listOf(DarkVnaPalette, LightVnaPalette).forEach { palette ->
            val unknown = palette.thermalColor(ThermalState.UNKNOWN)
            val warming = palette.thermalColor(ThermalState.WARMING)
            val ready = palette.thermalColor(ThermalState.READY)
            val stable = palette.thermalColor(ThermalState.STABLE)
            val calWarn = palette.thermalCalWarn

            assertEquals(palette.textSubtle, unknown)
            assertEquals(palette.thermalWarming, warming)
            assertEquals(palette.thermalReady, ready)
            assertEquals(palette.thermalStable, stable)

            // All 4 semantic active colors must be visually distinct
            assertEquals(4, setOf(warming, ready, stable, calWarn).size)
            // Semantic dominance: stable green, ready green-over-blue, calWarn red
            assertTrue("Stable should be green-dominant", stable.green > stable.red && stable.green > stable.blue)
            assertTrue("Ready should be green-dominant over blue", ready.green > ready.blue)
            assertTrue("CalWarn should be red-dominant", calWarn.red > calWarn.green && calWarn.red > calWarn.blue)
        }
    }

    @Test
    fun `s11 marker footer segments match chart trace colors`() {
        val pt = makeS11Point(14_150_000L, 0.20, -0.10)
        val colors = DarkVnaPalette
        val segs = formatS11SelectedSegments(
            pt = pt,
            activeTraces = setOf(
                S11TraceKey.SWR,
                S11TraceKey.RETURN_LOSS,
                S11TraceKey.R,
                S11TraceKey.X,
            ),
            colors = colors,
        )
        val hs = RfFormatters.HALF_SPACE
        assertNull(segs.first().color)
        assertEquals(colors.traceSwr, segs.first { it.text.startsWith("SWR$hs") }.color)
        assertEquals(colors.traceRl, segs.first { it.text.startsWith("RL$hs") }.color)
        assertEquals(colors.traceR, segs.first { it.text.startsWith("R$hs") }.color)
        assertEquals(colors.traceX, segs.first { it.text.startsWith("X$hs") }.color)
    }

    @Test
    fun `calibration export includes calType and S11 or S21 filename prefix`() {
        val sampleBlock = RawScanBlock(
            mode = ScanMode.S11,
            startHz = 1_000_000L,
            stopHz = 40_000_000L,
            numSamples = 1,
            tempC = 45.0,
            samples = listOf(RawSample(1_000_000L, 0.0, 0.0, 0.0, 0.0, 100.0, 0.0)),
        )
        val s21Block = sampleBlock.copy(mode = ScanMode.S21)

        val empty = RawCalSet()
        assertEquals("NONE", CalibrationStorage.detectCalType(empty))
        assertEquals("miniVNA_cal", CalibrationStorage.buildExportFilenamePrefix(empty))
        assertEquals("NONE", JSONObject(CalibrationStorage.serializeCalibrationJson(CalibrationProfile(rawCal = empty))).getString("calType"))

        val s11Only = RawCalSet(s11Blocks = mapOf("hf" to S11BlockRawCal(open = sampleBlock)))
        assertEquals("S11", CalibrationStorage.detectCalType(s11Only))
        assertEquals("miniVNA_cal_S11", CalibrationStorage.buildExportFilenamePrefix(s11Only))
        assertEquals("S11", JSONObject(CalibrationStorage.serializeCalibrationJson(CalibrationProfile(rawCal = s11Only))).getString("calType"))

        val s21Only = RawCalSet(s21Blocks = mapOf("hf" to S21BlockRawCal(loop = s21Block)))
        assertEquals("S21", CalibrationStorage.detectCalType(s21Only))
        assertEquals("miniVNA_cal_S21", CalibrationStorage.buildExportFilenamePrefix(s21Only))
        assertEquals("S21", JSONObject(CalibrationStorage.serializeCalibrationJson(CalibrationProfile(rawCal = s21Only))).getString("calType"))

        val both = RawCalSet(
            s11Blocks = mapOf("hf" to S11BlockRawCal(open = sampleBlock)),
            s21Custom = S21BlockRawCal(topen = s21Block),
        )
        assertEquals("S11+S21", CalibrationStorage.detectCalType(both))
        assertEquals("miniVNA_cal_S11_S21", CalibrationStorage.buildExportFilenamePrefix(both))
        assertEquals("S11+S21", JSONObject(CalibrationStorage.serializeCalibrationJson(CalibrationProfile(rawCal = both))).getString("calType"))
    }

    @Test
    fun `raw cal set filterSource isolates usb and simulator calibration blocks`() {
        val usbBlock = RawScanBlock(
            mode = ScanMode.S11,
            startHz = 1_000_000L,
            stopHz = 30_000_000L,
            numSamples = 1,
            tempC = 46.3,
            source = "usb",
            samples = listOf(RawSample(1_000_000L, 0.0, 0.0, 0.0, 0.0, 2_900_000.0, 0.0)),
        )
        val simBlock = usbBlock.copy(mode = ScanMode.S21, source = "sim", tempC = 42.5)
        val mixed = RawCalSet(
            s11Mode = CalScopeMode.BLOCKS,
            s21Mode = CalScopeMode.BLOCKS,
            s11Blocks = mapOf(
                "hf" to S11BlockRawCal(open = usbBlock, short = usbBlock, load = usbBlock),
                "vhf" to S11BlockRawCal(open = simBlock.copy(mode = ScanMode.S11)),
            ),
            s21Blocks = mapOf(
                "hf" to S21BlockRawCal(topen = simBlock, loop = simBlock),
            ),
            s11Custom = S11BlockRawCal(open = usbBlock),
            s21Custom = S21BlockRawCal(loop = simBlock),
        )

        assertTrue(mixed.hasAny())
        assertFalse(RawCalSet().hasAny())

        val usbOnly = mixed.filterSource("usb")
        assertTrue(usbOnly.s11Blocks["hf"]!!.isComplete())
        assertNull(usbOnly.s11Blocks["vhf"])
        assertTrue(usbOnly.s21Blocks.isEmpty())
        assertNotNull(usbOnly.s11Custom.open)
        assertNull(usbOnly.s21Custom.loop)

        val simOnly = mixed.filterSource("sim")
        assertNull(simOnly.s11Blocks["hf"])
        assertNotNull(simOnly.s11Blocks["vhf"]?.open)
        assertTrue(simOnly.s21Blocks["hf"]!!.isComplete())
        assertNull(simOnly.s11Custom.open)
        assertNotNull(simOnly.s21Custom.loop)

        assertFalse(
            RawCalSet(s11Blocks = mapOf("hf" to S11BlockRawCal(open = usbBlock))).filterSource("sim").hasAny(),
        )
    }

    @Test
    fun `six calibration blocks are gap-free and contain every amateur band and IQ auto-cal range`() {
        val blocks = CalibrationBlocks.ALL
        assertEquals(6, blocks.size)
        assertEquals(1_000_000L, blocks.first().startHz)
        assertEquals(3_000_000_000L, blocks.last().stopHz)
        val expectedSeams = listOf(30_000_000L, 100_000_000L, 300_000_000L, 1_000_000_000L, 2_000_000_000L)
        for (i in 0 until blocks.size - 1) {
            assertEquals(expectedSeams[i], blocks[i].stopHz)
            assertEquals(blocks[i].stopHz, blocks[i + 1].startHz)
        }
        assertTrue(CalibrationBlocks.coversRange(blocks.map { it.startHz to it.stopHz }, 1_000_000L, 3_000_000_000L))

        // Every amateur band sits completely inside a single block
        for (band in AmateurBands.ALL) {
            assertTrue(
                "Band ${band.id} (${band.startHz}..${band.stopHz}) straddles a block boundary",
                blocks.any { band.startHz >= it.startHz && band.stopHz <= it.stopHz },
            )
        }
        // I/Q auto-cal (100-200 MHz) fits inside vhf block
        val vhf = CalibrationBlocks.findById(CalibrationBlocks.IQ_AUTOCAL_BLOCK_ID)!!
        assertTrue(vhf.startHz <= CalibrationBlocks.IQ_AUTOCAL_START_HZ)
        assertTrue(vhf.stopHz >= CalibrationBlocks.IQ_AUTOCAL_STOP_HZ)

        // Contiguous interval merge & coverage summaries
        val hfAndLowVhf = listOf(1_000_000L to 30_000_000L, 30_000_000L to 100_000_000L)
        assertEquals(listOf(1_000_000L to 100_000_000L), CalibrationBlocks.mergeContiguousIntervals(hfAndLowVhf))
        assertTrue(CalibrationBlocks.coversRange(hfAndLowVhf, 20_000_000L, 60_000_000L))
        assertFalse(CalibrationBlocks.coversRange(listOf(1_000_000L to 30_000_000L, 100_000_000L to 300_000_000L), 20_000_000L, 150_000_000L))

        assertEquals("6/6 (1M–3G)", CalibrationBlocks.formatCoverageSummary(CalibrationBlocks.ALL_IDS))
        assertEquals("4/6 (1M–1G)", CalibrationBlocks.formatCoverageSummary(setOf("hf", "low_vhf", "vhf", "uhf")))
        assertEquals("1/6 (1M–30M)", CalibrationBlocks.formatCoverageSummary(setOf("hf")))
        assertEquals("2/6 (HF, VHF)", CalibrationBlocks.formatCoverageSummary(setOf("hf", "vhf")))
        assertEquals("1M–40M", CalibrationBlocks.formatCoverageSummary(emptyList(), 1_000_000L, 40_000_000L))
        assertEquals("Not calibrated", CalibrationBlocks.formatCoverageSummary(emptyList()))
    }

    @Test
    fun `R X and Z_MAG always share the right Y2 axis in S11 and S21`() {
        val ohmOnly = assignS11Axes(setOf(S11TraceKey.R, S11TraceKey.X, S11TraceKey.Z_MAG))
        assertEquals(AxisSide.RIGHT, ohmOnly[S11TraceKey.R])
        assertEquals(AxisSide.RIGHT, ohmOnly[S11TraceKey.X])
        assertEquals(AxisSide.RIGHT, ohmOnly[S11TraceKey.Z_MAG])

        val withRl = assignS11Axes(setOf(S11TraceKey.RETURN_LOSS, S11TraceKey.R, S11TraceKey.X, S11TraceKey.Z_MAG))
        assertEquals(AxisSide.LEFT, withRl[S11TraceKey.RETURN_LOSS])
        assertEquals(AxisSide.RIGHT, withRl[S11TraceKey.R])
        assertEquals(AxisSide.RIGHT, withRl[S11TraceKey.X])
        assertEquals(AxisSide.RIGHT, withRl[S11TraceKey.Z_MAG])

        val withSwr = assignS11Axes(setOf(S11TraceKey.SWR, S11TraceKey.R, S11TraceKey.X))
        assertEquals(AxisSide.LEFT, withSwr[S11TraceKey.SWR])
        assertEquals(AxisSide.RIGHT, withSwr[S11TraceKey.R])
        assertEquals(AxisSide.RIGHT, withSwr[S11TraceKey.X])

        val s21WithPhase = assignS21Axes(setOf(S21TraceKey.PHASE, S21TraceKey.R, S21TraceKey.X, S21TraceKey.Z_MAG))
        assertEquals(AxisSide.LEFT, s21WithPhase[S21TraceKey.PHASE])
        assertEquals(AxisSide.RIGHT, s21WithPhase[S21TraceKey.R])
        assertEquals(AxisSide.RIGHT, s21WithPhase[S21TraceKey.X])
        assertEquals(AxisSide.RIGHT, s21WithPhase[S21TraceKey.Z_MAG])

        val s21OnlyOhm = assignS21Axes(setOf(S21TraceKey.R, S21TraceKey.Z_MAG))
        assertEquals(AxisSide.RIGHT, s21OnlyOhm[S21TraceKey.R])
        assertEquals(AxisSide.RIGHT, s21OnlyOhm[S21TraceKey.Z_MAG])
    }

    @Test
    fun `impedance scale mode cycles Auto to 10 100 1000 ohms and back`() {
        assertEquals(ImpedanceScaleMode.OHM_10, ImpedanceScaleMode.AUTO.next())
        assertEquals(ImpedanceScaleMode.OHM_100, ImpedanceScaleMode.OHM_10.next())
        assertEquals(ImpedanceScaleMode.OHM_1000, ImpedanceScaleMode.OHM_100.next())
        assertEquals(ImpedanceScaleMode.AUTO, ImpedanceScaleMode.OHM_1000.next())
        assertEquals("±10Ω", ImpedanceScaleMode.OHM_10.label)
        assertEquals("±100Ω", ImpedanceScaleMode.OHM_100.label)
        assertEquals("±1000Ω", ImpedanceScaleMode.OHM_1000.label)
    }

    @Test
    fun `chart math computeGridTicks emits clean round multiples`() {
        val freqTicks = ChartMath.computeGridTicks(1_000_000.0, 40_000_000.0, 4)
        assertEquals(listOf(10_000_000.0, 20_000_000.0, 30_000_000.0, 40_000_000.0), freqTicks)

        val db60Ticks = ChartMath.computeGridTicks(-60.0, 0.0, 6)
        assertEquals(listOf(-60.0, -50.0, -40.0, -30.0, -20.0, -10.0, 0.0), db60Ticks)

        val db30Ticks = ChartMath.computeGridTicks(-30.0, 0.0, 6)
        assertEquals(listOf(-30.0, -25.0, -20.0, -15.0, -10.0, -5.0, 0.0), db30Ticks)

        val ohmTicks = ChartMath.computeGridTicks(-100.0, 100.0, 4)
        assertEquals(listOf(-100.0, -50.0, 0.0, 50.0, 100.0), ohmTicks)
    }

    @Test
    fun `smith badge placement avoids occupied rects uses leader ring and fails when blocked`() {
        val blocker = BadgeRect(100f, 70f, 150f, 100f)
        val placed = ChartMath.placeNonOverlappingBadge(
            anchorX = 110f,
            anchorY = 100f,
            centerX = 100f,
            centerY = 100f,
            badgeW = 34f,
            badgeH = 14f,
            boundsW = 240f,
            boundsH = 240f,
            occupied = listOf(blocker),
            nearOffsetPx = 16f,
            farOffsetPx = 28f,
            marginPx = 2f,
        )
        assertNotNull(placed)
        assertFalse(placed!!.rect.intersects(blocker, 2f))

        // Near ring completely covered forces fallback to far ring (needsLeader = true)
        val nearRingWall = BadgeRect(80f, 80f, 140f, 140f)
        val leaderPlaced = ChartMath.placeNonOverlappingBadge(
            anchorX = 110f,
            anchorY = 110f,
            centerX = 100f,
            centerY = 110f,
            badgeW = 24f,
            badgeH = 12f,
            boundsW = 300f,
            boundsH = 300f,
            occupied = listOf(nearRingWall),
            nearOffsetPx = 14f,
            farOffsetPx = 48f,
            marginPx = 2f,
        )
        assertNotNull(leaderPlaced)
        assertTrue(leaderPlaced!!.needsLeader)

        // Entire canvas occupied returns null
        val fullWall = listOf(BadgeRect(0f, 0f, 200f, 200f))
        assertNull(
            ChartMath.placeNonOverlappingBadge(
                anchorX = 100f,
                anchorY = 100f,
                centerX = 100f,
                centerY = 100f,
                badgeW = 30f,
                badgeH = 14f,
                boundsW = 200f,
                boundsH = 200f,
                occupied = fullWall,
                nearOffsetPx = 16f,
                farOffsetPx = 28f,
            ),
        )
    }

    @Test
    fun `smith badge placement fits 4 clustered resonances near center without overlap`() {
        val occupied = mutableListOf(
            BadgeRect(100f, 113f, 120f, 125f), // 50Ω label
            BadgeRect(105f, 102f, 115f, 112f), // M1 dot
            BadgeRect(116f, 90f, 134f, 104f),  // M1 label
            BadgeRect(108f, 118f, 116f, 126f), // M2 dot
            BadgeRect(118f, 108f, 136f, 120f), // M2 label
        )
        val anchors = listOf(108f to 106f, 112f to 108f, 114f to 114f, 110f to 122f)
        val diamondR = 4.5f
        anchors.forEach { (x, y) ->
            occupied.add(BadgeRect(x - diamondR, y - diamondR, x + diamondR, y + diamondR))
        }
        val placedRects = mutableListOf<BadgeRect>()
        for ((ax, ay) in anchors) {
            val placed = ChartMath.placeNonOverlappingBadge(
                anchorX = ax,
                anchorY = ay,
                centerX = 110f,
                centerY = 110f,
                badgeW = 36f,
                badgeH = 14f,
                boundsW = 220f,
                boundsH = 220f,
                occupied = occupied,
                nearOffsetPx = 16f,
                farOffsetPx = 28f,
                marginPx = 2f,
            )
            assertNotNull("Expected badge at ($ax, $ay) to be placed", placed)
            val rect = placed!!.rect
            assertTrue(occupied.none { it.intersects(rect, 2f) })
            assertTrue(rect.left >= 2f && rect.right <= 218f && rect.top >= 2f && rect.bottom <= 218f)
            occupied.add(rect)
            placedRects.add(rect)
        }
        assertEquals(4, placedRects.size)
    }

    @Test
    fun `horizontal pill packer preserves spacing packs close pills and drops only true overflow`() {
        // Well-separated pills stay centered on anchors
        val spaced = ChartMath.placeHorizontalPills(
            pills = listOf(
                HorizontalPillInput(anchorX = 50f, width = 30f),
                HorizontalPillInput(anchorX = 150f, width = 30f),
            ),
            minX = 0f,
            maxX = 200f,
            gapPx = 3f,
        )
        assertEquals(2, spaced.size)
        assertEquals(35f, spaced[0].left, 1e-3f)
        assertEquals(135f, spaced[1].left, 1e-3f)

        // Closely spaced pills nudge apart without overlap or dropping any pill
        val tight = ChartMath.placeHorizontalPills(
            pills = listOf(
                HorizontalPillInput(anchorX = 100f, width = 30f),
                HorizontalPillInput(anchorX = 105f, width = 30f),
                HorizontalPillInput(anchorX = 110f, width = 30f),
            ),
            minX = 0f,
            maxX = 120f,
            gapPx = 3f,
        )
        assertEquals(3, tight.size)
        val sortedTight = tight.sortedBy { it.left }
        assertTrue(sortedTight.first().left >= 0f - 1e-3f)
        assertTrue(sortedTight.last().left + 30f <= 120f + 1e-3f)
        for (i in 1 until sortedTight.size) {
            assertTrue(sortedTight[i].left >= sortedTight[i - 1].left + 30f + 3f - 1e-3f)
        }

        // True overflow drops excess pills instead of exceeding bounds
        val overflow = ChartMath.placeHorizontalPills(
            pills = listOf(
                HorizontalPillInput(anchorX = 10f, width = 40f),
                HorizontalPillInput(anchorX = 30f, width = 40f),
                HorizontalPillInput(anchorX = 50f, width = 40f),
            ),
            minX = 0f,
            maxX = 90f,
            gapPx = 4f,
        )
        assertEquals(2, overflow.size)
        assertTrue(overflow.all { it.left >= 0f && it.left + 40f <= 90f + 1e-3f })
    }

    @Test
    fun `rlc resonance annotations respect toggle include high-Z crossings and deduplicate`() {
        val samples = List(100) { i ->
            val freq = 1_000_000L + i * 1_000_000L
            // Local dip at index 25 (26 MHz), flat high-Z region near index 75 (76 MHz)
            val u = if (i in 20..30) 0.1 + abs(i - 25) * 0.12 else 0.75
            makeS11Point(freq, u, 0.0)
        }
        val analysis = ComponentResonanceAnalysis(
            componentType = "Inductor",
            primaryValue = PrimaryComponentValue("L", 1e-6, "H"),
            srfHz = 76_000_000.0,
            parasiticCpF = null,
            fCenterHz = 26_000_000L,
            minSwr = 1.2,
            minRlDb = -20.0,
            fLowHz = null,
            fHighHz = null,
            bwHz = null,
            qResonator = null,
            fSeriesHz = 26_000_000.0,
            fParallelHz = 76_000_000.0,
            xCrossings = listOf(
                XCrossing(frequencyHz = 26_500_000.0, index = 26, slope = "up", rOhm = 50.0),   // duplicate near dip
                XCrossing(frequencyHz = 76_000_000.0, index = 75, slope = "down", rOhm = 680.0), // high-Z SRF
            ),
            minAbsXFreqHz = 26_000_000L,
        )

        val detectedRes = TinyDsp.detectS11Resonances(samples)
        assertTrue(buildRlcResonanceAnnotations(detectedRes, samples.size, analysis, showResonanceMarkers = false).isEmpty())

        val anns = buildRlcResonanceAnnotations(detectedRes, samples.size, analysis, showResonanceMarkers = true)
        assertEquals(2, anns.size)
        assertEquals(25, anns[0].index)
        assertEquals(75, anns[1].index)
        assertEquals("76M", anns[1].label)
    }

    @Test
    fun `orientation restore tracker restores landscape after unlock and releases after sustained portrait`() {
        val tracker = OrientationRestoreTracker()
        tracker.onInteractiveOrientation(isLandscape = true, isReverseLandscape = true)
        tracker.onScreenLocked()
        assertEquals(LandscapeSide.REVERSE, tracker.onUnlocked(nowMs = 1_000L))
        assertTrue(tracker.holdingRestoredLandscape)

        // Ignore portrait angle and flat bench during grace period (1500 ms)
        assertFalse(tracker.onSensorAngle(angleDeg = 0, nowMs = 1_500L))
        assertFalse(tracker.onSensorAngle(angleDeg = -1, nowMs = 2_600L))
        assertTrue(tracker.holdingRestoredLandscape)

        // First portrait sample after grace starts hold timer, does not release immediately
        assertFalse(tracker.onSensorAngle(angleDeg = 5, nowMs = 3_000L))
        assertFalse(tracker.onSensorAngle(angleDeg = 355, nowMs = 3_300L))
        // Sustained portrait for >= 450 ms releases back to unspecified
        assertTrue(tracker.onSensorAngle(angleDeg = 2, nowMs = 3_500L))
        assertFalse(tracker.holdingRestoredLandscape)

        // If previously portrait, lock/unlock returns null
        tracker.onInteractiveOrientation(isLandscape = false, isReverseLandscape = false)
        tracker.onScreenLocked()
        assertNull(tracker.onUnlocked(nowMs = 5_000L))
    }

    @Test
    fun `graph trace color map provides distinct colors for dark and light themes`() {
        listOf(DarkVnaPalette, LightVnaPalette).forEach { p ->
            val traceColors = listOf(
                p.traceRl,
                p.traceSwr,
                p.tracePhase,
                p.traceZMag,
                p.traceR,
                p.traceX,
                p.traceRaw,
                p.traceCompare,
            )
            assertEquals("Expected 8 distinct trace colors (isDark=${p.isDark})", 8, traceColors.toSet().size)
            assertEquals(p.traceRl, s11TraceColor(S11TraceKey.RETURN_LOSS, p))
            assertEquals(p.traceSwr, s11TraceColor(S11TraceKey.SWR, p))
            assertEquals(p.traceR, s11TraceColor(S11TraceKey.R, p))
            assertEquals(p.traceX, s11TraceColor(S11TraceKey.X, p))
            assertEquals(p.traceZMag, s11TraceColor(S11TraceKey.Z_MAG, p))
            assertEquals(p.tracePhase, s11TraceColor(S11TraceKey.PHASE, p))
            assertEquals(p.traceRaw, s11TraceColor(S11TraceKey.RAW_MAG, p))
        }
    }

    @Test
    fun `select all on focus guards initial tap collapse and allows replacement typing`() {
        val initial = SelectAllFieldState("145.500")
        val focused = onSelectAllFocusChanged(initial, isFocused = true, selectAllOnFocus = true)
        assertEquals(0, focused.selectionStart)
        assertEquals(7, focused.selectionEnd)
        assertTrue(focused.pendingSelectAll)

        // Immediate tap-collapse with unchanged text preserves full selection and clears pending flag
        val tapCollapse = onSelectAllValueChange(focused, "145.500", 3, 3)
        assertEquals(0, tapCollapse.selectionStart)
        assertEquals(7, tapCollapse.selectionEnd)
        assertFalse(tapCollapse.pendingSelectAll)

        // Subsequent tap moves cursor normally
        val secondTap = onSelectAllValueChange(tapCollapse, "145.500", 2, 2)
        assertEquals(2, secondTap.selectionStart)
        assertEquals(2, secondTap.selectionEnd)

        // Typing replaces text cleanly and clears pending flag
        val typed = onSelectAllValueChange(focused, "7", 1, 1)
        assertEquals("7", typed.text)
        assertEquals(1, typed.selectionStart)
        assertEquals(1, typed.selectionEnd)
        assertFalse(typed.pendingSelectAll)

        // External preset update resets text with cursor at end
        val synced = syncExternalText(typed, "14.150")
        assertEquals("14.150", synced.text)
        assertEquals(6, synced.selectionStart)
        assertEquals(6, synced.selectionEnd)
        assertFalse(synced.pendingSelectAll)

        // Same external text keeps current selection intact
        val unchanged = syncExternalText(focused, "145.500")
        assertEquals(focused, unchanged)

        // Disabled selectAllOnFocus leaves selection unchanged
        val noSelect = onSelectAllFocusChanged(SelectAllFieldState("14.150", 2, 2), true, false)
        assertEquals(2, noSelect.selectionStart)
        assertEquals(2, noSelect.selectionEnd)
        assertFalse(noSelect.pendingSelectAll)
    }

    @Test
    fun `min swr tracking finds lowest finite swr and follows active marker`() {
        assertNull(findMinSwrIndex(emptyList()))

        val nonFinite = listOf(makeS11Point(10_000_000L, 1.0, 0.0).copy(swr = Double.NaN))
        assertNull(findMinSwrIndex(nonFinite))

        val samples = listOf(
            makeS11Point(14_000_000L, 0.50, 0.0), // SWR 3.0
            makeS11Point(14_100_000L, 0.25, 0.0), // SWR 1.67
            makeS11Point(14_200_000L, 0.05, 0.0), // SWR 1.11 (min)
            makeS11Point(14_300_000L, 0.40, 0.0), // SWR 2.33
        )
        assertEquals(2, findMinSwrIndex(samples))

        // Tracking off (null) preserves clamped markers
        assertEquals(
            mapOf(1 to 0, 2 to 3),
            applyMinSwrTracking(mapOf(1 to 0, 2 to 99), minSwrMarkerId = null, samples = samples),
        )

        // Tracking on M1 moves only M1 even when another marker exists
        assertEquals(
            mapOf(1 to 2, 2 to 3),
            applyMinSwrTracking(mapOf(1 to 0, 2 to 3), minSwrMarkerId = 1, samples = samples),
        )

        // Tracking on M2 moves only M2, leaving M1 untouched
        assertEquals(
            mapOf(1 to 0, 2 to 2),
            applyMinSwrTracking(mapOf(1 to 0, 2 to 3), minSwrMarkerId = 2, samples = samples),
        )

        // If tracked marker ID is absent, do NOT hijack another marker
        assertEquals(
            mapOf(2 to 0),
            applyMinSwrTracking(mapOf(2 to 0), minSwrMarkerId = 1, samples = samples),
        )

        // Toggle moves tracking to active marker or turns it off when already tracking active marker
        assertEquals(1, toggleMinSwrMarkerId(null, activeMarkerId = 1))
        assertEquals(2, toggleMinSwrMarkerId(1, activeMarkerId = 2))
        assertNull(toggleMinSwrMarkerId(2, activeMarkerId = 2))

        // Empty sample list resets to safe default
        assertEquals(mapOf(1 to 0), applyMinSwrTracking(mapOf(1 to 5), 1, emptyList()))
    }

    @Test
    fun `compare overlay appends gray reference series with independent frequencies`() {
        val current = S11SweepResult(
            calibrated = true,
            tempC = 40.0,
            supplyV = 5.0,
            startHz = 14_000_000L,
            stopHz = 14_350_000L,
            samples = listOf(
                makeS11Point(14_000_000L, 0.3, 0.0),
                makeS11Point(14_350_000L, 0.1, 0.0),
            ),
        )
        val previous = S11SweepResult(
            calibrated = true,
            tempC = 39.5,
            supplyV = 5.0,
            startHz = 13_900_000L,
            stopHz = 14_500_000L,
            samples = listOf(
                makeS11Point(13_900_000L, 0.4, 0.0),
                makeS11Point(14_200_000L, 0.2, 0.0),
                makeS11Point(14_500_000L, 0.5, 0.0),
            ),
        )
        val traces = setOf(S11TraceKey.RETURN_LOSS, S11TraceKey.SWR)

        val offBuild = buildS11ChartData(
            sweep = current,
            activeTraces = traces,
            swrScaleMode = SwrScaleMode.AUTO,
            dbScaleMode = DbScaleMode.AUTO,
            ohmScaleMode = ImpedanceScaleMode.AUTO,
            colors = DarkVnaPalette,
            previousSweep = previous,
            showCompare = false,
        )!!
        assertEquals(2, offBuild.data.series.size)
        assertTrue(offBuild.data.series.none { it.isReference })

        val onBuild = buildS11ChartData(
            sweep = current,
            activeTraces = traces,
            swrScaleMode = SwrScaleMode.AUTO,
            dbScaleMode = DbScaleMode.AUTO,
            ohmScaleMode = ImpedanceScaleMode.AUTO,
            colors = DarkVnaPalette,
            previousSweep = previous,
            showCompare = true,
        )!!
        assertEquals(4, onBuild.data.series.size)
        val refs = onBuild.data.series.filter { it.isReference }
        assertEquals(2, refs.size)
        assertTrue(refs.all { it.frequenciesHz == listOf(13_900_000L, 14_200_000L, 14_500_000L) })
        assertTrue(refs.all { it.color == DarkVnaPalette.traceCompare.copy(alpha = 0.72f) })
    }

    @Test
    fun `amateur bands and antenna check analyze min worst swr and swr 2 bandwidth`() {
        assertEquals(14, AmateurBands.ALL.size)
        assertEquals("2m", AmateurBands.findMatchingRange("144", "146.0")?.id)
        assertEquals(setOf("40m", "20m", "15m", "10m"), AmateurBands.HF_CORE_BAND_IDS)
        assertNull(AmateurBands.findMatchingRange("10", "11"))
        assertNull(TinyDsp.analyzeAntennaCheck(emptyList()))

        // Full-band OK (all SWR <= 2.0)
        val okSamples = listOf(
            makeS11Point(14_000_000L, 0.20, 0.0), // SWR 1.5
            makeS11Point(14_175_000L, 0.05, 0.0), // SWR ~1.11 (min)
            makeS11Point(14_350_000L, 0.25, 0.0), // SWR 1.67 (worst)
        )
        val okRes = TinyDsp.analyzeAntennaCheck(okSamples, 2.0)!!
        assertTrue(okRes.isFullBandOk)
        assertTrue(okRes.hasAnyOk)
        assertTrue(okRes.swr2ClampedLow)
        assertTrue(okRes.swr2ClampedHigh)
        assertEquals(1, okRes.minSwrIndex)
        assertEquals(2, okRes.worstSwrIndex)
        assertEquals(350_000.0, okRes.swr2BwHz!!, 1e-3)
        assertEquals(1.0, okRes.bandCoveredFraction, 1e-6)

        // Exact linear interpolation across SWR=2.0 crossings:
        // 144.0M: SWR 3.0, 145.0M: SWR 1.0, 146.0M: SWR 3.0 -> crossings at 144.5M and 145.5M (BW = 1.0M)
        val dipSamples = listOf(
            makeS11Point(144_000_000L, 0.50, 0.0), // SWR 3.0
            makeS11Point(145_000_000L, 0.00, 0.0), // SWR 1.0
            makeS11Point(146_000_000L, 0.50, 0.0), // SWR 3.0
        )
        val dipRes = TinyDsp.analyzeAntennaCheck(dipSamples, 2.0)!!
        assertFalse(dipRes.isFullBandOk)
        assertTrue(dipRes.hasAnyOk)
        assertFalse(dipRes.swr2ClampedLow)
        assertFalse(dipRes.swr2ClampedHigh)
        assertEquals(144_500_000.0, dipRes.swr2LowHz!!, 1e-3)
        assertEquals(145_500_000.0, dipRes.swr2HighHz!!, 1e-3)
        assertEquals(1_000_000.0, dipRes.swr2BwHz!!, 1e-3)
        assertEquals(0.5, dipRes.bandCoveredFraction, 1e-6)

        // Unmatched band (all SWR > 2.0)
        val highSamples = listOf(
            makeS11Point(7_000_000L, 0.60, 0.0), // SWR 4.0
            makeS11Point(7_200_000L, 0.50, 0.0), // SWR 3.0
        )
        val highRes = TinyDsp.analyzeAntennaCheck(highSamples, 2.0)!!
        assertFalse(highRes.isFullBandOk)
        assertFalse(highRes.hasAnyOk)
        assertNull(highRes.swr2BwHz)
        assertEquals(0, highRes.worstSwrIndex)
        assertEquals(1, highRes.minSwrIndex)
        assertEquals(0.0, highRes.bandCoveredFraction, 1e-6)
    }

    @Test
    fun `multi band status and condensed formatting classify ok partial high and pending`() {
        assertEquals("1.3", formatSwrCompact(1.25))
        assertEquals("3.4", formatSwrCompact(3.42))
        assertEquals(">10", formatSwrCompact(12.3))
        assertEquals(">10", formatSwrCompact(Double.NaN))

        assertEquals("..." to MultiBandStatus.SCANNING, formatMultiBandHeadline(null, isScanning = true))
        assertEquals("—" to MultiBandStatus.PENDING, formatMultiBandHeadline(null, isScanning = false))
        assertEquals("", formatMultiBandSubline(null))

        val band20 = AmateurBands.findById("20m")!!
        val okSweep = S11SweepResult(
            true, 40.0, 5.0, band20.startHz, band20.stopHz,
            listOf(makeS11Point(14_000_000L, 0.1, 0.0), makeS11Point(14_350_000L, 0.25, 0.0)),
        )
        val okEntry = MultiBandEntryResult(band20, okSweep, TinyDsp.analyzeAntennaCheck(okSweep.samples, 2.0)!!, 2.0)
        assertEquals(MultiBandStatus.OK, okEntry.status)
        assertEquals("OK" to MultiBandStatus.OK, formatMultiBandHeadline(okEntry))
        assertEquals("1.2–1.7", formatMultiBandSubline(okEntry))

        val partialSweep = S11SweepResult(
            true, 40.0, 5.0, band20.startHz, band20.stopHz,
            listOf(makeS11Point(14_150_000L, 0.1, 0.0), makeS11Point(14_350_000L, 0.5, 0.0)),
        )
        val partialEntry = MultiBandEntryResult(band20, partialSweep, TinyDsp.analyzeAntennaCheck(partialSweep.samples, 2.0)!!, 2.0)
        assertEquals(MultiBandStatus.PARTIAL, partialEntry.status)
        assertEquals("1.2–3.0" to MultiBandStatus.PARTIAL, formatMultiBandHeadline(partialEntry))
        assertEquals("min @ 14.150M", formatMultiBandSubline(partialEntry))

        val highSweep = S11SweepResult(
            true, 40.0, 5.0, band20.startHz, band20.stopHz,
            listOf(makeS11Point(14_000_000L, 0.6, 0.0), makeS11Point(14_350_000L, 0.85, 0.0)),
        )
        val highEntry = MultiBandEntryResult(band20, highSweep, TinyDsp.analyzeAntennaCheck(highSweep.samples, 2.0)!!, 2.0)
        assertEquals(MultiBandStatus.HIGH, highEntry.status)
        assertEquals("4.0" to MultiBandStatus.HIGH, formatMultiBandHeadline(highEntry))
        assertEquals("min @ 14.000M", formatMultiBandSubline(highEntry))
    }

    @Test
    fun `antenna chart plots reactance X on right axis with X=0 ref line and Prev X overlay`() {
        val current = S11SweepResult(
            true, 40.0, 5.0, 144_000_000L, 146_000_000L,
            listOf(makeS11Point(144_000_000L, 0.2, -0.3), makeS11Point(146_000_000L, 0.2, 0.3)),
        )
        val previous = S11SweepResult(
            true, 40.0, 5.0, 144_000_000L, 146_000_000L,
            listOf(makeS11Point(144_000_000L, 0.1, -0.2), makeS11Point(146_000_000L, 0.1, 0.2)),
        )
        val data = buildAntennaChartData(
            sweep = current,
            analysis = TinyDsp.analyzeAntennaCheck(current.samples, 2.0),
            showX = true,
            showRl = false,
            swrScaleMode = SwrScaleMode.MAX_6,
            ohmScaleMode = ImpedanceScaleMode.AUTO,
            dbScaleMode = DbScaleMode.AUTO,
            colors = DarkVnaPalette,
            previousSweep = previous,
            showCompare = true,
        )!!
        val xSeries = data.series.first { it.label == "X" && !it.isReference }
        assertEquals(AxisSide.RIGHT, xSeries.axis)
        assertTrue(xSeries.includeZero)
        assertTrue(data.series.any { it.label == "Prev X" && it.isReference && it.axis == AxisSide.RIGHT })
        assertTrue(data.horizontalRefLines.any { it.label == "SWR 2" && it.axis == AxisSide.LEFT })
        assertTrue(data.horizontalRefLines.any { it.label == "X=0" && it.value == 0.0 && it.axis == AxisSide.RIGHT })
    }

    @Test
    fun `moveMarkerIfAllowed blocks locked min swr marker and clamps unlocked markers`() {
        val markers = mapOf(1 to 5, 2 to 10)
        assertNull(moveMarkerIfAllowed(markers, markerId = 1, index = 20, maxIndex = 50, lockedMarkerId = 1))
        assertEquals(
            mapOf(1 to 5, 2 to 20),
            moveMarkerIfAllowed(markers, markerId = 2, index = 20, maxIndex = 50, lockedMarkerId = 1),
        )
        assertEquals(
            mapOf(1 to 5, 2 to 50),
            moveMarkerIfAllowed(markers, markerId = 2, index = 999, maxIndex = 50, lockedMarkerId = 1),
        )
        assertEquals(
            mapOf(1 to 0, 2 to 10),
            moveMarkerIfAllowed(markers, markerId = 1, index = -5, maxIndex = 50, lockedMarkerId = null),
        )
    }

    @Test
    fun `formatCompactRate handles null near-zero signed and high rates`() {
        assertEquals("—", ThermalStability.formatCompactRate(null))
        assertEquals("—", ThermalStability.formatCompactRate(Double.NaN))
        assertEquals("+0.00", ThermalStability.formatCompactRate(-0.001))
        assertEquals("+0.08", ThermalStability.formatCompactRate(0.08))
        assertEquals("-0.42", ThermalStability.formatCompactRate(-0.42))
        assertEquals("+12.3", ThermalStability.formatCompactRate(12.34))
    }

    @Test
    fun `device and about tabs expose expected titles and version formatting`() {
        assertEquals("Device Info", VnaTab.DEVICE.title)
        assertEquals("Device", VnaTab.DEVICE.shortTitle)
        assertEquals("About", VnaTab.ABOUT.title)
        assertEquals("About", VnaTab.ABOUT.shortTitle)
        val info = com.minivna.tiny.ui.screens.AboutAppInfo(
            versionName = "1.1",
            versionCode = 2L,
            applicationId = "io.github.byteneumann.minivnatinygui",
        )
        assertEquals("1.1 (2)", info.formatVersionLabel())
    }

    @Test
    fun `analyzeAntennaCheck interpolates asymmetric downward SWR crossing accurately`() {
        // 144.0M: SWR=10.0, 145.0M: SWR=1.9 -> crossing fraction from b to a = (2.0 - 1.9) / (10.0 - 1.9) = 0.1 / 8.1
        val samples = listOf(
            makeS11Point(144_000_000L, 9.0 / 11.0, 0.0), // SWR = 10.0
            makeS11Point(145_000_000L, 0.9 / 2.9, 0.0),  // SWR = 1.9
        )
        val res = TinyDsp.analyzeAntennaCheck(samples, 2.0)!!
        assertTrue(res.hasAnyOk)
        assertFalse(res.isFullBandOk)
        val expectedFrac = (2.0 - 1.9) / (10.0 - 1.9)
        assertEquals(expectedFrac, res.bandCoveredFraction, 1e-6)
        val expectedLowHz = 145_000_000.0 - expectedFrac * 1_000_000.0
        assertEquals(expectedLowHz, res.swr2LowHz!!, 1.0)
    }

    @Test
    fun `parseDecimalOrNull accepts comma and dot and rejects invalid or non-finite input`() {
        assertEquals(145.5, RfFormatters.parseDecimalOrNull("145.5")!!, 1e-9)
        assertEquals(145.5, RfFormatters.parseDecimalOrNull(" 145,5 ")!!, 1e-9)
        assertNull(RfFormatters.parseDecimalOrNull(""))
        assertNull(RfFormatters.parseDecimalOrNull("abc"))
        assertNull(RfFormatters.parseDecimalOrNull("NaN"))
        assertNull(RfFormatters.parseDecimalOrNull("Infinity"))
    }

    @Test
    fun `sweep file parser enforces sample cap and rejects out-of-range dB`() {
        val sb = StringBuilder("# HZ S RI R 50\n")
        for (i in 0..50_000) {
            sb.append("${1_000_000L + i} 0.1 0.0\n")
        }
        var threwCap = false
        try {
            SweepFileParser.parse(sb.toString(), "huge.s1p")
        } catch (_: IllegalArgumentException) {
            threwCap = true
        }
        assertTrue("Expected >50000 sample cap rejection", threwCap)

        val badDb = """
            # MHZ S DB R 50
            14.0 500.0 0.0
        """.trimIndent()
        val parsedClamped = SweepFileParser.parse(badDb, "clamped.s1p") as ImportedSweep.S11
        assertEquals(1, parsedClamped.sweep.samples.size)
        assertTrue(parsedClamped.sweep.samples[0].mag <= 1.0)
        assertTrue(parsedClamped.sweep.samples[0].returnLossDb.isFinite())
    }

    @Test
    fun `launchExclusiveJob handles synchronous immediate dispatch and supersedes prior job cleanly`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            var current: Job? = null
            var seenSameDuringBlock = false

            // 1. Synchronous entry with prev == null must not fail and must expose self in current slot
            val syncJob = launchExclusiveJob(
                scope = scope,
                getCurrent = { current },
                setCurrent = { current = it },
            ) { self ->
                seenSameDuringBlock = (current === self)
            }
            syncJob.join()
            assertTrue("Expected getCurrent() === self inside block", seenSameDuringBlock)
            assertNull("Expected slot cleared in finally after completion", current)

            // 2. Synchronous early return clears slot cleanly
            val earlyJob = launchExclusiveJob(
                scope = scope,
                getCurrent = { current },
                setCurrent = { current = it },
            ) {
                return@launchExclusiveJob
            }
            earlyJob.join()
            assertNull(current)

            // 3. Second job cancels/joins first; first job's finally must not clear second job's slot
            val firstStarted = CompletableDeferred<Unit>()
            val firstCancelled = CompletableDeferred<Unit>()
            val secondGate = CompletableDeferred<Unit>()
            var secondSawFirstCancelled = false

            val job1 = launchExclusiveJob(
                scope = scope,
                getCurrent = { current },
                setCurrent = { current = it },
            ) {
                firstStarted.complete(Unit)
                try {
                    CompletableDeferred<Unit>().await()
                } finally {
                    firstCancelled.complete(Unit)
                }
            }
            firstStarted.await()
            assertTrue(current === job1)

            val job2 = launchExclusiveJob(
                scope = scope,
                getCurrent = { current },
                setCurrent = { current = it },
            ) { self ->
                secondSawFirstCancelled = firstCancelled.isCompleted
                assertTrue(current === self)
                secondGate.await()
            }
            assertTrue("Expected slot to point to job2 immediately", current === job2)
            secondGate.complete(Unit)
            job2.join()
            assertTrue("Expected job1 cancelled before job2 body ran", secondSawFirstCancelled)
            assertTrue(job1.isCancelled)
            assertNull("Expected slot cleared after job2 finishes", current)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `formatOhmsCompact and formatSigned handle NaN, ohms, kiloohms, and megaohms`() {
        assertEquals("—", RfFormatters.formatOhmsCompact(Double.NaN))
        assertEquals("—", RfFormatters.formatOhmsCompact(Double.POSITIVE_INFINITY))
        assertEquals("—", RfFormatters.formatSigned(Double.NaN))
        assertEquals("0.0Ω", RfFormatters.formatOhmsCompact(-0.0))
        assertEquals("+50.0Ω", RfFormatters.formatOhmsCompact(50.0, signed = true))
        assertEquals("1.50kΩ", RfFormatters.formatOhmsCompact(1_500.0))
        assertEquals("-2.35kΩ", RfFormatters.formatOhmsCompact(-2_350.0, signed = true))
        assertEquals("12.50MΩ", RfFormatters.formatOhmsCompact(12_500_000.0))
        assertEquals("+12.50MΩ", RfFormatters.formatOhmsCompact(12_500_000.0, signed = true))
    }

    @Test
    fun `findMatchingCoaxVfPreset supports decimal comma locale input`() {
        val matched = findMatchingCoaxVfPreset("0,87")
        assertNotNull(matched)
        assertEquals("0.87", matched!!.vf)
        assertTrue(matched.shortName.contains("Hyperflex"))
    }

    private fun makeS11Point(freqHz: Long, u: Double, v: Double): S11Point {
        val mag = hypot(u, v)
        val rl = 20.0 * log10(mag.coerceAtLeast(1e-6))
        val swr = (1.0 + mag) / (1.0 - mag)
        val z = Complex(50.0, 0.0) * ((Complex.ONE + Complex(u, v)) / (Complex.ONE - Complex(u, v)))
        val r = abs(z.re)
        val x = z.im
        return S11Point(
            frequencyHz = freqHz,
            rawI = u,
            rawQ = v,
            rawMag = mag,
            rawPhaseDeg = 0.0,
            gamma = Complex(u, v),
            u = u,
            v = v,
            magRaw = mag,
            mag = mag,
            returnLossDb = rl,
            phaseDeg = Complex(u, v).argDeg(),
            swr = swr,
            r = r,
            x = x,
            zMag = hypot(r, x),
        )
    }
}
