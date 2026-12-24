package com.minivna.tiny.dsp

import com.minivna.tiny.protocol.RawSample
import com.minivna.tiny.protocol.RawScanBlock
import com.minivna.tiny.protocol.TinyProtocol
import java.util.Formatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

data class DspConfig(
    /**
     * Temperature and detector I/Q drift compensation is toggleable and OFF by default
     * for field stability until the user runs I/Q auto-calibration after warm-up.
     */
    val enableTempIqComp: Boolean = false,
    val tempRefC: Double = 40.0,
    val tempCorrection: Double = 0.011,
    val gainCorrection: Double = 1.0,
    val phaseCorrectionDeg: Double = 0.0,
    val ifPhaseCorrectionDegPerC: Double = 1.1,
    val peakSuppression: Boolean = true,
    val filterMode: FilterMode = FilterMode.NONE,
    val freqCorrection: Double = 1.0,
    val z0: Complex = Complex(50.0, 0.0),
    val maxLossDb: Double = -120.0,
)

data class SolStandards(
    val open: Complex = Complex(1.0, 0.0),
    val short: Complex = Complex(-1.0, 0.0),
    val load: Complex = Complex(0.0, 0.0),
)

data class S11ErrorTerms(
    val frequencyHz: Long = 0L,
    val e00: Complex,
    val e11: Complex,
    val deltaE: Complex,
)

data class S11RawStandards(
    val freqs: List<Long>,
    val m1: List<Complex>,
    val m2: List<Complex>,
    val m3: List<Complex>,
    val standards: SolStandards = SolStandards(),
)

data class S11CalSegment(
    val blockId: String? = null,
    val calTempC: Double,
    val startHz: Long,
    val stopHz: Long,
    val numSamples: Int,
    val points: List<S11ErrorTerms>,
    val rawStandards: S11RawStandards? = null,
    val source: String = "unknown",
)

data class S11BlockStandardInput(
    val blockId: String?,
    val open: RawScanBlock,
    val short: RawScanBlock,
    val load: RawScanBlock,
)

data class S11Calibration(
    val calTempC: Double,
    val startHz: Long,
    val stopHz: Long,
    val numSamples: Int,
    val points: List<S11ErrorTerms>,
    val rawStandards: S11RawStandards? = null,
    val source: String = "unknown",
    val segments: List<S11CalSegment> = emptyList(),
) {
    private val cachedOrderedSegments: List<S11CalSegment> by lazy {
        when {
            segments.isNotEmpty() -> segments
                .filter { (it.rawStandards != null && it.rawStandards.freqs.isNotEmpty()) || it.points.isNotEmpty() }
                .map { seg ->
                    if (seg.startHz <= seg.stopHz) seg else seg.copy(startHz = seg.stopHz, stopHz = seg.startHz)
                }
                .sortedBy { it.startHz }
            (rawStandards != null && rawStandards.freqs.isNotEmpty()) || points.isNotEmpty() -> {
                val lo = minOf(startHz, stopHz)
                val hi = maxOf(startHz, stopHz)
                listOf(
                    S11CalSegment(
                        blockId = null,
                        calTempC = calTempC,
                        startHz = lo,
                        stopHz = hi,
                        numSamples = numSamples,
                        points = points,
                        rawStandards = rawStandards,
                        source = source,
                    ),
                )
            }
            else -> emptyList()
        }
    }

    fun effectiveSegments(): List<S11CalSegment> = cachedOrderedSegments

    fun calibratedBlockIds(): List<String> = cachedOrderedSegments.mapNotNull { it.blockId }

    fun coversRange(startHz: Long, stopHz: Long): Boolean =
        CalibrationBlocks.coversRange(cachedOrderedSegments.map { it.startHz to it.stopHz }, startHz, stopHz)

    fun findSegmentForFrequency(freqHz: Long): S11CalSegment? =
        cachedOrderedSegments.firstOrNull { freqHz in it.startHz..it.stopHz }
}

data class S21ErrorTerms(
    val frequencyHz: Long,
    val eIso: Complex,
    val eThru: Complex,
)

data class S21CalSegment(
    val blockId: String? = null,
    val calTempC: Double,
    val startHz: Long,
    val stopHz: Long,
    val numSamples: Int,
    val points: List<S21ErrorTerms>,
    val source: String = "unknown",
)

data class S21BlockStandardInput(
    val blockId: String?,
    val topen: RawScanBlock,
    val loop: RawScanBlock,
)

data class S21Calibration(
    val calTempC: Double,
    val startHz: Long,
    val stopHz: Long,
    val numSamples: Int,
    val points: List<S21ErrorTerms>,
    val source: String = "unknown",
    val segments: List<S21CalSegment> = emptyList(),
) {
    private val cachedOrderedSegments: List<S21CalSegment> by lazy {
        when {
            segments.isNotEmpty() -> segments
                .filter { it.points.isNotEmpty() }
                .map { seg ->
                    if (seg.startHz <= seg.stopHz) seg else seg.copy(startHz = seg.stopHz, stopHz = seg.startHz)
                }
                .sortedBy { it.startHz }
            points.isNotEmpty() -> {
                val lo = minOf(startHz, stopHz)
                val hi = maxOf(startHz, stopHz)
                listOf(
                    S21CalSegment(
                        blockId = null,
                        calTempC = calTempC,
                        startHz = lo,
                        stopHz = hi,
                        numSamples = numSamples,
                        points = points,
                        source = source,
                    ),
                )
            }
            else -> emptyList()
        }
    }

    fun effectiveSegments(): List<S21CalSegment> = cachedOrderedSegments

    fun calibratedBlockIds(): List<String> = cachedOrderedSegments.mapNotNull { it.blockId }

    fun coversRange(startHz: Long, stopHz: Long): Boolean =
        CalibrationBlocks.coversRange(cachedOrderedSegments.map { it.startHz to it.stopHz }, startHz, stopHz)

    fun findSegmentForFrequency(freqHz: Long): S21CalSegment? =
        cachedOrderedSegments.firstOrNull { freqHz in it.startHz..it.stopHz }
}

data class S11Point(
    val frequencyHz: Long,
    val rawI: Double,
    val rawQ: Double,
    val rawMag: Double,
    val rawPhaseDeg: Double,
    val gamma: Complex,
    val u: Double,
    val v: Double,
    val magRaw: Double,
    val mag: Double,
    val returnLossDb: Double,
    val phaseDeg: Double,
    val swr: Double,
    val r: Double,
    val x: Double,
    val zMag: Double,
)

data class S11SweepResult(
    val calibrated: Boolean,
    val tempC: Double,
    val supplyV: Double?,
    val startHz: Long,
    val stopHz: Long,
    val samples: List<S11Point>,
)

data class S21Point(
    val frequencyHz: Long,
    val rawI: Double,
    val rawQ: Double,
    val rawMag: Double,
    val rawPhaseDeg: Double,
    val mag: Double,
    val transmissionLossDb: Double,
    val phaseDeg: Double,
    val r: Double,
    val x: Double,
    val zMag: Double,
)

data class S21SweepResult(
    val calibrated: Boolean,
    val tempC: Double,
    val supplyV: Double?,
    val startHz: Long,
    val stopHz: Long,
    val samples: List<S21Point>,
)

data class IqAutoCalResult(
    val gainCorrection: Double,
    val phaseCorrectionDeg: Double,
    val minDiffMagnitude: Double,
)

data class RlcPointAnalysis(
    val frequencyHz: Long,
    val rs: Double,
    val xs: Double,
    val zMag: Double,
    val lsH: Double?,
    val csF: Double?,
    val qComponent: Double?,
    val rp: Double?,
    val xp: Double?,
)

data class XCrossing(
    val frequencyHz: Double,
    val index: Int,
    val slope: String,
    val rOhm: Double,
)

data class PrimaryComponentValue(
    val label: String,
    val value: Double,
    val unit: String,
    val evalFreqHz: Long? = null,
)

data class ComponentResonanceAnalysis(
    val componentType: String,
    val primaryValue: PrimaryComponentValue,
    val srfHz: Double?,
    val parasiticCpF: Double?,
    val fCenterHz: Long,
    val minSwr: Double,
    val minRlDb: Double,
    val fLowHz: Double?,
    val fHighHz: Double?,
    val bwHz: Double?,
    val qResonator: Double?,
    val fSeriesHz: Double,
    val fParallelHz: Double?,
    val xCrossings: List<XCrossing>,
    val minAbsXFreqHz: Long,
    val parasiticEslH: Double? = null,
)

data class S21FilterAnalysis(
    val peakFreqHz: Long,
    val peakLossDb: Double,
    val fLowHz: Double?,
    val fHighHz: Double?,
    val bwHz: Double?,
    val fCenterHz: Double,
    val qFactor: Double?,
)

data class CableCrossing(
    val frequencyHz: Double,
    val returnLossDb: Double,
    val oneWayLossDb: Double,
)

data class CableAnalysisResult(
    val crossings: List<CableCrossing>,
    val deltaFHz: Double?,
    val firstPairDeltaFHz: Double?,
    val lengthM: Double?,
    val lengthFt: Double?,
    val computedVf: Double?,
)

data class ResonancePoint(
    val index: Int,
    val frequencyHz: Long,
    val swr: Double,
    val r: Double,
    val x: Double,
    val isZeroCrossing: Boolean,
)

data class AntennaCheckAnalysis(
    val startHz: Long,
    val stopHz: Long,
    val thresholdSwr: Double,
    val minSwr: Double,
    val minSwrFreqHz: Long,
    val minSwrIndex: Int,
    val worstSwr: Double,
    val worstSwrFreqHz: Long,
    val worstSwrIndex: Int,
    val swr2LowHz: Double?,
    val swr2HighHz: Double?,
    val swr2BwHz: Double?,
    val swr2ClampedLow: Boolean,
    val swr2ClampedHigh: Boolean,
    val bandCoveredFraction: Double,
    val isFullBandOk: Boolean,
    val hasAnyOk: Boolean,
)

/**
 * miniVNA Tiny DSP, calibration, and RF measurement analysis.
 */
