package com.minivna.tiny.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minivna.tiny.dsp.S11Point
import com.minivna.tiny.ui.theme.VnaTheme
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

@Composable
fun SmithChart(
    samples: List<S11Point>,
    markers: List<ChartMarker> = emptyList(),
    activeMarkerId: Int = 1,
    onMarkerMove: ((markerId: Int, index: Int) -> Unit)? = null,
    onMarkerSelect: ((markerId: Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
    resonanceIndices: List<Int> = emptyList(),
    resonances: List<ResonanceAnnotation> = emptyList(),
    referenceSamples: List<S11Point> = emptyList(),
) {
    val colors = VnaTheme.colors
    val textMeasurer = rememberTextMeasurer()
    var draggingMarkerId by remember { mutableStateOf<Int?>(null) }

    val latestSamples by rememberUpdatedState(samples)
    val latestMarkers by rememberUpdatedState(markers)
    val latestActiveId by rememberUpdatedState(activeMarkerId)
    val latestOnMove by rememberUpdatedState(onMarkerMove)
    val latestOnSelect by rememberUpdatedState(onMarkerSelect)

    val labelStyle = remember(colors.smithLabel) {
        TextStyle(color = colors.smithLabel, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
    }
    val resonanceBadgeStyle = remember(colors.chartResonanceText) {
        TextStyle(
            color = colors.chartResonanceText,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
        )
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(colors.smithOuterBg)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pts = latestSamples
                    if (pts.isEmpty() || (latestOnMove == null && latestOnSelect == null)) {
                        return@awaitEachGesture
                    }

                    val cx = size.width / 2f
                    val cy = size.height / 2f + 2.dp.toPx()
                    val radius = (min(size.width, size.height) / 2f - 12.dp.toPx()).coerceAtLeast(36f)

                    fun nearestIndex(pos: Offset): Int {
                        val u = (pos.x - cx) / radius.toDouble()
                        val v = -(pos.y - cy) / radius.toDouble()
                        var bestIdx = 0
                        var bestD2 = Double.POSITIVE_INFINITY
                        for (i in pts.indices) {
                            val s = pts[i]
                            if (!s.u.isFinite() || !s.v.isFinite()) continue
                            val du = s.u - u
                            val dv = s.v - v
                            val d2 = du * du + dv * dv
                            if (d2 < bestD2) {
                                bestD2 = d2
                                bestIdx = i
                            }
                        }
                        return bestIdx
                    }

                    val hitRadius = ChartMath.MARKER_HIT_RADIUS_DP.dp.toPx()
                    val currentMarkers = latestMarkers
                    var chosenId: Int? = null
                    var bestDist = Float.MAX_VALUE
                    for (m in currentMarkers) {
                        if (m.index in pts.indices) {
                            val s = pts[m.index]
                            if (s.u.isFinite() && s.v.isFinite()) {
                                val mx = (cx + s.u * radius).toFloat()
                                val my = (cy - s.v * radius).toFloat()
                                val dist = hypot(down.position.x - mx, down.position.y - my)
                                if (dist <= hitRadius && dist < bestDist) {
                                    bestDist = dist
                                    chosenId = m.id
                                }
                            }
                        }
                    }

                    if (chosenId != null) {
                        down.consume()
                        latestOnSelect?.invoke(chosenId)
                    }

                    val dragId = chosenId ?: (
                        if (currentMarkers.any { it.id == latestActiveId }) latestActiveId
                        else currentMarkers.firstOrNull()?.id ?: 1
                        )
                    val canDrag = latestOnMove != null &&
                        (currentMarkers.firstOrNull { it.id == dragId }?.draggable ?: true)

                    val dragThresholdPx = maxOf(viewConfiguration.touchSlop, 10.dp.toPx())
                    var isDragging = false
                    var lastEmittedIdx = -1

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (isDragging) {
                                    change.consume()
                                }
                                break
                            }
                            if (!isDragging) {
                                val dist = hypot(change.position.x - down.position.x, change.position.y - down.position.y)
                                if (canDrag && dist >= dragThresholdPx) {
                                    isDragging = true
                                    draggingMarkerId = dragId
                                    change.consume()
                                    val nextIdx = nearestIndex(change.position)
                                    lastEmittedIdx = nextIdx
                                    latestOnMove?.invoke(dragId, nextIdx)
                                }
                            } else {
                                change.consume()
                                val nextIdx = nearestIndex(change.position)
                                if (nextIdx != lastEmittedIdx) {
                                    lastEmittedIdx = nextIdx
                                    latestOnMove?.invoke(dragId, nextIdx)
                                }
                            }
                        }
                    } finally {
                        draggingMarkerId = null
                    }
                }
            },
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f + 2.dp.toPx()
        val radius = (min(size.width, size.height) / 2f - 12.dp.toPx()).coerceAtLeast(36f)

        fun toPx(u: Double, v: Double): Offset =
            Offset((cx + u * radius).toFloat(), (cy - v * radius).toFloat())

        val unitCirclePath = Path().apply {
            addOval(
                Rect(
                    left = cx - radius,
                    top = cy - radius,
                    right = cx + radius,
                    bottom = cy + radius,
                ),
            )
        }

        drawCircle(color = colors.smithInnerBg, radius = radius, center = Offset(cx, cy))

        clipPath(unitCirclePath) {
            // Real axis
            drawLine(
                color = colors.smithRealAxis,
                start = Offset(cx - radius, cy),
                end = Offset(cx + radius, cy),
                strokeWidth = 1.dp.toPx(),
            )

            // Constant resistance circles
            val rVals = doubleArrayOf(0.2, 0.5, 1.0, 2.0, 5.0)
            for (r in rVals) {
                val cu = r / (r + 1.0)
                val cr = 1.0 / (r + 1.0)
                drawCircle(
                    color = if (r == 1.0) colors.smithR1Circle else colors.smithRCircle,
                    radius = (cr * radius).toFloat(),
                    center = toPx(cu, 0.0),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }

            // Constant reactance arcs
            val xVals = doubleArrayOf(0.2, 0.5, 1.0, 2.0, 5.0, -0.2, -0.5, -1.0, -2.0, -5.0)
            for (x in xVals) {
                val xr = abs(1.0 / x) * radius
                drawCircle(
                    color = if (abs(x) == 1.0) colors.smithX1Circle else colors.smithXCircle,
                    radius = xr.toFloat(),
                    center = toPx(1.0, 1.0 / x),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }

            // SWR = 2.0 reference circle (|Gamma| = 1/3)
            drawCircle(
                color = colors.smithSwr2,
                radius = radius / 3f,
                center = Offset(cx, cy),
                style = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
                ),
            )

            // Optional previous-run comparison trajectory (behind live trace)
            if (referenceSamples.isNotEmpty()) {
                val refPath = Path()
                var started = false
                for (s in referenceSamples) {
                    if (!s.u.isFinite() || !s.v.isFinite()) continue
                    val pt = toPx(s.u, s.v)
                    if (!started) {
                        refPath.moveTo(pt.x, pt.y)
                        started = true
                    } else {
                        refPath.lineTo(pt.x, pt.y)
                    }
                }
                drawPath(
                    path = refPath,
                    color = colors.traceCompare.copy(alpha = 0.68f),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }

            // Impedance trajectory
            if (samples.isNotEmpty()) {
                val tracePath = Path()
                var started = false
                for (s in samples) {
                    if (!s.u.isFinite() || !s.v.isFinite()) continue
                    val pt = toPx(s.u, s.v)
                    if (!started) {
                        tracePath.moveTo(pt.x, pt.y)
                        started = true
                    } else {
                        tracePath.lineTo(pt.x, pt.y)
                    }
                }
                drawPath(
                    path = tracePath,
                    color = colors.smithTrace,
                    style = Stroke(width = 2.0.dp.toPx()),
                )

                val first = samples.first()
                if (first.u.isFinite() && first.v.isFinite()) {
                    drawCircle(
                        color = colors.smithStartDot,
                        radius = 3.2.dp.toPx(),
                        center = toPx(first.u, first.v),
                    )
                }
            }
        }

        // Outer unit circle border
        drawCircle(
            color = colors.smithOuterBorder,
            radius = radius,
            center = Offset(cx, cy),
            style = Stroke(width = 1.5.dp.toPx()),
        )

        // Compact labels & occupied rects for non-overlapping resonance badges
        val occupied = mutableListOf<BadgeRect>()

        val z0Measured = textMeasurer.measure("Z0=50Ω", labelStyle)
        val z0Pos = Offset(6.dp.toPx(), 4.dp.toPx())
        drawText(textLayoutResult = z0Measured, topLeft = z0Pos)
        occupied.add(BadgeRect(z0Pos.x, z0Pos.y, z0Pos.x + z0Measured.size.width, z0Pos.y + z0Measured.size.height))

        val zeroLabel = textMeasurer.measure("0Ω", labelStyle)
        val zeroPos = Offset(
            (cx - radius - zeroLabel.size.width - 2.dp.toPx()).coerceAtLeast(2f),
            cy - zeroLabel.size.height / 2f,
        )
        drawText(textLayoutResult = zeroLabel, topLeft = zeroPos)
        occupied.add(BadgeRect(zeroPos.x, zeroPos.y, zeroPos.x + zeroLabel.size.width, zeroPos.y + zeroLabel.size.height))

        val infLabel = textMeasurer.measure("∞", labelStyle)
        val infPos = Offset(
            (cx + radius + 2.dp.toPx()).coerceAtMost(size.width - infLabel.size.width - 2f),
            cy - infLabel.size.height / 2f,
        )
        drawText(textLayoutResult = infLabel, topLeft = infPos)
        occupied.add(BadgeRect(infPos.x, infPos.y, infPos.x + infLabel.size.width, infPos.y + infLabel.size.height))

        val fiftyLabel = textMeasurer.measure("50Ω", labelStyle)
        val fiftyPos = Offset(cx - fiftyLabel.size.width / 2f, cy + 3.dp.toPx())
        drawText(textLayoutResult = fiftyLabel, topLeft = fiftyPos)
        occupied.add(BadgeRect(fiftyPos.x, fiftyPos.y, fiftyPos.x + fiftyLabel.size.width, fiftyPos.y + fiftyLabel.size.height))

        // Reserve user marker dot & label boxes before placing resonance mini badges
        val orderedMarkers = markers.sortedBy { if (it.id == activeMarkerId || it.id == draggingMarkerId) 1 else 0 }
        val markerDraws = orderedMarkers.mapNotNull { marker ->
            val idx = marker.index
            if (idx !in samples.indices) return@mapNotNull null
            val s = samples[idx]
            if (!s.u.isFinite() || !s.v.isFinite()) return@mapNotNull null
            val isHighlighted = marker.id == activeMarkerId || marker.id == draggingMarkerId
            val center = toPx(s.u, s.v)
            val dotRadius = if (isHighlighted) 5.5.dp.toPx() else 4.5.dp.toPx()
            val mStyle = TextStyle(
                color = marker.color,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            )
            val m = textMeasurer.measure(marker.label, mStyle)
            val labelPos = Offset(
                (center.x + 6.dp.toPx()).coerceAtMost(size.width - m.size.width - 2f),
                (center.y - m.size.height - 2.dp.toPx()).coerceAtLeast(2f),
            )
            occupied.add(BadgeRect(center.x - dotRadius, center.y - dotRadius, center.x + dotRadius, center.y + dotRadius))
            occupied.add(BadgeRect(labelPos.x, labelPos.y, labelPos.x + m.size.width, labelPos.y + m.size.height))
            Triple(marker, isHighlighted, Triple(center, dotRadius, m to labelPos))
        }

        // Resolve resonance annotations (fallback to index-only diamonds for backward compatibility)
        val resolvedResonances = if (resonances.isNotEmpty()) {
            resonances
        } else {
            resonanceIndices.map { ResonanceAnnotation(it, "") }
        }

        val padH = 3.dp.toPx()
        val padV = 0.5.dp.toPx()
        val nearOffset = 16.dp.toPx()
        val farOffset = 28.dp.toPx()
        val badgeMargin = 2.dp.toPx()
        val diamondRadius = 4.5.dp.toPx()

        // Resolve valid resonance points and reserve all diamond rects before placing any pill
        val validResonances = resolvedResonances.mapNotNull { res ->
            if (res.index !in samples.indices) return@mapNotNull null
            val s = samples[res.index]
            if (!s.u.isFinite() || !s.v.isFinite()) return@mapNotNull null
            val c = toPx(s.u, s.v)
            occupied.add(BadgeRect(c.x - diamondRadius, c.y - diamondRadius, c.x + diamondRadius, c.y + diamondRadius))
            res to c
        }

        // Draw leader lines and pill badges behind diamonds so leader origins stay crisp
        for ((res, c) in validResonances) {
            if (res.label.isNotEmpty()) {
                val measured = textMeasurer.measure(res.label, resonanceBadgeStyle)
                val badgeW = measured.size.width + padH * 2f
                val badgeH = measured.size.height + padV * 2f
                val placed = ChartMath.placeNonOverlappingBadge(
                    anchorX = c.x,
                    anchorY = c.y,
                    centerX = cx,
                    centerY = cy,
                    badgeW = badgeW,
                    badgeH = badgeH,
                    boundsW = size.width,
                    boundsH = size.height,
                    occupied = occupied,
                    nearOffsetPx = nearOffset,
                    farOffsetPx = farOffset,
                    marginPx = badgeMargin,
                )
                if (placed != null) {
                    val rect = placed.rect
                    occupied.add(rect)
                    if (placed.needsLeader) {
                        val targetX = c.x.coerceIn(rect.left, rect.right)
                        val targetY = c.y.coerceIn(rect.top, rect.bottom)
                        drawLine(
                            color = colors.secondaryAccent.copy(alpha = 0.65f),
                            start = c,
                            end = Offset(targetX, targetY),
                            strokeWidth = 0.8.dp.toPx(),
                        )
                    }
                    drawRoundRect(
                        color = colors.surfaceVariant.copy(alpha = 0.92f),
                        topLeft = Offset(rect.left, rect.top),
                        size = Size(rect.right - rect.left, rect.bottom - rect.top),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    )
                    drawRoundRect(
                        color = colors.secondaryAccent.copy(alpha = 0.75f),
                        topLeft = Offset(rect.left, rect.top),
                        size = Size(rect.right - rect.left, rect.bottom - rect.top),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        style = Stroke(width = 0.8.dp.toPx()),
                    )
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(rect.left + padH, rect.top + padV),
                    )
                }
            }
        }

        // Draw resonance diamonds above leader lines and badges
        for ((_, c) in validResonances) {
            val diamond = Path().apply {
                moveTo(c.x, c.y - diamondRadius)
                lineTo(c.x + diamondRadius, c.y)
                lineTo(c.x, c.y + diamondRadius)
                lineTo(c.x - diamondRadius, c.y)
                close()
            }
            drawPath(path = diamond, color = colors.secondaryAccent)
            drawPath(path = diamond, color = colors.smithInnerBg, style = Stroke(width = 1.2.dp.toPx()))
        }

        // Draw markers on top of resonance pills
        for ((marker, isHighlighted, geom) in markerDraws) {
            val (center, dotRadius, labelPair) = geom
            val (m, labelPos) = labelPair
            drawCircle(color = marker.color, radius = dotRadius, center = center)
            drawCircle(
                color = if (isHighlighted) colors.textPrimary else colors.smithInnerBg,
                radius = dotRadius,
                center = center,
                style = Stroke(width = if (isHighlighted) 1.8.dp.toPx() else 1.4.dp.toPx()),
            )
            drawText(textLayoutResult = m, topLeft = labelPos)
        }
    }
}
