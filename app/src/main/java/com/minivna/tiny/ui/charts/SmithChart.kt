package com.minivna.tiny.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minivna.tiny.dsp.S11Point
import com.minivna.tiny.ui.theme.VnaColorPalette
import com.minivna.tiny.ui.theme.VnaTheme
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

private val SMITH_SWR2_DASH = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
private val SMITH_R_VALS = doubleArrayOf(0.2, 0.5, 1.0, 2.0, 5.0)
private val SMITH_X_VALS = doubleArrayOf(0.2, 0.5, 1.0, 2.0, 5.0, -0.2, -0.5, -1.0, -2.0, -5.0)

private data class CachedSmithBadge(
    val anchor: Offset,
    val leaderTarget: Offset?,
    val rect: BadgeRect,
    val measured: TextLayoutResult,
    val textTopLeft: Offset,
)

@Composable
fun SmithChart(
    samples: List<S11Point>,
    modifier: Modifier = Modifier,
    markers: List<ChartMarker> = emptyList(),
    activeMarkerId: Int = 1,
    onMarkerMove: ((markerId: Int, index: Int) -> Unit)? = null,
    onMarkerSelect: ((markerId: Int) -> Unit)? = null,
    resonanceIndices: List<Int> = emptyList(),
    resonances: List<ResonanceAnnotation> = emptyList(),
    referenceSamples: List<S11Point> = emptyList(),
) {
    val colors = VnaTheme.colors
    val textMeasurer = rememberTextMeasurer(cacheSize = 32)
    var draggingMarkerId by remember { mutableStateOf<Int?>(null) }

    val latestSamples by rememberUpdatedState(samples)
    val latestMarkers by rememberUpdatedState(markers)
    val latestActiveId by rememberUpdatedState(activeMarkerId)
    val latestOnMove by rememberUpdatedState(onMarkerMove)
    val latestOnSelect by rememberUpdatedState(onMarkerSelect)

    Box(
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
        SmithStaticLayer(
            samples = samples,
            referenceSamples = referenceSamples,
            resonanceIndices = resonanceIndices,
            resonances = resonances,
            colors = colors,
            textMeasurer = textMeasurer,
        )

        if (samples.isNotEmpty() && markers.isNotEmpty()) {
            SmithMarkerOverlay(
                samples = samples,
                markers = markers,
                activeMarkerId = activeMarkerId,
                draggingMarkerId = draggingMarkerId,
                colors = colors,
                textMeasurer = textMeasurer,
            )
        }
    }
}

