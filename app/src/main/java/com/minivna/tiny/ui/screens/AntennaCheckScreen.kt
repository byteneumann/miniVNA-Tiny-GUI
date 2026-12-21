package com.minivna.tiny.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import com.minivna.tiny.dsp.AntennaCheckAnalysis
import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.dsp.S11Point
import com.minivna.tiny.dsp.S11SweepResult
import com.minivna.tiny.dsp.TinyDsp
import com.minivna.tiny.ui.charts.AxisSide
import com.minivna.tiny.ui.charts.CartesianChart
import com.minivna.tiny.ui.charts.CartesianChartData
import com.minivna.tiny.ui.charts.ChartMarker
import com.minivna.tiny.ui.charts.ChartSeries
import com.minivna.tiny.ui.charts.HorizontalRefLine
import com.minivna.tiny.ui.components.BadgeTone
import com.minivna.tiny.ui.components.CompactCheckboxRow
import com.minivna.tiny.ui.components.MarkerDisplayEntry
import com.minivna.tiny.ui.components.MarkerMetricSegment
import com.minivna.tiny.ui.components.MultiMarkerBar
import com.minivna.tiny.ui.components.PresetDropdownButton
import com.minivna.tiny.ui.components.SweepConfigDialog
import com.minivna.tiny.ui.format.RfFormatters
import com.minivna.tiny.ui.theme.VnaButtonShape
import com.minivna.tiny.ui.theme.VnaColorPalette
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.AmateurBandDef
import com.minivna.tiny.viewmodel.AmateurBands
import com.minivna.tiny.viewmodel.AntennaSwrDisplayMode
import com.minivna.tiny.viewmodel.DbScaleMode
import com.minivna.tiny.viewmodel.SwrScaleMode
import com.minivna.tiny.viewmodel.VnaTab
import com.minivna.tiny.viewmodel.VnaUiState
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin

