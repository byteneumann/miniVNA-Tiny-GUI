package com.minivna.tiny.dsp

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt as mathSqrt

/**
 * Immutable complex number with arithmetic, principal square root, and polar helpers.
 */
data class Complex(val re: Double, val im: Double = 0.0) {

    operator fun plus(other: Complex): Complex =
        Complex(re + other.re, im + other.im)

    operator fun minus(other: Complex): Complex =
        Complex(re - other.re, im - other.im)

    operator fun times(other: Complex): Complex =
        Complex(
            re * other.re - im * other.im,
            re * other.im + im * other.re,
        )

    operator fun div(other: Complex): Complex {
        val denom = other.re * other.re + other.im * other.im
        if (denom < 1e-24) return ZERO
        return Complex(
            (re * other.re + im * other.im) / denom,
            (im * other.re - re * other.im) / denom,
        )
    }

    fun scale(s: Double): Complex = Complex(re * s, im * s)

    fun abs(): Double = hypot(re, im)

    fun argRad(): Double = atan2(im, re)

    fun argDeg(): Double = atan2(im, re) * 180.0 / PI

    /**
     * Principal complex square root matching Apache Commons Math Complex.sqrt().
     */
    fun sqrt(): Complex {
        val r = hypot(re, im)
        if (r == 0.0) return ZERO
        val realPart = mathSqrt(0.5 * (r + re))
        val imagMag = mathSqrt(max(0.0, 0.5 * (r - re)))
        return Complex(realPart, if (im < 0.0) -imagMag else imagMag)
    }

    companion object {
        val ZERO = Complex(0.0, 0.0)
        val ONE = Complex(1.0, 0.0)

        fun fromPolar(mag: Double, rad: Double): Complex =
            Complex(mag * cos(rad), mag * sin(rad))

        fun lerp(a: Complex, b: Complex, t: Double): Complex =
            Complex(a.re + t * (b.re - a.re), a.im + t * (b.im - a.im))
    }
}

/**
 * Wrap angle in degrees into `(-180.0, 180.0]` using +/- 360 degree steps.
 */
fun wrapPhase180(deg: Double): Double {
    var p = ((((deg + 180.0) % 360.0) + 360.0) % 360.0) - 180.0
    if (p <= -180.0) {
        p += 360.0
    }
    return if (p == 0.0) 0.0 else p
}
