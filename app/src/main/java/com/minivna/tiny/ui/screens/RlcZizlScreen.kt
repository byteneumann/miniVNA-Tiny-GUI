package com.minivna.tiny.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import com.minivna.tiny.dsp.ComponentResonanceAnalysis
import com.minivna.tiny.dsp.PrimaryComponentValue
import com.minivna.tiny.dsp.ResonancePoint
import com.minivna.tiny.dsp.RlcPointAnalysis
import com.minivna.tiny.dsp.S11Point
import com.minivna.tiny.dsp.S11SweepResult
import com.minivna.tiny.dsp.XCrossing
import com.minivna.tiny.format.RfFormatters
import com.minivna.tiny.ui.charts.AxisSide
import com.minivna.tiny.ui.charts.CartesianChart
import com.minivna.tiny.ui.charts.CartesianChartData
import com.minivna.tiny.ui.charts.ChartMarker
import com.minivna.tiny.ui.charts.ChartSeries
import com.minivna.tiny.ui.charts.ResonanceAnnotation
import com.minivna.tiny.ui.charts.SmithChart
import com.minivna.tiny.ui.components.BadgeTone
import com.minivna.tiny.ui.components.CompactIconActionButton
import com.minivna.tiny.ui.components.MarkerDisplayEntry
import com.minivna.tiny.ui.components.MarkerMetricSegment
import com.minivna.tiny.ui.components.MultiMarkerBar
import com.minivna.tiny.ui.components.PresetDropdownButton
import com.minivna.tiny.ui.components.SweepConfigDialog
import com.minivna.tiny.ui.components.VnaSectionCard
import com.minivna.tiny.ui.theme.VnaBadgeShape
import com.minivna.tiny.ui.theme.VnaColorPalette
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.DbScaleMode
import com.minivna.tiny.viewmodel.ImpedanceScaleMode
import com.minivna.tiny.viewmodel.RlcDisplayMode
import com.minivna.tiny.viewmodel.VnaBandPresets
import com.minivna.tiny.viewmodel.VnaUiState
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin

private val RLC_PRESETS = listOf(
    "Component (1–150 MHz)" to Triple("1", "150", "400"),
    "10 MHz Crystal (9.95–10.08)" to Triple("9.95", "10.08", "500"),
    "HF (1–40 MHz)" to Triple(VnaBandPresets.HF.startMhz, VnaBandPresets.HF.stopMhz, VnaBandPresets.HF.sweepSteps),
    "VHF (100–180 MHz)" to Triple(VnaBandPresets.VHF.startMhz, VnaBandPresets.VHF.stopMhz, VnaBandPresets.VHF.sweepSteps),
    "UHF (350–530 MHz)" to Triple(VnaBandPresets.UHF.startMhz, VnaBandPresets.UHF.stopMhz, VnaBandPresets.UHF.sweepSteps),
    "Full (1–3000 MHz)" to Triple(VnaBandPresets.FULL.startMhz, VnaBandPresets.FULL.stopMhz, VnaBandPresets.FULL.sweepSteps),
)

