package com.minivna.tiny.format

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

object RfFormatters {

    const val HALF_SPACE: String = "\u2009"

    fun parseDecimalOrNull(text: String): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

    fun formatFreq(hz: Long?): String {
        if (hz == null) return "—"
        return formatFreq(hz.toDouble())
    }

    fun formatFreq(hz: Double?): String {
        if (hz == null || !hz.isFinite()) return "—"
        val a = abs(hz)
        return when {
            a >= 1e9 -> String.format(Locale.US, "%.3f GHz", hz / 1e9)
            a >= 1e6 -> String.format(Locale.US, "%.3f MHz", hz / 1e6)
            a >= 1e3 -> String.format(Locale.US, "%.3f kHz", hz / 1e3)
            else -> "${hz.roundToLong()} Hz"
        }
    }

    fun formatFreqCompact(hz: Long?): String {
        if (hz == null) return "—"
        return formatFreqCompact(hz.toDouble())
    }

    fun formatFreqCompact(hz: Double?): String {
        if (hz == null || !hz.isFinite()) return "—"
        val a = abs(hz)
        return when {
            a >= 1e9 -> String.format(Locale.US, "%.3fG", hz / 1e9)
            a >= 1e6 -> String.format(Locale.US, "%.3fM", hz / 1e6)
            a >= 1e3 -> String.format(Locale.US, "%.3fk", hz / 1e3)
            else -> "${hz.roundToLong()}Hz"
        }
    }

    fun formatFreqShort(hz: Double?): String {
        if (hz == null || !hz.isFinite()) return "—"
        val a = abs(hz)
        return when {
            a >= 1e9 -> {
                val raw = String.format(Locale.US, "%.2f", hz / 1e9).trimEnd('0').trimEnd('.')
                "${raw}G"
            }
            a >= 1e6 -> {
                val raw = String.format(Locale.US, "%.1f", hz / 1e6).trimEnd('0').trimEnd('.')
                "${raw}M"
            }
            a >= 1e3 -> {
                val raw = String.format(Locale.US, "%.0f", hz / 1e3)
                "${raw}k"
            }
            else -> "${hz.roundToLong()}Hz"
        }
    }

    fun formatEng(value: Double?, unit: String = ""): String {
        if (value == null || !value.isFinite()) return "—"
        val a = abs(value)
        val raw = when {
            a >= 1e9 -> String.format(Locale.US, "%.3f G%s", value / 1e9, unit)
            a >= 1e6 -> String.format(Locale.US, "%.3f M%s", value / 1e6, unit)
            a >= 1e3 -> String.format(Locale.US, "%.3f k%s", value / 1e3, unit)
            a >= 1.0 -> String.format(Locale.US, "%.3f %s", value, unit)
            a >= 1e-3 -> String.format(Locale.US, "%.3f m%s", value * 1e3, unit)
            a >= 1e-6 -> String.format(Locale.US, "%.3f µ%s", value * 1e6, unit)
            a >= 1e-9 -> String.format(Locale.US, "%.3f n%s", value * 1e9, unit)
            a >= 1e-12 -> String.format(Locale.US, "%.2f p%s", value * 1e12, unit)
            else -> String.format(Locale.US, "%.2f f%s", value * 1e15, unit)
        }
        return raw.trim()
    }

    fun formatGenFreqInput(freqHz: Long): String {
        val clamped = freqHz.coerceIn(1_000_000L, 3_000_000_000L)
        if (clamped % 1_000L == 0L) {
            return String.format(Locale.US, "%.3f", clamped / 1e6)
        }
        val raw = String.format(Locale.US, "%.6f", clamped / 1e6)
        val dot = raw.indexOf('.')
        if (dot < 0) return raw
        var end = raw.length
        val minEnd = dot + 4 // keep at least 3 decimal places
        while (end > minEnd && raw[end - 1] == '0') {
            end--
        }
        return raw.substring(0, end)
    }

    fun formatOhmsCompact(value: Double, signed: Boolean = false): String {
        if (!value.isFinite()) return "—"
        val normalized = if (value == 0.0) 0.0 else value
        val a = abs(normalized)
        return when {
            a >= 1e6 -> String.format(Locale.US, if (signed) "%+.2fMΩ" else "%.2fMΩ", normalized / 1e6)
            a >= 1e3 -> String.format(Locale.US, if (signed) "%+.2fkΩ" else "%.2fkΩ", normalized / 1e3)
            else -> String.format(Locale.US, if (signed) "%+.1fΩ" else "%.1fΩ", normalized)
        }
    }

    fun formatSigned(value: Double, decimals: Int = 1): String =
        if (value.isFinite()) String.format(Locale.US, "%+.${decimals}f", value) else "—"

    fun formatFixed(value: Double, decimals: Int = 2): String =
        if (value.isFinite()) String.format(Locale.US, "%.${decimals}f", value) else "—"

    fun formatSwr(swr: Double): String = formatFixed(swr, 1)
}
