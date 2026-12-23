package com.minivna.tiny.storage

import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.dsp.S11Point
import com.minivna.tiny.dsp.S11SweepResult
import com.minivna.tiny.dsp.S21Point
import com.minivna.tiny.dsp.S21SweepResult
import com.minivna.tiny.dsp.wrapPhase180
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

sealed class ImportedSweep {
    data class S11(val sweep: S11SweepResult, val formatLabel: String) : ImportedSweep()
    data class S21(val sweep: S21SweepResult, val formatLabel: String) : ImportedSweep()
}

/**
 * Parses Touchstone `.s1p` (RI / MA / DB, HZ / KHZ / MHZ / GHZ) and VNA `.csv`
 * files into [S11SweepResult] or [S21SweepResult] for offline plotting and analysis.
 */
object SweepFileParser {

    private val WHITESPACE = Regex("\\s+")
    private val TEMP_C_REGEX = Regex("TempC\\s*:\\s*([-+]?\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
    private const val MAX_LOSS_DB = -120.0
    private const val DEFAULT_Z0 = 50.0
    private const val MAX_FREQ_HZ = 1e13
    const val MAX_IMPORT_SAMPLES = 50_000

    fun parse(content: String, fileName: String? = null): ImportedSweep {
        val cleaned = stripBom(content).trim()
        if (cleaned.isEmpty()) {
            throw IllegalArgumentException("File is empty")
        }

        val lowerName = fileName?.trim()?.lowercase(Locale.US).orEmpty()
        return when {
            lowerName.endsWith(".s1p") -> parseTouchstoneS1p(cleaned)
            lowerName.endsWith(".csv") -> parseCsv(cleaned)
            looksLikeTouchstone(cleaned) -> parseTouchstoneS1p(cleaned)
            else -> parseCsv(cleaned)
        }
    }

    fun parseTouchstoneS1p(content: String): ImportedSweep.S11 {
        val cleaned = stripBom(content)
        var freqMultHz = 1e9 // Touchstone default: GHz
        var dataFormat = "MA" // Touchstone default: Magnitude-Angle
        var z0 = DEFAULT_Z0
        var tempC = Double.NaN
        val samples = mutableListOf<S11Point>()
        var prevFreqHz = Long.MIN_VALUE
        var isSorted = true

        for (rawLine in cleaned.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            val commentIdx = line.indexOf('!')
            if (commentIdx >= 0) {
                val commentText = line.substring(commentIdx + 1).trim()
                val tempMatch = TEMP_C_REGEX.find(commentText)
                if (tempMatch != null) {
                    tempMatch.groupValues[1].toDoubleOrNull()?.takeIf { it.isFinite() }?.let { tempC = it }
                }
            }

            val code = (if (commentIdx >= 0) line.substring(0, commentIdx) else line).trim()
            if (code.isEmpty()) continue
            if (code.startsWith("[")) continue // Touchstone v2 bracketed metadata

            if (code.startsWith("#")) {
                val tokens = code.substring(1).trim().split(WHITESPACE).filter { it.isNotEmpty() }
                var i = 0
                while (i < tokens.size) {
                    when (val tok = tokens[i].uppercase(Locale.US)) {
                        "HZ" -> freqMultHz = 1.0
                        "KHZ" -> freqMultHz = 1e3
                        "MHZ" -> freqMultHz = 1e6
                        "GHZ" -> freqMultHz = 1e9
                        "S" -> Unit
                        "Y", "Z", "G", "H" -> {
                            throw IllegalArgumentException("Unsupported Touchstone parameter '$tok' (only S11 is supported)")
                        }
                        "RI", "MA", "DB" -> dataFormat = tok
                        "R" -> {
                            val rVal = tokens.getOrNull(i + 1)?.toDoubleOrNull()
                            if (rVal != null && rVal.isFinite() && rVal > 0.0) {
                                z0 = rVal
                                i++
                            }
                        }
                    }
                    i++
                }
                continue
            }

            if (samples.size >= MAX_IMPORT_SAMPLES) {
                throw IllegalArgumentException("File exceeds maximum of $MAX_IMPORT_SAMPLES data points")
            }

            val parts = code.split(WHITESPACE)
            if (parts.size < 3) {
                throw IllegalArgumentException("Invalid Touchstone data row: '$code'")
            }
            val freqVal = parts[0].toDoubleOrNull()
            val v1 = parts[1].toDoubleOrNull()
            val v2 = parts[2].toDoubleOrNull()
            if (freqVal == null || v1 == null || v2 == null ||
                !freqVal.isFinite() || !v1.isFinite() || !v2.isFinite() || freqVal < 0.0
            ) {
                throw IllegalArgumentException("Invalid numeric Touchstone row: '$code'")
            }

            val scaledFreq = freqVal * freqMultHz
            if (!scaledFreq.isFinite() || scaledFreq > MAX_FREQ_HZ) {
                throw IllegalArgumentException("Touchstone frequency out of range: '$code'")
            }
            val freqHz = scaledFreq.roundToLong().coerceAtLeast(0L)
            val gamma = when (dataFormat) {
                "RI" -> Complex(v1, v2)
                "MA" -> Complex.fromPolar(v1, v2 * PI / 180.0)
                "DB" -> Complex.fromPolar(10.0.pow(v1.coerceIn(-200.0, 200.0) / 20.0), v2 * PI / 180.0)
                else -> Complex(v1, v2)
            }
            val pt = s11PointFromGamma(frequencyHz = freqHz, gammaInput = gamma, z0 = z0) ?: continue
            if (freqHz < prevFreqHz) isSorted = false
            prevFreqHz = freqHz
            samples.add(pt)
        }

        if (samples.isEmpty()) {
            throw IllegalArgumentException("No Touchstone S1P data points found")
        }

        if (!isSorted) {
            samples.sortBy { it.frequencyHz }
        }
        return ImportedSweep.S11(
            sweep = S11SweepResult(
                calibrated = true,
                tempC = tempC,
                supplyV = null,
                startHz = samples.first().frequencyHz,
                stopHz = samples.last().frequencyHz,
                samples = samples,
            ),
            formatLabel = "Touchstone .s1p ($dataFormat)",
        )
    }

    fun parseCsv(content: String): ImportedSweep {
        val iterator = stripBom(content)
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("!") }
            .iterator()

        if (!iterator.hasNext()) {
            throw IllegalArgumentException("CSV must contain a header and at least one data row")
        }
        val headerLine = iterator.next()
        if (!iterator.hasNext()) {
            throw IllegalArgumentException("CSV must contain a header and at least one data row")
        }

        val delimiter = detectDelimiter(headerLine)
        val headers = headerLine.split(delimiter).map(::normalizeHeader)

        val (freqIdx, freqMultHz) = findFrequencyColumn(headers)
            ?: throw IllegalArgumentException("CSV missing frequency column")

        val s21DbIdx = findAnyColumn(headers, "s21_db", "transmission_loss", "transmission_loss_db", "s21", "s21_mag_db")
        val gammaReIdx = findAnyColumn(headers, "gamma_re", "s11_re", "re_s11", "real")
        val gammaImIdx = findAnyColumn(headers, "gamma_im", "s11_im", "im_s11", "imag")
        val rIdx = findAnyColumn(headers, "r_ohm", "r", "rs_ohm", "rs")
        val xIdx = findAnyColumn(headers, "x_ohm", "x", "xs_ohm", "xs")
        val rlIdx = findAnyColumn(headers, "rl_db", "return_loss_db", "return_loss", "s11_db", "s11", "logmag_db", "logmag")
        val phaseIdx = findAnyColumn(headers, "phase_deg", "phase", "s11_phase", "s11_deg", "s21_phase", "s21_deg")
        val swrIdx = findAnyColumn(headers, "swr", "vswr")
        val zIdx = findAnyColumn(headers, "z_ohm", "z_mag", "z")
        val rawIIdx = findAnyColumn(headers, "raw_i", "i")
        val rawQIdx = findAnyColumn(headers, "raw_q", "q")

        val isS21 = s21DbIdx != null &&
            gammaReIdx == null &&
            rlIdx == null &&
            swrIdx == null

        if (isS21) {
            val s21Samples = mutableListOf<S21Point>()
            var prevFreqHz = Long.MIN_VALUE
            var isSorted = true
            while (iterator.hasNext()) {
                if (s21Samples.size >= MAX_IMPORT_SAMPLES) {
                    throw IllegalArgumentException("File exceeds maximum of $MAX_IMPORT_SAMPLES data points")
                }
                val cols = iterator.next().split(delimiter)
                val freqVal = colDouble(cols, freqIdx) ?: continue
                val s21DbRaw = colDouble(cols, s21DbIdx) ?: continue
                if (freqVal < 0.0) continue
                val scaledFreq = freqVal * freqMultHz
                if (!scaledFreq.isFinite() || scaledFreq > MAX_FREQ_HZ) continue

                val freqHz = scaledFreq.roundToLong().coerceAtLeast(0L)
                val s21Db = s21DbRaw.coerceIn(MAX_LOSS_DB, 200.0)
                val mag = max(10.0.pow(s21Db / 20.0), 1e-6)
                val phaseDeg = wrapPhase180(colDouble(cols, phaseIdx) ?: 0.0)
                val s21Corr = Complex.fromPolar(mag, phaseDeg * PI / 180.0)

                val rsCsv = colDouble(cols, rIdx)
                val xsCsv = colDouble(cols, xIdx)
                val (r, x) = if (rsCsv != null && xsCsv != null) {
                    rsCsv to xsCsv
                } else {
                    val z = Complex(DEFAULT_Z0, 0.0).scale(2.0) * ((Complex.ONE - s21Corr) / s21Corr)
                    z.re to z.im
                }
                if (!r.isFinite() || !x.isFinite()) continue
                val zMag = colDouble(cols, zIdx) ?: hypot(r, x)
                if (!zMag.isFinite()) continue
                val rawI = colDouble(cols, rawIIdx) ?: s21Corr.re
                val rawQ = colDouble(cols, rawQIdx) ?: s21Corr.im
                val rawMag = hypot(rawI, rawQ)
                val rawPhaseDeg = if (rawIIdx != null && rawQIdx != null) {
                    wrapPhase180(atan2(rawQ, rawI) * 180.0 / PI)
                } else {
                    phaseDeg
                }

                if (freqHz < prevFreqHz) isSorted = false
                prevFreqHz = freqHz
                s21Samples.add(
                    S21Point(
                        frequencyHz = freqHz,
                        rawI = rawI,
                        rawQ = rawQ,
                        rawMag = rawMag,
                        rawPhaseDeg = rawPhaseDeg,
                        mag = mag,
                        transmissionLossDb = s21Db,
                        phaseDeg = phaseDeg,
                        r = r,
                        x = x,
                        zMag = zMag,
                    ),
                )
            }
            if (s21Samples.isEmpty()) {
                throw IllegalArgumentException("No valid S21 rows found in CSV")
            }
            if (!isSorted) {
                s21Samples.sortBy { it.frequencyHz }
            }
            return ImportedSweep.S21(
                sweep = S21SweepResult(
                    calibrated = true,
                    tempC = Double.NaN,
                    supplyV = null,
                    startHz = s21Samples.first().frequencyHz,
                    stopHz = s21Samples.last().frequencyHz,
                    samples = s21Samples,
                ),
                formatLabel = "CSV S21",
            )
        }

        val hasS11Metric = (gammaReIdx != null && gammaImIdx != null) ||
            (rIdx != null && xIdx != null) ||
            rlIdx != null ||
            swrIdx != null
        if (!hasS11Metric) {
            throw IllegalArgumentException("CSV has no recognized S11 or S21 measurement columns")
        }

        val s11Samples = mutableListOf<S11Point>()
        val z0Complex = Complex(DEFAULT_Z0, 0.0)
        var prevFreqHz = Long.MIN_VALUE
        var isSorted = true
        while (iterator.hasNext()) {
            if (s11Samples.size >= MAX_IMPORT_SAMPLES) {
                throw IllegalArgumentException("File exceeds maximum of $MAX_IMPORT_SAMPLES data points")
            }
            val cols = iterator.next().split(delimiter)
            val freqVal = colDouble(cols, freqIdx) ?: continue
            if (freqVal < 0.0) continue
            val scaledFreq = freqVal * freqMultHz
            if (!scaledFreq.isFinite() || scaledFreq > MAX_FREQ_HZ) continue
            val freqHz = scaledFreq.roundToLong().coerceAtLeast(0L)

            val gRe = colDouble(cols, gammaReIdx)
            val gIm = colDouble(cols, gammaImIdx)
            val rVal = colDouble(cols, rIdx)
            val xVal = colDouble(cols, xIdx)
            val rlVal = colDouble(cols, rlIdx)
            val phaseVal = colDouble(cols, phaseIdx)
            val swrVal = colDouble(cols, swrIdx)

            val gamma: Complex = when {
                gRe != null && gIm != null -> Complex(gRe, gIm)
                rVal != null && xVal != null -> {
                    val z = Complex(rVal, xVal)
                    (z - z0Complex) / (z + z0Complex)
                }
                rlVal != null -> {
                    val rlDbNeg = (if (rlVal > 0.0) -rlVal else rlVal).coerceIn(-200.0, 200.0)
                    val mag = 10.0.pow(rlDbNeg / 20.0).coerceIn(0.0, 1.0)
                    val rad = (phaseVal ?: 0.0) * PI / 180.0
                    Complex.fromPolar(mag, rad)
                }
                swrVal != null && swrVal >= 1.0 -> {
                    val mag = ((swrVal - 1.0) / (swrVal + 1.0)).coerceIn(0.0, 1.0)
                    val rad = (phaseVal ?: 0.0) * PI / 180.0
                    Complex.fromPolar(mag, rad)
                }
                else -> continue
            }

            val rawI = colDouble(cols, rawIIdx)
            val rawQ = colDouble(cols, rawQIdx)
            val pt = s11PointFromGamma(
                frequencyHz = freqHz,
                gammaInput = gamma,
                z0 = DEFAULT_Z0,
                rawIOverride = rawI,
                rawQOverride = rawQ,
            ) ?: continue
            if (freqHz < prevFreqHz) isSorted = false
            prevFreqHz = freqHz
            s11Samples.add(pt)
        }

        if (s11Samples.isEmpty()) {
            throw IllegalArgumentException("No valid S11 rows found in CSV")
        }

        if (!isSorted) {
            s11Samples.sortBy { it.frequencyHz }
        }
        return ImportedSweep.S11(
            sweep = S11SweepResult(
                calibrated = true,
                tempC = Double.NaN,
                supplyV = null,
                startHz = s11Samples.first().frequencyHz,
                stopHz = s11Samples.last().frequencyHz,
                samples = s11Samples,
            ),
            formatLabel = "CSV S11",
        )
    }

