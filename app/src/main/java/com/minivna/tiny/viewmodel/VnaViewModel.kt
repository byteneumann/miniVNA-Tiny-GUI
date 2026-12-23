package com.minivna.tiny.viewmodel

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.minivna.tiny.client.MiniVnaTinyClient
import com.minivna.tiny.dsp.AntennaCheckAnalysis
import com.minivna.tiny.dsp.CableAnalysisResult
import com.minivna.tiny.dsp.CalScopeMode
import com.minivna.tiny.dsp.CalibrationBlocks
import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.dsp.ComponentResonanceAnalysis
import com.minivna.tiny.dsp.DspConfig
import com.minivna.tiny.dsp.FilterMode
import com.minivna.tiny.dsp.ResonancePoint
import com.minivna.tiny.dsp.RlcPointAnalysis
import com.minivna.tiny.dsp.S11BlockStandardInput
import com.minivna.tiny.dsp.S11Calibration
import com.minivna.tiny.dsp.S11SweepResult
import com.minivna.tiny.dsp.S21BlockStandardInput
import com.minivna.tiny.dsp.S21Calibration
import com.minivna.tiny.dsp.S21FilterAnalysis
import com.minivna.tiny.dsp.S21SweepResult
import com.minivna.tiny.dsp.TinyDsp
import com.minivna.tiny.dsp.TransmissionLineZizl
import com.minivna.tiny.format.RfFormatters
import com.minivna.tiny.protocol.RawScanBlock
import com.minivna.tiny.protocol.ScanMode
import com.minivna.tiny.protocol.TinyProtocol
import com.minivna.tiny.storage.AppPreferences
import com.minivna.tiny.storage.CalibrationProfile
import com.minivna.tiny.storage.CalibrationStorage
import com.minivna.tiny.storage.DEFAULT_GEN_PRESETS
import com.minivna.tiny.storage.ImportedSweep
import com.minivna.tiny.storage.RawCalSet
import com.minivna.tiny.storage.S11BlockRawCal
import com.minivna.tiny.storage.S21BlockRawCal
import com.minivna.tiny.storage.StorageMediaType
import com.minivna.tiny.storage.StorageSettings
import com.minivna.tiny.storage.SweepFileParser
import com.minivna.tiny.storage.VnaFileStorage
import com.minivna.tiny.storage.VnaThemeMode
import com.minivna.tiny.storage.isDefaultGenPreset
import com.minivna.tiny.storage.mergeWithDefaultGenPresets
import com.minivna.tiny.transport.SimCalStandard
import com.minivna.tiny.transport.SimulatedVnaTransport
import com.minivna.tiny.transport.UsbOtgEvent
import com.minivna.tiny.transport.UsbOtgFtdiTransport
import com.minivna.tiny.transport.UsbOtgMonitor
import com.minivna.tiny.transport.VirtualDut
import com.minivna.tiny.transport.VnaTransport
import com.minivna.tiny.transport.WireLogDir
import com.minivna.tiny.transport.WireLogEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class VnaTab(val shortTitle: String, val title: String) {
    DEVICE("Device", "Device Info"),
    S11("S11", "S11 Reflection"),
    S21("S21", "S21 Transmission"),
    CALIBRATION("Cal", "Calibration"),
    CABLE("Cable", "Cable Length"),
    RLC_ZIZL("RLC", "RLC Analysis"),
    GENERATOR("Gen", "CW Generator"),
    ANTENNA_CHECK("Ant", "Antenna Check"),
    MULTIBAND("Bands", "Multi-Band"),
    ABOUT("About", "About"),
}

enum class ConnectionKind {
    NONE,
    USB,
    SIM,
}

enum class S11TraceKey(
    val shortLabel: String,
    val label: String,
) {
    RETURN_LOSS("RL", "RL (dB)"),
    SWR("SWR", "SWR"),
    R("R", "R (Ω)"),
    X("X", "X (Ω)"),
    Z_MAG("|Z|", "|Z| (Ω)"),
    PHASE("φ", "Phase (°)"),
    RAW_MAG("Raw", "Raw |I+jQ|"),
}

enum class S21TraceKey(
    val shortLabel: String,
    val label: String,
) {
    TRANSMISSION_LOSS("S21", "S21 (dB)"),
    PHASE("φ", "Phase (°)"),
    R("Rs", "Series Rs (Ω)"),
    X("Xs", "Series Xs (Ω)"),
    Z_MAG("|Z|", "Series |Z| (Ω)"),
    RAW_MAG("Raw", "Raw |I+jQ|"),
}

enum class CableMeasureMode(val label: String) {
    LENGTH("Measure Length (given VF)"),
    VELOCITY_FACTOR("Find Velocity Factor (given Length)"),
}

data class ScanProgressUiState(
    val isScanning: Boolean = false,
    val progressPct: Float = 0f,
    val calActiveStandardLabel: String? = null,
)

data class ThermalUiState(
    val status: ThermalStatus = ThermalStatus(),
    val history: List<TempSample> = emptyList(),
)

data class VnaUiState(
    val activeTab: VnaTab = VnaTab.DEVICE,
    val themeMode: VnaThemeMode = VnaThemeMode.DARK,
    val storageSettings: StorageSettings = StorageSettings(),
    val s11PortraitViewMode: PlotViewMode = PlotViewMode.SPLIT,
    val s11LandscapeViewMode: PlotViewMode = PlotViewMode.PLOT,
    val rlcDisplayMode: RlcDisplayMode = RlcDisplayMode.SPLIT,
    val connectionKind: ConnectionKind = ConnectionKind.NONE,
    val connectionHint: String? = null,
    val attachedUsbDeviceCount: Int = 0,
    val selectedVirtualDut: VirtualDut = VirtualDut.ANTENNA_145MHZ,
    val firmware: String = "—",
    val supplyV: Double? = null,
    val thermalStatus: ThermalStatus = ThermalStatus(),
    val thermalHistory: List<TempSample> = emptyList(),
    val sweepProgressPct: Float = 0f,
    val isScanning: Boolean = false,
    val continuousMode: ScanMode? = null,
    val continuousTarget: VnaTab? = null,

    // Calibration & DSP
    val dspConfig: DspConfig = DspConfig(),
    val rawCal: RawCalSet = RawCalSet(),
    val s11Cal: S11Calibration? = null,
    val s21Cal: S21Calibration? = null,
    val s11CalPendingApply: Boolean = false,
    val s21CalPendingApply: Boolean = false,
    val calS11StartMhz: String = "1",
    val calS11StopMhz: String = "3000",
    val calS11Steps: String = CalibrationBlocks.DEFAULT_POINTS_PER_BLOCK.toString(),
    val calS11Overscans: String = CalibrationBlocks.DEFAULT_OVERSCANS.toString(),
    val calS11SelectedBlockIds: Set<String> = CalibrationBlocks.ALL_IDS,
    val calS21StartMhz: String = "1",
    val calS21StopMhz: String = "3000",
    val calS21Steps: String = CalibrationBlocks.DEFAULT_POINTS_PER_BLOCK.toString(),
    val calS21Overscans: String = CalibrationBlocks.DEFAULT_OVERSCANS.toString(),
    val calS21SelectedBlockIds: Set<String> = CalibrationBlocks.ALL_IDS,
    val calActiveStandardLabel: String? = null,
    val autoCalStatus: String = "Ready once S11 SOL for VHF (100–300 MHz) is captured.",
    val isAutoCalRunning: Boolean = false,

    // S11 (HF 1–40 MHz default)
    val s11StartMhz: String = "1",
    val s11StopMhz: String = "40",
    val s11Steps: String = "300",
    val s11Overscans: String = "1",
    val s11ActiveTraces: Set<S11TraceKey> = setOf(S11TraceKey.RETURN_LOSS, S11TraceKey.SWR),
    val s11Sweep: S11SweepResult? = null,
    val s11PreviousSweep: S11SweepResult? = null,
    val s11ShowCompare: Boolean = false,
    val s11Resonances: List<ResonancePoint> = emptyList(),
    val showResonanceMarkers: Boolean = true,
    val s11SwrScaleMode: SwrScaleMode = SwrScaleMode.AUTO,
    val s11DbScaleMode: DbScaleMode = DbScaleMode.AUTO,
    val s11OhmScaleMode: ImpedanceScaleMode = ImpedanceScaleMode.AUTO,
    val s11Markers: Map<Int, Int> = mapOf(1 to 0),
    val s11ActiveMarkerId: Int = 1,
    val s11MinSwrMarkerId: Int? = null,

    // S21 (HF 1–40 MHz default)
    val s21StartMhz: String = "1",
    val s21StopMhz: String = "40",
    val s21Steps: String = "300",
    val s21Overscans: String = "1",
    val s21ActiveTraces: Set<S21TraceKey> = setOf(S21TraceKey.TRANSMISSION_LOSS, S21TraceKey.PHASE),
    val s21Sweep: S21SweepResult? = null,
    val s21PreviousSweep: S21SweepResult? = null,
    val s21ShowCompare: Boolean = false,
    val s21FilterAnalysis: S21FilterAnalysis? = null,
    val s21DbScaleMode: DbScaleMode = DbScaleMode.AUTO,
    val s21OhmScaleMode: ImpedanceScaleMode = ImpedanceScaleMode.AUTO,
    val s21Markers: Map<Int, Int> = mapOf(1 to 0),
    val s21ActiveMarkerId: Int = 1,

    // RLC & ZIZL
    val rlcStartMhz: String = "1",
    val rlcStopMhz: String = "150",
    val rlcSteps: String = "400",
    val rlcOverscans: String = "1",
    val rlcSweep: S11SweepResult? = null,
    val rlcResonances: List<ResonancePoint> = emptyList(),
    val rlcPointAnalysis: RlcPointAnalysis? = null,
    val rlcResonanceAnalysis: ComponentResonanceAnalysis? = null,
    val rlcMarkers: Map<Int, Int> = mapOf(1 to 0),
    val rlcActiveMarkerId: Int = 1,
    val zizlEnabled: Boolean = false,
    val zizlPresetId: String = "rg58",
    val zizlLenM: String = "0.0",
    val zizlZ0Hf: String = "50.0",
    val zizlVfHf: String = "0.66",
    val zizlK0: String = "0.131",
    val zizlK1: String = "1.148",
    val zizlK2: String = "0.0033",
    val zizlM1Measured: Complex? = null,
    val zizlM1Deembedded: Complex? = null,
    val zizlS11M1Measured: Complex? = null,
    val zizlS11M1Deembedded: Complex? = null,

    // Cable
    val cableStartMhz: String = "1",
    val cableStopMhz: String = "120",
    val cableSteps: String = "800",
    val cableMode: CableMeasureMode = CableMeasureMode.LENGTH,
    val cableVf: String = "0.66",
    val cableKnownLenM: String = "3.5",
    val cableSmoothLoss: Boolean = true,
    val cableSweep: S11SweepResult? = null,
    val cableResult: CableAnalysisResult? = null,

    // CW Generator
    val genFreqMhz: String = "145.500",
    val genActive: Boolean = false,
    val genActiveFreqHz: Long? = null,
    val genPresetsMhz: List<Double> = DEFAULT_GEN_PRESETS,

    // Antenna Check
    val antennaBandId: String? = "2m",
    val antennaStartMhz: String = "144",
    val antennaStopMhz: String = "146",
    val antennaSteps: String = "200",
    val antennaOverscans: String = "1",
    val antennaSweep: S11SweepResult? = null,
    val antennaPreviousSweep: S11SweepResult? = null,
    val antennaShowCompare: Boolean = false,
    val antennaResonances: List<ResonancePoint> = emptyList(),
    val antennaAnalysis: AntennaCheckAnalysis? = null,
    val antennaSwrScaleMode: SwrScaleMode = SwrScaleMode.MAX_6,
    val antennaOhmScaleMode: ImpedanceScaleMode = ImpedanceScaleMode.AUTO,
    val antennaDbScaleMode: DbScaleMode = DbScaleMode.AUTO,
    val antennaShowX: Boolean = true,
    val antennaShowRl: Boolean = false,
    val antennaMarkers: Map<Int, Int> = mapOf(1 to 0),
    val antennaActiveMarkerId: Int = 1,
    val antennaMinSwrMarkerId: Int? = 1,

    // Multi-Band SWR summary
    val multiBandSelectedIds: Set<String> = AmateurBands.DEFAULT_MULTIBAND_IDS,
    val multiBandSteps: String = "51",
    val multiBandOkThreshold: String = "2.0",
    val multiBandResults: Map<String, MultiBandEntryResult> = emptyMap(),
    val multiBandScanningBandId: String? = null,
    val isMultiBandRunning: Boolean = false,

    val statusMessage: String? = null,
) {
    val isZizlActive: Boolean
        get() = zizlEnabled && (RfFormatters.parseDecimalOrNull(zizlLenM) ?: 0.0) > 1e-12
}

class VnaViewModel(application: Application) : AndroidViewModel(application) {

