package com.minivna.tiny.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.minivna.tiny.dsp.CalBlockDef
import com.minivna.tiny.dsp.CalScopeMode
import com.minivna.tiny.dsp.CalibrationBlocks
import com.minivna.tiny.dsp.DspConfig
import com.minivna.tiny.dsp.FilterMode
import com.minivna.tiny.dsp.TransmissionLineZizl
import com.minivna.tiny.protocol.RawSample
import com.minivna.tiny.protocol.RawScanBlock
import com.minivna.tiny.protocol.ScanMode
import com.minivna.tiny.storage.RawCalSet
import com.minivna.tiny.storage.S11BlockRawCal
import com.minivna.tiny.storage.S21BlockRawCal
import com.minivna.tiny.ui.components.BadgeTone
import com.minivna.tiny.ui.components.CollapsibleExpertSection
import com.minivna.tiny.ui.components.CompactCheckboxRow
import com.minivna.tiny.ui.components.CompactNumericField
import com.minivna.tiny.ui.components.PresetDropdownButton
import com.minivna.tiny.ui.components.StatusBadge
import com.minivna.tiny.ui.components.SweepConfigDialog
import com.minivna.tiny.ui.components.VnaConfigDialog
import com.minivna.tiny.ui.components.VnaSectionCard
import com.minivna.tiny.ui.format.RfFormatters
import com.minivna.tiny.ui.theme.VnaButtonShape
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.ThermalStability
import com.minivna.tiny.viewmodel.ThermalState
import com.minivna.tiny.viewmodel.ThermalStatus
import com.minivna.tiny.viewmodel.VnaBandPresets
import com.minivna.tiny.viewmodel.VnaUiState

enum class CalSubTab(val label: String) {
    S11_SOL("S11 SOL"),
    S21_THRU("S21 Thru"),
    DSP_IQ("DSP / IQ"),
    ZIZL("ZIZL"),
}

