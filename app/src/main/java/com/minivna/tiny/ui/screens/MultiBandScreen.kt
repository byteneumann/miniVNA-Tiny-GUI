package com.minivna.tiny.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import com.minivna.tiny.ui.components.BadgeTone
import com.minivna.tiny.ui.components.CompactNumericField
import com.minivna.tiny.ui.components.StatusBadge
import com.minivna.tiny.ui.components.VnaConfigDialog
import com.minivna.tiny.ui.theme.VnaButtonShape
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.AmateurBandDef
import com.minivna.tiny.viewmodel.AmateurBands
import com.minivna.tiny.viewmodel.MultiBandEntryResult
import com.minivna.tiny.viewmodel.MultiBandStatus
import com.minivna.tiny.viewmodel.VnaUiState
import com.minivna.tiny.viewmodel.formatMultiBandHeadline
import com.minivna.tiny.viewmodel.formatMultiBandSubline
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin

@Composable
fun MultiBandScreen(
    state: VnaUiState,
    isLandscape: Boolean,
    onRunMultiBand: () -> Unit,
    onStopSweep: () -> Unit,
    onToggleBand: (String) -> Unit,
    onApplyPresetGroup: (Set<String>) -> Unit,
    onUpdateConfig: (steps: String?, okThreshold: String?) -> Unit,
    onOpenBandDetail: (AmateurBandDef) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    var showConfigDialog by remember { mutableStateOf(false) }

    val selectedBands = remember(state.multiBandSelectedIds) {
        AmateurBands.ALL.filter { it.id in state.multiBandSelectedIds }
    }
    val measuredEntries = remember(selectedBands, state.multiBandResults) {
        selectedBands.mapNotNull { state.multiBandResults[it.id] }
    }
    val okCount = measuredEntries.count { it.status == MultiBandStatus.OK }
    val partialCount = measuredEntries.count { it.status == MultiBandStatus.PARTIAL }
    val highCount = measuredEntries.count { it.status == MultiBandStatus.HIGH }
    val calWarn = state.s11Cal != null && state.thermalStatus.s11CalTempWarning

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
                val canStart = !state.isScanning && state.continuousMode == null && !state.isMultiBandRunning
                val canStop = state.isMultiBandRunning || state.isScanning
                CompactIconActionButton(
                    icon = Icons.Rounded.PlayArrow,
                    contentDescription = "Run Multi-Band Sweep",
                    enabled = canStart && selectedBands.isNotEmpty(),
                    containerColor = colors.primaryAccent,
                    contentColor = colors.onPrimaryAccent,
                    onClick = onRunMultiBand,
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
                            contentDescription = "Multi-Band Setup",
                            tint = colors.primaryAccent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "${selectedBands.size} bands · ≤${state.multiBandOkThreshold} · ${state.multiBandSteps}p",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                StatusBadge(
                    text = when {
                        state.s11Cal != null && state.isZizlActive && calWarn -> "SOL+ZIZL ΔT!"
                        state.s11Cal != null && state.isZizlActive -> "SOL+ZIZL"
                        state.s11Cal != null && calWarn -> "SOL ΔT!"
                        state.s11Cal != null -> "SOL"
                        state.isZizlActive -> "Uncal+ZIZL"
                        else -> "Uncal"
                    },
                    tone = when {
                        calWarn -> BadgeTone.ERR
                        state.s11Cal != null -> BadgeTone.OK
                        else -> BadgeTone.WARN
                    },
                )
            }

            val summaryText = when {
                state.isMultiBandRunning -> {
                    val activeBand = state.multiBandScanningBandId ?: ""
                    "Scanning $activeBand… (${measuredEntries.size}/${selectedBands.size} done)"
                }
                measuredEntries.isNotEmpty() -> {
                    "$okCount OK · $partialCount partial · $highCount high — tap a band to inspect"
                }
                else -> "Tap Play to measure selected bands (tap any band to inspect in Antenna Check)"
            }
            Text(
                text = summaryText,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 3.dp),
            )
        }

        HorizontalDivider(color = colors.surfaceBorder)

        if (selectedBands.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "No bands selected",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = "Tap the setup bar above to pick amateur bands.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (isLandscape) 4 else 2),
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                items(selectedBands, key = { it.id }) { band ->
                    val entry = state.multiBandResults[band.id]
                    val isScanning = state.multiBandScanningBandId == band.id && state.isMultiBandRunning
                    MultiBandCard(
                        band = band,
                        result = entry,
                        isScanning = isScanning,
                        onClick = { onOpenBandDetail(band) },
                    )
                }
            }
        }
    }

    if (showConfigDialog) {
        MultiBandConfigDialog(
            selectedIds = state.multiBandSelectedIds,
            steps = state.multiBandSteps,
            okThreshold = state.multiBandOkThreshold,
            onToggleBand = onToggleBand,
            onApplyPresetGroup = onApplyPresetGroup,
            onApply = { steps, ok ->
                onUpdateConfig(steps, ok)
                showConfigDialog = false
            },
            onDismiss = { showConfigDialog = false },
        )
    }
}