@Composable
private fun SmithStaticLayer(
    samples: List<S11Point>,
    referenceSamples: List<S11Point>,
    resonanceIndices: List<Int>,
    resonances: List<ResonanceAnnotation>,
    colors: VnaColorPalette,
    textMeasurer: TextMeasurer,
) {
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

    Spacer(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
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

                val gridStroke = Stroke(width = 1.dp.toPx())
                val gridLineWidth = 1.dp.toPx()
                val swr2Stroke = Stroke(width = 1.dp.toPx(), pathEffect = SMITH_SWR2_DASH)
                val refTraceStroke = Stroke(width = 1.5.dp.toPx())
                val liveTraceStroke = Stroke(width = 2.0.dp.toPx())
                val outerBorderStroke = Stroke(width = 1.5.dp.toPx())
                val badgeBorderStroke = Stroke(width = 0.8.dp.toPx())
                val diamondStroke = Stroke(width = 1.2.dp.toPx())
                val leaderStrokePx = 0.8.dp.toPx()
                val corner3 = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                val startDotRadius = 3.2.dp.toPx()

                val refPath = if (referenceSamples.isNotEmpty()) {
                    Path().apply {
                        var started = false
                        for (s in referenceSamples) {
                            if (!s.u.isFinite() || !s.v.isFinite()) continue
                            val pt = toPx(s.u, s.v)
                            if (!started) {
                                moveTo(pt.x, pt.y)
                                started = true
                            } else {
                                lineTo(pt.x, pt.y)
                            }
                        }
                    }
                } else {
                    null
                }

                val tracePath = if (samples.isNotEmpty()) {
                    Path().apply {
                        var started = false
                        for (s in samples) {
                            if (!s.u.isFinite() || !s.v.isFinite()) continue
                            val pt = toPx(s.u, s.v)
                            if (!started) {
                                moveTo(pt.x, pt.y)
                                started = true
                            } else {
                                lineTo(pt.x, pt.y)
                            }
                        }
                    }
                } else {
                    null
                }

                val startDotCenter = samples.firstOrNull()
                    ?.takeIf { it.u.isFinite() && it.v.isFinite() }
                    ?.let { toPx(it.u, it.v) }

                val occupied = mutableListOf<BadgeRect>()
                val z0Measured = textMeasurer.measure("Z0=50Ω", labelStyle)
                val z0Pos = Offset(6.dp.toPx(), 4.dp.toPx())
                occupied.add(BadgeRect(z0Pos.x, z0Pos.y, z0Pos.x + z0Measured.size.width, z0Pos.y + z0Measured.size.height))

                val zeroLabel = textMeasurer.measure("0Ω", labelStyle)
                val zeroPos = Offset(
                    (cx - radius - zeroLabel.size.width - 2.dp.toPx()).coerceAtLeast(2f),
                    cy - zeroLabel.size.height / 2f,
                )
                occupied.add(BadgeRect(zeroPos.x, zeroPos.y, zeroPos.x + zeroLabel.size.width, zeroPos.y + zeroLabel.size.height))

                val infLabel = textMeasurer.measure("∞", labelStyle)
                val infPos = Offset(
                    (cx + radius + 2.dp.toPx()).coerceAtMost(size.width - infLabel.size.width - 2f),
                    cy - infLabel.size.height / 2f,
                )
                occupied.add(BadgeRect(infPos.x, infPos.y, infPos.x + infLabel.size.width, infPos.y + infLabel.size.height))

                val fiftyLabel = textMeasurer.measure("50Ω", labelStyle)
                val fiftyPos = Offset(cx - fiftyLabel.size.width / 2f, cy + 3.dp.toPx())
                occupied.add(BadgeRect(fiftyPos.x, fiftyPos.y, fiftyPos.x + fiftyLabel.size.width, fiftyPos.y + fiftyLabel.size.height))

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

                val validResonances = resolvedResonances.mapNotNull { res ->
                    if (res.index !in samples.indices) return@mapNotNull null
                    val s = samples[res.index]
                    if (!s.u.isFinite() || !s.v.isFinite()) return@mapNotNull null
                    val c = toPx(s.u, s.v)
                    occupied.add(BadgeRect(c.x - diamondRadius, c.y - diamondRadius, c.x + diamondRadius, c.y + diamondRadius))
                    res to c
                }

                val badges = mutableListOf<CachedSmithBadge>()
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
                            val target = if (placed.needsLeader) {
                                Offset(c.x.coerceIn(rect.left, rect.right), c.y.coerceIn(rect.top, rect.bottom))
                            } else {
                                null
                            }
                            badges.add(
                                CachedSmithBadge(
                                    anchor = c,
                                    leaderTarget = target,
                                    rect = rect,
                                    measured = measured,
                                    textTopLeft = Offset(rect.left + padH, rect.top + padV),
                                ),
                            )
                        }
                    }
                }

                val diamondPaths = validResonances.map { (_, c) ->
                    Path().apply {
                        moveTo(c.x, c.y - diamondRadius)
                        lineTo(c.x + diamondRadius, c.y)
                        lineTo(c.x, c.y + diamondRadius)
                        lineTo(c.x - diamondRadius, c.y)
                        close()
                    }
                }

                onDrawBehind {
                    drawCircle(color = colors.smithInnerBg, radius = radius, center = Offset(cx, cy))

                    clipPath(unitCirclePath) {
                        drawLine(
                            color = colors.smithRealAxis,
                            start = Offset(cx - radius, cy),
                            end = Offset(cx + radius, cy),
                            strokeWidth = gridLineWidth,
                        )
                        for (r in SMITH_R_VALS) {
                            val cu = r / (r + 1.0)
                            val cr = 1.0 / (r + 1.0)
                            drawCircle(
                                color = if (r == 1.0) colors.smithR1Circle else colors.smithRCircle,
                                radius = (cr * radius).toFloat(),
                                center = toPx(cu, 0.0),
                                style = gridStroke,
                            )
                        }
                        for (x in SMITH_X_VALS) {
                            val xr = abs(1.0 / x) * radius
                            drawCircle(
                                color = if (abs(x) == 1.0) colors.smithX1Circle else colors.smithXCircle,
                                radius = xr.toFloat(),
                                center = toPx(1.0, 1.0 / x),
                                style = gridStroke,
                            )
                        }
                        drawCircle(
                            color = colors.smithSwr2,
                            radius = radius / 3f,
                            center = Offset(cx, cy),
                            style = swr2Stroke,
                        )
                        refPath?.let {
                            drawPath(
                                path = it,
                                color = colors.traceCompare.copy(alpha = 0.68f),
                                style = refTraceStroke,
                            )
                        }
                        tracePath?.let {
                            drawPath(
                                path = it,
                                color = colors.smithTrace,
                                style = liveTraceStroke,
                            )
                        }
                        startDotCenter?.let {
                            drawCircle(color = colors.smithStartDot, radius = startDotRadius, center = it)
                        }
                    }

                    drawCircle(
                        color = colors.smithOuterBorder,
                        radius = radius,
                        center = Offset(cx, cy),
                        style = outerBorderStroke,
                    )

                    drawText(textLayoutResult = z0Measured, topLeft = z0Pos)
                    drawText(textLayoutResult = zeroLabel, topLeft = zeroPos)
                    drawText(textLayoutResult = infLabel, topLeft = infPos)
                    drawText(textLayoutResult = fiftyLabel, topLeft = fiftyPos)

                    for (b in badges) {
                        b.leaderTarget?.let { target ->
                            drawLine(
                                color = colors.secondaryAccent.copy(alpha = 0.65f),
                                start = b.anchor,
                                end = target,
                                strokeWidth = leaderStrokePx,
                            )
                        }
                        val topLeft = Offset(b.rect.left, b.rect.top)
                        val sz = Size(b.rect.right - b.rect.left, b.rect.bottom - b.rect.top)
                        drawRoundRect(
                            color = colors.surfaceVariant.copy(alpha = 0.92f),
                            topLeft = topLeft,
                            size = sz,
                            cornerRadius = corner3,
                        )
                        drawRoundRect(
                            color = colors.secondaryAccent.copy(alpha = 0.75f),
                            topLeft = topLeft,
                            size = sz,
                            cornerRadius = corner3,
                            style = badgeBorderStroke,
                        )
                        drawText(textLayoutResult = b.measured, topLeft = b.textTopLeft)
                    }

                    for (diamond in diamondPaths) {
                        drawPath(path = diamond, color = colors.secondaryAccent)
                        drawPath(path = diamond, color = colors.smithInnerBg, style = diamondStroke)
                    }
                }
            },
    )
}

