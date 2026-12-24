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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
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
import com.minivna.tiny.format.RfFormatters
import com.minivna.tiny.ui.theme.VnaColorPalette
import com.minivna.tiny.ui.theme.VnaTheme
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

private val DASH_6_5 = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
private val DASH_8_6 = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
private val DASH_10_5 = PathEffect.dashPathEffect(floatArrayOf(10f, 5f), 0f)
private val RES_DOT_3_5 = PathEffect.dashPathEffect(floatArrayOf(3f, 5f), 0f)

data class ChartSeries(
    val label: String,
    val color: Color,
    val axis: AxisSide,
    val values: List<Double>,
    val fixedMin: Double? = null,
    val fixedMax: Double? = null,
    val softMax: Double? = null,
    val softAbsMax: Double? = null,
    val includeZero: Boolean = false,
    val isReference: Boolean = false,
    val frequenciesHz: List<Long>? = null,
)

data class HorizontalRefLine(
    val value: Double,
    val axis: AxisSide,
    val color: Color,
    val label: String? = null,
)

data class CartesianChartData(
    val frequenciesHz: List<Long>,
    val series: List<ChartSeries>,
    val highlightsHz: List<Double> = emptyList(),
    val horizontalRefLines: List<HorizontalRefLine> = emptyList(),
    val emptyMessage: String = "No sweep data — connect device or simulator and run a sweep",
)

data class ChartMarker(
    val id: Int,
    val index: Int,
    val color: Color,
    val label: String = "M$id",
    val draggable: Boolean = true,
)

data class ResonanceAnnotation(
    val index: Int,
    val label: String,
)

private data class MeasuredResonancePill(
    val rx: Float,
    val measured: TextLayoutResult,
    val pillW: Float,
    val pillH: Float,
)

private data class CachedTracePath(
    val path: Path,
    val color: Color,
    val stroke: Stroke,
)

private data class CachedRefLine(
    val y: Float,
    val color: Color,
    val labelLayout: TextLayoutResult?,
    val labelPos: Offset,
)

private data class CachedLegendEntry(
    val color: Color,
    val swatchTopLeft: Offset,
    val measured: TextLayoutResult,
    val textTopLeft: Offset,
)

private data class CachedScaleBadge(
    val fill: Color,
    val border: Color,
    val topLeft: Offset,
    val size: Size,
    val measured: TextLayoutResult,
    val textTopLeft: Offset,
)

private data class CachedResonancePoint(
    val rx: Float,
    val seriesY: Float?,
)

private data class CachedTickLabel(
    val coord: Float,
    val measured: TextLayoutResult,
    val topLeft: Offset,
)

