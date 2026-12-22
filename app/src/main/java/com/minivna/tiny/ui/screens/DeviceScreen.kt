package com.minivna.tiny.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.byteneumann.minivnatinygui.R
import com.minivna.tiny.dsp.CalibrationBlocks
import com.minivna.tiny.storage.StorageMediaType
import com.minivna.tiny.storage.StorageSettings
import com.minivna.tiny.transport.VirtualDut
import com.minivna.tiny.ui.charts.ThermalHistoryChart
import com.minivna.tiny.ui.components.BadgeTone
import com.minivna.tiny.ui.components.PresetDropdownButton
import com.minivna.tiny.ui.components.StatusBadge
import com.minivna.tiny.ui.components.VnaSectionCard
import com.minivna.tiny.ui.format.RfFormatters
import com.minivna.tiny.ui.theme.VnaBadgeShape
import com.minivna.tiny.ui.theme.VnaButtonShape
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.ConnectionKind
import com.minivna.tiny.viewmodel.TempSample
import com.minivna.tiny.viewmodel.ThermalStability
import com.minivna.tiny.viewmodel.ThermalState
import com.minivna.tiny.viewmodel.VnaTab
import com.minivna.tiny.viewmodel.VnaUiState
import java.util.Locale

@Composable
fun DeviceScreen(
    state: VnaUiState,
    onConnectUsb: () -> Unit,
    onConnectSim: () -> Unit,
    onDisconnect: () -> Unit,
    onRefreshInfo: () -> Unit,
    onSelectVirtualDut: (VirtualDut) -> Unit,
    onAutoCalSim: () -> Unit,
    onPickStorageFolder: (StorageMediaType) -> Unit,
    onResetStorageFolder: (StorageMediaType) -> Unit,
    onClearThermalHistory: () -> Unit,
    onNavigateTab: (VnaTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(10.dp),
    ) {
        val isLandscape = maxWidth > maxHeight
        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ConnectionSection(
                        state = state,
                        onConnectUsb = onConnectUsb,
                        onConnectSim = onConnectSim,
                        onDisconnect = onDisconnect,
                        onRefreshInfo = onRefreshInfo,
                        onSelectVirtualDut = onSelectVirtualDut,
                        onAutoCalSim = onAutoCalSim,
                    )
                    StorageLocationCard(
                        state = state,
                        onPickStorageFolder = onPickStorageFolder,
                        onResetStorageFolder = onResetStorageFolder,
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TelemetryCalSection(
                        state = state,
                        onNavigateCal = { onNavigateTab(VnaTab.CALIBRATION) },
                    )
                    ThermalWarmupCard(
                        state = state,
                        onClear = onClearThermalHistory,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ConnectionSection(
                    state = state,
                    onConnectUsb = onConnectUsb,
                    onConnectSim = onConnectSim,
                    onDisconnect = onDisconnect,
                    onRefreshInfo = onRefreshInfo,
                    onSelectVirtualDut = onSelectVirtualDut,
                    onAutoCalSim = onAutoCalSim,
                )
                TelemetryCalSection(
                    state = state,
                    onNavigateCal = { onNavigateTab(VnaTab.CALIBRATION) },
                )
                ThermalWarmupCard(
                    state = state,
                    onClear = onClearThermalHistory,
                )
                StorageLocationCard(
                    state = state,
                    onPickStorageFolder = onPickStorageFolder,
                    onResetStorageFolder = onResetStorageFolder,
                )
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ConnectionSection(
    state: VnaUiState,
    onConnectUsb: () -> Unit,
    onConnectSim: () -> Unit,
    onDisconnect: () -> Unit,
    onRefreshInfo: () -> Unit,
    onSelectVirtualDut: (VirtualDut) -> Unit,
    onAutoCalSim: () -> Unit,
) {
    val colors = VnaTheme.colors
    val connected = state.connectionKind != ConnectionKind.NONE
    val connectGreen = if (colors.isDark) Color(0xFF10B981) else Color(0xFF059669)

    VnaSectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(7.dp)),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_background),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Image(
                    painter = painterResource(R.mipmap.ic_launcher_foreground),
                    contentDescription = "miniVNA Tiny icon",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(scaleX = 1.45f, scaleY = 1.45f),
                )
            }
            Text(
                text = "miniVNA Tiny",
                style = MaterialTheme.typography.titleLarge,
                color = colors.primaryAccent,
            )

            when (state.connectionKind) {
                ConnectionKind.USB -> StatusBadge(text = "USB Connected", tone = BadgeTone.OK)
                ConnectionKind.SIM -> StatusBadge(text = "Simulator Active", tone = BadgeTone.OK)
                ConnectionKind.NONE -> {
                    if (state.attachedUsbDevices.isNotEmpty()) {
                        StatusBadge(
                            text = if (state.attachedUsbDevices.size == 1) "USB VNA Ready" else "${state.attachedUsbDevices.size} USB Ready",
                            tone = BadgeTone.OK,
                        )
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            if (!connected) {
                TextButton(
                    onClick = onConnectSim,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp),
                ) {
                    Text("Simulator", fontSize = 12.5.sp, color = colors.textMuted)
                }
            }
        }

        if (!connected) {
            Button(
                onClick = onConnectUsb,
                shape = VnaButtonShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = connectGreen,
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Usb,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                )
                Text(
                    text = "  Connect USB",
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (!state.connectionHint.isNullOrBlank()) {
                Text(
                    text = state.connectionHint,
                    fontSize = 11.5.sp,
                    color = colors.errorRed,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onDisconnect,
                    shape = VnaButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.errorRed,
                        contentColor = colors.onErrorRed,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("Disconnect", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onRefreshInfo,
                    enabled = !state.isScanning,
                    shape = VnaButtonShape,
                    modifier = Modifier.height(38.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh Device Info",
                        modifier = Modifier.size(16.dp),
                    )
                    Text(" Refresh", fontSize = 13.sp)
                }
            }
        }

        if (state.connectionKind == ConnectionKind.SIM) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PresetDropdownButton(
                    label = "DUT: ${state.selectedVirtualDut.label}",
                    options = VirtualDut.entries.map { it.label to it },
                    onSelect = onSelectVirtualDut,
                    selectedValue = state.selectedVirtualDut,
                    fillButtonWidth = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = onAutoCalSim,
                    enabled = !state.isScanning,
                    shape = VnaButtonShape,
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("Auto-Cal Sim", fontSize = 12.5.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun TelemetryCalSection(
    state: VnaUiState,
    onNavigateCal: () -> Unit,
) {
    VnaSectionCard(title = "Device Info & Calibration") {
        // Full-width Firmware tile so long firmware strings are never truncated
        MetricTile(
            label = "Firmware",
            value = state.firmware,
            maxLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricTile(
                label = "Supply (Vusb)",
                value = state.supplyV?.let { "${RfFormatters.formatFixed(it, 2)} V" } ?: "—",
                modifier = Modifier.weight(1f),
            )
            val thermalColors = VnaTheme.colors
            MetricTile(
                label = "Temperature",
                value = ThermalStability.formatSummary(state.thermalStatus),
                valueColor = thermalColors.thermalColor(state.thermalStatus.state),
                modifier = Modifier.weight(1f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val s11CalText = state.s11Cal?.let {
                "S11 Cal: ${CalibrationBlocks.formatCoverageSummary(it.calibratedBlockIds(), it.startHz, it.stopHz)}"
            } ?: "S11: Not calibrated"
            val s11CalTone = when {
                state.s11Cal != null && state.thermalStatus.s11CalTempWarning -> BadgeTone.ERR
                state.s11Cal != null -> BadgeTone.OK
                else -> BadgeTone.WARN
            }
            StatusBadge(
                text = s11CalText,
                tone = s11CalTone,
                modifier = Modifier
                    .weight(1f)
                    .clip(VnaBadgeShape)
                    .clickable { onNavigateCal() },
            )
            val s21CalText = state.s21Cal?.let {
                "S21 Cal: ${CalibrationBlocks.formatCoverageSummary(it.calibratedBlockIds(), it.startHz, it.stopHz)}"
            } ?: "S21: Not calibrated"
            val s21CalTone = when {
                state.s21Cal != null && state.thermalStatus.s21CalTempWarning -> BadgeTone.ERR
                state.s21Cal != null -> BadgeTone.OK
                else -> BadgeTone.WARN
            }
            StatusBadge(
                text = s21CalText,
                tone = s21CalTone,
                modifier = Modifier
                    .weight(1f)
                    .clip(VnaBadgeShape)
                    .clickable { onNavigateCal() },
            )
        }

        val calWarningText = ThermalStability.formatCalWarningSummary(state.thermalStatus)
        if (calWarningText != null) {
            StatusBadge(
                text = calWarningText,
                tone = BadgeTone.ERR,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(VnaBadgeShape)
                    .clickable { onNavigateCal() },
            )
        }

        if (state.isZizlActive) {
            StatusBadge(
                text = "ZIZL Active: −${state.zizlLenM} m",
                tone = BadgeTone.OK,
                modifier = Modifier
                    .clip(VnaBadgeShape)
                    .clickable { onNavigateCal() },
            )
        }
    }
}

@Composable
private fun ThermalWarmupCard(
    state: VnaUiState,
    onClear: () -> Unit,
) {
    val colors = VnaTheme.colors
    val status = state.thermalStatus
    val stateColor = colors.thermalColor(status.state)
    val badgeText = when (status.state) {
        ThermalState.UNKNOWN -> "Idle"
        ThermalState.COLD -> "Cold"
        ThermalState.WARMING -> "Warming"
        ThermalState.READY -> "Ready"
        ThermalState.STABLE -> "Stable"
    }

    VnaSectionCard(
        title = "Thermal Warm-Up",
        headerTrailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Surface(
                    color = stateColor.copy(alpha = 0.16f),
                    shape = VnaBadgeShape,
                    border = BorderStroke(1.dp, stateColor.copy(alpha = 0.55f)),
                ) {
                    Text(
                        text = badgeText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = stateColor,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                OutlinedButton(
                    onClick = onClear,
                    enabled = state.thermalHistory.isNotEmpty(),
                    shape = VnaButtonShape,
                    modifier = Modifier.height(28.dp),
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 1.dp),
                ) {
                    Text("Clear", fontSize = 11.5.sp, maxLines = 1)
                }
            }
        },
    ) {
        val readoutText = when {
            status.tempC == null -> "Waiting for VNA readings"
            status.rateCPerMin != null -> String.format(
                Locale.US,
                "%.1f °C %+.2f K/min",
                status.tempC,
                status.rateCPerMin,
            )
            else -> String.format(Locale.US, "%.1f °C", status.tempC)
        }
        val readoutColor = if (status.tempC != null) {
            stateColor
        } else {
            colors.textMuted
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = readoutText,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = readoutColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(colors.primaryAccent),
                    )
                    Text(
                        text = "°C",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.primaryAccent,
                        maxLines = 1,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(colors.thermalWarming),
                    )
                    Text(
                        text = "K/min",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.thermalWarming,
                        maxLines = 1,
                    )
                }
            }
        }
        ThermalHistoryChart(
            history = state.thermalHistory,
            calibrationTempC = status.activeCalTempC,
            calibrationWarning = status.calibrationWarning,
            modifier = Modifier
                .fillMaxWidth()
                .height(175.dp),
        )
        val calWarnSummary = ThermalStability.formatCalWarningSummary(status)
        if (calWarnSummary != null) {
            Text(
                text = calWarnSummary,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = colors.thermalCalWarn,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val footerText = if (state.thermalHistory.isEmpty()) {
            "Polls every 10 s · Ready <0.5 · Stable <0.2 K/min"
        } else {
            val elapsedText = if (state.thermalHistory.size >= 2) {
                val sec = ((state.thermalHistory.last().timestampMs - state.thermalHistory.first().timestampMs)
                    .coerceAtLeast(0L)) / 1000.0
                String.format(Locale.US, "%.1f min", sec / 60.0)
            } else {
                "0.0 min"
            }
            "${state.thermalHistory.size} pts · $elapsedText · 10 s polling"
        }
        Text(
            text = footerText,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StorageLocationCard(
    state: VnaUiState,
    onPickStorageFolder: (StorageMediaType) -> Unit,
    onResetStorageFolder: (StorageMediaType) -> Unit,
) {
    val colors = VnaTheme.colors
    VnaSectionCard(title = "Storage Folders") {
        StorageMediaType.entries.forEachIndexed { idx, type ->
            val isCustom = state.storageSettings.isCustom(type)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${type.label} (${type.extensionsHint})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = state.storageSettings.pathFor(type),
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (isCustom) colors.primaryAccent else colors.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = { onPickStorageFolder(type) },
                    shape = VnaButtonShape,
                    modifier = Modifier.height(32.dp),
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(" Select…", fontSize = 12.sp, maxLines = 1)
                }
                if (isCustom) {
                    Surface(
                        color = colors.surfaceVariant,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, colors.surfaceBorder),
                        modifier = Modifier
                            .size(32.dp)
                            .clickable { onResetStorageFolder(type) },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Reset ${type.label} to default",
                                tint = colors.errorRed,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
            if (idx < StorageMediaType.entries.lastIndex) {
                HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.5f))
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    valueColor: Color = VnaTheme.colors.textPrimary,
) {
    val colors = VnaTheme.colors
    Surface(
        modifier = modifier,
        color = colors.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, colors.surfaceBorder),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(label, fontSize = 11.5.sp, color = colors.textMuted, maxLines = 1)
            Text(
                value,
                fontSize = 13.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun previewThermalWarmupHistory(): List<TempSample> = (0..30).map { minute ->
    TempSample(
        timestampMs = minute * 60_000L,
        tempC = ThermalStability.fittedModelTempC(minute * 60.0),
    )
}

private fun previewDeviceState(): VnaUiState {
    val history = previewThermalWarmupHistory()
    return VnaUiState(
        connectionKind = ConnectionKind.NONE,
        firmware = "miniVNA Tiny v2.3.14 (2024-05-12)",
        supplyV = 4.98,
        tempC = history.last().tempC,
        thermalStatus = ThermalStability.evaluate(history),
        thermalHistory = history,
        storageSettings = StorageSettings(
            screenshotsTreeUri = "content://com.android.externalstorage.documents/tree/primary%3APictures%2FVNA-Shots",
            screenshotsFolderDisplay = "Internal Storage / Pictures / VNA-Shots",
        ),
    )
}

@Preview(name = "Device Start Screen (Dark)", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun DeviceScreenPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            DeviceScreen(
                state = previewDeviceState(),
                onConnectUsb = {},
                onConnectSim = {},
                onDisconnect = {},
                onRefreshInfo = {},
                onSelectVirtualDut = {},
                onAutoCalSim = {},
                onPickStorageFolder = {},
                onResetStorageFolder = {},
                onClearThermalHistory = {},
                onNavigateTab = {},
            )
        }
    }
}

@Preview(
    name = "Device Start Screen (Landscape Dark)",
    device = "spec:width=840dp,height=390dp,dpi=320",
    showSystemUi = true,
)
@Composable
private fun DeviceScreenLandscapePreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            DeviceScreen(
                state = previewDeviceState(),
                onConnectUsb = {},
                onConnectSim = {},
                onDisconnect = {},
                onRefreshInfo = {},
                onSelectVirtualDut = {},
                onAutoCalSim = {},
                onPickStorageFolder = {},
                onResetStorageFolder = {},
                onClearThermalHistory = {},
                onNavigateTab = {},
            )
        }
    }
}

@Preview(name = "Device Start Screen (Light)", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun DeviceScreenLightPreview() {
    VnaTheme(darkTheme = false) {
        Surface(color = VnaTheme.colors.background) {
            DeviceScreen(
                state = previewDeviceState(),
                onConnectUsb = {},
                onConnectSim = {},
                onDisconnect = {},
                onRefreshInfo = {},
                onSelectVirtualDut = {},
                onAutoCalSim = {},
                onPickStorageFolder = {},
                onResetStorageFolder = {},
                onClearThermalHistory = {},
                onNavigateTab = {},
            )
        }
    }
}
