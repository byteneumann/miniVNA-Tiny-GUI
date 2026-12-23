package com.minivna.tiny.ui.charts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.TempSample
import com.minivna.tiny.viewmodel.ThermalStability
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

private data class CachedAxisLabel(
    val coord: Float,
    val measured: TextLayoutResult,
    val topLeft: Offset,
)

/**
 * Dual-axis warm-up chart showing Temperature (°C, left Y-axis) and logarithmic Heating Rate
 * magnitude (|dT/dt|, |K/min|, right Y-axis) vs elapsed time (min), with subtle rate stability
 * bands (`|dT/dt| < 0.2` Stable, `0.2..0.5` Ready), an optional calibration reference temperature
 * hairline, and no text inside the plot area.
 */
@Composable
fun ThermalHistoryChart(
    history: List<TempSample>,
    modifier: Modifier = Modifier,
    calibrationTempC: Double? = null,
    calibrationWarning: Boolean = false,
) {
    val colors = VnaTheme.colors
    val textMeasurer = rememberTextMeasurer(cacheSize = 32)

    val plotPoints = remember(history) {
        ThermalStability.buildPlotSeries(history)
    }
    val maxElapsedSec = plotPoints.lastOrNull()?.elapsedSec ?: 0.0
    val durationSec = remember(maxElapsedSec) { ThermalStability.computePlotDurationSec(maxElapsedSec) }
    val tickStepMin = remember(durationSec) { ThermalStability.computeTimeTickStepMin(durationSec) }

    val tempRange = remember(plotPoints) {
        ThermalStability.computeTempAxisRange(plotPoints.map { it.tempC })
    }
    val rateRange = remember(plotPoints) {
        ThermalStability.computeRateAxisRange(plotPoints.mapNotNull { it.rateCPerMin })
    }
    val rateTicks = remember(rateRange) {
        ThermalStability.computeLogRateTicks(rateRange.first, rateRange.second)
    }

    val tempAxisLabelStyle = remember(colors.primaryAccent) {
        TextStyle(
            color = colors.primaryAccent.copy(alpha = 0.88f),
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
    val rateAxisLabelStyle = remember(colors.thermalWarming) {
        TextStyle(
            color = colors.thermalWarming.copy(alpha = 0.92f),
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
    val timeAxisLabelStyle = remember(colors.textMuted) {
        TextStyle(color = colors.textMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
    }

    val chartShape = remember { RoundedCornerShape(8.dp) }

    Spacer(
        modifier = modifier
            .fillMaxSize()
            .clip(chartShape)
            .background(colors.chartBg)
            .border(1.dp, colors.chartBorder, chartShape)
            .drawWithCache {
                val leftPad = 34.dp.toPx()
                val rightPad = 36.dp.toPx()
                val topPad = 8.dp.toPx()
                val bottomPad = 20.dp.toPx()
                val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val rightEdgeX = leftPad + plotW

                val (minT, maxT) = tempRange
                val spanT = max(1.0, maxT - minT)
                val (minR, maxR) = rateRange

                fun xForSec(sec: Double): Float =
                    (leftPad + (sec / durationSec).coerceIn(0.0, 1.0) * plotW).toFloat()

                fun yForTemp(temp: Double): Float =
                    (topPad + plotH - ((temp - minT) / spanT) * plotH).toFloat()

                fun yForRate(rate: Double): Float =
                    (topPad + plotH - ThermalStability.normalizedLogRateFraction(rate, minR, maxR) * plotH).toFloat()

                val dashPx = 4.dp.toPx()
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(dashPx, dashPx), 0f)
                val hairlineWidth = 0.75.dp.toPx()
                val gridStrokePx = 1.dp.toPx()
                val calStrokePx = 1.dp.toPx()
                val tickLen = 3.dp.toPx()
                val borderStroke = Stroke(width = 1.dp.toPx())
                val rateStroke = Stroke(
                    width = 1.75.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )
                val tempStroke = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )
                val rateDotBgR = 3.5.dp.toPx()
                val rateDotFgR = 2.4.dp.toPx()
                val tempDotBgR = 4.dp.toPx()
                val tempDotFgR = 2.8.dp.toPx()

                val stableTopY = yForRate(ThermalStability.STABLE_MAX_RATE_C_PER_MIN).coerceIn(topPad, topPad + plotH)
                val stableBotY = topPad + plotH
                val stableLineY = ThermalStability.STABLE_MAX_RATE_C_PER_MIN
                    .takeIf { it > minR && it < maxR }
                    ?.let { yForRate(it) }

                val readyTopY = yForRate(ThermalStability.READY_MAX_RATE_C_PER_MIN).coerceIn(topPad, topPad + plotH)
                val readyBotY = stableTopY
                val readyLineY = ThermalStability.READY_MAX_RATE_C_PER_MIN
                    .takeIf { it > minR && it < maxR }
                    ?.let { yForRate(it) }

                val calY = if (calibrationTempC != null && calibrationTempC.isFinite() && calibrationTempC in minT..maxT) {
                    yForTemp(calibrationTempC)
                } else {
                    null
                }

                val tempLabels = mutableListOf<CachedAxisLabel>()
                val tempStep = if (spanT > 60.0) 15.0 else 10.0
                var tTick = ceil(minT / tempStep) * tempStep
                var guard = 0
                while (tTick <= maxT + 0.01 && guard++ < 20) {
                    val y = yForTemp(tTick)
                    val txt = String.format(Locale.US, "%.0f°", tTick)
                    val m = textMeasurer.measure(txt, tempAxisLabelStyle)
                    tempLabels.add(
                        CachedAxisLabel(
                            y,
                            m,
                            Offset(
                                (leftPad - m.size.width - 4.dp.toPx()).coerceAtLeast(2f),
                                (y - m.size.height / 2f).coerceIn(topPad - 2f, topPad + plotH - m.size.height + 2f),
                            ),
                        ),
                    )
                    tTick += tempStep
                }

                val rateLabels = mutableListOf<CachedAxisLabel>()
                rateTicks.forEach { rTick ->
                    val y = yForRate(rTick)
                    if (y in (topPad - 0.5f)..(topPad + plotH + 0.5f)) {
                        val txt = when {
                            rTick >= 1.0 -> String.format(Locale.US, "%.0f", rTick)
                            rTick >= 0.1 -> String.format(Locale.US, "%.1f", rTick)
                            else -> String.format(Locale.US, "%.2f", rTick)
                        }
                        val m = textMeasurer.measure(txt, rateAxisLabelStyle)
                        rateLabels.add(
                            CachedAxisLabel(
                                y,
                                m,
                                Offset(
                                    (rightEdgeX + 4.dp.toPx()).coerceAtMost(size.width - m.size.width - 2f),
                                    (y - m.size.height / 2f).coerceIn(topPad - 2f, topPad + plotH - m.size.height + 2f),
                                ),
                            ),
                        )
                    }
                }

                val timeLabels = mutableListOf<CachedAxisLabel>()
                val durationMin = (durationSec / 60.0).toInt()
                var mTick = 0
                guard = 0
                while (mTick <= durationMin && guard++ < 40) {
                    val x = xForSec(mTick * 60.0)
                    val m = textMeasurer.measure("${mTick}m", timeAxisLabelStyle)
                    val tx = when {
                        mTick == 0 -> x
                        mTick >= durationMin -> x - m.size.width
                        else -> x - m.size.width / 2f
                    }.coerceIn(2f, size.width - m.size.width - 2f)
                    timeLabels.add(CachedAxisLabel(x, m, Offset(tx, topPad + plotH + 3.dp.toPx())))
                    mTick += tickStepMin
                }

                // Precompute rate curve segments and temperature path
                val ratePaths = mutableListOf<Path>()
                var currentRatePath: Path? = null
                var lastValidRateOffset: Offset? = null
                if (plotPoints.isNotEmpty()) {
                    for (pt in plotPoints) {
                        val r = pt.rateCPerMin
                        if (r != null && r.isFinite()) {
                            val x = xForSec(pt.elapsedSec)
                            val y = yForRate(r)
                            val p = currentRatePath
                            if (p == null) {
                                currentRatePath = Path().apply { moveTo(x, y) }
                            } else {
                                p.lineTo(x, y)
                            }
                            lastValidRateOffset = Offset(x, y)
                        } else if (currentRatePath != null) {
                            ratePaths.add(currentRatePath)
                            currentRatePath = null
                        }
                    }
                    currentRatePath?.let { ratePaths.add(it) }
                }

                val tempPath = if (plotPoints.size >= 2) {
                    Path().apply {
                        plotPoints.forEachIndexed { i, pt ->
                            val x = xForSec(pt.elapsedSec)
                            val y = yForTemp(pt.tempC)
                            if (i == 0) moveTo(x, y) else lineTo(x, y)
                        }
                    }
                } else {
                    null
                }

                val lastTempOffset = plotPoints.lastOrNull()?.let {
                    Offset(xForSec(it.elapsedSec), yForTemp(it.tempC))
                }

                val readyBandColor = colors.thermalReady.copy(alpha = if (colors.isDark) 0.06f else 0.07f)
                val readyLineColor = colors.thermalReady.copy(alpha = if (colors.isDark) 0.35f else 0.42f)
                val stableBandColor = colors.thermalStable.copy(alpha = if (colors.isDark) 0.11f else 0.12f)
                val stableLineColor = colors.thermalStable.copy(alpha = if (colors.isDark) 0.38f else 0.44f)
                val calLineColor = if (calibrationWarning) {
                    colors.thermalCalWarn.copy(alpha = 0.70f)
                } else {
                    colors.textSubtle.copy(alpha = 0.45f)
                }
                val rateTickColor = colors.thermalWarming.copy(alpha = 0.60f)

                onDrawBehind {
                    clipRect(left = leftPad, top = topPad, right = rightEdgeX, bottom = topPad + plotH) {
                        if (readyBotY > readyTopY) {
                            drawRect(
                                color = readyBandColor,
                                topLeft = Offset(leftPad, readyTopY),
                                size = Size(plotW, readyBotY - readyTopY),
                            )
                        }
                        if (readyLineY != null) {
                            drawLine(
                                color = readyLineColor,
                                start = Offset(leftPad, readyLineY),
                                end = Offset(rightEdgeX, readyLineY),
                                strokeWidth = hairlineWidth,
                                pathEffect = dashEffect,
                            )
                        }
                        if (stableBotY > stableTopY) {
                            drawRect(
                                color = stableBandColor,
                                topLeft = Offset(leftPad, stableTopY),
                                size = Size(plotW, stableBotY - stableTopY),
                            )
                        }
                        if (stableLineY != null) {
                            drawLine(
                                color = stableLineColor,
                                start = Offset(leftPad, stableLineY),
                                end = Offset(rightEdgeX, stableLineY),
                                strokeWidth = hairlineWidth,
                            )
                        }
                        if (calY != null) {
                            drawLine(
                                color = calLineColor,
                                start = Offset(leftPad, calY),
                                end = Offset(rightEdgeX, calY),
                                strokeWidth = calStrokePx,
                                pathEffect = dashEffect,
                            )
                        }
                    }

                    for (lbl in tempLabels) {
                        drawLine(
                            color = colors.chartGrid,
                            start = Offset(leftPad, lbl.coord),
                            end = Offset(rightEdgeX, lbl.coord),
                            strokeWidth = gridStrokePx,
                        )
                        drawText(textLayoutResult = lbl.measured, topLeft = lbl.topLeft)
                    }

                    for (lbl in rateLabels) {
                        drawLine(
                            color = rateTickColor,
                            start = Offset(rightEdgeX - tickLen, lbl.coord),
                            end = Offset(rightEdgeX, lbl.coord),
                            strokeWidth = gridStrokePx,
                        )
                        drawText(textLayoutResult = lbl.measured, topLeft = lbl.topLeft)
                    }

                    for (lbl in timeLabels) {
                        drawLine(
                            color = colors.chartGrid,
                            start = Offset(lbl.coord, topPad),
                            end = Offset(lbl.coord, topPad + plotH),
                            strokeWidth = gridStrokePx,
                        )
                        drawText(textLayoutResult = lbl.measured, topLeft = lbl.topLeft)
                    }

                    drawRect(
                        color = colors.chartBorder,
                        topLeft = Offset(leftPad, topPad),
                        size = Size(plotW, plotH),
                        style = borderStroke,
                    )

                    if (lastTempOffset != null) {
                        clipRect(left = leftPad, top = topPad, right = rightEdgeX, bottom = topPad + plotH) {
                            for (p in ratePaths) {
                                drawPath(path = p, color = colors.thermalWarming, style = rateStroke)
                            }
                            tempPath?.let { p ->
                                drawPath(path = p, color = colors.primaryAccent, style = tempStroke)
                            }
                        }
                        lastValidRateOffset?.let { center ->
                            if (center.x in leftPad..rightEdgeX && center.y in topPad..(topPad + plotH)) {
                                drawCircle(color = colors.chartBg, radius = rateDotBgR, center = center)
                                drawCircle(color = colors.thermalWarming, radius = rateDotFgR, center = center)
                            }
                        }
                        if (lastTempOffset.x in leftPad..rightEdgeX && lastTempOffset.y in topPad..(topPad + plotH)) {
                            drawCircle(color = colors.chartBg, radius = tempDotBgR, center = lastTempOffset)
                            drawCircle(color = colors.primaryAccent, radius = tempDotFgR, center = lastTempOffset)
                        }
                    }
                }
            },
    )
}
