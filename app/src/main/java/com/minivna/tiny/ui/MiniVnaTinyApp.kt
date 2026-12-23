package com.minivna.tiny.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minivna.tiny.format.RfFormatters
import com.minivna.tiny.storage.StorageMediaType
import com.minivna.tiny.storage.VnaThemeMode
import com.minivna.tiny.ui.components.NavQuickAccessButtons
import com.minivna.tiny.ui.components.StorageLocationDialog
import com.minivna.tiny.ui.screens.AboutScreen
import com.minivna.tiny.ui.screens.AntennaCheckScreen
import com.minivna.tiny.ui.screens.CableScreen
import com.minivna.tiny.ui.screens.CalSubTab
import com.minivna.tiny.ui.screens.CalibrationScreen
import com.minivna.tiny.ui.screens.DeviceScreen
import com.minivna.tiny.ui.screens.GeneratorScreen
import com.minivna.tiny.ui.screens.MultiBandScreen
import com.minivna.tiny.ui.screens.RlcZizlScreen
import com.minivna.tiny.ui.screens.S11Screen
import com.minivna.tiny.ui.screens.S21Screen
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.ConnectionKind
import com.minivna.tiny.viewmodel.ThermalStability
import com.minivna.tiny.viewmodel.ThermalState
import com.minivna.tiny.viewmodel.ThermalStatus
import com.minivna.tiny.viewmodel.VnaTab
import com.minivna.tiny.viewmodel.VnaUiState
import com.minivna.tiny.viewmodel.VnaViewModel
import kotlinx.coroutines.launch

private val MENU_TABS = listOf(
    VnaTab.DEVICE,
    VnaTab.S11,
    VnaTab.S21,
    VnaTab.CALIBRATION,
    VnaTab.ANTENNA_CHECK,
    VnaTab.MULTIBAND,
    VnaTab.CABLE,
    VnaTab.RLC_ZIZL,
    VnaTab.GENERATOR,
)