@Composable
fun CalibrationScreen(
    state: VnaUiState,
    isLandscape: Boolean,
    zizlPreviewText: String,
    onSetS11ScopeMode: (CalScopeMode) -> Unit,
    onToggleS11Block: (String) -> Unit,
    onClearS11SelectedBlocks: () -> Unit,
    onUpdateS11CalParams: (String?, String?, String?, String?) -> Unit,
    onMatchS11Tab: () -> Unit,
    onCaptureS11Standard: (String) -> Unit,
    onApplyS11Cal: () -> Unit,
    onClearS11Cal: () -> Unit,
    onSetS21ScopeMode: (CalScopeMode) -> Unit,
    onToggleS21Block: (String) -> Unit,
    onClearS21SelectedBlocks: () -> Unit,
    onUpdateS21CalParams: (String?, String?, String?, String?) -> Unit,
    onMatchS21Tab: () -> Unit,
    onCaptureS21Standard: (String) -> Unit,
    onApplyS21Cal: () -> Unit,
    onClearS21Cal: () -> Unit,
    onStopSweep: () -> Unit,
    onUpdateDspConfig: ((DspConfig) -> DspConfig) -> Unit,
    onSetFilterMode: (FilterMode) -> Unit,
    onRunIqAutoCal: () -> Unit,
    onResetDspDefaults: () -> Unit,
    onUpdateZizl: (
        enabled: Boolean?,
        presetId: String?,
        lenM: String?,
        z0Hf: String?,
        vfHf: String?,
        k0: String?,
        k1: String?,
        k2: String?,
    ) -> Unit,
    onExportCalJson: () -> Unit,
    onImportCalJson: () -> Unit,
    modifier: Modifier = Modifier,
    initialSubTab: CalSubTab = CalSubTab.S11_SOL,
    onDiscardUnappliedS11Cal: () -> Unit = {},
    onDiscardUnappliedS21Cal: () -> Unit = {},
) {
    val colors = VnaTheme.colors
    var subTab by rememberSaveable { mutableStateOf(initialSubTab) }
    var showS11Config by remember { mutableStateOf(false) }
    var showS21Config by remember { mutableStateOf(false) }
    var pendingClearAction by remember { mutableStateOf<CalClearAction?>(null) }

    val subTabSelector: @Composable (Modifier) -> Unit = { selectorMod ->
        Surface(
            color = colors.surfaceVariant,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, colors.surfaceBorder),
            modifier = selectorMod,
        ) {
            Row(
                modifier = Modifier.padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CalSubTab.entries.forEach { tab ->
                    val selected = subTab == tab
                    Surface(
                        color = if (selected) colors.primaryAccent else Color.Transparent,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { subTab = tab },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 3.dp),
                        ) {
                            Text(
                                text = tab.label,
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) colors.onPrimaryAccent else colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (tab == CalSubTab.ZIZL && state.isZizlActive) {
                                Box(
                                    modifier = Modifier
                                        .padding(start = 4.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (selected) colors.onPrimaryAccent else colors.secondaryAccent,
                                        ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                subTabSelector(Modifier.weight(1f))
                OutlinedButton(
                    onClick = onImportCalJson,
                    shape = VnaButtonShape,
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("Import", fontSize = 12.sp, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onExportCalJson,
                    shape = VnaButtonShape,
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("Export", fontSize = 12.sp, maxLines = 1)
                }
            }
        } else {
            subTabSelector(Modifier.fillMaxWidth())
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onImportCalJson,
                    shape = VnaButtonShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp),
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("Import JSON", fontSize = 12.sp, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onExportCalJson,
                    shape = VnaButtonShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp),
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("Export JSON", fontSize = 12.sp, maxLines = 1)
                }
            }
        }

        when (subTab) {
            CalSubTab.S11_SOL -> S11CalContent(
                state = state,
                isLandscape = isLandscape,
                onSetScopeMode = onSetS11ScopeMode,
                onToggleBlock = onToggleS11Block,
                onOpenConfig = { showS11Config = true },
                onApplyPreset = { start, stop, steps -> onUpdateS11CalParams(start, stop, steps, null) },
                onMatchS11Tab = onMatchS11Tab,
                onCaptureS11Standard = onCaptureS11Standard,
                onStopSweep = onStopSweep,
                onApplyS11Cal = onApplyS11Cal,
                onClearSelectedBlocks = {
                    val defs = CalibrationBlocks.orderedSelected(state.calS11SelectedBlockIds)
                    pendingClearAction = CalClearAction.S11Selected(
                        count = defs.size,
                        summary = defs.joinToString(", ") { it.label },
                    )
                },
                onClearS11Cal = { pendingClearAction = CalClearAction.S11All },
                modifier = Modifier.weight(1f),
            )

            CalSubTab.S21_THRU -> S21CalContent(
                state = state,
                isLandscape = isLandscape,
                onSetScopeMode = onSetS21ScopeMode,
                onToggleBlock = onToggleS21Block,
                onOpenConfig = { showS21Config = true },
                onApplyPreset = { start, stop, steps -> onUpdateS21CalParams(start, stop, steps, null) },
                onMatchS21Tab = onMatchS21Tab,
                onCaptureS21Standard = onCaptureS21Standard,
                onStopSweep = onStopSweep,
                onApplyS21Cal = onApplyS21Cal,
                onClearSelectedBlocks = {
                    val defs = CalibrationBlocks.orderedSelected(state.calS21SelectedBlockIds)
                    pendingClearAction = CalClearAction.S21Selected(
                        count = defs.size,
                        summary = defs.joinToString(", ") { it.label },
                    )
                },
                onClearS21Cal = { pendingClearAction = CalClearAction.S21All },
                modifier = Modifier.weight(1f),
            )

            CalSubTab.DSP_IQ -> DspIqContent(
                state = state,
                isLandscape = isLandscape,
                onUpdateDspConfig = onUpdateDspConfig,
                onSetFilterMode = onSetFilterMode,
                onRunIqAutoCal = onRunIqAutoCal,
                onResetDspDefaults = onResetDspDefaults,
                modifier = Modifier.weight(1f),
            )

            CalSubTab.ZIZL -> ZizlCalContent(
                state = state,
                isLandscape = isLandscape,
                zizlPreviewText = zizlPreviewText,
                onUpdateZizl = onUpdateZizl,
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (showS11Config) {
        if (state.rawCal.s11Mode == CalScopeMode.BLOCKS) {
            BlockCalConfigDialog(
                title = "S11 Block Parameters",
                steps = state.calS11Steps,
                overscans = state.calS11Overscans,
                onDismiss = { showS11Config = false },
                onApply = { n, o -> onUpdateS11CalParams(null, null, n, o) },
            )
        } else {
            SweepConfigDialog(
                title = "S11 Calibration Range",
                startMhz = state.calS11StartMhz,
                stopMhz = state.calS11StopMhz,
                steps = state.calS11Steps,
                overscans = state.calS11Overscans,
                isCalibration = true,
                onDismiss = { showS11Config = false },
                onApply = { s, e, n, o -> onUpdateS11CalParams(s, e, n, o) },
            )
        }
    }

    if (showS21Config) {
        if (state.rawCal.s21Mode == CalScopeMode.BLOCKS) {
            BlockCalConfigDialog(
                title = "S21 Block Parameters",
                steps = state.calS21Steps,
                overscans = state.calS21Overscans,
                onDismiss = { showS21Config = false },
                onApply = { n, o -> onUpdateS21CalParams(null, null, n, o) },
            )
        } else {
            SweepConfigDialog(
                title = "S21 Calibration Range",
                startMhz = state.calS21StartMhz,
                stopMhz = state.calS21StopMhz,
                steps = state.calS21Steps,
                overscans = state.calS21Overscans,
                isCalibration = true,
                onDismiss = { showS21Config = false },
                onApply = { s, e, n, o -> onUpdateS21CalParams(s, e, n, o) },
            )
        }
    }

    pendingClearAction?.let { action ->
        CalClearConfirmDialog(
            action = action,
            state = state,
            isLandscape = isLandscape,
            onDismiss = { pendingClearAction = null },
            onDiscardUnappliedS11 = {
                pendingClearAction = null
                onDiscardUnappliedS11Cal()
            },
            onDiscardUnappliedS21 = {
                pendingClearAction = null
                onDiscardUnappliedS21Cal()
            },
            onConfirmDelete = {
                pendingClearAction = null
                when (action) {
                    CalClearAction.S11All -> onClearS11Cal()
                    is CalClearAction.S11Selected -> onClearS11SelectedBlocks()
                    CalClearAction.S21All -> onClearS21Cal()
                    is CalClearAction.S21Selected -> onClearS21SelectedBlocks()
                }
            },
        )
    }
}

private sealed interface CalClearAction {
    data object S11All : CalClearAction
    data class S11Selected(val count: Int, val summary: String) : CalClearAction
    data object S21All : CalClearAction
    data class S21Selected(val count: Int, val summary: String) : CalClearAction
}

@Composable
private fun CalClearConfirmDialog(
    action: CalClearAction,
    state: VnaUiState,
    isLandscape: Boolean,
    onDismiss: () -> Unit,
    onDiscardUnappliedS11: () -> Unit,
    onDiscardUnappliedS21: () -> Unit,
    onConfirmDelete: () -> Unit,
) {
    val colors = VnaTheme.colors
    val maxDialogWidth = if (isLandscape) 520.dp else 400.dp
    val title: String
    val message: String
    val confirmLabel: String
    var discardAction: (() -> Unit)? = null

    when (action) {
        CalClearAction.S11All -> when {
            state.s11Cal != null && state.s11CalPendingApply -> {
                title = "Clear S11 Calibration?"
                message = "You have unapplied captures and an active calibration. Discard only the unapplied captures to keep the active calibration, or delete the entire calibration?"
                confirmLabel = "Delete All"
                discardAction = onDiscardUnappliedS11
            }
            state.s11Cal != null -> {
                title = "Delete S11 Calibration?"
                message = "This will permanently delete the active S11 calibration and all captured standards. Sweeps will run uncalibrated until re-calibrated."
                confirmLabel = "Delete"
            }
            else -> {
                title = "Clear S11 Captures?"
                message = "Delete all captured S11 calibration standards?"
                confirmLabel = "Clear"
            }
        }
        is CalClearAction.S11Selected -> {
            title = "Delete Selected S11 Blocks?"
            val activeNote = if (state.s11Cal != null) " Active calibration for these blocks will also be removed." else ""
            message = "Delete ${action.count} selected block(s): ${action.summary}.$activeNote"
            confirmLabel = "Delete"
        }
        CalClearAction.S21All -> when {
            state.s21Cal != null && state.s21CalPendingApply -> {
                title = "Clear S21 Calibration?"
                message = "You have unapplied captures and an active calibration. Discard only the unapplied captures to keep the active calibration, or delete the entire calibration?"
                confirmLabel = "Delete All"
                discardAction = onDiscardUnappliedS21
            }
            state.s21Cal != null -> {
                title = "Delete S21 Calibration?"
                message = "This will permanently delete the active S21 calibration and all captured standards. Sweeps will run uncalibrated until re-calibrated."
                confirmLabel = "Delete"
            }
            else -> {
                title = "Clear S21 Captures?"
                message = "Delete all captured S21 calibration standards?"
                confirmLabel = "Clear"
            }
        }
        is CalClearAction.S21Selected -> {
            title = "Delete Selected S21 Blocks?"
            val activeNote = if (state.s21Cal != null) " Active calibration for these blocks will also be removed." else ""
            message = "Delete ${action.count} selected block(s): ${action.summary}.$activeNote"
            confirmLabel = "Delete"
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = colors.surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, colors.surfaceBorder),
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .widthIn(max = maxDialogWidth)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = VnaButtonShape,
                        modifier = Modifier.height(34.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    ) {
                        Text("Cancel", fontSize = 12.sp, maxLines = 1)
                    }
                    if (discardAction != null) {
                        OutlinedButton(
                            onClick = discardAction,
                            shape = VnaButtonShape,
                            modifier = Modifier.height(34.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        ) {
                            Text("Discard Unapplied", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    Button(
                        onClick = onConfirmDelete,
                        shape = VnaButtonShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.errorRed,
                            contentColor = colors.onErrorRed,
                        ),
                        modifier = Modifier.height(34.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                    ) {
                        Text(confirmLabel, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun S11CalContent(
    state: VnaUiState,
    isLandscape: Boolean,
    onSetScopeMode: (CalScopeMode) -> Unit,
    onToggleBlock: (String) -> Unit,
    onOpenConfig: () -> Unit,
    onApplyPreset: (String, String, String) -> Unit,
    onMatchS11Tab: () -> Unit,
    onCaptureS11Standard: (String) -> Unit,
    onStopSweep: () -> Unit,
    onApplyS11Cal: () -> Unit,
    onClearSelectedBlocks: () -> Unit,
    onClearS11Cal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    val isBlocks = state.rawCal.s11Mode == CalScopeMode.BLOCKS
    val selectedDefs = CalibrationBlocks.orderedSelected(state.calS11SelectedBlockIds)
    val selectedCount = selectedDefs.size
    val totalBlocks = CalibrationBlocks.ALL.size
    val completeBlockIds = state.rawCal.completeS11BlockIds()
    val hasSelectedData = selectedDefs.any { state.rawCal.s11Blocks[it.id]?.hasAny() == true }
    val showClearSelected = isBlocks && hasSelectedData && selectedCount in 1 until totalBlocks

    val shortSelDone = selectedDefs.count { state.rawCal.s11Blocks[it.id]?.short != null }
    val openSelDone = selectedDefs.count { state.rawCal.s11Blocks[it.id]?.open != null }
    val loadSelDone = selectedDefs.count { state.rawCal.s11Blocks[it.id]?.load != null }

    val shortDone = if (isBlocks) selectedCount > 0 && shortSelDone == selectedCount else state.rawCal.s11Custom.short != null
    val openDone = if (isBlocks) selectedCount > 0 && openSelDone == selectedCount else state.rawCal.s11Custom.open != null
    val loadDone = if (isBlocks) selectedCount > 0 && loadSelDone == selectedCount else state.rawCal.s11Custom.load != null

    val canApply = state.rawCal.canApplyS11()
    val hasAnySol = state.rawCal.hasAnyS11() || state.s11Cal != null
    val isApplied = state.s11Cal != null && !state.s11CalPendingApply
    val customDoneCount = listOf(shortDone, openDone, loadDone).count { it }
    val captureBtnSuffix = if (isBlocks && selectedCount > 1) " ($selectedCount)" else ""
    val canCapture = !state.isScanning && (!isBlocks || selectedCount > 0)

    fun blockStdSummary(count: Int, latestBlock: RawScanBlock?, guideText: String): String = when {
        count == 0 -> "$guideText · 0/$selectedCount selected"
        latestBlock != null -> "$count/$selectedCount selected · ${latestBlock.numSamples} pts @ ${RfFormatters.formatFixed(latestBlock.tempC, 1)}°C"
        else -> "$count/$selectedCount selected"
    }

    val scopeCard: @Composable (Modifier) -> Unit = { mod ->
        VnaSectionCard(modifier = mod) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CalStepBadge(stepNumber = 1, completed = !isBlocks || selectedCount > 0, active = false)
                Text(
                    text = "Scope & Range (TX Port)",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
            }
            CalScopeModeToggle(mode = state.rawCal.s11Mode, onSelectMode = onSetScopeMode)
            if (isBlocks) {
                CalBlockGrid(
                    selectedIds = state.calS11SelectedBlockIds,
                    isLandscape = isLandscape,
                    isS11 = true,
                    s11Blocks = state.rawCal.s11Blocks,
                    s21Blocks = emptyMap(),
                    onToggleBlock = onToggleBlock,
                )
                RangeConfigPill(
                    text = "$selectedCount/$totalBlocks selected · ${state.calS11Steps} pts/blk · ×${state.calS11Overscans} avg",
                    onClick = onOpenConfig,
                )
            } else {
                CalBandPresetRow(
                    onSelectBand = { preset -> onApplyPreset(preset.startMhz, preset.stopMhz, preset.calSteps) },
                    matchLabel = "Match S11",
                    onMatch = onMatchS11Tab,
                )
                RangeConfigPill(
                    text = "${state.calS11StartMhz}–${state.calS11StopMhz} MHz · ${state.calS11Steps} pts · ×${state.calS11Overscans} avg",
                    onClick = onOpenConfig,
                )
            }
        }
    }

    val captureCard: @Composable (Modifier) -> Unit = { mod ->
        val latestShort = selectedDefs.mapNotNull { state.rawCal.s11Blocks[it.id]?.short }.lastOrNull()
        val latestOpen = selectedDefs.mapNotNull { state.rawCal.s11Blocks[it.id]?.open }.lastOrNull()
        val latestLoad = selectedDefs.mapNotNull { state.rawCal.s11Blocks[it.id]?.load }.lastOrNull()
        VnaSectionCard(title = "Capture S → O → L Standards", modifier = mod) {
            if (state.isScanning && state.calActiveStandardLabel != null) {
                CalBatchProgressRow(
                    label = state.calActiveStandardLabel,
                    progressPct = state.sweepProgressPct,
                    onStop = onStopSweep,
                )
                HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.5f))
            }
            LinearCalStepRow(
                stepNumber = 2,
                title = "Short Standard",
                guideText = "Connect Short to TX",
                block = if (isBlocks) null else state.rawCal.s11Custom.short,
                customStatusText = if (isBlocks) blockStdSummary(shortSelDone, latestShort, "Connect Short to TX") else null,
                completedOverride = if (isBlocks) shortDone else null,
                actionLabel = if (shortDone) "Recapture$captureBtnSuffix" else "Capture$captureBtnSuffix",
                isNextStep = !shortDone,
                enabled = canCapture,
                onClick = { onCaptureS11Standard("short") },
            )
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.5f))
            LinearCalStepRow(
                stepNumber = 3,
                title = "Open Standard",
                guideText = "Connect Open to TX",
                block = if (isBlocks) null else state.rawCal.s11Custom.open,
                customStatusText = if (isBlocks) blockStdSummary(openSelDone, latestOpen, "Connect Open to TX") else null,
                completedOverride = if (isBlocks) openDone else null,
                actionLabel = if (openDone) "Recapture$captureBtnSuffix" else "Capture$captureBtnSuffix",
                isNextStep = shortDone && !openDone,
                enabled = canCapture,
                onClick = { onCaptureS11Standard("open") },
            )
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.5f))
            LinearCalStepRow(
                stepNumber = 4,
                title = "50Ω Load Standard",
                guideText = "Connect 50Ω Load to TX",
                block = if (isBlocks) null else state.rawCal.s11Custom.load,
                customStatusText = if (isBlocks) blockStdSummary(loadSelDone, latestLoad, "Connect 50Ω Load to TX") else null,
                completedOverride = if (isBlocks) loadDone else null,
                actionLabel = if (loadDone) "Recapture$captureBtnSuffix" else "Capture$captureBtnSuffix",
                isNextStep = shortDone && openDone && !loadDone,
                enabled = canCapture,
                onClick = { onCaptureS11Standard("load") },
            )
        }
    }

    val applyCard: @Composable (Modifier) -> Unit = { mod ->
        val badgeText = when {
            isApplied -> "Active"
            canApply -> "Ready"
            isBlocks -> "${completeBlockIds.size}/$totalBlocks"
            else -> "$customDoneCount/3"
        }
        val badgeTone = when {
            isApplied -> BadgeTone.OK
            canApply -> BadgeTone.WARN
            else -> BadgeTone.OFF
        }
        val helperText = when {
            !canApply && isBlocks -> "Capture Short, Open & 50Ω Load for at least 1 block before applying."
            !canApply -> "Complete Short, Open & 50Ω Load before applying calibration."
            isApplied && isBlocks -> {
                val cov = CalibrationBlocks.formatCoverageSummary(
                    state.s11Cal.calibratedBlockIds(),
                    state.s11Cal.startHz,
                    state.s11Cal.stopHz,
                )
                "Active: $cov (${state.s11Cal.numSamples} pts). Sweeps outside full coverage run uncalibrated."
            }
            isApplied -> "S11 SOL calibration active (${state.s11Cal.numSamples} pts)."
            isBlocks -> "${completeBlockIds.size}/$totalBlocks complete block(s) ready. Tap Apply Calibration."
            else -> "All 3 SOL standards captured. Tap Apply Calibration to activate."
        }
        val applyLabel = when {
            isBlocks && completeBlockIds.isNotEmpty() -> "Apply (${completeBlockIds.size}/$totalBlocks)"
            else -> "Apply Calibration"
        }
        VnaSectionCard(modifier = mod) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CalStepBadge(
                    stepNumber = 5,
                    completed = isApplied,
                    active = canApply && !isApplied,
                )
                Text(
                    text = "Apply Calibration",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                StatusBadge(text = badgeText, tone = badgeTone)
            }
            Text(
                text = helperText,
                style = MaterialTheme.typography.labelSmall,
                color = if (canApply && !isApplied) colors.tertiaryAccent else colors.textMuted,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(
                    onClick = onApplyS11Cal,
                    enabled = canApply && !isApplied && !state.isScanning,
                    shape = VnaButtonShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = applyLabel,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                    )
                }
                if (showClearSelected) {
                    OutlinedButton(
                        onClick = onClearSelectedBlocks,
                        enabled = !state.isScanning,
                        shape = VnaButtonShape,
                        modifier = Modifier.height(36.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("Clear Sel", fontSize = 12.sp, maxLines = 1)
                    }
                }
                Button(
                    onClick = onClearS11Cal,
                    enabled = hasAnySol && !state.isScanning,
                    shape = VnaButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.errorRed,
                        contentColor = colors.onErrorRed,
                    ),
                    modifier = Modifier.height(36.dp),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
                ) {
                    Text(if (showClearSelected) "Clear All" else "Clear", fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }

    if (isLandscape) {
        Row(
            modifier = modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(0.48f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
            ) {
                scopeCard(Modifier)
            }
            Column(
                modifier = Modifier
                    .weight(0.52f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                captureCard(Modifier)
                applyCard(Modifier)
            }
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            scopeCard(Modifier)
            captureCard(Modifier)
            applyCard(Modifier)
        }
    }
}

@Composable
private fun S21CalContent(
    state: VnaUiState,
    isLandscape: Boolean,
    onSetScopeMode: (CalScopeMode) -> Unit,
    onToggleBlock: (String) -> Unit,
    onOpenConfig: () -> Unit,
    onApplyPreset: (String, String, String) -> Unit,
    onMatchS21Tab: () -> Unit,
    onCaptureS21Standard: (String) -> Unit,
    onStopSweep: () -> Unit,
    onApplyS21Cal: () -> Unit,
    onClearSelectedBlocks: () -> Unit,
    onClearS21Cal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    val isBlocks = state.rawCal.s21Mode == CalScopeMode.BLOCKS
    val selectedDefs = CalibrationBlocks.orderedSelected(state.calS21SelectedBlockIds)
    val selectedCount = selectedDefs.size
    val totalBlocks = CalibrationBlocks.ALL.size
    val completeBlockIds = state.rawCal.completeS21BlockIds()
    val hasSelectedData = selectedDefs.any { state.rawCal.s21Blocks[it.id]?.hasAny() == true }
    val showClearSelected = isBlocks && hasSelectedData && selectedCount in 1 until totalBlocks

    val topenSelDone = selectedDefs.count { state.rawCal.s21Blocks[it.id]?.topen != null }
    val loopSelDone = selectedDefs.count { state.rawCal.s21Blocks[it.id]?.loop != null }

    val topenDone = if (isBlocks) selectedCount > 0 && topenSelDone == selectedCount else state.rawCal.s21Custom.topen != null
    val loopDone = if (isBlocks) selectedCount > 0 && loopSelDone == selectedCount else state.rawCal.s21Custom.loop != null

    val canApply = state.rawCal.canApplyS21()
    val hasAnyS21 = state.rawCal.hasAnyS21() || state.s21Cal != null
    val isApplied = state.s21Cal != null && !state.s21CalPendingApply
    val customDoneCount = listOf(topenDone, loopDone).count { it }
    val captureBtnSuffix = if (isBlocks && selectedCount > 1) " ($selectedCount)" else ""
    val canCapture = !state.isScanning && (!isBlocks || selectedCount > 0)

    fun blockStdSummary(count: Int, latestBlock: RawScanBlock?, guideText: String): String = when {
        count == 0 -> "$guideText · 0/$selectedCount selected"
        latestBlock != null -> "$count/$selectedCount selected · ${latestBlock.numSamples} pts @ ${RfFormatters.formatFixed(latestBlock.tempC, 1)}°C"
        else -> "$count/$selectedCount selected"
    }

    val scopeCard: @Composable (Modifier) -> Unit = { mod ->
        VnaSectionCard(modifier = mod) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CalStepBadge(stepNumber = 1, completed = !isBlocks || selectedCount > 0, active = false)
                Text(
                    text = "Thru-Isolation Scope (TX–RX)",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
            }
            CalScopeModeToggle(mode = state.rawCal.s21Mode, onSelectMode = onSetScopeMode)
            if (isBlocks) {
                CalBlockGrid(
                    selectedIds = state.calS21SelectedBlockIds,
                    isLandscape = isLandscape,
                    isS11 = false,
                    s11Blocks = emptyMap(),
                    s21Blocks = state.rawCal.s21Blocks,
                    onToggleBlock = onToggleBlock,
                )
                RangeConfigPill(
                    text = "$selectedCount/$totalBlocks selected · ${state.calS21Steps} pts/blk · ×${state.calS21Overscans} avg",
                    onClick = onOpenConfig,
                )
            } else {
                CalBandPresetRow(
                    onSelectBand = { preset -> onApplyPreset(preset.startMhz, preset.stopMhz, preset.calSteps) },
                    matchLabel = "Match S21",
                    onMatch = onMatchS21Tab,
                )
                RangeConfigPill(
                    text = "${state.calS21StartMhz}–${state.calS21StopMhz} MHz · ${state.calS21Steps} pts · ×${state.calS21Overscans} avg",
                    onClick = onOpenConfig,
                )
            }
        }
    }

    val captureCard: @Composable (Modifier) -> Unit = { mod ->
        val latestTopen = selectedDefs.mapNotNull { state.rawCal.s21Blocks[it.id]?.topen }.lastOrNull()
        val latestLoop = selectedDefs.mapNotNull { state.rawCal.s21Blocks[it.id]?.loop }.lastOrNull()
        VnaSectionCard(title = "Capture S21 Standards", modifier = mod) {
            if (state.isScanning && state.calActiveStandardLabel != null) {
                CalBatchProgressRow(
                    label = state.calActiveStandardLabel,
                    progressPct = state.sweepProgressPct,
                    onStop = onStopSweep,
                )
                HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.5f))
            }
            LinearCalStepRow(
                stepNumber = 2,
                title = "Open (Isolation)",
                guideText = "Leave TX & RX open / 50Ω",
                block = if (isBlocks) null else state.rawCal.s21Custom.topen,
                customStatusText = if (isBlocks) blockStdSummary(topenSelDone, latestTopen, "Leave TX & RX open / 50Ω") else null,
                completedOverride = if (isBlocks) topenDone else null,
                actionLabel = if (topenDone) "Recapture$captureBtnSuffix" else "Capture$captureBtnSuffix",
                isNextStep = !topenDone,
                enabled = canCapture,
                onClick = { onCaptureS21Standard("topen") },
            )
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.5f))
            LinearCalStepRow(
                stepNumber = 3,
                title = "Loop (Thru)",
                guideText = "Connect coax jumper TX–RX",
                block = if (isBlocks) null else state.rawCal.s21Custom.loop,
                customStatusText = if (isBlocks) blockStdSummary(loopSelDone, latestLoop, "Connect coax jumper TX–RX") else null,
                completedOverride = if (isBlocks) loopDone else null,
                actionLabel = if (loopDone) "Recapture$captureBtnSuffix" else "Capture$captureBtnSuffix",
                isNextStep = topenDone && !loopDone,
                enabled = canCapture,
                onClick = { onCaptureS21Standard("loop") },
            )
        }
    }

    val applyCard: @Composable (Modifier) -> Unit = { mod ->
        val badgeText = when {
            isApplied -> "Active"
            canApply -> "Ready"
            isBlocks -> "${completeBlockIds.size}/$totalBlocks"
            else -> "$customDoneCount/2"
        }
        val badgeTone = when {
            isApplied -> BadgeTone.OK
            canApply -> BadgeTone.WARN
            else -> BadgeTone.OFF
        }
        val helperText = when {
            !canApply && isBlocks -> "Capture Open (Iso) & Loop (Thru) for at least 1 block first."
            !canApply -> "Capture Open (Iso) & Loop (Thru) first to enable Apply."
            isApplied && isBlocks -> {
                val cov = CalibrationBlocks.formatCoverageSummary(
                    state.s21Cal.calibratedBlockIds(),
                    state.s21Cal.startHz,
                    state.s21Cal.stopHz,
                )
                "Active: $cov (${state.s21Cal.numSamples} pts). Sweeps outside full coverage run uncalibrated."
            }
            isApplied -> "S21 Thru-Isolation calibration active (${state.s21Cal.numSamples} pts)."
            isBlocks -> "${completeBlockIds.size}/$totalBlocks complete block(s) ready. Tap Apply Calibration."
            else -> "Both S21 standards captured. Tap Apply Calibration to activate."
        }
        val applyLabel = when {
            isBlocks && completeBlockIds.isNotEmpty() -> "Apply (${completeBlockIds.size}/$totalBlocks)"
            else -> "Apply Calibration"
        }
        VnaSectionCard(modifier = mod) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CalStepBadge(
                    stepNumber = 4,
                    completed = isApplied,
                    active = canApply && !isApplied,
                )
                Text(
                    text = "Apply Calibration",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                StatusBadge(text = badgeText, tone = badgeTone)
            }
            Text(
                text = helperText,
                style = MaterialTheme.typography.labelSmall,
                color = if (canApply && !isApplied) colors.tertiaryAccent else colors.textMuted,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(
                    onClick = onApplyS21Cal,
                    enabled = canApply && !isApplied && !state.isScanning,
                    shape = VnaButtonShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = applyLabel,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                    )
                }
                if (showClearSelected) {
                    OutlinedButton(
                        onClick = onClearSelectedBlocks,
                        enabled = !state.isScanning,
                        shape = VnaButtonShape,
                        modifier = Modifier.height(36.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("Clear Sel", fontSize = 12.sp, maxLines = 1)
                    }
                }
                Button(
                    onClick = onClearS21Cal,
                    enabled = hasAnyS21 && !state.isScanning,
                    shape = VnaButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.errorRed,
                        contentColor = colors.onErrorRed,
                    ),
                    modifier = Modifier.height(36.dp),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
                ) {
                    Text(if (showClearSelected) "Clear All" else "Clear", fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }

    if (isLandscape) {
        Row(
            modifier = modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(0.48f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
            ) {
                scopeCard(Modifier)
            }
            Column(
                modifier = Modifier
                    .weight(0.52f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                captureCard(Modifier)
                applyCard(Modifier)
            }
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            scopeCard(Modifier)
            captureCard(Modifier)
            applyCard(Modifier)
        }
    }
}

@Composable
private fun DspIqContent(
    state: VnaUiState,
    isLandscape: Boolean,
    onUpdateDspConfig: ((DspConfig) -> DspConfig) -> Unit,
    onSetFilterMode: (FilterMode) -> Unit,
    onRunIqAutoCal: () -> Unit,
    onResetDspDefaults: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    val cfg = state.dspConfig
    var tempCorrText by remember(cfg.tempCorrection) { mutableStateOf(cfg.tempCorrection.toString()) }
    var ifPhaseText by remember(cfg.ifPhaseCorrectionDegPerC) { mutableStateOf(cfg.ifPhaseCorrectionDegPerC.toString()) }
    var gainCorrText by remember(cfg.gainCorrection) { mutableStateOf(cfg.gainCorrection.toString()) }
    var phaseCorrText by remember(cfg.phaseCorrectionDeg) { mutableStateOf(cfg.phaseCorrectionDeg.toString()) }
    var freqCorrText by remember(cfg.freqCorrection) { mutableStateOf(cfg.freqCorrection.toString()) }

    val iqSol = state.rawCal.findIqAutoCalStandards()
    val hasSolRaw = iqSol != null && iqSol.isComplete()
    val solCovers100to200 = iqSol != null &&
        iqSol.coversRange(CalibrationBlocks.IQ_AUTOCAL_START_HZ, CalibrationBlocks.IQ_AUTOCAL_STOP_HZ)

    val optionsCard: @Composable (Modifier) -> Unit = { mod ->
        VnaSectionCard(
            title = "DSP & Drift Options",
            headerTrailing = {
                OutlinedButton(
                    onClick = onResetDspDefaults,
                    shape = VnaButtonShape,
                    modifier = Modifier.height(30.dp),
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("Defaults", fontSize = 12.sp, maxLines = 1)
                }
            },
            modifier = mod,
        ) {
            CompactCheckboxRow(
                checked = cfg.enableTempIqComp,
                onCheckedChange = { checked -> onUpdateDspConfig { it.copy(enableTempIqComp = checked) } },
                label = "Temp & I/Q Drift Comp",
            )
            CompactCheckboxRow(
                checked = cfg.peakSuppression,
                onCheckedChange = { checked -> onUpdateDspConfig { it.copy(peakSuppression = checked) } },
                label = "Switch-Point Suppression",
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Filter:", fontSize = 13.sp, color = colors.textMuted)
                PresetDropdownButton(
                    label = cfg.filterMode.label,
                    options = FilterMode.entries.map { it.label to it },
                    onSelect = onSetFilterMode,
                    selectedValue = cfg.filterMode,
                    fillButtonWidth = true,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    val autoCalCard: @Composable (Modifier) -> Unit = { mod ->
        val solStepText = when {
            solCovers100to200 -> {
                val o = iqSol.open!!
                "SOL standards ready (${RfFormatters.formatFreqShort(o.startHz.toDouble())}–${RfFormatters.formatFreqShort(o.stopHz.toDouble())})."
            }
            hasSolRaw -> "Captured, but span misses 100–200 MHz (will extrapolate)."
            else -> "Capture S11 SOL for VHF (100–300 MHz) on the S11 SOL tab first."
        }
        val solStepColor = when {
            solCovers100to200 -> colors.secondaryAccent
            hasSolRaw -> colors.tertiaryAccent
            else -> colors.textMuted
        }
        val warmUpDetail = if (state.thermalStatus.tempC != null) {
            "Target |dT/dt| < 0.2 K/min · ${ThermalStability.formatSummary(state.thermalStatus)}"
        } else {
            "Power on ~19 min until |dT/dt| < 0.2 K/min (Stable)."
        }
        val warmUpColor = if (state.thermalStatus.tempC != null) {
            colors.thermalColor(state.thermalStatus.state)
        } else {
            colors.textMuted
        }
        VnaSectionCard(
            title = "I/Q Auto-Calibration",
            headerTrailing = {
                StatusBadge(
                    text = when {
                        state.isAutoCalRunning -> "Running"
                        cfg.enableTempIqComp -> "Comp ON"
                        hasSolRaw -> "Ready"
                        else -> "Need SOL"
                    },
                    tone = when {
                        state.isAutoCalRunning -> BadgeTone.WARN
                        cfg.enableTempIqComp -> BadgeTone.OK
                        hasSolRaw -> BadgeTone.WARN
                        else -> BadgeTone.OFF
                    },
                )
            },
            modifier = mod,
        ) {
            GuidedInfoStepRow(
                stepNumber = 1,
                title = "Warm up miniVNA Tiny",
                detail = warmUpDetail,
                completed = state.thermalStatus.state == ThermalState.STABLE,
                active = state.thermalStatus.state == ThermalState.COLD ||
                    state.thermalStatus.state == ThermalState.WARMING ||
                    state.thermalStatus.state == ThermalState.READY,
                detailColor = warmUpColor,
            )
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.5f))
            GuidedInfoStepRow(
                stepNumber = 2,
                title = "Capture S11 SOL (100–200 MHz)",
                detail = solStepText,
                completed = solCovers100to200,
                active = !hasSolRaw,
                detailColor = solStepColor,
            )
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.5f))
            GuidedInfoStepRow(
                stepNumber = 3,
                title = "Connect Open Coax to TX",
                detail = "Attach ~1.5 m of 50Ω coax (e.g. RG-58) to TX; leave far end OPEN.",
                completed = false,
                active = hasSolRaw,
            )
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.5f))
            GuidedInfoStepRow(
                stepNumber = 4,
                title = "Run Auto-Calibration",
                detail = "Sweeps 100–200 MHz (800 pts × 4) to solve I/Q Gain & Phase and enables Temp/IQ Comp.",
                completed = false,
                active = false,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(
                    onClick = onRunIqAutoCal,
                    enabled = !state.isScanning && !state.isAutoCalRunning && hasSolRaw,
                    shape = VnaButtonShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = if (state.isAutoCalRunning) "Running…" else "Run I/Q Auto-Cal",
                        fontSize = 12.5.sp,
                        maxLines = 1,
                    )
                }
                OutlinedButton(
                    onClick = onResetDspDefaults,
                    shape = VnaButtonShape,
                    modifier = Modifier.height(36.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("Reset Defaults", fontSize = 12.5.sp, maxLines = 1)
                }
            }
            Text(
                text = state.autoCalStatus,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textPrimary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Healthy units typically land near gain 0.90–1.10, phase ±5°.",
                fontSize = 11.5.sp,
                color = colors.textMuted,
            )
        }
    }

    var expertFactorsExpanded by rememberSaveable { mutableStateOf(false) }
    val paramsCard: @Composable (Modifier) -> Unit = { mod ->
        CollapsibleExpertSection(
            title = "Expert: Correction Factors",
            summary = "Gain $gainCorrText · Phase $phaseCorrText°",
            expanded = expertFactorsExpanded,
            onToggle = { expertFactorsExpanded = !expertFactorsExpanded },
            modifier = mod,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CompactNumericField(
                    label = "Temp Corr",
                    value = tempCorrText,
                    onValueChange = { txt ->
                        tempCorrText = txt
                        txt.toDoubleOrNull()?.let { v -> onUpdateDspConfig { it.copy(tempCorrection = v) } }
                    },
                    modifier = Modifier.weight(1f),
                )
                CompactNumericField(
                    label = "IF Phase (°/°C)",
                    value = ifPhaseText,
                    onValueChange = { txt ->
                        ifPhaseText = txt
                        txt.toDoubleOrNull()?.let { v -> onUpdateDspConfig { it.copy(ifPhaseCorrectionDegPerC = v) } }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CompactNumericField(
                    label = "I/Q Gain",
                    value = gainCorrText,
                    onValueChange = { txt ->
                        gainCorrText = txt
                        txt.toDoubleOrNull()?.let { v -> onUpdateDspConfig { it.copy(gainCorrection = v) } }
                    },
                    modifier = Modifier.weight(1f),
                )
                CompactNumericField(
                    label = "I/Q Phase (°)",
                    value = phaseCorrText,
                    onValueChange = { txt ->
                        phaseCorrText = txt
                        txt.toDoubleOrNull()?.let { v -> onUpdateDspConfig { it.copy(phaseCorrectionDeg = v) } }
                    },
                    modifier = Modifier.weight(1f),
                )
                CompactNumericField(
                    label = "Freq Corr",
                    value = freqCorrText,
                    onValueChange = { txt ->
                        freqCorrText = txt
                        txt.toDoubleOrNull()?.let { v -> onUpdateDspConfig { it.copy(freqCorrection = v) } }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (isLandscape) {
        Row(
            modifier = modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                optionsCard(Modifier)
                paramsCard(Modifier)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                autoCalCard(Modifier)
            }
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            optionsCard(Modifier)
            autoCalCard(Modifier)
            paramsCard(Modifier)
        }
    }
}

internal data class ZizlApplyState(
    val parsedLenM: Double,
    val hasValidLen: Boolean,
    val isDirty: Boolean,
    val canApply: Boolean,
    val canDisable: Boolean,
)

internal fun computeZizlApplyState(
    state: VnaUiState,
    draftPresetId: String,
    draftLenM: String,
    draftZ0: String,
    draftVf: String,
    draftK0: String,
    draftK1: String,
    draftK2: String,
): ZizlApplyState {
    val parsedLenM = draftLenM.toDoubleOrNull() ?: 0.0
    val hasValidLen = kotlin.math.abs(parsedLenM) >= 1e-12
    val isDirty = draftPresetId != state.zizlPresetId ||
        draftLenM != state.zizlLenM ||
        draftZ0 != state.zizlZ0Hf ||
        draftVf != state.zizlVfHf ||
        draftK0 != state.zizlK0 ||
        draftK1 != state.zizlK1 ||
        draftK2 != state.zizlK2
    return ZizlApplyState(
        parsedLenM = parsedLenM,
        hasValidLen = hasValidLen,
        isDirty = isDirty,
        canApply = hasValidLen && (!state.isZizlActive || isDirty),
        canDisable = state.zizlEnabled,
    )
}

@Composable
private fun ZizlCalContent(
    state: VnaUiState,
    isLandscape: Boolean,
    zizlPreviewText: String,
    onUpdateZizl: (
        enabled: Boolean?,
        presetId: String?,
        lenM: String?,
        z0Hf: String?,
        vfHf: String?,
        k0: String?,
        k1: String?,
        k2: String?,
    ) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    var draftPresetId by rememberSaveable(
        state.zizlPresetId,
        state.zizlLenM,
        state.zizlZ0Hf,
        state.zizlVfHf,
        state.zizlK0,
        state.zizlK1,
        state.zizlK2,
    ) { mutableStateOf(state.zizlPresetId) }
    var draftLenM by rememberSaveable(
        state.zizlPresetId,
        state.zizlLenM,
        state.zizlZ0Hf,
        state.zizlVfHf,
        state.zizlK0,
        state.zizlK1,
        state.zizlK2,
    ) { mutableStateOf(state.zizlLenM) }
    var draftZ0 by rememberSaveable(
        state.zizlPresetId,
        state.zizlLenM,
        state.zizlZ0Hf,
        state.zizlVfHf,
        state.zizlK0,
        state.zizlK1,
        state.zizlK2,
    ) { mutableStateOf(state.zizlZ0Hf) }
    var draftVf by rememberSaveable(
        state.zizlPresetId,
        state.zizlLenM,
        state.zizlZ0Hf,
        state.zizlVfHf,
        state.zizlK0,
        state.zizlK1,
        state.zizlK2,
    ) { mutableStateOf(state.zizlVfHf) }
    var draftK0 by rememberSaveable(
        state.zizlPresetId,
        state.zizlLenM,
        state.zizlZ0Hf,
        state.zizlVfHf,
        state.zizlK0,
        state.zizlK1,
        state.zizlK2,
    ) { mutableStateOf(state.zizlK0) }
    var draftK1 by rememberSaveable(
        state.zizlPresetId,
        state.zizlLenM,
        state.zizlZ0Hf,
        state.zizlVfHf,
        state.zizlK0,
        state.zizlK1,
        state.zizlK2,
    ) { mutableStateOf(state.zizlK1) }
    var draftK2 by rememberSaveable(
        state.zizlPresetId,
        state.zizlLenM,
        state.zizlZ0Hf,
        state.zizlVfHf,
        state.zizlK0,
        state.zizlK1,
        state.zizlK2,
    ) { mutableStateOf(state.zizlK2) }

    val applyState = computeZizlApplyState(
        state = state,
        draftPresetId = draftPresetId,
        draftLenM = draftLenM,
        draftZ0 = draftZ0,
        draftVf = draftVf,
        draftK0 = draftK0,
        draftK1 = draftK1,
        draftK2 = draftK2,
    )

    val presetOptions = TransmissionLineZizl.COAX_TL_PRESETS.map { it.name to it.id } +
        listOf("Custom" to "custom")
    val activePresetName = TransmissionLineZizl.COAX_TL_PRESETS
        .firstOrNull { it.id == draftPresetId }?.name ?: "Custom"

    val badgeText = when {
        state.isZizlActive && applyState.isDirty -> "Modified"
        state.isZizlActive -> "Active (−${state.zizlLenM} m)"
        applyState.hasValidLen -> "Ready"
        else -> "Off"
    }
    val badgeTone = when {
        state.isZizlActive && applyState.isDirty -> BadgeTone.WARN
        state.isZizlActive -> BadgeTone.OK
        applyState.hasValidLen -> BadgeTone.WARN
        else -> BadgeTone.OFF
    }

    var cableParamsExpanded by rememberSaveable(draftPresetId) {
        mutableStateOf(draftPresetId == "custom")
    }

    val feedlineCard: @Composable (Modifier) -> Unit = { mod ->
        VnaSectionCard(
            title = "Coax Feedline De-embedding (ZIZL)",
            headerTrailing = { StatusBadge(text = badgeText, tone = badgeTone) },
            modifier = mod,
        ) {
            Text(
                text = "Configure your feedline below, then tap Apply. Applies to S11 and RLC reflection sweeps (Cable & S21 unaffected).",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
            )
            PresetDropdownButton(
                label = "Coax: $activePresetName",
                options = presetOptions,
                onSelect = { id ->
                    draftPresetId = id
                    val preset = TransmissionLineZizl.COAX_TL_PRESETS.firstOrNull { it.id == id }
                    if (preset != null) {
                        draftZ0 = preset.z0Hf.toString()
                        draftVf = preset.vfHf.toString()
                        draftK0 = TransmissionLineZizl.formatMetricK(preset.k0)
                        draftK1 = TransmissionLineZizl.formatMetricK(preset.k1)
                        draftK2 = TransmissionLineZizl.formatMetricK(preset.k2)
                    }
                },
                selectedValue = draftPresetId,
                fillButtonWidth = true,
                modifier = Modifier.fillMaxWidth(),
            )
            CompactNumericField(
                label = "Len (m)",
                value = draftLenM,
                onValueChange = { draftLenM = it },
                modifier = Modifier.fillMaxWidth(),
            )
            CollapsibleExpertSection(
                title = "Expert: Cable Parameters",
                summary = "$draftZ0 Ω · VF $draftVf",
                expanded = cableParamsExpanded,
                onToggle = { cableParamsExpanded = !cableParamsExpanded },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CompactNumericField(
                        label = "Z0 (Ω)",
                        value = draftZ0,
                        onValueChange = {
                            draftPresetId = "custom"
                            draftZ0 = it
                        },
                        modifier = Modifier.weight(1f),
                    )
                    CompactNumericField(
                        label = "VF",
                        value = draftVf,
                        onValueChange = {
                            draftPresetId = "custom"
                            draftVf = it
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CompactNumericField(
                        label = "k0 (DC)",
                        value = draftK0,
                        onValueChange = {
                            draftPresetId = "custom"
                            draftK0 = it
                        },
                        modifier = Modifier.weight(1f),
                    )
                    CompactNumericField(
                        label = "k1 (Skin)",
                        value = draftK1,
                        onValueChange = {
                            draftPresetId = "custom"
                            draftK1 = it
                        },
                        modifier = Modifier.weight(1f),
                    )
                    CompactNumericField(
                        label = "k2 (Diel)",
                        value = draftK2,
                        onValueChange = {
                            draftPresetId = "custom"
                            draftK2 = it
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = "dB / 100 m: k0 DC resistance · k1 √f skin effect · k2 f dielectric.",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted,
                )
            }
            Text(
                text = "Feedline: ${RfFormatters.formatFixed(applyState.parsedLenM, 2)} m · Z0 $draftZ0 Ω · VF $draftVf",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textPrimary,
            )
        }
    }

    val lossCard: @Composable (Modifier) -> Unit = { mod ->
        val helperText = when {
            !applyState.hasValidLen -> "Enter a feedline length (> 0 m), then tap Apply De-embedding."
            state.isZizlActive && applyState.isDirty -> "Parameters changed. Tap Apply Changes to update S11 & RLC."
            state.isZizlActive -> "De-embedding active (−${state.zizlLenM} m) on S11 & RLC sweeps."
            else -> "Ready (−${RfFormatters.formatFixed(applyState.parsedLenM, 2)} m). Tap Apply De-embedding to activate."
        }
        val applyLabel = when {
            state.isZizlActive && applyState.isDirty -> "Apply Changes"
            state.isZizlActive -> "Applied"
            else -> "Apply De-embedding"
        }
        VnaSectionCard(title = "Live Preview & Apply", modifier = mod) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.background,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, colors.surfaceBorder),
            ) {
                Text(
                    text = zizlPreviewText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = colors.textPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.5f))
            Text(
                text = helperText,
                style = MaterialTheme.typography.labelSmall,
                color = if (applyState.canApply) colors.tertiaryAccent else colors.textMuted,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        onUpdateZizl(
                            true,
                            draftPresetId,
                            draftLenM,
                            draftZ0,
                            draftVf,
                            draftK0,
                            draftK1,
                            draftK2,
                        )
                    },
                    enabled = applyState.canApply,
                    shape = VnaButtonShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = applyLabel,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                    )
                }
                Button(
                    onClick = {
                        onUpdateZizl(
                            false,
                            draftPresetId,
                            draftLenM,
                            draftZ0,
                            draftVf,
                            draftK0,
                            draftK1,
                            draftK2,
                        )
                    },
                    enabled = applyState.canDisable,
                    shape = VnaButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.errorRed,
                        contentColor = colors.onErrorRed,
                    ),
                    modifier = Modifier.height(36.dp),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
                ) {
                    Text("Disable", fontSize = 12.5.sp, maxLines = 1)
                }
            }
        }
    }

    if (isLandscape) {
        Row(
            modifier = modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1.05f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
            ) {
                feedlineCard(Modifier)
            }
            Column(
                modifier = Modifier
                    .weight(0.95f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
            ) {
                lossCard(Modifier)
            }
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            feedlineCard(Modifier)
            lossCard(Modifier)
        }
    }
}

@Composable
private fun GuidedInfoStepRow(
    stepNumber: Int,
    title: String,
    detail: String,
    completed: Boolean,
    active: Boolean,
    detailColor: Color = VnaTheme.colors.textMuted,
) {
    val colors = VnaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CalStepBadge(
            stepNumber = stepNumber,
            completed = completed,
            active = active,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = if (active || completed) FontWeight.SemiBold else FontWeight.Medium,
                color = colors.textPrimary,
            )
            Text(
                text = detail,
                fontSize = 12.sp,
                color = detailColor,
            )
        }
    }
}

@Composable
private fun CalBandPresetRow(
    onSelectBand: (com.minivna.tiny.viewmodel.BandPreset) -> Unit,
    matchLabel: String,
    onMatch: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        VnaBandPresets.STANDARD_BANDS.forEach { preset ->
            OutlinedButton(
                onClick = { onSelectBand(preset) },
                shape = VnaButtonShape,
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp),
                contentPadding = PaddingValues(horizontal = 3.dp, vertical = 2.dp),
            ) {
                Text(preset.shortLabel, fontSize = 12.sp, maxLines = 1)
            }
        }
        OutlinedButton(
            onClick = onMatch,
            shape = VnaButtonShape,
            modifier = Modifier.height(32.dp),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Text(matchLabel, fontSize = 12.sp, maxLines = 1)
        }
    }
}

@Composable
private fun RangeConfigPill(
    text: String,
    onClick: () -> Unit,
) {
    val colors = VnaTheme.colors
    Surface(
        color = colors.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, colors.surfaceBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = "Edit Range & Steps",
                tint = colors.primaryAccent,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = text,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CalStepBadge(
    stepNumber: Int,
    completed: Boolean,
    active: Boolean,
) {
    val colors = VnaTheme.colors
    val bg = when {
        completed -> colors.secondaryAccent
        active -> colors.primaryAccent
        else -> colors.surfaceVariant
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(bg)
            .then(
                if (!completed && !active) {
                    Modifier.border(1.dp, colors.surfaceBorder, CircleShape)
                } else {
                    Modifier
                },
            ),
    ) {
        if (completed) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "Step $stepNumber complete",
                tint = colors.onPrimaryAccent,
                modifier = Modifier.size(14.dp),
            )
        } else {
            Text(
                text = stepNumber.toString(),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = if (active) colors.onPrimaryAccent else colors.textMuted,
            )
        }
    }
}

@Composable
private fun CalScopeModeToggle(
    mode: CalScopeMode,
    onSelectMode: (CalScopeMode) -> Unit,
) {
    val colors = VnaTheme.colors
    Surface(
        color = colors.surfaceVariant,
        shape = RoundedCornerShape(7.dp),
        border = BorderStroke(1.dp, colors.surfaceBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CalScopeMode.entries.forEach { entry ->
                val selected = entry == mode
                Surface(
                    color = if (selected) colors.primaryAccent else Color.Transparent,
                    shape = RoundedCornerShape(5.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .clickable { onSelectMode(entry) },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = entry.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) colors.onPrimaryAccent else colors.textPrimary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalBlockGrid(
    selectedIds: Set<String>,
    isLandscape: Boolean,
    isS11: Boolean,
    s11Blocks: Map<String, S11BlockRawCal>,
    s21Blocks: Map<String, S21BlockRawCal>,
    onToggleBlock: (String) -> Unit,
) {
    val cols = if (isLandscape) 3 else 2
    val rows = CalibrationBlocks.ALL.chunked(cols)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        rows.forEach { rowDefs ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                rowDefs.forEach { def ->
                    val indicators = if (isS11) {
                        val b = s11Blocks[def.id]
                        listOf(
                            "S" to (b?.short != null),
                            "O" to (b?.open != null),
                            "L" to (b?.load != null),
                        )
                    } else {
                        val b = s21Blocks[def.id]
                        listOf(
                            "Iso" to (b?.topen != null),
                            "Thru" to (b?.loop != null),
                        )
                    }
                    CalBlockTile(
                        def = def,
                        selected = def.id in selectedIds,
                        indicators = indicators,
                        onClick = { onToggleBlock(def.id) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CalBlockTile(
    def: CalBlockDef,
    selected: Boolean,
    indicators: List<Pair<String, Boolean>>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    val complete = indicators.all { it.second }
    Surface(
        color = if (selected) colors.primaryAccent.copy(alpha = 0.14f) else colors.surfaceVariant,
        shape = RoundedCornerShape(7.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = when {
                selected -> colors.primaryAccent
                complete -> colors.secondaryAccent.copy(alpha = 0.6f)
                else -> colors.surfaceBorder
            },
        ),
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .clickable { onClick() },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = def.shortLabel,
                    fontSize = 11.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (def.rangeLabel != def.shortLabel) {
                    Text(
                        text = def.rangeLabel,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.textMuted,
                        maxLines = 1,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                indicators.forEach { (label, done) ->
                    Surface(
                        color = if (done) colors.secondaryAccent else Color.Transparent,
                        shape = RoundedCornerShape(4.dp),
                        border = if (done) null else BorderStroke(0.75.dp, colors.surfaceBorder),
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(vertical = 1.dp),
                        ) {
                            Text(
                                text = label,
                                fontSize = 9.5.sp,
                                fontWeight = if (done) FontWeight.Bold else FontWeight.Medium,
                                fontFamily = FontFamily.Monospace,
                                color = if (done) colors.onPrimaryAccent else colors.textMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalBatchProgressRow(
    label: String,
    progressPct: Float,
    onStop: () -> Unit,
) {
    val colors = VnaTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = colors.primaryAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            LinearProgressIndicator(
                progress = { progressPct.coerceIn(0f, 1f) },
                color = colors.primaryAccent,
                trackColor = colors.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp)),
            )
        }
        Button(
            onClick = onStop,
            shape = VnaButtonShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.errorRed,
                contentColor = colors.onErrorRed,
            ),
            modifier = Modifier.height(30.dp),
            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 1.dp),
        ) {
            Text("Stop", fontSize = 12.sp, maxLines = 1)
        }
    }
}

@Composable
private fun BlockCalConfigDialog(
    title: String,
    steps: String,
    overscans: String,
    onDismiss: () -> Unit,
    onApply: (String, String) -> Unit,
) {
    var editSteps by remember(steps) { mutableStateOf(steps) }
    var editOverscans by remember(overscans) { mutableStateOf(overscans) }
    var expertExpanded by remember { mutableStateOf(false) }
    VnaConfigDialog(
        title = title,
        onDismiss = onDismiss,
        onConfirm = {
            onApply(editSteps, editOverscans)
            onDismiss()
        },
    ) {
        CompactNumericField(
            label = "Points / Block",
            value = editSteps,
            onValueChange = { editSteps = it },
            decimal = false,
            modifier = Modifier.fillMaxWidth(),
        )
        CollapsibleExpertSection(
            title = "Expert settings",
            summary = "Overscans: ×$editOverscans",
            expanded = expertExpanded,
            onToggle = { expertExpanded = !expertExpanded },
        ) {
            CompactNumericField(
                label = "Overscans (1–16)",
                value = editOverscans,
                onValueChange = { editOverscans = it },
                decimal = false,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun LinearCalStepRow(
    stepNumber: Int,
    title: String,
    guideText: String,
    block: RawScanBlock?,
    isNextStep: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    customStatusText: String? = null,
    completedOverride: Boolean? = null,
    actionLabel: String? = null,
) {
    val colors = VnaTheme.colors
    val completed = completedOverride ?: (block != null)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CalStepBadge(
            stepNumber = stepNumber,
            completed = completed,
            active = isNextStep,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = if (isNextStep || completed) FontWeight.SemiBold else FontWeight.Medium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val statusText = customStatusText ?: block?.let {
                "${RfFormatters.formatFreqShort(it.startHz.toDouble())}–${RfFormatters.formatFreqShort(it.stopHz.toDouble())} · ${it.numSamples} pts @ ${RfFormatters.formatFixed(it.tempC, 1)}°C"
            } ?: "$guideText · Not captured"
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = if (completed) colors.secondaryAccent else colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val btnText = actionLabel ?: if (completed) "Recapture" else "Capture"
        if (isNextStep && !completed) {
            Button(
                onClick = onClick,
                enabled = enabled,
                shape = VnaButtonShape,
                modifier = Modifier.height(32.dp),
                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(btnText, fontSize = 12.sp, maxLines = 1)
            }
        } else {
            OutlinedButton(
                onClick = onClick,
                enabled = enabled,
                shape = VnaButtonShape,
                modifier = Modifier.height(32.dp),
                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(btnText, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

private fun previewRawCalBlock(
    startHz: Long = 1_000_000L,
    stopHz: Long = 30_000_000L,
    numSamples: Int = 400,
): RawScanBlock = RawScanBlock(
    mode = ScanMode.S11,
    startHz = startHz,
    stopHz = stopHz,
    numSamples = numSamples,
    overscans = 2,
    tempC = 39.4,
    supplyV = 4.98,
    samples = listOf(RawSample(startHz, 0.0, 0.0, 0.0, 0.0, 100.0, 0.0)),
    source = "usb",
)

@Composable
private fun PreviewCalibrationShell(
    state: VnaUiState,
    isLandscape: Boolean,
    initialSubTab: CalSubTab = CalSubTab.S11_SOL,
    zizlPreviewText: String = "Run an S11 or RLC sweep to preview impedance shift.",
) {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            CalibrationScreen(
                state = state,
                isLandscape = isLandscape,
                zizlPreviewText = zizlPreviewText,
                onSetS11ScopeMode = {},
                onToggleS11Block = {},
                onClearS11SelectedBlocks = {},
                onUpdateS11CalParams = { _, _, _, _ -> },
                onMatchS11Tab = {},
                onCaptureS11Standard = {},
                onApplyS11Cal = {},
                onClearS11Cal = {},
                onSetS21ScopeMode = {},
                onToggleS21Block = {},
                onClearS21SelectedBlocks = {},
                onUpdateS21CalParams = { _, _, _, _ -> },
                onMatchS21Tab = {},
                onCaptureS21Standard = {},
                onApplyS21Cal = {},
                onClearS21Cal = {},
                onStopSweep = {},
                onUpdateDspConfig = {},
                onSetFilterMode = {},
                onRunIqAutoCal = {},
                onResetDspDefaults = {},
                onUpdateZizl = { _, _, _, _, _, _, _, _ -> },
                onExportCalJson = {},
                onImportCalJson = {},
                initialSubTab = initialSubTab,
            )
        }
    }
}

@Preview(name = "Calibration 6-Block Partial SOL (Portrait)", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun CalibrationPartialSolPreview() {
    val hf = previewRawCalBlock(1_000_000L, 30_000_000L)
    val lowVhf = previewRawCalBlock(30_000_000L, 100_000_000L)
    PreviewCalibrationShell(
        state = VnaUiState(
            rawCal = RawCalSet(
                s11Blocks = mapOf(
                    "hf" to S11BlockRawCal(open = hf, short = hf, load = hf),
                    "low_vhf" to S11BlockRawCal(short = lowVhf),
                ),
            ),
            s11CalPendingApply = true,
        ),
        isLandscape = false,
    )
}

@Preview(name = "Calibration 6-Block Complete (Landscape)", device = "spec:width=800dp,height=390dp,dpi=240")
@Composable
private fun CalibrationCompleteSolPreview() {
    val blocks = CalibrationBlocks.ALL.associate { def ->
        val blk = previewRawCalBlock(def.startHz, def.stopHz)
        def.id to S11BlockRawCal(open = blk, short = blk, load = blk)
    }
    PreviewCalibrationShell(
        state = VnaUiState(
            rawCal = RawCalSet(s11Blocks = blocks),
            s11CalPendingApply = true,
        ),
        isLandscape = true,
    )
}

@Preview(name = "Calibration DSP / IQ Auto-Cal", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun CalibrationDspIqPreview() {
    val vhfBlock = previewRawCalBlock(100_000_000L, 300_000_000L)
    PreviewCalibrationShell(
        state = VnaUiState(
            tempC = 47.0,
            thermalStatus = ThermalStatus(
                tempC = 47.0,
                state = ThermalState.STABLE,
                rateCPerMin = 0.08,
                isConverged = true,
            ),
            rawCal = RawCalSet(
                s11Blocks = mapOf(
                    CalibrationBlocks.IQ_AUTOCAL_BLOCK_ID to S11BlockRawCal(
                        open = vhfBlock,
                        short = vhfBlock,
                        load = vhfBlock,
                    ),
                ),
            ),
        ),
        isLandscape = false,
        initialSubTab = CalSubTab.DSP_IQ,
    )
}

@Preview(name = "Calibration ZIZL Unconfigured", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun CalibrationZizlUnconfiguredPreview() {
    PreviewCalibrationShell(
        state = VnaUiState(
            zizlEnabled = false,
            zizlPresetId = "rg58",
            zizlLenM = "0.0",
        ),
        isLandscape = false,
        initialSubTab = CalSubTab.ZIZL,
    )
}

@Preview(name = "Calibration ZIZL Feedline", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun CalibrationZizlPreview() {
    PreviewCalibrationShell(
        state = VnaUiState(
            zizlEnabled = true,
            zizlPresetId = "rg58",
            zizlLenM = "3.8",
        ),
        isLandscape = false,
        initialSubTab = CalSubTab.ZIZL,
        zizlPreviewText = "S11 M1: 68.40-22.10j Ω → 51.20+1.40j Ω\nRLC M1: 12.30+88.50j Ω → 4.10+46.20j Ω",
    )
}
