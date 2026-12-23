package com.minivna.tiny.viewmodel

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

enum class ThermalState {
    UNKNOWN,
    WARMING,
    READY,
    STABLE,
}

data class TempSample(
    val timestampMs: Long,
    val tempC: Double,
)

data class ThermalStatus(
    val tempC: Double? = null,
    val state: ThermalState = ThermalState.UNKNOWN,
    val rateCPerMin: Double? = null,
    val s11CalTempC: Double? = null,
    val s21CalTempC: Double? = null,
    val s11CalDeltaC: Double? = null,
    val s21CalDeltaC: Double? = null,
    val s11CalTempWarning: Boolean = false,
    val s21CalTempWarning: Boolean = false,
) {
    val calibrationWarning: Boolean
        get() = s11CalTempWarning || s21CalTempWarning

    val activeCalTempC: Double?
        get() = when {
            s11CalTempWarning -> s11CalTempC
            s21CalTempWarning -> s21CalTempC
            else -> s11CalTempC ?: s21CalTempC
        }

    val maxCalDeltaC: Double?
        get() = listOfNotNull(s11CalDeltaC, s21CalDeltaC).maxByOrNull { abs(it) }
}

data class ThermalPlotPoint(
    val elapsedSec: Double,
    val tempC: Double,
    val rateCPerMin: Double?,
    val state: ThermalState,
)

/**
 * Pure-Kotlin thermal stability and calibration drift tracker for the miniVNA Tiny.
 *
 * Tuned from the measured 0–30 min two-exponential warm-up fit (`t` in seconds, `T` in °C):
 * `T(t) = 20.3000 + 10.0510·(1 - exp(-t/94.3707)) + 17.2447·(1 - exp(-t/469.0488))`
 * (equilibrium ≈ 47.5957 °C).
 *
 * Rate-based usability states (`|dT/dt|` in K/min, equivalent to °C/min):
 * - UNKNOWN: empty history or insufficient rate span (`< 20 s`)
 * - STABLE: `|dT/dt| < 0.2`
 * - READY: `|dT/dt| < 0.5`
 * - WARMING: `|dT/dt| >= 0.5`
 *
 * Orthogonal calibration warning:
 * - CALIBRATION_WARNING: `|T - T_calibration| > 2.0 °C`
 */
object ThermalStability {
    const val MODEL_T0_C = 20.3000
    const val MODEL_FAST_AMP_C = 10.0510
    const val MODEL_FAST_TAU_SEC = 94.3707
    const val MODEL_SLOW_AMP_C = 17.2447
    const val MODEL_SLOW_TAU_SEC = 469.0488
    const val MODEL_EQUILIBRIUM_C = MODEL_T0_C + MODEL_FAST_AMP_C + MODEL_SLOW_AMP_C

    const val READY_MAX_RATE_C_PER_MIN = 0.5
    const val STABLE_MAX_RATE_C_PER_MIN = 0.2
    const val CAL_TEMP_WARNING_DELTA_C = 2.0

    const val HISTORY_WINDOW_MS = 2_700_000L
    const val RATE_WINDOW_MS = 120_000L
    const val MIN_RATE_SPAN_MS = 20_000L
    const val MAX_HISTORY_SAMPLES = 540
    const val LOG_RATE_MIN_C_PER_MIN = 0.01

    fun fittedModelTempC(elapsedSec: Double): Double {
        val t = elapsedSec.coerceAtLeast(0.0)
        return MODEL_T0_C +
            MODEL_FAST_AMP_C * (1.0 - exp(-t / MODEL_FAST_TAU_SEC)) +
            MODEL_SLOW_AMP_C * (1.0 - exp(-t / MODEL_SLOW_TAU_SEC))
    }

    fun fittedModelRateCPerMin(elapsedSec: Double): Double {
        val t = elapsedSec.coerceAtLeast(0.0)
        return 60.0 * (
            (MODEL_FAST_AMP_C / MODEL_FAST_TAU_SEC) * exp(-t / MODEL_FAST_TAU_SEC) +
                (MODEL_SLOW_AMP_C / MODEL_SLOW_TAU_SEC) * exp(-t / MODEL_SLOW_TAU_SEC)
            )
    }

    fun calTempDeltaC(tempC: Double?, calTempC: Double?): Double? {
        if (tempC == null || calTempC == null) return null
        if (!tempC.isFinite() || !calTempC.isFinite()) return null
        return tempC - calTempC
    }

    fun isCalibrationTempWarning(tempC: Double?, calTempC: Double?): Boolean {
        val delta = calTempDeltaC(tempC, calTempC) ?: return false
        return abs(delta) > CAL_TEMP_WARNING_DELTA_C
    }