object TinyDsp {
    const val SPEED_OF_LIGHT_MPS = 299792458.0
    const val METER_TO_FEET = 1.0 / 0.3048
    const val ADC_FULL_SCALE = 8388608.0 // 2^23 signed half-scale of Tiny 24-bit ADC

    /**
     * Average multiple identical-grid raw scan blocks (overscan averaging).
     */
    fun averageRawBlocks(blocks: List<RawScanBlock>): RawScanBlock {
        require(blocks.isNotEmpty()) { "Cannot average empty block list" }
        if (blocks.size == 1) return blocks[0]

        val n = blocks.size.toDouble()
        val first = blocks[0]
        val len = first.samples.size

        var tempSum = 0.0
        var tempCount = 0
        var supplySum = 0.0
        var supplyCount = 0
        for (b in blocks) {
            if (b.tempC.isFinite()) {
                tempSum += b.tempC
                tempCount++
            }
            val sup = b.supplyV
            if (sup != null && sup.isFinite()) {
                supplySum += sup
                supplyCount++
            }
        }

        val avgSamples = List(len) { k ->
            var p1 = 0.0
            var p2 = 0.0
            var p3 = 0.0
            var p4 = 0.0
            var iSum = 0.0
            var qSum = 0.0
            for (b in blocks) {
                val s = b.samples[k]
                p1 += s.p1
                p2 += s.p2
                p3 += s.p3
                p4 += s.p4
                iSum += s.i
                qSum += s.q
            }
            RawSample(
                frequencyHz = first.samples[k].frequencyHz,
                p1 = p1 / n,
                p2 = p2 / n,
                p3 = p3 / n,
                p4 = p4 / n,
                i = iSum / n,
                q = qSum / n,
            )
        }

        return first.copy(
            overscans = blocks.size,
            tempC = if (tempCount > 0) tempSum / tempCount else first.tempC,
            supplyV = if (supplyCount > 0) supplySum / supplyCount else first.supplyV,
            samples = avgSamples,
        )
    }

    /**
     * Apply moving average (ma4/ma10) or centered zero-phase FIR convolution to raw I/Q samples
     * without mutating the input list.
     */
    fun applyFirFilter(samples: List<RawSample>, filterMode: FilterMode = FilterMode.NONE): List<RawSample> {
        if (filterMode == FilterMode.NONE) return samples.toList()
        if (filterMode == FilterMode.MA4 || filterMode == FilterMode.MA10) {
            return applyMovingAverage(samples, filterMode)
        }
        val taps = filterMode.taps
        if (taps.size <= 1 || samples.size < taps.size) {
            return samples.toList()
        }
        val half = taps.size / 2
        val out = samples.toMutableList()
        for (idx in half until (samples.size - half)) {
            var iSum = 0.0
            var qSum = 0.0
            for (j in taps.indices) {
                val s = samples[idx - half + j]
                val w = taps[j]
                iSum += s.i * w
                qSum += s.q * w
            }
            out[idx] = samples[idx].copy(i = iSum, q = qSum)
        }
        return out
    }

    /**
     * Apply causal moving average filter to raw I/Q samples.
     */
    fun applyMovingAverage(samples: List<RawSample>, filterMode: FilterMode = FilterMode.NONE): List<RawSample> {
        val width = when (filterMode) {
            FilterMode.MA4 -> 4
            FilterMode.MA10 -> 10
            else -> 1
        }
        if (width <= 1 || samples.size < width) return samples.toList()

        return List(samples.size) { idx ->
            val start = max(0, idx - width + 1)
            val count = (idx - start + 1).toDouble()
            var iSum = 0.0
            var qSum = 0.0
            for (k in start..idx) {
                iSum += samples[k].i
                qSum += samples[k].q
            }
            samples[idx].copy(i = iSum / count, q = qSum / count)
        }
    }

    /**
     * Suppress oscillator switch-point spikes at 1.045 GHz and 1.525 GHz by replacing
     * the sample immediately after each crossing with the preceding sample's I/Q values.
     */
    fun suppressSwitchPoints(
        samples: List<RawSample>,
        switchPointsHz: List<Long> = TinyProtocol.SWITCH_POINTS_HZ,
    ): List<RawSample> {
        if (samples.size < 4) return samples.toList()
        val out = samples.toMutableList()
        for (fSw in switchPointsHz) {
            for (idx in 2 until (out.size - 1)) {
                val prev = out[idx - 1]
                val curr = out[idx]
                if (prev.frequencyHz <= fSw && curr.frequencyHz > fSw) {
                    out[idx] = prev.copy(frequencyHz = curr.frequencyHz)
                    break
                }
            }
        }
        return out
    }

    fun preprocessRawSamples(samples: List<RawSample>, cfg: DspConfig = DspConfig()): List<RawSample> {
        if (cfg.filterMode == FilterMode.NONE) {
            return if (cfg.peakSuppression) suppressSwitchPoints(samples) else samples.toList()
        }
        val filtered = applyFirFilter(samples, cfg.filterMode)
        return if (cfg.peakSuppression) suppressSwitchPoints(filtered) else filtered
    }

    /**
     * Temperature and detector I/Q gain/phase imbalance compensation.
     */
    fun applyTempAndIqCompensation(
        i: Double,
        q: Double,
        tempC: Double,
        cfg: DspConfig = DspConfig(),
    ): Complex {
        if (!cfg.enableTempIqComp) {
            return Complex(i, q)
        }
        val rad = cfg.phaseCorrectionDeg * PI / 180.0
        val cosP = cos(rad)
        val sinP = sin(rad)
        return applyTempAndIqCompensationPrecomputed(i, q, tempC, cfg, cosP, sinP)
    }

    private fun applyTempAndIqCompensationPrecomputed(
        i: Double,
        q: Double,
        tempC: Double,
        cfg: DspConfig,
        cosP: Double,
        sinP: Double,
    ): Complex {
        if (!cfg.enableTempIqComp) {
            return Complex(i, q)
        }
        val t = if (tempC.isFinite()) tempC else cfg.tempRefC
        val tcf = 1.0 - (cfg.tempRefC - t) * cfg.tempCorrection
        val iTemp = i * tcf
        val qTemp = q * tcf
        val denom = if (abs(cosP) < 1e-12) 1e-12 else cosP
        val qCorr = (qTemp * cfg.gainCorrection - iTemp * sinP) / denom
        return Complex(iTemp, qCorr)
    }

    fun applyTempAndIqCompensation(
        sample: RawSample,
        tempC: Double,
        cfg: DspConfig = DspConfig(),
    ): Complex = applyTempAndIqCompensation(sample.i, sample.q, tempC, cfg)

    /**
     * Solve 3-term S11 error box (e00, e11, deltaE) for one frequency point.
     */
    fun solveS11ErrorTerms(
        m1: Complex,
        m2: Complex,
        m3: Complex,
        standards: SolStandards = SolStandards(),
    ): S11ErrorTerms {
        val a1 = standards.open
        val a2 = standards.short
        val a3 = standards.load

        val a2m2MinusA1m1 = (a2 * m2) - (a1 * m1)
        val a3m3MinusA1m1 = (a3 * m3) - (a1 * m1)

        val p1 = a2m2MinusA1m1 * (m1 - m3)
        val p2 = a3m3MinusA1m1 * (m2 - m1)
        val p3 = a2m2MinusA1m1 * (a3 - a1)
        val p4 = a3m3MinusA1m1 * (a2 - a1)

        val deltaE = (p1 + p2) / (p3 - p4)
        val e11 = ((m2 - m1) + ((a2 - a1) * deltaE)) / a2m2MinusA1m1
        val e00 = (m1 - ((a1 * m1) * e11)) + (a1 * deltaE)
        return S11ErrorTerms(e00 = e00, e11 = e11, deltaE = deltaE)
    }

    private fun interpolateRawSamplesToFrequencies(
        src: List<RawSample>,
        targetFreqs: List<Long>,
    ): List<RawSample> {
        if (src.isEmpty() || targetFreqs.isEmpty()) return emptyList()
        if (src.size == targetFreqs.size &&
            src.first().frequencyHz == targetFreqs.first() &&
            src.last().frequencyHz == targetFreqs.last()
        ) {
            return src
        }
        val out = ArrayList<RawSample>(targetFreqs.size)
        var j = 0
        for (f in targetFreqs) {
            while (j < src.size - 2 && src[j + 1].frequencyHz < f) {
                j++
            }
            val s1 = src[j]
            val s2 = src[min(j + 1, src.size - 1)]
            when {
                s1.frequencyHz == s2.frequencyHz || f <= s1.frequencyHz ->
                    out.add(s1.copy(frequencyHz = f))

                f >= s2.frequencyHz ->
                    out.add(s2.copy(frequencyHz = f))

                else -> {
                    val t = (f - s1.frequencyHz).toDouble() / (s2.frequencyHz - s1.frequencyHz).toDouble()
                    out.add(
                        RawSample(
                            frequencyHz = f,
                            p1 = s1.p1 + t * (s2.p1 - s1.p1),
                            p2 = s1.p2 + t * (s2.p2 - s1.p2),
                            p3 = s1.p3 + t * (s2.p3 - s1.p3),
                            p4 = s1.p4 + t * (s2.p4 - s1.p4),
                            i = s1.i + t * (s2.i - s1.i),
                            q = s1.q + t * (s2.q - s1.q),
                        ),
                    )
                }
            }
        }
        return out
    }

    private fun meanFinite(values: List<Double>, fallback: Double = 40.0): Double {
        var sum = 0.0
        var count = 0
        for (v in values) {
            if (v.isFinite()) {
                sum += v
                count++
            }
        }
        return if (count == 0) fallback else sum / count
    }

    private fun ensureAscendingByFreq(samples: List<RawSample>): List<RawSample> {
        for (i in 1 until samples.size) {
            if (samples[i].frequencyHz < samples[i - 1].frequencyHz) {
                return samples.sortedBy { it.frequencyHz }
            }
        }
        return samples
    }

