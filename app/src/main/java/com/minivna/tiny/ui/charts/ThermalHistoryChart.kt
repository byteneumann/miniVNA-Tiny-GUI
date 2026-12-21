package com.minivna.tiny.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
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
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * Dual-axis warm-up chart showing Temperature (°C, left Y-axis) and Heating Rate (dT/dt, °C/min,
 * right Y-axis) vs elapsed time (min), with subtle rate stability bands (`|dT/dt| < 0.2` Stable,
 * `< 0.5` Ready), an optional calibration reference temperature hairline, and no text inside the
 * plot area.
 */
@Composable
fun ThermalHistoryChart(
    history: List<TempSample>,
    modifier: Modifier = Modifier,
    calibrationTempC: Double? = null,
    calibrationWarning: Boolean = false,
) {
    val colors = VnaTheme.colors
    val textMeasurer = rememberTextMeasurer()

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
        ChartMath.computeGridTicks(rateRange.first, rateRange.second, targetTicks = 4)
    }
    val rateTickStep = remember(rateTicks, rateRange) {
        if (rateTicks.size >= 2) abs(rateTicks[1] - rateTicks[0]) else (rateRange.second - rateRange.first)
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

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.chartBg)
            .border(1.dp, colors.chartBorder, RoundedCornerShape(8.dp)),
    ) {
        val leftPad = 34.dp.toPx()
        val rightPad = 34.dp.toPx()
        val topPad = 8.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val (minT, maxT) = tempRange
        val spanT = max(1.0, maxT - minT)
        val (minR, maxR) = rateRange
        val spanR = max(0.5, maxR - minR)

        fun xForSec(sec: Double): Float =
            (leftPad + (sec / durationSec).coerceIn(0.0, 1.0) * plotW).toFloat()

        fun yForTemp(temp: Double): Float =
            (topPad + plotH - ((temp - minT) / spanT) * plotH).toFloat()

        fun yForRate(rate: Double): Float =
            (topPad + plotH - ((rate - minR) / spanR) * plotH).toFloat()

        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)
        val hairlineWidth = 0.75.dp.toPx()

        // Rate stability bands (right axis) & optional calibration temp reference (left axis)
        clipRect(left = leftPad, top = topPad, right = leftPad + plotW, bottom = topPad + plotH) {
            val readyTopY = yForRate(ThermalStability.READY_MAX_RATE_C_PER_MIN).coerceIn(topPad, topPad + plotH)
            val readyBotY = yForRate(-ThermalStability.READY_MAX_RATE_C_PER_MIN).coerceIn(topPad, topPad + plotH)
            if (readyBotY > readyTopY) {
                drawRect(
                    color = colors.thermalReady.copy(alpha = if (colors.isDark) 0.06f else 0.07f),
                    topLeft = Offset(leftPad, readyTopY),
                    size = Size(plotW, readyBotY - readyTopY),
                )
            }
            val readyLineColor = colors.thermalReady.copy(alpha = if (colors.isDark) 0.35f else 0.42f)
            listOf(ThermalStability.READY_MAX_RATE_C_PER_MIN, -ThermalStability.READY_MAX_RATE_C_PER_MIN).forEach { boundR ->
                if (boundR > minR && boundR < maxR) {
                    val y = yForRate(boundR)
                    drawLine(
                        color = readyLineColor,
                        start = Offset(leftPad, y),
                        end = Offset(leftPad + plotW, y),
                        strokeWidth = hairlineWidth,
                        pathEffect = dashEffect,
                    )
                }
            }

            val stableTopY = yForRate(ThermalStability.STABLE_MAX_RATE_C_PER_MIN).coerceIn(topPad, topPad + plotH)
            val stableBotY = yForRate(-ThermalStability.STABLE_MAX_RATE_C_PER_MIN).coerceIn(topPad, topPad + plotH)
            if (stableBotY > stableTopY) {
                drawRect(
                    color = colors.thermalStable.copy(alpha = if (colors.isDark) 0.11f else 0.12f),
                    topLeft = Offset(leftPad, stableTopY),
                    size = Size(plotW, stableBotY - stableTopY),
                )
            }
            val stableLineColor = colors.thermalStable.copy(alpha = if (colors.isDark) 0.38f else 0.44f)
            listOf(ThermalStability.STABLE_MAX_RATE_C_PER_MIN, -ThermalStability.STABLE_MAX_RATE_C_PER_MIN).forEach { boundR ->
                if (boundR > minR && boundR < maxR) {
                    val y = yForRate(boundR)
                    drawLine(
                        color = stableLineColor,
                        start = Offset(leftPad, y),
                        end = Offset(leftPad + plotW, y),
                        strokeWidth = hairlineWidth,
                    )
                }
            }

            if (minR < 0.0) {
                val zeroY = yForRate(0.0)
                drawLine(
                    color = colors.chartZeroAxis,
                    start = Offset(leftPad, zeroY),
                    end = Offset(leftPad + plotW, zeroY),
                    strokeWidth = hairlineWidth,
                )
            }

            if (calibrationTempC != null && calibrationTempC.isFinite() && calibrationTempC in minT..maxT) {
                val calY = yForTemp(calibrationTempC)
                drawLine(
                    color = if (calibrationWarning) {
                        colors.thermalCalWarn.copy(alpha = 0.70f)
                    } else {
                        colors.textSubtle.copy(alpha = 0.45f)
                    },
                    start = Offset(leftPad, calY),
                    end = Offset(leftPad + plotW, calY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dashEffect,
                )
            }
        }

        // Left Y-axis temperature horizontal gridlines and exterior labels
        val tempStep = if (spanT > 60.0) 15.0 else 10.0
        var tTick = ceil(minT / tempStep) * tempStep
        var guard = 0
        while (tTick <= maxT + 0.01 && guard++ < 20) {
            val y = yForTemp(tTick)
            drawLine(
                color = colors.chartGrid,
                start = Offset(leftPad, y),
                end = Offset(leftPad + plotW, y),
                strokeWidth = 1.dp.toPx(),
            )
            val txt = String.format(Locale.US, "%.0f°", tTick)
            val m = textMeasurer.measure(txt, tempAxisLabelStyle)
            drawText(
                textLayoutResult = m,
                topLeft = Offset(
                    (leftPad - m.size.width - 4.dp.toPx()).coerceAtLeast(2f),
                    (y - m.size.height / 2f).coerceIn(topPad - 2f, topPad + plotH - m.size.height + 2f),
                ),
            )
            tTick += tempStep
        }

        // Right Y-axis heating rate inward tick marks and exterior labels (no duplicate horizontal grid)
        val tickLen = 3.dp.toPx()
        val rightEdgeX = leftPad + plotW
        rateTicks.forEach { rTick ->
            val y = yForRate(rTick)
            if (y in (topPad - 0.5f)..(topPad + plotH + 0.5f)) {
                drawLine(
                    color = colors.thermalWarming.copy(alpha = 0.60f),
                    start = Offset(rightEdgeX - tickLen, y),
                    end = Offset(rightEdgeX, y),
                    strokeWidth = 1.dp.toPx(),
                )
                val txt = if (rateTickStep < 1.0) {
                    String.format(Locale.US, "%.1f", rTick)
                } else {
                    String.format(Locale.US, "%.0f", rTick)
                }
                val m = textMeasurer.measure(txt, rateAxisLabelStyle)
                drawText(
                    textLayoutResult = m,
                    topLeft = Offset(
                        (rightEdgeX + 4.dp.toPx()).coerceAtMost(size.width - m.size.width - 2f),
                        (y - m.size.height / 2f).coerceIn(topPad - 2f, topPad + plotH - m.size.height + 2f),
                    ),
                )
            }
        }

        // X-axis elapsed time grid and exterior integer-minute labels
        val durationMin = (durationSec / 60.0).toInt()
        var mTick = 0
        guard = 0
        while (mTick <= durationMin && guard++ < 40) {
            val x = xForSec(mTick * 60.0)
            drawLine(
                color = colors.chartGrid,
                start = Offset(x, topPad),
                end = Offset(x, topPad + plotH),
                strokeWidth = 1.dp.toPx(),
            )
            val m = textMeasurer.measure("${mTick}m", timeAxisLabelStyle)
            val tx = when {
                mTick == 0 -> x
                mTick >= durationMin -> x - m.size.width
                else -> x - m.size.width / 2f
            }.coerceIn(2f, size.width - m.size.width - 2f)
            drawText(
                textLayoutResult = m,
                topLeft = Offset(tx, topPad + plotH + 3.dp.toPx()),
            )
            mTick += tickStepMin
        }

        // Plot border
        drawRect(
            color = colors.chartBorder,
            topLeft = Offset(leftPad, topPad),
            size = Size(plotW, plotH),
            style = Stroke(width = 1.dp.toPx()),
        )

        if (plotPoints.isEmpty()) return@Canvas

        clipRect(left = leftPad, top = topPad, right = leftPad + plotW, bottom = topPad + plotH) {
            // Heating rate trace (dT/dt, right axis) — break path on null rate gaps
            var ratePath: Path? = null
            var lastValidRateOffset: Offset? = null
            plotPoints.forEach { pt ->
                val r = pt.rateCPerMin
                if (r != null && r.isFinite()) {
                    val x = xForSec(pt.elapsedSec)
                    val y = yForRate(r)
                    val offset = Offset(x, y)
                    val p = ratePath
                    if (p == null) {
                        ratePath = Path().apply { moveTo(x, y) }
                    } else {
                        p.lineTo(x, y)
                    }
                    lastValidRateOffset = offset
                } else {
                    ratePath?.let { p ->
                        drawPath(
                            path = p,
                            color = colors.thermalWarming,
                            style = Stroke(
                                width = 1.75.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )
                    }
                    ratePath = null
                }
            }
            ratePath?.let { p ->
                drawPath(
                    path = p,
                    color = colors.thermalWarming,
                    style = Stroke(
                        width = 1.75.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }
            lastValidRateOffset?.let { center ->
                drawCircle(color = colors.chartBg, radius = 3.5.dp.toPx(), center = center)
                drawCircle(color = colors.thermalWarming, radius = 2.4.dp.toPx(), center = center)
            }

            // Temperature trace (°C, left axis)
            if (plotPoints.size >= 2) {
                val tempPath = Path()
                plotPoints.forEachIndexed { i, pt ->
                    val x = xForSec(pt.elapsedSec)
                    val y = yForTemp(pt.tempC)
                    if (i == 0) tempPath.moveTo(x, y) else tempPath.lineTo(x, y)
                }
                drawPath(
                    path = tempPath,
                    color = colors.primaryAccent,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }

            val lastPt = plotPoints.last()
            val lastCenter = Offset(xForSec(lastPt.elapsedSec), yForTemp(lastPt.tempC))
            drawCircle(color = colors.chartBg, radius = 4.dp.toPx(), center = lastCenter)
            drawCircle(color = colors.primaryAccent, radius = 2.8.dp.toPx(), center = lastCenter)
        }
    }
}