    private fun s11PointFromGamma(
        frequencyHz: Long,
        gammaInput: Complex,
        z0: Double,
        rawIOverride: Double? = null,
        rawQOverride: Double? = null,
    ): S11Point? {
        if (!gammaInput.re.isFinite() || !gammaInput.im.isFinite()) return null
        val magRaw = gammaInput.abs()
        if (!magRaw.isFinite()) return null
        val mag = min(magRaw, 1.0)
        val returnLossDb = max(20.0 * log10(max(mag, 1e-6)), MAX_LOSS_DB)
        val phaseDeg = wrapPhase180(gammaInput.argDeg())
        val swr = if (mag >= 0.998) 999.9 else min((1.0 + mag) / (1.0 - mag), 999.9)
        val gammaCorr = Complex.fromPolar(mag, phaseDeg * PI / 180.0)
        val z = Complex(z0, 0.0) * ((Complex.ONE + gammaCorr) / (Complex.ONE - gammaCorr))
        val r = max(z.re, 0.0)
        val x = z.im
        val zMag = hypot(r, x)
        if (!r.isFinite() || !x.isFinite() || !zMag.isFinite()) return null

        val rawI = rawIOverride ?: gammaInput.re
        val rawQ = rawQOverride ?: gammaInput.im
        val rawMag = hypot(rawI, rawQ)
        val rawPhaseDeg = if (rawIOverride != null && rawQOverride != null) {
            wrapPhase180(atan2(rawQ, rawI) * 180.0 / PI)
        } else {
            phaseDeg
        }

        return S11Point(
            frequencyHz = frequencyHz,
            rawI = rawI,
            rawQ = rawQ,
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
    }

    private fun stripBom(text: String): String = text.removePrefix("\uFEFF")

    private fun looksLikeTouchstone(cleaned: String): Boolean {
        for (rawLine in cleaned.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("!")) continue
            if (line.startsWith("#")) return true
            if (line.startsWith("[")) return true
            return false
        }
        return false
    }

