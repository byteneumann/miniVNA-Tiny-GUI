package com.minivna.tiny.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.StackedLineChart
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minivna.tiny.dsp.S21Point
import com.minivna.tiny.dsp.S21SweepResult
import com.minivna.tiny.protocol.ScanMode
import com.minivna.tiny.ui.charts.AxisSide
import com.minivna.tiny.ui.charts.CartesianChart
import com.minivna.tiny.ui.charts.CartesianChartData
import com.minivna.tiny.ui.charts.ChartMarker
import com.minivna.tiny.ui.charts.ChartSeries
import com.minivna.tiny.ui.components.BadgeTone
import com.minivna.tiny.ui.components.CompactCheckboxRow
import com.minivna.tiny.ui.components.MarkerDisplayEntry
import com.minivna.tiny.ui.components.MarkerMetricSegment
import com.minivna.tiny.ui.components.MultiMarkerBar
import com.minivna.tiny.ui.components.SweepConfigDialog
import com.minivna.tiny.ui.format.RfFormatters
import com.minivna.tiny.ui.theme.VnaButtonShape
import com.minivna.tiny.ui.theme.VnaColorPalette
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.DbScaleMode
import com.minivna.tiny.viewmodel.ImpedanceScaleMode
import com.minivna.tiny.viewmodel.S21TraceKey
import com.minivna.tiny.viewmodel.VnaUiState

private val S21_PRIMARY_TRACES = listOf(
    S21TraceKey.TRANSMISSION_LOSS,
    S21TraceKey.PHASE,
    S21TraceKey.R,
    S21TraceKey.X,
    S21TraceKey.Z_MAG,
)

internal val S21_IMPEDANCE_TRACES = setOf(
    S21TraceKey.R,
    S21TraceKey.X,
    S21TraceKey.Z_MAG,
)

internal fun assignS21Axes(activeTraces: Set<S21TraceKey>): Map<S21TraceKey, AxisSide> {
    if (activeTraces.isEmpty()) return emptyMap()
    val ordered = S21TraceKey.entries.filter { it in activeTraces }
    val nonImpedance = ordered.filter { it !in S21_IMPEDANCE_TRACES }
    val leftKey = when {
        S21TraceKey.TRANSMISSION_LOSS in nonImpedance -> S21TraceKey.TRANSMISSION_LOSS
        nonImpedance.isNotEmpty() -> nonImpedance.first()
        else -> null
    }
    return ordered.associateWith { key ->
        when {
            key in S21_IMPEDANCE_TRACES -> AxisSide.RIGHT
            key == leftKey -> AxisSide.LEFT
            else -> AxisSide.RIGHT
        }
    }
}