    /**
     * Build S11 SOL calibration table from Open, Short, Load raw scan blocks.
     */
    fun buildS11CalibrationPoints(
        openBlock: RawScanBlock,
        shortBlock: RawScanBlock,
        loadBlock: RawScanBlock,
        cfg: DspConfig = DspConfig(),
        standards: SolStandards = SolStandards(),
    ): S11Calibration {
        val calTempC = meanFinite(listOf(openBlock.tempC, shortBlock.tempC, loadBlock.tempC), cfg.tempRefC)
        val openProc = preprocessRawSamples(ensureAscendingByFreq(openBlock.samples), cfg)
        val freqs = openProc.map { it.frequencyHz }
        val shortProc = interpolateRawSamplesToFrequencies(preprocessRawSamples(ensureAscendingByFreq(shortBlock.samples), cfg), freqs)
        val loadProc = interpolateRawSamplesToFrequencies(preprocessRawSamples(ensureAscendingByFreq(loadBlock.samples), cfg), freqs)

        val points = ArrayList<S11ErrorTerms>(freqs.size)
        val m1List = ArrayList<Complex>(freqs.size)
        val m2List = ArrayList<Complex>(freqs.size)
        val m3List = ArrayList<Complex>(freqs.size)
        for (idx in freqs.indices) {
            val m1 = applyTempAndIqCompensation(openProc[idx], calTempC, cfg)
            val m2 = applyTempAndIqCompensation(shortProc[idx], calTempC, cfg)
            val m3 = applyTempAndIqCompensation(loadProc[idx], calTempC, cfg)
            m1List.add(m1)
            m2List.add(m2)
            m3List.add(m3)
            val terms = solveS11ErrorTerms(m1, m2, m3, standards)
            points.add(terms.copy(frequencyHz = freqs[idx]))
        }

        val source = if (openBlock.source == "usb" && shortBlock.source == "usb" && loadBlock.source == "usb") {
            "usb"
        } else {
            openBlock.source
        }

        return S11Calibration(
            calTempC = calTempC,
            startHz = freqs.firstOrNull() ?: openBlock.startHz,
            stopHz = freqs.lastOrNull() ?: openBlock.stopHz,
            numSamples = freqs.size,
            points = points,
            rawStandards = S11RawStandards(
                freqs = freqs,
                m1 = m1List,
                m2 = m2List,
                m3 = m3List,
                standards = standards,
            ),
            source = source,
        )
    }

    /**
     * Build S21 Thru-Isolation calibration table from Open (isolation) and Loop (thru) raw blocks.
     */
    fun buildS21CalibrationPoints(
        openBlock: RawScanBlock,
        loopBlock: RawScanBlock,
        cfg: DspConfig = DspConfig(),
    ): S21Calibration {
        val calTempC = meanFinite(listOf(openBlock.tempC, loopBlock.tempC), cfg.tempRefC)
        val openProc = preprocessRawSamples(ensureAscendingByFreq(openBlock.samples), cfg)
        val freqs = openProc.map { it.frequencyHz }
        val loopProc = interpolateRawSamplesToFrequencies(preprocessRawSamples(ensureAscendingByFreq(loopBlock.samples), cfg), freqs)

        val points = List(freqs.size) { idx ->
            val mOpen = applyTempAndIqCompensation(openProc[idx], calTempC, cfg)
            val mLoop = applyTempAndIqCompensation(loopProc[idx], calTempC, cfg)
            S21ErrorTerms(
                frequencyHz = freqs[idx],
                eIso = mOpen,
                eThru = mLoop - mOpen,
            )
        }

        val source = if (openBlock.source == "usb" && loopBlock.source == "usb") "usb" else openBlock.source

        return S21Calibration(
            calTempC = calTempC,
            startHz = freqs.firstOrNull() ?: openBlock.startHz,
            stopHz = freqs.lastOrNull() ?: openBlock.stopHz,
            numSamples = freqs.size,
            points = points,
            source = source,
        )
    }

    /**
     * Build a segmented S11 SOL calibration from independent calibration blocks.
     * Each block is filtered and switch-point-suppressed independently so FIR/MA taps never
     * cross step-size boundaries.
     */
    fun buildS11CalibrationFromBlocks(
        blockInputs: List<S11BlockStandardInput>,
        cfg: DspConfig = DspConfig(),
        standards: SolStandards = SolStandards(),
    ): S11Calibration? {
        if (blockInputs.isEmpty()) return null
        val segments = blockInputs.map { input ->
            val cal = buildS11CalibrationPoints(input.open, input.short, input.load, cfg, standards)
            S11CalSegment(
                blockId = input.blockId,
                calTempC = cal.calTempC,
                startHz = cal.startHz,
                stopHz = cal.stopHz,
                numSamples = cal.numSamples,
                points = cal.points,
                rawStandards = cal.rawStandards,
                source = cal.source,
            )
        }.sortedBy { it.startHz }

        val mergedPoints = ArrayList<S11ErrorTerms>(segments.sumOf { it.points.size })
        var lastFreqHz = Long.MIN_VALUE
        for (seg in segments) {
            for (pt in seg.points) {
                if (pt.frequencyHz > lastFreqHz) {
                    mergedPoints.add(pt)
                    lastFreqHz = pt.frequencyHz
                }
            }
        }

        val source = if (segments.all { it.source == "usb" }) "usb" else segments.first().source
        return S11Calibration(
            calTempC = meanFinite(segments.map { it.calTempC }, cfg.tempRefC),
            startHz = segments.first().startHz,
            stopHz = segments.last().stopHz,
            numSamples = segments.sumOf { it.numSamples },
            points = mergedPoints,
            rawStandards = null,
            source = source,
            segments = segments,
        )
    }

    /**
     * Build a segmented S21 Thru-Isolation calibration from independent calibration blocks.
     * Each block is filtered and switch-point-suppressed independently so FIR/MA taps never
     * cross step-size boundaries.
     */
    fun buildS21CalibrationFromBlocks(
        blockInputs: List<S21BlockStandardInput>,
        cfg: DspConfig = DspConfig(),
    ): S21Calibration? {
        if (blockInputs.isEmpty()) return null
        val segments = blockInputs.map { input ->
            val cal = buildS21CalibrationPoints(input.topen, input.loop, cfg)
            S21CalSegment(
                blockId = input.blockId,
                calTempC = cal.calTempC,
                startHz = cal.startHz,
                stopHz = cal.stopHz,
                numSamples = cal.numSamples,
                points = cal.points,
                source = cal.source,
            )
        }.sortedBy { it.startHz }

        val mergedPoints = ArrayList<S21ErrorTerms>(segments.sumOf { it.points.size })
        var lastFreqHz = Long.MIN_VALUE
        for (seg in segments) {
            for (pt in seg.points) {
                if (pt.frequencyHz > lastFreqHz) {
                    mergedPoints.add(pt)
                    lastFreqHz = pt.frequencyHz
                }
            }
        }

        val source = if (segments.all { it.source == "usb" }) "usb" else segments.first().source
        return S21Calibration(
            calTempC = meanFinite(segments.map { it.calTempC }, cfg.tempRefC),
            startHz = segments.first().startHz,
            stopHz = segments.last().stopHz,
            numSamples = segments.sumOf { it.numSamples },
            points = mergedPoints,
            source = source,
            segments = segments,
        )
    }

