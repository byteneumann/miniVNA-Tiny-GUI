package com.minivna.tiny.viewmodel

import com.minivna.tiny.dsp.AntennaCheckAnalysis
import com.minivna.tiny.dsp.S11SweepResult
import com.minivna.tiny.ui.format.RfFormatters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

enum class AmateurBandCategory {
    HF,
    VHF_UHF,
}

data class AmateurBandDef(
    val id: String,
    val label: String,
    val startMhz: Double,
    val stopMhz: Double,
    val category: AmateurBandCategory,
) {
    val startHz: Long get() = (startMhz * 1_000_000.0).roundToLong()
    val stopHz: Long get() = (stopMhz * 1_000_000.0).roundToLong()
    val startMhzText: String get() = formatBandMhz(startMhz)
    val stopMhzText: String get() = formatBandMhz(stopMhz)
    val spanCompactText: String get() = "${formatBandMhz(startMhz)}–${formatBandMhz(stopMhz)}M"
}

private fun formatBandMhz(mhz: Double): String =
    String.format(Locale.US, "%.3f", mhz).trimEnd('0').trimEnd('.')

/**
 * Standard IARU Region 1 amateur radio bands for Antenna Check and Multi-Band sweeps.
 */
object AmateurBands {
    val ALL: List<AmateurBandDef> = listOf(
        AmateurBandDef("160m", "160m", 1.81, 2.0, AmateurBandCategory.HF),
        AmateurBandDef("80m", "80m", 3.5, 3.8, AmateurBandCategory.HF),
        AmateurBandDef("40m", "40m", 7.0, 7.2, AmateurBandCategory.HF),
        AmateurBandDef("30m", "30m", 10.1, 10.15, AmateurBandCategory.HF),
        AmateurBandDef("20m", "20m", 14.0, 14.35, AmateurBandCategory.HF),
        AmateurBandDef("17m", "17m", 18.068, 18.168, AmateurBandCategory.HF),
        AmateurBandDef("15m", "15m", 21.0, 21.45, AmateurBandCategory.HF),
        AmateurBandDef("12m", "12m", 24.89, 24.99, AmateurBandCategory.HF),
        AmateurBandDef("10m", "10m", 28.0, 29.7, AmateurBandCategory.HF),
        AmateurBandDef("6m", "6m", 50.0, 52.0, AmateurBandCategory.VHF_UHF),
        AmateurBandDef("2m", "2m", 144.0, 146.0, AmateurBandCategory.VHF_UHF),
        AmateurBandDef("70cm", "70cm", 430.0, 440.0, AmateurBandCategory.VHF_UHF),
        AmateurBandDef("23cm", "23cm", 1240.0, 1300.0, AmateurBandCategory.VHF_UHF),
        AmateurBandDef("13cm", "13cm", 2300.0, 2450.0, AmateurBandCategory.VHF_UHF),
    )

    val HF_BAND_IDS: Set<String> =
        ALL.filter { it.category == AmateurBandCategory.HF }.map { it.id }.toSet()

    val HF_CORE_BAND_IDS: Set<String> = setOf("40m", "20m", "15m", "10m")

    val VHF_UHF_BAND_IDS: Set<String> =
        ALL.filter { it.category == AmateurBandCategory.VHF_UHF }.map { it.id }.toSet()

    val DEFAULT_MULTIBAND_IDS: Set<String> =
        setOf("80m", "40m", "30m", "20m", "17m", "15m", "12m", "10m")

    fun findById(id: String): AmateurBandDef? = ALL.firstOrNull { it.id == id }

    fun findMatchingRange(startMhz: String, stopMhz: String): AmateurBandDef? {
        val s = startMhz.trim().toDoubleOrNull() ?: return null
        val e = stopMhz.trim().toDoubleOrNull() ?: return null
        return ALL.firstOrNull { abs(it.startMhz - s) < 1e-4 && abs(it.stopMhz - e) < 1e-4 }
    }
}

enum class MultiBandStatus {
    PENDING,
    SCANNING,
    OK,
    PARTIAL,
    HIGH,
}

data class MultiBandEntryResult(
    val band: AmateurBandDef,
    val sweep: S11SweepResult,
    val analysis: AntennaCheckAnalysis,
    val okThresholdSwr: Double,
) {
    val status: MultiBandStatus
        get() = when {
            analysis.worstSwr <= okThresholdSwr -> MultiBandStatus.OK
            analysis.minSwr <= okThresholdSwr -> MultiBandStatus.PARTIAL
            else -> MultiBandStatus.HIGH
        }
}

fun formatSwrCompact(swr: Double): String = when {
    !swr.isFinite() || swr >= 10.0 -> ">10"
    swr < 3.0 -> String.format(Locale.US, "%.2f", swr)
    else -> String.format(Locale.US, "%.1f", swr)
}

fun formatMultiBandHeadline(
    result: MultiBandEntryResult?,
    isScanning: Boolean = false,
): Pair<String, MultiBandStatus> {
    if (isScanning) return "..." to MultiBandStatus.SCANNING
    if (result == null) return "—" to MultiBandStatus.PENDING
    return when (result.status) {
        MultiBandStatus.OK -> "OK" to MultiBandStatus.OK
        MultiBandStatus.PARTIAL -> {
            val lo = formatSwrCompact(result.analysis.minSwr)
            val hi = formatSwrCompact(result.analysis.worstSwr)
            "$lo–$hi" to MultiBandStatus.PARTIAL
        }
        MultiBandStatus.HIGH -> formatSwrCompact(result.analysis.minSwr) to MultiBandStatus.HIGH
        MultiBandStatus.SCANNING -> "..." to MultiBandStatus.SCANNING
        MultiBandStatus.PENDING -> "—" to MultiBandStatus.PENDING
    }
}

fun formatMultiBandSubline(result: MultiBandEntryResult?): String {
    if (result == null) return ""
    return when (result.status) {
        MultiBandStatus.OK ->
            "${formatSwrCompact(result.analysis.minSwr)}–${formatSwrCompact(result.analysis.worstSwr)}"
        MultiBandStatus.PARTIAL, MultiBandStatus.HIGH ->
            "min @ ${RfFormatters.formatFreqShort(result.analysis.minSwrFreqHz.toDouble())}"
        MultiBandStatus.SCANNING, MultiBandStatus.PENDING -> ""
    }
}
