package com.minivna.tiny.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minivna.tiny.dsp.CableAnalysisResult
import com.minivna.tiny.dsp.S11SweepResult
import com.minivna.tiny.format.RfFormatters
import com.minivna.tiny.ui.charts.AxisSide
import com.minivna.tiny.ui.charts.CartesianChart
import com.minivna.tiny.ui.charts.CartesianChartData
import com.minivna.tiny.ui.charts.ChartSeries
import com.minivna.tiny.ui.components.BadgeTone
import com.minivna.tiny.ui.components.CollapsibleExpertSection
import com.minivna.tiny.ui.components.CompactCheckboxRow
import com.minivna.tiny.ui.components.CompactIconActionButton
import com.minivna.tiny.ui.components.CompactNumericField
import com.minivna.tiny.ui.components.PresetDropdownButton
import com.minivna.tiny.ui.components.StatusBadge
import com.minivna.tiny.ui.components.VnaConfigDialog
import com.minivna.tiny.ui.theme.VnaColorPalette
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.CableMeasureMode
import com.minivna.tiny.viewmodel.VnaUiState
import kotlin.math.abs
import kotlin.math.roundToLong

internal data class CoaxVfPreset(
    val shortName: String,
    val label: String,
    val vf: String,
)

internal val COAX_VF_PRESETS = listOf(
    CoaxVfPreset("RG-58 / PE (0.66)", "RG-58 / RG-213 / RG-174 / RG-8/U Solid PE (0.66)", "0.66"),
    CoaxVfPreset("RG-316 / PTFE (0.70)", "RG-316 / RG-142 / RG-400 PTFE (0.70)", "0.70"),
    CoaxVfPreset("RG-8X Foam (0.78)", "RG-8X / Mini-8 Foam PE (0.78)", "0.78"),
    CoaxVfPreset("H-155 (0.80)", "H-155 / Belden H155 (0.80)", "0.80"),
    CoaxVfPreset("Ultraflex 7/10 (0.83)", "M&P Ultraflex 7 / Ultraflex 10 (0.83)", "0.83"),
    CoaxVfPreset("LMR-240 (0.84)", "LMR-240 / H-2000 Flex (0.84)", "0.84"),
    CoaxVfPreset("LMR-400 / Aircell 7 (0.85)", "LMR-400 / Aircell 7 / Ecoflex 10 / M&P Airborne 5 (0.85)", "0.85"),
    CoaxVfPreset("Hyperflex 5/10 (0.87)", "M&P Hyperflex 5 / Hyperflex 10 / Airborne 10 (0.87)", "0.87"),
    CoaxVfPreset("Heliax LDF4-50A (0.88)", "Heliax LDF4-50A (0.88)", "0.88"),
)

internal fun findMatchingCoaxVfPreset(vfText: String): CoaxVfPreset? {
    val vf = RfFormatters.parseDecimalOrNull(vfText) ?: return null
    return COAX_VF_PRESETS.firstOrNull { preset ->
        abs(vf - preset.vf.toDouble()) < 1e-4
    }
}

private enum class CableViewTab(val label: String) {
    PHASE("Phase"),
    LOSS("Loss"),
    TABLE("Table"),
}