@Composable
fun CartesianChart(
    data: CartesianChartData?,
    modifier: Modifier = Modifier,
    markers: List<ChartMarker> = emptyList(),
    activeMarkerId: Int = 1,
    onMarkerMove: ((markerId: Int, index: Int) -> Unit)? = null,
    onMarkerSelect: ((markerId: Int) -> Unit)? = null,
    resonances: List<ResonanceAnnotation> = emptyList(),
    leftAxisScaleBadge: String? = null,
    rightAxisScaleBadge: String? = null,
    onLeftAxisTap: (() -> Unit)? = null,
    onRightAxisTap: (() -> Unit)? = null,
) {
    val colors = VnaTheme.colors
    val textMeasurer = rememberTextMeasurer(cacheSize = 64)

    val axisInputs = remember(data) {
        val all = data?.series.orEmpty()
        val hasLiveLeft = all.any { it.axis == AxisSide.LEFT && !it.isReference }
        val hasLiveRight = all.any { it.axis == AxisSide.RIGHT && !it.isReference }
        all.filter {
            if (it.axis == AxisSide.LEFT) !hasLiveLeft || !it.isReference
            else !hasLiveRight || !it.isReference
        }.map {
            AxisSeriesInput(
                axis = it.axis,
                values = it.values,
                fixedMin = it.fixedMin,
                fixedMax = it.fixedMax,
                softMax = it.softMax,
                softAbsMax = it.softAbsMax,
                includeZero = it.includeZero,
            )
        }
    }
    val leftRange = remember(axisInputs) { ChartMath.computeAxisRange(axisInputs, AxisSide.LEFT) }
    val rightRange = remember(axisInputs) { ChartMath.computeAxisRange(axisInputs, AxisSide.RIGHT) }

    var draggingMarkerId by remember { mutableStateOf<Int?>(null) }

    val latestData by rememberUpdatedState(data)
    val latestMarkers by rememberUpdatedState(markers)
    val latestActiveId by rememberUpdatedState(activeMarkerId)
    val latestOnMove by rememberUpdatedState(onMarkerMove)
    val latestOnSelect by rememberUpdatedState(onMarkerSelect)
    val latestHasLeft by rememberUpdatedState(leftRange != null)
    val latestHasRight by rememberUpdatedState(rightRange != null)
    val latestOnLeftAxisTap by rememberUpdatedState(onLeftAxisTap)
    val latestOnRightAxisTap by rememberUpdatedState(onRightAxisTap)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.chartBg)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val leftPad = if (latestHasLeft) 38.dp.toPx() else 6.dp.toPx()
                    val rightPad = if (latestHasRight) 38.dp.toPx() else 6.dp.toPx()
                    val topBadgeBandH = 28.dp.toPx()
                    val badgeHitW = 56.dp.toPx()
                    val tapSlop = 24.dp.toPx()

                    // Handle tap on Left Y-axis strip or top-left scale badge to cycle scale
                    val hitLeftAxis = latestHasLeft && latestOnLeftAxisTap != null && (
                        down.position.x < leftPad ||
                            (down.position.y < topBadgeBandH && down.position.x < badgeHitW)
                        )
                    if (hitLeftAxis) {
                        down.consume()
                        var upPos: Offset? = null
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                upPos = change.position
                                change.consume()
                                break
                            }
                            change.consume()
                        }
                        if (upPos != null && hypot(upPos.x - down.position.x, upPos.y - down.position.y) <= tapSlop) {
                            latestOnLeftAxisTap?.invoke()
                        }
                        return@awaitEachGesture
                    }

                    // Handle tap on Right Y-axis strip or top-right scale badge to cycle scale
                    val hitRightAxis = latestHasRight && latestOnRightAxisTap != null && (
                        down.position.x > (size.width - rightPad) ||
                            (down.position.y < topBadgeBandH && down.position.x > (size.width - badgeHitW))
                        )
                    if (hitRightAxis) {
                        down.consume()
                        var upPos: Offset? = null
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                upPos = change.position
                                change.consume()
                                break
                            }
                            change.consume()
                        }
                        if (upPos != null && hypot(upPos.x - down.position.x, upPos.y - down.position.y) <= tapSlop) {
                            latestOnRightAxisTap?.invoke()
                        }
                        return@awaitEachGesture
                    }

                    val d = latestData
                    if (d == null || d.frequenciesHz.isEmpty() || (latestOnMove == null && latestOnSelect == null)) {
                        return@awaitEachGesture
                    }

                    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                    val freqs = d.frequenciesHz
                    val fMin = freqs.first().toDouble()
                    val fSpan = max(1.0, freqs.last().toDouble() - fMin)

                    fun indexForX(xPos: Float): Int {
                        val ratio = ((xPos - leftPad) / plotW).coerceIn(0f, 1f)
                        return (ratio * (freqs.size - 1)).roundToInt().coerceIn(0, freqs.lastIndex)
                    }

                    fun xForIndex(idx: Int): Float {
                        if (freqs.size <= 1) return leftPad
                        return (leftPad + ((freqs[idx].toDouble() - fMin) / fSpan) * plotW).toFloat()
                    }

                    val hitRadius = ChartMath.MARKER_HIT_RADIUS_DP.dp.toPx()
                    val currentMarkers = latestMarkers
                    var chosenId: Int? = null
                    var bestDist = Float.MAX_VALUE
                    for (m in currentMarkers) {
                        if (m.index in freqs.indices) {
                            val dist = abs(down.position.x - xForIndex(m.index))
                            if (dist <= hitRadius && dist < bestDist) {
                                bestDist = dist
                                chosenId = m.id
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

                    val dragThresholdPx = max(viewConfiguration.touchSlop, 10.dp.toPx())
                    val startX = down.position.x
                    var isDragging = false
                    var lastFingerX = startX
                    var virtualMarkerX = leftPad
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
                                if (canDrag &&
                                    ChartMath.hasExceededDragThreshold(change.position.x - startX, dragThresholdPx)
                                ) {
                                    isDragging = true
                                    draggingMarkerId = dragId
                                    val markerStartIdx = latestMarkers
                                        .firstOrNull { it.id == dragId }
                                        ?.index
                                        ?.coerceIn(0, freqs.lastIndex)
                                        ?: 0
                                    virtualMarkerX = xForIndex(markerStartIdx)
                                    lastFingerX = change.position.x
                                    lastEmittedIdx = markerStartIdx
                                    change.consume()
                                }
                            } else {
                                change.consume()
                                val stepDx = change.position.x - lastFingerX
                                lastFingerX = change.position.x
                                virtualMarkerX = ChartMath.stepReducedDragX(
                                    currentX = virtualMarkerX,
                                    fingerDeltaX = stepDx,
                                    minX = leftPad,
                                    maxX = leftPad + plotW,
                                )
                                val nextIdx = indexForX(virtualMarkerX)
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
        CartesianStaticPlot(
            data = data,
            leftRange = leftRange,
            rightRange = rightRange,
            resonances = resonances,
            leftAxisScaleBadge = leftAxisScaleBadge,
            rightAxisScaleBadge = rightAxisScaleBadge,
            colors = colors,
            textMeasurer = textMeasurer,
        )

        if (data != null && data.frequenciesHz.isNotEmpty() && data.series.isNotEmpty() && markers.isNotEmpty()) {
            CartesianMarkerOverlay(
                data = data,
                leftRange = leftRange,
                rightRange = rightRange,
                hasResonanceLabels = resonances.any { it.index in data.frequenciesHz.indices && it.label.isNotEmpty() },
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
private fun CartesianStaticPlot(
    data: CartesianChartData?,
    leftRange: AxisRange?,
    rightRange: AxisRange?,
    resonances: List<ResonanceAnnotation>,
    leftAxisScaleBadge: String?,
    rightAxisScaleBadge: String?,
    colors: VnaColorPalette,
    textMeasurer: TextMeasurer,
) {
    val labelStyle = remember(colors.textMuted) {
        TextStyle(color = colors.textMuted, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
    }
    val rightLabelStyle = remember(colors.chartRightAxisText) {
        TextStyle(color = colors.chartRightAxisText, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
    }
    val legendStyle = remember(colors.chartLegendText) {
        TextStyle(color = colors.chartLegendText, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
    val emptyStyle = remember(colors.textSubtle) {
        TextStyle(color = colors.textSubtle, fontSize = 13.sp)
    }
    val scaleBadgeStyle = remember(colors.primaryAccent) {
        TextStyle(
            color = colors.primaryAccent,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
        )
    }
    val resonanceLabelStyle = remember(colors.chartResonanceText) {
        TextStyle(
            color = colors.chartResonanceText,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
        )
    }

    Spacer(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                val leftPad = if (leftRange != null) 38.dp.toPx() else 6.dp.toPx()
                val rightPad = if (rightRange != null) 38.dp.toPx() else 6.dp.toPx()
                val topPad = 20.dp.toPx()
                val hasResonanceLabels = data != null &&
                    data.frequenciesHz.isNotEmpty() &&
                    resonances.any { it.index in data.frequenciesHz.indices && it.label.isNotEmpty() }
                val bottomPad = if (hasResonanceLabels) 35.dp.toPx() else 20.dp.toPx()
                val plotW = (size.width - leftPad - rightPad).coerceAtLeast(10f)
                val plotH = (size.height - topPad - bottomPad).coerceAtLeast(10f)

                val borderStroke = Stroke(width = 1.dp.toPx())
                val gridStrokePx = 1.dp.toPx()
                val zeroStrokePx = 1.4.dp.toPx()
                val refStrokePx = 1.3.dp.toPx()
                val refTraceStroke = Stroke(width = 1.6.dp.toPx())
                val liveTraceStroke = Stroke(width = 2.0.dp.toPx())
                val badgeBorderStroke = Stroke(width = 0.8.dp.toPx())
                val diamondStroke = Stroke(width = 1.1.dp.toPx())
                val corner3 = CornerRadius(3.dp.toPx(), 3.dp.toPx())

                if (data == null || data.frequenciesHz.isEmpty() || data.series.isEmpty()) {
                    val emptyMeasured = textMeasurer.measure(data?.emptyMessage ?: "No sweep data", emptyStyle)
                    val emptyPos = Offset(
                        x = (leftPad + (plotW - emptyMeasured.size.width) / 2f).coerceAtLeast(4f),
                        y = topPad + (plotH - emptyMeasured.size.height) / 2f,
                    )
                    return@drawWithCache onDrawBehind {
                        drawRect(
                            color = colors.chartBorder,
                            topLeft = Offset(leftPad, topPad),
                            size = Size(plotW, plotH),
                            style = borderStroke,
                        )
                        drawText(textLayoutResult = emptyMeasured, topLeft = emptyPos)
                    }
                }

                val freqs = data.frequenciesHz
                val fMin = freqs.first().toDouble()
                val fMax = freqs.last().toDouble()
                val fSpan = max(1.0, fMax - fMin)

                // Vertical frequency grid & short ticks
                val xTargetTicks = (plotW / 68.dp.toPx()).toInt().coerceIn(3, 8)
                val xTickFreqs = ChartMath.computeGridTicks(fMin, fMax, xTargetTicks)
                val xTickY = if (hasResonanceLabels) topPad + plotH + 20.dp.toPx() else topPad + plotH + 2.dp.toPx()
                val xGridCoords = ArrayList<Float>(xTickFreqs.size)
                val xLabels = ArrayList<CachedTickLabel>(xTickFreqs.size)
                var lastXLabelEnd = Float.NEGATIVE_INFINITY
                for (f in xTickFreqs) {
                    val x = (leftPad + ((f - fMin) / fSpan) * plotW).toFloat()
                    if (x in (leftPad - 1f)..(leftPad + plotW + 1f)) {
                        xGridCoords.add(x)
                        val tickMeasured = textMeasurer.measure(RfFormatters.formatFreqShort(f), labelStyle)
                        val tx = (x - tickMeasured.size.width / 2f).coerceIn(2f, size.width - tickMeasured.size.width - 2f)
                        if (tx >= lastXLabelEnd + 4.dp.toPx()) {
                            xLabels.add(CachedTickLabel(x, tickMeasured, Offset(tx, xTickY)))
                            lastXLabelEnd = tx + tickMeasured.size.width
                        }
                    }
                }

                // Horizontal grid & left axis ticks
                val yTargetTicks = (plotH / 34.dp.toPx()).toInt().coerceIn(4, 7)
                val primaryRange = leftRange ?: rightRange
                val yGridCoords = ArrayList<Float>()
                val leftLabels = ArrayList<CachedTickLabel>()
                if (primaryRange != null) {
                    val spanP = primaryRange.max - primaryRange.min
                    val yTicks = ChartMath.computeGridTicks(primaryRange.min, primaryRange.max, yTargetTicks)
                    for (valTick in yTicks) {
                        val y = (topPad + plotH - ((valTick - primaryRange.min) / spanP) * plotH).toFloat()
                        if (y in (topPad - 1f)..(topPad + plotH + 1f)) {
                            yGridCoords.add(y)
                            if (leftRange != null) {
                                val txt = ChartMath.formatAxisTick(valTick, spanP)
                                val m = textMeasurer.measure(txt, labelStyle)
                                leftLabels.add(
                                    CachedTickLabel(
                                        y,
                                        m,
                                        Offset(
                                            (leftPad - m.size.width - 3.dp.toPx()).coerceAtLeast(1f),
                                            (y - m.size.height / 2f).coerceIn(topPad - 4f, topPad + plotH - m.size.height),
                                        ),
                                    ),
                                )
                            }
                        }
                    }
                }

                // Right axis ticks
                val rightLabels = ArrayList<CachedTickLabel>()
                if (rightRange != null) {
                    val spanR = rightRange.max - rightRange.min
                    val rightTicks = ChartMath.computeGridTicks(rightRange.min, rightRange.max, yTargetTicks)
                    for (valTick in rightTicks) {
                        val y = (topPad + plotH - ((valTick - rightRange.min) / spanR) * plotH).toFloat()
                        if (y in (topPad - 1f)..(topPad + plotH + 1f)) {
                            val txt = ChartMath.formatAxisTick(valTick, spanR)
                            val m = textMeasurer.measure(txt, rightLabelStyle)
                            rightLabels.add(
                                CachedTickLabel(
                                    y,
                                    m,
                                    Offset(
                                        (leftPad + plotW + 3.dp.toPx()).coerceAtMost(size.width - m.size.width - 1f),
                                        (y - m.size.height / 2f).coerceIn(topPad - 4f, topPad + plotH - m.size.height),
                                    ),
                                ),
                            )
                        }
                    }
                }

                // Prominent horizontal x-axis (y = 0) reference line(s)
                val leftZeroY = leftRange?.let { ChartMath.normalizedZeroFraction(it) }
                    ?.let { frac -> (topPad + plotH - frac * plotH).toFloat() }
                    ?.takeIf { it in (topPad + 1.5f)..(topPad + plotH - 1.5f) }
                val rightZeroY = rightRange?.let { ChartMath.normalizedZeroFraction(it) }
                    ?.let { frac -> (topPad + plotH - frac * plotH).toFloat() }
                    ?.takeIf { it in (topPad + 1.5f)..(topPad + plotH - 1.5f) }
                val drawRightZero = rightZeroY != null && (leftZeroY == null || abs(rightZeroY - leftZeroY) > 2.dp.toPx())
                val rightZeroDistinct = leftZeroY != null

                val highlightXs = data.highlightsHz.mapNotNull { hlHz ->
                    val hx = (leftPad + ((hlHz - fMin) / fSpan) * plotW).toFloat()
                    hx.takeIf { it in leftPad..(leftPad + plotW) }
                }

                // Horizontal reference lines
                val cachedRefLines = ArrayList<CachedRefLine>(data.horizontalRefLines.size)
                for (refLine in data.horizontalRefLines) {
                    val range = if (refLine.axis == AxisSide.RIGHT) rightRange else leftRange
                    if (range == null || !refLine.value.isFinite()) continue
                    val span = (range.max - range.min).coerceAtLeast(1e-12)
                    val ry = (topPad + plotH - ((refLine.value - range.min) / span) * plotH).toFloat()
                    if (ry in (topPad - 1f)..(topPad + plotH + 1f)) {
                        var lblLayout: TextLayoutResult? = null
                        var lblPos = Offset.Zero
                        if (!refLine.label.isNullOrBlank()) {
                            val refStyle = scaleBadgeStyle.copy(color = refLine.color, fontSize = 9.5.sp)
                            val m = textMeasurer.measure(refLine.label, refStyle)
                            val tx = if (refLine.axis == AxisSide.LEFT) {
                                (leftPad + 4.dp.toPx()).coerceAtMost(leftPad + plotW - m.size.width - 2f)
                            } else {
                                (leftPad + plotW - m.size.width - 4.dp.toPx()).coerceAtLeast(leftPad + 2f)
                            }
                            val ty = (ry - m.size.height - 2.dp.toPx()).coerceAtLeast(topPad + 2f)
                            lblLayout = m
                            lblPos = Offset(tx, ty)
                        }
                        cachedRefLines.add(CachedRefLine(ry, refLine.color, lblLayout, lblPos))
                    }
                }

                // Trace paths (reference behind live)
                val cachedPaths = ArrayList<CachedTracePath>(data.series.size)
                val orderedSeries = buildList(data.series.size) {
                    data.series.forEach { if (it.isReference) add(it) }
                    data.series.forEach { if (!it.isReference) add(it) }
                }
                for (trace in orderedSeries) {
                    val range = if (trace.axis == AxisSide.RIGHT) rightRange else leftRange
                    if (range == null) continue
                    val seriesFreqs = trace.frequenciesHz ?: freqs
                    val span = (range.max - range.min).coerceAtLeast(1e-12)
                    val path = Path()
                    var started = false
                    val count = minOf(seriesFreqs.size, trace.values.size)
                    for (i in 0 until count) {
                        val v = trace.values[i]
                        if (!v.isFinite()) {
                            started = false
                            continue
                        }
                        val x = (leftPad + ((seriesFreqs[i].toDouble() - fMin) / fSpan) * plotW).toFloat()
                        val y = (topPad + plotH - ((v - range.min) / span) * plotH).toFloat()
                        if (!started) {
                            path.moveTo(x, y)
                            started = true
                        } else {
                            path.lineTo(x, y)
                        }
                    }
                    cachedPaths.add(
                        CachedTracePath(
                            path = path,
                            color = trace.color,
                            stroke = if (trace.isReference) refTraceStroke else liveTraceStroke,
                        ),
                    )
                }

                // Y-scale badges
                val badgePadX = 3.dp.toPx()
                val badgePadY = 1.dp.toPx()
                val edgePad = 1.dp.toPx()
                var leftBadgeRight = 0f
                val leftBadge = if (!leftAxisScaleBadge.isNullOrBlank() && leftRange != null) {
                    val isAuto = leftAxisScaleBadge.equals("Auto", ignoreCase = true)
                    val style = if (isAuto) scaleBadgeStyle.copy(color = colors.textMuted) else scaleBadgeStyle
                    val fill = if (isAuto) colors.surfaceVariant else colors.primaryAccent.copy(alpha = 0.16f)
                    val border = if (isAuto) colors.surfaceBorder else colors.primaryAccent
                    val m = textMeasurer.measure(leftAxisScaleBadge, style)
                    val bw = m.size.width + badgePadX * 2f
                    val bh = m.size.height + badgePadY * 2f
                    leftBadgeRight = edgePad + bw
                    CachedScaleBadge(
                        fill = fill,
                        border = border,
                        topLeft = Offset(edgePad, edgePad),
                        size = Size(bw, bh),
                        measured = m,
                        textTopLeft = Offset(edgePad + badgePadX, edgePad + badgePadY),
                    )
                } else {
                    null
                }

                var rightBadgeLeft = size.width
                val rightBadge = if (!rightAxisScaleBadge.isNullOrBlank() && rightRange != null) {
                    val isAuto = rightAxisScaleBadge.equals("Auto", ignoreCase = true)
                    val style = if (isAuto) scaleBadgeStyle.copy(color = colors.textMuted) else scaleBadgeStyle
                    val fill = if (isAuto) colors.surfaceVariant else colors.primaryAccent.copy(alpha = 0.16f)
                    val border = if (isAuto) colors.surfaceBorder else colors.primaryAccent
                    val m = textMeasurer.measure(rightAxisScaleBadge, style)
                    val bw = m.size.width + badgePadX * 2f
                    val bh = m.size.height + badgePadY * 2f
                    val bx = (size.width - bw - edgePad).coerceAtLeast(leftPad + 10f)
                    rightBadgeLeft = bx
                    CachedScaleBadge(
                        fill = fill,
                        border = border,
                        topLeft = Offset(bx, edgePad),
                        size = Size(bw, bh),
                        measured = m,
                        textTopLeft = Offset(bx + badgePadX, edgePad + badgePadY),
                    )
                } else {
                    null
                }

                // Legend entries
                val swatchW = 8.dp.toPx()
                val swatchH = 3.dp.toPx()
                val swatchGap = 10.dp.toPx()
                val legendSpacing = 8.dp.toPx()
                val swatchY = 7.dp.toPx()
                val legendTextY = 2.dp.toPx()
                var lx = max(leftPad + 2.dp.toPx(), leftBadgeRight + 4.dp.toPx())
                val maxLegendX = (rightBadgeLeft - 4.dp.toPx()).coerceAtMost(size.width - 4.dp.toPx())
                val legendEntries = mutableListOf<CachedLegendEntry>()
                for (t in data.series) {
                    if (t.isReference) continue
                    val sideTag = if (t.axis == AxisSide.RIGHT) "R" else "L"
                    val m = textMeasurer.measure("${t.label}($sideTag)", legendStyle)
                    if (lx + swatchGap + m.size.width > maxLegendX) break
                    legendEntries.add(
                        CachedLegendEntry(
                            color = t.color,
                            swatchTopLeft = Offset(lx, swatchY),
                            measured = m,
                            textTopLeft = Offset(lx + swatchGap, legendTextY),
                        ),
                    )
                    lx += swatchGap + m.size.width + legendSpacing
                }
                if (data.series.any { it.isReference }) {
                    val m = textMeasurer.measure("Prev", legendStyle.copy(color = colors.traceCompare))
                    if (lx + swatchGap + m.size.width <= maxLegendX) {
                        legendEntries.add(
                            CachedLegendEntry(
                                color = colors.traceCompare,
                                swatchTopLeft = Offset(lx, swatchY),
                                measured = m,
                                textTopLeft = Offset(lx + swatchGap, legendTextY),
                            ),
                        )
                    }
                }

                // Detected resonance points & pills
                val padH = 3.dp.toPx()
                val padV = 0.5.dp.toPx()
                val pillY = topPad + plotH + 4.5.dp.toPx()
                val resPoints = mutableListOf<CachedResonancePoint>()
                val pendingPills = mutableListOf<MeasuredResonancePill>()
                val firstSeries = data.series.firstOrNull()
                for (res in resonances.sortedBy { it.index }) {
                    val idx = res.index
                    if (idx !in freqs.indices) continue
                    val rx = (leftPad + ((freqs[idx].toDouble() - fMin) / fSpan) * plotW).toFloat()
                    var seriesY: Float? = null
                    if (firstSeries != null && idx < firstSeries.values.size) {
                        val range = if (firstSeries.axis == AxisSide.RIGHT) rightRange else leftRange
                        val v = firstSeries.values[idx]
                        if (range != null && v.isFinite()) {
                            val span = (range.max - range.min).coerceAtLeast(1e-12)
                            val ry = (topPad + plotH - ((v - range.min) / span) * plotH).toFloat()
                            if (ry in topPad..(topPad + plotH)) {
                                seriesY = ry
                            }
                        }
                    }
                    resPoints.add(CachedResonancePoint(rx, seriesY))
                    if (res.label.isNotEmpty()) {
                        val m = textMeasurer.measure(res.label, resonanceLabelStyle)
                        pendingPills.add(
                            MeasuredResonancePill(
                                rx = rx,
                                measured = m,
                                pillW = m.size.width + padH * 2f,
                                pillH = m.size.height + padV * 2f,
                            ),
                        )
                    }
                }
                val placedPills = ChartMath.placeHorizontalPills(
                    pills = pendingPills.map { HorizontalPillInput(anchorX = it.rx, width = it.pillW) },
                    minX = leftPad + 1f,
                    maxX = leftPad + plotW - 1f,
                    gapPx = 3.dp.toPx(),
                )
                val diamondBotR = 3.8.dp.toPx()
                val diamondPtR = 4.2.dp.toPx()
                val leaderThreshPx = 4.dp.toPx()
                val leaderStartOffset = 3.dp.toPx()
                val leaderInset = 3.dp.toPx()
                val leaderStrokePx = 0.8.dp.toPx()
                val hlStrokePx = 1.2.dp.toPx()
                val resLineStrokePx = 1.dp.toPx()

                onDrawBehind {
                    drawRect(
                        color = colors.chartBorder,
                        topLeft = Offset(leftPad, topPad),
                        size = Size(plotW, plotH),
                        style = borderStroke,
                    )

                    // Vertical grid
                    for (x in xGridCoords) {
                        drawLine(
                            color = colors.chartGrid,
                            start = Offset(x, topPad),
                            end = Offset(x, topPad + plotH),
                            strokeWidth = gridStrokePx,
                        )
                    }
                    for (lbl in xLabels) {
                        drawText(textLayoutResult = lbl.measured, topLeft = lbl.topLeft)
                    }

                    // Horizontal grid & axis ticks
                    for (y in yGridCoords) {
                        drawLine(
                            color = colors.chartGrid,
                            start = Offset(leftPad, y),
                            end = Offset(leftPad + plotW, y),
                            strokeWidth = gridStrokePx,
                        )
                    }
                    for (lbl in leftLabels) {
                        drawText(textLayoutResult = lbl.measured, topLeft = lbl.topLeft)
                    }
                    for (lbl in rightLabels) {
                        drawText(textLayoutResult = lbl.measured, topLeft = lbl.topLeft)
                    }

                    // Zero axes
                    if (leftZeroY != null) {
                        drawLine(
                            color = colors.chartZeroAxis,
                            start = Offset(leftPad, leftZeroY),
                            end = Offset(leftPad + plotW, leftZeroY),
                            strokeWidth = zeroStrokePx,
                        )
                    }
                    if (drawRightZero && rightZeroY != null) {
                        drawLine(
                            color = if (rightZeroDistinct) colors.chartRightAxisText.copy(alpha = 0.70f) else colors.chartZeroAxis,
                            start = Offset(leftPad, rightZeroY),
                            end = Offset(leftPad + plotW, rightZeroY),
                            strokeWidth = zeroStrokePx,
                            pathEffect = if (rightZeroDistinct) DASH_10_5 else null,
                        )
                    }

                    // Highlight vertical lines
                    for (hx in highlightXs) {
                        drawLine(
                            color = colors.marker1.copy(alpha = 0.55f),
                            start = Offset(hx, topPad),
                            end = Offset(hx, topPad + plotH),
                            strokeWidth = hlStrokePx,
                            pathEffect = DASH_6_5,
                        )
                    }

                    // Clipped reference lines & traces
                    clipRect(
                        left = leftPad,
                        top = topPad,
                        right = leftPad + plotW,
                        bottom = topPad + plotH,
                    ) {
                        for (ref in cachedRefLines) {
                            drawLine(
                                color = ref.color,
                                start = Offset(leftPad, ref.y),
                                end = Offset(leftPad + plotW, ref.y),
                                strokeWidth = refStrokePx,
                                pathEffect = DASH_8_6,
                            )
                            ref.labelLayout?.let { drawText(it, topLeft = ref.labelPos) }
                        }
                        for (tp in cachedPaths) {
                            drawPath(path = tp.path, color = tp.color, style = tp.stroke)
                        }
                    }

                    // Scale badges
                    leftBadge?.let { b ->
                        drawRoundRect(color = b.fill, topLeft = b.topLeft, size = b.size, cornerRadius = corner3)
                        drawRoundRect(
                            color = b.border,
                            topLeft = b.topLeft,
                            size = b.size,
                            cornerRadius = corner3,
                            style = badgeBorderStroke,
                        )
                        drawText(b.measured, topLeft = b.textTopLeft)
                    }
                    rightBadge?.let { b ->
                        drawRoundRect(color = b.fill, topLeft = b.topLeft, size = b.size, cornerRadius = corner3)
                        drawRoundRect(
                            color = b.border,
                            topLeft = b.topLeft,
                            size = b.size,
                            cornerRadius = corner3,
                            style = badgeBorderStroke,
                        )
                        drawText(b.measured, topLeft = b.textTopLeft)
                    }

                    // Legend
                    for (entry in legendEntries) {
                        drawRect(
                            color = entry.color,
                            topLeft = entry.swatchTopLeft,
                            size = Size(swatchW, swatchH),
                        )
                        drawText(textLayoutResult = entry.measured, topLeft = entry.textTopLeft)
                    }

                    // Resonance lines & diamonds
                    for (pt in resPoints) {
                        drawLine(
                            color = colors.secondaryAccent.copy(alpha = 0.45f),
                            start = Offset(pt.rx, topPad),
                            end = Offset(pt.rx, topPad + plotH),
                            strokeWidth = resLineStrokePx,
                            pathEffect = RES_DOT_3_5,
                        )
                        drawDiamond(
                            center = Offset(pt.rx, topPad + plotH),
                            radius = diamondBotR,
                            fill = colors.secondaryAccent,
                            stroke = colors.chartBg,
                            strokeStyle = diamondStroke,
                        )
                        pt.seriesY?.let { ry ->
                            drawDiamond(
                                center = Offset(pt.rx, ry),
                                radius = diamondPtR,
                                fill = colors.secondaryAccent,
                                stroke = colors.chartBg,
                                strokeStyle = diamondStroke,
                            )
                        }
                    }

                    // Resonance pills
                    for (placed in placedPills) {
                        val pill = pendingPills[placed.index]
                        val pillX = placed.left
                        if (abs((pillX + pill.pillW / 2f) - pill.rx) > leaderThreshPx) {
                            drawLine(
                                color = colors.secondaryAccent.copy(alpha = 0.65f),
                                start = Offset(pill.rx, topPad + plotH + leaderStartOffset),
                                end = Offset(
                                    pill.rx.coerceIn(pillX + leaderInset, pillX + pill.pillW - leaderInset),
                                    pillY,
                                ),
                                strokeWidth = leaderStrokePx,
                            )
                        }
                        drawRoundRect(
                            color = colors.surfaceVariant,
                            topLeft = Offset(pillX, pillY),
                            size = Size(pill.pillW, pill.pillH),
                            cornerRadius = corner3,
                        )
                        drawRoundRect(
                            color = colors.surfaceBorder,
                            topLeft = Offset(pillX, pillY),
                            size = Size(pill.pillW, pill.pillH),
                            cornerRadius = corner3,
                            style = badgeBorderStroke,
                        )
                        drawText(textLayoutResult = pill.measured, topLeft = Offset(pillX + padH, pillY + padV))
                    }
                }
            },
    )
}

@Composable
private fun CartesianMarkerOverlay(
    data: CartesianChartData,
    leftRange: AxisRange?,
    rightRange: AxisRange?,
    hasResonanceLabels: Boolean,
    markers: List<ChartMarker>,
    activeMarkerId: Int,
    draggingMarkerId: Int?,
    colors: VnaColorPalette,
    textMeasurer: TextMeasurer,
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val leftPad = if (leftRange != null) 38.dp.toPx() else 6.dp.toPx()
        val rightPad = if (rightRange != null) 38.dp.toPx() else 6.dp.toPx()
        val topPad = 20.dp.toPx()
        val bottomPad = if (hasResonanceLabels) 35.dp.toPx() else 20.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(10f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(10f)

        val freqs = data.frequenciesHz
        val fMin = freqs.first().toDouble()
        val fMax = freqs.last().toDouble()
        val fSpan = max(1.0, fMax - fMin)

        val ringStroke = Stroke(width = 1.2.dp.toPx())
        val highlightStroke = Stroke(width = 1.2.dp.toPx())
        val corner4 = CornerRadius(4.dp.toPx(), 4.dp.toPx())
        val padH = 4.dp.toPx()
        val padV = 1.5.dp.toPx()
        val pillY = topPad + 2.dp.toPx()
        val dotRHi = 4.2.dp.toPx()
        val dotRLo = 3.2.dp.toPx()
        val lineWHi = 1.6.dp.toPx()
        val lineWLo = 1.1.dp.toPx()

        val orderedMarkers = markers.sortedBy { if (it.id == activeMarkerId || it.id == draggingMarkerId) 1 else 0 }

        for (marker in orderedMarkers) {
            val idx = marker.index
            if (idx !in freqs.indices) continue
            val isHighlighted = marker.id == activeMarkerId || marker.id == draggingMarkerId
            val mx = (leftPad + ((freqs[idx].toDouble() - fMin) / fSpan) * plotW).toFloat()

            drawLine(
                color = marker.color,
                start = Offset(mx, topPad),
                end = Offset(mx, topPad + plotH),
                strokeWidth = if (isHighlighted) lineWHi else lineWLo,
                pathEffect = DASH_6_5,
            )

            val dotR = if (isHighlighted) dotRHi else dotRLo
            for (trace in data.series) {
                if (trace.isReference) continue
                val range = if (trace.axis == AxisSide.RIGHT) rightRange else leftRange
                if (range == null || idx >= trace.values.size) continue
                val v = trace.values[idx]
                if (!v.isFinite()) continue
                val span = (range.max - range.min).coerceAtLeast(1e-12)
                val my = (topPad + plotH - ((v - range.min) / span) * plotH).toFloat()
                if (my in topPad..(topPad + plotH)) {
                    drawCircle(color = trace.color, radius = dotR, center = Offset(mx, my))
                    drawCircle(color = colors.chartBg, radius = dotR, center = Offset(mx, my), style = ringStroke)
                }
            }

            val badgeTextColor = if (marker.color.luminance() > 0.5f) colors.onLightBadge else colors.onDarkBadge
            val badgeTextStyle = TextStyle(
                color = badgeTextColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            )
            val measured = textMeasurer.measure(marker.label, badgeTextStyle)
            val pillW = measured.size.width + padH * 2f
            val pillH = measured.size.height + padV * 2f
            val pillX = (mx - pillW / 2f).coerceIn(leftPad + 1f, leftPad + plotW - pillW - 1f)

            drawRoundRect(
                color = marker.color,
                topLeft = Offset(pillX, pillY),
                size = Size(pillW, pillH),
                cornerRadius = corner4,
            )
            if (isHighlighted) {
                drawRoundRect(
                    color = colors.textPrimary,
                    topLeft = Offset(pillX, pillY),
                    size = Size(pillW, pillH),
                    cornerRadius = corner4,
                    style = highlightStroke,
                )
            }
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(pillX + padH, pillY + padV),
            )
        }
    }
}

private fun DrawScope.drawDiamond(
    center: Offset,
    radius: Float,
    fill: Color,
    stroke: Color,
    strokeStyle: Stroke,
) {
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + radius, center.y)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - radius, center.y)
        close()
    }
    drawPath(path = path, color = fill)
    drawPath(path = path, color = stroke, style = strokeStyle)
}
