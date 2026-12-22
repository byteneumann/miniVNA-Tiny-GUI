package com.minivna.tiny.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.StackedLineChart
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.dsp.S11Point
import com.minivna.tiny.dsp.S11SweepResult
import com.minivna.tiny.dsp.TinyDsp
import com.minivna.tiny.protocol.ScanMode
import com.minivna.tiny.ui.charts.AxisSide
import com.minivna.tiny.ui.charts.CartesianChart
import com.minivna.tiny.ui.charts.CartesianChartData
import com.minivna.tiny.ui.charts.ChartMarker
import com.minivna.tiny.ui.charts.ChartSeries
import com.minivna.tiny.ui.charts.ResonanceAnnotation
import com.minivna.tiny.ui.charts.SmithChart
import com.minivna.tiny.ui.components.BadgeTone
import com.minivna.tiny.ui.components.CompactCheckboxRow
import com.minivna.tiny.ui.components.MarkerDisplayEntry
import com.minivna.tiny.ui.components.MarkerMetricSegment
import com.minivna.tiny.ui.components.MultiMarkerBar
import com.minivna.tiny.ui.components.SweepConfigDialog
import com.minivna.tiny.ui.components.ViewModeToggle
import com.minivna.tiny.ui.format.RfFormatters
import com.minivna.tiny.ui.theme.VnaButtonShape
import com.minivna.tiny.ui.theme.VnaColorPalette
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.DbScaleMode
import com.minivna.tiny.viewmodel.ImpedanceScaleMode
import com.minivna.tiny.viewmodel.PlotViewMode
import com.minivna.tiny.viewmodel.S11TraceKey
import com.minivna.tiny.viewmodel.SwrScaleMode
import com.minivna.tiny.viewmodel.VnaUiState
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin

private val S11_PRIMARY_TRACES = listOf(
    S11TraceKey.RETURN_LOSS,
    S11TraceKey.SWR,
    S11TraceKey.R,
    S11TraceKey.X,
    S11TraceKey.Z_MAG,
    S11TraceKey.PHASE,
)

internal val S11_IMPEDANCE_TRACES = setOf(
    S11TraceKey.R,
    S11TraceKey.X,
    S11TraceKey.Z_MAG,
)

internal fun assignS11Axes(activeTraces: Set<S11TraceKey>): Map<S11TraceKey, AxisSide> {
    if (activeTraces.isEmpty()) return emptyMap()
    val ordered = S11TraceKey.entries.filter { it in activeTraces }
    val nonImpedance = ordered.filter { it !in S11_IMPEDANCE_TRACES }
    val leftKey = when {
        S11TraceKey.RETURN_LOSS in nonImpedance -> S11TraceKey.RETURN_LOSS
        S11TraceKey.SWR in nonImpedance -> S11TraceKey.SWR
        nonImpedance.isNotEmpty() -> nonImpedance.first()
        else -> null
    }
    return ordered.associateWith { key ->
        when {
            key in S11_IMPEDANCE_TRACES -> AxisSide.RIGHT
            key == leftKey -> AxisSide.LEFT
            else -> AxisSide.RIGHT
        }
    }
}

