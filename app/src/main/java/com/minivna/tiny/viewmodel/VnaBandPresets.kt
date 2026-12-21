package com.minivna.tiny.viewmodel

import kotlin.math.abs

enum class PlotViewMode(val label: String) {
    SPLIT("Split"),
    PLOT("Plot"),
    SMITH("Smith"),
}

enum class RlcDisplayMode(val label: String) {
    SPLIT("Split"),
    PLOT("Plot"),
    SMITH("Smith"),
    INFO("Info"),
}

enum class SwrScaleMode(val label: String, val maxSwr: Double?) {
    AUTO("Auto", null),
    MAX_3("≤3", 3.0),
    MAX_6("≤6", 6.0),
    MAX_10("≤10", 10.0),
    ;

    fun next(): SwrScaleMode = entries[(ordinal + 1) % entries.size]
}

enum class DbScaleMode(val label: String, val minDb: Double?, val maxDb: Double?) {
    AUTO("Auto", null, null),
    DB_30("-30dB", -30.0, 0.0),
    DB_60("-60dB", -60.0, 0.0),
    ;

    fun next(): DbScaleMode = entries[(ordinal + 1) % entries.size]
}

enum class ImpedanceScaleMode(val label: String, val minOhm: Double?, val maxOhm: Double?) {
    AUTO("Auto", null, null),
    OHM_10("±10Ω", -10.0, 10.0),
    OHM_100("±100Ω", -100.0, 100.0),
    OHM_1000("±1000Ω", -1000.0, 1000.0),
    ;

    fun next(): ImpedanceScaleMode = entries[(ordinal + 1) % entries.size]
}

data class BandPreset(
    val shortLabel: String,
    val label: String,
    val startMhz: String,
    val stopMhz: String,
    val sweepSteps: String,
    val calSteps: String,
)

object VnaBandPresets {
    val HF = BandPreset(
        shortLabel = "HF",
        label = "HF (1–40 MHz)",
        startMhz = "1",
        stopMhz = "40",
        sweepSteps = "300",
        calSteps = "500",
    )
    val VHF = BandPreset(
        shortLabel = "VHF",
        label = "VHF (100–180 MHz)",
        startMhz = "100",
        stopMhz = "180",
        sweepSteps = "300",
        calSteps = "500",
    )
    val UHF = BandPreset(
        shortLabel = "UHF",
        label = "UHF (350–530 MHz)",
        startMhz = "350",
        stopMhz = "530",
        sweepSteps = "300",
        calSteps = "500",
    )
    val FULL = BandPreset(
        shortLabel = "1–3G",
        label = "Full (1–3000 MHz)",
        startMhz = "1",
        stopMhz = "3000",
        sweepSteps = "600",
        calSteps = "1000",
    )

    val STANDARD_BANDS: List<BandPreset> = listOf(HF, VHF, UHF, FULL)

    fun matchingShortLabel(startMhz: String, stopMhz: String): String? {
        val start = startMhz.toDoubleOrNull() ?: return null
        val stop = stopMhz.toDoubleOrNull() ?: return null
        return STANDARD_BANDS.firstOrNull { preset ->
            val pStart = preset.startMhz.toDouble()
            val pStop = preset.stopMhz.toDouble()
            abs(start - pStart) < 1e-6 && abs(stop - pStop) < 1e-6
        }?.shortLabel
    }
}

/**
 * Picks a sample index in the largest open gap away from all [existingIndices]
 * and clear of chart edges so newly spawned markers are easy to grab and drag.
 */
fun findBestNewMarkerIndex(existingIndices: Collection<Int>, sampleCount: Int): Int {
    if (sampleCount <= 1) return 0
    val last = sampleCount - 1
    val center = last / 2
    if (existingIndices.isEmpty()) return center
    val margin = (last * 0.10).toInt().coerceAtLeast(1).coerceAtMost(last / 4)
    val lo = margin.coerceAtMost(last)
    val hi = (last - margin).coerceAtLeast(lo)

    var bestIdx = center
    var bestMinDist = -1
    var bestCenterDist = Int.MAX_VALUE
    for (candidate in lo..hi) {
        val minDist = existingIndices.minOf { abs(candidate - it) }
        val centerDist = abs(candidate - center)
        if (minDist > bestMinDist || (minDist == bestMinDist && centerDist < bestCenterDist)) {
            bestMinDist = minDist
            bestCenterDist = centerDist
            bestIdx = candidate
        }
    }
    return bestIdx
}
