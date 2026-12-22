package com.minivna.tiny.dsp

import com.minivna.tiny.ui.format.RfFormatters

enum class CalScopeMode(val label: String) {
    BLOCKS("Blocks"),
    CUSTOM("Custom"),
}

data class CalBlockDef(
    val id: String,
    val label: String,
    val shortLabel: String,
    val rangeLabel: String,
    val startHz: Long,
    val stopHz: Long,
)

/**
 * Contiguous, gap-free calibration blocks covering the miniVNA Tiny 1 MHz – 3 GHz range.
 *
 * Block edges (30M, 100M, 300M, 1000M, 2000M) keep every amateur band (160m–13cm), the
 * 100–200 MHz I/Q auto-calibration range, and both oscillator switch points (1045 MHz, 1525 MHz)
 * cleanly inside a single block.
 */
object CalibrationBlocks {
    const val DEFAULT_POINTS_PER_BLOCK = 400
    const val DEFAULT_OVERSCANS = 2
    const val IQ_AUTOCAL_BLOCK_ID = "vhf"
    const val IQ_AUTOCAL_START_HZ = 100_000_000L
    const val IQ_AUTOCAL_STOP_HZ = 200_000_000L

    val ALL: List<CalBlockDef> = listOf(
        CalBlockDef("hf", "HF", "HF", "1–30M", 1_000_000L, 30_000_000L),
        CalBlockDef("low_vhf", "Low VHF", "Low VHF", "30–100M", 30_000_000L, 100_000_000L),
        CalBlockDef("vhf", "VHF", "VHF", "100–300M", 100_000_000L, 300_000_000L),
        CalBlockDef("uhf", "UHF", "UHF", "300M–1G", 300_000_000L, 1_000_000_000L),
        CalBlockDef("shf_1_2g", "1–2 GHz", "1–2G", "1–2G", 1_000_000_000L, 2_000_000_000L),
        CalBlockDef("shf_2_3g", "2–3 GHz", "2–3G", "2–3G", 2_000_000_000L, 3_000_000_000L),
    )

    val ALL_IDS: Set<String> = ALL.map { it.id }.toSet()
    val HF_TO_UHF_IDS: Set<String> = setOf("hf", "low_vhf", "vhf", "uhf")
    val HF_ONLY_IDS: Set<String> = setOf("hf")

    fun findById(id: String): CalBlockDef? = ALL.firstOrNull { it.id == id }

    fun orderedSelected(selectedIds: Set<String>): List<CalBlockDef> =
        ALL.filter { it.id in selectedIds }

    /**
     * Sorts and merges overlapping or exactly touching `[startHz, stopHz]` intervals.
     */
    fun mergeContiguousIntervals(intervals: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
        if (intervals.isEmpty()) return emptyList()
        val sorted = intervals
            .map { (a, b) -> if (a <= b) a to b else b to a }
            .sortedWith(compareBy({ it.first }, { it.second }))
        val merged = mutableListOf<Pair<Long, Long>>()
        var cur = sorted[0]
        for (idx in 1 until sorted.size) {
            val next = sorted[idx]
            if (next.first <= cur.second) {
                cur = cur.first to maxOf(cur.second, next.second)
            } else {
                merged.add(cur)
                cur = next
            }
        }
        merged.add(cur)
        return merged
    }

    /**
     * Returns true iff `[startHz, stopHz]` is 100% contained within a single contiguous merged
     * interval (no uncalibrated gaps or tail extrapolation allowed).
     */
    fun coversRange(intervals: List<Pair<Long, Long>>, startHz: Long, stopHz: Long): Boolean {
        val lo = minOf(startHz, stopHz)
        val hi = maxOf(startHz, stopHz)
        return mergeContiguousIntervals(intervals).any { (a, b) -> lo >= a && hi <= b }
    }

    fun formatCoverageSummary(
        blockIds: Collection<String>,
        fallbackStartHz: Long? = null,
        fallbackStopHz: Long? = null,
    ): String {
        val ordered = ALL.filter { it.id in blockIds }
        if (ordered.isNotEmpty()) {
            val total = ALL.size
            if (ordered.size == total) {
                return "$total/$total (1M–3G)"
            }
            val merged = mergeContiguousIntervals(ordered.map { it.startHz to it.stopHz })
            return if (merged.size == 1) {
                val (s, e) = merged[0]
                "${ordered.size}/$total (${RfFormatters.formatFreqShort(s.toDouble())}–${RfFormatters.formatFreqShort(e.toDouble())})"
            } else if (ordered.size <= 3) {
                "${ordered.size}/$total (${ordered.joinToString(", ") { it.shortLabel }})"
            } else {
                "${ordered.size}/$total blocks"
            }
        }
        if (fallbackStartHz != null && fallbackStopHz != null) {
            return "${RfFormatters.formatFreqShort(fallbackStartHz.toDouble())}–${RfFormatters.formatFreqShort(fallbackStopHz.toDouble())}"
        }
        return "Not calibrated"
    }
}