@Composable
fun S11Screen(
    state: VnaUiState,
    isLandscape: Boolean,
    onUpdateParams: (startMhz: String?, stopMhz: String?, steps: String?, overscans: String?) -> Unit,
    onToggleTrace: (S11TraceKey) -> Unit,
    onSingleSweep: () -> Unit,
    onStartContinuous: () -> Unit,
    onStopSweep: () -> Unit,
    onToggleTrackMinSwr: () -> Unit,
    onToggleCompare: () -> Unit = {},
    onSelectViewMode: (PlotViewMode) -> Unit,
    onSelectMarker: (Int) -> Unit,
    onMoveMarker: (Int, Int) -> Unit,
    onAddMarker: () -> Unit,
    onRemoveMarker: (Int) -> Unit,
    onCycleSwrScale: () -> Unit,
    onCycleDbScale: () -> Unit,
    onCycleOhmScale: () -> Unit,
    onToggleResonances: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    val sweep = state.s11Sweep
    val activeViewMode = if (isLandscape) state.s11LandscapeViewMode else state.s11PortraitViewMode
    var showConfigDialog by remember { mutableStateOf(false) }

    val chartBuild = remember(
        sweep,
        state.s11PreviousSweep,
        state.s11ShowCompare,
        state.s11ActiveTraces,
        state.s11SwrScaleMode,
        state.s11DbScaleMode,
        state.s11OhmScaleMode,
        colors,
    ) {
        buildS11ChartData(
            sweep = sweep,
            activeTraces = state.s11ActiveTraces,
            swrScaleMode = state.s11SwrScaleMode,
            dbScaleMode = state.s11DbScaleMode,
            ohmScaleMode = state.s11OhmScaleMode,
            colors = colors,
            previousSweep = state.s11PreviousSweep,
            showCompare = state.s11ShowCompare,
        )
    }
    val chartData = chartBuild?.data
    val leftKeys = chartBuild?.leftKeys.orEmpty()
    val rightKeys = chartBuild?.rightKeys.orEmpty()
    val isRightPureOhm = rightKeys.isNotEmpty() && rightKeys.all { it in S11_IMPEDANCE_TRACES }

    val leftAxisScaleBadge = when {
        leftKeys == listOf(S11TraceKey.RETURN_LOSS) -> state.s11DbScaleMode.label
        leftKeys == listOf(S11TraceKey.SWR) -> state.s11SwrScaleMode.label
        leftKeys.isNotEmpty() && leftKeys != listOf(S11TraceKey.PHASE) -> "Auto"
        else -> null
    }
    val onLeftAxisTap: (() -> Unit)? = when (leftKeys) {
        listOf(S11TraceKey.RETURN_LOSS) -> onCycleDbScale
        listOf(S11TraceKey.SWR) -> onCycleSwrScale
        else -> null
    }

    val rightAxisScaleBadge = when {
        rightKeys == listOf(S11TraceKey.SWR) -> state.s11SwrScaleMode.label
        rightKeys == listOf(S11TraceKey.RETURN_LOSS) -> state.s11DbScaleMode.label
        isRightPureOhm -> state.s11OhmScaleMode.label
        rightKeys.isNotEmpty() && rightKeys != listOf(S11TraceKey.PHASE) -> "Auto"
        else -> null
    }
    val onRightAxisTap: (() -> Unit)? = when {
        rightKeys == listOf(S11TraceKey.SWR) -> onCycleSwrScale
        rightKeys == listOf(S11TraceKey.RETURN_LOSS) -> onCycleDbScale
        isRightPureOhm -> onCycleOhmScale
        else -> null
    }

    val samples = sweep?.samples.orEmpty()
    val resonanceAnnotations = remember(state.s11Resonances, state.showResonanceMarkers) {
        if (!state.showResonanceMarkers) emptyList()
        else state.s11Resonances.map {
            ResonanceAnnotation(index = it.index, label = RfFormatters.formatFreqShort(it.frequencyHz.toDouble()))
        }
    }
    val resonanceIndices = remember(state.s11Resonances, state.showResonanceMarkers) {
        if (!state.showResonanceMarkers) emptyList()
        else state.s11Resonances.map { it.index }
    }

    val sortedMarkerEntries = remember(state.s11Markers, samples, state.s11ActiveTraces, state.s11MinSwrMarkerId, colors) {
        state.s11Markers.entries
            .sortedBy { it.key }
            .map { (id, idx) ->
                val color = colors.markerColor(id)
                val pt = samples.getOrNull(idx)
                val summary = formatS11SelectedValues(pt, state.s11ActiveTraces)
                Triple(
                    ChartMarker(
                        id = id,
                        index = idx,
                        color = color,
                        label = "M$id",
                        draggable = id != state.s11MinSwrMarkerId,
                    ),
                    MarkerDisplayEntry(
                        id = id,
                        color = color,
                        summaryText = if (pt != null) "${RfFormatters.formatFreqCompact(pt.frequencyHz)} $summary" else "—",
                        segments = formatS11SelectedSegments(pt, state.s11ActiveTraces, colors),
                        isTrackingMinSwr = id == state.s11MinSwrMarkerId,
                    ),
                    pt,
                )
            }
    }

    val chartMarkers = remember(sortedMarkerEntries) { sortedMarkerEntries.map { it.first } }
    val displayMarkers = remember(sortedMarkerEntries) { sortedMarkerEntries.map { it.second } }
    val deltaText = remember(sortedMarkerEntries, state.s11ActiveMarkerId) {
        if (sortedMarkerEntries.size < 2) {
            null
        } else {
            val refEntry = sortedMarkerEntries.first()
            val otherEntry = sortedMarkerEntries.firstOrNull {
                it.first.id == state.s11ActiveMarkerId && it.first.id != refEntry.first.id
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
        // Compact control header (single row in landscape, two rows in portrait)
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
                val canStop = state.continuousMode == ScanMode.S11 || state.isScanning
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
                val canCompare = state.s11PreviousSweep != null || state.s11Sweep != null
                CompactIconActionButton(
                    icon = Icons.Rounded.StackedLineChart,
                    contentDescription = "Compare Previous Run",
                    enabled = canCompare,
                    containerColor = if (state.s11ShowCompare) colors.traceCompare.copy(alpha = 0.28f) else colors.surfaceVariant,
                    contentColor = if (state.s11ShowCompare) colors.textPrimary else colors.textMuted,
                    borderColor = if (state.s11ShowCompare) colors.traceCompare else null,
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
                            text = "${state.s11StartMhz}–${state.s11StopMhz}M · ${state.s11Steps}p",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                ViewModeToggle(
                    selectedMode = activeViewMode,
                    onSelectMode = onSelectViewMode,
                )
            }

            if (!isLandscape) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val uncal = sweep != null && !sweep.calibrated
                    S11_PRIMARY_TRACES.forEach { key ->
                        val selected = key in state.s11ActiveTraces
                        val traceColor = s11TraceColor(key, colors)
                        val label = if (uncal && key == S11TraceKey.RETURN_LOSS) "|S11|" else key.shortLabel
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
        }

        HorizontalDivider(color = colors.surfaceBorder)

        // Full-width plot area (in Landscape, trace toggles move to a slim right vertical strip for extra plot height)
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                when (activeViewMode) {
                    PlotViewMode.SPLIT -> {
                        if (isLandscape) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                SmithChart(
                                    samples = samples,
                                    markers = chartMarkers,
                                    activeMarkerId = state.s11ActiveMarkerId,
                                    onMarkerMove = onMoveMarker,
                                    onMarkerSelect = onSelectMarker,
                                    resonanceIndices = resonanceIndices,
                                    resonances = resonanceAnnotations,
                                    referenceSamples = if (state.s11ShowCompare) state.s11PreviousSweep?.samples.orEmpty() else emptyList(),
                                    modifier = Modifier
                                        .weight(0.42f)
                                        .fillMaxHeight(),
                                )
                                VerticalDivider(color = colors.surfaceBorder)
                                CartesianChart(
                                    data = chartData,
                                    markers = chartMarkers,
                                    activeMarkerId = state.s11ActiveMarkerId,
                                    onMarkerMove = onMoveMarker,
                                    onMarkerSelect = onSelectMarker,
                                    resonances = resonanceAnnotations,
                                    leftAxisScaleBadge = leftAxisScaleBadge,
                                    rightAxisScaleBadge = rightAxisScaleBadge,
                                    onLeftAxisTap = onLeftAxisTap,
                                    onRightAxisTap = onRightAxisTap,
                                    modifier = Modifier
                                        .weight(0.58f)
                                        .fillMaxHeight(),
                                )
                            }
                        } else {
                            Column(modifier = Modifier.fillMaxSize()) {
                                SmithChart(
                                    samples = samples,
                                    markers = chartMarkers,
                                    activeMarkerId = state.s11ActiveMarkerId,
                                    onMarkerMove = onMoveMarker,
                                    onMarkerSelect = onSelectMarker,
                                    resonanceIndices = resonanceIndices,
                                    resonances = resonanceAnnotations,
                                    referenceSamples = if (state.s11ShowCompare) state.s11PreviousSweep?.samples.orEmpty() else emptyList(),
                                    modifier = Modifier
                                        .weight(0.48f)
                                        .fillMaxWidth(),
                                )
                                HorizontalDivider(color = colors.surfaceBorder)
                                CartesianChart(
                                    data = chartData,
                                    markers = chartMarkers,
                                    activeMarkerId = state.s11ActiveMarkerId,
                                    onMarkerMove = onMoveMarker,
                                    onMarkerSelect = onSelectMarker,
                                    resonances = resonanceAnnotations,
                                    leftAxisScaleBadge = leftAxisScaleBadge,
                                    rightAxisScaleBadge = rightAxisScaleBadge,
                                    onLeftAxisTap = onLeftAxisTap,
                                    onRightAxisTap = onRightAxisTap,
                                    modifier = Modifier
                                        .weight(0.52f)
                                        .fillMaxWidth(),
                                )
                            }
                        }
                    }

                    PlotViewMode.PLOT -> {
                        CartesianChart(
                            data = chartData,
                            markers = chartMarkers,
                            activeMarkerId = state.s11ActiveMarkerId,
                            onMarkerMove = onMoveMarker,
                            onMarkerSelect = onSelectMarker,
                            resonances = resonanceAnnotations,
                            leftAxisScaleBadge = leftAxisScaleBadge,
                            rightAxisScaleBadge = rightAxisScaleBadge,
                            onLeftAxisTap = onLeftAxisTap,
                            onRightAxisTap = onRightAxisTap,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    PlotViewMode.SMITH -> {
                        SmithChart(
                            samples = samples,
                            markers = chartMarkers,
                            activeMarkerId = state.s11ActiveMarkerId,
                            onMarkerMove = onMoveMarker,
                            onMarkerSelect = onSelectMarker,
                            resonanceIndices = resonanceIndices,
                            resonances = resonanceAnnotations,
                            referenceSamples = if (state.s11ShowCompare) state.s11PreviousSweep?.samples.orEmpty() else emptyList(),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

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
                    S11_PRIMARY_TRACES.forEach { key ->
                        val selected = key in state.s11ActiveTraces
                        val traceColor = s11TraceColor(key, colors)
                        val label = if (uncal && key == S11TraceKey.RETURN_LOSS) "|S11|" else key.shortLabel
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

        val s11CalWarn = sweep?.calibrated == true && state.thermalStatus.s11CalTempWarning
        MultiMarkerBar(
            markers = displayMarkers,
            activeMarkerId = state.s11ActiveMarkerId,
            onSelectMarker = onSelectMarker,
            onAddMarker = onAddMarker,
            onRemoveMarker = onRemoveMarker,
            deltaText = deltaText,
            extraActionLabel = "Min SWR",
            onExtraAction = onToggleTrackMinSwr,
            extraActionEnabled = true,
            extraActionActive = state.s11MinSwrMarkerId == state.s11ActiveMarkerId,
            statusBadgeText = when {
                sweep?.calibrated == true && state.isZizlActive && s11CalWarn -> "SOL+ZIZL ΔT!"
                sweep?.calibrated == true && state.isZizlActive -> "SOL+ZIZL"
                sweep?.calibrated == true && s11CalWarn -> "SOL ΔT!"
                sweep?.calibrated == true -> "SOL"
                state.isZizlActive -> "Uncal+ZIZL"
                else -> "Uncal"
            },
            statusBadgeTone = when {
                s11CalWarn -> BadgeTone.ERR
                sweep?.calibrated == true -> BadgeTone.OK
                else -> BadgeTone.WARN
            },
        )
    }

    if (showConfigDialog) {
        SweepConfigDialog(
            title = "S11 Sweep Setup",
            startMhz = state.s11StartMhz,
            stopMhz = state.s11StopMhz,
            steps = state.s11Steps,
            overscans = state.s11Overscans,
            onDismiss = { showConfigDialog = false },
            onApply = { start, stop, steps, over ->
                onUpdateParams(start, stop, steps, over)
            },
            extraContent = {
                CompactCheckboxRow(
                    checked = state.showResonanceMarkers,
                    onCheckedChange = { onToggleResonances() },
                    label = "Mark resonance points (◆)",
                )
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
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Text("RL: ${state.s11DbScaleMode.label}", fontSize = 11.5.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onCycleSwrScale,
                        shape = VnaButtonShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Text("SWR: ${state.s11SwrScaleMode.label}", fontSize = 11.5.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onCycleOhmScale,
                        shape = VnaButtonShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Text("Ω: ${state.s11OhmScaleMode.label}", fontSize = 11.5.sp, maxLines = 1)
                    }
                }
                Text(
                    text = "Tip: tap left or right Y-axis badge/numbers to cycle Auto & fixed scales.",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted,
                )
            },
            expertContent = {
                CompactCheckboxRow(
                    checked = S11TraceKey.RAW_MAG in state.s11ActiveTraces,
                    onCheckedChange = { onToggleTrace(S11TraceKey.RAW_MAG) },
                    label = "Overlay Raw |I+jQ| trace",
                )
            },
            expertSummaryHint = if (S11TraceKey.RAW_MAG in state.s11ActiveTraces) "Raw ON" else null,
        )
    }
}

@Composable
internal fun CompactIconActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color? = null,
    onClick: () -> Unit,
) {
    val bg = if (enabled) containerColor else containerColor.copy(alpha = 0.35f)
    val fg = if (enabled) contentColor else contentColor.copy(alpha = 0.5f)
    Surface(
        color = bg,
        shape = RoundedCornerShape(7.dp),
        border = borderColor?.let { BorderStroke(1.2.dp, if (enabled) it else it.copy(alpha = 0.35f)) },
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(7.dp))
            .clickable(enabled = enabled) { onClick() },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = fg,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun TraceChip(
    label: String,
    traceColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    Surface(
        modifier = modifier
            .height(26.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() },
        color = if (selected) traceColor.copy(alpha = 0.18f) else colors.surfaceVariant,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(
            width = if (selected) 1.3.dp else 1.dp,
            color = if (selected) traceColor else colors.surfaceBorder,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (selected) traceColor else traceColor.copy(alpha = 0.45f)),
            )
            Text(
                text = " $label",
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) colors.textPrimary else colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

fun s11TraceColor(key: S11TraceKey, colors: VnaColorPalette): Color = when (key) {
    S11TraceKey.RETURN_LOSS -> colors.traceRl
    S11TraceKey.SWR -> colors.traceSwr
    S11TraceKey.R -> colors.traceR
    S11TraceKey.X -> colors.traceX
    S11TraceKey.Z_MAG -> colors.traceZMag
    S11TraceKey.PHASE -> colors.tracePhase
    S11TraceKey.RAW_MAG -> colors.traceRaw
}

internal data class S11ChartBuild(
    val data: CartesianChartData,
    val leftKeys: List<S11TraceKey>,
    val rightKeys: List<S11TraceKey>,
)

internal fun buildS11ChartData(
    sweep: S11SweepResult?,
    activeTraces: Set<S11TraceKey>,
    swrScaleMode: SwrScaleMode,
    dbScaleMode: DbScaleMode,
    ohmScaleMode: ImpedanceScaleMode,
    colors: VnaColorPalette,
    previousSweep: S11SweepResult? = null,
    showCompare: Boolean = false,
): S11ChartBuild? {
    if (sweep == null || sweep.samples.isEmpty() || activeTraces.isEmpty()) return null
    val freqs = sweep.samples.map { it.frequencyHz }
    val uncal = !sweep.calibrated
    val ordered = S11TraceKey.entries.filter { it in activeTraces }
    val axisMap = assignS11Axes(activeTraces)
    val leftKeys = ordered.filter { axisMap[it] == AxisSide.LEFT }
    val rightKeys = ordered.filter { axisMap[it] == AxisSide.RIGHT }
    val isRightPureOhm = rightKeys.isNotEmpty() && rightKeys.all { it in S11_IMPEDANCE_TRACES }

    val liveSeries = ordered.map { key ->
        val side = axisMap[key] ?: AxisSide.RIGHT
        val label = when {
            uncal && key == S11TraceKey.RETURN_LOSS -> "|S11|"
            else -> key.shortLabel
        }
        val values = sweep.samples.map { s ->
            when (key) {
                S11TraceKey.RETURN_LOSS -> s.returnLossDb
                S11TraceKey.SWR -> s.swr
                S11TraceKey.PHASE -> s.phaseDeg
                S11TraceKey.Z_MAG -> s.zMag
                S11TraceKey.R -> s.r
                S11TraceKey.X -> s.x
                S11TraceKey.RAW_MAG -> s.rawMag
            }
        }
        val sideKeys = if (side == AxisSide.LEFT) leftKeys else rightKeys
        val isSwrSoleAxis = key == S11TraceKey.SWR && sideKeys.size == 1
        val isPhaseSoleAxis = key == S11TraceKey.PHASE && sideKeys.size == 1
        val useOhmScale = side == AxisSide.RIGHT && isRightPureOhm && key in S11_IMPEDANCE_TRACES
        ChartSeries(
            label = label,
            color = s11TraceColor(key, colors),
            axis = side,
            values = values,
            fixedMin = when {
                key == S11TraceKey.RETURN_LOSS -> dbScaleMode.minDb
                isSwrSoleAxis -> 1.0
                isPhaseSoleAxis -> -180.0
                useOhmScale -> ohmScaleMode.minOhm
                else -> null
            },
            fixedMax = when {
                key == S11TraceKey.RETURN_LOSS -> dbScaleMode.maxDb
                isSwrSoleAxis -> swrScaleMode.maxSwr
                isPhaseSoleAxis -> 180.0
                useOhmScale -> ohmScaleMode.maxOhm
                else -> null
            },
            softMax = if (isSwrSoleAxis && swrScaleMode == SwrScaleMode.AUTO) 20.0 else null,
            includeZero = key == S11TraceKey.X || key == S11TraceKey.PHASE ||
                (useOhmScale && ohmScaleMode != ImpedanceScaleMode.AUTO),
        )
    }
    val refSeries = if (showCompare && previousSweep != null && previousSweep.samples.isNotEmpty()) {
        val prevFreqs = previousSweep.samples.map { it.frequencyHz }
        ordered.map { key ->
            val side = axisMap[key] ?: AxisSide.RIGHT
            val values = previousSweep.samples.map { s ->
                when (key) {
                    S11TraceKey.RETURN_LOSS -> s.returnLossDb
                    S11TraceKey.SWR -> s.swr
                    S11TraceKey.PHASE -> s.phaseDeg
                    S11TraceKey.Z_MAG -> s.zMag
                    S11TraceKey.R -> s.r
                    S11TraceKey.X -> s.x
                    S11TraceKey.RAW_MAG -> s.rawMag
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
    return S11ChartBuild(
        data = CartesianChartData(frequenciesHz = freqs, series = liveSeries + refSeries),
        leftKeys = leftKeys,
        rightKeys = rightKeys,
    )
}

fun formatS11SelectedSegments(
    pt: S11Point?,
    activeTraces: Set<S11TraceKey>,
    colors: VnaColorPalette,
): List<MarkerMetricSegment> {
    if (pt == null) return listOf(MarkerMetricSegment("—"))
    if (activeTraces.isEmpty()) return listOf(MarkerMetricSegment(RfFormatters.formatFreqCompact(pt.frequencyHz)), MarkerMetricSegment("No trace"))
    val hs = RfFormatters.HALF_SPACE
    return buildList {
        add(MarkerMetricSegment(RfFormatters.formatFreqCompact(pt.frequencyHz)))
        if (S11TraceKey.SWR in activeTraces) {
            add(MarkerMetricSegment("SWR$hs${RfFormatters.formatSwr(pt.swr)}", s11TraceColor(S11TraceKey.SWR, colors)))
        }
        if (S11TraceKey.RETURN_LOSS in activeTraces) {
            add(MarkerMetricSegment("RL$hs${RfFormatters.formatFixed(pt.returnLossDb, 1)}dB", s11TraceColor(S11TraceKey.RETURN_LOSS, colors)))
        }
        if (S11TraceKey.R in activeTraces) {
            add(MarkerMetricSegment("R$hs${RfFormatters.formatFixed(pt.r, 1)}Ω", s11TraceColor(S11TraceKey.R, colors)))
        }
        if (S11TraceKey.X in activeTraces) {
            add(MarkerMetricSegment("X$hs${RfFormatters.formatSigned(pt.x, 1)}Ω", s11TraceColor(S11TraceKey.X, colors)))
        }
        if (S11TraceKey.Z_MAG in activeTraces) {
            add(MarkerMetricSegment("|Z|$hs${RfFormatters.formatFixed(pt.zMag, 1)}Ω", s11TraceColor(S11TraceKey.Z_MAG, colors)))
        }
        if (S11TraceKey.PHASE in activeTraces) {
            add(MarkerMetricSegment("∠${RfFormatters.formatFixed(pt.phaseDeg, 0)}°", s11TraceColor(S11TraceKey.PHASE, colors)))
        }
        if (S11TraceKey.RAW_MAG in activeTraces) {
            add(MarkerMetricSegment("Raw$hs${RfFormatters.formatEng(pt.rawMag)}", s11TraceColor(S11TraceKey.RAW_MAG, colors)))
        }
    }
}

fun formatS11SelectedValues(pt: S11Point?, activeTraces: Set<S11TraceKey>): String {
    if (pt == null) return "—"
    if (activeTraces.isEmpty()) return "No trace"
    val hs = RfFormatters.HALF_SPACE
    val parts = buildList {
        if (S11TraceKey.SWR in activeTraces) add("SWR$hs${RfFormatters.formatSwr(pt.swr)}")
        if (S11TraceKey.RETURN_LOSS in activeTraces) add("RL$hs${RfFormatters.formatFixed(pt.returnLossDb, 1)}dB")
        if (S11TraceKey.R in activeTraces) add("R$hs${RfFormatters.formatFixed(pt.r, 1)}Ω")
        if (S11TraceKey.X in activeTraces) add("X$hs${RfFormatters.formatSigned(pt.x, 1)}Ω")
        if (S11TraceKey.Z_MAG in activeTraces) add("|Z|$hs${RfFormatters.formatFixed(pt.zMag, 1)}Ω")
        if (S11TraceKey.PHASE in activeTraces) add("∠${RfFormatters.formatFixed(pt.phaseDeg, 0)}°")
        if (S11TraceKey.RAW_MAG in activeTraces) add("Raw$hs${RfFormatters.formatEng(pt.rawMag)}")
    }
    return parts.joinToString(" ")
}

fun formatS11MarkerLine(label: String, s: S11Point?): String {
    if (s == null) return "$label: —"
    val xSign = if (s.x >= 0.0) "+" else ""
    return "$label: ${RfFormatters.formatFreq(s.frequencyHz)} | RL ${RfFormatters.formatFixed(s.returnLossDb, 2)} dB | " +
        "SWR ${RfFormatters.formatSwr(s.swr)} | Z=${RfFormatters.formatFixed(s.r, 1)}$xSign${RfFormatters.formatFixed(s.x, 1)}j Ω"
}

private fun buildPreviewS11State(
    landscapeView: PlotViewMode = PlotViewMode.PLOT,
    swrScaleMode: SwrScaleMode = SwrScaleMode.MAX_6,
    markers: Map<Int, Int> = mapOf(1 to 54, 2 to 112),
): VnaUiState {
    val samples = List(161) { idx ->
        val freq = 1_000_000L + idx * 243_750L
        val mhz = freq / 1e6
        val dip40 = exp(-((mhz - 7.1) / 0.85).let { it * it })
        val dip20 = exp(-((mhz - 14.2) / 1.15).let { it * it })
        val dip10 = exp(-((mhz - 28.4) / 1.50).let { it * it })
        val mag = (0.82 - 0.72 * dip40 - 0.76 * dip20 - 0.65 * dip10).coerceIn(0.03, 0.98)
        val angle = -1.8 + idx * 0.06
        val u = mag * cos(angle)
        val v = mag * sin(angle)
        val rl = -20.0 * log10(mag)
        val swr = (1.0 + mag) / (1.0 - mag)
        val r = 50.0 * ((1.0 - u * u - v * v) / ((1.0 - u) * (1.0 - u) + v * v))
        val x = 50.0 * ((2.0 * v) / ((1.0 - u) * (1.0 - u) + v * v))
        S11Point(
            frequencyHz = freq,
            rawI = 100.0 * u,
            rawQ = 100.0 * v,
            rawMag = 100.0 * mag,
            rawPhaseDeg = Math.toDegrees(angle),
            gamma = Complex(u, v),
            u = u,
            v = v,
            magRaw = mag,
            mag = mag,
            returnLossDb = -rl,
            phaseDeg = Math.toDegrees(angle),
            swr = swr,
            r = r,
            x = x,
            zMag = hypot(r, x),
        )
    }
    return VnaUiState(
        s11StartMhz = "1",
        s11StopMhz = "40",
        s11Steps = "300",
        s11ActiveTraces = setOf(S11TraceKey.RETURN_LOSS, S11TraceKey.SWR),
        s11Sweep = S11SweepResult(
            calibrated = true,
            tempC = 40.0,
            supplyV = 4.98,
            startHz = 1_000_000L,
            stopHz = 40_000_000L,
            samples = samples,
        ),
        s11Resonances = TinyDsp.detectS11Resonances(samples),
        showResonanceMarkers = true,
        s11SwrScaleMode = swrScaleMode,
        s11Markers = markers,
        s11ActiveMarkerId = 1,
        s11PortraitViewMode = PlotViewMode.SPLIT,
        s11LandscapeViewMode = landscapeView,
    )
}

@Preview(name = "S11 Portrait Colored Footer (Dark)", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun S11PortraitColoredFooterPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            S11Screen(
                state = buildPreviewS11State(
                    markers = mapOf(1 to 54, 2 to 112),
                ).copy(
                    s11ActiveTraces = setOf(
                        S11TraceKey.RETURN_LOSS,
                        S11TraceKey.SWR,
                        S11TraceKey.R,
                        S11TraceKey.X,
                    ),
                    zizlEnabled = true,
                    zizlLenM = "3.5",
                ),
                isLandscape = false,
                onUpdateParams = { _, _, _, _ -> },
                onToggleTrace = {},
                onSingleSweep = {},
                onStartContinuous = {},
                onStopSweep = {},
                onToggleTrackMinSwr = {},
                onSelectViewMode = {},
                onSelectMarker = {},
                onMoveMarker = { _, _ -> },
                onAddMarker = {},
                onRemoveMarker = {},
                onCycleSwrScale = {},
                onCycleDbScale = {},
                onCycleOhmScale = {},
                onToggleResonances = {},
            )
        }
    }
}

@Preview(name = "S11 Portrait HF Split 4 Markers (Dark)", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun S11PortraitFourMarkersDarkPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            S11Screen(
                state = buildPreviewS11State(markers = mapOf(1 to 25, 2 to 54, 3 to 96, 4 to 132)),
                isLandscape = false,
                onUpdateParams = { _, _, _, _ -> },
                onToggleTrace = {},
                onSingleSweep = {},
                onStartContinuous = {},
                onStopSweep = {},
                onToggleTrackMinSwr = {},
                onSelectViewMode = {},
                onSelectMarker = {},
                onMoveMarker = { _, _ -> },
                onAddMarker = {},
                onRemoveMarker = {},
                onCycleSwrScale = {},
                onCycleDbScale = {},
                onCycleOhmScale = {},
                onToggleResonances = {},
            )
        }
    }
}

@Preview(name = "S11 Portrait HF Split (Dark)", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun S11PortraitDarkPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            S11Screen(
                state = buildPreviewS11State(),
                isLandscape = false,
                onUpdateParams = { _, _, _, _ -> },
                onToggleTrace = {},
                onSingleSweep = {},
                onStartContinuous = {},
                onStopSweep = {},
                onToggleTrackMinSwr = {},
                onSelectViewMode = {},
                onSelectMarker = {},
                onMoveMarker = { _, _ -> },
                onAddMarker = {},
                onRemoveMarker = {},
                onCycleSwrScale = {},
                onCycleDbScale = {},
                onCycleOhmScale = {},
                onToggleResonances = {},
            )
        }
    }
}

@Preview(name = "S11 Portrait HF Split (Sunlight Light)", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun S11PortraitLightPreview() {
    VnaTheme(darkTheme = false) {
        Surface(color = VnaTheme.colors.background) {
            S11Screen(
                state = buildPreviewS11State(),
                isLandscape = false,
                onUpdateParams = { _, _, _, _ -> },
                onToggleTrace = {},
                onSingleSweep = {},
                onStartContinuous = {},
                onStopSweep = {},
                onToggleTrackMinSwr = {},
                onSelectViewMode = {},
                onSelectMarker = {},
                onMoveMarker = { _, _ -> },
                onAddMarker = {},
                onRemoveMarker = {},
                onCycleSwrScale = {},
                onCycleDbScale = {},
                onCycleOhmScale = {},
                onToggleResonances = {},
            )
        }
    }
}

@Preview(
    name = "S11 Landscape Plot + Right Trace Strip (Dark)",
    device = "spec:width=840dp,height=390dp,dpi=320",
    showSystemUi = true,
)
@Composable
private fun S11LandscapeDarkPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            S11Screen(
                state = buildPreviewS11State(landscapeView = PlotViewMode.PLOT),
                isLandscape = true,
                onUpdateParams = { _, _, _, _ -> },
                onToggleTrace = {},
                onSingleSweep = {},
                onStartContinuous = {},
                onStopSweep = {},
                onToggleTrackMinSwr = {},
                onSelectViewMode = {},
                onSelectMarker = {},
                onMoveMarker = { _, _ -> },
                onAddMarker = {},
                onRemoveMarker = {},
                onCycleSwrScale = {},
                onCycleDbScale = {},
                onCycleOhmScale = {},
                onToggleResonances = {},
            )
        }
    }
}

@Preview(
    name = "S11 Landscape Split (Smith Left / Plot Right)",
    device = "spec:width=840dp,height=390dp,dpi=320",
    showSystemUi = true,
)
@Composable
private fun S11LandscapeSplitDarkPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            S11Screen(
                state = buildPreviewS11State(landscapeView = PlotViewMode.SPLIT),
                isLandscape = true,
                onUpdateParams = { _, _, _, _ -> },
                onToggleTrace = {},
                onSingleSweep = {},
                onStartContinuous = {},
                onStopSweep = {},
                onToggleTrackMinSwr = {},
                onSelectViewMode = {},
                onSelectMarker = {},
                onMoveMarker = { _, _ -> },
                onAddMarker = {},
                onRemoveMarker = {},
                onCycleSwrScale = {},
                onCycleDbScale = {},
                onCycleOhmScale = {},
                onToggleResonances = {},
            )
        }
    }
}

@Preview(name = "S11 Portrait R+X+|Z| Y2 ±100Ω (Dark)", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun S11ImpedanceY2Preview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            S11Screen(
                state = buildPreviewS11State(markers = mapOf(1 to 54)).copy(
                    s11ActiveTraces = setOf(
                        S11TraceKey.RETURN_LOSS,
                        S11TraceKey.R,
                        S11TraceKey.X,
                        S11TraceKey.Z_MAG,
                    ),
                    s11OhmScaleMode = ImpedanceScaleMode.OHM_100,
                ),
                isLandscape = false,
                onUpdateParams = { _, _, _, _ -> },
                onToggleTrace = {},
                onSingleSweep = {},
                onStartContinuous = {},
                onStopSweep = {},
                onToggleTrackMinSwr = {},
                onSelectViewMode = {},
                onSelectMarker = {},
                onMoveMarker = { _, _ -> },
                onAddMarker = {},
                onRemoveMarker = {},
                onCycleSwrScale = {},
                onCycleDbScale = {},
                onCycleOhmScale = {},
                onToggleResonances = {},
            )
        }
    }
}
