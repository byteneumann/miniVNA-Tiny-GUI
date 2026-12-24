package com.minivna.tiny.ui.charts

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

enum class AxisSide {
    LEFT,
    RIGHT,
}

data class AxisRange(
    val min: Double,
    val max: Double,
)

data class AxisSeriesInput(
    val axis: AxisSide,
    val values: List<Double>,
    val fixedMin: Double? = null,
    val fixedMax: Double? = null,
    val softMax: Double? = null,
    val softAbsMax: Double? = null,
    val includeZero: Boolean = false,
)

data class BadgeRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun intersects(other: BadgeRect, margin: Float = 0f): Boolean =
        left < other.right + margin &&
            right + margin > other.left &&
            top < other.bottom + margin &&
            bottom + margin > other.top
}

data class PlacedBadge(
    val rect: BadgeRect,
    val needsLeader: Boolean,
)

data class HorizontalPillInput(
    val anchorX: Float,
    val width: Float,
)

data class PlacedHorizontalPill(
    val index: Int,
    val left: Float,
)

/**
 * Pure Kotlin chart axis math and marker drag helpers.
 */
object ChartMath {

    const val MARKER_DRAG_SPEED_FACTOR: Float = 0.35f
    const val MARKER_HIT_RADIUS_DP: Float = 48f
    const val AUTO_BOTTOM_PAD_FRACTION: Double = 0.08
    const val AUTO_TOP_PAD_FRACTION: Double = 0.22

    fun hasExceededDragThreshold(dx: Float, thresholdPx: Float): Boolean =
        abs(dx) >= thresholdPx

    fun stepReducedDragX(
        currentX: Float,
        fingerDeltaX: Float,
        minX: Float,
        maxX: Float,
        speedFactor: Float = MARKER_DRAG_SPEED_FACTOR,
    ): Float = (currentX + fingerDeltaX * speedFactor).coerceIn(minX, maxX)

    fun niceStep(span: Double, targetTicks: Int = 6): Double {
        if (span <= 0.0 || !span.isFinite()) return 1.0
        val raw = span / targetTicks.toDouble()
        val mag = 10.0.pow(floor(log10(raw)))
        val norm = raw / mag
        val step = when {
            norm > 5.0 -> 10.0
            norm > 2.0 -> 5.0
            norm > 1.0 -> 2.0
            else -> 1.0
        }
        return step * mag
    }

    /**
     * Emits round tick values (`k * niceStep`) strictly inside `[min, max]`, normalizing `-0.0` to `0.0`.
     */
    fun computeGridTicks(min: Double, max: Double, targetTicks: Int = 5): List<Double> {
        if (!min.isFinite() || !max.isFinite() || max <= min) return emptyList()
        val span = max - min
        val step = niceStep(span, targetTicks.coerceAtLeast(1))
        if (!step.isFinite() || step <= 0.0) return emptyList()
        val eps = step * 1e-9
        val startK = ceil((min - eps) / step).toLong()
        val endK = floor((max + eps) / step).toLong()
        val out = ArrayList<Double>()
        var k = startK
        var guard = 0
        while (k <= endK && guard++ < 40) {
            val v = k * step
            out.add(if (abs(v) < eps) 0.0 else v)
            k++
        }
        return out
    }

    private val ANGLE_OFFSETS_RAD = doubleArrayOf(
        0.0,
        Math.toRadians(22.5),
        Math.toRadians(-22.5),
        Math.toRadians(45.0),
        Math.toRadians(-45.0),
        Math.toRadians(67.5),
        Math.toRadians(-67.5),
        Math.toRadians(90.0),
        Math.toRadians(-90.0),
        Math.toRadians(112.5),
        Math.toRadians(-112.5),
        Math.toRadians(135.0),
        Math.toRadians(-135.0),
        Math.toRadians(157.5),
        Math.toRadians(-157.5),
        Math.toRadians(180.0),
    )