@Composable
private fun SmithMarkerOverlay(
    samples: List<S11Point>,
    markers: List<ChartMarker>,
    activeMarkerId: Int,
    draggingMarkerId: Int?,
    colors: VnaColorPalette,
    textMeasurer: TextMeasurer,
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width / 2f
        val cy = size.height / 2f + 2.dp.toPx()
        val radius = (min(size.width, size.height) / 2f - 12.dp.toPx()).coerceAtLeast(36f)
        val dotRHi = 5.5.dp.toPx()
        val dotRLo = 4.5.dp.toPx()
        val strokeHi = Stroke(width = 1.8.dp.toPx())
        val strokeLo = Stroke(width = 1.4.dp.toPx())
        val labelOffsetX = 6.dp.toPx()
        val labelOffsetY = 2.dp.toPx()

        val orderedMarkers = markers.sortedBy { if (it.id == activeMarkerId || it.id == draggingMarkerId) 1 else 0 }
        for (marker in orderedMarkers) {
            val idx = marker.index
            if (idx !in samples.indices) continue
            val s = samples[idx]
            if (!s.u.isFinite() || !s.v.isFinite()) continue
            val isHighlighted = marker.id == activeMarkerId || marker.id == draggingMarkerId
            val center = Offset((cx + s.u * radius).toFloat(), (cy - s.v * radius).toFloat())
            val dotRadius = if (isHighlighted) dotRHi else dotRLo
            val mStyle = TextStyle(
                color = marker.color,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            )
            val m = textMeasurer.measure(marker.label, mStyle)
            val labelPos = Offset(
                (center.x + labelOffsetX).coerceAtMost(size.width - m.size.width - 2f),
                (center.y - m.size.height - labelOffsetY).coerceAtLeast(2f),
            )
            drawCircle(color = marker.color, radius = dotRadius, center = center)
            drawCircle(
                color = if (isHighlighted) colors.textPrimary else colors.smithInnerBg,
                radius = dotRadius,
                center = center,
                style = if (isHighlighted) strokeHi else strokeLo,
            )
            drawText(textLayoutResult = m, topLeft = labelPos)
        }
    }
}