@Composable
fun AntennaCheckScreen(
    state: VnaUiState,
    isLandscape: Boolean,
    onSelectBand: (AmateurBandDef) -> Unit,
    onUpdateParams: (startMhz: String?, stopMhz: String?, steps: String?, overscans: String?) -> Unit,
    onSingleSweep: () -> Unit,
    onStartContinuous: () -> Unit,
    onStopSweep: () -> Unit,
    onToggleCompare: () -> Unit,
    onToggleTrackMinSwr: () -> Unit,
    onSelectSwrDisplayMode: (AntennaSwrDisplayMode) -> Unit,
    onToggleShowRl: () -> Unit,
    onCycleSwrScale: () -> Unit,
    onCycleDbScale: () -> Unit,
    onSelectMarker: (Int) -> Unit,
    onMoveMarker: (Int, Int) -> Unit,
    onAddMarker: () -> Unit,
    onRemoveMarker: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    val sweep = state.antennaSweep
    val analysis = state.antennaAnalysis
    val samples = sweep?.samples.orEmpty()
    var showConfigDialog by remember { mutableStateOf(false) }

    val chartData = remember(
        sweep,
        state.antennaPreviousSweep,
        state.antennaShowCompare,
        analysis,
        state.antennaShowRl,
        state.antennaSwrScaleMode,
        state.s11DbScaleMode,
        colors,
    ) {
        buildAntennaChartData(
            sweep = sweep,
            analysis = analysis,
            showRl = state.antennaShowRl,
            swrScaleMode = state.antennaSwrScaleMode,
            dbScaleMode = state.s11DbScaleMode,
            colors = colors,
            previousSweep = state.antennaPreviousSweep,
            showCompare = state.antennaShowCompare,
        )
    }

    val sortedMarkerEntries = remember(state.antennaMarkers, samples, state.antennaShowRl, colors) {
        state.antennaMarkers.entries
            .sortedBy { it.key }
            .map { (id, idx) ->
                val color = colors.markerColor(id)
                val pt = samples.getOrNull(idx)
                val hs = RfFormatters.HALF_SPACE
                val segs = if (pt == null) {
                    listOf(MarkerMetricSegment("—"))
                } else {
                    buildList {
                        add(MarkerMetricSegment(RfFormatters.formatFreqCompact(pt.frequencyHz)))
                        add(MarkerMetricSegment("SWR$hs${RfFormatters.formatFixed(pt.swr, 2)}", colors.traceSwr))
                        if (state.antennaShowRl) {
                            add(MarkerMetricSegment("RL$hs${RfFormatters.formatFixed(pt.returnLossDb, 1)}dB", colors.traceRl))
                        }
                        add(MarkerMetricSegment("R$hs${RfFormatters.formatFixed(pt.r, 1)}Ω", colors.traceR))
                        add(MarkerMetricSegment("X$hs${RfFormatters.formatSigned(pt.x, 1)}Ω", colors.traceX))
                    }
                }
                val summary = if (pt != null) {
                    "${RfFormatters.formatFreqCompact(pt.frequencyHz)} SWR$hs${RfFormatters.formatFixed(pt.swr, 2)}"
                } else {
                    "—"
                }
                Triple(
                    ChartMarker(id = id, index = idx, color = color, label = "M$id"),
                    MarkerDisplayEntry(id = id, color = color, summaryText = summary, segments = segs),
                    pt,
                )
            }
    }

    val chartMarkers = remember(sortedMarkerEntries) { sortedMarkerEntries.map { it.first } }
    val displayMarkers = remember(sortedMarkerEntries) { sortedMarkerEntries.map { it.second } }
    val activeMarkerPt = sortedMarkerEntries
        .firstOrNull { it.first.id == state.antennaActiveMarkerId }?.third
        ?: sortedMarkerEntries.firstOrNull()?.third

    val deltaText = remember(sortedMarkerEntries, state.antennaActiveMarkerId) {
        if (sortedMarkerEntries.size < 2) {
            null
        } else {
            val refEntry = sortedMarkerEntries.first()
            val otherEntry = sortedMarkerEntries.firstOrNull {
                it.first.id == state.antennaActiveMarkerId && it.first.id != refEntry.first.id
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

    val activeBand = remember(state.antennaBandId, state.antennaStartMhz, state.antennaStopMhz) {
        state.antennaBandId?.let { AmateurBands.findById(it) }
            ?: AmateurBands.findMatchingRange(state.antennaStartMhz, state.antennaStopMhz)
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Left-aligned play/continuous/stop/compare toolbar + band selector + config pill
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
                val canStop = state.continuousTarget == VnaTab.ANTENNA_CHECK || state.isScanning
                CompactIconActionButton(
                    icon = Icons.Rounded.PlayArrow,
                    contentDescription = "Run Antenna Check",
                    enabled = canStart,
                    containerColor = colors.primaryAccent,
                    contentColor = colors.onPrimaryAccent,
                    onClick = onSingleSweep,
                )
                CompactIconActionButton(
                    icon = Icons.Rounded.Repeat,
                    contentDescription = "Continuous Antenna Check",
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
                val canCompare = state.antennaPreviousSweep != null || state.antennaSweep != null
                CompactIconActionButton(
                    icon = Icons.Rounded.StackedLineChart,
                    contentDescription = "Compare Previous Run",
                    enabled = canCompare,
                    containerColor = if (state.antennaShowCompare) colors.traceCompare.copy(alpha = 0.28f) else colors.surfaceVariant,
                    contentColor = if (state.antennaShowCompare) colors.textPrimary else colors.textMuted,
                    borderColor = if (state.antennaShowCompare) colors.traceCompare else null,
                    onClick = onToggleCompare,
                )

                PresetDropdownButton(
                    label = activeBand?.label ?: "Custom",
                    options = AmateurBands.ALL.map { "${it.label} (${it.spanCompactText})" to it },
                    onSelect = onSelectBand,
                    selectedValue = activeBand,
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
                        modifier = Modifier.padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Antenna Check Setup",
                            tint = colors.primaryAccent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "${state.antennaStartMhz}–${state.antennaStopMhz}M · ${state.antennaSteps}p",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            AntennaSummaryBanner(
                analysis = analysis,
                activeMarkerPt = activeMarkerPt,
                activeMarkerId = state.antennaActiveMarkerId,
                displayMode = state.antennaSwrDisplayMode,
                isLandscape = isLandscape,
                onSelectDisplayMode = onSelectSwrDisplayMode,
            )
        }

        HorizontalDivider(color = colors.surfaceBorder)

        // Full-area SWR chart (no Smith chart)
        CartesianChart(
            data = chartData,
            markers = chartMarkers,
            activeMarkerId = state.antennaActiveMarkerId,
            onMarkerMove = onMoveMarker,
            onMarkerSelect = onSelectMarker,
            leftAxisScaleBadge = state.antennaSwrScaleMode.label,
            rightAxisScaleBadge = if (state.antennaShowRl) state.s11DbScaleMode.label else null,
            onLeftAxisTap = onCycleSwrScale,
            onRightAxisTap = if (state.antennaShowRl) onCycleDbScale else null,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )

        val calWarn = sweep?.calibrated == true && state.thermalStatus.s11CalTempWarning
        MultiMarkerBar(
            markers = displayMarkers,
            activeMarkerId = state.antennaActiveMarkerId,
            onSelectMarker = onSelectMarker,
            onAddMarker = onAddMarker,
            onRemoveMarker = onRemoveMarker,
            deltaText = deltaText,
            extraActionLabel = "Min SWR",
            onExtraAction = onToggleTrackMinSwr,
            extraActionEnabled = true,
            extraActionActive = state.antennaTrackMinSwr,
            statusBadgeText = when {
                sweep?.calibrated == true && state.isZizlActive && calWarn -> "SOL+ZIZL ΔT!"
                sweep?.calibrated == true && state.isZizlActive -> "SOL+ZIZL"
                sweep?.calibrated == true && calWarn -> "SOL ΔT!"
                sweep?.calibrated == true -> "SOL"
                state.isZizlActive -> "Uncal+ZIZL"
                else -> "Uncal"
            },
            statusBadgeTone = when {
                calWarn -> BadgeTone.ERR
                sweep?.calibrated == true -> BadgeTone.OK
                else -> BadgeTone.WARN
            },
        )
    }

    if (showConfigDialog) {
        SweepConfigDialog(
            title = "Antenna Check Setup",
            startMhz = state.antennaStartMhz,
            stopMhz = state.antennaStopMhz,
            steps = state.antennaSteps,
            overscans = state.antennaOverscans,
            onDismiss = { showConfigDialog = false },
            onApply = { start, stop, steps, over ->
                onUpdateParams(start, stop, steps, over)
            },
            extraContent = {
                CompactCheckboxRow(
                    checked = state.antennaShowRl,
                    onCheckedChange = { onToggleShowRl() },
                    label = "Overlay Return Loss (RL dB)",
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = onCycleSwrScale,
                        shape = VnaButtonShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Text("SWR: ${state.antennaSwrScaleMode.label}", fontSize = 11.5.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onCycleDbScale,
                        enabled = state.antennaShowRl,
                        shape = VnaButtonShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Text("RL: ${state.s11DbScaleMode.label}", fontSize = 11.5.sp, maxLines = 1)
                    }
                }
            },
        )
    }
}

@Composable
private fun AntennaSummaryBanner(
    analysis: AntennaCheckAnalysis?,
    activeMarkerPt: S11Point?,
    activeMarkerId: Int,
    displayMode: AntennaSwrDisplayMode,
    isLandscape: Boolean,
    onSelectDisplayMode: (AntennaSwrDisplayMode) -> Unit,
) {
    val colors = VnaTheme.colors
    val primarySwr = when (displayMode) {
        AntennaSwrDisplayMode.WORST -> analysis?.worstSwr
        AntennaSwrDisplayMode.MARKER -> activeMarkerPt?.swr
    }
    val primaryFreqHz = when (displayMode) {
        AntennaSwrDisplayMode.WORST -> analysis?.worstSwrFreqHz
        AntennaSwrDisplayMode.MARKER -> activeMarkerPt?.frequencyHz
    }
    val primaryColor = swrStatusColor(primarySwr, colors)
    val primaryTitle = when (displayMode) {
        AntennaSwrDisplayMode.WORST -> "Worst SWR"
        AntennaSwrDisplayMode.MARKER -> "M$activeMarkerId SWR"
    }

    val bwText = when {
        analysis == null -> "—"
        !analysis.hasAnyOk || analysis.swr2BwHz == null -> "None"
        analysis.swr2ClampedLow && analysis.swr2ClampedHigh ->
            "Full (${RfFormatters.formatFreqShort(analysis.swr2BwHz)})"
        else -> RfFormatters.formatFreqShort(analysis.swr2BwHz)
    }
    val bwSubText = when {
        analysis == null -> ""
        !analysis.hasAnyOk || analysis.swr2LowHz == null || analysis.swr2HighHz == null -> "All > 2.0"
        analysis.swr2ClampedLow && analysis.swr2ClampedHigh -> "100% ≤ 2.0"
        else -> "${RfFormatters.formatFreqShort(analysis.swr2LowHz)}–${RfFormatters.formatFreqShort(analysis.swr2HighHz)}"
    }

    val minText = analysis?.let { RfFormatters.formatFixed(it.minSwr, 2) } ?: "—"
    val minSub = analysis?.let { "@ ${RfFormatters.formatFreqShort(it.minSwrFreqHz.toDouble())}" } ?: ""
    val crossLabel = if (displayMode == AntennaSwrDisplayMode.WORST) "M$activeMarkerId" else "Worst"
    val crossSwr = if (displayMode == AntennaSwrDisplayMode.WORST) activeMarkerPt?.swr else analysis?.worstSwr
    val crossFreq = if (displayMode == AntennaSwrDisplayMode.WORST) activeMarkerPt?.frequencyHz else analysis?.worstSwrFreqHz
    val crossText = crossSwr?.let { RfFormatters.formatFixed(it, 2) } ?: "—"
    val crossSub = crossFreq?.let { "@ ${RfFormatters.formatFreqShort(it.toDouble())}" } ?: ""

    Surface(
        color = colors.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, colors.surfaceBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SwrModeToggle(displayMode = displayMode, onSelect = onSelectDisplayMode)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = primarySwr?.let { RfFormatters.formatFixed(it, 2) } ?: "—",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = primaryColor,
                        maxLines = 1,
                    )
                    Text(
                        text = "$primaryTitle${primaryFreqHz?.let { " @ ${RfFormatters.formatFreqShort(it.toDouble())}" } ?: ""}",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.textMuted,
                        maxLines = 1,
                    )
                }
                AntennaKpiInline("Min", minText, minSub, swrStatusColor(analysis?.minSwr, colors), Modifier.weight(1f))
                AntennaKpiInline("SWR≤2 BW", bwText, bwSubText, if (analysis?.isFullBandOk == true) colors.secondaryAccent else colors.textPrimary, Modifier.weight(1.2f))
                AntennaKpiInline(crossLabel, crossText, crossSub, swrStatusColor(crossSwr, colors), Modifier.weight(1f))
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = primarySwr?.let { RfFormatters.formatFixed(it, 2) } ?: "—",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = primaryColor,
                            maxLines = 1,
                        )
                        Column {
                            Text(
                                text = primaryTitle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textMuted,
                                maxLines = 1,
                            )
                            Text(
                                text = primaryFreqHz?.let { "@ ${RfFormatters.formatFreqCompact(it)}" } ?: "Run sweep",
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = colors.textPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                    SwrModeToggle(displayMode = displayMode, onSelect = onSelectDisplayMode)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AntennaKpiTile("Min SWR", minText, minSub, swrStatusColor(analysis?.minSwr, colors), Modifier.weight(1f))
                    AntennaKpiTile(
                        label = "SWR≤2 BW",
                        value = bwText,
                        sub = bwSubText,
                        valueColor = when {
                            analysis == null -> colors.textPrimary
                            analysis.isFullBandOk -> colors.secondaryAccent
                            analysis.hasAnyOk -> colors.tertiaryAccent
                            else -> colors.errorRed
                        },
                        modifier = Modifier.weight(1.25f),
                    )
                    AntennaKpiTile(crossLabel, crossText, crossSub, swrStatusColor(crossSwr, colors), Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SwrModeToggle(
    displayMode: AntennaSwrDisplayMode,
    onSelect: (AntennaSwrDisplayMode) -> Unit,
) {
    val colors = VnaTheme.colors
    Surface(
        color = colors.background,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, colors.surfaceBorder),
    ) {
        Row(modifier = Modifier.padding(2.dp)) {
            AntennaSwrDisplayMode.entries.forEach { mode ->
                val selected = mode == displayMode
                Surface(
                    color = if (selected) colors.primaryAccent else Color.Transparent,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { onSelect(mode) },
                ) {
                    Text(
                        text = mode.label,
                        fontSize = 11.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) colors.onPrimaryAccent else colors.textMuted,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AntennaKpiTile(
    label: String,
    value: String,
    sub: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    Surface(
        color = colors.background,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, colors.surfaceBorder.copy(alpha = 0.7f)),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)) {
            Text(label, fontSize = 10.sp, color = colors.textMuted, maxLines = 1)
            Text(
                text = value,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (sub.isNotEmpty()) {
                Text(
                    text = sub,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.textSubtle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AntennaKpiInline(
    label: String,
    value: String,
    sub: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text("$label:", fontSize = 10.5.sp, color = colors.textMuted, maxLines = 1)
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (sub.isNotEmpty()) {
            Text(
                text = sub,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.textSubtle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun swrStatusColor(swr: Double?, colors: VnaColorPalette): Color = when {
    swr == null || !swr.isFinite() -> colors.textPrimary
    swr <= 2.0 -> colors.secondaryAccent
    swr <= 3.0 -> colors.tertiaryAccent
    else -> colors.errorRed
}

internal fun buildAntennaChartData(
    sweep: S11SweepResult?,
    analysis: AntennaCheckAnalysis?,
    showRl: Boolean,
    swrScaleMode: SwrScaleMode,
    dbScaleMode: DbScaleMode,
    colors: VnaColorPalette,
    previousSweep: S11SweepResult? = null,
    showCompare: Boolean = false,
): CartesianChartData? {
    if (sweep == null || sweep.samples.isEmpty()) return null
    val freqs = sweep.samples.map { it.frequencyHz }
    val liveSeries = buildList {
        add(
            ChartSeries(
                label = "SWR",
                color = colors.traceSwr,
                axis = AxisSide.LEFT,
                values = sweep.samples.map { it.swr },
                fixedMin = 1.0,
                fixedMax = swrScaleMode.maxSwr,
                softMax = if (swrScaleMode == SwrScaleMode.AUTO) 10.0 else null,
            ),
        )
        if (showRl) {
            add(
                ChartSeries(
                    label = if (sweep.calibrated) "RL" else "|S11|",
                    color = colors.traceRl,
                    axis = AxisSide.RIGHT,
                    values = sweep.samples.map { it.returnLossDb },
                    fixedMin = dbScaleMode.minDb,
                    fixedMax = dbScaleMode.maxDb,
                ),
            )
        }
    }
    val refSeries = if (showCompare && previousSweep != null && previousSweep.samples.isNotEmpty()) {
        val prevFreqs = previousSweep.samples.map { it.frequencyHz }
        buildList {
            add(
                ChartSeries(
                    label = "Prev SWR",
                    color = colors.traceCompare.copy(alpha = 0.72f),
                    axis = AxisSide.LEFT,
                    values = previousSweep.samples.map { it.swr },
                    isReference = true,
                    frequenciesHz = prevFreqs,
                ),
            )
            if (showRl) {
                add(
                    ChartSeries(
                        label = "Prev RL",
                        color = colors.traceCompare.copy(alpha = 0.52f),
                        axis = AxisSide.RIGHT,
                        values = previousSweep.samples.map { it.returnLossDb },
                        isReference = true,
                        frequenciesHz = prevFreqs,
                    ),
                )
            }
        }
    } else {
        emptyList()
    }
    val highlights = buildList {
        if (analysis != null && analysis.hasAnyOk) {
            val lo = analysis.swr2LowHz
            val hi = analysis.swr2HighHz
            if (lo != null && !analysis.swr2ClampedLow) add(lo)
            if (hi != null && !analysis.swr2ClampedHigh) add(hi)
        }
    }
    val refLines = listOf(
        HorizontalRefLine(
            value = 2.0,
            axis = AxisSide.LEFT,
            color = colors.secondaryAccent.copy(alpha = 0.78f),
            label = "SWR 2",
        ),
    )
    return CartesianChartData(
        frequenciesHz = freqs,
        series = liveSeries + refSeries,
        highlightsHz = highlights,
        horizontalRefLines = refLines,
        emptyMessage = "No antenna sweep — select a band and tap Play",
    )
}

private fun buildPreviewAntennaState(mode: AntennaSwrDisplayMode = AntennaSwrDisplayMode.WORST): VnaUiState {
    val startHz = 144_000_000L
    val stopHz = 146_000_000L
    val samples = (0 until 121).map { i ->
        val f = startHz + (stopHz - startHz) * i / 120L
        val dip = exp(-((f - 145_000_000.0) / 480_000.0) * ((f - 145_000_000.0) / 480_000.0))
        val mag = (0.58 - 0.50 * dip).coerceIn(0.05, 0.90)
        val ang = -0.7 + i * 0.015
        val u = mag * cos(ang)
        val v = mag * sin(ang)
        val swr = (1.0 + mag) / (1.0 - mag)
        val rl = 20.0 * log10(mag)
        val r = 50.0 * ((1.0 - u * u - v * v) / ((1.0 - u) * (1.0 - u) + v * v))
        val x = 50.0 * ((2.0 * v) / ((1.0 - u) * (1.0 - u) + v * v))
        S11Point(
            frequencyHz = f,
            rawI = u,
            rawQ = v,
            rawMag = mag,
            rawPhaseDeg = Math.toDegrees(ang),
            gamma = Complex(u, v),
            u = u,
            v = v,
            magRaw = mag,
            mag = mag,
            returnLossDb = rl,
            phaseDeg = Math.toDegrees(ang),
            swr = swr,
            r = r,
            x = x,
            zMag = hypot(r, x),
        )
    }
    val sweep = S11SweepResult(true, 42.0, 4.98, startHz, stopHz, samples)
    val analysis = TinyDsp.analyzeAntennaCheck(samples, 2.0)
    return VnaUiState(
        antennaBandId = "2m",
        antennaStartMhz = "144",
        antennaStopMhz = "146",
        antennaSteps = "121",
        antennaSweep = sweep,
        antennaAnalysis = analysis,
        antennaSwrDisplayMode = mode,
        antennaMarkers = mapOf(1 to 60),
        antennaActiveMarkerId = 1,
        antennaTrackMinSwr = true,
    )
}

@Preview(name = "Antenna Check Portrait (Dark)", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun AntennaCheckPortraitDarkPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            AntennaCheckScreen(
                state = buildPreviewAntennaState(),
                isLandscape = false,
                onSelectBand = {},
                onUpdateParams = { _, _, _, _ -> },
                onSingleSweep = {},
                onStartContinuous = {},
                onStopSweep = {},
                onToggleCompare = {},
                onToggleTrackMinSwr = {},
                onSelectSwrDisplayMode = {},
                onToggleShowRl = {},
                onCycleSwrScale = {},
                onCycleDbScale = {},
                onSelectMarker = {},
                onMoveMarker = { _, _ -> },
                onAddMarker = {},
                onRemoveMarker = {},
            )
        }
    }
}

@Preview(name = "Antenna Check Landscape (Dark)", device = "spec:width=840dp,height=390dp,dpi=320", showSystemUi = true)
@Composable
private fun AntennaCheckLandscapeDarkPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            AntennaCheckScreen(
                state = buildPreviewAntennaState(AntennaSwrDisplayMode.MARKER),
                isLandscape = true,
                onSelectBand = {},
                onUpdateParams = { _, _, _, _ -> },
                onSingleSweep = {},
                onStartContinuous = {},
                onStopSweep = {},
                onToggleCompare = {},
                onToggleTrackMinSwr = {},
                onSelectSwrDisplayMode = {},
                onToggleShowRl = {},
                onCycleSwrScale = {},
                onCycleDbScale = {},
                onSelectMarker = {},
                onMoveMarker = { _, _ -> },
                onAddMarker = {},
                onRemoveMarker = {},
            )
        }
    }
}