@Composable
private fun MultiBandCard(
    band: AmateurBandDef,
    result: MultiBandEntryResult?,
    isScanning: Boolean,
    onClick: () -> Unit,
) {
    val colors = VnaTheme.colors
    val (headline, status) = formatMultiBandHeadline(result, isScanning)
    val subline = if (isScanning) "scanning" else formatMultiBandSubline(result)

    val (cardBg, cardBorder, headlineColor) = when (status) {
        MultiBandStatus.OK -> Triple(colors.badgeOk.bg, colors.badgeOk.border, colors.badgeOk.fg)
        MultiBandStatus.PARTIAL -> Triple(colors.badgeWarn.bg, colors.badgeWarn.border, colors.badgeWarn.fg)
        MultiBandStatus.HIGH -> Triple(colors.badgeErr.bg, colors.badgeErr.border, colors.badgeErr.fg)
        MultiBandStatus.SCANNING -> Triple(colors.primaryAccent.copy(alpha = 0.14f), colors.primaryAccent, colors.primaryAccent)
        MultiBandStatus.PENDING -> Triple(colors.surface, colors.surfaceBorder, colors.textMuted)
    }

    Surface(
        color = cardBg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(if (isScanning) 1.5.dp else 1.dp, cardBorder.copy(alpha = if (isScanning) 1f else 0.72f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = band.label,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                )
                Text(
                    text = band.spanCompactText,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = headline,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = headlineColor,
                    maxLines = 1,
                )
                if (subline.isNotEmpty()) {
                    Text(
                        text = subline,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MultiBandConfigDialog(
    selectedIds: Set<String>,
    steps: String,
    okThreshold: String,
    onToggleBand: (String) -> Unit,
    onApplyPresetGroup: (Set<String>) -> Unit,
    onApply: (steps: String, okThreshold: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = VnaTheme.colors
    var editSteps by remember(steps) { mutableStateOf(steps) }
    var editOk by remember(okThreshold) { mutableStateOf(okThreshold) }

    VnaConfigDialog(
        title = "Multi-Band Setup",
        onDismiss = onDismiss,
        confirmLabel = "Apply",
        onConfirm = { onApply(editSteps, editOk) },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                "HF" to AmateurBands.HF_BAND_IDS,
                "HF Core" to AmateurBands.HF_CORE_BAND_IDS,
                "VHF/UHF" to AmateurBands.VHF_UHF_BAND_IDS,
                "All" to AmateurBands.ALL.map { it.id }.toSet(),
            ).forEach { (label, group) ->
                OutlinedButton(
                    onClick = { onApplyPresetGroup(group) },
                    shape = VnaButtonShape,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp),
                ) {
                    Text(label, fontSize = 11.5.sp, maxLines = 1)
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            AmateurBands.ALL.forEach { band ->
                val selected = band.id in selectedIds
                Surface(
                    color = if (selected) colors.primaryAccent else colors.surfaceVariant,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, if (selected) colors.primaryAccent else colors.surfaceBorder),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onToggleBand(band.id) },
                ) {
                    Text(
                        text = band.label,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) colors.onPrimaryAccent else colors.textPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompactNumericField(
                label = "OK SWR Limit",
                value = editOk,
                onValueChange = { editOk = it },
                decimal = true,
                modifier = Modifier.weight(1f),
            )
            CompactNumericField(
                label = "Points / Band",
                value = editSteps,
                onValueChange = { editSteps = it },
                decimal = false,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun makePreviewBandResult(
    bandId: String,
    centerMhz: Double,
    minMag: Double,
    edgeMag: Double,
    okLimit: Double = 2.0,
): MultiBandEntryResult {
    val band = AmateurBands.findById(bandId)!!
    val samples = (0..20).map { i ->
        val f = band.startHz + (band.stopHz - band.startHz) * i / 20L
        val fMhz = f / 1e6
        val halfSpan = ((band.stopMhz - band.startMhz) / 2.0).coerceAtLeast(0.01)
        val dip = exp(-((fMhz - centerMhz) / (halfSpan * 0.55)) * ((fMhz - centerMhz) / (halfSpan * 0.55)))
        val mag = (edgeMag - (edgeMag - minMag) * dip).coerceIn(0.03, 0.94)
        val u = mag * cos(0.3 * i)
        val v = mag * sin(0.3 * i)
        val swr = (1.0 + mag) / (1.0 - mag)
        val rl = 20.0 * log10(mag)
        val r = 50.0 * ((1.0 - u * u - v * v) / ((1.0 - u) * (1.0 - u) + v * v))
        val x = 50.0 * ((2.0 * v) / ((1.0 - u) * (1.0 - u) + v * v))
        S11Point(f, u, v, mag, 0.0, Complex(u, v), u, v, mag, mag, rl, 0.0, swr, r, x, hypot(r, x))
    }
    val sweep = S11SweepResult(true, 42.0, 5.0, band.startHz, band.stopHz, samples)
    val analysis = TinyDsp.analyzeAntennaCheck(samples, okLimit)!!
    return MultiBandEntryResult(band, sweep, analysis, okLimit)
}

private fun buildPreviewMultiBandState(): VnaUiState = VnaUiState(
    multiBandSelectedIds = AmateurBands.DEFAULT_MULTIBAND_IDS,
    multiBandSteps = "51",
    multiBandOkThreshold = "2.0",
    multiBandResults = mapOf(
        "80m" to makePreviewBandResult("80m", 3.65, 0.65, 0.85),
        "40m" to makePreviewBandResult("40m", 7.10, 0.08, 0.25),
        "30m" to makePreviewBandResult("30m", 10.125, 0.72, 0.82),
        "20m" to makePreviewBandResult("20m", 14.175, 0.06, 0.28),
        "17m" to makePreviewBandResult("17m", 18.12, 0.68, 0.76),
        "15m" to makePreviewBandResult("15m", 21.22, 0.14, 0.45),
        "10m" to makePreviewBandResult("10m", 28.85, 0.18, 0.52),
    ),
    multiBandScanningBandId = "12m",
    isMultiBandRunning = true,
)

@Preview(name = "Multi-Band Portrait (Dark)", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun MultiBandPortraitDarkPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            MultiBandScreen(
                state = buildPreviewMultiBandState(),
                isLandscape = false,
                onRunMultiBand = {},
                onStopSweep = {},
                onToggleBand = {},
                onApplyPresetGroup = {},
                onUpdateConfig = { _, _ -> },
                onOpenBandDetail = {},
            )
        }
    }
}

@Preview(name = "Multi-Band Landscape (Dark)", device = "spec:width=840dp,height=390dp,dpi=320", showSystemUi = true)
@Composable
private fun MultiBandLandscapeDarkPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            MultiBandScreen(
                state = buildPreviewMultiBandState().copy(isMultiBandRunning = false, multiBandScanningBandId = null),
                isLandscape = true,
                onRunMultiBand = {},
                onStopSweep = {},
                onToggleBand = {},
                onApplyPresetGroup = {},
                onUpdateConfig = { _, _ -> },
                onOpenBandDetail = {},
            )
        }
    }
}