    fun appendSample(
        history: List<TempSample>,
        timestampMs: Long,
        tempC: Double,
    ): List<TempSample> {
        if (!tempC.isFinite()) return history
        val cutoff = timestampMs - HISTORY_WINDOW_MS
        val filtered = history.filter { it.timestampMs >= cutoff } + TempSample(timestampMs, tempC)
        return if (filtered.size > MAX_HISTORY_SAMPLES) {
            filtered.takeLast(MAX_HISTORY_SAMPLES)
        } else {
            filtered
        }
    }

    private fun estimateRateCPerMin(history: List<TempSample>, endIndex: Int): Pair<Double?, Long> {
        val latest = history[endIndex]
        val anchorCutoff = latest.timestampMs - RATE_WINDOW_MS
        var startIndex = endIndex
        while (startIndex > 0 && history[startIndex - 1].timestampMs >= anchorCutoff) {
            startIndex--
        }
        val anchor = history[startIndex]
        val spanMs = latest.timestampMs - anchor.timestampMs
        val count = endIndex - startIndex + 1
        if (count < 2 || spanMs < MIN_RATE_SPAN_MS) {
            return null to spanMs
        }
        val t0 = anchor.timestampMs
        var sumX = 0.0
        var sumY = 0.0
        for (i in startIndex..endIndex) {
            sumX += (history[i].timestampMs - t0) / 60_000.0
            sumY += history[i].tempC
        }
        val meanX = sumX / count
        val meanY = sumY / count
        var num = 0.0
        var den = 0.0
        for (i in startIndex..endIndex) {
            val dx = (history[i].timestampMs - t0) / 60_000.0 - meanX
            val dy = history[i].tempC - meanY
            num += dx * dy
            den += dx * dx
        }
        val rate = if (den > 0.0) num / den else null
        return rate to spanMs
    }

    internal fun evaluateAt(
        history: List<TempSample>,
        endIndex: Int,
        s11CalTempC: Double? = null,
        s21CalTempC: Double? = null,
    ): ThermalStatus {
        val latest = history[endIndex]
        val (rateCPerMin, _) = estimateRateCPerMin(history, endIndex)
        val absRate = rateCPerMin?.let { abs(it) }

        val state = when {
            absRate == null -> ThermalState.UNKNOWN
            absRate < STABLE_MAX_RATE_C_PER_MIN -> ThermalState.STABLE
            absRate < READY_MAX_RATE_C_PER_MIN -> ThermalState.READY
            else -> ThermalState.WARMING
        }

        val s11Delta = calTempDeltaC(latest.tempC, s11CalTempC)
        val s21Delta = calTempDeltaC(latest.tempC, s21CalTempC)

        return ThermalStatus(
            tempC = latest.tempC,
            state = state,
            rateCPerMin = rateCPerMin,
            s11CalTempC = s11CalTempC,
            s21CalTempC = s21CalTempC,
            s11CalDeltaC = s11Delta,
            s21CalDeltaC = s21Delta,
            s11CalTempWarning = isCalibrationTempWarning(latest.tempC, s11CalTempC),
            s21CalTempWarning = isCalibrationTempWarning(latest.tempC, s21CalTempC),
        )
    }

    fun evaluate(
        history: List<TempSample>,
        s11CalTempC: Double? = null,
        s21CalTempC: Double? = null,
    ): ThermalStatus {
        if (history.isEmpty()) {
            return ThermalStatus(
                s11CalTempC = s11CalTempC,
                s21CalTempC = s21CalTempC,
            )
        }
        return evaluateAt(history, history.lastIndex, s11CalTempC, s21CalTempC)
    }

    fun buildPlotSeries(history: List<TempSample>): List<ThermalPlotPoint> {
        if (history.isEmpty()) return emptyList()
        val t0 = history.first().timestampMs
        return history.indices.map { i ->
            val sample = history[i]
            val status = evaluateAt(history, i)
            val elapsedSec = ((sample.timestampMs - t0).coerceAtLeast(0L)) / 1000.0
            ThermalPlotPoint(
                elapsedSec = elapsedSec,
                tempC = sample.tempC,
                rateCPerMin = status.rateCPerMin,
                state = status.state,
            )
        }
    }

    fun computePlotDurationSec(maxElapsedSec: Double): Double = when {
        !maxElapsedSec.isFinite() || maxElapsedSec <= 600.0 -> 600.0
        maxElapsedSec <= 1200.0 -> 1200.0
        maxElapsedSec <= 1800.0 -> 1800.0
        maxElapsedSec <= 2700.0 -> 2700.0
        else -> ceil(maxElapsedSec / 900.0) * 900.0
    }

    fun computeTimeTickStepMin(durationSec: Double): Int {
        val durationMin = if (durationSec.isFinite()) durationSec / 60.0 else 10.0
        return when {
            durationMin <= 10.0 -> 2
            durationMin <= 20.0 -> 5
            durationMin <= 30.0 -> 10
            else -> 15
        }
    }

