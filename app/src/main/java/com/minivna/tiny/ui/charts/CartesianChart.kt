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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minivna.tiny.ui.format.RfFormatters
import com.minivna.tiny.ui.theme.VnaTheme
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

data class ChartSeries(
    val label: String,
    val color: Color,
    val axis: AxisSide,
    val values: List<Double>,
    val fixedMin: Double? = null,
    val fixedMax: Double? = null,
    val softMax: Double? = null,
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

@Composable
fun CartesianChart(
    data: CartesianChartData?,
    markers: List<ChartMarker> = emptyList(),
    activeMarkerId: Int = 1,
    onMarkerMove: ((markerId: Int, index: Int) -> Unit)? = null,
    onMarkerSelect: ((markerId: Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
    resonances: List<ResonanceAnnotation> = emptyList(),
    leftAxisScaleBadge: String? = null,
    rightAxisScaleBadge: String? = null,
    onLeftAxisTap: (() -> Unit)? = null,
    onRightAxisTap: (() -> Unit)? = null,
) {
    val colors = VnaTheme.colors
    val textMeasurer = rememberTextMeasurer()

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

    Canvas(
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
        val leftPad = if (leftRange != null) 38.dp.toPx() else 6.dp.toPx()
        val rightPad = if (rightRange != null) 38.dp.toPx() else 6.dp.toPx()
        val topPad = 20.dp.toPx()
        val hasResonanceLabels = data != null &&
            data.frequenciesHz.isNotEmpty() &&
            resonances.any { it.index in data.frequenciesHz.indices && it.label.isNotEmpty() }
        val bottomPad = if (hasResonanceLabels) 35.dp.toPx() else 20.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(10f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(10f)

        drawRect(
            color = colors.chartBorder,
            topLeft = Offset(leftPad, topPad),
            size = Size(plotW, plotH),
            style = Stroke(width = 1.dp.toPx()),
        )

        if (data == null || data.frequenciesHz.isEmpty() || data.series.isEmpty()) {
            val measured = textMeasurer.measure(data?.emptyMessage ?: "No sweep data", emptyStyle)
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(
                    x = (leftPad + (plotW - measured.size.width) / 2f).coerceAtLeast(4f),
                    y = topPad + (plotH - measured.size.height) / 2f,
                ),
            )
            return@Canvas
        }

        val freqs = data.frequenciesHz
        val fMin = freqs.first().toDouble()
        val fMax = freqs.last().toDouble()
        val fSpan = max(1.0, fMax - fMin)

        // Vertical frequency grid & short ticks (round multiples of 10/20/50/100...)
        val xTargetTicks = (plotW / 68.dp.toPx()).toInt().coerceIn(3, 8)
        val xTickFreqs = ChartMath.computeGridTicks(fMin, fMax, xTargetTicks)
        val xTickY = if (hasResonanceLabels) topPad + plotH + 20.dp.toPx() else topPad + plotH + 2.dp.toPx()
        var lastXLabelEnd = Float.NEGATIVE_INFINITY
        for (f in xTickFreqs) {
            val x = (leftPad + ((f - fMin) / fSpan) * plotW).toFloat()
            if (x in (leftPad - 1f)..(leftPad + plotW + 1f)) {
                drawLine(
                    color = colors.chartGrid,
                    start = Offset(x, topPad),
                    end = Offset(x, topPad + plotH),
                    strokeWidth = 1.dp.toPx(),
                )
                val tickMeasured = textMeasurer.measure(RfFormatters.formatFreqShort(f), labelStyle)
                val tx = (x - tickMeasured.size.width / 2f).coerceIn(2f, size.width - tickMeasured.size.width - 2f)
                if (tx >= lastXLabelEnd + 4.dp.toPx()) {
                    drawText(
                        textLayoutResult = tickMeasured,
                        topLeft = Offset(tx, xTickY),
                    )
                    lastXLabelEnd = tx + tickMeasured.size.width
                }
            }
        }

        // Horizontal grid & left axis ticks (round multiples of 10/20/50/100...)
        val yTargetTicks = (plotH / 34.dp.toPx()).toInt().coerceIn(4, 7)
        val primaryRange = leftRange ?: rightRange
        if (primaryRange != null) {
            val spanP = primaryRange.max - primaryRange.min
            val yTicks = ChartMath.computeGridTicks(primaryRange.min, primaryRange.max, yTargetTicks)
            for (valTick in yTicks) {
                val y = (topPad + plotH - ((valTick - primaryRange.min) / spanP) * plotH).toFloat()
                if (y in (topPad - 1f)..(topPad + plotH + 1f)) {
                    drawLine(
                        color = colors.chartGrid,
                        start = Offset(leftPad, y),
                        end = Offset(leftPad + plotW, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                    if (leftRange != null) {
                        val txt = ChartMath.formatAxisTick(valTick, spanP)
                        val m = textMeasurer.measure(txt, labelStyle)
                        drawText(
                            textLayoutResult = m,
                            topLeft = Offset(
                                (leftPad - m.size.width - 3.dp.toPx()).coerceAtLeast(1f),
                                (y - m.size.height / 2f).coerceIn(topPad - 4f, topPad + plotH - m.size.height),
                            ),
                        )
                    }
                }
            }
        }

        // Right axis ticks (round multiples of 10/20/50/100...)
        if (rightRange != null) {
            val spanR = rightRange.max - rightRange.min
            val rightTicks = ChartMath.computeGridTicks(rightRange.min, rightRange.max, yTargetTicks)
            for (valTick in rightTicks) {
                val y = (topPad + plotH - ((valTick - rightRange.min) / spanR) * plotH).toFloat()
                if (y in (topPad - 1f)..(topPad + plotH + 1f)) {
                    val txt = ChartMath.formatAxisTick(valTick, spanR)
                    val m = textMeasurer.measure(txt, rightLabelStyle)
                    drawText(
                        textLayoutResult = m,
                        topLeft = Offset(
                            (leftPad + plotW + 3.dp.toPx()).coerceAtMost(size.width - m.size.width - 1f),
                            (y - m.size.height / 2f).coerceIn(topPad - 4f, topPad + plotH - m.size.height),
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

        if (leftZeroY != null) {
            drawLine(
                color = colors.chartZeroAxis,
                start = Offset(leftPad, leftZeroY),
                end = Offset(leftPad + plotW, leftZeroY),
                strokeWidth = 1.4.dp.toPx(),
            )
        }
        if (rightZeroY != null && (leftZeroY == null || abs(rightZeroY - leftZeroY) > 2.dp.toPx())) {
            val distinctFromLeft = leftZeroY != null
            drawLine(
                color = if (distinctFromLeft) colors.chartRightAxisText.copy(alpha = 0.70f) else colors.chartZeroAxis,
                start = Offset(leftPad, rightZeroY),
                end = Offset(leftPad + plotW, rightZeroY),
                strokeWidth = 1.4.dp.toPx(),
                pathEffect = if (distinctFromLeft) PathEffect.dashPathEffect(floatArrayOf(10f, 5f), 0f) else null,
            )
        }

        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
        for (hlHz in data.highlightsHz) {
            val hx = (leftPad + ((hlHz - fMin) / fSpan) * plotW).toFloat()
            if (hx in leftPad..(leftPad + plotW)) {
                drawLine(
                    color = colors.marker1.copy(alpha = 0.55f),
                    start = Offset(hx, topPad),
                    end = Offset(hx, topPad + plotH),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = dashEffect,
                )
            }
        }

        // Clipped traces
        clipRect(
            left = leftPad,
            top = topPad,
            right = leftPad + plotW,
            bottom = topPad + plotH,
        ) {
            for (refLine in data.horizontalRefLines) {
                val range = if (refLine.axis == AxisSide.RIGHT) rightRange else leftRange
                if (range == null || !refLine.value.isFinite()) continue
                val span = (range.max - range.min).coerceAtLeast(1e-12)
                val ry = (topPad + plotH - ((refLine.value - range.min) / span) * plotH).toFloat()
                if (ry in (topPad - 1f)..(topPad + plotH + 1f)) {
                    drawLine(
                        color = refLine.color,
                        start = Offset(leftPad, ry),
                        end = Offset(leftPad + plotW, ry),
                        strokeWidth = 1.3.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                    )
                    if (!refLine.label.isNullOrBlank()) {
                        val refStyle = scaleBadgeStyle.copy(color = refLine.color, fontSize = 9.5.sp)
                        val m = textMeasurer.measure(refLine.label, refStyle)
                        val tx = if (refLine.axis == AxisSide.LEFT) {
                            (leftPad + 4.dp.toPx()).coerceAtMost(leftPad + plotW - m.size.width - 2f)
                        } else {
                            (leftPad + plotW - m.size.width - 4.dp.toPx()).coerceAtLeast(leftPad + 2f)
                        }
                        val ty = (ry - m.size.height - 2.dp.toPx()).coerceAtLeast(topPad + 2f)
                        drawText(m, topLeft = Offset(tx, ty))
                    }
                }
            }

            val refSeries = data.series.filter { it.isReference }
            val liveSeries = data.series.filter { !it.isReference }
            for (trace in refSeries + liveSeries) {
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
                drawPath(
                    path = path,
                    color = trace.color,
                    style = Stroke(width = if (trace.isReference) 1.6.dp.toPx() else 2.0.dp.toPx()),
                )
            }
        }

        // Y-scale badges (subtle surface tint for "Auto", highlighted accent for locked scales)
        var leftBadgeRight = 0f
        if (!leftAxisScaleBadge.isNullOrBlank() && leftRange != null) {
            val isAuto = leftAxisScaleBadge.equals("Auto", ignoreCase = true)
            val style = if (isAuto) scaleBadgeStyle.copy(color = colors.textMuted) else scaleBadgeStyle
            val fill = if (isAuto) colors.surfaceVariant else colors.primaryAccent.copy(alpha = 0.16f)
            val border = if (isAuto) colors.surfaceBorder else colors.primaryAccent
            val m = textMeasurer.measure(leftAxisScaleBadge, style)
            val padX = 3.dp.toPx()
            val padY = 1.dp.toPx()
            val bw = m.size.width + padX * 2f
            val bh = m.size.height + padY * 2f
            drawRoundRect(
                color = fill,
                topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            )
            drawRoundRect(
                color = border,
                topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(width = 0.8.dp.toPx()),
            )
            drawText(m, topLeft = Offset(1.dp.toPx() + padX, 1.dp.toPx() + padY))
            leftBadgeRight = 1.dp.toPx() + bw
        }

        var rightBadgeLeft = size.width
        if (!rightAxisScaleBadge.isNullOrBlank() && rightRange != null) {
            val isAuto = rightAxisScaleBadge.equals("Auto", ignoreCase = true)
            val style = if (isAuto) scaleBadgeStyle.copy(color = colors.textMuted) else scaleBadgeStyle
            val fill = if (isAuto) colors.surfaceVariant else colors.primaryAccent.copy(alpha = 0.16f)
            val border = if (isAuto) colors.surfaceBorder else colors.primaryAccent
            val m = textMeasurer.measure(rightAxisScaleBadge, style)
            val padX = 3.dp.toPx()
            val padY = 1.dp.toPx()
            val bw = m.size.width + padX * 2f
            val bh = m.size.height + padY * 2f
            val bx = (size.width - bw - 1.dp.toPx()).coerceAtLeast(leftPad + 10f)
            drawRoundRect(
                color = fill,
                topLeft = Offset(bx, 1.dp.toPx()),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            )
            drawRoundRect(
                color = border,
                topLeft = Offset(bx, 1.dp.toPx()),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(width = 0.8.dp.toPx()),
            )
            drawText(m, topLeft = Offset(bx + padX, 1.dp.toPx() + padY))
            rightBadgeLeft = bx
        }

        // Legend along top
        var lx = max(leftPad + 2.dp.toPx(), leftBadgeRight + 4.dp.toPx())
        val maxLegendX = (rightBadgeLeft - 4.dp.toPx()).coerceAtMost(size.width - 4.dp.toPx())
        for (t in data.series.filter { !it.isReference }) {
            val sideTag = if (t.axis == AxisSide.RIGHT) "R" else "L"
            val text = "${t.label}($sideTag)"
            val m = textMeasurer.measure(text, legendStyle)
            if (lx + 10.dp.toPx() + m.size.width > maxLegendX) break
            drawRect(
                color = t.color,
                topLeft = Offset(lx, 7.dp.toPx()),
                size = Size(8.dp.toPx(), 3.dp.toPx()),
            )
            drawText(
                textLayoutResult = m,
                topLeft = Offset(lx + 10.dp.toPx(), 2.dp.toPx()),
            )
            lx += 10.dp.toPx() + m.size.width + 8.dp.toPx()
        }
        if (data.series.any { it.isReference }) {
            val m = textMeasurer.measure("Prev", legendStyle.copy(color = colors.traceCompare))
            if (lx + 10.dp.toPx() + m.size.width <= maxLegendX) {
                drawRect(
                    color = colors.traceCompare,
                    topLeft = Offset(lx, 7.dp.toPx()),
                    size = Size(8.dp.toPx(), 3.dp.toPx()),
                )
                drawText(
                    textLayoutResult = m,
                    topLeft = Offset(lx + 10.dp.toPx(), 2.dp.toPx()),
                )
            }
        }

        // Detected resonance points
        val resDotEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 5f), 0f)
        val padH = 3.dp.toPx()
        val padV = 0.5.dp.toPx()
        val pillY = topPad + plotH + 4.5.dp.toPx()
        data class MeasuredResonancePill(
            val rx: Float,
            val measured: androidx.compose.ui.text.TextLayoutResult,
            val pillW: Float,
            val pillH: Float,
        )
        val pendingPills = mutableListOf<MeasuredResonancePill>()
        for (res in resonances.sortedBy { it.index }) {
            val idx = res.index
            if (idx !in freqs.indices) continue
            val rx = (leftPad + ((freqs[idx].toDouble() - fMin) / fSpan) * plotW).toFloat()
            drawLine(
                color = colors.secondaryAccent.copy(alpha = 0.45f),
                start = Offset(rx, topPad),
                end = Offset(rx, topPad + plotH),
                strokeWidth = 1.dp.toPx(),
                pathEffect = resDotEffect,
            )

            // Diamond centered on the bottom plot border
            drawDiamond(
                center = Offset(rx, topPad + plotH),
                radius = 3.8.dp.toPx(),
                fill = colors.secondaryAccent,
                stroke = colors.chartBg,
            )

            // Diamond on primary series point if finite
            val firstSeries = data.series.firstOrNull()
            if (firstSeries != null && idx < firstSeries.values.size) {
                val range = if (firstSeries.axis == AxisSide.RIGHT) rightRange else leftRange
                val v = firstSeries.values[idx]
                if (range != null && v.isFinite()) {
                    val span = (range.max - range.min).coerceAtLeast(1e-12)
                    val ry = (topPad + plotH - ((v - range.min) / span) * plotH).toFloat()
                    if (ry in topPad..(topPad + plotH)) {
                        drawDiamond(
                            center = Offset(rx, ry),
                            radius = 4.2.dp.toPx(),
                            fill = colors.secondaryAccent,
                            stroke = colors.chartBg,
                        )
                    }
                }
            }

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
        for (placed in placedPills) {
            val pill = pendingPills[placed.index]
            val pillX = placed.left
            if (abs((pillX + pill.pillW / 2f) - pill.rx) > 4.dp.toPx()) {
                drawLine(
                    color = colors.secondaryAccent.copy(alpha = 0.65f),
                    start = Offset(pill.rx, topPad + plotH + 3.dp.toPx()),
                    end = Offset(
                        pill.rx.coerceIn(pillX + 3.dp.toPx(), pillX + pill.pillW - 3.dp.toPx()),
                        pillY,
                    ),
                    strokeWidth = 0.8.dp.toPx(),
                )
            }
            drawRoundRect(
                color = colors.surfaceVariant,
                topLeft = Offset(pillX, pillY),
                size = Size(pill.pillW, pill.pillH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            )
            drawRoundRect(
                color = colors.surfaceBorder,
                topLeft = Offset(pillX, pillY),
                size = Size(pill.pillW, pill.pillH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(width = 0.8.dp.toPx()),
            )
            drawText(
                textLayoutResult = pill.measured,
                topLeft = Offset(pillX + padH, pillY + padV),
            )
        }

        // Draw markers (inactive first, active/dragged on top)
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
                strokeWidth = if (isHighlighted) 1.6.dp.toPx() else 1.1.dp.toPx(),
                pathEffect = dashEffect,
            )

            for (trace in data.series.filter { !it.isReference }) {
                val range = if (trace.axis == AxisSide.RIGHT) rightRange else leftRange
                if (range == null || idx >= trace.values.size) continue
                val v = trace.values[idx]
                if (!v.isFinite()) continue
                val span = (range.max - range.min).coerceAtLeast(1e-12)
                val my = (topPad + plotH - ((v - range.min) / span) * plotH).toFloat()
                if (my in topPad..(topPad + plotH)) {
                    drawCircle(
                        color = trace.color,
                        radius = if (isHighlighted) 4.2.dp.toPx() else 3.2.dp.toPx(),
                        center = Offset(mx, my),
                    )
                    drawCircle(
                        color = colors.chartBg,
                        radius = if (isHighlighted) 4.2.dp.toPx() else 3.2.dp.toPx(),
                        center = Offset(mx, my),
                        style = Stroke(width = 1.2.dp.toPx()),
                    )
                }
            }

            val badgeTextColor = if (marker.color.luminance() > 0.5f) Color(0xFF0F172A) else Color.White
            val badgeTextStyle = TextStyle(
                color = badgeTextColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            )
            val measured = textMeasurer.measure(marker.label, badgeTextStyle)
            val padH = 4.dp.toPx()
            val padV = 1.5.dp.toPx()
            val pillW = measured.size.width + padH * 2f
            val pillH = measured.size.height + padV * 2f
            val pillX = (mx - pillW / 2f).coerceIn(leftPad + 1f, leftPad + plotW - pillW - 1f)
            val pillY = topPad + 2.dp.toPx()

            drawRoundRect(
                color = marker.color,
                topLeft = Offset(pillX, pillY),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            )
            if (isHighlighted) {
                drawRoundRect(
                    color = colors.textPrimary,
                    topLeft = Offset(pillX, pillY),
                    size = Size(pillW, pillH),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    style = Stroke(width = 1.2.dp.toPx()),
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
) {
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + radius, center.y)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - radius, center.y)
        close()
    }
    drawPath(path = path, color = fill)
    drawPath(path = path, color = stroke, style = Stroke(width = 1.1.dp.toPx()))
}