@Composable
fun MiniVnaTinyApp(
    viewModel: VnaViewModel,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()
    val thermalUiState by viewModel.thermalUiState.collectAsStateWithLifecycle()
    val colors = VnaTheme.colors
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val graphicsLayer = rememberGraphicsLayer()
    var showStorageDialog by remember { mutableStateOf(false) }
    var pendingStoragePickerType by remember { mutableStateOf<StorageMediaType?>(null) }
    var pendingCalSubTab by rememberSaveable { mutableStateOf(CalSubTab.S11_SOL) }

    val selectTabWithReset: (VnaTab) -> Unit = { tab ->
        if (tab != VnaTab.CALIBRATION) {
            pendingCalSubTab = CalSubTab.S11_SOL
        }
        viewModel.selectTab(tab)
    }

    BackHandler(enabled = state.activeTab == VnaTab.ABOUT) {
        viewModel.navigateBackFromAbout()
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        viewModel.clearStatusMessage()
    }

    val pickStorageFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        val targetType = pendingStoragePickerType
        pendingStoragePickerType = null
        if (uri != null && targetType != null) {
            viewModel.setStorageFolder(targetType, uri)
        }
    }

    val launchFolderPicker: (StorageMediaType) -> Unit = { type ->
        pendingStoragePickerType = type
        pickStorageFolderLauncher.launch(null)
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importCalibrationFromUri(uri)
        }
    }

    val importSweepLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importSweepFromUri(uri)
        }
    }

    val captureScreenshot: () -> Unit = {
        coroutineScope.launch {
            runCatching {
                val bmp = graphicsLayer.toImageBitmap().asAndroidBitmap()
                viewModel.saveScreenshot(bmp, state.activeTab.shortTitle)
            }
        }
    }

    val hasS11Sweep = state.s11Sweep != null
    val hasS21Sweep = state.s21Sweep != null
    val exportActions = remember(state.activeTab, hasS11Sweep, hasS21Sweep) {
        buildContextualExports(state.activeTab, hasS11Sweep, hasS21Sweep, viewModel)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val isLandscape = maxWidth > maxHeight

            val contentArea: @Composable (Modifier) -> Unit = { areaMod ->
                Box(
                    modifier = areaMod
                        .drawWithContent {
                            graphicsLayer.record {
                                this@drawWithContent.drawContent()
                            }
                            drawLayer(graphicsLayer)
                        }
                        .background(colors.background),
                ) {
                    ActiveTabContent(
                        state = state,
                        isLandscape = isLandscape,
                        viewModel = viewModel,
                        calInitialSubTab = pendingCalSubTab,
                        onOpenCalZizl = {
                            pendingCalSubTab = CalSubTab.ZIZL
                            viewModel.selectTab(VnaTab.CALIBRATION)
                        },
                        onImportCalJson = {
                            importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                    )
                }
            }

            if (isLandscape) {
                Row(modifier = Modifier.fillMaxSize()) {
                    LandscapeNavRail(
                        activeTab = state.activeTab,
                        themeMode = state.themeMode,
                        isConnected = state.connectionKind != ConnectionKind.NONE,
                        hasAttachedUsb = state.attachedUsbDeviceCount > 0,
                        thermalStatus = thermalUiState.status,
                        onSelectTab = selectTabWithReset,
                        onToggleTheme = viewModel::toggleThemeMode,
                        onScreenshot = captureScreenshot,
                        exportActions = exportActions,
                        onOpenStorageSettings = { showStorageDialog = true },
                        onLoadSweepFile = { importSweepLauncher.launch(arrayOf("*/*")) },
                        onOpenAbout = { selectTabWithReset(VnaTab.ABOUT) },
                    )
                    VerticalDivider(color = colors.surfaceBorder)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        if (scanProgress.isScanning) {
                            LinearProgressIndicator(
                                progress = { scanProgress.progressPct.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.5.dp),
                                color = colors.primaryAccent,
                                trackColor = colors.surfaceVariant,
                            )
                        }
                        contentArea(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    PortraitNavStrip(
                        activeTab = state.activeTab,
                        themeMode = state.themeMode,
                        isConnected = state.connectionKind != ConnectionKind.NONE,
                        hasAttachedUsb = state.attachedUsbDeviceCount > 0,
                        thermalStatus = thermalUiState.status,
                        onSelectTab = selectTabWithReset,
                        onToggleTheme = viewModel::toggleThemeMode,
                        onScreenshot = captureScreenshot,
                        exportActions = exportActions,
                        onOpenStorageSettings = { showStorageDialog = true },
                        onLoadSweepFile = { importSweepLauncher.launch(arrayOf("*/*")) },
                        onOpenAbout = { selectTabWithReset(VnaTab.ABOUT) },
                    )
                    if (scanProgress.isScanning) {
                        LinearProgressIndicator(
                            progress = { scanProgress.progressPct.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp),
                            color = colors.primaryAccent,
                            trackColor = colors.surfaceVariant,
                        )
                    } else {
                        HorizontalDivider(color = colors.surfaceBorder)
                    }
                    contentArea(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }
            }
        }
    }

    if (showStorageDialog) {
        StorageLocationDialog(
            settings = state.storageSettings,
            onDismiss = { showStorageDialog = false },
            onPickFolder = launchFolderPicker,
            onResetFolder = viewModel::resetStorageFolder,
            onResetAll = viewModel::resetAllStorageToDefault,
        )
    }
}

@Composable
private fun ActiveTabContent(
    state: VnaUiState,
    isLandscape: Boolean,
    viewModel: VnaViewModel,
    calInitialSubTab: CalSubTab,
    onOpenCalZizl: () -> Unit,
    onImportCalJson: () -> Unit,
) {
    when (state.activeTab) {
        VnaTab.DEVICE -> DeviceScreen(
            state = state,
            isLandscape = isLandscape,
            onConnectUsb = viewModel::connectUsb,
            onConnectSim = viewModel::connectSimulator,
            onDisconnect = viewModel::disconnect,
            onRefreshInfo = { viewModel.refreshDeviceInfo(showFeedback = true) },
            onSelectVirtualDut = viewModel::setVirtualDut,
            onAutoCalSim = viewModel::autoCalibrateSimulator,
            onClearThermalHistory = viewModel::clearThermalHistory,
            onNavigateTab = viewModel::selectTab,
            modifier = Modifier.fillMaxSize(),
        )

        VnaTab.S11 -> S11Screen(
            state = state,
            isLandscape = isLandscape,
            onUpdateParams = viewModel::updateS11Params,
            onToggleTrace = viewModel::toggleS11Trace,
            onSingleSweep = viewModel::runS11Sweep,
            onStartContinuous = viewModel::startContinuousS11,
            onStopSweep = viewModel::stopSweep,
            onToggleTrackMinSwr = viewModel::toggleS11TrackMinSwr,
            onToggleCompare = viewModel::toggleS11Compare,
            onSelectViewMode = { mode -> viewModel.setS11ViewMode(isLandscape, mode) },
            onSelectMarker = viewModel::selectS11ActiveMarker,
            onMoveMarker = viewModel::moveS11Marker,
            onAddMarker = viewModel::addS11Marker,
            onRemoveMarker = viewModel::removeS11Marker,
            onCycleSwrScale = viewModel::cycleS11SwrScale,
            onCycleDbScale = viewModel::cycleS11DbScale,
            onCycleOhmScale = viewModel::cycleS11OhmScale,
            onToggleResonances = viewModel::toggleShowResonanceMarkers,
            modifier = Modifier.fillMaxSize(),
        )

        VnaTab.S21 -> S21Screen(
            state = state,
            isLandscape = isLandscape,
            onUpdateParams = viewModel::updateS21Params,
            onToggleTrace = viewModel::toggleS21Trace,
            onSingleSweep = viewModel::runS21Sweep,
            onStartContinuous = viewModel::startContinuousS21,
            onStopSweep = viewModel::stopSweep,
            onToggleCompare = viewModel::toggleS21Compare,
            onSelectMarker = viewModel::selectS21ActiveMarker,
            onMoveMarker = viewModel::moveS21Marker,
            onAddMarker = viewModel::addS21Marker,
            onRemoveMarker = viewModel::removeS21Marker,
            onCycleDbScale = viewModel::cycleS21DbScale,
            onCycleOhmScale = viewModel::cycleS21OhmScale,
            modifier = Modifier.fillMaxSize(),
        )

        VnaTab.CALIBRATION -> CalibrationScreen(
            state = state,
            isLandscape = isLandscape,
            onSetS11ScopeMode = viewModel::setCalS11ScopeMode,
            onToggleS11Block = viewModel::toggleCalS11Block,
            onClearS11SelectedBlocks = { viewModel.clearS11Calibration(selectedOnly = true) },
            onUpdateS11CalParams = viewModel::updateCalS11Params,
            onMatchS11Tab = viewModel::matchCalS11ToSweepTab,
            onCaptureS11Standard = viewModel::captureS11Standard,
            onApplyS11Cal = viewModel::applyS11Calibration,
            onClearS11Cal = { viewModel.clearS11Calibration(selectedOnly = false) },
            onDiscardUnappliedS11Cal = viewModel::discardUnappliedS11Calibration,
            onSetS21ScopeMode = viewModel::setCalS21ScopeMode,
            onToggleS21Block = viewModel::toggleCalS21Block,
            onClearS21SelectedBlocks = { viewModel.clearS21Calibration(selectedOnly = true) },
            onUpdateS21CalParams = viewModel::updateCalS21Params,
            onMatchS21Tab = viewModel::matchCalS21ToSweepTab,
            onCaptureS21Standard = viewModel::captureS21Standard,
            onApplyS21Cal = viewModel::applyS21Calibration,
            onClearS21Cal = { viewModel.clearS21Calibration(selectedOnly = false) },
            onDiscardUnappliedS21Cal = viewModel::discardUnappliedS21Calibration,
            onStopSweep = viewModel::stopSweep,
            onUpdateDspConfig = viewModel::updateDspConfig,
            onSetFilterMode = viewModel::setFilterMode,
            onRunIqAutoCal = viewModel::runIqAutoCalibration,
            onResetDspDefaults = viewModel::resetDspDefaults,
            onUpdateZizl = viewModel::updateZizlSettings,
            onExportCalJson = viewModel::saveCalibrationJson,
            onImportCalJson = onImportCalJson,
            initialSubTab = calInitialSubTab,
            modifier = Modifier.fillMaxSize(),
        )

        VnaTab.CABLE -> CableScreen(
            state = state,
            onUpdateParams = viewModel::updateCableParams,
            onMeasureCable = viewModel::runCableMeasure,
            onStopSweep = viewModel::stopSweep,
            modifier = Modifier.fillMaxSize(),
        )

        VnaTab.RLC_ZIZL -> RlcZizlScreen(
            state = state,
            isLandscape = isLandscape,
            onUpdateParams = viewModel::updateRlcParams,
            onApplyPreset = viewModel::applyRlcPreset,
            onMeasureRlc = viewModel::runRlcSweep,
            onStopSweep = viewModel::stopSweep,
            onNavigateZizl = onOpenCalZizl,
            onSelectViewMode = viewModel::setRlcDisplayMode,
            onSelectMarker = viewModel::selectRlcActiveMarker,
            onMoveMarker = viewModel::moveRlcMarker,
            onAddMarker = viewModel::addRlcMarker,
            onRemoveMarker = viewModel::removeRlcMarker,
            onCycleDbScale = viewModel::cycleS11DbScale,
            onCycleOhmScale = viewModel::cycleS11OhmScale,
            modifier = Modifier.fillMaxSize(),
        )

        VnaTab.GENERATOR -> GeneratorScreen(
            state = state,
            isLandscape = isLandscape,
            onFreqTextChange = viewModel::updateGenFreqMhz,
            onTuneOn = viewModel::tuneGenerator,
            onStopOff = viewModel::stopGenerator,
            onNudge = viewModel::nudgeGenerator,
            onSelectPreset = viewModel::selectGeneratorPreset,
            onAddPreset = viewModel::addCurrentGeneratorPreset,
            onRemovePreset = viewModel::removeGeneratorPreset,
            modifier = Modifier.fillMaxSize(),
        )

        VnaTab.ANTENNA_CHECK -> AntennaCheckScreen(
            state = state,
            isLandscape = isLandscape,
            onSelectBand = viewModel::selectAntennaBand,
            onUpdateParams = viewModel::updateAntennaParams,
            onSingleSweep = viewModel::runAntennaCheckSweep,
            onStartContinuous = viewModel::startContinuousAntennaCheck,
            onStopSweep = viewModel::stopSweep,
            onToggleCompare = viewModel::toggleAntennaCompare,
            onToggleTrackMinSwr = viewModel::toggleAntennaTrackMinSwr,
            onToggleShowX = viewModel::toggleAntennaShowX,
            onToggleShowRl = viewModel::toggleAntennaShowRl,
            onCycleSwrScale = viewModel::cycleAntennaSwrScale,
            onCycleOhmScale = viewModel::cycleAntennaOhmScale,
            onCycleDbScale = viewModel::cycleAntennaDbScale,
            onSelectMarker = viewModel::selectAntennaActiveMarker,
            onMoveMarker = viewModel::moveAntennaMarker,
            onAddMarker = viewModel::addAntennaMarker,
            onRemoveMarker = viewModel::removeAntennaMarker,
            modifier = Modifier.fillMaxSize(),
        )

        VnaTab.MULTIBAND -> MultiBandScreen(
            state = state,
            isLandscape = isLandscape,
            onRunMultiBand = viewModel::runMultiBandSweep,
            onStopSweep = viewModel::stopSweep,
            onToggleBand = viewModel::toggleMultiBandSelection,
            onApplyPresetGroup = viewModel::applyMultiBandPresetGroup,
            onUpdateConfig = viewModel::updateMultiBandConfig,
            onOpenBandDetail = viewModel::openBandInAntennaCheck,
            modifier = Modifier.fillMaxSize(),
        )

        VnaTab.ABOUT -> AboutScreen(
            isLandscape = isLandscape,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun PortraitNavStrip(
    activeTab: VnaTab,
    themeMode: VnaThemeMode,
    isConnected: Boolean,
    hasAttachedUsb: Boolean,
    thermalStatus: ThermalStatus,
    onSelectTab: (VnaTab) -> Unit,
    onToggleTheme: () -> Unit,
    onScreenshot: () -> Unit,
    exportActions: List<Pair<String, () -> Unit>>,
    onOpenStorageSettings: () -> Unit,
    onLoadSweepFile: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val colors = VnaTheme.colors

    Surface(
        color = colors.surface,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DeviceNavButton(
                isConnected = isConnected,
                hasAttachedUsb = hasAttachedUsb,
                thermal = thermalStatus,
                onClick = { onSelectTab(VnaTab.DEVICE) },
            )

            ScreenSelectorDropdown(
                activeTab = activeTab,
                onSelectTab = onSelectTab,
                isCompactRail = false,
                modifier = Modifier.weight(1f),
            )

            NavQuickAccessButtons(
                onScreenshot = onScreenshot,
                exportActions = exportActions,
                onOpenStorageSettings = null,
                isVertical = false,
                onLoadSweepFile = onLoadSweepFile,
            )

            OverflowMenuButton(
                themeMode = themeMode,
                isAboutActive = activeTab == VnaTab.ABOUT,
                onToggleTheme = onToggleTheme,
                onOpenStorageSettings = onOpenStorageSettings,
                onOpenAbout = onOpenAbout,
            )
        }
    }
}

@Composable
private fun LandscapeNavRail(
    activeTab: VnaTab,
    themeMode: VnaThemeMode,
    isConnected: Boolean,
    hasAttachedUsb: Boolean,
    thermalStatus: ThermalStatus,
    onSelectTab: (VnaTab) -> Unit,
    onToggleTheme: () -> Unit,
    onScreenshot: () -> Unit,
    exportActions: List<Pair<String, () -> Unit>>,
    onOpenStorageSettings: () -> Unit,
    onLoadSweepFile: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val colors = VnaTheme.colors

    Surface(
        color = colors.surface,
        modifier = Modifier
            .width(64.dp)
            .fillMaxHeight(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 5.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DeviceNavButton(
                isConnected = isConnected,
                hasAttachedUsb = hasAttachedUsb,
                thermal = thermalStatus,
                onClick = { onSelectTab(VnaTab.DEVICE) },
                isLandscapeRail = true,
                modifier = Modifier.fillMaxWidth(),
            )

            HorizontalDivider(color = colors.surfaceBorder)

            ScreenSelectorDropdown(
                activeTab = activeTab,
                onSelectTab = onSelectTab,
                isCompactRail = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.weight(1f))

            NavQuickAccessButtons(
                onScreenshot = onScreenshot,
                exportActions = exportActions,
                onOpenStorageSettings = null,
                isVertical = true,
                onLoadSweepFile = onLoadSweepFile,
            )

            OverflowMenuButton(
                themeMode = themeMode,
                isAboutActive = activeTab == VnaTab.ABOUT,
                onToggleTheme = onToggleTheme,
                onOpenStorageSettings = onOpenStorageSettings,
                onOpenAbout = onOpenAbout,
            )
        }
    }
}

@Composable
private fun ScreenSelectorDropdown(
    activeTab: VnaTab,
    onSelectTab: (VnaTab) -> Unit,
    isCompactRail: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    var menuOpen by remember { mutableStateOf(false) }
    val bgColor = colors.primaryAccent
    val fgColor = colors.onPrimaryAccent
    val label = if (isCompactRail) activeTab.shortTitle else activeTab.title

    Box(modifier = modifier) {
        Surface(
            color = bgColor,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isCompactRail) 44.dp else 40.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { menuOpen = true },
        ) {
            if (isCompactRail) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 2.dp),
                ) {
                    Text(
                        text = label,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = fgColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = null,
                        tint = fgColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp),
                ) {
                    Text(
                        text = label,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = fgColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = null,
                        tint = fgColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
        ) {
            MENU_TABS.forEach { tab ->
                val selected = activeTab == tab
                DropdownMenuItem(
                    text = {
                        Text(
                            text = tab.title,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) colors.primaryAccent else colors.textPrimary,
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onSelectTab(tab)
                    },
                )
                if (tab == VnaTab.DEVICE || tab == VnaTab.CALIBRATION) {
                    HorizontalDivider(color = colors.surfaceBorder)
                }
            }
        }
    }
}

@Composable
private fun DeviceNavButton(
    isConnected: Boolean,
    hasAttachedUsb: Boolean,
    thermal: ThermalStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isLandscapeRail: Boolean = false,
) {
    val colors = VnaTheme.colors
    val dotColor = when {
        isConnected -> colors.secondaryAccent
        hasAttachedUsb -> colors.tertiaryAccent
        else -> colors.textSubtle
    }
    val tempText = thermal.tempC?.let { "${RfFormatters.formatFixed(it, 1)}°C" } ?: "—°C"
    val rateText = ThermalStability.formatCompactRate(thermal.rateCPerMin)
    val tempColor = colors.thermalColor(thermal.state)
    val hasTemp = thermal.tempC != null
    val readoutColor = when {
        !hasTemp || thermal.state == ThermalState.UNKNOWN -> colors.textPrimary
        colors.isDark -> lerp(tempColor, Color.White, 0.35f)
        else -> lerp(tempColor, Color.Black, 0.32f)
    }

    Surface(
        color = colors.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, colors.surfaceBorder),
        modifier = modifier
            .height(if (isLandscapeRail) 56.dp else 42.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() },
    ) {
        if (isLandscapeRail) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 3.dp, vertical = 2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Icon(
                        imageVector = Icons.Rounded.Usb,
                        contentDescription = "Device Info",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(15.dp),
                    )
                    if (thermal.calibrationWarning) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = "Calibration temperature drift warning",
                            tint = colors.thermalCalWarn,
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .width(28.dp)
                        .height(1.dp)
                        .background(colors.surfaceBorder),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = tempText,
                    fontSize = 9.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    color = readoutColor,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = rateText,
                    fontSize = 9.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = readoutColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                        Icon(
                            imageVector = Icons.Rounded.Usb,
                            contentDescription = "Device Info",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    if (thermal.calibrationWarning) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = "Calibration temperature drift warning",
                            tint = colors.thermalCalWarn,
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(22.dp)
                        .background(colors.surfaceBorder),
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = tempText,
                        fontSize = 9.5.sp,
                        lineHeight = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = readoutColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = rateText,
                        fontSize = 10.5.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = readoutColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun OverflowMenuButton(
    themeMode: VnaThemeMode,
    isAboutActive: Boolean,
    onToggleTheme: () -> Unit,
    onOpenStorageSettings: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val colors = VnaTheme.colors
    val isDark = themeMode == VnaThemeMode.DARK
    var menuOpen by remember { mutableStateOf(false) }

    Box {
        Surface(
            color = if (isAboutActive) colors.primaryAccent.copy(alpha = 0.18f) else colors.surfaceVariant,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(
                width = if (isAboutActive) 1.5.dp else 1.dp,
                color = if (isAboutActive) colors.primaryAccent else colors.surfaceBorder,
            ),
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { menuOpen = true },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "More Options",
                    tint = if (isAboutActive) colors.primaryAccent else colors.textPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
        ) {
            DropdownMenuItem(
                text = {
                    Text(if (isDark) "Sunlight Light Mode" else "Night Dark Mode")
                },
                leadingIcon = {
                    Icon(
                        imageVector = if (isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = null,
                        tint = if (isDark) colors.tertiaryAccent else colors.primaryAccent,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    menuOpen = false
                    onToggleTheme()
                },
            )
            DropdownMenuItem(
                text = { Text("Storage Folders…") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    menuOpen = false
                    onOpenStorageSettings()
                },
            )
            HorizontalDivider(color = colors.surfaceBorder)
            DropdownMenuItem(
                text = {
                    Text(
                        text = "About",
                        fontWeight = if (isAboutActive) FontWeight.Bold else FontWeight.Normal,
                        color = if (isAboutActive) colors.primaryAccent else colors.textPrimary,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = if (isAboutActive) colors.primaryAccent else colors.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    menuOpen = false
                    onOpenAbout()
                },
            )
        }
    }
}

private fun buildContextualExports(
    tab: VnaTab,
    hasS11Sweep: Boolean,
    hasS21Sweep: Boolean,
    viewModel: VnaViewModel,
): List<Pair<String, () -> Unit>> = when (tab) {
    VnaTab.DEVICE -> listOf(
        "Export Calibration JSON" to viewModel::saveCalibrationJson,
    )
    VnaTab.S11 -> listOf(
        "Save S11 CSV" to viewModel::saveS11Csv,
        "Save Touchstone (.s1p)" to viewModel::saveS11Touchstone,
    )
    VnaTab.S21 -> listOf(
        "Save S21 CSV" to viewModel::saveS21Csv,
    )
    VnaTab.CALIBRATION -> listOf(
        "Export Calibration JSON" to viewModel::saveCalibrationJson,
    )
    VnaTab.ANTENNA_CHECK -> listOf(
        "Save Antenna CSV" to viewModel::saveAntennaCsv,
        "Save Touchstone (.s1p)" to viewModel::saveAntennaTouchstone,
    )
    VnaTab.ABOUT -> emptyList()
    else -> buildList {
        if (hasS11Sweep) {
            add("Save S11 CSV" to viewModel::saveS11Csv)
            add("Save Touchstone (.s1p)" to viewModel::saveS11Touchstone)
        }
        if (hasS21Sweep) {
            add("Save S21 CSV" to viewModel::saveS21Csv)
        }
        add("Export Calibration JSON" to viewModel::saveCalibrationJson)
    }
}

@Preview(name = "Portrait Nav Strip (Device Info + dT)", device = Devices.PHONE)
@Composable
private fun PortraitNavStripPinnedCablePreview() {
    VnaTheme(darkTheme = true) {
        PortraitNavStrip(
            activeTab = VnaTab.DEVICE,
            themeMode = VnaThemeMode.DARK,
            isConnected = true,
            hasAttachedUsb = false,
            thermalStatus = ThermalStatus(
                tempC = 47.0,
                state = ThermalState.STABLE,
                rateCPerMin = 0.08,
            ),
            onSelectTab = {},
            onToggleTheme = {},
            onScreenshot = {},
            exportActions = emptyList(),
            onOpenStorageSettings = {},
            onLoadSweepFile = {},
            onOpenAbout = {},
        )
    }
}

@Preview(name = "Portrait Nav Strip (Device Info + dT Light)", device = Devices.PHONE)
@Composable
private fun PortraitNavStripLightPreview() {
    VnaTheme(darkTheme = false) {
        PortraitNavStrip(
            activeTab = VnaTab.DEVICE,
            themeMode = VnaThemeMode.LIGHT,
            isConnected = true,
            hasAttachedUsb = false,
            thermalStatus = ThermalStatus(
                tempC = 47.0,
                state = ThermalState.STABLE,
                rateCPerMin = 0.08,
            ),
            onSelectTab = {},
            onToggleTheme = {},
            onScreenshot = {},
            exportActions = emptyList(),
            onOpenStorageSettings = {},
            onLoadSweepFile = {},
            onOpenAbout = {},
        )
    }
}

@Preview(name = "Landscape Nav Rail (dT + Temp)", device = "spec:width=120dp,height=420dp,dpi=320")
@Composable
private fun LandscapeNavRailPreview() {
    VnaTheme(darkTheme = true) {
        Row {
            LandscapeNavRail(
                activeTab = VnaTab.S11,
                themeMode = VnaThemeMode.DARK,
                isConnected = true,
                hasAttachedUsb = false,
                thermalStatus = ThermalStatus(
                    tempC = 26.5,
                    state = ThermalState.WARMING,
                    rateCPerMin = 2.45,
                ),
                onSelectTab = {},
                onToggleTheme = {},
                onScreenshot = {},
                exportActions = emptyList(),
                onOpenStorageSettings = {},
                onLoadSweepFile = {},
                onOpenAbout = {},
            )
        }
    }
}