@Composable
fun CableScreen(
    state: VnaUiState,
    onUpdateParams: (
        startMhz: String?,
        stopMhz: String?,
        steps: String?,
        mode: CableMeasureMode?,
        vf: String?,
        knownLenM: String?,
        smoothLoss: Boolean?,
    ) -> Unit,
    onMeasureCable: () -> Unit,
    modifier: Modifier = Modifier,
    onStopSweep: () -> Unit = {},
) {
    val colors = VnaTheme.colors
    val sweep = state.cableSweep
    val result = state.cableResult
    var viewTab by rememberSaveable { mutableStateOf(CableViewTab.PHASE) }
    var showConfigDialog by remember { mutableStateOf(false) }

    val phaseChartData = remember(sweep, result, colors) { buildCablePhaseChartData(sweep, result, colors) }
    val lossChartData = remember(result, colors) { buildCableLossChartData(result, colors) }

    Column(modifier = modifier.fillMaxSize()) {
        // Compact control bar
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
                CompactIconActionButton(
                    icon = Icons.Rounded.PlayArrow,
                    contentDescription = "Measure Cable",
                    enabled = !state.isScanning && state.continuousMode == null,
                    containerColor = colors.primaryAccent,
                    contentColor = colors.onPrimaryAccent,
                    onClick = onMeasureCable,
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

                // Mode switch (Len vs VF)
                Surface(
                    color = colors.surfaceVariant,
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, colors.surfaceBorder),
                ) {
                    Row(modifier = Modifier.padding(2.dp)) {
                        listOf(
                            CableMeasureMode.LENGTH to "Len",
                            CableMeasureMode.VELOCITY_FACTOR to "VF",
                        ).forEach { (m, label) ->
                            val selected = state.cableMode == m
                            Surface(
                                color = if (selected) colors.primaryAccent else Color.Transparent,
                                shape = RoundedCornerShape(5.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .clickable { onUpdateParams(null, null, null, m, null, null, null) },
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) colors.onPrimaryAccent else colors.textMuted,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }

                // Config pill
                val paramSummary = if (state.cableMode == CableMeasureMode.LENGTH) {
                    val matched = findMatchingCoaxVfPreset(state.cableVf)
                    if (matched != null) {
                        "${state.cableStartMhz}–${state.cableStopMhz}M · ${matched.shortName}"
                    } else {
                        "${state.cableStartMhz}–${state.cableStopMhz}M · VF=${state.cableVf}"
                    }
                } else {
                    "${state.cableStartMhz}–${state.cableStopMhz}M · L=${state.cableKnownLenM}m"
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
                            contentDescription = "Cable Config",
                            tint = colors.primaryAccent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = paramSummary,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // View tabs
                Surface(
                    color = colors.surfaceVariant,
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, colors.surfaceBorder),
                ) {
                    Row(modifier = Modifier.padding(2.dp)) {
                        CableViewTab.entries.forEach { tab ->
                            val selected = viewTab == tab
                            Surface(
                                color = if (selected) colors.primaryAccent else Color.Transparent,
                                shape = RoundedCornerShape(5.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .clickable { viewTab = tab },
                            ) {
                                Text(
                                    text = tab.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) colors.onPrimaryAccent else colors.textMuted,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }

            // 4-tile KPI strip
            val lenText = result?.lengthM?.let { "${RfFormatters.formatFixed(it, 2)} m" } ?: "—"
            val vfText = result?.computedVf?.let { "${RfFormatters.formatFixed(it, 3)} meas" }
                ?: (RfFormatters.parseDecimalOrNull(state.cableVf)?.let { RfFormatters.formatFixed(it, 2) } ?: "—")
            val dfText = RfFormatters.formatFreqShort(result?.deltaFHz)
            val crossText = (result?.crossings?.size ?: 0).toString()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CompactKpiTile("Length", lenText, Modifier.weight(1.3f))
                CompactKpiTile("VF", vfText, Modifier.weight(0.9f))
                CompactKpiTile("λ/2 Δf", dfText, Modifier.weight(1f))
                CompactKpiTile("Crossings", crossText, Modifier.weight(0.75f))
            }
        }

        HorizontalDivider(color = colors.surfaceBorder)

        // Full-width chart or bounded crossings table
        when (viewTab) {
            CableViewTab.PHASE -> CartesianChart(
                data = phaseChartData,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )

            CableViewTab.LOSS -> CartesianChart(
                data = lossChartData,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )

            CableViewTab.TABLE -> {
                val crossings = result?.crossings.orEmpty()
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(colors.surface)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    if (crossings.isEmpty()) {
                        Text(
                            text = "Connect open or shorted coax to TX port and tap Measure (▶).",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textMuted,
                        )
                    } else {
                        Row(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                            Text("#", Modifier.weight(0.5f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Text("Frequency", Modifier.weight(1.6f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Text("RL (dB)", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Text("1-Way (dB)", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                        HorizontalDivider(color = colors.surfaceBorder)
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        ) {
                            itemsIndexed(crossings) { idx, c ->
                                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                    Text("${idx + 1}", Modifier.weight(0.5f), style = MaterialTheme.typography.labelSmall)
                                    Text(RfFormatters.formatFreq(c.frequencyHz), Modifier.weight(1.6f), style = MaterialTheme.typography.labelSmall)
                                    Text(RfFormatters.formatFixed(c.returnLossDb, 2), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                                    Text(
                                        RfFormatters.formatFixed(c.oneWayLossDb, 3),
                                        Modifier.weight(1f),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.secondaryAccent,
                                    )
                                }
                                HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.4f))
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = colors.surfaceBorder)
        val cableCalWarn = sweep?.calibrated == true && state.thermalStatus.s11CalTempWarning
        val cableHintText = when {
            sweep == null -> "Leave far end OPEN or SHORTED · Calibrate S11 at cable port"
            cableCalWarn -> "S11 cal temperature drift — re-calibrate for best accuracy"
            sweep.calibrated -> "SOL calibrated · Far end must be OPEN or SHORTED"
            else -> "Uncalibrated — internal VNA delay biases length upward"
        }
        val cableHintColor = when {
            cableCalWarn -> colors.errorRed
            sweep != null && !sweep.calibrated -> colors.badgeWarn.fg
            else -> colors.textMuted
        }
        val cableBadgeText = when {
            cableCalWarn -> "SOL ΔT!"
            sweep?.calibrated == true -> "SOL"
            else -> "Uncal"
        }
        val cableBadgeTone = when {
            cableCalWarn -> BadgeTone.ERR
            sweep?.calibrated == true -> BadgeTone.OK
            else -> BadgeTone.WARN
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = cableHintText,
                fontSize = 11.5.sp,
                color = cableHintColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            StatusBadge(text = cableBadgeText, tone = cableBadgeTone)
        }
    }

    if (showConfigDialog) {
        CableConfigDialog(
            state = state,
            onDismiss = { showConfigDialog = false },
            onApply = { start, stop, steps, vf, len, smooth ->
                onUpdateParams(start, stop, steps, null, vf, len, smooth)
            },
        )
    }
}

@Composable
private fun CompactKpiTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    Surface(
        modifier = modifier,
        color = colors.surfaceVariant,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, colors.surfaceBorder),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
        ) {
            Text(label, fontSize = 11.sp, color = colors.textMuted, maxLines = 1)
            Text(
                value,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CableConfigDialog(
    state: VnaUiState,
    onDismiss: () -> Unit,
    onApply: (start: String, stop: String, steps: String, vf: String, knownLen: String, smooth: Boolean) -> Unit,
) {
    var editStart by remember(state.cableStartMhz) { mutableStateOf(state.cableStartMhz) }
    var editStop by remember(state.cableStopMhz) { mutableStateOf(state.cableStopMhz) }
    var editSteps by remember(state.cableSteps) { mutableStateOf(state.cableSteps) }
    var editVf by remember(state.cableVf) { mutableStateOf(state.cableVf) }
    var editLen by remember(state.cableKnownLenM) { mutableStateOf(state.cableKnownLenM) }
    var editSmooth by remember(state.cableSmoothLoss) { mutableStateOf(state.cableSmoothLoss) }
    var expertExpanded by remember { mutableStateOf(false) }

    VnaConfigDialog(
        title = "Cable Sweep Setup",
        onDismiss = onDismiss,
        confirmLabel = "Apply",
        onConfirm = {
            onApply(editStart, editStop, editSteps, editVf, editLen, editSmooth)
            onDismiss()
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompactNumericField("Start (MHz)", editStart, { editStart = it }, Modifier.weight(1f))
            CompactNumericField("Stop (MHz)", editStop, { editStop = it }, Modifier.weight(1f))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompactNumericField("Steps", editSteps, { editSteps = it }, Modifier.weight(1f), decimal = false)
            if (state.cableMode == CableMeasureMode.LENGTH) {
                CompactNumericField("Velocity Factor", editVf, { editVf = it }, Modifier.weight(1f))
            } else {
                CompactNumericField("Known Len (m)", editLen, { editLen = it }, Modifier.weight(1f))
            }
        }
        if (state.cableMode == CableMeasureMode.LENGTH) {
            val matchedPreset = remember(editVf) { findMatchingCoaxVfPreset(editVf) }
            PresetDropdownButton(
                label = matchedPreset?.let { "Coax: ${it.shortName}" } ?: "Coax Preset: Custom",
                options = COAX_VF_PRESETS.map { it.label to it.vf },
                onSelect = { editVf = it },
                selectedValue = matchedPreset?.vf,
                fillButtonWidth = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        CollapsibleExpertSection(
            title = "Expert settings",
            summary = if (editSmooth) "4-pt smooth ON" else "Smooth OFF",
            expanded = expertExpanded,
            onToggle = { expertExpanded = !expertExpanded },
        ) {
            CompactCheckboxRow(
                checked = editSmooth,
                onCheckedChange = { editSmooth = it },
                label = "4-pt Loss Smoothing",
            )
        }
    }
}

private fun buildCablePhaseChartData(
    sweep: S11SweepResult?,
    result: CableAnalysisResult?,
    colors: VnaColorPalette,
): CartesianChartData? {
    if (sweep == null || sweep.samples.isEmpty()) return null
    val freqs = sweep.samples.map { it.frequencyHz }
    val highlights = result?.crossings?.map { it.frequencyHz }.orEmpty()
    return CartesianChartData(
        frequenciesHz = freqs,
        series = listOf(
            ChartSeries("RL", colors.traceRl, AxisSide.LEFT, sweep.samples.map { it.returnLossDb }),
            ChartSeries(
                "Phase",
                colors.tracePhase,
                AxisSide.RIGHT,
                sweep.samples.map { it.phaseDeg },
                fixedMin = -180.0,
                fixedMax = 180.0,
            ),
        ),
        highlightsHz = highlights,
    )
}

private fun buildCableLossChartData(
    result: CableAnalysisResult?,
    colors: VnaColorPalette,
): CartesianChartData? {
    val crossings = result?.crossings
    if (crossings.isNullOrEmpty()) return null
    return CartesianChartData(
        frequenciesHz = crossings.map { it.frequencyHz.roundToLong() },
        series = listOf(
            ChartSeries(
                "1-Way Loss",
                colors.traceZMag,
                AxisSide.LEFT,
                crossings.map { it.oneWayLossDb },
                fixedMin = 0.0,
            ),
        ),
        emptyMessage = "No 0° crossings found",
    )
}
