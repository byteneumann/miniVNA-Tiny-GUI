package com.minivna.tiny.dsp

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt

data class CoaxTlPreset(
    val id: String,
    val name: String,
    val z0Hf: Double,
    val vfHf: Double,
    val k0: Double,
    val k1: Double,
    val k2: Double,
)

data class TransmissionLineParams(
    val z0: Complex,
    val correctedVf: Double,
    val lossDb: Double,
    val gamma: Complex,
)

/**
 * Lossy transmission line parameters and ZIZL coax transform / inverse de-embedding.
 */
object TransmissionLineZizl {
    const val TL_SL = 983.571056430446 // Speed of light in ft/us (MHz * ft)
    const val TL_SL_FPS = 9.83571056430446e8 // Speed of light in ft/s
    const val FEET_PER_METER = 1.0 / 0.3048
    val TL_NEPER = 20.0 / ln(10.0) // ~8.685889638 dB/Np

    fun kPer100FtTo100M(kPer100Ft: Double): Double = kPer100Ft * FEET_PER_METER

    fun kPer100MTo100Ft(kPer100M: Double): Double = kPer100M / FEET_PER_METER

    fun formatMetricK(kPer100Ft: Double): String {
        val metric = kPer100FtTo100M(kPer100Ft)
        val raw = if (abs(metric) >= 0.05) {
            String.format(Locale.US, "%.3f", metric)
        } else {
            String.format(Locale.US, "%.4f", metric)
        }
        return raw.trimEnd('0').trimEnd('.').ifEmpty { "0" }
    }

    val COAX_TL_PRESETS = listOf(
        CoaxTlPreset(id = "rg58", name = "RG-58", z0Hf = 50.0, vfHf = 0.66, k0 = 0.04, k1 = 0.35, k2 = 0.001),
        CoaxTlPreset(id = "rg213", name = "RG-213", z0Hf = 50.0, vfHf = 0.66, k0 = 0.02, k1 = 0.16, k2 = 0.0008),
        CoaxTlPreset(id = "rg316", name = "RG-316", z0Hf = 50.0, vfHf = 0.70, k0 = 0.06, k1 = 0.75, k2 = 0.0015),
        CoaxTlPreset(id = "lmr400", name = "LMR-400", z0Hf = 50.0, vfHf = 0.85, k0 = 0.01, k1 = 0.12, k2 = 0.0003),
    )

    fun getTransmissionLineParams(
        freqMHz: Double,
        lenFt: Double,
        z0Hf: Double = 50.0,
        vfHf: Double = 0.66,
        k1: Double = 0.0,
        k2: Double = 0.0,
        k0: Double = 0.0,
    ): TransmissionLineParams {
        require(freqMHz.isFinite() && freqMHz > 0.0) { "Frequency must be positive and finite" }
        require(z0Hf.isFinite() && z0Hf > 0.0) { "z0Hf must be positive and finite" }
        require(vfHf.isFinite() && vfHf > 0.0 && vfHf <= 1.0) { "vfHf must be in (0, 1]" }
        val rDc = 2.0 * (k0 / 100.0 / TL_NEPER) * z0Hf
        val rHf = 2.0 * ((k1 / 100.0 / TL_NEPER) * sqrt(freqMHz)) * z0Hf
        val lHf = z0Hf / (TL_SL_FPS * vfHf)
        val gHf = (2.0 * ((k2 / 100.0 / TL_NEPER) * freqMHz)) / z0Hf
        val cHf = 1.0 / (z0Hf * TL_SL_FPS * vfHf)
        val w = 2.0 * PI * freqMHz * 1e6

        val rHfComplex = Complex(rHf, rHf)
        val zInt = ((rHfComplex * rHfComplex) + Complex(rDc * rDc, 0.0)).sqrt()
        val rjwL = Complex(0.0, w * lHf) + zInt
        val gjwC = Complex(gHf, w * cHf)

        val z0 = (rjwL / gjwC).sqrt()
        val gamma = (rjwL * gjwC).sqrt()
        val correctedVf = if (gamma.im.isFinite() && abs(gamma.im) > 1e-18) {
            w / (TL_SL_FPS * gamma.im)
        } else {
            vfHf
        }
        val lossDb = gamma.re * TL_NEPER * lenFt

        return TransmissionLineParams(
            z0 = z0,
            correctedVf = correctedVf,
            lossDb = lossDb,
            gamma = gamma,
        )
    }