    fun interpolateS11CalibrationPoint(calPoints: List<S11ErrorTerms>, freqHz: Long): S11ErrorTerms? {
        val n = calPoints.size
        if (n == 0) return null
        if (n == 1 || freqHz <= calPoints[0].frequencyHz) return calPoints[0]
        if (freqHz >= calPoints[n - 1].frequencyHz) return calPoints[n - 1]

        var lo = 0
        var hi = n - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (calPoints[mid].frequencyHz <= freqHz) lo = mid else hi = mid
        }
        val p1 = calPoints[lo]
        val p2 = calPoints[hi]
        val span = (p2.frequencyHz - p1.frequencyHz).toDouble()
        val t = if (span > 0.0) (freqHz - p1.frequencyHz).toDouble() / span else 0.0
        return S11ErrorTerms(
            frequencyHz = freqHz,
            e00 = Complex.lerp(p1.e00, p2.e00, t),
            e11 = Complex.lerp(p1.e11, p2.e11, t),
            deltaE = Complex.lerp(p1.deltaE, p2.deltaE, t),
        )
    }

    fun interpolateS21CalibrationPoint(calPoints: List<S21ErrorTerms>, freqHz: Long): S21ErrorTerms? {
        val n = calPoints.size
        if (n == 0) return null
        if (n == 1 || freqHz <= calPoints[0].frequencyHz) return calPoints[0]
        if (freqHz >= calPoints[n - 1].frequencyHz) return calPoints[n - 1]

        var lo = 0
        var hi = n - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (calPoints[mid].frequencyHz <= freqHz) lo = mid else hi = mid
        }
        val p1 = calPoints[lo]
        val p2 = calPoints[hi]
        val span = (p2.frequencyHz - p1.frequencyHz).toDouble()
        val t = if (span > 0.0) (freqHz - p1.frequencyHz).toDouble() / span else 0.0
        return S21ErrorTerms(
            frequencyHz = freqHz,
            eIso = Complex.lerp(p1.eIso, p2.eIso, t),
            eThru = Complex.lerp(p1.eThru, p2.eThru, t),
        )
    }

    /**
     * Single-grid raw-standard interpolation: linearly interpolate Open/Short/Load complex
     * measurements onto [freqHz] first, then solve the 3-term S11 error box directly.
     */
    fun interpolateAndSolveS11RawStandards(
        rawStandards: S11RawStandards,
        freqHz: Long,
    ): S11ErrorTerms? {
        val freqs = rawStandards.freqs
        val n = freqs.size
        if (n == 0) return null
        if (n == 1 || freqHz <= freqs[0]) {
            return solveS11ErrorTerms(rawStandards.m1[0], rawStandards.m2[0], rawStandards.m3[0], rawStandards.standards)
        }
        if (freqHz >= freqs[n - 1]) {
            return solveS11ErrorTerms(
                rawStandards.m1[n - 1],
                rawStandards.m2[n - 1],
                rawStandards.m3[n - 1],
                rawStandards.standards,
            )
        }
        var lo = 0
        var hi = n - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (freqs[mid] <= freqHz) lo = mid else hi = mid
        }
        val span = (freqs[hi] - freqs[lo]).toDouble()
        val t = if (span > 0.0) (freqHz - freqs[lo]).toDouble() / span else 0.0
        return solveS11ErrorTerms(
            m1 = Complex.lerp(rawStandards.m1[lo], rawStandards.m1[hi], t),
            m2 = Complex.lerp(rawStandards.m2[lo], rawStandards.m2[hi], t),
            m3 = Complex.lerp(rawStandards.m3[lo], rawStandards.m3[hi], t),
            standards = rawStandards.standards,
        )
    }

    /**
     * Compute calibrated (and raw fallback) S11 reflection metrics for every sweep point.
     */
    fun computeS11Sweep(
        rawBlock: RawScanBlock,
        s11Cal: S11Calibration? = null,
        cfg: DspConfig = DspConfig(),
    ): S11SweepResult {
        val measTempC = if (rawBlock.tempC.isFinite()) rawBlock.tempC else cfg.tempRefC
        val proc = preprocessRawSamples(rawBlock.samples, cfg)
        val z0 = cfg.z0
        val sweepMinHz = proc.minOfOrNull { it.frequencyHz } ?: rawBlock.startHz
        val sweepMaxHz = proc.maxOfOrNull { it.frequencyHz } ?: rawBlock.stopHz
        val orderedSegments = s11Cal?.effectiveSegments().orEmpty()
        var calibrated = s11Cal != null && proc.isNotEmpty() && orderedSegments.isNotEmpty() && s11Cal.coversRange(sweepMinHz, sweepMaxHz)
        val rad = cfg.phaseCorrectionDeg * PI / 180.0
        val cosP = cos(rad)
        val sinP = sin(rad)
        var segIdx = 0

        fun findS11SegmentFast(freqHz: Long): S11CalSegment? {
            if (orderedSegments.isEmpty()) return null
            if (segIdx in orderedSegments.indices && freqHz in orderedSegments[segIdx].startHz..orderedSegments[segIdx].stopHz) {
                return orderedSegments[segIdx]
            }
            var idx = segIdx + 1
            while (idx < orderedSegments.size) {
                val seg = orderedSegments[idx]
                if (freqHz in seg.startHz..seg.stopHz) {
                    segIdx = idx
                    return seg
                }
                if (freqHz < seg.startHz) break
                idx++
            }
            for (i in orderedSegments.indices) {
                val seg = orderedSegments[i]
                if (freqHz in seg.startHz..seg.stopHz) {
                    segIdx = i
                    return seg
                }
            }
            return null
        }

        // Uncalibrated reference: 95th percentile of raw |I+jQ| so single glitch spikes do not crush proxy SWR
        var uncalRefMag = 1.0
        if (!calibrated && proc.isNotEmpty()) {
            val mags = DoubleArray(proc.size) { hypot(proc[it].i, proc[it].q) }
            mags.sort()
            val p95 = mags[min(mags.size - 1, floor(0.95 * (mags.size - 1)).toInt())]
            uncalRefMag = if (p95 > 0.0) p95 else 1.0
        }

        val samples = proc.map { rawSample ->
            val mDut = applyTempAndIqCompensationPrecomputed(rawSample.i, rawSample.q, measTempC, cfg, cosP, sinP)
            val rawMag = hypot(rawSample.i, rawSample.q)
            val rawPhaseDeg = atan2(rawSample.q, rawSample.i) * 180.0 / PI

            val seg = if (calibrated) findS11SegmentFast(rawSample.frequencyHz) else null
            val calPt = seg?.let { s ->
                if (s.rawStandards != null && s.rawStandards.freqs.isNotEmpty()) {
                    interpolateAndSolveS11RawStandards(s.rawStandards, rawSample.frequencyHz)
                } else {
                    interpolateS11CalibrationPoint(s.points, rawSample.frequencyHz)
                }
            }
            if (calibrated && seg != null && calPt != null) {
                val segIfPhaseOffsetDeg = if (cfg.enableTempIqComp) {
                    (seg.calTempC - measTempC) * cfg.ifPhaseCorrectionDegPerC
                } else {
                    0.0
                }
                val gamma = (mDut - calPt.e00) / ((mDut * calPt.e11) - calPt.deltaE)
                val magRaw = gamma.abs()
                val mag = min(magRaw, 1.0)
                val returnLossDb = max(20.0 * log10(max(mag, 1e-6)), cfg.maxLossDb)
                val phaseDeg = wrapPhase180(gamma.argDeg() + segIfPhaseOffsetDeg)
                val swr = if (mag >= 0.998) 999.9 else min((1.0 + mag) / (1.0 - mag), 999.9)
                val gammaCorr = Complex.fromPolar(mag, phaseDeg * PI / 180.0)
                val z = z0 * ((Complex.ONE + gammaCorr) / (Complex.ONE - gammaCorr))
                val r = max(z.re, 0.0)
                val x = z.im
                val zMag = hypot(r, x)
                S11Point(
                    frequencyHz = rawSample.frequencyHz,
                    rawI = rawSample.i,
                    rawQ = rawSample.q,
                    rawMag = rawMag,
                    rawPhaseDeg = rawPhaseDeg,
                    gamma = gammaCorr,
                    u = gammaCorr.re,
                    v = gammaCorr.im,
                    magRaw = magRaw,
                    mag = mag,
                    returnLossDb = returnLossDb,
                    phaseDeg = phaseDeg,
                    swr = swr,
                    r = r,
                    x = x,
                    zMag = zMag,
                )
            } else {
                calibrated = false
                val normMag = min((rawMag / uncalRefMag) * 0.85, 0.90)
                val returnLossDb = max(20.0 * log10(max(rawMag, 1e-6) / ADC_FULL_SCALE), cfg.maxLossDb)
                val phaseDeg = wrapPhase180(rawPhaseDeg)
                val swr = (1.0 + normMag) / (1.0 - normMag)
                val gammaCorr = Complex.fromPolar(normMag, phaseDeg * PI / 180.0)
                val z = z0 * ((Complex.ONE + gammaCorr) / (Complex.ONE - gammaCorr))
                val r = max(z.re, 0.0)
                val x = z.im
                val zMag = hypot(r, x)
                S11Point(
                    frequencyHz = rawSample.frequencyHz,
                    rawI = rawSample.i,
                    rawQ = rawSample.q,
                    rawMag = rawMag,
                    rawPhaseDeg = rawPhaseDeg,
                    gamma = gammaCorr,
                    u = gammaCorr.re,
                    v = gammaCorr.im,
                    magRaw = normMag,
                    mag = normMag,
                    returnLossDb = returnLossDb,
                    phaseDeg = phaseDeg,
                    swr = swr,
                    r = r,
                    x = x,
                    zMag = zMag,
                )
            }
        }

        return S11SweepResult(
            calibrated = calibrated,
            tempC = measTempC,
            supplyV = rawBlock.supplyV,
            startHz = proc.firstOrNull()?.frequencyHz ?: rawBlock.startHz,
            stopHz = proc.lastOrNull()?.frequencyHz ?: rawBlock.stopHz,
            samples = samples,
        )
    }

    /**
     * Compute calibrated (and raw fallback) S21 transmission metrics for every sweep point.
     */
    fun computeS21Sweep(
        rawBlock: RawScanBlock,
        s21Cal: S21Calibration? = null,
        cfg: DspConfig = DspConfig(),
    ): S21SweepResult {
        val measTempC = if (rawBlock.tempC.isFinite()) rawBlock.tempC else cfg.tempRefC
        val proc = preprocessRawSamples(rawBlock.samples, cfg)
        val z0 = cfg.z0
        val sweepMinHz = proc.minOfOrNull { it.frequencyHz } ?: rawBlock.startHz
        val sweepMaxHz = proc.maxOfOrNull { it.frequencyHz } ?: rawBlock.stopHz
        val orderedSegments = s21Cal?.effectiveSegments().orEmpty()
        var calibrated = s21Cal != null && proc.isNotEmpty() && orderedSegments.isNotEmpty() && s21Cal.coversRange(sweepMinHz, sweepMaxHz)
        val rad = cfg.phaseCorrectionDeg * PI / 180.0
        val cosP = cos(rad)
        val sinP = sin(rad)
        var segIdx = 0

        fun findS21SegmentFast(freqHz: Long): S21CalSegment? {
            if (orderedSegments.isEmpty()) return null
            if (segIdx in orderedSegments.indices && freqHz in orderedSegments[segIdx].startHz..orderedSegments[segIdx].stopHz) {
                return orderedSegments[segIdx]
            }
            var idx = segIdx + 1
            while (idx < orderedSegments.size) {
                val seg = orderedSegments[idx]
                if (freqHz in seg.startHz..seg.stopHz) {
                    segIdx = idx
                    return seg
                }
                if (freqHz < seg.startHz) break
                idx++
            }
            for (i in orderedSegments.indices) {
                val seg = orderedSegments[i]
                if (freqHz in seg.startHz..seg.stopHz) {
                    segIdx = i
                    return seg
                }
            }
            return null
        }

        val samples = proc.map { rawSample ->
            val mDut = applyTempAndIqCompensationPrecomputed(rawSample.i, rawSample.q, measTempC, cfg, cosP, sinP)
            val rawMag = hypot(rawSample.i, rawSample.q)
            val rawPhaseDeg = atan2(rawSample.q, rawSample.i) * 180.0 / PI

            val seg = if (calibrated) findS21SegmentFast(rawSample.frequencyHz) else null
            val calPt = seg?.let { interpolateS21CalibrationPoint(it.points, rawSample.frequencyHz) }
            if (calibrated && seg != null && calPt != null) {
                val segIfPhaseOffsetDeg = if (cfg.enableTempIqComp) {
                    (seg.calTempC - measTempC) * cfg.ifPhaseCorrectionDegPerC
                } else {
                    0.0
                }
                val s21 = (mDut - calPt.eIso) / calPt.eThru
                val mag = s21.abs()
                val transmissionLossDb = max(20.0 * log10(max(mag, 1e-6)), cfg.maxLossDb)
                val phaseDeg = wrapPhase180(s21.argDeg() + segIfPhaseOffsetDeg)
                val s21Corr = Complex.fromPolar(mag, phaseDeg * PI / 180.0)
                var r = Double.NaN
                var x = Double.NaN
                var zMag = Double.NaN
                if (mag > 1e-6) {
                    val z = z0.scale(2.0) * ((Complex.ONE - s21Corr) / s21Corr)
                    if (z.re.isFinite() && z.im.isFinite()) {
                        r = z.re
                        x = z.im
                        zMag = hypot(r, x)
                    }
                }
                S21Point(
                    frequencyHz = rawSample.frequencyHz,
                    rawI = rawSample.i,
                    rawQ = rawSample.q,
                    rawMag = rawMag,
                    rawPhaseDeg = rawPhaseDeg,
                    mag = mag,
                    transmissionLossDb = transmissionLossDb,
                    phaseDeg = phaseDeg,
                    r = r,
                    x = x,
                    zMag = zMag,
                )
            } else {
                calibrated = false
                val mag = max(rawMag / ADC_FULL_SCALE, 1e-6)
                val transmissionLossDb = max(20.0 * log10(mag), cfg.maxLossDb)
                S21Point(
                    frequencyHz = rawSample.frequencyHz,
                    rawI = rawSample.i,
                    rawQ = rawSample.q,
                    rawMag = rawMag,
                    rawPhaseDeg = rawPhaseDeg,
                    mag = mag,
                    transmissionLossDb = transmissionLossDb,
                    phaseDeg = wrapPhase180(rawPhaseDeg),
                    r = Double.NaN,
                    x = Double.NaN,
                    zMag = Double.NaN,
                )
            }
        }

        return S21SweepResult(
            calibrated = calibrated,
            tempC = measTempC,
            supplyV = rawBlock.supplyV,
            startHz = proc.firstOrNull()?.frequencyHz ?: rawBlock.startHz,
            stopHz = proc.lastOrNull()?.frequencyHz ?: rawBlock.stopHz,
            samples = samples,
        )
    }

    /**
     * Detector I/Q gain and phase auto-calibration.
     * Expects a 100-200 MHz reflection sweep on an open ~1.5 m RG-58 coax plus raw SOL cal blocks.
     */
    fun runIqAutoCalibration(
        autoCalRawBlock: RawScanBlock,
        openBlock: RawScanBlock,
        shortBlock: RawScanBlock,
        loadBlock: RawScanBlock,
        baseCfg: DspConfig = DspConfig(),
        standards: SolStandards = SolStandards(),
    ): IqAutoCalResult {
        val dutProc = preprocessRawSamples(ensureAscendingByFreq(autoCalRawBlock.samples), baseCfg)
        val n = dutProc.size
        require(n > 0) { "I/Q auto-calibration scan has no samples" }
        require(openBlock.samples.isNotEmpty() && shortBlock.samples.isNotEmpty() && loadBlock.samples.isNotEmpty()) {
            "S11 SOL calibration blocks must be non-empty for I/Q auto-calibration"
        }
        val freqs = dutProc.map { it.frequencyHz }

        val openProc = interpolateRawSamplesToFrequencies(preprocessRawSamples(ensureAscendingByFreq(openBlock.samples), baseCfg), freqs)
        val shortProc = interpolateRawSamplesToFrequencies(preprocessRawSamples(ensureAscendingByFreq(shortBlock.samples), baseCfg), freqs)
        val loadProc = interpolateRawSamplesToFrequencies(preprocessRawSamples(ensureAscendingByFreq(loadBlock.samples), baseCfg), freqs)
        require(openProc.size == n && shortProc.size == n && loadProc.size == n) {
            "Interpolated SOL standard lengths do not match auto-cal scan"
        }

        val calTempC = meanFinite(listOf(openBlock.tempC, shortBlock.tempC, loadBlock.tempC), baseCfg.tempRefC)
        val measTempC = if (autoCalRawBlock.tempC.isFinite()) autoCalRawBlock.tempC else baseCfg.tempRefC
        val tcfCal = 1.0 - (baseCfg.tempRefC - calTempC) * baseCfg.tempCorrection
        val tcfDut = 1.0 - (baseCfg.tempRefC - measTempC) * baseCfg.tempCorrection

        val oI = DoubleArray(n)
        val oQ = DoubleArray(n)
        val sI = DoubleArray(n)
        val sQ = DoubleArray(n)
        val lI = DoubleArray(n)
        val lQ = DoubleArray(n)
        val dI = DoubleArray(n)
        val dQ = DoubleArray(n)

        for (k in 0 until n) {
            oI[k] = openProc[k].i * tcfCal
            oQ[k] = openProc[k].q * tcfCal
            sI[k] = shortProc[k].i * tcfCal
            sQ[k] = shortProc[k].q * tcfCal
            lI[k] = loadProc[k].i * tcfCal
            lQ[k] = loadProc[k].q * tcfCal
            dI[k] = dutProc[k].i * tcfDut
            dQ[k] = dutProc[k].q * tcfDut
        }

        val a1r = standards.open.re
        val a1i = standards.open.im
        val a2r = standards.short.re
        val a2i = standards.short.im
        val a3r = standards.load.re
        val a3i = standards.load.im
        val d31r = a3r - a1r
        val d31i = a3i - a1i
        val d21r = a2r - a1r
        val d21i = a2i - a1i

        var bestGain = baseCfg.gainCorrection
        var bestPhase = baseCfg.phaseCorrectionDeg
        var bestDiff = Double.POSITIVE_INFINITY

        var phase = -20.0
        while (phase <= 20.0001) {
            val rad = phase * PI / 180.0
            val sinP = sin(rad)
            val invCosP = 1.0 / cos(rad)

            var gain = 0.5
            while (gain <= 2.0001) {
                var minMag = Double.POSITIVE_INFINITY
                var maxMag = 0.0
                var validCount = 0

                for (k in 0 until n) {
                    val m1r = oI[k]
                    val m1i = (oQ[k] * gain - m1r * sinP) * invCosP
                    val m2r = sI[k]
                    val m2i = (sQ[k] * gain - m2r * sinP) * invCosP
                    val m3r = lI[k]
                    val m3i = (lQ[k] * gain - m3r * sinP) * invCosP
                    val mdr = dI[k]
                    val mdi = (dQ[k] * gain - mdr * sinP) * invCosP

                    val u1r = a2r * m2r - a2i * m2i - (a1r * m1r - a1i * m1i)
                    val u1i = a2r * m2i + a2i * m2r - (a1r * m1i + a1i * m1r)
                    val u2r = a3r * m3r - a3i * m3i - (a1r * m1r - a1i * m1i)
                    val u2i = a3r * m3i + a3i * m3r - (a1r * m1i + a1i * m1r)

                    val d13r = m1r - m3r
                    val d13i = m1i - m3i
                    val d21mr = m2r - m1r
                    val d21mi = m2i - m1i

                    val numDr = u1r * d13r - u1i * d13i + (u2r * d21mr - u2i * d21mi)
                    val numDi = u1r * d13i + u1i * d13r + (u2r * d21mi + u2i * d21mr)
                    val denDr = u1r * d31r - u1i * d31i - (u2r * d21r - u2i * d21i)
                    val denDi = u1r * d31i + u1i * d31r - (u2r * d21i + u2i * d21r)

                    val denD2 = denDr * denDr + denDi * denDi
                    if (denD2 < 1e-24) continue
                    val dEr = (numDr * denDr + numDi * denDi) / denD2
                    val dEi = (numDi * denDr - numDr * denDi) / denD2

                    val num11r = d21mr + (d21r * dEr - d21i * dEi)
                    val num11i = d21mi + (d21r * dEi + d21i * dEr)
                    val u1D2 = u1r * u1r + u1i * u1i
                    if (u1D2 < 1e-24) continue
                    val e11r = (num11r * u1r + num11i * u1i) / u1D2
                    val e11i = (num11i * u1r - num11r * u1i) / u1D2

                    val a1m1r = a1r * m1r - a1i * m1i
                    val a1m1i = a1r * m1i + a1i * m1r
                    val t1r = a1m1r * e11r - a1m1i * e11i
                    val t1i = a1m1r * e11i + a1m1i * e11r
                    val t2r = a1r * dEr - a1i * dEi
                    val t2i = a1r * dEi + a1i * dEr
                    val e00r = m1r - t1r + t2r
                    val e00i = m1i - t1i + t2i

                    val grNumR = mdr - e00r
                    val grNumI = mdi - e00i
                    val grDenR = mdr * e11r - mdi * e11i - dEr
                    val grDenI = mdr * e11i + mdi * e11r - dEi
                    val grDen2 = grDenR * grDenR + grDenI * grDenI
                    if (grDen2 < 1e-24) continue
                    val gr = (grNumR * grDenR + grNumI * grDenI) / grDen2
                    val gi = (grNumI * grDenR - grNumR * grDenI) / grDen2
                    val mag = hypot(gr, gi)
                    if (!mag.isFinite()) continue
                    validCount++

                    if (mag < minMag) minMag = mag
                    if (mag > maxMag) maxMag = mag
                }

                val diff = maxMag - minMag
                if (validCount > 0 && diff.isFinite() && diff < bestDiff) {
                    bestDiff = diff
                    bestGain = String.format(Locale.US, "%.4f", gain).toDouble()
                    bestPhase = String.format(Locale.US, "%.2f", phase).toDouble()
                }
                gain += 0.03
            }
            phase += 0.2
        }

        if (!bestDiff.isFinite()) {
            throw IllegalStateException("I/Q auto-calibration could not converge (degenerate standards or scan)")
        }

        return IqAutoCalResult(
            gainCorrection = bestGain,
            phaseCorrectionDeg = bestPhase,
            minDiffMagnitude = bestDiff,
        )
    }

    /**
     * Single-point series and parallel RLC equivalent circuit extraction from complex impedance.
     */
    fun analyzeRlcAtPoint(sample: S11Point): RlcPointAnalysis {
        val omega = 2.0 * PI * sample.frequencyHz.toDouble()
        val rs = sample.r
        val xs = sample.x
        val zMag = sample.zMag
        val lsH = if (omega > 0.0 && xs > 1e-9) xs / omega else null
        val csF = if (omega > 0.0 && xs < -1e-9) -1.0 / (omega * xs) else null
        val qComponent = if (rs > 1e-6) abs(xs) / rs else null
        val rp = if (rs > 1e-6) rs * (1.0 + (xs / rs) * (xs / rs)) else null
        val xp = if (abs(xs) > 1e-6) (rs * rs + xs * xs) / xs else null
        return RlcPointAnalysis(
            frequencyHz = sample.frequencyHz,
            rs = rs,
            xs = xs,
            zMag = zMag,
            lsH = lsH,
            csF = csF,
            qComponent = qComponent,
            rp = rp,
            xp = xp,
        )
    }

    /**
     * Analyze component type (R/L/C), X=0 resonance crossings, -3 dB BW/Q, and crystal f_s / f_p.
     */
    fun analyzeComponentAndResonance(samples: List<S11Point>): ComponentResonanceAnalysis? {
        if (samples.size < 3) return null

        val xCrossings = mutableListOf<XCrossing>()
        var minRlIdx = 0
        var minSwrIdx = 0
        var maxAbsX = 0.0
        var minAbsX = Double.POSITIVE_INFINITY
        var minAbsXIdx = 0

        for (i in samples.indices) {
            val s = samples[i]
            if (s.returnLossDb < samples[minRlIdx].returnLossDb) minRlIdx = i
            if (s.swr < samples[minSwrIdx].swr) minSwrIdx = i
            val ax = abs(s.x)
            if (ax > maxAbsX) maxAbsX = ax
            if (ax < minAbsX) {
                minAbsX = ax
                minAbsXIdx = i
            }
            if (i > 0) {
                val prev = samples[i - 1]
                if ((prev.x <= 0.0 && s.x > 0.0) || (prev.x >= 0.0 && s.x < 0.0)) {
                    val denom = s.x - prev.x
                    val t = if (abs(denom) > 1e-12) (0.0 - prev.x) / denom else 0.5
                    val fCross = prev.frequencyHz + t * (s.frequencyHz - prev.frequencyHz)
                    xCrossings.add(
                        XCrossing(
                            frequencyHz = fCross,
                            index = i,
                            slope = if (s.x > prev.x) "up" else "down",
                            rOhm = prev.r + t * (s.r - prev.r),
                        ),
                    )
                }
            }
        }

        val dipSample = samples[minRlIdx]
        val thresholdDb = dipSample.returnLossDb + 3.0
        var fLow: Double? = null
        var fHigh: Double? = null
        for (i in minRlIdx downTo 1) {
            val a = samples[i]
            val b = samples[i - 1]
            if (a.returnLossDb <= thresholdDb && b.returnLossDb > thresholdDb) {
                val t = (thresholdDb - a.returnLossDb) / (b.returnLossDb - a.returnLossDb)
                fLow = a.frequencyHz + t * (b.frequencyHz - a.frequencyHz)
                break
            }
        }
        for (i in minRlIdx until (samples.size - 1)) {
            val a = samples[i]
            val b = samples[i + 1]
            if (a.returnLossDb <= thresholdDb && b.returnLossDb > thresholdDb) {
                val t = (thresholdDb - a.returnLossDb) / (b.returnLossDb - a.returnLossDb)
                fHigh = a.frequencyHz + t * (b.frequencyHz - a.frequencyHz)
                break
            }
        }

        val bwHz = if (fLow != null && fHigh != null && fHigh > fLow) fHigh - fLow else null
        val fCenterHz = dipSample.frequencyHz
        val qResonator = if (bwHz != null) fCenterHz.toDouble() / bwHz else null

        val midIdx = samples.size / 2
        val firstSrfCrossing = xCrossings.firstOrNull { c ->
            c.index >= 2 && samples.subList(0, c.index).any { abs(it.x) >= 3.0 }
        }
        val preSrfSamples = if (firstSrfCrossing != null) samples.subList(0, firstSrfCrossing.index) else samples
        val prePosCount = preSrfSamples.count { it.x > 2.0 }
        val preNegCount = preSrfSamples.count { it.x < -2.0 }

        val componentType: String
        val primaryValue: PrimaryComponentValue
        var parasiticCpF: Double? = null
        var parasiticEslH: Double? = null
        var srfHz: Double? = null

        if (maxAbsX < 10.0) {
            componentType = "Resistor"
            val rAvg = samples.sumOf { it.r } / samples.size.toDouble()
            primaryValue = PrimaryComponentValue(label = "R", value = rAvg, unit = "Ω")
        } else if (prePosCount > preNegCount || (prePosCount == preNegCount && preSrfSamples.first().x >= 0.0)) {
            componentType = "Inductor"
            val srfCross = xCrossings.firstOrNull { c ->
                c.slope == "down" && c.index >= 2 && samples.subList(0, c.index).any { it.x > 2.0 }
            }
            val detectedSrf = srfCross?.frequencyHz?.takeIf { it > 0.0 }
            val preLimit = srfCross?.index ?: samples.size
            val basePool = samples.subList(0, preLimit).filter { it.x > 2.0 }
            val bandPool = if (detectedSrf != null) {
                basePool.filter { it.frequencyHz.toDouble() <= 0.55 * detectedSrf }.ifEmpty { basePool }
            } else {
                basePool
            }
            val reactPool = bandPool.filter { it.x >= 0.5 * it.r }.ifEmpty { bandPool }
            val evalSample = reactPool.minByOrNull { abs(it.x - 50.0) }
                ?: samples.firstOrNull { it.x > 5.0 }
                ?: samples[midIdx]
            val omega = 2.0 * PI * evalSample.frequencyHz.toDouble()
            val lRaw = if (omega > 0.0 && evalSample.x > 1e-6) evalSample.x / omega else 0.0
            val lH = if (detectedSrf != null && evalSample.frequencyHz.toDouble() < 0.85 * detectedSrf) {
                val ratio = evalSample.frequencyHz.toDouble() / detectedSrf
                lRaw * (1.0 - ratio * ratio)
            } else {
                lRaw
            }
            primaryValue = PrimaryComponentValue(
                label = "L",
                value = lH,
                unit = "H",
                evalFreqHz = evalSample.frequencyHz,
            )
            if (detectedSrf != null && lH > 0.0) {
                srfHz = detectedSrf
                parasiticCpF = 1.0 / ((2.0 * PI * detectedSrf).pow(2) * lH)
            }
        } else {
            componentType = "Capacitor"
            val srfCross = xCrossings.firstOrNull { c ->
                c.slope == "up" && c.index >= 2 && samples.subList(0, c.index).any { it.x < -2.0 }
            }
            val detectedSrf = srfCross?.frequencyHz?.takeIf { it > 0.0 }
            val preLimit = srfCross?.index ?: samples.size
            val basePool = samples.subList(0, preLimit).filter { it.x < -2.0 }
            val bandPool = if (detectedSrf != null) {
                basePool.filter { it.frequencyHz.toDouble() <= 0.55 * detectedSrf }.ifEmpty { basePool }
            } else {
                basePool
            }
            val reactPool = bandPool.filter { abs(it.x) >= 0.5 * it.r }.ifEmpty { bandPool }
            val evalSample = reactPool.minByOrNull { abs(abs(it.x) - 50.0) }
                ?: samples.firstOrNull { it.x < -5.0 }
                ?: samples.firstOrNull { it.x < -1e-6 }
                ?: samples[midIdx]
            val omega = 2.0 * PI * evalSample.frequencyHz.toDouble()
            val cRaw = if (omega > 0.0 && evalSample.x < -1e-6) -1.0 / (omega * evalSample.x) else 0.0
            val cF = if (detectedSrf != null && evalSample.frequencyHz.toDouble() < 0.85 * detectedSrf) {
                val ratio = evalSample.frequencyHz.toDouble() / detectedSrf
                cRaw * (1.0 - ratio * ratio)
            } else {
                cRaw
            }
            primaryValue = PrimaryComponentValue(
                label = "C",
                value = cF,
                unit = "F",
                evalFreqHz = evalSample.frequencyHz,
            )
            if (detectedSrf != null && cF > 0.0) {
                srfHz = detectedSrf
                parasiticEslH = 1.0 / ((2.0 * PI * detectedSrf).pow(2) * cF)
            }
        }

        val fSeriesHz = xCrossings.getOrNull(0)?.frequencyHz ?: fCenterHz.toDouble()
        val fParallelHz = xCrossings.getOrNull(1)?.frequencyHz

        return ComponentResonanceAnalysis(
            componentType = componentType,
            primaryValue = primaryValue,
            srfHz = srfHz,
            parasiticCpF = parasiticCpF,
            fCenterHz = fCenterHz,
            minSwr = samples[minSwrIdx].swr,
            minRlDb = dipSample.returnLossDb,
            fLowHz = fLow,
            fHighHz = fHigh,
            bwHz = bwHz,
            qResonator = qResonator,
            fSeriesHz = fSeriesHz,
            fParallelHz = fParallelHz,
            xCrossings = xCrossings,
            minAbsXFreqHz = samples[minAbsXIdx].frequencyHz,
            parasiticEslH = parasiticEslH,
        )
    }

    /**
     * Analyze S21 filter passband (peak transmission, -3 dB bandwidth, Q).
     */
    fun analyzeS21Filter(samples: List<S21Point>): S21FilterAnalysis? {
        if (samples.size < 3) return null
        var peakIdx = 0
        for (i in 1 until samples.size) {
            if (samples[i].transmissionLossDb > samples[peakIdx].transmissionLossDb) {
                peakIdx = i
            }
        }
        val peakDb = samples[peakIdx].transmissionLossDb
        val threshold = peakDb - 3.0
        var fLow: Double? = null
        var fHigh: Double? = null
        for (i in peakIdx downTo 1) {
            val a = samples[i]
            val b = samples[i - 1]
            if (a.transmissionLossDb >= threshold && b.transmissionLossDb < threshold) {
                val t = (threshold - a.transmissionLossDb) / (b.transmissionLossDb - a.transmissionLossDb)
                fLow = a.frequencyHz + t * (b.frequencyHz - a.frequencyHz)
                break
            }
        }
        for (i in peakIdx until (samples.size - 1)) {
            val a = samples[i]
            val b = samples[i + 1]
            if (a.transmissionLossDb >= threshold && b.transmissionLossDb < threshold) {
                val t = (threshold - a.transmissionLossDb) / (b.transmissionLossDb - a.transmissionLossDb)
                fHigh = a.frequencyHz + t * (b.frequencyHz - a.frequencyHz)
                break
            }
        }
        val bwHz = if (fLow != null && fHigh != null && fHigh > fLow) fHigh - fLow else null
        val fCenterHz = if (fLow != null && fHigh != null) (fLow + fHigh) / 2.0 else samples[peakIdx].frequencyHz.toDouble()
        return S21FilterAnalysis(
            peakFreqHz = samples[peakIdx].frequencyHz,
            peakLossDb = peakDb,
            fLowHz = fLow,
            fHighHz = fHigh,
            bwHz = bwHz,
            fCenterHz = fCenterHz,
            qFactor = if (bwHz != null) fCenterHz / bwHz else null,
        )
    }

    /**
     * 1-port S11 cable length, velocity factor, and one-way attenuation measurement.
     */
    fun analyzeCable(
        samples: List<S11Point>,
        velocityFactor: Double = 0.66,
        knownLengthM: Double? = null,
        smoothLoss: Boolean = true,
    ): CableAnalysisResult? {
        if (samples.size < 20) return null

        val hystDeg = 30.0
        val stateReady = 0
        val stateWaitNeg = 1
        val stateWaitPos = 2

        val skipStart = min(10, floor(samples.size * 0.04).toInt())
        val startIdx = max(1, skipStart)
        val downCrossings = mutableListOf<CableCrossing>()
        val wrapCrossings = mutableListOf<Double>()

        val initPhase = samples[startIdx - 1].phaseDeg
        var downState = when {
            initPhase > 0.0 -> stateReady
            initPhase <= -hystDeg -> stateWaitPos
            else -> stateWaitNeg
        }
        var wrapState = if (initPhase < 0.0) stateReady else stateWaitNeg

        for (i in startIdx until samples.size) {
            val prev = samples[i - 1]
            val curr = samples[i]
            val p0 = prev.phaseDeg
            val p1 = curr.phaseDeg
            if (!p0.isFinite() || !p1.isFinite()) continue

            if (downState == stateReady && p0 > 0.0 && p1 <= 0.0 && (p0 - p1) < 180.0) {
                val t = p0 / (p0 - p1)
                val fCross = prev.frequencyHz + t * (curr.frequencyHz - prev.frequencyHz)
                val rlDb = prev.returnLossDb + t * (curr.returnLossDb - prev.returnLossDb)
                downCrossings.add(
                    CableCrossing(
                        frequencyHz = fCross,
                        returnLossDb = rlDb,
                        oneWayLossDb = max(0.0, -rlDb / 2.0),
                    ),
                )
                downState = stateWaitNeg
            }
            when (downState) {
                stateWaitNeg -> {
                    if (p1 <= -hystDeg) {
                        downState = stateWaitPos
                    } else if (p0 < 0.0 && p1 > 90.0 && (p1 - p0) > 180.0) {
                        downState = stateReady
                    }
                }
                stateWaitPos -> {
                    if (p1 >= hystDeg) {
                        downState = stateReady
                    }
                }
            }

            if (wrapState == stateReady && p0 < -90.0 && p1 > 90.0) {
                val step = (p1 - 360.0) - p0
                val t = if (step < 0.0) ((-180.0 - p0) / step).coerceIn(0.0, 1.0) else 0.5
                wrapCrossings.add(prev.frequencyHz + t * (curr.frequencyHz - prev.frequencyHz))
                wrapState = stateWaitPos
            }
            when (wrapState) {
                stateWaitPos -> {
                    if (p1 in 0.0..(180.0 - hystDeg)) {
                        wrapState = stateWaitNeg
                    } else if (p0 > 0.0 && p1 <= -hystDeg && (p0 - p1) < 180.0) {
                        wrapState = stateReady
                    }
                }
                stateWaitNeg -> {
                    if (p1 <= -hystDeg) {
                        wrapState = stateReady
                    }
                }
            }
        }

        if (smoothLoss && downCrossings.size > 4) {
            val rawLosses = downCrossings.map { it.oneWayLossDb }
            for (i in 3 until downCrossings.size) {
                val smoothed = (rawLosses[i - 3] + rawLosses[i - 2] + rawLosses[i - 1] + rawLosses[i]) / 4.0
                downCrossings[i] = downCrossings[i].copy(oneWayLossDb = smoothed)
            }
        }

        fun medianSorted(values: List<Double>): Double {
            val n = values.size
            val mid = n / 2
            return if (n % 2 == 1) values[mid] else (values[mid - 1] + values[mid]) / 2.0
        }

        val deltaFHz: Double?
        val firstPairDeltaFHz: Double?
        when {
            downCrossings.size >= 2 -> {
                val deltas = List(downCrossings.size - 1) { i ->
                    downCrossings[i + 1].frequencyHz - downCrossings[i].frequencyHz
                }.sorted()
                deltaFHz = medianSorted(deltas)
                firstPairDeltaFHz = downCrossings[1].frequencyHz - downCrossings[0].frequencyHz
            }
            wrapCrossings.size >= 2 -> {
                val deltas = List(wrapCrossings.size - 1) { i ->
                    wrapCrossings[i + 1] - wrapCrossings[i]
                }.sorted()
                deltaFHz = medianSorted(deltas)
                firstPairDeltaFHz = wrapCrossings[1] - wrapCrossings[0]
            }
            downCrossings.size == 1 && wrapCrossings.size == 1 -> {
                val halfPeriod = abs(downCrossings[0].frequencyHz - wrapCrossings[0])
                deltaFHz = if (halfPeriod > 0.0) 2.0 * halfPeriod else null
                firstPairDeltaFHz = deltaFHz
            }
            else -> {
                return CableAnalysisResult(
                    crossings = downCrossings,
                    deltaFHz = null,
                    firstPairDeltaFHz = null,
                    lengthM = null,
                    lengthFt = null,
                    computedVf = null,
                )
            }
        }

        if (deltaFHz == null || !deltaFHz.isFinite() || deltaFHz <= 0.0) {
            return CableAnalysisResult(
                crossings = downCrossings,
                deltaFHz = null,
                firstPairDeltaFHz = firstPairDeltaFHz,
                lengthM = null,
                lengthFt = null,
                computedVf = null,
            )
        }
        val safeVf = velocityFactor.takeIf { it.isFinite() && it > 0.0 && it <= 1.0 } ?: 0.66
        val safeKnownLen = knownLengthM?.takeIf { it.isFinite() && it > 0.0 }
        val lengthM = (SPEED_OF_LIGHT_MPS * safeVf) / (2.0 * deltaFHz)
        val lengthFt = lengthM * METER_TO_FEET
        val computedVf = if (safeKnownLen != null) {
            (2.0 * safeKnownLen * deltaFHz) / SPEED_OF_LIGHT_MPS
        } else {
            null
        }

        return CableAnalysisResult(
            crossings = downCrossings,
            deltaFHz = deltaFHz,
            firstPairDeltaFHz = firstPairDeltaFHz,
            lengthM = lengthM,
            lengthFt = lengthFt,
            computedVf = computedVf,
        )
    }

    fun exportS11Csv(sweep: S11SweepResult): String {
        val sb = StringBuilder(sweep.samples.size * 96 + 128)
        sb.append("frequency_hz,rl_db,phase_deg,swr,r_ohm,x_ohm,z_ohm,gamma_re,gamma_im,raw_i,raw_q")
        val fmt = Formatter(sb, Locale.US)
        for (s in sweep.samples) {
            sb.append('\n')
            fmt.format(
                "%d,%.4f,%.3f,%.4f,%.3f,%.3f,%.3f,%.6f,%.6f,%.2f,%.2f",
                s.frequencyHz,
                s.returnLossDb,
                s.phaseDeg,
                s.swr,
                s.r,
                s.x,
                s.zMag,
                s.u,
                s.v,
                s.rawI,
                s.rawQ,
            )
        }
        return sb.toString()
    }

    fun exportS21Csv(sweep: S21SweepResult): String {
        val sb = StringBuilder(sweep.samples.size * 72 + 128)
        sb.append("frequency_hz,s21_db,phase_deg,rs_ohm,xs_ohm,z_ohm,raw_i,raw_q")
        val fmt = Formatter(sb, Locale.US)
        for (s in sweep.samples) {
            sb.append('\n')
            fmt.format(
                "%d,%.4f,%.3f,%s,%s,%s,%.2f,%.2f",
                s.frequencyHz,
                s.transmissionLossDb,
                s.phaseDeg,
                if (s.r.isFinite()) String.format(Locale.US, "%.3f", s.r) else "",
                if (s.x.isFinite()) String.format(Locale.US, "%.3f", s.x) else "",
                if (s.zMag.isFinite()) String.format(Locale.US, "%.3f", s.zMag) else "",
                s.rawI,
                s.rawQ,
            )
        }
        return sb.toString()
    }

    fun exportTouchstoneS1p(sweep: S11SweepResult, z0: Int = 50): String {
        val sb = StringBuilder(sweep.samples.size * 40 + 128)
        val tempStr = if (sweep.tempC.isFinite()) String.format(Locale.US, "%.1f", sweep.tempC) else "N/A"
        sb.append("! miniVNA Tiny Android Export\n")
        sb.append("! TempC: $tempStr\n")
        sb.append("# HZ S RI R $z0")
        val fmt = Formatter(sb, Locale.US)
        for (s in sweep.samples) {
            sb.append('\n')
            fmt.format("%d %.6f %.6f", s.frequencyHz, s.u, s.v)
        }
        return sb.toString()
    }

    /**
     * Detect antenna / resonator S11 resonance points from low-impedance X=0 crossings
     * and prominent local SWR dips.
     */
    fun detectS11Resonances(
        samples: List<S11Point>,
        maxPoints: Int = 5,
    ): List<ResonancePoint> {
        val n = samples.size
        if (n < 5) return emptyList()
        val tmpSwr = DoubleArray(n)
        var finiteCount = 0
        for (i in 0 until n) {
            val v = samples[i].swr
            if (v.isFinite()) {
                tmpSwr[finiteCount++] = v
            }
        }
        if (finiteCount == 0) return emptyList()
        val finiteSwr = tmpSwr.copyOf(finiteCount)
        finiteSwr.sort()

        val minSwr = finiteSwr[0]
        val maxSwr = finiteSwr[finiteCount - 1]
        val medianSwr = finiteSwr[finiteCount / 2]
        if (maxSwr - minSwr < 0.25 && minSwr >= maxSwr * 0.85) {
            return emptyList()
        }

        val candidates = mutableListOf<ResonancePoint>()

        // 1. Low-impedance X=0 crossings
        for (i in 1 until n) {
            val prev = samples[i - 1]
            val curr = samples[i]
            if (!prev.x.isFinite() || !curr.x.isFinite()) continue
            if ((prev.x <= 0.0 && curr.x > 0.0) || (prev.x >= 0.0 && curr.x < 0.0)) {
                val idx = if (abs(prev.x) <= abs(curr.x)) i - 1 else i
                val pt = samples[idx]
                if (pt.r.isFinite() && pt.swr.isFinite() && pt.r <= 250.0 && pt.swr <= 5.0) {
                    candidates.add(
                        ResonancePoint(
                            index = idx,
                            frequencyHz = pt.frequencyHz,
                            swr = pt.swr,
                            r = pt.r,
                            x = pt.x,
                            isZeroCrossing = true,
                        ),
                    )
                }
            }
        }

        // 2. Prominent local SWR minima using O(N) monotonic deque for centered window maximum
        val halfWin = max(3, n / 20)
        val deque = IntArray(n)
        var head = 0
        var tail = 0
        val winMax = DoubleArray(n)
        var addedUpTo = -1
        for (i in 0 until n) {
            val hi = min(n - 1, i + halfWin)
            while (addedUpTo < hi) {
                addedUpTo++
                val v = samples[addedUpTo].swr
                if (v.isFinite()) {
                    while (tail > head && samples[deque[tail - 1]].swr <= v) {
                        tail--
                    }
                    deque[tail++] = addedUpTo
                }
            }
            val lo = max(0, i - halfWin)
            while (tail > head && deque[head] < lo) {
                head++
            }
            winMax[i] = if (tail > head) samples[deque[head]].swr else Double.NEGATIVE_INFINITY
        }

        for (i in 2..(n - 3)) {
            val s = samples[i]
            if (!s.swr.isFinite() || s.swr > 3.5) continue
            val isLocalMin = (i - 2..i + 2).all { j ->
                val v = samples[j].swr
                !v.isFinite() || s.swr <= v
            }
            val strictlyLowerNeighbor =
                (samples[i - 1].swr.isFinite() && s.swr < samples[i - 1].swr) ||
                    (samples[i + 1].swr.isFinite() && s.swr < samples[i + 1].swr)
            if (!isLocalMin || !strictlyLowerNeighbor) continue

            val localMax = max(s.swr, winMax[i])
            if (localMax - s.swr >= 0.25) {
                candidates.add(
                    ResonancePoint(
                        index = i,
                        frequencyHz = s.frequencyHz,
                        swr = s.swr,
                        r = s.r,
                        x = s.x,
                        isZeroCrossing = false,
                    ),
                )
            }
        }

        val clusterRadius = max(3, samples.size / 25)
        val merged = mutableListOf<ResonancePoint>()
        if (candidates.isNotEmpty()) {
            val sorted = candidates.sortedBy { it.index }
            var cluster = mutableListOf(sorted.first())
            for (k in 1 until sorted.size) {
                val c = sorted[k]
                if (c.index - cluster.last().index <= clusterRadius) {
                    cluster.add(c)
                } else {
                    merged.add(pickClusterBest(cluster))
                    cluster = mutableListOf(c)
                }
            }
            merged.add(pickClusterBest(cluster))
        }

        if (merged.isEmpty()) {
            var bestIdx = -1
            var bestVal = Double.POSITIVE_INFINITY
            for (i in samples.indices) {
                val v = samples[i].swr
                if (v.isFinite() && v < bestVal) {
                    bestVal = v
                    bestIdx = i
                }
            }
            if (bestIdx in 1..(samples.lastIndex - 1) &&
                bestVal <= 5.0 &&
                medianSwr > bestVal * 1.15
            ) {
                val pt = samples[bestIdx]
                merged.add(
                    ResonancePoint(
                        index = bestIdx,
                        frequencyHz = pt.frequencyHz,
                        swr = pt.swr,
                        r = pt.r,
                        x = pt.x,
                        isZeroCrossing = abs(pt.x) < 2.0,
                    ),
                )
            }
        }

        return merged
            .sortedBy { it.swr }
            .take(maxPoints)
            .sortedBy { it.frequencyHz }
    }

    private fun pickClusterBest(cluster: List<ResonancePoint>): ResonancePoint {
        val hasCrossing = cluster.any { it.isZeroCrossing }
        val best = cluster.minWith(
            compareBy<ResonancePoint> { it.swr }.thenByDescending { it.isZeroCrossing },
        )
        return best.copy(isZeroCrossing = hasCrossing)
    }

    /**
     * Evaluates SWR across an antenna band sweep, locating min/worst SWR and the
     * linearly interpolated bandwidth around [minSwrIndex] where `SWR <= thresholdSwr`.
     */
    fun analyzeAntennaCheck(
        samples: List<S11Point>,
        thresholdSwr: Double = 2.0,
    ): AntennaCheckAnalysis? {
        if (samples.isEmpty()) return null
        val validThreshold = if (thresholdSwr.isFinite() && thresholdSwr >= 1.0) thresholdSwr else 2.0

        var minIdx = -1
        var minSwr = Double.POSITIVE_INFINITY
        var worstIdx = -1
        var worstSwr = Double.NEGATIVE_INFINITY
        for (i in samples.indices) {
            val s = samples[i].swr
            if (!s.isFinite()) continue
            if (s < minSwr) {
                minSwr = s
                minIdx = i
            }
            if (s > worstSwr) {
                worstSwr = s
                worstIdx = i
            }
        }
        if (minIdx < 0 || worstIdx < 0) return null

        val startHz = samples.first().frequencyHz
        val stopHz = samples.last().frequencyHz
        val hasAnyOk = minSwr <= validThreshold
        val isFullBandOk = worstSwr <= validThreshold

        var swr2LowHz: Double? = null
        var swr2HighHz: Double? = null
        var clampedLow = false
        var clampedHigh = false
        if (hasAnyOk) {
            var foundLow = false
            for (i in minIdx downTo 1) {
                val a = samples[i]
                val b = samples[i - 1]
                if (!a.swr.isFinite() || !b.swr.isFinite()) {
                    swr2LowHz = a.frequencyHz.toDouble()
                    foundLow = true
                    break
                }
                if (a.swr <= validThreshold && b.swr > validThreshold) {
                    val t = (validThreshold - a.swr) / (b.swr - a.swr)
                    swr2LowHz = a.frequencyHz + t * (b.frequencyHz - a.frequencyHz)
                    foundLow = true
                    break
                }
            }
            if (!foundLow) {
                swr2LowHz = startHz.toDouble()
                clampedLow = true
            }

            var foundHigh = false
            for (i in minIdx until samples.lastIndex) {
                val a = samples[i]
                val b = samples[i + 1]
                if (!a.swr.isFinite() || !b.swr.isFinite()) {
                    swr2HighHz = a.frequencyHz.toDouble()
                    foundHigh = true
                    break
                }
                if (a.swr <= validThreshold && b.swr > validThreshold) {
                    val t = (validThreshold - a.swr) / (b.swr - a.swr)
                    swr2HighHz = a.frequencyHz + t * (b.frequencyHz - a.frequencyHz)
                    foundHigh = true
                    break
                }
            }
            if (!foundHigh) {
                swr2HighHz = stopHz.toDouble()
                clampedHigh = true
            }
        }

        val swr2BwHz = if (swr2LowHz != null && swr2HighHz != null) {
            (swr2HighHz - swr2LowHz).coerceAtLeast(0.0)
        } else {
            null
        }

        val totalSpan = (stopHz - startHz).toDouble()
        val bandCoveredFraction = if (samples.size < 2 || totalSpan <= 0.0) {
            if (hasAnyOk) 1.0 else 0.0
        } else {
            var okHz = 0.0
            for (i in 0 until samples.lastIndex) {
                val a = samples[i]
                val b = samples[i + 1]
                val df = (b.frequencyHz - a.frequencyHz).toDouble().coerceAtLeast(0.0)
                if (df <= 0.0 || !a.swr.isFinite() || !b.swr.isFinite()) continue
                val aOk = a.swr <= validThreshold
                val bOk = b.swr <= validThreshold
                okHz += when {
                    aOk && bOk -> df
                    aOk && !bOk -> df * ((validThreshold - a.swr) / (b.swr - a.swr)).coerceIn(0.0, 1.0)
                    !aOk && bOk -> df * ((validThreshold - b.swr) / (a.swr - b.swr)).coerceIn(0.0, 1.0)
                    else -> 0.0
                }
            }
            (okHz / totalSpan).coerceIn(0.0, 1.0)
        }

        return AntennaCheckAnalysis(
            startHz = startHz,
            stopHz = stopHz,
            thresholdSwr = validThreshold,
            minSwr = minSwr,
            minSwrFreqHz = samples[minIdx].frequencyHz,
            minSwrIndex = minIdx,
            worstSwr = worstSwr,
            worstSwrFreqHz = samples[worstIdx].frequencyHz,
            worstSwrIndex = worstIdx,
            swr2LowHz = swr2LowHz,
            swr2HighHz = swr2HighHz,
            swr2BwHz = swr2BwHz,
            swr2ClampedLow = clampedLow,
            swr2ClampedHigh = clampedHigh,
            bandCoveredFraction = bandCoveredFraction,
            isFullBandOk = isFullBandOk,
            hasAnyOk = hasAnyOk,
        )
    }
}