    private fun detectDelimiter(header: String): Char {
        val counts = listOf(',' to header.count { it == ',' }, ';' to header.count { it == ';' }, '\t' to header.count { it == '\t' })
        return counts.maxByOrNull { it.second }?.takeIf { it.second > 0 }?.first ?: ','
    }

    private fun normalizeHeader(raw: String): String =
        raw.trim()
            .trim('"')
            .lowercase(Locale.US)
            .replace(NON_ALNUM_REGEX, "_")
            .trim('_')

    private fun findAnyColumn(headers: List<String>, vararg candidates: String): Int? {
        for (c in candidates) {
            val idx = headers.indexOf(c)
            if (idx >= 0) return idx
        }
        return null
    }

    private fun findFrequencyColumn(headers: List<String>): Pair<Int, Double>? {
        val specs = listOf(
            "frequency_hz" to 1.0,
            "freq_hz" to 1.0,
            "hz" to 1.0,
            "frequency_khz" to 1e3,
            "freq_khz" to 1e3,
            "khz" to 1e3,
            "frequency_mhz" to 1e6,
            "freq_mhz" to 1e6,
            "mhz" to 1e6,
            "frequency_ghz" to 1e9,
            "freq_ghz" to 1e9,
            "ghz" to 1e9,
            "frequency" to 1.0,
            "freq" to 1.0,
        )
        for ((name, mult) in specs) {
            val idx = headers.indexOf(name)
            if (idx >= 0) return idx to mult
        }
        return null
    }

    private fun colDouble(cols: List<String>, idx: Int?): Double? {
        if (idx == null || idx !in cols.indices) return null
        return cols[idx].trim().trim('"').toDoubleOrNull()?.takeIf { it.isFinite() }
    }
}