    private val isDebugBuild: Boolean =
        (application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private val _uiState = MutableStateFlow(VnaUiState())
    val uiState: StateFlow<VnaUiState> = _uiState.asStateFlow()

    private val _themeMode = MutableStateFlow(VnaThemeMode.DARK)
    val themeMode: StateFlow<VnaThemeMode> = _themeMode.asStateFlow()

    private val _scanProgress = MutableStateFlow(ScanProgressUiState())
    val scanProgress: StateFlow<ScanProgressUiState> = _scanProgress.asStateFlow()

    private val _thermalUiState = MutableStateFlow(ThermalUiState())
    val thermalUiState: StateFlow<ThermalUiState> = _thermalUiState.asStateFlow()

    private val usbMonitor = UsbOtgMonitor(application)
    private val appPrefs = AppPreferences(application)
    private val calFile = VnaFileStorage.defaultCalibrationFile(application)

    private val connectionMutex = Mutex()
    private val calFileMutex = Mutex()

    @Volatile
    private var transport: VnaTransport? = null
    @Volatile
    private var client: MiniVnaTinyClient? = null
    private var connectedUsbDeviceId: Int? = null
    private var connectJob: Job? = null
    private var logCollectorJob: Job? = null
    private var activeSweepJob: Job? = null
    private var genJob: Job? = null
    private var recomputeJob: Job? = null
    private var tempPollJob: Job? = null
    private var saveWriterJob: Job? = null
    @Volatile
    private var pendingProfileToSave: CalibrationProfile? = null

    val orientationTracker = OrientationRestoreTracker()
    private var pendingUsbConnectDevice: UsbDevice? = null
    private var thermalSessionStartMs: Long? = null
    private val tempHistory = mutableListOf<TempSample>()

    private var lastS11Raw: RawScanBlock? = null
    private var lastS11BaseSweep: S11SweepResult? = null
    private var lastS21Raw: RawScanBlock? = null
    private var lastRlcRaw: RawScanBlock? = null
    private var lastRlcBaseSweep: S11SweepResult? = null
    private var lastCableRaw: RawScanBlock? = null
    private var lastAntennaRaw: RawScanBlock? = null
    private var stashedNonSimRawCal: RawCalSet? = null
    private var simRawCal: RawCalSet = RawCalSet()
    private var appliedRawCal: RawCalSet = RawCalSet()

    private var lastNonAboutTab: VnaTab = VnaTab.DEVICE

    private inline fun updateUiState(transform: (VnaUiState) -> VnaUiState) {
        var nextState: VnaUiState? = null
        _uiState.update { current ->
            transform(current).also { nextState = it }
        }
        nextState?.let { st ->
            _themeMode.value = st.themeMode
            _scanProgress.value = ScanProgressUiState(
                isScanning = st.isScanning,
                progressPct = st.sweepProgressPct,
                calActiveStandardLabel = st.calActiveStandardLabel,
            )
            _thermalUiState.value = ThermalUiState(
                status = st.thermalStatus,
                history = st.thermalHistory,
            )
        }
    }

    init {
        val savedS11Traces = appPrefs.loadS11TraceNames()?.mapNotNull { name ->
            runCatching { S11TraceKey.valueOf(name) }.getOrNull()
        }?.toSet()
        val savedS21Traces = appPrefs.loadS21TraceNames()?.mapNotNull { name ->
            runCatching { S21TraceKey.valueOf(name) }.getOrNull()
        }?.toSet()
        val savedSwrScale = appPrefs.loadS11SwrScaleName()?.let { name ->
            runCatching { SwrScaleMode.valueOf(name) }.getOrNull()
        }
        val savedS11DbScale = appPrefs.loadS11DbScaleName()?.let { name ->
            runCatching { DbScaleMode.valueOf(name) }.getOrNull()
        }
        val savedS21DbScale = appPrefs.loadS21DbScaleName()?.let { name ->
            runCatching { DbScaleMode.valueOf(name) }.getOrNull()
        }
        val savedS11OhmScale = appPrefs.loadS11OhmScaleName()?.let { name ->
            runCatching { ImpedanceScaleMode.valueOf(name) }.getOrNull()
        }
        val savedS21OhmScale = appPrefs.loadS21OhmScaleName()?.let { name ->
            runCatching { ImpedanceScaleMode.valueOf(name) }.getOrNull()
        }
        val savedAntSwrScale = appPrefs.loadAntennaSwrScaleName()?.let { name ->
            runCatching { SwrScaleMode.valueOf(name) }.getOrNull()
        }
        val savedAntDbScale = appPrefs.loadAntennaDbScaleName()?.let { name ->
            runCatching { DbScaleMode.valueOf(name) }.getOrNull()
        }
        val savedAntOhmScale = appPrefs.loadAntennaOhmScaleName()?.let { name ->
            runCatching { ImpedanceScaleMode.valueOf(name) }.getOrNull()
        }
        val savedAntTrackMinSwr = appPrefs.loadAntennaTrackMinSwr()
        val savedResonances = appPrefs.loadShowResonanceMarkers()
        val savedS11TrackMinSwr = appPrefs.loadS11TrackMinSwr()
        val savedMultiBandIds = appPrefs.loadMultiBandIds()
            ?.filter { id -> AmateurBands.findById(id) != null }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
        val savedCableMode = appPrefs.loadCableModeName()?.let { name ->
            runCatching { CableMeasureMode.valueOf(name) }.getOrNull()
        }
        val savedCableVf = appPrefs.loadCableVf()

        updateUiState {
            it.copy(
                themeMode = appPrefs.loadThemeMode(),
                storageSettings = appPrefs.loadStorageSettings(),
                s11ActiveTraces = savedS11Traces ?: it.s11ActiveTraces,
                s21ActiveTraces = savedS21Traces ?: it.s21ActiveTraces,
                s11SwrScaleMode = savedSwrScale ?: it.s11SwrScaleMode,
                s11DbScaleMode = savedS11DbScale ?: it.s11DbScaleMode,
                s21DbScaleMode = savedS21DbScale ?: it.s21DbScaleMode,
                s11OhmScaleMode = savedS11OhmScale ?: it.s11OhmScaleMode,
                s21OhmScaleMode = savedS21OhmScale ?: it.s21OhmScaleMode,
                antennaSwrScaleMode = savedAntSwrScale ?: it.antennaSwrScaleMode,
                antennaDbScaleMode = savedAntDbScale ?: it.antennaDbScaleMode,
                antennaOhmScaleMode = savedAntOhmScale ?: it.antennaOhmScaleMode,
                antennaMinSwrMarkerId = when (savedAntTrackMinSwr) {
                    true -> 1
                    false -> null
                    null -> it.antennaMinSwrMarkerId
                },
                showResonanceMarkers = savedResonances ?: it.showResonanceMarkers,
                s11MinSwrMarkerId = if (savedS11TrackMinSwr == true) 1 else null,
                multiBandSelectedIds = savedMultiBandIds ?: it.multiBandSelectedIds,
                cableMode = savedCableMode ?: it.cableMode,
                cableVf = savedCableVf ?: it.cableVf,
            )
        }
        loadSavedProfile()
        observeUsbDevices()
    }

    private fun loadSavedProfile() {
        viewModelScope.launch(Dispatchers.IO) {
            val profile = calFileMutex.withLock { CalibrationStorage.loadFromFile(calFile) }
            val isSim = _uiState.value.connectionKind == ConnectionKind.SIM
            if (isSim) {
                stashedNonSimRawCal = profile.rawCal
                updateUiState {
                    it.copy(
                        dspConfig = profile.dspConfig,
                        genPresetsMhz = mergeWithDefaultGenPresets(profile.genPresetsMhz),
                    )
                }
            } else {
                val (s11Cal, s21Cal) = withContext(Dispatchers.Default) {
                    buildS11CalOrNull(profile.rawCal, profile.dspConfig) to
                        buildS21CalOrNull(profile.rawCal, profile.dspConfig)
                }
                appliedRawCal = profile.rawCal
                updateUiState {
                    it.copy(
                        dspConfig = profile.dspConfig,
                        rawCal = profile.rawCal,
                        s11Cal = s11Cal,
                        s21Cal = s21Cal,
                        thermalStatus = evaluateThermalStatus(s11Cal, s21Cal, it.thermalHistory),
                        s11CalPendingApply = false,
                        s21CalPendingApply = false,
                        genPresetsMhz = mergeWithDefaultGenPresets(profile.genPresetsMhz),
                    )
                }
            }
        }
    }

    private fun saveProfileAsync() {
        val st = _uiState.value
        val rawCalToSave = if (st.connectionKind == ConnectionKind.SIM) {
            simRawCal = st.rawCal
            stashedNonSimRawCal ?: RawCalSet()
        } else {
            st.rawCal
        }
        pendingProfileToSave = CalibrationProfile(
            dspConfig = st.dspConfig,
            rawCal = rawCalToSave,
            genPresetsMhz = st.genPresetsMhz,
        )
        if (saveWriterJob?.isActive == true) return
        saveWriterJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val snapshot = pendingProfileToSave ?: break
                pendingProfileToSave = null
                calFileMutex.withLock {
                    runCatching { CalibrationStorage.saveToFile(calFile, snapshot) }
                }
            }
        }
    }

    private fun observeUsbDevices() {
        viewModelScope.launch {
            usbMonitor.attachedDevices.collect { devices ->
                updateUiState { it.copy(attachedUsbDeviceCount = devices.size) }
            }
        }

        viewModelScope.launch {
            usbMonitor.events.collect { event ->
                when (event) {
                    is UsbOtgEvent.PermissionResult -> {
                        val dev = event.device ?: pendingUsbConnectDevice
                        if (event.granted && dev != null) {
                            pendingUsbConnectDevice = null
                            openUsbDevice(dev)
                        } else {
                            pendingUsbConnectDevice = null
                            val msg = "USB permission denied"
                            appendWireLog(WireLogDir.ERR, 0, msg)
                            updateUiState { it.copy(connectionHint = msg, statusMessage = msg) }
                        }
                    }

                    is UsbOtgEvent.DeviceAttached -> {
                        appendWireLog(WireLogDir.SYS, 0, "USB FTDI device attached")
                    }

                    is UsbOtgEvent.DeviceDetached -> {
                        appendWireLog(WireLogDir.SYS, 0, "USB device detached")
                        val cur = _uiState.value
                        val matchesActive = connectedUsbDeviceId == null ||
                            event.device.deviceId == connectedUsbDeviceId
                        if (cur.connectionKind == ConnectionKind.USB && matchesActive) {
                            val wasBusy = cur.isScanning || cur.continuousMode != null || cur.isMultiBandRunning
                            disconnect(detachedMessage = if (wasBusy) "miniVNA Tiny disconnected mid-sweep" else "miniVNA Tiny USB device disconnected")
                        }
                    }
                }
            }
        }
    }

    fun onUsbIntent(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val attached = usbMonitor.refreshDevices()
            val extraDev = runCatching {
                IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            }.getOrNull() ?: return
            val verifiedDev = attached.firstOrNull { it.deviceId == extraDev.deviceId } ?: return
            if (UsbOtgFtdiTransport.isTinyCompatibleDevice(verifiedDev) &&
                _uiState.value.connectionKind == ConnectionKind.NONE
            ) {
                if (usbMonitor.hasPermission(verifiedDev)) {
                    openUsbDevice(verifiedDev)
                } else {
                    pendingUsbConnectDevice = verifiedDev
                    usbMonitor.requestPermission(verifiedDev)
                }
            }
        }
    }

    fun selectTab(tab: VnaTab) {
        val current = _uiState.value.activeTab
        if (tab == VnaTab.ABOUT && current != VnaTab.ABOUT) {
            lastNonAboutTab = current
        } else if (tab != VnaTab.ABOUT) {
            lastNonAboutTab = tab
        }
        updateUiState { it.copy(activeTab = tab) }
    }

    fun navigateBackFromAbout() {
        if (_uiState.value.activeTab == VnaTab.ABOUT) {
            updateUiState { it.copy(activeTab = lastNonAboutTab) }
        }
    }

    fun toggleThemeMode() {
        val next = if (_uiState.value.themeMode == VnaThemeMode.DARK) {
            VnaThemeMode.LIGHT
        } else {
            VnaThemeMode.DARK
        }
        setThemeMode(next)
    }

    fun setThemeMode(mode: VnaThemeMode) {
        updateUiState { it.copy(themeMode = mode) }
        appPrefs.saveThemeMode(mode)
    }

    fun setS11ViewMode(isLandscape: Boolean, mode: PlotViewMode) {
        updateUiState {
            if (isLandscape) it.copy(s11LandscapeViewMode = mode)
            else it.copy(s11PortraitViewMode = mode)
        }
    }

    fun setRlcDisplayMode(mode: RlcDisplayMode) {
        updateUiState { it.copy(rlcDisplayMode = mode) }
    }

    fun setStorageFolder(mediaType: StorageMediaType, treeUri: Uri) {
        val app = getApplication<Application>()
        runCatching {
            app.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val uriString = treeUri.toString()
        val display = VnaFileStorage.describeTreeUri(uriString)
        val updated = _uiState.value.storageSettings.withFolder(mediaType, uriString, display)
        updateUiState { it.copy(storageSettings = updated) }
        appPrefs.saveStorageSettings(updated)
        postLog("${mediaType.label} folder updated")
    }

    fun resetStorageFolder(mediaType: StorageMediaType) {
        val updated = _uiState.value.storageSettings.withFolder(mediaType, null, null)
        updateUiState { it.copy(storageSettings = updated) }
        appPrefs.saveStorageSettings(updated)
        postLog("${mediaType.label}: reset to default")
    }

    fun resetAllStorageToDefault() {
        val updated = StorageSettings()
        updateUiState { it.copy(storageSettings = updated) }
        appPrefs.saveStorageSettings(updated)
        postLog("Storage folders reset to defaults")
    }

    fun saveScreenshot(bitmap: Bitmap, tag: String) {
        val settings = _uiState.value.storageSettings
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val res = VnaFileStorage.saveScreenshotPng(app, bitmap, tag, settings)
            postFileSavedStatus(res.message)
        }
    }

    fun saveS11Csv() {
        val sweep = _uiState.value.s11Sweep ?: run {
            postUserError("No S11 sweep data to export")
            return
        }
        saveComputedTextExport("miniVNA_S11", "csv", "text/csv", StorageMediaType.SWEEP_EXPORTS) {
            TinyDsp.exportS11Csv(sweep)
        }
    }

    fun saveS11Touchstone() {
        val sweep = _uiState.value.s11Sweep ?: run {
            postUserError("No S11 sweep data to export")
            return
        }
        saveComputedTextExport("miniVNA_S11", "s1p", "application/octet-stream", StorageMediaType.SWEEP_EXPORTS) {
            TinyDsp.exportTouchstoneS1p(sweep)
        }
    }

    fun saveS21Csv() {
        val sweep = _uiState.value.s21Sweep ?: run {
            postUserError("No S21 sweep data to export")
            return
        }
        saveComputedTextExport("miniVNA_S21", "csv", "text/csv", StorageMediaType.SWEEP_EXPORTS) {
            TinyDsp.exportS21Csv(sweep)
        }
    }

    fun saveAntennaCsv() {
        val sweep = _uiState.value.antennaSweep ?: run {
            postUserError("No antenna sweep data to export")
            return
        }
        saveComputedTextExport("miniVNA_Ant", "csv", "text/csv", StorageMediaType.SWEEP_EXPORTS) {
            TinyDsp.exportS11Csv(sweep)
        }
    }

    fun saveAntennaTouchstone() {
        val sweep = _uiState.value.antennaSweep ?: run {
            postUserError("No antenna sweep data to export")
            return
        }
        saveComputedTextExport("miniVNA_Ant", "s1p", "application/octet-stream", StorageMediaType.SWEEP_EXPORTS) {
            TinyDsp.exportTouchstoneS1p(sweep)
        }
    }

    fun saveCalibrationJson() {
        val st = _uiState.value
        val profile = CalibrationProfile(
            dspConfig = st.dspConfig,
            rawCal = st.rawCal,
            genPresetsMhz = st.genPresetsMhz,
        )
        val prefix = CalibrationStorage.buildExportFilenamePrefix(st.rawCal)
        saveComputedTextExport(prefix, "json", "application/json", StorageMediaType.CALIBRATION_EXPORTS) {
            CalibrationStorage.serializeCalibrationJson(profile, pretty = true)
        }
    }

    private fun saveComputedTextExport(
        prefix: String,
        ext: String,
        mimeType: String,
        mediaType: StorageMediaType,
        contentBuilder: () -> String,
    ) {
        val settings = _uiState.value.storageSettings
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val content = withContext(Dispatchers.Default) { contentBuilder() }
            val res = VnaFileStorage.saveTextFile(app, content, prefix, ext, mimeType, settings, mediaType)
            postFileSavedStatus(res.message)
        }
    }

    fun clearThermalHistory() {
        tempHistory.clear()
        thermalSessionStartMs = null
        updateUiState {
            it.copy(
                thermalStatus = ThermalStatus(),
                thermalHistory = emptyList(),
            )
        }
        postLog("Thermal history cleared.")
    }

    fun clearStatusMessage() {
        updateUiState { it.copy(statusMessage = null) }
    }

    private fun postFileSavedStatus(msg: String) {
        updateUiState { it.copy(statusMessage = msg) }
    }

    private fun postUserError(msg: String) {
        postLog(msg, isError = true)
        updateUiState { it.copy(statusMessage = msg) }
    }

    private fun postLog(msg: String, isError: Boolean = false) {
        appendWireLog(if (isError) WireLogDir.ERR else WireLogDir.SYS, 0, msg)
    }

    private fun appendWireLog(dir: WireLogDir, bytes: Int, text: String, hex: String = "") {
        if (!isDebugBuild) return
        appendWireLogEntry(
            WireLogEntry(
                dir = dir,
                bytes = bytes,
                text = text,
                hex = hex,
            ),
        )
    }

    private fun appendWireLogEntry(entry: WireLogEntry) {
        if (!isDebugBuild) return
        val hexPart = if (entry.hex.isNotEmpty()) " [${entry.hex}]" else ""
        val msg = "${entry.dir.name} (${entry.bytes}B): ${entry.text}$hexPart"
        when (entry.dir) {
            WireLogDir.ERR -> Log.e("MiniVnaTiny", msg)
            WireLogDir.SYS -> Log.i("MiniVnaTiny", msg)
            WireLogDir.TX, WireLogDir.RX -> Log.d("MiniVnaTiny", msg)
        }
    }

    private fun attachTransportLogs(tr: VnaTransport) {
        logCollectorJob?.cancel()
        if (!isDebugBuild) return
        logCollectorJob = viewModelScope.launch {
            tr.logFlow.collect { entry ->
                appendWireLogEntry(entry)
            }
        }
    }

    fun connectUsb() {
        val devices = usbMonitor.refreshDevices()
        val dev = devices.firstOrNull()
        if (dev == null) {
            val msg = "No miniVNA Tiny USB FTDI device detected. Plug in via OTG or use Simulator."
            postUserError(msg)
            updateUiState { it.copy(connectionHint = msg) }
            return
        }
        if (!usbMonitor.hasPermission(dev)) {
            pendingUsbConnectDevice = dev
            postLog("Requesting USB permission")
            usbMonitor.requestPermission(dev)
            return
        }
        openUsbDevice(dev)
    }

    private fun openUsbDevice(device: UsbDevice) {
        val prevConnect = connectJob
        connectJob = viewModelScope.launch {
            prevConnect?.cancelAndJoin()
            connectionMutex.withLock {
                disconnectInternal()
                val usbTr = UsbOtgFtdiTransport(usbMonitor.usbManager, device)
                attachTransportLogs(usbTr)
                try {
                    usbTr.connect()
                    val newClient = MiniVnaTinyClient(usbTr)
                    val status = newClient.getDeviceStatus()
                    if (!status.isTiny) {
                        val fwLabel = status.firmware.ifBlank { "empty response" }
                        throw IllegalStateException("Connected USB device is not a miniVNA Tiny (firmware: $fwLabel)")
                    }
                    transport = usbTr
                    client = newClient
                    connectedUsbDeviceId = device.deviceId
                    updateUiState {
                        it.copy(
                            connectionKind = ConnectionKind.USB,
                            connectionHint = null,
                            firmware = status.firmware,
                            supplyV = status.voltageV,
                        )
                    }
                    purgeNonUsbCalibration()
                    recordTemperatureSample(status.tempC)
                    startTemperaturePolling()
                } catch (ce: CancellationException) {
                    withContext(NonCancellable) {
                        runCatching { usbTr.disconnect() }
                    }
                    throw ce
                } catch (e: Exception) {
                    withContext(NonCancellable) {
                        runCatching { usbTr.disconnect() }
                    }
                    transport = null
                    client = null
                    connectedUsbDeviceId = null
                    val msg = "USB connect failed: ${e.message ?: "unknown error"}"
                    updateUiState { it.copy(connectionKind = ConnectionKind.NONE, connectionHint = msg, statusMessage = msg) }
                    appendWireLog(WireLogDir.ERR, 0, msg)
                }
            }
        }
    }

    fun connectSimulator() {
        val prevConnect = connectJob
        connectJob = viewModelScope.launch {
            prevConnect?.cancelAndJoin()
            connectionMutex.withLock {
                disconnectInternal()
                val currentRaw = _uiState.value.rawCal
                val currentSimOnly = currentRaw.filterSource("sim")
                val simTr = SimulatedVnaTransport().apply {
                    virtualDut = _uiState.value.selectedVirtualDut
                }
                attachTransportLogs(simTr)
                try {
                    simTr.connect()
                    val newClient = MiniVnaTinyClient(simTr)
                    transport = simTr
                    client = newClient
                    connectedUsbDeviceId = null
                    stashedNonSimRawCal = currentRaw
                    if (!simRawCal.hasAny() && currentSimOnly.hasAny()) {
                        simRawCal = currentSimOnly
                    }
                    val activeSimRaw = simRawCal
                    appliedRawCal = activeSimRaw
                    val cfg = _uiState.value.dspConfig
                    val (simS11Cal, simS21Cal) = withContext(Dispatchers.Default) {
                        buildS11CalOrNull(activeSimRaw, cfg) to buildS21CalOrNull(activeSimRaw, cfg)
                    }
                    updateUiState {
                        it.copy(
                            connectionKind = ConnectionKind.SIM,
                            connectionHint = null,
                            rawCal = activeSimRaw,
                            s11Cal = simS11Cal,
                            s21Cal = simS21Cal,
                            thermalStatus = evaluateThermalStatus(simS11Cal, simS21Cal, it.thermalHistory),
                            s11CalPendingApply = false,
                            s21CalPendingApply = false,
                        )
                    }
                    if (currentRaw.hasAny() && !currentSimOnly.hasAny()) {
                        postLog("Paused saved USB calibration in Simulator mode (use Auto-Cal Sim to calibrate Simulator).")
                    }
                    refreshDeviceInfo()
                    startTemperaturePolling()
                } catch (ce: CancellationException) {
                    stashedNonSimRawCal = null
                    withContext(NonCancellable) {
                        runCatching { simTr.disconnect() }
                    }
                    throw ce
                } catch (e: Exception) {
                    stashedNonSimRawCal = null
                    val msg = "Simulator error: ${e.message ?: "unknown error"}"
                    updateUiState { it.copy(connectionHint = msg, statusMessage = msg) }
                    appendWireLog(WireLogDir.ERR, 0, msg)
                }
            }
        }
    }

    fun disconnect(detachedMessage: String? = null) {
        val prevConnect = connectJob
        connectJob = viewModelScope.launch {
            prevConnect?.cancelAndJoin()
            connectionMutex.withLock {
                disconnectInternal(detachedMessage)
            }
        }
    }

    private suspend fun disconnectInternal(detachedMessage: String? = null) {
        val wasSim = _uiState.value.connectionKind == ConnectionKind.SIM
        val wasGenActive = _uiState.value.genActive
        val sweepToJoin = activeSweepJob
        activeSweepJob = null
        sweepToJoin?.cancelAndJoin()
        genJob?.cancelAndJoin()
        genJob = null
        resetTemperatureTracking()
        val activeClient = client
        val activeTr = transport
        if (wasGenActive && activeClient != null && activeTr?.isConnected == true) {
            withContext(NonCancellable) {
                runCatching { activeClient.stopGenerator() }
            }
        }
        withContext(NonCancellable) {
            runCatching { activeTr?.disconnect() }
        }
        logCollectorJob?.cancel()
        logCollectorJob = null
        client = null
        transport = null
        connectedUsbDeviceId = null
        val restoredRaw = if (wasSim) {
            simRawCal = _uiState.value.rawCal
            val r = stashedNonSimRawCal ?: RawCalSet()
            stashedNonSimRawCal = null
            r
        } else {
            null
        }
        val cfg = _uiState.value.dspConfig
        if (wasSim) {
            appliedRawCal = restoredRaw ?: RawCalSet()
        }
        val (restoredS11Cal, restoredS21Cal) = if (restoredRaw != null) {
            withContext(Dispatchers.Default) {
                buildS11CalOrNull(restoredRaw, cfg) to buildS21CalOrNull(restoredRaw, cfg)
            }
        } else {
            null to null
        }
        updateUiState {
            it.copy(
                connectionKind = ConnectionKind.NONE,
                connectionHint = detachedMessage,
                statusMessage = detachedMessage ?: it.statusMessage,
                rawCal = restoredRaw ?: it.rawCal,
                s11Cal = if (wasSim) restoredS11Cal else it.s11Cal,
                s21Cal = if (wasSim) restoredS21Cal else it.s21Cal,
                s11CalPendingApply = if (wasSim) false else it.s11CalPendingApply,
                s21CalPendingApply = if (wasSim) false else it.s21CalPendingApply,
                firmware = "—",
                supplyV = null,
                thermalStatus = ThermalStatus(),
                thermalHistory = emptyList(),
                isScanning = false,
                continuousMode = null,
                continuousTarget = null,
                isMultiBandRunning = false,
                multiBandScanningBandId = null,
                calActiveStandardLabel = null,
                genActive = false,
                genActiveFreqHz = null,
                sweepProgressPct = 0f,
                isAutoCalRunning = false,
            )
        }
    }

    private fun evaluateThermalStatus(
        s11Cal: S11Calibration?,
        s21Cal: S21Calibration?,
        history: List<TempSample>,
    ): ThermalStatus = ThermalStability.evaluate(
        history = history,
        s11CalTempC = s11Cal?.calTempC,
        s21CalTempC = s21Cal?.calTempC,
    )

    private fun recordTemperatureSample(tempC: Double?, nowMs: Long = SystemClock.elapsedRealtime()) {
        if (tempC == null || !tempC.isFinite()) return
        val updated = ThermalStability.appendSample(tempHistory, nowMs, tempC)
        tempHistory.clear()
        tempHistory.addAll(updated)
        if (thermalSessionStartMs == null) {
            thermalSessionStartMs = tempHistory.firstOrNull()?.timestampMs
        }
        val status = evaluateThermalStatus(_uiState.value.s11Cal, _uiState.value.s21Cal, updated)
        val elapsedSec = ((nowMs - (thermalSessionStartMs ?: nowMs)).coerceAtLeast(0L)) / 1000.0
        // Intentional production telemetry kept active in release builds per owner decision.
        Log.i("MiniVnaThermal", ThermalStability.formatConsoleLogLine(elapsedSec, status))
        updateUiState {
            it.copy(
                thermalStatus = status,
                thermalHistory = tempHistory.toList(),
            )
        }
    }

    private fun resetTemperatureTracking() {
        tempPollJob?.cancel()
        tempPollJob = null
        thermalSessionStartMs = null
        tempHistory.clear()
    }

    private fun startTemperaturePolling() {
        tempPollJob?.cancel()
        tempPollJob = viewModelScope.launch {
            while (isActive) {
                delay(10_000L)
                val c = client ?: break
                val st = _uiState.value
                if (!st.isScanning && st.continuousMode == null && !st.isMultiBandRunning && !st.isAutoCalRunning && !st.genActive) {
                    val reading = try {
                        c.getTemperature()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        null
                    }
                    reading?.let { recordTemperatureSample(it.tempC) }
                }
            }
        }
    }

    fun refreshDeviceInfo(showFeedback: Boolean = false) {
        val c = client
        if (c == null) {
            if (showFeedback) {
                postUserError("Connect device or simulator first.")
            }
            return
        }
        viewModelScope.launch {
            try {
                val status = c.getDeviceStatus()
                updateUiState {
                    it.copy(
                        firmware = status.firmware,
                        supplyV = status.voltageV,
                    )
                }
                recordTemperatureSample(status.tempC)
                if (showFeedback) {
                    postLog(
                        "Info: ${status.firmware} · ${RfFormatters.formatFixed(status.voltageV, 2)}V · ${RfFormatters.formatFixed(status.tempC, 1)}°C",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val msg = "Status check failed: ${e.message ?: "unknown error"}"
                postUserError(msg)
            }
        }
    }

    fun setVirtualDut(dut: VirtualDut) {
        updateUiState { it.copy(selectedVirtualDut = dut) }
        val tr = transport
        if (tr is SimulatedVnaTransport) {
            tr.virtualDut = dut
            postLog("Simulator Virtual DUT -> ${dut.id}")
        }
    }

    private suspend fun purgeNonUsbCalibration() {
        val st = _uiState.value
        val filtered = st.rawCal.filterSource("usb")
        val droppedRaw = filtered != st.rawCal
        val (s11Cal, s21Cal) = withContext(Dispatchers.Default) {
            val s11 = if (droppedRaw) buildS11CalOrNull(filtered, st.dspConfig) else st.s11Cal?.takeIf { it.source == "usb" }
            val s21 = if (droppedRaw) buildS21CalOrNull(filtered, st.dspConfig) else st.s21Cal?.takeIf { it.source == "usb" }
            s11 to s21
        }
        val droppedCal = (st.s11Cal != null && s11Cal == null) || (st.s21Cal != null && s21Cal == null)
        if (droppedRaw || droppedCal) {
            appliedRawCal = filtered
            updateUiState {
                it.copy(
                    rawCal = filtered,
                    s11Cal = s11Cal,
                    s21Cal = s21Cal,
                    thermalStatus = evaluateThermalStatus(s11Cal, s21Cal, it.thermalHistory),
                    s11CalPendingApply = false,
                    s21CalPendingApply = false,
                )
            }
            postLog("Discarded non-USB calibration data for real device. Re-run calibration.")
            saveProfileAsync()
        }
    }

    private fun buildS11CalOrNull(rawCal: RawCalSet, cfg: DspConfig): S11Calibration? = when (rawCal.s11Mode) {
        CalScopeMode.BLOCKS -> {
            val inputs = CalibrationBlocks.ALL.mapNotNull { def ->
                val blk = rawCal.s11Blocks[def.id] ?: return@mapNotNull null
                val o = blk.open ?: return@mapNotNull null
                val s = blk.short ?: return@mapNotNull null
                val l = blk.load ?: return@mapNotNull null
                S11BlockStandardInput(blockId = def.id, open = o, short = s, load = l)
            }
            TinyDsp.buildS11CalibrationFromBlocks(inputs, cfg)
        }
        CalScopeMode.CUSTOM -> {
            val custom = rawCal.s11Custom
            val o = custom.open
            val s = custom.short
            val l = custom.load
            if (o == null || s == null || l == null) null
            else TinyDsp.buildS11CalibrationPoints(o, s, l, cfg)
        }
    }

    private fun buildS21CalOrNull(rawCal: RawCalSet, cfg: DspConfig): S21Calibration? = when (rawCal.s21Mode) {
        CalScopeMode.BLOCKS -> {
            val inputs = CalibrationBlocks.ALL.mapNotNull { def ->
                val blk = rawCal.s21Blocks[def.id] ?: return@mapNotNull null
                val t = blk.topen ?: return@mapNotNull null
                val l = blk.loop ?: return@mapNotNull null
                S21BlockStandardInput(blockId = def.id, topen = t, loop = l)
            }
            TinyDsp.buildS21CalibrationFromBlocks(inputs, cfg)
        }
        CalScopeMode.CUSTOM -> {
            val custom = rawCal.s21Custom
            val t = custom.topen
            val l = custom.loop
            if (t == null || l == null) null
            else TinyDsp.buildS21CalibrationPoints(t, l, cfg)
        }
    }

    private fun rebuildCalibrationsAndRecompute(
        forceApplyS11: Boolean = false,
        forceApplyS21: Boolean = false,
    ) {
        val prev = recomputeJob
        recomputeJob = viewModelScope.launch {
            prev?.cancelAndJoin()
            val st = _uiState.value
            val shouldApplyS11 = forceApplyS11 || (!st.s11CalPendingApply && st.s11Cal != null)
            val shouldApplyS21 = forceApplyS21 || (!st.s21CalPendingApply && st.s21Cal != null)
            val (s11Cal, s21Cal) = withContext(Dispatchers.Default) {
                val c11 = if (shouldApplyS11) buildS11CalOrNull(st.rawCal, st.dspConfig) else st.s11Cal
                val c21 = if (shouldApplyS21) buildS21CalOrNull(st.rawCal, st.dspConfig) else st.s21Cal
                c11 to c21
            }
            if (shouldApplyS11 || shouldApplyS21) {
                appliedRawCal = appliedRawCal.copy(
                    s11Mode = if (shouldApplyS11) st.rawCal.s11Mode else appliedRawCal.s11Mode,
                    s11Blocks = if (shouldApplyS11) st.rawCal.s11Blocks else appliedRawCal.s11Blocks,
                    s11Custom = if (shouldApplyS11) st.rawCal.s11Custom else appliedRawCal.s11Custom,
                    s21Mode = if (shouldApplyS21) st.rawCal.s21Mode else appliedRawCal.s21Mode,
                    s21Blocks = if (shouldApplyS21) st.rawCal.s21Blocks else appliedRawCal.s21Blocks,
                    s21Custom = if (shouldApplyS21) st.rawCal.s21Custom else appliedRawCal.s21Custom,
                )
            }
            updateUiState {
                it.copy(
                    s11Cal = s11Cal,
                    s21Cal = s21Cal,
                    thermalStatus = evaluateThermalStatus(s11Cal, s21Cal, it.thermalHistory),
                    s11CalPendingApply = if (shouldApplyS11) false else it.s11CalPendingApply,
                    s21CalPendingApply = if (shouldApplyS21) false else it.s21CalPendingApply,
                )
            }
            recomputeCachedSweepsNow()
            saveProfileAsync()
        }
    }

    private fun scheduleRecomputeCachedSweeps() {
        val prev = recomputeJob
        recomputeJob = viewModelScope.launch {
            prev?.cancelAndJoin()
            recomputeCachedSweepsNow()
        }
    }

    private suspend fun recomputeCachedSweepsNow() {
        val st = _uiState.value
        val rawS11 = lastS11Raw
        val rawS21 = lastS21Raw
        val rawRlc = lastRlcRaw
        val rawCable = lastCableRaw
        val rawAnt = lastAntennaRaw

        val computed = withContext(Dispatchers.Default) {
            val s11Base = rawS11?.let { TinyDsp.computeS11Sweep(it, st.s11Cal, st.dspConfig) }
            val s11Sweep = s11Base?.let { applyZizlToSweep(it, st) }
            val s11Resonances = s11Sweep?.let { TinyDsp.detectS11Resonances(it.samples) }

            val s21Sweep = rawS21?.let { TinyDsp.computeS21Sweep(it, st.s21Cal, st.dspConfig) }
            val s21Filter = s21Sweep?.let { TinyDsp.analyzeS21Filter(it.samples) }

            val rlcBase = rawRlc?.let { TinyDsp.computeS11Sweep(it, st.s11Cal, st.dspConfig) }
            val rlcProcessed = rlcBase?.let { applyZizlToSweep(it, st) }
            val rlcResonances = rlcProcessed?.let { TinyDsp.detectS11Resonances(it.samples) }
            val rlcRes = rlcProcessed?.let { TinyDsp.analyzeComponentAndResonance(it.samples) }

            val cableSweep = rawCable?.let { TinyDsp.computeS11Sweep(it, st.s11Cal, st.dspConfig) }
            val cableRes = cableSweep?.let {
                val isLen = st.cableMode == CableMeasureMode.LENGTH
                TinyDsp.analyzeCable(
                    samples = it.samples,
                    velocityFactor = RfFormatters.parseDecimalOrNull(st.cableVf) ?: 0.66,
                    knownLengthM = if (isLen) null else (RfFormatters.parseDecimalOrNull(st.cableKnownLenM) ?: 1.0),
                    smoothLoss = st.cableSmoothLoss,
                )
            }

            val antBase = rawAnt?.let { TinyDsp.computeS11Sweep(it, st.s11Cal, st.dspConfig) }
            val antSweep = antBase?.let { applyZizlToSweep(it, st) }
            val antResonances = antSweep?.let { TinyDsp.detectS11Resonances(it.samples) }
            val antAnalysis = antSweep?.let { TinyDsp.analyzeAntennaCheck(it.samples, 2.0) }

            Triple(
                Triple(s11Base to s11Sweep, s11Resonances, s21Sweep to s21Filter),
                Triple(rlcBase to rlcProcessed, rlcResonances to rlcRes, cableSweep to cableRes),
                Triple(antSweep, antResonances, antAnalysis),
            )
        }

        val (s11S21, rlcCable, antAll) = computed
        val (s11Pair, s11Resonances, s21Pair) = s11S21
        val (s11Base, s11Sweep) = s11Pair
        val (s21Sweep, s21Filter) = s21Pair
        val (rlcPair, rlcMeta, cablePair) = rlcCable
        val (rlcBase, rlcProcessed) = rlcPair
        val (rlcResonances, rlcRes) = rlcMeta
        val (cableSweep, cableRes) = cablePair
        val (antSweep, antResonances, antAnalysis) = antAll

        if (s11Base != null) lastS11BaseSweep = s11Base
        if (rlcBase != null) lastRlcBaseSweep = rlcBase

        updateUiState { cur ->
            val nextS11Markers = if (s11Sweep != null) {
                applyMinSwrTracking(cur.s11Markers, cur.s11MinSwrMarkerId, s11Sweep.samples)
            } else {
                cur.s11Markers
            }
            val nextAntMarkers = if (antSweep != null) {
                applyMinSwrTracking(cur.antennaMarkers, cur.antennaMinSwrMarkerId, antSweep.samples)
            } else {
                cur.antennaMarkers
            }
            val s11Idx = activeMarkerIdx(nextS11Markers, cur.s11ActiveMarkerId, s11Sweep ?: cur.s11Sweep)
            val rlcIdx = activeMarkerIdx(cur.rlcMarkers, cur.rlcActiveMarkerId, rlcProcessed ?: cur.rlcSweep)
            val rlcPt = rlcIdx?.let { idx -> (rlcProcessed ?: cur.rlcSweep)?.samples?.getOrNull(idx)?.let(TinyDsp::analyzeRlcAtPoint) }
            cur.copy(
                s11Sweep = s11Sweep ?: cur.s11Sweep,
                s11Resonances = s11Resonances ?: cur.s11Resonances,
                s11Markers = nextS11Markers,
                zizlS11M1Measured = if (s11Base != null) s11Idx?.let { s11Base.samples.getOrNull(it)?.let { p -> Complex(p.r, p.x) } } else cur.zizlS11M1Measured,
                zizlS11M1Deembedded = if (s11Sweep != null) s11Idx?.let { s11Sweep.samples.getOrNull(it)?.let { p -> Complex(p.r, p.x) } } else cur.zizlS11M1Deembedded,
                s21Sweep = s21Sweep ?: cur.s21Sweep,
                s21FilterAnalysis = s21Filter ?: cur.s21FilterAnalysis,
                rlcSweep = rlcProcessed ?: cur.rlcSweep,
                rlcResonances = rlcResonances ?: cur.rlcResonances,
                rlcPointAnalysis = rlcPt ?: cur.rlcPointAnalysis,
                rlcResonanceAnalysis = rlcRes ?: cur.rlcResonanceAnalysis,
                zizlM1Measured = if (rlcBase != null) rlcIdx?.let { rlcBase.samples.getOrNull(it)?.let { p -> Complex(p.r, p.x) } } else cur.zizlM1Measured,
                zizlM1Deembedded = if (rlcProcessed != null) rlcIdx?.let { rlcProcessed.samples.getOrNull(it)?.let { p -> Complex(p.r, p.x) } } else cur.zizlM1Deembedded,
                cableSweep = cableSweep ?: cur.cableSweep,
                cableResult = cableRes ?: cur.cableResult,
                antennaSweep = antSweep ?: cur.antennaSweep,
                antennaResonances = antResonances ?: cur.antennaResonances,
                antennaAnalysis = antAnalysis ?: cur.antennaAnalysis,
                antennaMarkers = nextAntMarkers,
            )
        }
    }

    private fun activeMarkerIdx(markers: Map<Int, Int>, activeId: Int, sweep: S11SweepResult?): Int? {
        if (sweep == null || sweep.samples.isEmpty()) return null
        return (markers[activeId] ?: markers.values.firstOrNull())?.takeIf { it in sweep.samples.indices }
    }

    private fun updateS11MarkerDerivedState(cur: VnaUiState): VnaUiState {
        val sweep = cur.s11Sweep ?: return cur
        val idx = activeMarkerIdx(cur.s11Markers, cur.s11ActiveMarkerId, sweep) ?: return cur
        val basePt = (lastS11BaseSweep ?: sweep).samples.getOrNull(idx)
        val effPt = sweep.samples.getOrNull(idx)
        return cur.copy(
            zizlS11M1Measured = basePt?.let { Complex(it.r, it.x) },
            zizlS11M1Deembedded = effPt?.let { Complex(it.r, it.x) },
        )
    }

    private fun updateRlcMarkerDerivedState(cur: VnaUiState): VnaUiState {
        val sweep = cur.rlcSweep ?: return cur
        val idx = activeMarkerIdx(cur.rlcMarkers, cur.rlcActiveMarkerId, sweep) ?: return cur
        val basePt = (lastRlcBaseSweep ?: sweep).samples.getOrNull(idx)
        val effPt = sweep.samples.getOrNull(idx)
        return cur.copy(
            rlcPointAnalysis = effPt?.let(TinyDsp::analyzeRlcAtPoint),
            zizlM1Measured = basePt?.let { Complex(it.r, it.x) },
            zizlM1Deembedded = effPt?.let { Complex(it.r, it.x) },
        )
    }

    private fun applyZizlToSweep(sweep: S11SweepResult, st: VnaUiState): S11SweepResult {
        if (!st.zizlEnabled) return sweep
        val lenM = RfFormatters.parseDecimalOrNull(st.zizlLenM) ?: 0.0
        if (lenM <= 1e-12) return sweep
        val lenFt = lenM * TransmissionLineZizl.FEET_PER_METER
        val k0Ft = TransmissionLineZizl.kPer100MTo100Ft(RfFormatters.parseDecimalOrNull(st.zizlK0) ?: 0.0)
        val k1Ft = TransmissionLineZizl.kPer100MTo100Ft(RfFormatters.parseDecimalOrNull(st.zizlK1) ?: 0.0)
        val k2Ft = TransmissionLineZizl.kPer100MTo100Ft(RfFormatters.parseDecimalOrNull(st.zizlK2) ?: 0.0)
        return TransmissionLineZizl.deembedS11Sweep(
            sweep = sweep,
            lenFt = lenFt,
            z0Hf = (RfFormatters.parseDecimalOrNull(st.zizlZ0Hf) ?: 50.0).takeIf { it > 0.0 } ?: 50.0,
            vfHf = (RfFormatters.parseDecimalOrNull(st.zizlVfHf) ?: 0.66).takeIf { it in 0.01..1.0 } ?: 0.66,
            k0 = k0Ft,
            k1 = k1Ft,
            k2 = k2Ft,
            z0Ref = st.dspConfig.z0,
        )
    }

    private fun requireConnectedClient(): MiniVnaTinyClient? {
        val c = client
        val tr = transport
        if (c == null || tr == null || !tr.isConnected) {
            postUserError("Connect to miniVNA Tiny via USB OTG or Simulator first.")
            return null
        }
        return c
    }

    private fun launchExclusiveSweep(block: suspend CoroutineScope.(Job) -> Unit): Job =
        launchExclusiveJob(
            scope = viewModelScope,
            getCurrent = { activeSweepJob },
            setCurrent = { activeSweepJob = it },
            onBeforeStart = { updateUiState { it.copy(genActive = false, genActiveFreqHz = null) } },
            block = block,
        )

    private suspend fun executeSingleScan(
        c: MiniVnaTinyClient,
        mode: ScanMode,
        startMhzStr: String,
        stopMhzStr: String,
        stepsStr: String,
        overscansStr: String,
        ownerJob: Job? = null,
    ): RawScanBlock? {
        val startMhz = RfFormatters.parseDecimalOrNull(startMhzStr)
        val stopMhz = RfFormatters.parseDecimalOrNull(stopMhzStr)
        val numSamples = stepsStr.trim().toIntOrNull()
        val overscans = (overscansStr.trim().toIntOrNull() ?: 1).coerceIn(1, 16)
        if (startMhz == null || stopMhz == null || numSamples == null) {
            postUserError("Invalid numeric sweep parameters")
            return null
        }
        val startHz = TinyProtocol.clampFrequencyHz(startMhz * 1e6)
        val stopHz = TinyProtocol.clampFrequencyHz(stopMhz * 1e6)
        if (stopHz <= startHz) {
            postUserError("Stop frequency must be greater than Start frequency.")
            return null
        }
        val clampedSteps = numSamples.coerceIn(2, TinyProtocol.SAFE_MAX_SAMPLES)

        updateUiState {
            it.copy(
                isScanning = true,
                sweepProgressPct = 0f,
                genActive = false,
                genActiveFreqHz = null,
            )
        }

        return try {
            val raw = c.scan(
                mode = mode,
                startHz = startHz,
                stopHz = stopHz,
                numSamples = clampedSteps,
                overscans = overscans,
                freqCorrection = _uiState.value.dspConfig.freqCorrection,
                parkAfterScan = true,
            ) { pct, _, _ ->
                updateUiState {
                    it.copy(sweepProgressPct = (pct / 100.0).toFloat().coerceIn(0f, 1f))
                }
            }

            if (raw.tempC.isFinite()) {
                recordTemperatureSample(raw.tempC)
            }
            updateUiState {
                it.copy(
                    supplyV = raw.supplyV ?: it.supplyV,
                    sweepProgressPct = 1f,
                    isScanning = false,
                )
            }
            if (isDebugBuild && raw.samples.isNotEmpty()) {
                val n = raw.samples.size
                val mid = n / 2
                fun fmtPt(idx: Int): String {
                    val s = raw.samples[idx]
                    return "#$idx(I=${s.i.roundToInt()},Q=${s.q.roundToInt()},|.|=${hypot(s.i, s.q).roundToInt()})"
                }
                appendWireLog(WireLogDir.SYS, 0, "${mode.name} $n pts: ${fmtPt(0)} ${fmtPt(mid)} ${fmtPt(n - 1)}")
            }
            raw
        } catch (ce: CancellationException) {
            if (ownerJob == null || activeSweepJob === ownerJob) {
                updateUiState { it.copy(isScanning = false, sweepProgressPct = 0f) }
            }
            throw ce
        } catch (e: Exception) {
            if (ownerJob == null || activeSweepJob === ownerJob) {
                updateUiState { it.copy(isScanning = false, sweepProgressPct = 0f) }
            }
            postUserError(e.message ?: "Scan error")
            null
        }
    }

    // --- S11 Controls ---

    fun updateS11Params(
        startMhz: String? = null,
        stopMhz: String? = null,
        steps: String? = null,
        overscans: String? = null,
    ) {
        updateUiState {
            it.copy(
                s11StartMhz = startMhz ?: it.s11StartMhz,
                s11StopMhz = stopMhz ?: it.s11StopMhz,
                s11Steps = steps ?: it.s11Steps,
                s11Overscans = overscans ?: it.s11Overscans,
            )
        }
    }

    fun toggleS11Trace(key: S11TraceKey) {
        var updatedNames: Set<String> = emptySet()
        updateUiState { st ->
            val next = if (key in st.s11ActiveTraces) st.s11ActiveTraces - key else st.s11ActiveTraces + key
            updatedNames = next.map { it.name }.toSet()
            st.copy(s11ActiveTraces = next)
        }
        appPrefs.saveS11TraceNames(updatedNames)
    }

    private fun clampMarkers(markers: Map<Int, Int>, sampleCount: Int): Map<Int, Int> {
        if (sampleCount <= 0) return mapOf(1 to 0)
        val last = sampleCount - 1
        return markers.mapValues { (_, idx) -> idx.coerceIn(0, last) }
            .ifEmpty { mapOf(1 to 0) }
    }

    fun cycleS11SwrScale() {
        val next = _uiState.value.s11SwrScaleMode.next()
        updateUiState { it.copy(s11SwrScaleMode = next) }
        appPrefs.saveS11SwrScaleName(next.name)
    }

    fun cycleS11DbScale() {
        val next = _uiState.value.s11DbScaleMode.next()
        updateUiState { it.copy(s11DbScaleMode = next) }
        appPrefs.saveS11DbScaleName(next.name)
    }

    fun cycleS21DbScale() {
        val next = _uiState.value.s21DbScaleMode.next()
        updateUiState { it.copy(s21DbScaleMode = next) }
        appPrefs.saveS21DbScaleName(next.name)
    }

    fun cycleS11OhmScale() {
        val next = _uiState.value.s11OhmScaleMode.next()
        updateUiState { it.copy(s11OhmScaleMode = next) }
        appPrefs.saveS11OhmScaleName(next.name)
    }

    fun cycleS21OhmScale() {
        val next = _uiState.value.s21OhmScaleMode.next()
        updateUiState { it.copy(s21OhmScaleMode = next) }
        appPrefs.saveS21OhmScaleName(next.name)
    }

    fun cycleAntennaSwrScale() {
        val next = _uiState.value.antennaSwrScaleMode.next()
        updateUiState { it.copy(antennaSwrScaleMode = next) }
        appPrefs.saveAntennaSwrScaleName(next.name)
    }

    fun cycleAntennaDbScale() {
        val next = _uiState.value.antennaDbScaleMode.next()
        updateUiState { it.copy(antennaDbScaleMode = next) }
        appPrefs.saveAntennaDbScaleName(next.name)
    }

    fun cycleAntennaOhmScale() {
        val next = _uiState.value.antennaOhmScaleMode.next()
        updateUiState { it.copy(antennaOhmScaleMode = next) }
        appPrefs.saveAntennaOhmScaleName(next.name)
    }

    fun toggleShowResonanceMarkers() {
        val next = !_uiState.value.showResonanceMarkers
        updateUiState { it.copy(showResonanceMarkers = next) }
        appPrefs.saveShowResonanceMarkers(next)
    }

    fun moveS11Marker(markerId: Int, index: Int) {
        updateUiState { st ->
            val maxIdx = ((st.s11Sweep?.samples?.size ?: 1) - 1).coerceAtLeast(0)
            val updatedMarkers = moveMarkerIfAllowed(
                markers = st.s11Markers,
                markerId = markerId,
                index = index,
                maxIndex = maxIdx,
                lockedMarkerId = st.s11MinSwrMarkerId,
            ) ?: return@updateUiState st
            updateS11MarkerDerivedState(
                st.copy(
                    s11Markers = updatedMarkers,
                    s11ActiveMarkerId = markerId.coerceIn(1, 4),
                ),
            )
        }
    }

    fun selectS11ActiveMarker(markerId: Int) {
        updateUiState { st ->
            val (nextMarkers, nextActive) = selectMarkerEntry(st.s11Markers, markerId, st.s11Sweep?.samples?.size ?: 0)
            updateS11MarkerDerivedState(st.copy(s11Markers = nextMarkers, s11ActiveMarkerId = nextActive))
        }
    }

    fun addS11Marker() {
        updateUiState { st ->
            val (nextMarkers, nextActive) = addMarkerEntry(st.s11Markers, st.s11Sweep?.samples?.size ?: 0)
                ?: return@updateUiState st
            updateS11MarkerDerivedState(st.copy(s11Markers = nextMarkers, s11ActiveMarkerId = nextActive))
        }
    }

    fun removeS11Marker(markerId: Int) {
        var clearedTracking = false
        updateUiState { st ->
            val (remaining, nextActive) = removeMarkerEntry(st.s11Markers, st.s11ActiveMarkerId, markerId)
                ?: return@updateUiState st
            val nextMinSwrId = if (st.s11MinSwrMarkerId == markerId) {
                clearedTracking = true
                null
            } else {
                st.s11MinSwrMarkerId
            }
            updateS11MarkerDerivedState(
                st.copy(
                    s11Markers = remaining,
                    s11ActiveMarkerId = nextActive,
                    s11MinSwrMarkerId = nextMinSwrId,
                ),
            )
        }
        if (clearedTracking) appPrefs.saveS11TrackMinSwr(false)
    }

    fun toggleS11TrackMinSwr() {
        var nextTrackedId: Int? = null
        updateUiState { st ->
            val nextId = toggleMinSwrMarkerId(st.s11MinSwrMarkerId, st.s11ActiveMarkerId)
            nextTrackedId = nextId
            val samples = st.s11Sweep?.samples.orEmpty()
            val updatedMarkers = if (nextId != null && samples.isNotEmpty()) {
                applyMinSwrTracking(st.s11Markers, nextId, samples)
            } else {
                st.s11Markers
            }
            updateS11MarkerDerivedState(st.copy(s11MinSwrMarkerId = nextId, s11Markers = updatedMarkers))
        }
        appPrefs.saveS11TrackMinSwr(nextTrackedId != null)
    }

    fun toggleS11Compare() {
        updateUiState { st ->
            if (st.s11ShowCompare) {
                st.copy(s11ShowCompare = false)
            } else {
                val prev = st.s11PreviousSweep ?: st.s11Sweep
                if (prev != null) st.copy(s11PreviousSweep = prev, s11ShowCompare = true)
                else st
            }
        }
    }

    fun runS11Sweep() {
        val c = requireConnectedClient() ?: return
        launchExclusiveSweep { self ->
            val st = _uiState.value
            val raw = executeSingleScan(c, ScanMode.S11, st.s11StartMhz, st.s11StopMhz, st.s11Steps, st.s11Overscans, self)
                ?: return@launchExclusiveSweep
            lastS11Raw = raw
            val curState = _uiState.value
            val (baseSweep, sweep, resonances) = withContext(Dispatchers.Default) {
                val base = TinyDsp.computeS11Sweep(raw, curState.s11Cal, curState.dspConfig)
                val eff = applyZizlToSweep(base, curState)
                Triple(base, eff, TinyDsp.detectS11Resonances(eff.samples))
            }
            lastS11BaseSweep = baseSweep
            updateUiState { cur ->
                val markers = applyMinSwrTracking(cur.s11Markers, cur.s11MinSwrMarkerId, sweep.samples)
                val idx = activeMarkerIdx(markers, cur.s11ActiveMarkerId, sweep)
                cur.copy(
                    s11PreviousSweep = cur.s11Sweep ?: cur.s11PreviousSweep,
                    s11Sweep = sweep,
                    s11Resonances = resonances,
                    s11Markers = markers,
                    zizlS11M1Measured = idx?.let { baseSweep.samples.getOrNull(it)?.let { p -> Complex(p.r, p.x) } },
                    zizlS11M1Deembedded = idx?.let { sweep.samples.getOrNull(it)?.let { p -> Complex(p.r, p.x) } },
                )
            }
        }
    }

    fun startContinuousS11() {
        val c = requireConnectedClient() ?: return
        if (_uiState.value.continuousMode != null) return
        launchExclusiveSweep { self ->
            updateUiState { cur ->
                cur.copy(
                    continuousMode = ScanMode.S11,
                    continuousTarget = VnaTab.S11,
                    s11PreviousSweep = cur.s11Sweep ?: cur.s11PreviousSweep,
                )
            }
            try {
                while (isActive && _uiState.value.continuousMode == ScanMode.S11 && transport?.isConnected == true) {
                    val st = _uiState.value
                    val raw = executeSingleScan(c, ScanMode.S11, st.s11StartMhz, st.s11StopMhz, st.s11Steps, st.s11Overscans, self)
                        ?: break
                    lastS11Raw = raw
                    val curState = _uiState.value
                    val (baseSweep, sweep, resonances) = withContext(Dispatchers.Default) {
                        val base = TinyDsp.computeS11Sweep(raw, curState.s11Cal, curState.dspConfig)
                        val eff = applyZizlToSweep(base, curState)
                        Triple(base, eff, TinyDsp.detectS11Resonances(eff.samples))
                    }
                    lastS11BaseSweep = baseSweep
                    updateUiState { cur ->
                        val markers = applyMinSwrTracking(cur.s11Markers, cur.s11MinSwrMarkerId, sweep.samples)
                        val idx = activeMarkerIdx(markers, cur.s11ActiveMarkerId, sweep)
                        cur.copy(
                            s11PreviousSweep = cur.s11PreviousSweep ?: cur.s11Sweep,
                            s11Sweep = sweep,
                            s11Resonances = resonances,
                            s11Markers = markers,
                            zizlS11M1Measured = idx?.let { baseSweep.samples.getOrNull(it)?.let { p -> Complex(p.r, p.x) } },
                            zizlS11M1Deembedded = idx?.let { sweep.samples.getOrNull(it)?.let { p -> Complex(p.r, p.x) } },
                        )
                    }
                    delay(80L)
                }
            } finally {
                if (activeSweepJob === self) {
                    updateUiState { it.copy(continuousMode = null, continuousTarget = null, isScanning = false) }
                }
            }
        }
    }

    fun stopSweep() {
        val job = activeSweepJob
        activeSweepJob = null
        job?.cancel()
        updateUiState {
            it.copy(
                continuousMode = null,
                continuousTarget = null,
                isMultiBandRunning = false,
                multiBandScanningBandId = null,
                calActiveStandardLabel = null,
                isScanning = false,
                isAutoCalRunning = false,
                sweepProgressPct = 0f,
            )
        }
    }

    // --- S21 Controls ---

    fun updateS21Params(
        startMhz: String? = null,
        stopMhz: String? = null,
        steps: String? = null,
        overscans: String? = null,
    ) {
        updateUiState {
            it.copy(
                s21StartMhz = startMhz ?: it.s21StartMhz,
                s21StopMhz = stopMhz ?: it.s21StopMhz,
                s21Steps = steps ?: it.s21Steps,
                s21Overscans = overscans ?: it.s21Overscans,
            )
        }
    }

    fun toggleS21Trace(key: S21TraceKey) {
        var updatedNames: Set<String> = emptySet()
        updateUiState { st ->
            val next = if (key in st.s21ActiveTraces) st.s21ActiveTraces - key else st.s21ActiveTraces + key
            updatedNames = next.map { it.name }.toSet()
            st.copy(s21ActiveTraces = next)
        }
        appPrefs.saveS21TraceNames(updatedNames)
    }

    fun moveS21Marker(markerId: Int, index: Int) {
        updateUiState { st ->
            val maxIdx = ((st.s21Sweep?.samples?.size ?: 1) - 1).coerceAtLeast(0)
            val id = markerId.coerceIn(1, 4)
            st.copy(
                s21Markers = st.s21Markers + (id to index.coerceIn(0, maxIdx)),
                s21ActiveMarkerId = id,
            )
        }
    }

    fun selectS21ActiveMarker(markerId: Int) {
        updateUiState { st ->
            val (nextMarkers, nextActive) = selectMarkerEntry(st.s21Markers, markerId, st.s21Sweep?.samples?.size ?: 0)
            st.copy(s21Markers = nextMarkers, s21ActiveMarkerId = nextActive)
        }
    }

    fun addS21Marker() {
        updateUiState { st ->
            val (nextMarkers, nextActive) = addMarkerEntry(st.s21Markers, st.s21Sweep?.samples?.size ?: 0)
                ?: return@updateUiState st
            st.copy(s21Markers = nextMarkers, s21ActiveMarkerId = nextActive)
        }
    }

    fun removeS21Marker(markerId: Int) {
        updateUiState { st ->
            val (remaining, nextActive) = removeMarkerEntry(st.s21Markers, st.s21ActiveMarkerId, markerId)
                ?: return@updateUiState st
            st.copy(s21Markers = remaining, s21ActiveMarkerId = nextActive)
        }
    }

    fun toggleS21Compare() {
        updateUiState { st ->
            if (st.s21ShowCompare) {
                st.copy(s21ShowCompare = false)
            } else {
                val prev = st.s21PreviousSweep ?: st.s21Sweep
                if (prev != null) st.copy(s21PreviousSweep = prev, s21ShowCompare = true)
                else st
            }
        }
    }

    fun runS21Sweep() {
        val c = requireConnectedClient() ?: return
        launchExclusiveSweep { self ->
            val st = _uiState.value
            val raw = executeSingleScan(c, ScanMode.S21, st.s21StartMhz, st.s21StopMhz, st.s21Steps, st.s21Overscans, self)
                ?: return@launchExclusiveSweep
            lastS21Raw = raw
            val curState = _uiState.value
            val (sweep, flt) = withContext(Dispatchers.Default) {
                val sw = TinyDsp.computeS21Sweep(raw, curState.s21Cal, curState.dspConfig)
                sw to TinyDsp.analyzeS21Filter(sw.samples)
            }
            updateUiState { cur ->
                cur.copy(
                    s21PreviousSweep = cur.s21Sweep ?: cur.s21PreviousSweep,
                    s21Sweep = sweep,
                    s21FilterAnalysis = flt,
                    s21Markers = clampMarkers(cur.s21Markers, sweep.samples.size),
                )
            }
        }
    }

    fun startContinuousS21() {
        val c = requireConnectedClient() ?: return
        if (_uiState.value.continuousMode != null) return
        launchExclusiveSweep { self ->
            updateUiState { cur ->
                cur.copy(
                    continuousMode = ScanMode.S21,
                    continuousTarget = VnaTab.S21,
                    s21PreviousSweep = cur.s21Sweep ?: cur.s21PreviousSweep,
                )
            }
            try {
                while (isActive && _uiState.value.continuousMode == ScanMode.S21 && transport?.isConnected == true) {
                    val st = _uiState.value
                    val raw = executeSingleScan(c, ScanMode.S21, st.s21StartMhz, st.s21StopMhz, st.s21Steps, st.s21Overscans, self)
                        ?: break
                    lastS21Raw = raw
                    val curState = _uiState.value
                    val (sweep, flt) = withContext(Dispatchers.Default) {
                        val sw = TinyDsp.computeS21Sweep(raw, curState.s21Cal, curState.dspConfig)
                        sw to TinyDsp.analyzeS21Filter(sw.samples)
                    }
                    updateUiState { cur ->
                        cur.copy(
                            s21PreviousSweep = cur.s21PreviousSweep ?: cur.s21Sweep,
                            s21Sweep = sweep,
                            s21FilterAnalysis = flt,
                            s21Markers = clampMarkers(cur.s21Markers, sweep.samples.size),
                        )
                    }
                    delay(80L)
                }
            } finally {
                if (activeSweepJob === self) {
                    updateUiState { it.copy(continuousMode = null, continuousTarget = null, isScanning = false) }
                }
            }
        }
    }

    // --- Antenna Check Controls ---

    fun selectAntennaBand(band: AmateurBandDef) {
        updateUiState {
            it.copy(
                antennaBandId = band.id,
                antennaStartMhz = band.startMhzText,
                antennaStopMhz = band.stopMhzText,
            )
        }
    }

    fun updateAntennaParams(
        startMhz: String? = null,
        stopMhz: String? = null,
        steps: String? = null,
        overscans: String? = null,
    ) {
        updateUiState { cur ->
            val nextStart = startMhz ?: cur.antennaStartMhz
            val nextStop = stopMhz ?: cur.antennaStopMhz
            val matched = AmateurBands.findMatchingRange(nextStart, nextStop)
            cur.copy(
                antennaBandId = matched?.id,
                antennaStartMhz = nextStart,
                antennaStopMhz = nextStop,
                antennaSteps = steps ?: cur.antennaSteps,
                antennaOverscans = overscans ?: cur.antennaOverscans,
            )
        }
    }

    fun toggleAntennaShowX() {
        updateUiState { st ->
            val next = !st.antennaShowX
            st.copy(
                antennaShowX = next,
                antennaShowRl = if (next) false else st.antennaShowRl,
            )
        }
    }

    fun toggleAntennaShowRl() {
        updateUiState { st ->
            val next = !st.antennaShowRl
            st.copy(
                antennaShowRl = next,
                antennaShowX = if (next) false else st.antennaShowX,
            )
        }
    }

    fun toggleAntennaCompare() {
        updateUiState { st ->
            if (st.antennaShowCompare) {
                st.copy(antennaShowCompare = false)
            } else {
                val prev = st.antennaPreviousSweep ?: st.antennaSweep
                if (prev != null) st.copy(antennaPreviousSweep = prev, antennaShowCompare = true)
                else st
            }
        }
    }

    fun toggleAntennaTrackMinSwr() {
        var nextTrackedId: Int? = null
        updateUiState { st ->
            val nextId = toggleMinSwrMarkerId(st.antennaMinSwrMarkerId, st.antennaActiveMarkerId)
            nextTrackedId = nextId
            val samples = st.antennaSweep?.samples.orEmpty()
            val updatedMarkers = if (nextId != null && samples.isNotEmpty()) {
                applyMinSwrTracking(st.antennaMarkers, nextId, samples)
            } else {
                st.antennaMarkers
            }
            st.copy(antennaMinSwrMarkerId = nextId, antennaMarkers = updatedMarkers)
        }
        appPrefs.saveAntennaTrackMinSwr(nextTrackedId != null)
    }

    fun selectAntennaActiveMarker(markerId: Int) {
        updateUiState { st ->
            val (nextMarkers, nextActive) = selectMarkerEntry(st.antennaMarkers, markerId, st.antennaSweep?.samples?.size ?: 0)
            st.copy(antennaMarkers = nextMarkers, antennaActiveMarkerId = nextActive)
        }
    }

    fun moveAntennaMarker(markerId: Int, index: Int) {
        updateUiState { st ->
            val maxIdx = ((st.antennaSweep?.samples?.size ?: 1) - 1).coerceAtLeast(0)
            val updatedMarkers = moveMarkerIfAllowed(
                markers = st.antennaMarkers,
                markerId = markerId,
                index = index,
                maxIndex = maxIdx,
                lockedMarkerId = st.antennaMinSwrMarkerId,
            ) ?: return@updateUiState st
            st.copy(antennaMarkers = updatedMarkers, antennaActiveMarkerId = markerId.coerceIn(1, 4))
        }
    }

    fun addAntennaMarker() {
        updateUiState { st ->
            val (nextMarkers, nextActive) = addMarkerEntry(st.antennaMarkers, st.antennaSweep?.samples?.size ?: 0)
                ?: return@updateUiState st
            st.copy(antennaMarkers = nextMarkers, antennaActiveMarkerId = nextActive)
        }
    }

    fun removeAntennaMarker(markerId: Int) {
        var clearedTracking = false
        updateUiState { st ->
            val (remaining, nextActive) = removeMarkerEntry(st.antennaMarkers, st.antennaActiveMarkerId, markerId)
                ?: return@updateUiState st
            val nextMinSwrId = if (st.antennaMinSwrMarkerId == markerId) {
                clearedTracking = true
                null
            } else {
                st.antennaMinSwrMarkerId
            }
            st.copy(
                antennaMarkers = remaining,
                antennaActiveMarkerId = nextActive,
                antennaMinSwrMarkerId = nextMinSwrId,
            )
        }
        if (clearedTracking) appPrefs.saveAntennaTrackMinSwr(false)
    }

    fun runAntennaCheckSweep() {
        val c = requireConnectedClient() ?: return
        launchExclusiveSweep { self ->
            val st = _uiState.value
            val raw = executeSingleScan(c, ScanMode.S11, st.antennaStartMhz, st.antennaStopMhz, st.antennaSteps, st.antennaOverscans, self)
                ?: return@launchExclusiveSweep
            lastAntennaRaw = raw
            val curState = _uiState.value
            val (sweep, analysis, resonances) = withContext(Dispatchers.Default) {
                val base = TinyDsp.computeS11Sweep(raw, curState.s11Cal, curState.dspConfig)
                val eff = applyZizlToSweep(base, curState)
                Triple(eff, TinyDsp.analyzeAntennaCheck(eff.samples, 2.0), TinyDsp.detectS11Resonances(eff.samples))
            }
            updateUiState { cur ->
                val markers = applyMinSwrTracking(cur.antennaMarkers, cur.antennaMinSwrMarkerId, sweep.samples)
                cur.copy(
                    antennaPreviousSweep = cur.antennaSweep ?: cur.antennaPreviousSweep,
                    antennaSweep = sweep,
                    antennaAnalysis = analysis,
                    antennaResonances = resonances,
                    antennaMarkers = markers,
                )
            }
        }
    }

    fun startContinuousAntennaCheck() {
        val c = requireConnectedClient() ?: return
        if (_uiState.value.continuousMode != null) return
        launchExclusiveSweep { self ->
            updateUiState { cur ->
                cur.copy(
                    continuousMode = ScanMode.S11,
                    continuousTarget = VnaTab.ANTENNA_CHECK,
                    antennaPreviousSweep = cur.antennaSweep ?: cur.antennaPreviousSweep,
                )
            }
            try {
                while (isActive && _uiState.value.continuousTarget == VnaTab.ANTENNA_CHECK && transport?.isConnected == true) {
                    val st = _uiState.value
                    val raw = executeSingleScan(c, ScanMode.S11, st.antennaStartMhz, st.antennaStopMhz, st.antennaSteps, st.antennaOverscans, self)
                        ?: break
                    lastAntennaRaw = raw
                    val curState = _uiState.value
                    val (sweep, analysis, resonances) = withContext(Dispatchers.Default) {
                        val base = TinyDsp.computeS11Sweep(raw, curState.s11Cal, curState.dspConfig)
                        val eff = applyZizlToSweep(base, curState)
                        Triple(eff, TinyDsp.analyzeAntennaCheck(eff.samples, 2.0), TinyDsp.detectS11Resonances(eff.samples))
                    }
                    updateUiState { cur ->
                        val markers = applyMinSwrTracking(cur.antennaMarkers, cur.antennaMinSwrMarkerId, sweep.samples)
                        cur.copy(
                            antennaPreviousSweep = cur.antennaPreviousSweep ?: cur.antennaSweep,
                            antennaSweep = sweep,
                            antennaAnalysis = analysis,
                            antennaResonances = resonances,
                            antennaMarkers = markers,
                        )
                    }
                    delay(80L)
                }
            } finally {
                if (activeSweepJob === self) {
                    updateUiState { it.copy(continuousMode = null, continuousTarget = null, isScanning = false) }
                }
            }
        }
    }

    // --- Multi-Band SWR Controls ---

    fun toggleMultiBandSelection(bandId: String) {
        if (AmateurBands.findById(bandId) == null) return
        var updatedIds: Set<String> = emptySet()
        updateUiState { st ->
            val next = if (bandId in st.multiBandSelectedIds) {
                st.multiBandSelectedIds - bandId
            } else {
                st.multiBandSelectedIds + bandId
            }
            updatedIds = next
            st.copy(multiBandSelectedIds = next)
        }
        if (updatedIds.isNotEmpty()) {
            appPrefs.saveMultiBandIds(updatedIds)
        }
    }

    fun applyMultiBandPresetGroup(bandIds: Set<String>) {
        val valid = bandIds.filter { AmateurBands.findById(it) != null }.toSet()
        if (valid.isEmpty()) return
        updateUiState { it.copy(multiBandSelectedIds = valid) }
        appPrefs.saveMultiBandIds(valid)
    }

    fun updateMultiBandConfig(steps: String? = null, okThreshold: String? = null) {
        updateUiState { cur ->
            val nextSteps = steps ?: cur.multiBandSteps
            val nextThresholdText = okThreshold ?: cur.multiBandOkThreshold
            val parsedThreshold = (RfFormatters.parseDecimalOrNull(nextThresholdText) ?: 2.0).coerceAtLeast(1.0)
            val reevaluated = cur.multiBandResults.mapValues { (_, entry) ->
                val updatedAnalysis = TinyDsp.analyzeAntennaCheck(entry.sweep.samples, parsedThreshold) ?: entry.analysis
                entry.copy(analysis = updatedAnalysis, okThresholdSwr = parsedThreshold)
            }
            cur.copy(
                multiBandSteps = nextSteps,
                multiBandOkThreshold = nextThresholdText,
                multiBandResults = reevaluated,
            )
        }
    }

    fun runMultiBandSweep() {
        val c = requireConnectedClient() ?: return
        val stSnapshot = _uiState.value
        val bands = AmateurBands.ALL.filter { it.id in stSnapshot.multiBandSelectedIds }
        if (bands.isEmpty()) {
            postUserError("Select at least one band in Multi-Band setup.")
            return
        }
        val threshold = (RfFormatters.parseDecimalOrNull(stSnapshot.multiBandOkThreshold) ?: 2.0).coerceAtLeast(1.0)
        launchExclusiveSweep { self ->
            updateUiState {
                it.copy(
                    isMultiBandRunning = true,
                    multiBandScanningBandId = bands.first().id,
                    sweepProgressPct = 0f,
                )
            }
            try {
                for ((index, band) in bands.withIndex()) {
                    updateUiState { it.copy(multiBandScanningBandId = band.id) }
                    val raw = executeSingleScan(
                        c = c,
                        mode = ScanMode.S11,
                        startMhzStr = band.startMhzText,
                        stopMhzStr = band.stopMhzText,
                        stepsStr = _uiState.value.multiBandSteps,
                        overscansStr = "1",
                        ownerJob = self,
                    ) ?: break
                    val curState = _uiState.value
                    val entry = withContext(Dispatchers.Default) {
                        val base = TinyDsp.computeS11Sweep(raw, curState.s11Cal, curState.dspConfig)
                        val sweep = applyZizlToSweep(base, curState)
                        val analysis = TinyDsp.analyzeAntennaCheck(sweep.samples, threshold) ?: return@withContext null
                        MultiBandEntryResult(
                            band = band,
                            sweep = sweep,
                            analysis = analysis,
                            okThresholdSwr = threshold,
                        )
                    } ?: continue
                    updateUiState { cur ->
                        cur.copy(
                            multiBandResults = cur.multiBandResults + (band.id to entry),
                            sweepProgressPct = (index + 1).toFloat() / bands.size.toFloat(),
                        )
                    }
                }
            } finally {
                if (activeSweepJob === self) {
                    updateUiState {
                        it.copy(
                            isMultiBandRunning = false,
                            multiBandScanningBandId = null,
                            isScanning = false,
                        )
                    }
                }
            }
        }
    }

    fun openBandInAntennaCheck(band: AmateurBandDef) {
        val result = _uiState.value.multiBandResults[band.id]
        lastAntennaRaw = null
        viewModelScope.launch {
            val resonances = if (result != null) {
                withContext(Dispatchers.Default) { TinyDsp.detectS11Resonances(result.sweep.samples) }
            } else {
                emptyList()
            }
            updateUiState { cur ->
                if (result != null) {
                    val markers = applyMinSwrTracking(
                        markers = mapOf(1 to result.analysis.minSwrIndex),
                        minSwrMarkerId = cur.antennaMinSwrMarkerId,
                        samples = result.sweep.samples,
                    )
                    cur.copy(
                        antennaBandId = band.id,
                        antennaStartMhz = band.startMhzText,
                        antennaStopMhz = band.stopMhzText,
                        antennaSweep = result.sweep,
                        antennaAnalysis = result.analysis,
                        antennaResonances = resonances,
                        antennaMarkers = markers,
                        antennaActiveMarkerId = 1,
                        activeTab = VnaTab.ANTENNA_CHECK,
                    )
                } else {
                    cur.copy(
                        antennaBandId = band.id,
                        antennaStartMhz = band.startMhzText,
                        antennaStopMhz = band.stopMhzText,
                        activeTab = VnaTab.ANTENNA_CHECK,
                    )
                }
            }
        }
    }

    // --- Calibration & DSP Controls ---

    fun updateCalS11Params(
        startMhz: String? = null,
        stopMhz: String? = null,
        steps: String? = null,
        overscans: String? = null,
    ) {
        updateUiState {
            it.copy(
                calS11StartMhz = startMhz ?: it.calS11StartMhz,
                calS11StopMhz = stopMhz ?: it.calS11StopMhz,
                calS11Steps = steps ?: it.calS11Steps,
                calS11Overscans = overscans ?: it.calS11Overscans,
            )
        }
    }

    fun updateCalS21Params(
        startMhz: String? = null,
        stopMhz: String? = null,
        steps: String? = null,
        overscans: String? = null,
    ) {
        updateUiState {
            it.copy(
                calS21StartMhz = startMhz ?: it.calS21StartMhz,
                calS21StopMhz = stopMhz ?: it.calS21StopMhz,
                calS21Steps = steps ?: it.calS21Steps,
                calS21Overscans = overscans ?: it.calS21Overscans,
            )
        }
    }

    fun matchCalS11ToSweepTab() {
        updateUiState {
            it.copy(
                calS11StartMhz = it.s11StartMhz,
                calS11StopMhz = it.s11StopMhz,
                calS11Steps = it.s11Steps,
            )
        }
    }

    fun matchCalS21ToSweepTab() {
        updateUiState {
            it.copy(
                calS21StartMhz = it.s21StartMhz,
                calS21StopMhz = it.s21StopMhz,
                calS21Steps = it.s21Steps,
            )
        }
    }

    fun setCalS11ScopeMode(mode: CalScopeMode) {
        updateUiState { st ->
            if (st.rawCal.s11Mode == mode) return@updateUiState st
            val nextRaw = st.rawCal.copy(s11Mode = mode)
            st.copy(
                rawCal = nextRaw,
                s11CalPendingApply = nextRaw.canApplyS11() || st.s11Cal != null,
            )
        }
        saveProfileAsync()
    }

    fun setCalS21ScopeMode(mode: CalScopeMode) {
        updateUiState { st ->
            if (st.rawCal.s21Mode == mode) return@updateUiState st
            val nextRaw = st.rawCal.copy(s21Mode = mode)
            st.copy(
                rawCal = nextRaw,
                s21CalPendingApply = nextRaw.canApplyS21() || st.s21Cal != null,
            )
        }
        saveProfileAsync()
    }

    fun toggleCalS11Block(blockId: String) {
        if (CalibrationBlocks.findById(blockId) == null) return
        updateUiState { st ->
            val next = if (blockId in st.calS11SelectedBlockIds) {
                st.calS11SelectedBlockIds - blockId
            } else {
                st.calS11SelectedBlockIds + blockId
            }
            st.copy(calS11SelectedBlockIds = next)
        }
    }

    fun toggleCalS21Block(blockId: String) {
        if (CalibrationBlocks.findById(blockId) == null) return
        updateUiState { st ->
            val next = if (blockId in st.calS21SelectedBlockIds) {
                st.calS21SelectedBlockIds - blockId
            } else {
                st.calS21SelectedBlockIds + blockId
            }
            st.copy(calS21SelectedBlockIds = next)
        }
    }

    private suspend fun executeRawCalBlockScan(
        c: MiniVnaTinyClient,
        mode: ScanMode,
        startHz: Long,
        stopHz: Long,
        numSamples: Int,
        overscans: Int,
        parkAfterScan: Boolean,
        batchIndex: Int,
        batchCount: Int,
    ): RawScanBlock {
        val clampedSteps = numSamples.coerceIn(2, TinyProtocol.SAFE_MAX_SAMPLES)
        val clampedOverscans = overscans.coerceIn(1, 16)
        val raw = c.scan(
            mode = mode,
            startHz = startHz,
            stopHz = stopHz,
            numSamples = clampedSteps,
            overscans = clampedOverscans,
            freqCorrection = _uiState.value.dspConfig.freqCorrection,
            parkAfterScan = parkAfterScan,
        ) { pct, _, _ ->
            val blockFrac = (pct / 100.0).toFloat().coerceIn(0f, 1f)
            val overall = if (batchCount > 0) {
                ((batchIndex.toFloat() + blockFrac) / batchCount.toFloat()).coerceIn(0f, 1f)
            } else {
                blockFrac
            }
            updateUiState { it.copy(sweepProgressPct = overall) }
        }
        if (raw.tempC.isFinite()) {
            recordTemperatureSample(raw.tempC)
        }
        updateUiState { it.copy(supplyV = raw.supplyV ?: it.supplyV) }
        return raw
    }

    fun captureS11Standard(kind: String) {
        val label = when (kind) {
            "short" -> "Short"
            "open" -> "Open"
            "load" -> "50Ω Load"
            else -> return
        }
        val stdOverride = when (kind) {
            "open" -> SimCalStandard.OPEN
            "short" -> SimCalStandard.SHORT
            "load" -> SimCalStandard.LOAD
            else -> return
        }
        captureStandard(ScanMode.S11, kind, label, stdOverride)
    }

    fun captureS21Standard(kind: String) {
        val label = when (kind) {
            "topen" -> "Open (Iso)"
            "loop" -> "Loop (Thru)"
            else -> return
        }
        val stdOverride = when (kind) {
            "topen" -> SimCalStandard.ISO
            "loop" -> SimCalStandard.THRU
            else -> return
        }
        captureStandard(ScanMode.S21, kind, label, stdOverride)
    }

    private fun captureStandard(
        mode: ScanMode,
        kind: String,
        label: String,
        stdOverride: SimCalStandard,
    ) {
        val c = requireConnectedClient() ?: return
        val isS11 = mode == ScanMode.S11
        launchExclusiveSweep { self ->
            val st = _uiState.value
            val sim = transport as? SimulatedVnaTransport
            val scopeMode = if (isS11) st.rawCal.s11Mode else st.rawCal.s21Mode
            val startStr = if (isS11) st.calS11StartMhz else st.calS21StartMhz
            val stopStr = if (isS11) st.calS11StopMhz else st.calS21StopMhz
            val stepsStr = if (isS11) st.calS11Steps else st.calS21Steps
            val overscansStr = if (isS11) st.calS11Overscans else st.calS21Overscans
            val selectedIds = if (isS11) st.calS11SelectedBlockIds else st.calS21SelectedBlockIds

            if (scopeMode == CalScopeMode.CUSTOM) {
                val raw = try {
                    sim?.calStandardOverride = stdOverride
                    executeSingleScan(c, mode, startStr, stopStr, stepsStr, overscansStr, self)
                } finally {
                    sim?.calStandardOverride = null
                } ?: return@launchExclusiveSweep
                updateUiState { cur ->
                    if (isS11) {
                        val updatedCustom = when (kind) {
                            "open" -> cur.rawCal.s11Custom.copy(open = raw)
                            "short" -> cur.rawCal.s11Custom.copy(short = raw)
                            else -> cur.rawCal.s11Custom.copy(load = raw)
                        }
                        cur.copy(rawCal = cur.rawCal.copy(s11Custom = updatedCustom), s11CalPendingApply = true)
                    } else {
                        val updatedCustom = if (kind == "topen") {
                            cur.rawCal.s21Custom.copy(topen = raw)
                        } else {
                            cur.rawCal.s21Custom.copy(loop = raw)
                        }
                        cur.copy(rawCal = cur.rawCal.copy(s21Custom = updatedCustom), s21CalPendingApply = true)
                    }
                }
                saveProfileAsync()
                postLog("Captured ${mode.name} $label standard (custom range)")
                return@launchExclusiveSweep
            }

            val targets = CalibrationBlocks.orderedSelected(selectedIds)
            if (targets.isEmpty()) {
                postUserError("Select at least one calibration block first.")
                return@launchExclusiveSweep
            }
            val ptsPerBlock = stepsStr.trim().toIntOrNull()?.coerceIn(2, TinyProtocol.SAFE_MAX_SAMPLES)
                ?: CalibrationBlocks.DEFAULT_POINTS_PER_BLOCK
            val overscans = overscansStr.trim().toIntOrNull()?.coerceIn(1, 16)
                ?: CalibrationBlocks.DEFAULT_OVERSCANS

            updateUiState {
                it.copy(
                    isScanning = true,
                    sweepProgressPct = 0f,
                    calActiveStandardLabel = "$label 1/${targets.size} · ${targets.first().label} (${targets.first().rangeLabel})",
                )
            }
            var parkedFinal = false
            var completed = 0
            try {
                sim?.calStandardOverride = stdOverride
                targets.forEachIndexed { idx, block ->
                    val blockLabel = "$label ${idx + 1}/${targets.size} · ${block.label} (${block.rangeLabel})"
                    updateUiState { it.copy(calActiveStandardLabel = blockLabel) }
                    val isLast = idx == targets.lastIndex
                    val raw = executeRawCalBlockScan(
                        c = c,
                        mode = mode,
                        startHz = block.startHz,
                        stopHz = block.stopHz,
                        numSamples = ptsPerBlock,
                        overscans = overscans,
                        parkAfterScan = isLast,
                        batchIndex = idx,
                        batchCount = targets.size,
                    )
                    if (isLast) parkedFinal = true
                    completed++
                    updateUiState { cur ->
                        if (isS11) {
                            val prev = cur.rawCal.s11Blocks[block.id] ?: S11BlockRawCal()
                            val updatedBlock = when (kind) {
                                "open" -> prev.copy(open = raw)
                                "short" -> prev.copy(short = raw)
                                else -> prev.copy(load = raw)
                            }
                            cur.copy(
                                rawCal = cur.rawCal.copy(s11Blocks = cur.rawCal.s11Blocks + (block.id to updatedBlock)),
                                s11CalPendingApply = true,
                            )
                        } else {
                            val prev = cur.rawCal.s21Blocks[block.id] ?: S21BlockRawCal()
                            val updatedBlock = if (kind == "topen") prev.copy(topen = raw) else prev.copy(loop = raw)
                            cur.copy(
                                rawCal = cur.rawCal.copy(s21Blocks = cur.rawCal.s21Blocks + (block.id to updatedBlock)),
                                s21CalPendingApply = true,
                            )
                        }
                    }
                }
                updateUiState { it.copy(sweepProgressPct = 1f) }
                postLog("Captured ${mode.name} $label ($completed/${targets.size} blocks)")
            } catch (ce: CancellationException) {
                if (activeSweepJob === self) {
                    updateUiState { it.copy(sweepProgressPct = 0f) }
                }
                if (completed > 0) {
                    postLog("Stopped ${mode.name} $label after $completed/${targets.size} blocks (saved).")
                }
                throw ce
            } catch (e: Exception) {
                if (activeSweepJob === self) {
                    updateUiState { it.copy(sweepProgressPct = 0f) }
                }
                postUserError(e.message ?: "Calibration scan error")
            } finally {
                sim?.calStandardOverride = null
                if (!parkedFinal && transport?.isConnected == true) {
                    withContext(NonCancellable) {
                        runCatching { c.stopGenerator() }
                    }
                }
                if (activeSweepJob === self) {
                    updateUiState { it.copy(isScanning = false, calActiveStandardLabel = null) }
                }
                if (completed > 0) {
                    saveProfileAsync()
                }
            }
        }
    }

    fun autoCalibrateSimulator() {
        val tr = transport as? SimulatedVnaTransport ?: return
        val c = client ?: return
        launchExclusiveSweep { self ->
            val st = _uiState.value
            val ptsPerBlock = st.calS11Steps.trim().toIntOrNull()?.coerceIn(50, 2000)
                ?: CalibrationBlocks.DEFAULT_POINTS_PER_BLOCK
            val blocks = CalibrationBlocks.ALL
            val totalScans = blocks.size * 5
            var scanIdx = 0
            var parkedFinal = false
            updateUiState {
                it.copy(
                    isScanning = true,
                    sweepProgressPct = 0f,
                    calActiveStandardLabel = "Auto-Cal Sim (6 blocks)",
                )
            }
            try {
                val s11Map = mutableMapOf<String, S11BlockRawCal>()
                for (block in blocks) {
                    tr.calStandardOverride = SimCalStandard.SHORT
                    val short = executeRawCalBlockScan(c, ScanMode.S11, block.startHz, block.stopHz, ptsPerBlock, 1, false, scanIdx++, totalScans)
                    tr.calStandardOverride = SimCalStandard.OPEN
                    val open = executeRawCalBlockScan(c, ScanMode.S11, block.startHz, block.stopHz, ptsPerBlock, 1, false, scanIdx++, totalScans)
                    tr.calStandardOverride = SimCalStandard.LOAD
                    val load = executeRawCalBlockScan(c, ScanMode.S11, block.startHz, block.stopHz, ptsPerBlock, 1, false, scanIdx++, totalScans)
                    s11Map[block.id] = S11BlockRawCal(open = open, short = short, load = load)
                }

                val s21Map = mutableMapOf<String, S21BlockRawCal>()
                blocks.forEachIndexed { idx, block ->
                    tr.calStandardOverride = SimCalStandard.ISO
                    val topen = executeRawCalBlockScan(c, ScanMode.S21, block.startHz, block.stopHz, ptsPerBlock, 1, false, scanIdx++, totalScans)
                    val isFinal = idx == blocks.lastIndex
                    tr.calStandardOverride = SimCalStandard.THRU
                    val loop = executeRawCalBlockScan(c, ScanMode.S21, block.startHz, block.stopHz, ptsPerBlock, 1, isFinal, scanIdx++, totalScans)
                    if (isFinal) parkedFinal = true
                    s21Map[block.id] = S21BlockRawCal(topen = topen, loop = loop)
                }

                updateUiState {
                    it.copy(
                        rawCal = RawCalSet(
                            s11Mode = CalScopeMode.BLOCKS,
                            s21Mode = CalScopeMode.BLOCKS,
                            s11Blocks = s11Map,
                            s21Blocks = s21Map,
                        ),
                        sweepProgressPct = 1f,
                    )
                }
                rebuildCalibrationsAndRecompute(forceApplyS11 = true, forceApplyS21 = true)
                postLog("Simulator S11 + S21 calibrated (6/6 blocks)")
            } catch (ce: CancellationException) {
                if (activeSweepJob === self) updateUiState { it.copy(sweepProgressPct = 0f) }
                throw ce
            } catch (e: Exception) {
                if (activeSweepJob === self) updateUiState { it.copy(sweepProgressPct = 0f) }
                postUserError(e.message ?: "Simulator auto-cal error")
            } finally {
                tr.calStandardOverride = null
                if (!parkedFinal && transport?.isConnected == true) {
                    withContext(NonCancellable) {
                        runCatching { c.stopGenerator() }
                    }
                }
                if (activeSweepJob === self) {
                    updateUiState { it.copy(isScanning = false, calActiveStandardLabel = null) }
                }
            }
        }
    }

    fun applyS11Calibration() {
        val raw = _uiState.value.rawCal
        if (!raw.canApplyS11()) {
            postUserError(
                if (raw.s11Mode == CalScopeMode.BLOCKS) "Complete Short, Open, and Load for at least one block first."
                else "Capture Short, Open, and Load first.",
            )
            return
        }
        rebuildCalibrationsAndRecompute(forceApplyS11 = true)
        val count = if (raw.s11Mode == CalScopeMode.BLOCKS) raw.completeS11BlockIds().size else 1
        postLog(if (raw.s11Mode == CalScopeMode.BLOCKS) "S11 SOL calibration applied ($count/6 blocks)" else "S11 SOL calibration applied")
    }

    fun applyS21Calibration() {
        val raw = _uiState.value.rawCal
        if (!raw.canApplyS21()) {
            postUserError(
                if (raw.s21Mode == CalScopeMode.BLOCKS) "Complete Open (Iso) and Loop (Thru) for at least one block first."
                else "Capture Open (Isolation) and Loop (Thru) first.",
            )
            return
        }
        rebuildCalibrationsAndRecompute(forceApplyS21 = true)
        val count = if (raw.s21Mode == CalScopeMode.BLOCKS) raw.completeS21BlockIds().size else 1
        postLog(if (raw.s21Mode == CalScopeMode.BLOCKS) "S21 Thru-Isolation calibration applied ($count/6 blocks)" else "S21 Thru-Isolation calibration applied")
    }

    fun clearS11Calibration(selectedOnly: Boolean = false) = clearCalibration(ScanMode.S11, selectedOnly)

    fun clearS21Calibration(selectedOnly: Boolean = false) = clearCalibration(ScanMode.S21, selectedOnly)

    private fun clearCalibration(mode: ScanMode, selectedOnly: Boolean) {
        val isS11 = mode == ScanMode.S11
        val st = _uiState.value
        val scopeMode = if (isS11) st.rawCal.s11Mode else st.rawCal.s21Mode
        val selected = if (isS11) st.calS11SelectedBlockIds else st.calS21SelectedBlockIds

        if (selectedOnly && scopeMode == CalScopeMode.BLOCKS) {
            viewModelScope.launch {
                val cur = _uiState.value
                val nextRaw = if (isS11) {
                    cur.rawCal.copy(s11Blocks = cur.rawCal.s11Blocks - selected)
                } else {
                    cur.rawCal.copy(s21Blocks = cur.rawCal.s21Blocks - selected)
                }
                val nextS11Cal = if (isS11) withContext(Dispatchers.Default) { buildS11CalOrNull(nextRaw, cur.dspConfig) } else cur.s11Cal
                val nextS21Cal = if (!isS11) withContext(Dispatchers.Default) { buildS21CalOrNull(nextRaw, cur.dspConfig) } else cur.s21Cal
                appliedRawCal = if (isS11) {
                    appliedRawCal.copy(s11Mode = nextRaw.s11Mode, s11Blocks = nextRaw.s11Blocks, s11Custom = nextRaw.s11Custom)
                } else {
                    appliedRawCal.copy(s21Mode = nextRaw.s21Mode, s21Blocks = nextRaw.s21Blocks, s21Custom = nextRaw.s21Custom)
                }
                updateUiState {
                    it.copy(
                        rawCal = nextRaw,
                        s11Cal = nextS11Cal,
                        s21Cal = nextS21Cal,
                        thermalStatus = evaluateThermalStatus(nextS11Cal, nextS21Cal, it.thermalHistory),
                        s11CalPendingApply = if (isS11) false else it.s11CalPendingApply,
                        s21CalPendingApply = if (!isS11) false else it.s21CalPendingApply,
                    )
                }
                scheduleRecomputeCachedSweeps()
                saveProfileAsync()
                postLog("Cleared ${selected.size} selected ${mode.name} block(s)")
            }
            return
        }

        if (isS11) {
            appliedRawCal = appliedRawCal.copy(s11Blocks = emptyMap(), s11Custom = S11BlockRawCal())
            updateUiState {
                it.copy(
                    rawCal = it.rawCal.copy(s11Blocks = emptyMap(), s11Custom = S11BlockRawCal()),
                    s11Cal = null,
                    thermalStatus = evaluateThermalStatus(null, it.s21Cal, it.thermalHistory),
                    s11CalPendingApply = false,
                )
            }
        } else {
            appliedRawCal = appliedRawCal.copy(s21Blocks = emptyMap(), s21Custom = S21BlockRawCal())
            updateUiState {
                it.copy(
                    rawCal = it.rawCal.copy(s21Blocks = emptyMap(), s21Custom = S21BlockRawCal()),
                    s21Cal = null,
                    thermalStatus = evaluateThermalStatus(it.s11Cal, null, it.thermalHistory),
                    s21CalPendingApply = false,
                )
            }
        }
        scheduleRecomputeCachedSweeps()
        saveProfileAsync()
        postLog("${mode.name} calibration cleared")
    }

    fun discardUnappliedS11Calibration() {
        val restored = appliedRawCal
        updateUiState {
            it.copy(
                rawCal = it.rawCal.copy(
                    s11Mode = restored.s11Mode,
                    s11Blocks = restored.s11Blocks,
                    s11Custom = restored.s11Custom,
                ),
                s11CalPendingApply = false,
            )
        }
        saveProfileAsync()
        postLog("Discarded unapplied S11 captures")
    }

    fun discardUnappliedS21Calibration() {
        val restored = appliedRawCal
        updateUiState {
            it.copy(
                rawCal = it.rawCal.copy(
                    s21Mode = restored.s21Mode,
                    s21Blocks = restored.s21Blocks,
                    s21Custom = restored.s21Custom,
                ),
                s21CalPendingApply = false,
            )
        }
        saveProfileAsync()
        postLog("Discarded unapplied S21 captures")
    }

    fun runIqAutoCalibration() {
        val c = requireConnectedClient() ?: return
        val sol = _uiState.value.rawCal.findIqAutoCalStandards()
        val open = sol?.open
        val short = sol?.short
        val load = sol?.load
        if (open == null || short == null || load == null) {
            postUserError("Capture S11 SOL for VHF (100–300 MHz) first.")
            return
        }
        launchExclusiveSweep { self ->
            updateUiState {
                it.copy(
                    isAutoCalRunning = true,
                    autoCalStatus = "Scanning 100–200 MHz (800 pts × 4 overscans)...",
                )
            }
            try {
                val rawScan = executeSingleScan(c, ScanMode.S11, "100", "200", "800", "4", self)
                if (rawScan == null) {
                    updateUiState { it.copy(autoCalStatus = "Auto-cal scan failed or stopped.") }
                    return@launchExclusiveSweep
                }
                updateUiState { it.copy(autoCalStatus = "Running I/Q grid optimization...") }
                val baseCfg = _uiState.value.dspConfig
                val res = withContext(Dispatchers.Default) {
                    TinyDsp.runIqAutoCalibration(rawScan, open, short, load, baseCfg)
                }
                updateUiState { cur ->
                    cur.copy(
                        dspConfig = cur.dspConfig.copy(
                            enableTempIqComp = true,
                            gainCorrection = res.gainCorrection,
                            phaseCorrectionDeg = res.phaseCorrectionDeg,
                        ),
                        autoCalStatus = String.format(
                            Locale.US,
                            "Done: gain=%.4f, phase=%.2f° (Δ|Γ|=%.4f)",
                            res.gainCorrection,
                            res.phaseCorrectionDeg,
                            res.minDiffMagnitude,
                        ),
                        isAutoCalRunning = false,
                    )
                }
                rebuildCalibrationsAndRecompute()
            } catch (ce: CancellationException) {
                if (activeSweepJob === self) {
                    updateUiState { it.copy(autoCalStatus = "Auto-calibration stopped.") }
                }
                throw ce
            } catch (e: Exception) {
                val msg = "Auto-cal failed: ${e.message ?: "unable to converge"}"
                updateUiState { it.copy(autoCalStatus = msg) }
                postUserError(msg)
            } finally {
                if (activeSweepJob === self) {
                    updateUiState { it.copy(isAutoCalRunning = false) }
                }
            }
        }
    }

    fun updateDspConfig(transform: (DspConfig) -> DspConfig) {
        updateUiState { it.copy(dspConfig = transform(it.dspConfig)) }
        rebuildCalibrationsAndRecompute()
    }

    fun setFilterMode(mode: FilterMode) {
        updateDspConfig { it.copy(filterMode = mode) }
    }

    fun resetDspDefaults() {
        updateUiState { it.copy(dspConfig = DspConfig()) }
        rebuildCalibrationsAndRecompute()
    }

    fun importCalibrationFromUri(uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    readUriTextWithLimit(app, uri, MAX_CAL_JSON_BYTES)
                }
                if (text == null) {
                    postUserError("Could not read selected calibration file")
                    return@launch
                }
                importCalibrationJsonString(text)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                postUserError("Import failed: ${e.message ?: "could not read file"}")
            }
        }
    }

    fun importCalibrationJsonString(json: String) {
        viewModelScope.launch {
            try {
                val profile = withContext(Dispatchers.Default) {
                    CalibrationStorage.deserializeCalibrationJson(json)
                }
                val conn = _uiState.value.connectionKind
                if (profile.rawCal.hasAny()) {
                    if (conn == ConnectionKind.USB && !profile.rawCal.allSourcesMatch("usb")) {
                        postUserError("Cannot import non-USB / Simulator calibration while connected to USB hardware.")
                        return@launch
                    }
                    if (conn == ConnectionKind.SIM && !profile.rawCal.allSourcesMatch("sim")) {
                        postUserError("Cannot import USB calibration while Simulator is active. Disconnect Simulator first.")
                        return@launch
                    }
                }
                updateUiState {
                    it.copy(
                        dspConfig = profile.dspConfig,
                        rawCal = profile.rawCal,
                        genPresetsMhz = mergeWithDefaultGenPresets(profile.genPresetsMhz),
                    )
                }
                rebuildCalibrationsAndRecompute(forceApplyS11 = true, forceApplyS21 = true)
                postFileSavedStatus("Imported calibration JSON")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                postUserError("Invalid calibration JSON: ${e.message ?: "unsupported format"}")
            }
        }
    }

    // --- RLC & ZIZL Controls ---

    fun updateRlcParams(
        startMhz: String? = null,
        stopMhz: String? = null,
        steps: String? = null,
        overscans: String? = null,
    ) {
        updateUiState {
            it.copy(
                rlcStartMhz = startMhz ?: it.rlcStartMhz,
                rlcStopMhz = stopMhz ?: it.rlcStopMhz,
                rlcSteps = steps ?: it.rlcSteps,
                rlcOverscans = overscans ?: it.rlcOverscans,
            )
        }
    }

    fun applyRlcPreset(startMhz: String, stopMhz: String, steps: String) {
        updateUiState { it.copy(rlcStartMhz = startMhz, rlcStopMhz = stopMhz, rlcSteps = steps) }
    }

    fun moveRlcMarker(markerId: Int, index: Int) {
        updateUiState { st ->
            val maxIdx = ((st.rlcSweep?.samples?.size ?: 1) - 1).coerceAtLeast(0)
            val id = markerId.coerceIn(1, 4)
            updateRlcMarkerDerivedState(
                st.copy(
                    rlcMarkers = st.rlcMarkers + (id to index.coerceIn(0, maxIdx)),
                    rlcActiveMarkerId = id,
                ),
            )
        }
    }

    fun selectRlcActiveMarker(markerId: Int) {
        updateUiState { st ->
            val (nextMarkers, nextActive) = selectMarkerEntry(st.rlcMarkers, markerId, st.rlcSweep?.samples?.size ?: 0)
            updateRlcMarkerDerivedState(st.copy(rlcMarkers = nextMarkers, rlcActiveMarkerId = nextActive))
        }
    }

    fun addRlcMarker() {
        updateUiState { st ->
            val (nextMarkers, nextActive) = addMarkerEntry(st.rlcMarkers, st.rlcSweep?.samples?.size ?: 0)
                ?: return@updateUiState st
            updateRlcMarkerDerivedState(st.copy(rlcMarkers = nextMarkers, rlcActiveMarkerId = nextActive))
        }
    }

    fun removeRlcMarker(markerId: Int) {
        updateUiState { st ->
            val (remaining, nextActive) = removeMarkerEntry(st.rlcMarkers, st.rlcActiveMarkerId, markerId)
                ?: return@updateUiState st
            updateRlcMarkerDerivedState(st.copy(rlcMarkers = remaining, rlcActiveMarkerId = nextActive))
        }
    }

    fun updateZizlSettings(
        enabled: Boolean? = null,
        presetId: String? = null,
        lenM: String? = null,
        z0Hf: String? = null,
        vfHf: String? = null,
        k0: String? = null,
        k1: String? = null,
        k2: String? = null,
    ) {
        updateUiState { st ->
            val preset = if (presetId != null && presetId != "custom") {
                TransmissionLineZizl.COAX_TL_PRESETS.firstOrNull { it.id == presetId }
            } else {
                null
            }
            st.copy(
                zizlEnabled = enabled ?: st.zizlEnabled,
                zizlPresetId = presetId ?: st.zizlPresetId,
                zizlLenM = lenM ?: st.zizlLenM,
                zizlZ0Hf = preset?.z0Hf?.toString() ?: (z0Hf ?: st.zizlZ0Hf),
                zizlVfHf = preset?.vfHf?.toString() ?: (vfHf ?: st.zizlVfHf),
                zizlK0 = preset?.let { TransmissionLineZizl.formatMetricK(it.k0) } ?: (k0 ?: st.zizlK0),
                zizlK1 = preset?.let { TransmissionLineZizl.formatMetricK(it.k1) } ?: (k1 ?: st.zizlK1),
                zizlK2 = preset?.let { TransmissionLineZizl.formatMetricK(it.k2) } ?: (k2 ?: st.zizlK2),
            )
        }
        scheduleRecomputeCachedSweeps()
    }

    fun runRlcSweep() {
        val c = requireConnectedClient() ?: return
        launchExclusiveSweep { self ->
            val st = _uiState.value
            val raw = executeSingleScan(c, ScanMode.S11, st.rlcStartMhz, st.rlcStopMhz, st.rlcSteps, st.rlcOverscans, self)
                ?: return@launchExclusiveSweep
            lastRlcRaw = raw
            val curState = _uiState.value
            val (baseSweep, rlcSweep, resonances, resAnalysis) = withContext(Dispatchers.Default) {
                val base = TinyDsp.computeS11Sweep(raw, curState.s11Cal, curState.dspConfig)
                val eff = applyZizlToSweep(base, curState)
                val resPts = TinyDsp.detectS11Resonances(eff.samples)
                val analysis = TinyDsp.analyzeComponentAndResonance(eff.samples)
                RlcSweepComputed(base, eff, resPts, analysis)
            }
            lastRlcBaseSweep = baseSweep
            val mid = (rlcSweep.samples.size / 2).coerceAtLeast(0)
            updateUiState { cur ->
                val clamped = clampMarkers(cur.rlcMarkers, rlcSweep.samples.size)
                val updated = if (cur.rlcMarkers.size == 1 && cur.rlcMarkers[1] == 0) {
                    mapOf(1 to mid)
                } else {
                    clamped
                }
                updateRlcMarkerDerivedState(
                    cur.copy(
                        rlcSweep = rlcSweep,
                        rlcResonances = resonances,
                        rlcResonanceAnalysis = resAnalysis,
                        rlcMarkers = updated,
                    ),
                )
            }
        }
    }

    private data class RlcSweepComputed(
        val base: S11SweepResult,
        val sweep: S11SweepResult,
        val resonances: List<ResonancePoint>,
        val analysis: ComponentResonanceAnalysis?,
    )

    // --- Cable Controls ---

    fun updateCableParams(
        startMhz: String? = null,
        stopMhz: String? = null,
        steps: String? = null,
        mode: CableMeasureMode? = null,
        vf: String? = null,
        knownLenM: String? = null,
        smoothLoss: Boolean? = null,
    ) {
        updateUiState {
            it.copy(
                cableStartMhz = startMhz ?: it.cableStartMhz,
                cableStopMhz = stopMhz ?: it.cableStopMhz,
                cableSteps = steps ?: it.cableSteps,
                cableMode = mode ?: it.cableMode,
                cableVf = vf ?: it.cableVf,
                cableKnownLenM = knownLenM ?: it.cableKnownLenM,
                cableSmoothLoss = smoothLoss ?: it.cableSmoothLoss,
            )
        }
        if (mode != null) appPrefs.saveCableModeName(mode.name)
        if (vf != null && vf.isNotBlank()) appPrefs.saveCableVf(vf)
        val raw = lastCableRaw ?: return
        val curState = _uiState.value
        viewModelScope.launch {
            val (sweep, result) = withContext(Dispatchers.Default) {
                val sw = curState.cableSweep ?: TinyDsp.computeS11Sweep(raw, curState.s11Cal, curState.dspConfig)
                val isLen = curState.cableMode == CableMeasureMode.LENGTH
                val res = TinyDsp.analyzeCable(
                    samples = sw.samples,
                    velocityFactor = RfFormatters.parseDecimalOrNull(curState.cableVf) ?: 0.66,
                    knownLengthM = if (isLen) null else (RfFormatters.parseDecimalOrNull(curState.cableKnownLenM) ?: 1.0),
                    smoothLoss = curState.cableSmoothLoss,
                )
                sw to res
            }
            updateUiState { it.copy(cableSweep = sweep, cableResult = result) }
        }
    }

    fun runCableMeasure() {
        val c = requireConnectedClient() ?: return
        launchExclusiveSweep { self ->
            val st = _uiState.value
            val sim = transport as? SimulatedVnaTransport
            val raw = try {
                sim?.dutOverride = VirtualDut.COAX_3M5_RG58
                executeSingleScan(c, ScanMode.S11, st.cableStartMhz, st.cableStopMhz, st.cableSteps, "1", self)
            } finally {
                sim?.dutOverride = null
            } ?: return@launchExclusiveSweep
            lastCableRaw = raw
            val curState = _uiState.value
            val (sweep, result) = withContext(Dispatchers.Default) {
                val sw = TinyDsp.computeS11Sweep(raw, curState.s11Cal, curState.dspConfig)
                val isLen = curState.cableMode == CableMeasureMode.LENGTH
                val res = TinyDsp.analyzeCable(
                    samples = sw.samples,
                    velocityFactor = RfFormatters.parseDecimalOrNull(curState.cableVf) ?: 0.66,
                    knownLengthM = if (isLen) null else (RfFormatters.parseDecimalOrNull(curState.cableKnownLenM) ?: 1.0),
                    smoothLoss = curState.cableSmoothLoss,
                )
                sw to res
            }
            updateUiState { it.copy(cableSweep = sweep, cableResult = result) }
        }
    }

    // --- CW Generator Controls ---

    fun updateGenFreqMhz(text: String) {
        updateUiState { it.copy(genFreqMhz = text) }
    }

    fun tuneGenerator() {
        val c = requireConnectedClient() ?: return
        val mhz = RfFormatters.parseDecimalOrNull(_uiState.value.genFreqMhz)
        if (mhz == null || mhz !in 1.0..3000.0) {
            postUserError("Invalid generator frequency (enter 1–3000 MHz)")
            return
        }
        val freqHz = TinyProtocol.clampFrequencyHz(mhz * 1e6)
        val formattedMhz = RfFormatters.formatGenFreqInput(freqHz)
        updateUiState { it.copy(genFreqMhz = formattedMhz) }
        val prevSweep = activeSweepJob
        activeSweepJob = null
        val prevGen = genJob
        genJob = viewModelScope.launch {
            prevSweep?.cancelAndJoin()
            prevGen?.cancelAndJoin()
            try {
                c.startGenerator(freqHz, _uiState.value.dspConfig.freqCorrection)
                updateUiState {
                    it.copy(
                        genActive = true,
                        genActiveFreqHz = freqHz,
                        isScanning = false,
                        continuousMode = null,
                        continuousTarget = null,
                        isMultiBandRunning = false,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                postUserError("Generator start failed: ${e.message ?: "unknown error"}")
            }
        }
    }

    fun stopGenerator() {
        val c = requireConnectedClient() ?: return
        val prevGen = genJob
        genJob = viewModelScope.launch {
            prevGen?.cancelAndJoin()
            try {
                c.stopGenerator()
                updateUiState { it.copy(genActive = false, genActiveFreqHz = null) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                postUserError("Generator stop failed: ${e.message ?: "unknown error"}")
            }
        }
    }

    fun nudgeGenerator(deltaHz: Long) {
        val curMhz = RfFormatters.parseDecimalOrNull(_uiState.value.genFreqMhz) ?: 100.0
        val nextHz = TinyProtocol.clampFrequencyHz(curMhz * 1e6 + deltaHz.toDouble())
        val formattedMhz = RfFormatters.formatGenFreqInput(nextHz)
        updateUiState { it.copy(genFreqMhz = formattedMhz) }
        if (_uiState.value.genActive) {
            tuneGenerator()
        }
    }

    fun selectGeneratorPreset(freqMhz: Double) {
        val freqHz = TinyProtocol.clampFrequencyHz(freqMhz * 1e6)
        val formatted = RfFormatters.formatGenFreqInput(freqHz)
        updateUiState { it.copy(genFreqMhz = formatted) }
        if (_uiState.value.genActive) {
            tuneGenerator()
        }
    }

    fun addCurrentGeneratorPreset() {
        val rawMhz = RfFormatters.parseDecimalOrNull(_uiState.value.genFreqMhz) ?: return
        val rounded = String.format(Locale.US, "%.6f", rawMhz).toDouble()
        if (rounded !in 1.0..3000.0) return
        updateUiState { st ->
            if (rounded in st.genPresetsMhz) st
            else st.copy(genPresetsMhz = (st.genPresetsMhz + rounded).sorted())
        }
        saveProfileAsync()
    }

    fun removeGeneratorPreset(freqMhz: Double) {
        if (isDefaultGenPreset(freqMhz)) return
        updateUiState { st ->
            st.copy(genPresetsMhz = st.genPresetsMhz.filterNot { it == freqMhz })
        }
        saveProfileAsync()
    }

    fun reportStatusMessage(message: String) {
        postUserError(message)
    }

    fun importSweepFromUri(uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            try {
                val (text, fileName) = withContext(Dispatchers.IO) {
                    val t = readUriTextWithLimit(app, uri, MAX_SWEEP_FILE_BYTES)
                    val name = queryDisplayName(app, uri)
                    t to name
                }
                if (text == null) {
                    postUserError("Could not read selected file")
                    return@launch
                }
                importSweepFile(text, fileName)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                postUserError("Load failed: ${e.message ?: "could not read file"}")
            }
        }
    }

    fun importSweepFile(content: String, fileName: String?) {
        stopSweep()
        viewModelScope.launch {
            try {
                val imported = withContext(Dispatchers.Default) {
                    SweepFileParser.parse(content, fileName)
                }
                when (imported) {
                    is ImportedSweep.S11 -> {
                        lastS11Raw = null
                        val sweep = imported.sweep
                        lastS11BaseSweep = sweep
                        val resonances = withContext(Dispatchers.Default) {
                            TinyDsp.detectS11Resonances(sweep.samples)
                        }
                        val mid = (sweep.samples.size / 2).coerceAtLeast(0)
                        updateUiState { cur ->
                            val markers = applyMinSwrTracking(
                                markers = mapOf(1 to mid),
                                minSwrMarkerId = cur.s11MinSwrMarkerId,
                                samples = sweep.samples,
                            )
                            updateS11MarkerDerivedState(
                                cur.copy(
                                    activeTab = VnaTab.S11,
                                    s11PreviousSweep = cur.s11Sweep ?: cur.s11PreviousSweep,
                                    s11Sweep = sweep,
                                    s11Resonances = resonances,
                                    s11StartMhz = formatSweepMhzParam(sweep.startHz),
                                    s11StopMhz = formatSweepMhzParam(sweep.stopHz),
                                    s11Steps = sweep.samples.size.toString(),
                                    s11Markers = markers,
                                    s11ActiveMarkerId = 1,
                                ),
                            )
                        }
                        postFileSavedStatus("Loaded ${imported.formatLabel} (${sweep.samples.size} pts)")
                    }

                    is ImportedSweep.S21 -> {
                        lastS21Raw = null
                        val sweep = imported.sweep
                        val flt = withContext(Dispatchers.Default) {
                            TinyDsp.analyzeS21Filter(sweep.samples)
                        }
                        val mid = (sweep.samples.size / 2).coerceAtLeast(0)
                        updateUiState {
                            it.copy(
                                activeTab = VnaTab.S21,
                                s21PreviousSweep = it.s21Sweep ?: it.s21PreviousSweep,
                                s21Sweep = sweep,
                                s21FilterAnalysis = flt,
                                s21StartMhz = formatSweepMhzParam(sweep.startHz),
                                s21StopMhz = formatSweepMhzParam(sweep.stopHz),
                                s21Steps = sweep.samples.size.toString(),
                                s21Markers = mapOf(1 to mid),
                                s21ActiveMarkerId = 1,
                            )
                        }
                        postFileSavedStatus("Loaded ${imported.formatLabel} (${sweep.samples.size} pts)")
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                postUserError("Load failed: ${e.message ?: "unsupported file"}")
            }
        }
    }

    private fun readUriTextWithLimit(app: Application, uri: Uri, maxBytes: Int): String? {
        val input = app.contentResolver.openInputStream(uri) ?: return null
        return input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val read = stream.read(buf)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException("File exceeds maximum size of ${maxBytes / (1024 * 1024)} MB")
                }
                out.write(buf, 0, read)
            }
            out.toString(Charsets.UTF_8.name())
        }
    }

    private fun queryDisplayName(app: Application, uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        }
    }.getOrNull() ?: uri.lastPathSegment

    private fun formatSweepMhzParam(hz: Long): String {
        val raw = String.format(Locale.US, "%.3f", hz / 1e6)
        return raw.trimEnd('0').trimEnd('.')
    }

    override fun onCleared() {
        super.onCleared()
        val activeClient = client
        val activeTr = transport
        val wasGenActive = _uiState.value.genActive
        connectJob?.cancel()
        activeSweepJob?.cancel()
        genJob?.cancel()
        recomputeJob?.cancel()
        resetTemperatureTracking()
        logCollectorJob?.cancel()
        usbMonitor.unregister()
        client = null
        transport = null
        if (activeTr != null) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                withTimeoutOrNull(400L) {
                    if (wasGenActive && activeClient != null && activeTr.isConnected) {
                        runCatching { activeClient.stopGenerator() }
                    }
                    runCatching { activeTr.disconnect() }
                }
            }
        }
    }

    companion object {
        private const val MAX_CAL_JSON_BYTES = 16 * 1024 * 1024
        private const val MAX_SWEEP_FILE_BYTES = 10 * 1024 * 1024
    }
}