    fun computeTempAxisRange(temps: List<Double>): Pair<Double, Double> {
        val finite = temps.filter { it.isFinite() }
        if (finite.isEmpty()) return 20.0 to 50.0
        val rawMin = finite.min()
        val rawMax = finite.max()
        val minT = if (rawMin < 20.0) floor((rawMin - 2.0) / 10.0) * 10.0 else 20.0
        val maxT = if (rawMax > 48.0) ceil((rawMax + 2.0) / 10.0) * 10.0 else 50.0
        return minT to max(minT + 10.0, maxT)
    }

    fun computeRateAxisRange(rates: List<Double>): Pair<Double, Double> {
        val finite = rates.filter { it.isFinite() }
        if (finite.isEmpty()) return LOG_RATE_MIN_C_PER_MIN to 10.0
        val maxAbs = finite.maxOf { abs(it) }
        val maxR = when {
            maxAbs <= 1.0 -> 1.0
            maxAbs <= 10.0 -> 10.0
            else -> 10.0.pow(ceil(log10(maxAbs)))
        }
        return LOG_RATE_MIN_C_PER_MIN to maxR
    }

    fun computeLogRateTicks(minRate: Double, maxRate: Double): List<Double> {
        val lo = minRate.coerceAtLeast(1e-6)
        val hi = max(lo * 10.0, maxRate)
        val startExp = ceil(log10(lo) - 1e-9).toInt()
        val endExp = floor(log10(hi) + 1e-9).toInt()
        val out = ArrayList<Double>((endExp - startExp + 1).coerceAtLeast(0))
        for (exp in startExp..endExp) {
            out.add(10.0.pow(exp.toDouble()))
        }
        return out
    }

    fun normalizedLogRateFraction(rateCPerMin: Double, minRate: Double, maxRate: Double): Double {
        val lo = minRate.coerceAtLeast(1e-6)
        val hi = max(lo * 10.0, maxRate)
        val mag = abs(rateCPerMin).coerceIn(lo, hi)
        val logLo = log10(lo)
        val logHi = log10(hi)
        return ((log10(mag) - logLo) / (logHi - logLo)).coerceIn(0.0, 1.0)
    }

    fun formatConsoleLogLine(elapsedSec: Double, status: ThermalStatus): String {
        val tStr = status.tempC?.let { String.format(Locale.US, "%.1fC", it) } ?: "--"
        val dtStr = status.rateCPerMin?.let { String.format(Locale.US, "%+.2fC/m", it) } ?: "--"
        val sec = elapsedSec.coerceAtLeast(0.0).toLong()
        val base = String.format(
            Locale.US,
            "THERMAL t=%ds T=%s dT=%s state=%s",
            sec,
            tStr,
            dtStr,
            status.state.name,
        )
        val calDelta = status.maxCalDeltaC
        return if (status.calibrationWarning && calDelta != null) {
            base + String.format(Locale.US, " CAL_WARN(dT=%+.1fC)", calDelta)
        } else {
            base
        }
    }

    fun formatCompactRate(rateCPerMin: Double?): String {
        if (rateCPerMin == null || !rateCPerMin.isFinite()) {
            return "—"
        }
        val v = if (abs(rateCPerMin) < 0.005) 0.0 else rateCPerMin
        val fmt = if (abs(v) >= 10.0) "%+.1f" else "%+.2f"
        return String.format(Locale.US, fmt, v)
    }

    fun formatSummary(status: ThermalStatus): String {
        val t = status.tempC ?: return "—"
        val tempStr = String.format(Locale.US, "%.1f °C", t)
        return when (status.state) {
            ThermalState.STABLE -> "$tempStr · Stable"
            ThermalState.READY -> "$tempStr · Ready"
            ThermalState.WARMING -> {
                if (status.rateCPerMin != null) {
                    val rateStr = String.format(Locale.US, "%+.1f K/min", status.rateCPerMin)
                    "$tempStr · $rateStr"
                } else {
                    "$tempStr · Warming"
                }
            }
            ThermalState.UNKNOWN -> "$tempStr · Unknown"
        }
    }

    fun formatCalWarningSummary(status: ThermalStatus): String? {
        val s11Warn = status.s11CalTempWarning && status.s11CalDeltaC != null && status.s11CalTempC != null
        val s21Warn = status.s21CalTempWarning && status.s21CalDeltaC != null && status.s21CalTempC != null
        return when {
            s11Warn && s21Warn -> String.format(
                Locale.US,
                "Cal drift >2°C: S11 %+.1f°C, S21 %+.1f°C",
                status.s11CalDeltaC,
                status.s21CalDeltaC,
            )
            s11Warn -> String.format(
                Locale.US,
                "Cal drift >2°C: S11 %+.1f°C (cal @ %.1f°C)",
                status.s11CalDeltaC,
                status.s11CalTempC,
            )
            s21Warn -> String.format(
                Locale.US,
                "Cal drift >2°C: S21 %+.1f°C (cal @ %.1f°C)",
                status.s21CalDeltaC,
                status.s21CalTempC,
            )
            else -> null
        }
    }
}