    /**
     * Transform load impedance Z_load through a lossy coax line of length [lenFt] to input impedance Z_in.
     */
    fun transformImpedanceZizl(
        zLoad: Complex,
        freqHz: Double,
        lenFt: Double,
        z0Hf: Double = 50.0,
        vfHf: Double = 0.66,
        k1: Double = 0.0,
        k2: Double = 0.0,
        k0: Double = 0.0,
    ): Complex {
        val freqMHz = freqHz / 1e6
        val params = getTransmissionLineParams(
            freqMHz = freqMHz,
            lenFt = lenFt,
            z0Hf = z0Hf,
            vfHf = vfHf,
            k1 = k1,
            k2 = k2,
            k0 = k0,
        )
        val alphaL = (params.lossDb / TL_NEPER).coerceIn(-350.0, 350.0)
        val betaL = ((2.0 * PI * freqMHz) / (TL_SL * params.correctedVf)) * lenFt

        val cosB = cos(betaL)
        val sinB = sin(betaL)
        val coshA = cosh(alphaL)
        val sinhA = sinh(alphaL)

        val sinhGL = Complex(cosB * sinhA, sinB * coshA)
        val coshGL = Complex(cosB * coshA, sinB * sinhA)

        val num = (zLoad * coshGL) + (params.z0 * sinhGL)
        val den = (params.z0 * coshGL) + (zLoad * sinhGL)
        return params.z0 * (num / den)
    }

    /**
     * De-embed a feedline from measured input impedance [zMeasured] back to the antenna/DUT port
     * by transforming through negative length (`-lenFt`).
     */
    fun deembedImpedanceZizl(
        zMeasured: Complex,
        freqHz: Double,
        lenFt: Double,
        z0Hf: Double = 50.0,
        vfHf: Double = 0.66,
        k1: Double = 0.0,
        k2: Double = 0.0,
        k0: Double = 0.0,
    ): Complex = transformImpedanceZizl(
        zLoad = zMeasured,
        freqHz = freqHz,
        lenFt = -lenFt,
        z0Hf = z0Hf,
        vfHf = vfHf,
        k1 = k1,
        k2 = k2,
        k0 = k0,
    )

    /**
     * De-embed an entire [S11SweepResult] back through a coax feedline of length [lenFt].
     */
    fun deembedS11Sweep(
        sweep: S11SweepResult,
        lenFt: Double,
        z0Hf: Double = 50.0,
        vfHf: Double = 0.66,
        k0: Double = 0.0,
        k1: Double = 0.0,
        k2: Double = 0.0,
        z0Ref: Complex = Complex(50.0, 0.0),
    ): S11SweepResult {
        if (!lenFt.isFinite() || lenFt <= 0.0 ||
            !z0Hf.isFinite() || z0Hf <= 0.0 ||
            !vfHf.isFinite() || vfHf <= 0.0 || vfHf > 1.0
        ) {
            return sweep
        }
        val deembedded = sweep.samples.map { s ->
            if (s.frequencyHz <= 0L) return@map s
            val zDut = deembedImpedanceZizl(
                zMeasured = Complex(s.r, s.x),
                freqHz = s.frequencyHz.toDouble(),
                lenFt = lenFt,
                z0Hf = z0Hf,
                vfHf = vfHf,
                k1 = k1,
                k2 = k2,
                k0 = k0,
            )
            if (!zDut.re.isFinite() || !zDut.im.isFinite()) return@map s
            val r = max(zDut.re, 0.0)
            val x = zDut.im
            val zMag = hypot(r, x)
            val zClean = Complex(r, x)
            val gammaRaw = (zClean - z0Ref) / (zClean + z0Ref)
            if (!gammaRaw.re.isFinite() || !gammaRaw.im.isFinite()) return@map s
            val magRaw = gammaRaw.abs()
            if (!magRaw.isFinite()) return@map s
            val mag = min(magRaw, 1.0)
            val phaseDeg = wrapPhase180(gammaRaw.argDeg())
            val returnLossDb = max(20.0 * log10(max(mag, 1e-6)), -120.0)
            val swr = if (mag >= 0.998) 999.9 else min((1.0 + mag) / (1.0 - mag), 999.9)
            val gammaCorr = Complex.fromPolar(mag, phaseDeg * PI / 180.0)
            s.copy(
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
        return sweep.copy(samples = deembedded)
    }
}