    /**
     * Finds a non-overlapping pill rect near `(anchorX, anchorY)`, trying a near ring first
     * (`needsLeader = false`) and then progressive outer leader rings (`needsLeader = true`).
     */
    fun placeNonOverlappingBadge(
        anchorX: Float,
        anchorY: Float,
        centerX: Float,
        centerY: Float,
        badgeW: Float,
        badgeH: Float,
        boundsW: Float,
        boundsH: Float,
        occupied: List<BadgeRect>,
        nearOffsetPx: Float,
        farOffsetPx: Float,
        marginPx: Float = 2f,
    ): PlacedBadge? {
        val dx = anchorX - centerX
        val dy = anchorY - centerY
        val len = hypot(dx, dy)
        val (ux, uy) = if (len > 4f) (dx / len) to (dy / len) else (0.7071f to -0.7071f)

        val minLeft = 2f
        val maxLeft = (boundsW - badgeW - 2f).coerceAtLeast(minLeft)
        val minTop = 2f
        val maxTop = (boundsH - badgeH - 2f).coerceAtLeast(minTop)

        fun tryCandidate(rx: Float, ry: Float, dist: Float, needsLeader: Boolean): PlacedBadge? {
            val cx = anchorX + rx * dist
            val cy = anchorY + ry * dist
            val left = (cx - badgeW / 2f).coerceIn(minLeft, maxLeft)
            val top = (cy - badgeH / 2f).coerceIn(minTop, maxTop)
            val candidate = BadgeRect(left, top, left + badgeW, top + badgeH)
            return if (occupied.none { it.intersects(candidate, marginPx) }) {
                PlacedBadge(candidate, needsLeader)
            } else {
                null
            }
        }

        val nearClearance = (nearOffsetPx * 0.35f).coerceIn(4f, 8f)
        for (ang in ANGLE_OFFSETS_RAD) {
            val c = cos(ang).toFloat()
            val s = sin(ang).toFloat()
            val rx = ux * c - uy * s
            val ry = ux * s + uy * c
            val radialHalf = hypot(rx * (badgeW / 2f), ry * (badgeH / 2f))
            val dist = max(nearOffsetPx, radialHalf + nearClearance)
            tryCandidate(rx, ry, dist, needsLeader = false)?.let { return it }
        }

        val farClearance = (farOffsetPx * 0.35f).coerceIn(10f, 18f)
        val ringStep = max(badgeH + marginPx * 2f, (farOffsetPx - nearOffsetPx).coerceAtLeast(12f))
        val maxDist = hypot(boundsW, boundsH)
        for (ringIdx in 0..10) {
            if (ringIdx > 0 && farOffsetPx + ringIdx * ringStep > maxDist) break
            for (ang in ANGLE_OFFSETS_RAD) {
                val c = cos(ang).toFloat()
                val s = sin(ang).toFloat()
                val rx = ux * c - uy * s
                val ry = ux * s + uy * c
                val radialHalf = hypot(rx * (badgeW / 2f), ry * (badgeH / 2f))
                val dist = max(farOffsetPx, radialHalf + farClearance) + ringIdx * ringStep
                tryCandidate(rx, ry, dist, needsLeader = true)?.let { return it }
            }
        }

        return null
    }

    /**
     * Packs horizontal pills within `[minX, maxX]` without overlap, nudging neighbors left/right
     * before falling back to greedy omission when total width literally exceeds available span.
     */
    fun placeHorizontalPills(
        pills: List<HorizontalPillInput>,
        minX: Float,
        maxX: Float,
        gapPx: Float = 3f,
    ): List<PlacedHorizontalPill> {
        if (pills.isEmpty() || maxX <= minX) return emptyList()
        val sorted = pills.withIndex().sortedBy { it.value.anchorX }
        val lefts = FloatArray(sorted.size) { i ->
            val p = sorted[i].value
            val maxLeft = (maxX - p.width).coerceAtLeast(minX)
            (p.anchorX - p.width / 2f).coerceIn(minX, maxLeft)
        }
        // Push overlapping pills rightward
        for (i in 1 until sorted.size) {
            val minAllowed = lefts[i - 1] + sorted[i - 1].value.width + gapPx
            if (lefts[i] < minAllowed) {
                lefts[i] = minAllowed
            }
        }
        // Clamp right overflow and pull predecessors leftward
        val lastIdx = sorted.lastIndex
        val maxLastLeft = maxX - sorted[lastIdx].value.width
        if (lefts[lastIdx] > maxLastLeft) {
            lefts[lastIdx] = maxLastLeft
            for (i in lastIdx - 1 downTo 0) {
                val maxAllowed = lefts[i + 1] - sorted[i].value.width - gapPx
                if (lefts[i] > maxAllowed) {
                    lefts[i] = maxAllowed
                }
            }
        }
        if (lefts.first() >= minX - 1e-3f && lefts[lastIdx] + sorted[lastIdx].value.width <= maxX + 1e-3f) {
            return sorted.indices.map { i ->
                PlacedHorizontalPill(index = sorted[i].index, left = lefts[i])
            }
        }
        // Total widths + gaps exceed available span: greedily keep non-overlapping pills left-to-right
        val kept = ArrayList<PlacedHorizontalPill>(sorted.size)
        var cursorEnd = Float.NEGATIVE_INFINITY
        for ((origIdx, p) in sorted) {
            val maxLeft = maxX - p.width
            if (maxLeft < minX - 1e-3f) continue
            val ideal = (p.anchorX - p.width / 2f).coerceIn(minX, maxLeft)
            val candidate = if (kept.isEmpty()) ideal else max(ideal, cursorEnd + gapPx)
            if (candidate <= maxLeft + 1e-3f) {
                kept.add(PlacedHorizontalPill(index = origIdx, left = candidate))
                cursorEnd = candidate + p.width
            }
        }
        return kept
    }