@Composable
fun RlcZizlScreen(
    state: VnaUiState,
    isLandscape: Boolean,
    onUpdateParams: (String?, String?, String?, String?) -> Unit,
    onApplyPreset: (String, String, String) -> Unit,
    onMeasureRlc: () -> Unit,
    onSelectViewMode: (RlcDisplayMode) -> Unit,
    onSelectMarker: (Int) -> Unit,
    onMoveMarker: (Int, Int) -> Unit,
    onAddMarker: () -> Unit,
    onRemoveMarker: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onStopSweep: () -> Unit = {},
    onNavigateZizl: () -> Unit = {},
    onCycleDbScale: () -> Unit = {},
    onCycleOhmScale: () -> Unit = {},
) {
    val colors = VnaTheme.colors
    val sweep = state.rlcSweep
    var showSweepDialog by remember { mutableStateOf(false) }

    val activeMode = state.rlcDisplayMode

    val chartData = remember(sweep, state.s11DbScaleMode, state.s11OhmScaleMode, colors) {
        buildRlcChartData(sweep, state.s11DbScaleMode, state.s11OhmScaleMode, colors)
    }
    val leftAxisScaleBadge = state.s11DbScaleMode.label
    val rightAxisScaleBadge = state.s11OhmScaleMode.label
    val samples = sweep?.samples.orEmpty()
    val resonanceAnnotations = remember(state.rlcResonances, samples.size, state.rlcResonanceAnalysis, state.showResonanceMarkers) {
        buildRlcResonanceAnnotations(state.rlcResonances, samples.size, state.rlcResonanceAnalysis, state.showResonanceMarkers)
    }
    val resonanceIndices = remember(resonanceAnnotations) { resonanceAnnotations.map { it.index } }
    val sortedMarkerEntries = remember(state.rlcMarkers, samples, colors) {
        state.rlcMarkers.entries
            .sortedBy { it.key }
            .map { (id, idx) ->
                val color = colors.markerColor(id)
                val pt = samples.getOrNull(idx)
                Triple(
                    ChartMarker(id = id, index = idx, color = color, label = "M$id"),
                    MarkerDisplayEntry(
                        id = id,
                        color = color,
                        summaryText = "—",
                        segments = formatRlcSegments(pt, colors),
                    ),
                    pt,
                )
            }
    }
    val chartMarkers = remember(sortedMarkerEntries) { sortedMarkerEntries.map { it.first } }
    val displayMarkers = remember(sortedMarkerEntries) { sortedMarkerEntries.map { it.second } }

    Column(modifier = modifier.fillMaxSize()) {
        // Compact control bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(horizontal = 4.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CompactIconActionButton(
                icon = Icons.Rounded.PlayArrow,
                contentDescription = "Measure RLC",
                enabled = !state.isScanning && state.continuousMode == null,
                containerColor = colors.primaryAccent,
                contentColor = colors.onPrimaryAccent,
                onClick = onMeasureRlc,
            )
            if (state.isScanning) {
                CompactIconActionButton(
                    icon = Icons.Rounded.Stop,
                    contentDescription = "Stop Sweep",
                    enabled = true,
                    containerColor = colors.errorRed,
                    contentColor = colors.onErrorRed,
                    onClick = onStopSweep,
                )
            }

            PresetDropdownButton(
                label = "Preset",
                options = RLC_PRESETS,
                onSelect = { (a, b, c) -> onApplyPreset(a, b, c) },
            )

            Surface(
                color = colors.surfaceVariant,
                shape = RoundedCornerShape(7.dp),
                border = BorderStroke(1.dp, colors.surfaceBorder),
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .clickable { showSweepDialog = true },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "RLC Config",
                        tint = colors.primaryAccent,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "${state.rlcStartMhz}–${state.rlcStopMhz}M · ${state.rlcSteps}p",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                color = colors.surfaceVariant,
                shape = RoundedCornerShape(7.dp),
                border = BorderStroke(1.dp, colors.surfaceBorder),
            ) {
                Row(modifier = Modifier.padding(2.dp)) {
                    RlcDisplayMode.entries.forEach { mode ->
                        val selected = activeMode == mode
                        Surface(
                            color = if (selected) colors.primaryAccent else Color.Transparent,
                            shape = RoundedCornerShape(5.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .clickable { onSelectViewMode(mode) },
                        ) {
                            Text(
                                text = mode.label,
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) colors.onPrimaryAccent else colors.textMuted,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = colors.surfaceBorder)

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when (activeMode) {
                RlcDisplayMode.SPLIT -> {
                    if (isLandscape) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            SmithChart(
                                samples = samples,
                                markers = chartMarkers,
                                activeMarkerId = state.rlcActiveMarkerId,
                                onMarkerMove = onMoveMarker,
                                onMarkerSelect = onSelectMarker,
                                resonanceIndices = resonanceIndices,
                                resonances = resonanceAnnotations,
                                modifier = Modifier
                                    .weight(0.42f)
                                    .fillMaxHeight(),
                            )
                            VerticalDivider(color = colors.surfaceBorder)
                            CartesianChart(
                                data = chartData,
                                markers = chartMarkers,
                                activeMarkerId = state.rlcActiveMarkerId,
                                onMarkerMove = onMoveMarker,
                                onMarkerSelect = onSelectMarker,
                                resonances = resonanceAnnotations,
                                leftAxisScaleBadge = leftAxisScaleBadge,
                                rightAxisScaleBadge = rightAxisScaleBadge,
                                onLeftAxisTap = onCycleDbScale,
                                onRightAxisTap = onCycleOhmScale,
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
                                activeMarkerId = state.rlcActiveMarkerId,
                                onMarkerMove = onMoveMarker,
                                onMarkerSelect = onSelectMarker,
                                resonanceIndices = resonanceIndices,
                                resonances = resonanceAnnotations,
                                modifier = Modifier
                                    .weight(0.48f)
                                    .fillMaxWidth(),
                            )
                            HorizontalDivider(color = colors.surfaceBorder)
                            CartesianChart(
                                data = chartData,
                                markers = chartMarkers,
                                activeMarkerId = state.rlcActiveMarkerId,
                                onMarkerMove = onMoveMarker,
                                onMarkerSelect = onSelectMarker,
                                resonances = resonanceAnnotations,
                                leftAxisScaleBadge = leftAxisScaleBadge,
                                rightAxisScaleBadge = rightAxisScaleBadge,
                                onLeftAxisTap = onCycleDbScale,
                                onRightAxisTap = onCycleOhmScale,
                                modifier = Modifier
                                    .weight(0.52f)
                                    .fillMaxWidth(),
                            )
                        }
                    }
                }

                RlcDisplayMode.PLOT -> CartesianChart(
                    data = chartData,
                    markers = chartMarkers,
                    activeMarkerId = state.rlcActiveMarkerId,
                    onMarkerMove = onMoveMarker,
                    onMarkerSelect = onSelectMarker,
                    resonances = resonanceAnnotations,
                    leftAxisScaleBadge = leftAxisScaleBadge,
                    rightAxisScaleBadge = rightAxisScaleBadge,
                    onLeftAxisTap = onCycleDbScale,
                    onRightAxisTap = onCycleOhmScale,
                    modifier = Modifier.fillMaxSize(),
                )

                RlcDisplayMode.SMITH -> SmithChart(
                    samples = samples,
                    markers = chartMarkers,
                    activeMarkerId = state.rlcActiveMarkerId,
                    onMarkerMove = onMoveMarker,
                    onMarkerSelect = onSelectMarker,
                    resonanceIndices = resonanceIndices,
                    resonances = resonanceAnnotations,
                    modifier = Modifier.fillMaxSize(),
                )

                RlcDisplayMode.INFO -> RlcInfoPanel(
                    state = state,
                    isLandscape = isLandscape,
                    onNavigateZizl = onNavigateZizl,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        val s11CalWarn = sweep?.calibrated == true && state.thermalStatus.s11CalTempWarning
        val statusBadgeText = when {
            sweep?.calibrated == true && state.isZizlActive && s11CalWarn -> "SOL+ZIZL ΔT!"
            sweep?.calibrated == true && state.isZizlActive -> "SOL+ZIZL"
            sweep?.calibrated == true && s11CalWarn -> "SOL ΔT!"
            sweep?.calibrated == true -> "SOL"
            state.isZizlActive -> "Uncal+ZIZL"
            else -> "Uncal"
        }
        val statusBadgeTone = when {
            s11CalWarn -> BadgeTone.ERR
            sweep?.calibrated == true -> BadgeTone.OK
            else -> BadgeTone.WARN
        }

        MultiMarkerBar(
            markers = displayMarkers,
            activeMarkerId = state.rlcActiveMarkerId,
            onSelectMarker = onSelectMarker,
            onAddMarker = onAddMarker,
            onRemoveMarker = onRemoveMarker,
            deltaText = state.rlcResonanceAnalysis?.let {
                "${it.componentType}: ${RfFormatters.formatEng(it.primaryValue.value, it.primaryValue.unit)}"
            },
            statusBadgeText = statusBadgeText,
            statusBadgeTone = statusBadgeTone,
        )
    }

    if (showSweepDialog) {
        SweepConfigDialog(
            title = "RLC Sweep Setup",
            startMhz = state.rlcStartMhz,
            stopMhz = state.rlcStopMhz,
            steps = state.rlcSteps,
            overscans = state.rlcOverscans,
            onDismiss = { showSweepDialog = false },
            onApply = { s, e, n, o -> onUpdateParams(s, e, n, o) },
        )
    }
}

@Composable
private fun RlcInfoPanel(
    state: VnaUiState,
    isLandscape: Boolean,
    onNavigateZizl: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    val res = state.rlcResonanceAnalysis
    val pt = state.rlcPointAnalysis

    val xlcrCard: @Composable () -> Unit = {
        VnaSectionCard(title = "Auto-Detected XLCR") {
            if (res == null) {
                Text(
                    text = "Run a sweep to analyze R / L / C.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                )
            } else {
                val valStr = RfFormatters.formatEng(res.primaryValue.value, res.primaryValue.unit)
                InfoKeyValueRow(label = "Component Type", value = res.componentType, valueColor = colors.primaryAccent)
                InfoKeyValueRow(
                    label = res.primaryValue.label,
                    value = valStr,
                    showDivider = res.primaryValue.evalFreqHz != null || res.srfHz != null,
                )
                res.primaryValue.evalFreqHz?.let { freq ->
                    InfoKeyValueRow(
                        label = "Eval Frequency",
                        value = RfFormatters.formatFreq(freq),
                        showDivider = res.srfHz != null,
                    )
                }
                res.srfHz?.let { srf ->
                    InfoKeyValueRow(
                        label = "Self-Resonance (SRF)",
                        value = RfFormatters.formatFreq(srf),
                        showDivider = res.parasiticCpF != null || res.parasiticEslH != null,
                    )
                }
                res.parasiticCpF?.let { cp ->
                    InfoKeyValueRow(
                        label = "Parasitic Cp",
                        value = RfFormatters.formatEng(cp, "F"),
                        showDivider = res.parasiticEslH != null,
                    )
                }
                res.parasiticEslH?.let { esl ->
                    InfoKeyValueRow(
                        label = "Series ESL",
                        value = RfFormatters.formatEng(esl, "H"),
                        showDivider = false,
                    )
                }
            }
        }
    }

    val markerCard: @Composable () -> Unit = {
        VnaSectionCard(title = "Marker M${state.rlcActiveMarkerId} Equivalent") {
            if (pt == null) {
                Text(
                    text = "Run a sweep and select a marker to inspect equivalent values.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                )
            } else {
                val hasExtras = pt.lsH != null || pt.csF != null || pt.rp != null || pt.xp != null
                InfoKeyValueRow(label = "Frequency", value = RfFormatters.formatFreq(pt.frequencyHz))
                InfoKeyValueRow(label = "Series R (Rs)", value = "${RfFormatters.formatFixed(pt.rs, 2)} Ω")
                InfoKeyValueRow(label = "Series X (Xs)", value = "${RfFormatters.formatSigned(pt.xs, 2)} Ω")
                InfoKeyValueRow(label = "Impedance |Z|", value = "${RfFormatters.formatFixed(pt.zMag, 2)} Ω")
                InfoKeyValueRow(
                    label = "Quality Factor (Q)",
                    value = pt.qComponent?.let { RfFormatters.formatFixed(it, 1) } ?: "—",
                    showDivider = hasExtras,
                )
                pt.lsH?.let { ls ->
                    InfoKeyValueRow(
                        label = "Series L (Ls)",
                        value = RfFormatters.formatEng(ls, "H"),
                        showDivider = pt.csF != null || pt.rp != null || pt.xp != null,
                    )
                }
                pt.csF?.let { cs ->
                    InfoKeyValueRow(
                        label = "Series C (Cs)",
                        value = RfFormatters.formatEng(cs, "F"),
                        showDivider = pt.rp != null || pt.xp != null,
                    )
                }
                pt.rp?.let { rp ->
                    InfoKeyValueRow(
                        label = "Parallel R (Rp)",
                        value = "${RfFormatters.formatFixed(rp, 1)} Ω",
                        showDivider = pt.xp != null,
                    )
                }
                pt.xp?.let { xp ->
                    InfoKeyValueRow(
                        label = "Parallel X (Xp)",
                        value = "${RfFormatters.formatSigned(xp, 1)} Ω",
                        showDivider = false,
                    )
                }
            }
        }
    }

    val resonanceCard: @Composable () -> Unit = {
        VnaSectionCard(title = "Resonance & Crystal") {
            if (res == null) {
                Text(
                    text = "Detects X=0 crossings, −3 dB BW, Q, fs and fp.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                )
            } else {
                val crossing = res.xCrossings.firstOrNull()
                InfoKeyValueRow(label = "Center Frequency", value = RfFormatters.formatFreq(res.fCenterHz))
                InfoKeyValueRow(label = "Min Return Loss", value = "${RfFormatters.formatFixed(res.minRlDb, 2)} dB")
                InfoKeyValueRow(label = "Min SWR", value = RfFormatters.formatSwr(res.minSwr))
                InfoKeyValueRow(label = "−3 dB Bandwidth", value = RfFormatters.formatFreq(res.bwHz))
                InfoKeyValueRow(
                    label = "Resonator Q",
                    value = res.qResonator?.let { RfFormatters.formatFixed(it, 1) } ?: "—",
                )
                InfoKeyValueRow(label = "Series Res. (fs)", value = RfFormatters.formatFreq(res.fSeriesHz))
                InfoKeyValueRow(
                    label = "Parallel Res. (fp)",
                    value = RfFormatters.formatFreq(res.fParallelHz),
                    showDivider = true,
                )
                InfoKeyValueRow(
                    label = "1st X = 0 Crossing",
                    value = crossing?.let { RfFormatters.formatFreq(it.frequencyHz) } ?: "None in span",
                    showDivider = crossing != null,
                )
                crossing?.let { c ->
                    InfoKeyValueRow(
                        label = "R @ X = 0",
                        value = "${RfFormatters.formatFixed(c.rOhm, 1)} Ω",
                        showDivider = false,
                    )
                }
            }
        }
    }

    Column(
        modifier = modifier.padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.rlcSweep != null && !state.rlcSweep.calibrated) {
            Surface(
                color = colors.badgeWarn.bg,
                shape = VnaBadgeShape,
                border = BorderStroke(1.dp, colors.badgeWarn.border.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Uncalibrated sweep — run S11 SOL at the test fixture plane for accurate L/C/R values.",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.badgeWarn.fg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        if (state.isZizlActive) {
            Surface(
                color = colors.badgeOk.bg,
                shape = VnaBadgeShape,
                border = BorderStroke(1.dp, colors.badgeOk.border.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(VnaBadgeShape)
                    .clickable(onClick = onNavigateZizl),
            ) {
                Text(
                    text = "ZIZL De-embedding Active (−${state.zizlLenM} m) — configure in Cal → ZIZL",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.badgeOk.fg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        if (isLandscape) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    xlcrCard()
                    resonanceCard()
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    markerCard()
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                xlcrCard()
                markerCard()
                resonanceCard()
            }
        }
    }
}

@Composable
private fun InfoKeyValueRow(
    label: String,
    value: String,
    valueColor: Color = VnaTheme.colors.textPrimary,
    showDivider: Boolean = true,
) {
    val colors = VnaTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                fontSize = 12.5.sp,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 8.dp),
            )
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showDivider) {
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.45f))
        }
    }
}

private fun formatRlcSegments(
    pt: S11Point?,
    colors: VnaColorPalette,
): List<MarkerMetricSegment> {
    if (pt == null) return listOf(MarkerMetricSegment("—"))
    val hs = RfFormatters.HALF_SPACE
    return listOf(
        MarkerMetricSegment(RfFormatters.formatFreqCompact(pt.frequencyHz)),
        MarkerMetricSegment("RL$hs${RfFormatters.formatFixed(pt.returnLossDb, 1)}dB", colors.traceRl),
        MarkerMetricSegment("R$hs${RfFormatters.formatFixed(pt.r, 1)}Ω", colors.traceR),
        MarkerMetricSegment("X$hs${RfFormatters.formatSigned(pt.x, 1)}Ω", colors.traceX),
        MarkerMetricSegment("|Z|$hs${RfFormatters.formatFixed(pt.zMag, 1)}Ω", colors.traceZMag),
    )
}

private fun buildRlcChartData(
    sweep: S11SweepResult?,
    dbScaleMode: DbScaleMode,
    ohmScaleMode: ImpedanceScaleMode,
    colors: VnaColorPalette,
): CartesianChartData? {
    if (sweep == null || sweep.samples.isEmpty()) return null
    val freqs = sweep.samples.map { it.frequencyHz }
    val includeOhmZero = ohmScaleMode != ImpedanceScaleMode.AUTO
    return CartesianChartData(
        frequenciesHz = freqs,
        series = listOf(
            ChartSeries(
                "RL",
                colors.traceRl,
                AxisSide.LEFT,
                sweep.samples.map { it.returnLossDb },
                fixedMin = dbScaleMode.minDb,
                fixedMax = dbScaleMode.maxDb,
            ),
            ChartSeries(
                "R",
                colors.traceR,
                AxisSide.RIGHT,
                sweep.samples.map { it.r },
                fixedMin = ohmScaleMode.minOhm,
                fixedMax = ohmScaleMode.maxOhm,
                softAbsMax = if (ohmScaleMode == ImpedanceScaleMode.AUTO) 2000.0 else null,
                includeZero = includeOhmZero,
            ),
            ChartSeries(
                "X",
                colors.traceX,
                AxisSide.RIGHT,
                sweep.samples.map { it.x },
                fixedMin = ohmScaleMode.minOhm,
                fixedMax = ohmScaleMode.maxOhm,
                softAbsMax = if (ohmScaleMode == ImpedanceScaleMode.AUTO) 2000.0 else null,
                includeZero = true,
            ),
            ChartSeries(
                "|Z|",
                colors.traceZMag,
                AxisSide.RIGHT,
                sweep.samples.map { it.zMag },
                fixedMin = ohmScaleMode.minOhm,
                fixedMax = ohmScaleMode.maxOhm,
                softAbsMax = if (ohmScaleMode == ImpedanceScaleMode.AUTO) 2000.0 else null,
                includeZero = includeOhmZero,
            ),
        ),
    )
}

internal fun buildRlcResonanceAnnotations(
    resonances: List<ResonancePoint>,
    sampleCount: Int,
    analysis: ComponentResonanceAnalysis?,
    showResonanceMarkers: Boolean,
    maxPoints: Int = 5,
): List<ResonanceAnnotation> {
    if (!showResonanceMarkers || sampleCount == 0) return emptyList()
    val clusterRadius = max(3, sampleCount / 25)
    val points = resonances
        .map { it.index to it.frequencyHz.toDouble() }
        .toMutableList()
    for (crossing in analysis?.xCrossings.orEmpty()) {
        val idx = crossing.index.coerceIn(0, sampleCount - 1)
        if (points.none { abs(it.first - idx) <= clusterRadius }) {
            points.add(idx to crossing.frequencyHz)
        }
    }
    return points
        .sortedBy { it.first }
        .take(maxPoints)
        .map { (idx, freqHz) ->
            ResonanceAnnotation(index = idx, label = RfFormatters.formatFreqShort(freqHz))
        }
}

private fun previewRlcInfoState(): VnaUiState = VnaUiState(
    rlcDisplayMode = RlcDisplayMode.INFO,
    zizlEnabled = true,
    zizlLenM = "3.5",
    rlcSweep = S11SweepResult(
        calibrated = true,
        tempC = 40.2,
        supplyV = 4.98,
        startHz = 1_000_000L,
        stopHz = 150_000_000L,
        samples = listOf(
            S11Point(
                frequencyHz = 10_000_000L,
                rawI = 0.0,
                rawQ = 0.0,
                rawMag = 0.0,
                rawPhaseDeg = 0.0,
                gamma = Complex(0.0, 0.0),
                u = 0.0,
                v = 0.0,
                magRaw = 0.56,
                mag = 0.56,
                returnLossDb = -5.0,
                phaseDeg = 60.0,
                swr = 3.55,
                r = 18.4,
                x = 47.2,
                zMag = 50.66,
            ),
        ),
    ),
    rlcPointAnalysis = RlcPointAnalysis(
        frequencyHz = 10_000_000L,
        rs = 18.4,
        xs = 47.2,
        zMag = 50.66,
        lsH = 751e-9,
        csF = null,
        qComponent = 2.57,
        rp = 139.5,
        xp = 54.4,
    ),
    rlcResonanceAnalysis = ComponentResonanceAnalysis(
        componentType = "Inductor",
        primaryValue = PrimaryComponentValue(
            label = "Inductance (L)",
            value = 751e-9,
            unit = "H",
            evalFreqHz = 10_000_000L,
        ),
        srfHz = 84_500_000.0,
        parasiticCpF = 4.72e-12,
        fCenterHz = 84_500_000L,
        minSwr = 1.18,
        minRlDb = -21.6,
        fLowHz = 80_200_000.0,
        fHighHz = 88_900_000.0,
        bwHz = 8_700_000.0,
        qResonator = 9.7,
        fSeriesHz = 84_500_000.0,
        fParallelHz = 91_200_000.0,
        xCrossings = listOf(
            XCrossing(frequencyHz = 84_500_000.0, index = 120, slope = "down", rOhm = 42.3),
        ),
        minAbsXFreqHz = 84_500_000L,
    ),
)

@Preview(name = "RLC Info Portrait", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun RlcInfoPortraitPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            RlcZizlScreen(
                state = previewRlcInfoState(),
                isLandscape = false,
                onUpdateParams = { _, _, _, _ -> },
                onApplyPreset = { _, _, _ -> },
                onMeasureRlc = {},
                onSelectViewMode = {},
                onSelectMarker = {},
                onMoveMarker = { _, _ -> },
                onAddMarker = {},
                onRemoveMarker = {},
            )
        }
    }
}

@Preview(name = "RLC Info Landscape", device = "spec:width=800dp,height=380dp,dpi=320")
@Composable
private fun RlcInfoLandscapePreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            RlcZizlScreen(
                state = previewRlcInfoState(),
                isLandscape = true,
                onUpdateParams = { _, _, _, _ -> },
                onApplyPreset = { _, _, _ -> },
                onMeasureRlc = {},
                onSelectViewMode = {},
                onSelectMarker = {},
                onMoveMarker = { _, _ -> },
                onAddMarker = {},
                onRemoveMarker = {},
            )
        }
    }
}