@Composable
fun S21Screen(
    state: VnaUiState,
    isLandscape: Boolean,
    onUpdateParams: (startMhz: String?, stopMhz: String?, steps: String?, overscans: String?) -> Unit,
    onToggleTrace: (S21TraceKey) -> Unit,
    onSingleSweep: () -> Unit,
    onStartContinuous: () -> Unit,
    onStopSweep: () -> Unit,
    onToggleCompare: () -> Unit = {},
    onSelectMarker: (Int) -> Unit,
    onMoveMarker: (Int, Int) -> Unit,
    onAddMarker: () -> Unit,
    onRemoveMarker: (Int) -> Unit,
    onCycleDbScale: () -> Unit,
    onCycleOhmScale: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    val sweep = state.s21Sweep
    var showConfigDialog by remember { mutableStateOf(false) }

    val chartBuild = remember(
        sweep,
        state.s21PreviousSweep,
        state.s21ShowCompare,
        state.s21ActiveTraces,
        state.s21DbScaleMode,
        state.s21OhmScaleMode,
        colors,
    ) {
        buildS21ChartData(
            sweep = sweep,
            activeTraces = state.s21ActiveTraces,
            dbScaleMode = state.s21DbScaleMode,
            ohmScaleMode = state.s21OhmScaleMode,
            colors = colors,
            previousSweep = state.s21PreviousSweep,
            showCompare = state.s21ShowCompare,
        )
    }
    val chartData = chartBuild?.data
    val leftKeys = chartBuild?.leftKeys.orEmpty()
    val rightKeys = chartBuild?.rightKeys.orEmpty()
    val isLeftDb = leftKeys == listOf(S21TraceKey.TRANSMISSION_LOSS)
    val isRightPureOhm = rightKeys.isNotEmpty() && rightKeys.all { it in S21_IMPEDANCE_TRACES }

    val leftAxisScaleBadge = when {
        isLeftDb -> state.s21DbScaleMode.label
        leftKeys.isNotEmpty() && leftKeys != listOf(S21TraceKey.PHASE) -> "Auto"
        else -> null
    }
    val onLeftAxisTap: (() -> Unit)? = if (isLeftDb) onCycleDbScale else null

    val rightAxisScaleBadge = when {
        isRightPureOhm -> state.s21OhmScaleMode.label
        rightKeys.isNotEmpty() && rightKeys != listOf(S21TraceKey.PHASE) -> "Auto"
        else -> null
    }
    val onRightAxisTap: (() -> Unit)? = if (isRightPureOhm) onCycleOhmScale else null

    val samples = sweep?.samples.orEmpty()
    val sortedMarkerEntries = remember(state.s21Markers, samples, state.s21ActiveTraces, colors) {
        state.s21Markers.entries
            .sortedBy { it.key }
            .map { (id, idx) ->
                val color = colors.markerColor(id)
                val pt = samples.getOrNull(idx)
                val summary = formatS21SelectedValues(pt, state.s21ActiveTraces)
                Triple(
                    ChartMarker(id = id, index = idx, color = color, label = "M$id"),
                    MarkerDisplayEntry(
                        id = id,
                        color = color,
                        summaryText = if (pt != null) "${RfFormatters.formatFreqCompact(pt.frequencyHz)} $summary" else "—",
                        segments = formatS21SelectedSegments(pt, state.s21ActiveTraces, colors),
                    ),
                    pt,
                )
            }
    }

    val chartMarkers = remember(sortedMarkerEntries) { sortedMarkerEntries.map { it.first } }
    val displayMarkers = remember(sortedMarkerEntries) { sortedMarkerEntries.map { it.second } }
    val deltaText = remember(sortedMarkerEntries, state.s21ActiveMarkerId) {
        if (sortedMarkerEntries.size < 2) {
            null
        } else {
            val refEntry = sortedMarkerEntries.first()
            val otherEntry = sortedMarkerEntries.firstOrNull {
                it.first.id == state.s21ActiveMarkerId && it.first.id != refEntry.first.id
            } ?: sortedMarkerEntries[1]
            val refPt = refEntry.third
            val otherPt = otherEntry.third
            if (refPt != null && otherPt != null) {
                "Δ${otherEntry.first.id}−${refEntry.first.id} ${RfFormatters.formatFreqCompact(otherPt.frequencyHz - refPt.frequencyHz)}"
            } else {
                null
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(horizontal = 4.dp, vertical = 3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val canStart = !state.isScanning && state.continuousMode == null
                val canStop = state.continuousMode == ScanMode.S21 || state.isScanning
                CompactIconActionButton(
                    icon = Icons.Rounded.PlayArrow,
                    contentDescription = "Single Sweep",
                    enabled = canStart,
                    containerColor = colors.primaryAccent,
                    contentColor = colors.onPrimaryAccent,
                    onClick = onSingleSweep,
                )
                CompactIconActionButton(
                    icon = Icons.Rounded.Repeat,
                    contentDescription = "Continuous Sweep",
                    enabled = canStart,
                    containerColor = colors.surfaceVariant,
                    contentColor = colors.secondaryAccent,
                    onClick = onStartContinuous,
                )
                if (canStop) {
                    CompactIconActionButton(
                        icon = Icons.Rounded.Stop,
                        contentDescription = "Stop Sweep",
                        enabled = true,
                        containerColor = colors.errorRed,
                        contentColor = colors.onErrorRed,
                        onClick = onStopSweep,
                    )
                }
                val canCompare = state.s21PreviousSweep != null || state.s21Sweep != null
                CompactIconActionButton(
                    icon = Icons.Rounded.StackedLineChart,
                    contentDescription = "Compare Previous Run",
                    enabled = canCompare,
                    containerColor = if (state.s21ShowCompare) colors.traceCompare.copy(alpha = 0.28f) else colors.surfaceVariant,
                    contentColor = if (state.s21ShowCompare) colors.textPrimary else colors.textMuted,
                    borderColor = if (state.s21ShowCompare) colors.traceCompare else null,
                    onClick = onToggleCompare,
                )

                Surface(
                    color = colors.surfaceVariant,
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, colors.surfaceBorder),
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .clickable { showConfigDialog = true },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Sweep Config",
                            tint = colors.primaryAccent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "${state.s21StartMhz}–${state.s21StopMhz}M · ${state.s21Steps}p",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (!isLandscape) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val uncal = sweep != null && !sweep.calibrated
                    S21_PRIMARY_TRACES.forEach { key ->
                        val selected = key in state.s21ActiveTraces
                        val traceColor = s21TraceColor(key, colors)
                        val label = if (uncal && key == S21TraceKey.TRANSMISSION_LOSS) "|S21|" else key.shortLabel
                        TraceChip(
                            label = label,
                            traceColor = traceColor,
                            selected = selected,
                            onClick = { onToggleTrace(key) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            val flt = state.s21FilterAnalysis
            val filterLine = if (flt != null) {
                "Peak ${RfFormatters.formatFixed(flt.peakLossDb, 2)}dB @ ${RfFormatters.formatFreqShort(flt.peakFreqHz.toDouble())} · " +
                    "BW ${RfFormatters.formatFreqShort(flt.bwHz)} · " +
                    "Q ${flt.qFactor?.let { RfFormatters.formatFixed(it, 1) } ?: "—"}"
            } else {
                "S21 Filter: run sweep to measure peak, -3 dB BW, and Q"
            }
            Text(
                text = filterLine,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 3.dp),
            )
        }

        HorizontalDivider(color = colors.surfaceBorder)

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            CartesianChart(
                data = chartData,
                markers = chartMarkers,
                activeMarkerId = state.s21ActiveMarkerId,
                onMarkerMove = onMoveMarker,
                onMarkerSelect = onSelectMarker,
                leftAxisScaleBadge = leftAxisScaleBadge,
                rightAxisScaleBadge = rightAxisScaleBadge,
                onLeftAxisTap = onLeftAxisTap,
                onRightAxisTap = onRightAxisTap,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )

            if (isLandscape) {
                VerticalDivider(color = colors.surfaceBorder)
                Column(
                    modifier = Modifier
                        .width(58.dp)
                        .fillMaxHeight()
                        .background(colors.surface)
                        .padding(3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val uncal = sweep != null && !sweep.calibrated
                    S21_PRIMARY_TRACES.forEach { key ->
                        val selected = key in state.s21ActiveTraces
                        val traceColor = s21TraceColor(key, colors)
                        val label = if (uncal && key == S21TraceKey.TRANSMISSION_LOSS) "|S21|" else key.shortLabel
                        TraceChip(
                            label = label,
                            traceColor = traceColor,
                            selected = selected,
                            onClick = { onToggleTrace(key) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                    }
                }
            }
        }

        val s21CalWarn = sweep?.calibrated == true && state.thermalStatus.s21CalTempWarning
        MultiMarkerBar(
            markers = displayMarkers,
            activeMarkerId = state.s21ActiveMarkerId,
            onSelectMarker = onSelectMarker,
            onAddMarker = onAddMarker,
            onRemoveMarker = onRemoveMarker,
            deltaText = deltaText,
            statusBadgeText = when {
                s21CalWarn -> "Thru ΔT!"
                sweep?.calibrated == true -> "Thru"
                else -> "Uncal"
            },
            statusBadgeTone = when {
                s21CalWarn -> BadgeTone.ERR
                sweep?.calibrated == true -> BadgeTone.OK
                else -> BadgeTone.WARN
            },
        )
    }

    if (showConfigDialog) {
        SweepConfigDialog(
            title = "S21 Sweep Setup",
            startMhz = state.s21StartMhz,
            stopMhz = state.s21StopMhz,
            steps = state.s21Steps,
            overscans = state.s21Overscans,
            onDismiss = { showConfigDialog = false },
            onApply = { start, stop, steps, over ->
                onUpdateParams(start, stop, steps, over)
            },
            extraContent = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = onCycleDbScale,
                        shape = VnaButtonShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp),
                        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 2.dp),
                    ) {
                        Text("S21: ${state.s21DbScaleMode.label}", fontSize = 12.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onCycleOhmScale,
                        shape = VnaButtonShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp),
                        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 2.dp),
                    ) {
                        Text("Ω: ${state.s21OhmScaleMode.label}", fontSize = 12.sp, maxLines = 1)
                    }
                }
            },
            expertContent = {
                CompactCheckboxRow(
                    checked = S21TraceKey.RAW_MAG in state.s21ActiveTraces,
                    onCheckedChange = { onToggleTrace(S21TraceKey.RAW_MAG) },
                    label = "Overlay Raw |I+jQ| trace",
                )
            },
            expertSummaryHint = if (S21TraceKey.RAW_MAG in state.s21ActiveTraces) "Raw ON" else null,
        )
    }
}