    fun formatAxisTick(value: Double, span: Double): String {
        if (!value.isFinite()) return "0"
        val a = abs(value)
        if (a >= 1e6) {
            val raw = String.format(Locale.US, "%.1f", value / 1e6).trimEnd('0').trimEnd('.')
            return if (raw == "-0") "0" else "${raw}M"
        }
        if (a >= 1e4) {
            val raw = String.format(Locale.US, "%.1f", value / 1e3).trimEnd('0').trimEnd('.')
            return if (raw == "-0") "0" else "${raw}k"
        }
        val dec = when {
            span < 0.2 -> 3
            span < 5.0 -> 2
            else -> 1
        }
        val raw = String.format(Locale.US, "%.${dec}f", value)
        val trimmed = if (raw.contains('.')) raw.trimEnd('0').trimEnd('.') else raw
        return if (trimmed == "-0") "0" else trimmed
    }

    fun normalizedZeroFraction(range: AxisRange): Double? {
        val span = range.max - range.min
        if (!span.isFinite() || span <= 1e-12) return null
        if (range.min >= 0.0 || range.max <= 0.0) return null
        return (0.0 - range.min) / span
    }

    fun computeAxisRange(seriesList: List<AxisSeriesInput>, axis: AxisSide): AxisRange? {
        val active = seriesList.filter { it.axis == axis }
        if (active.isEmpty()) return null

        val includeZero = active.any { it.includeZero }
        var minVal = Double.POSITIVE_INFINITY
        var maxVal = Double.NEGATIVE_INFINITY
        var fixedMin: Double? = null
        var fixedMax: Double? = null
        var softMax: Double? = null
        var softAbsMax: Double? = null
        var finiteCount = 0

        for (t in active) {
            if (t.fixedMin != null) fixedMin = t.fixedMin
            if (t.fixedMax != null) fixedMax = t.fixedMax
            if (t.softMax != null) {
                softMax = if (softMax == null) t.softMax else max(softMax, t.softMax)
            }
            if (t.softAbsMax != null) {
                softAbsMax = if (softAbsMax == null) t.softAbsMax else max(softAbsMax, t.softAbsMax)
            }
            for (v in t.values) {
                if (v.isFinite()) {
                    finiteCount++
                    if (v < minVal) minVal = v
                    if (v > maxVal) maxVal = v
                }
            }
        }

        if (finiteCount == 0 || !minVal.isFinite() || !maxVal.isFinite()) return AxisRange(0.0, 1.0)

        if (softMax != null) {
            val vals = DoubleArray(finiteCount)
            var idx = 0
            for (t in active) {
                for (v in t.values) {
                    if (v.isFinite()) {
                        vals[idx++] = v
                    }
                }
            }
            vals.sort()
            val p10 = vals[floor(0.1 * (vals.size - 1)).toInt()]
            val p95 = vals[floor(0.95 * (vals.size - 1)).toInt()]
            maxVal = if (p10 < softMax) {
                min(maxVal, softMax)
            } else {
                min(maxVal, max(max(p95 * 1.15, p10 * 1.2), minVal + 1.0))
            }
        }

        if (softAbsMax != null && fixedMin == null && fixedMax == null) {
            val absVals = DoubleArray(finiteCount)
            var idx = 0
            for (t in active) {
                for (v in t.values) {
                    if (v.isFinite()) {
                        absVals[idx++] = abs(v)
                    }
                }
            }
            absVals.sort()
            val p10 = absVals[floor(0.10 * (absVals.size - 1)).toInt()]
            val p90 = absVals[floor(0.90 * (absVals.size - 1)).toInt()]
            val cap = if (p10 < softAbsMax) softAbsMax else max(max(p90 * 1.15, p10 * 1.2), 1.0)
            minVal = max(minVal, -cap)
            maxVal = min(maxVal, cap)
        }

        if (includeZero) {
            if (minVal > 0.0) minVal = 0.0
            if (maxVal < 0.0) maxVal = 0.0
        }

        if (fixedMin != null) minVal = fixedMin
        if (fixedMax != null) maxVal = fixedMax
        if (maxVal < minVal) maxVal = minVal

        if (kotlin.math.abs(maxVal - minVal) < 1e-6) {
            when {
                fixedMin != null && fixedMax == null -> {
                    minVal = fixedMin
                    maxVal = minVal + 2.0
                }

                fixedMax != null && fixedMin == null -> {
                    maxVal = fixedMax
                    minVal = maxVal - 2.0
                }

                else -> {
                    minVal -= 1.0
                    maxVal += 1.0
                }
            }
        } else {
            val rawSpan = maxVal - minVal
            if (fixedMin == null) minVal -= rawSpan * AUTO_BOTTOM_PAD_FRACTION
            if (fixedMax == null) maxVal += rawSpan * AUTO_TOP_PAD_FRACTION
        }

        return AxisRange(min = minVal, max = maxVal)
    }
}