@Preview(name = "RLC Split Portrait", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun RlcSplitPortraitPreview() {
    val samples = List(161) { idx ->
        val freq = 1_000_000L + idx * 931_250L
        val mhz = freq / 1e6
        val dip1 = exp(-((mhz - 28.0) / 5.5).let { it * it })
        val dip2 = exp(-((mhz - 96.0) / 7.5).let { it * it })
        val mag = (0.86 - 0.72 * dip1 - 0.62 * dip2).coerceIn(0.05, 0.98)
        val angle = -2.0 + idx * 0.045
        val u = mag * cos(angle)
        val v = mag * sin(angle)
        val denom = ((1.0 - u) * (1.0 - u) + v * v).coerceAtLeast(1e-6)
        val r = 50.0 * ((1.0 - u * u - v * v) / denom)
        val x = 50.0 * ((2.0 * v) / denom)
        S11Point(
            frequencyHz = freq,
            rawI = 0.0,
            rawQ = 0.0,
            rawMag = 0.0,
            rawPhaseDeg = 0.0,
            gamma = Complex(u, v),
            u = u,
            v = v,
            magRaw = mag,
            mag = mag,
            returnLossDb = 20.0 * log10(mag),
            phaseDeg = Math.toDegrees(angle),
            swr = (1.0 + mag) / (1.0 - mag),
            r = r,
            x = x,
            zMag = hypot(r, x),
        )
    }
    val baseAnalysis = previewRlcInfoState().rlcResonanceAnalysis!!.copy(
        xCrossings = listOf(
            XCrossing(frequencyHz = 128_000_000.0, index = 136, slope = "down", rOhm = 680.0),
        ),
    )
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            RlcZizlScreen(
                state = previewRlcInfoState().copy(
                    rlcDisplayMode = RlcDisplayMode.SPLIT,
                    rlcSweep = S11SweepResult(
                        calibrated = true,
                        tempC = 48.2,
                        supplyV = 4.98,
                        startHz = samples.first().frequencyHz,
                        stopHz = samples.last().frequencyHz,
                        samples = samples,
                    ),
                    rlcResonanceAnalysis = baseAnalysis,
                    rlcMarkers = mapOf(1 to 29),
                    showResonanceMarkers = true,
                ),
                isLandscape = false,
                onUpdateParams = { _, _, _, _ -> },
                onApplyPreset = { _, _, _ -> },
                onMeasureRlc = {},
                onSelectViewMode = {},
                onSelectMarker = {},
                onMoveMarker = { _, _ -> },
                onAddMarker = {},
                onRemoveMarker = {},
            )
        }
    }
}