private fun s21TraceColor(key: S21TraceKey, colors: VnaColorPalette): Color = when (key) {
    S21TraceKey.TRANSMISSION_LOSS -> colors.traceRl
    S21TraceKey.PHASE -> colors.tracePhase
    S21TraceKey.R -> colors.traceR
    S21TraceKey.X -> colors.traceX
    S21TraceKey.Z_MAG -> colors.traceZMag
    S21TraceKey.RAW_MAG -> colors.traceRaw
}

private data class S21ChartBuild(
    val data: CartesianChartData,
    val leftKeys: List<S21TraceKey>,
    val rightKeys: List<S21TraceKey>,
)

private fun buildS21ChartData(
    sweep: S21SweepResult?,
    activeTraces: Set<S21TraceKey>,
    dbScaleMode: DbScaleMode,
    ohmScaleMode: ImpedanceScaleMode,
    colors: VnaColorPalette,
    previousSweep: S21SweepResult? = null,
    showCompare: Boolean = false,
): S21ChartBuild? {
    if (sweep == null || sweep.samples.isEmpty() || activeTraces.isEmpty()) return null
    val freqs = sweep.samples.map { it.frequencyHz }
    val uncal = !sweep.calibrated
    val ordered = S21TraceKey.entries.filter { it in activeTraces }
    val axisMap = assignS21Axes(activeTraces)
    val leftKeys = ordered.filter { axisMap[it] == AxisSide.LEFT }
    val rightKeys = ordered.filter { axisMap[it] == AxisSide.RIGHT }
    val isRightPureOhm = rightKeys.isNotEmpty() && rightKeys.all { it in S21_IMPEDANCE_TRACES }

    val liveSeries = ordered.map { key ->
        val side = axisMap[key] ?: AxisSide.RIGHT
        val label = if (uncal && key == S21TraceKey.TRANSMISSION_LOSS) "|S21|" else key.shortLabel
        val values = sweep.samples.map { s ->
            when (key) {
                S21TraceKey.TRANSMISSION_LOSS -> s.transmissionLossDb
                S21TraceKey.PHASE -> s.phaseDeg
                S21TraceKey.R -> s.r
                S21TraceKey.X -> s.x
                S21TraceKey.Z_MAG -> s.zMag
                S21TraceKey.RAW_MAG -> s.rawMag
            }
        }
        val sideKeys = if (side == AxisSide.LEFT) leftKeys else rightKeys
        val isPhaseSoleAxis = key == S21TraceKey.PHASE && sideKeys.size == 1
        val useOhmScale = side == AxisSide.RIGHT && isRightPureOhm && key in S21_IMPEDANCE_TRACES
        ChartSeries(
            label = label,
            color = s21TraceColor(key, colors),
            axis = side,
            values = values,
            fixedMin = when {
                key == S21TraceKey.TRANSMISSION_LOSS -> dbScaleMode.minDb
                isPhaseSoleAxis -> -180.0
                useOhmScale -> ohmScaleMode.minOhm
                else -> null
            },
            fixedMax = when {
                key == S21TraceKey.TRANSMISSION_LOSS -> dbScaleMode.maxDb
                isPhaseSoleAxis -> 180.0
                useOhmScale -> ohmScaleMode.maxOhm
                else -> null
            },
            includeZero = key == S21TraceKey.X || key == S21TraceKey.PHASE ||
                (useOhmScale && ohmScaleMode != ImpedanceScaleMode.AUTO),
        )
    }
    val refSeries = if (showCompare && previousSweep != null && previousSweep.samples.isNotEmpty()) {
        val prevFreqs = previousSweep.samples.map { it.frequencyHz }
        ordered.map { key ->
            val side = axisMap[key] ?: AxisSide.RIGHT
            val values = previousSweep.samples.map { s ->
                when (key) {
                    S21TraceKey.TRANSMISSION_LOSS -> s.transmissionLossDb
                    S21TraceKey.PHASE -> s.phaseDeg
                    S21TraceKey.R -> s.r
                    S21TraceKey.X -> s.x
                    S21TraceKey.Z_MAG -> s.zMag
                    S21TraceKey.RAW_MAG -> s.rawMag
                }
            }
            ChartSeries(
                label = "Prev ${key.shortLabel}",
                color = colors.traceCompare.copy(alpha = 0.72f),
                axis = side,
                values = values,
                isReference = true,
                frequenciesHz = prevFreqs,
            )
        }
    } else {
        emptyList()
    }
    return S21ChartBuild(
        data = CartesianChartData(frequenciesHz = freqs, series = liveSeries + refSeries),
        leftKeys = leftKeys,
        rightKeys = rightKeys,
    )
}

private fun formatS21SelectedSegments(
    pt: S21Point?,
    activeTraces: Set<S21TraceKey>,
    colors: VnaColorPalette,
): List<MarkerMetricSegment> {
    if (pt == null) return listOf(MarkerMetricSegment("—"))
    if (activeTraces.isEmpty()) return listOf(MarkerMetricSegment(RfFormatters.formatFreqCompact(pt.frequencyHz)), MarkerMetricSegment("No trace"))
    val hs = RfFormatters.HALF_SPACE
    return buildList {
        add(MarkerMetricSegment(RfFormatters.formatFreqCompact(pt.frequencyHz)))
        if (S21TraceKey.TRANSMISSION_LOSS in activeTraces) {
            add(MarkerMetricSegment("S21$hs${RfFormatters.formatFixed(pt.transmissionLossDb, 2)}dB", s21TraceColor(S21TraceKey.TRANSMISSION_LOSS, colors)))
        }
        if (S21TraceKey.PHASE in activeTraces) {
            add(MarkerMetricSegment("∠${RfFormatters.formatFixed(pt.phaseDeg, 0)}°", s21TraceColor(S21TraceKey.PHASE, colors)))
        }
        if (S21TraceKey.R in activeTraces) {
            add(MarkerMetricSegment("Rs$hs${RfFormatters.formatFixed(pt.r, 1)}Ω", s21TraceColor(S21TraceKey.R, colors)))
        }
        if (S21TraceKey.X in activeTraces) {
            add(MarkerMetricSegment("Xs$hs${RfFormatters.formatSigned(pt.x, 1)}Ω", s21TraceColor(S21TraceKey.X, colors)))
        }
        if (S21TraceKey.Z_MAG in activeTraces) {
            add(MarkerMetricSegment("|Z|$hs${RfFormatters.formatFixed(pt.zMag, 1)}Ω", s21TraceColor(S21TraceKey.Z_MAG, colors)))
        }
        if (S21TraceKey.RAW_MAG in activeTraces) {
            add(MarkerMetricSegment("Raw$hs${RfFormatters.formatEng(pt.rawMag)}", s21TraceColor(S21TraceKey.RAW_MAG, colors)))
        }
    }
}

private fun formatS21SelectedValues(pt: S21Point?, activeTraces: Set<S21TraceKey>): String {
    if (pt == null) return "—"
    if (activeTraces.isEmpty()) return "No trace"
    val hs = RfFormatters.HALF_SPACE
    val parts = buildList {
        if (S21TraceKey.TRANSMISSION_LOSS in activeTraces) add("S21$hs${RfFormatters.formatFixed(pt.transmissionLossDb, 2)}dB")
        if (S21TraceKey.PHASE in activeTraces) add("∠${RfFormatters.formatFixed(pt.phaseDeg, 0)}°")
        if (S21TraceKey.R in activeTraces) add("Rs$hs${RfFormatters.formatFixed(pt.r, 1)}Ω")
        if (S21TraceKey.X in activeTraces) add("Xs$hs${RfFormatters.formatSigned(pt.x, 1)}Ω")
        if (S21TraceKey.Z_MAG in activeTraces) add("|Z|$hs${RfFormatters.formatFixed(pt.zMag, 1)}Ω")
        if (S21TraceKey.RAW_MAG in activeTraces) add("Raw$hs${RfFormatters.formatEng(pt.rawMag)}")
    }
    return parts.joinToString(" ")
}
