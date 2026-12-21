package com.minivna.tiny.viewmodel

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.util.Log
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.minivna.tiny.client.MiniVnaTinyClient
import com.minivna.tiny.dsp.AntennaCheckAnalysis
import com.minivna.tiny.dsp.CableAnalysisResult
import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.dsp.ComponentResonanceAnalysis
import com.minivna.tiny.dsp.DspConfig
import com.minivna.tiny.dsp.FilterMode
import com.minivna.tiny.dsp.ResonancePoint
import com.minivna.tiny.dsp.RlcPointAnalysis
import com.minivna.tiny.dsp.S11Calibration
import com.minivna.tiny.dsp.S11SweepResult
import com.minivna.tiny.dsp.S21Calibration
import com.minivna.tiny.dsp.S21FilterAnalysis
import com.minivna.tiny.dsp.S21SweepResult
import com.minivna.tiny.dsp.TinyDsp
import com.minivna.tiny.dsp.TransmissionLineZizl
import com.minivna.tiny.protocol.RawScanBlock
import com.minivna.tiny.protocol.ScanMode
import com.minivna.tiny.protocol.TinyProtocol
import com.minivna.tiny.storage.AppPreferences
import com.minivna.tiny.storage.CalibrationProfile
import com.minivna.tiny.storage.CalibrationStorage
import com.minivna.tiny.storage.DEFAULT_GEN_PRESETS
import com.minivna.tiny.storage.ImportedSweep
import com.minivna.tiny.storage.RawCalSet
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
import com.minivna.tiny.ui.format.RfFormatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class VnaTab(val shortTitle: String, val title: String) {
    DEVICE("Device", "Device"),
    S11("S11", "S11 Reflection"),
    S21("S21", "S21 Transmission"),
    CALIBRATION("Cal", "Calibration"),
    CABLE("Cable", "Cable Length"),
    RLC_ZIZL("RLC", "RLC Analysis"),
    GENERATOR("Gen", "CW Generator"),
    ANTENNA_CHECK("Ant", "Antenna Check"),
    MULTIBAND("Bands", "Multi-Band"),
}

enum class AntennaSwrDisplayMode(val label: String) {
    WORST("Worst"),
    MARKER("Marker"),
}

enum class ConnectionKind {
    NONE,
    USB,
    SIM,
}

enum class S11TraceKey(
    val shortLabel: String,
    val label: String,
    val colorHex: Long,
    val isRightAxis: Boolean,
) {
    RETURN_LOSS("RL", "RL (dB)", 0xFFFF3232, false),
    SWR("SWR", "SWR", 0xFFFFFF00, true),
    R("R", "R (Ω)", 0xFFFFA500, true),
    X("X", "X (Ω)", 0xFF6464FF, true),
    Z_MAG("|Z|", "|Z| (Ω)", 0xFF64FAFA, true),
    PHASE("φ", "Phase (°)", 0xFF19FF19, true),
    RAW_MAG("Raw", "Raw |I+jQ|", 0xFFCBD5E1, true),
}

enum class S21TraceKey(
    val shortLabel: String,
    val label: String,
    val colorHex: Long,
    val isRightAxis: Boolean,
) {
    TRANSMISSION_LOSS("S21", "S21 (dB)", 0xFFFF3232, false),
    PHASE("φ", "Phase (°)", 0xFF19FF19, true),
    R("Rs", "Series Rs (Ω)", 0xFFFFA500, true),
    X("Xs", "Series Xs (Ω)", 0xFF6464FF, true),
    Z_MAG("|Z|", "Series |Z| (Ω)", 0xFF64FAFA, true),
    RAW_MAG("Raw", "Raw |I+jQ|", 0xFFCBD5E1, true),
}

enum class CableMeasureMode(val label: String) {
    LENGTH("Measure Length (given VF)"),
    VELOCITY_FACTOR("Find Velocity Factor (given Length)"),
}

data class UsbDeviceSummary(
    val deviceId: Int,
    val deviceName: String,
    val productName: String?,
    val vendorId: Int,
    val productId: Int,
    val hasPermission: Boolean,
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
    val attachedUsbDevices: List<UsbDeviceSummary> = emptyList(),
    val selectedVirtualDut: VirtualDut = VirtualDut.ANTENNA_145MHZ,
    val firmware: String = "—",
    val supplyV: Double? = null,
    val tempC: Double? = null,
    val thermalStatus: ThermalStatus = ThermalStatus(),
    val thermalHistory: List<TempSample> = emptyList(),
    val sweepProgressPct: Float = 0f,
    val sweepProgressLabel: String = "Idle",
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
    val calS11Steps: String = "1000",
    val calS11Overscans: String = "2",
    val calS21StartMhz: String = "1",
    val calS21StopMhz: String = "3000",
    val calS21Steps: String = "1000",
    val calS21Overscans: String = "2",
    val autoCalStatus: String = "Ready once S11 Open, Short, and Load (100–200 MHz) are captured.",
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
    val s11TrackMinSwr: Boolean = false,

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
    val antennaAnalysis: AntennaCheckAnalysis? = null,
    val antennaSwrScaleMode: SwrScaleMode = SwrScaleMode.MAX_6,
    val antennaSwrDisplayMode: AntennaSwrDisplayMode = AntennaSwrDisplayMode.WORST,
    val antennaShowRl: Boolean = false,
    val antennaMarkers: Map<Int, Int> = mapOf(1 to 0),
    val antennaActiveMarkerId: Int = 1,
    val antennaTrackMinSwr: Boolean = true,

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
        get() = zizlEnabled && kotlin.math.abs(zizlLenM.toDoubleOrNull() ?: 0.0) >= 1e-12
}

class VnaViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(VnaUiState())
    val uiState: StateFlow<VnaUiState> = _uiState.asStateFlow()

    private val usbMonitor = UsbOtgMonitor(application)
    private val appPrefs = AppPreferences(application)
    private val calFile = CalibrationStorage.defaultCalibrationFile(application)

    private var transport: VnaTransport? = null
    private var client: MiniVnaTinyClient? = null
    private var logCollectorJob: Job? = null
    private var activeSweepJob: Job? = null
    private var tempPollJob: Job? = null
    val orientationTracker = OrientationRestoreTracker()
    private var pendingUsbConnectDevice: UsbDevice? = null
    private var thermalSessionStartMs: Long? = null
    private val tempHistory = mutableListOf<TempSample>()

    private var lastS11Raw: RawScanBlock? = null
    private var lastS21Raw: RawScanBlock? = null
    private var lastRlcRaw: RawScanBlock? = null
    private var lastCableRaw: RawScanBlock? = null
    private var lastAntennaRaw: RawScanBlock? = null
    private var stashedNonSimRawCal: RawCalSet? = null
    private var simRawCal: RawCalSet = RawCalSet()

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

        _uiState.update {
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
                showResonanceMarkers = savedResonances ?: it.showResonanceMarkers,
                s11TrackMinSwr = savedS11TrackMinSwr ?: it.s11TrackMinSwr,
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
            val profile = CalibrationStorage.loadFromFile(calFile)
            val isSim = _uiState.value.connectionKind == ConnectionKind.SIM
            if (isSim) {
                stashedNonSimRawCal = profile.rawCal
                _uiState.update {
                    it.copy(
                        dspConfig = profile.dspConfig,
                        genPresetsMhz = mergeWithDefaultGenPresets(profile.genPresetsMhz),
                    )
                }
            } else {
                val s11Cal = buildS11CalOrNull(profile.rawCal, profile.dspConfig)
                val s21Cal = buildS21CalOrNull(profile.rawCal, profile.dspConfig)
                _uiState.update {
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
        val profile = CalibrationProfile(
            dspConfig = st.dspConfig,
            rawCal = rawCalToSave,
            genPresetsMhz = st.genPresetsMhz,
        )
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { CalibrationStorage.saveToFile(calFile, profile) }
        }
    }

    private fun observeUsbDevices() {
        viewModelScope.launch {
            usbMonitor.attachedDevices.collect { devices ->
                val summaries = devices.map { dev ->
                    UsbDeviceSummary(
                        deviceId = dev.deviceId,
                        deviceName = dev.deviceName,
                        productName = runCatching { dev.productName }.getOrNull(),
                        vendorId = dev.vendorId,
                        productId = dev.productId,
                        hasPermission = usbMonitor.hasPermission(dev),
                    )
                }
                _uiState.update { it.copy(attachedUsbDevices = summaries) }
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
                            _uiState.update { it.copy(connectionHint = msg) }
                        }
                    }

                    is UsbOtgEvent.DeviceAttached -> {
                        appendWireLog(
                            WireLogDir.SYS,
                            0,
                            "USB FTDI device attached: ${event.device.productName ?: event.device.deviceName}",
                        )
                    }

                    is UsbOtgEvent.DeviceDetached -> {
                        appendWireLog(
                            WireLogDir.SYS,
                            0,
                            "USB device detached: ${event.device.deviceName}",
                        )
                        if (_uiState.value.connectionKind == ConnectionKind.USB) {
                            disconnect()
                        }
                    }
                }
            }
        }
    }

    fun onUsbIntent(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            usbMonitor.refreshDevices()
            val dev = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            if (dev != null && UsbOtgFtdiTransport.isTinyCompatibleDevice(dev) &&
                _uiState.value.connectionKind == ConnectionKind.NONE
            ) {
                if (usbMonitor.hasPermission(dev)) {
                    openUsbDevice(dev)
                } else {
                    pendingUsbConnectDevice = dev
                    usbMonitor.requestPermission(dev)
                }
            }
        }
    }

    fun selectTab(tab: VnaTab) {
        _uiState.update { it.copy(activeTab = tab) }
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
        _uiState.update { it.copy(themeMode = mode) }
        appPrefs.saveThemeMode(mode)
    }

    fun setS11ViewMode(isLandscape: Boolean, mode: PlotViewMode) {
        _uiState.update {
            if (isLandscape) it.copy(s11LandscapeViewMode = mode)
            else it.copy(s11PortraitViewMode = mode)
        }
    }

    fun setRlcDisplayMode(mode: RlcDisplayMode) {
        _uiState.update { it.copy(rlcDisplayMode = mode) }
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
        _uiState.update { it.copy(storageSettings = updated) }
        appPrefs.saveStorageSettings(updated)
        postLog("${mediaType.label} folder: $display")
    }

    fun resetStorageFolder(mediaType: StorageMediaType) {
        val updated = _uiState.value.storageSettings.withFolder(mediaType, null, null)
        _uiState.update { it.copy(storageSettings = updated) }
        appPrefs.saveStorageSettings(updated)
        postLog("${mediaType.label}: reset to default")
    }

    fun resetAllStorageToDefault() {
        val updated = StorageSettings()
        _uiState.update { it.copy(storageSettings = updated) }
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
        val content = exportS11CsvOrNull()
        if (content == null) {
            postLog("No S11 sweep data to export", isError = true)
            return
        }
        saveTextExport(content, "miniVNA_S11", "csv", "text/csv", StorageMediaType.SWEEP_EXPORTS)
    }

    fun saveS11Touchstone() {
        val content = exportS11TouchstoneOrNull()
        if (content == null) {
            postLog("No S11 sweep data to export", isError = true)
            return
        }
        saveTextExport(content, "miniVNA_S11", "s1p", "application/octet-stream", StorageMediaType.SWEEP_EXPORTS)
    }

    fun saveS21Csv() {
        val content = exportS21CsvOrNull()
        if (content == null) {
            postLog("No S21 sweep data to export", isError = true)
            return
        }
        saveTextExport(content, "miniVNA_S21", "csv", "text/csv", StorageMediaType.SWEEP_EXPORTS)
    }

    fun saveAntennaCsv() {
        val sweep = _uiState.value.antennaSweep
        if (sweep == null) {
            postLog("No antenna sweep data to export", isError = true)
            return
        }
        saveTextExport(TinyDsp.exportS11Csv(sweep), "miniVNA_Ant", "csv", "text/csv", StorageMediaType.SWEEP_EXPORTS)
    }

    fun saveAntennaTouchstone() {
        val sweep = _uiState.value.antennaSweep
        if (sweep == null) {
            postLog("No antenna sweep data to export", isError = true)
            return
        }
        saveTextExport(TinyDsp.exportTouchstoneS1p(sweep), "miniVNA_Ant", "s1p", "application/octet-stream", StorageMediaType.SWEEP_EXPORTS)
    }

    fun saveCalibrationJson() {
        val content = exportCalibrationJsonString()
        val prefix = CalibrationStorage.buildExportFilenamePrefix(_uiState.value.rawCal)
        saveTextExport(content, prefix, "json", "application/json", StorageMediaType.CALIBRATION_EXPORTS)
    }

    fun clearThermalHistory() {
        tempHistory.clear()
        thermalSessionStartMs = null
        _uiState.update {
            it.copy(
                tempC = if (it.connectionKind == ConnectionKind.NONE) null else it.tempC,
                thermalStatus = ThermalStatus(),
                thermalHistory = emptyList(),
            )
        }
        postLog("Thermal history cleared.")
    }

    private fun saveTextExport(
        content: String,
        prefix: String,
        ext: String,
        mimeType: String,
        mediaType: StorageMediaType,
    ) {
        val settings = _uiState.value.storageSettings
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val res = VnaFileStorage.saveTextFile(app, content, prefix, ext, mimeType, settings, mediaType)
            postFileSavedStatus(res.message)
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun postFileSavedStatus(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
    }

    private fun postLog(msg: String, isError: Boolean = false) {
        appendWireLog(if (isError) WireLogDir.ERR else WireLogDir.SYS, 0, msg)
    }

    private fun appendWireLog(dir: WireLogDir, bytes: Int, text: String, hex: String = "") {
        appendWireLogEntry(
            WireLogEntry(
                timestampMs = System.currentTimeMillis(),
                dir = dir,
                bytes = bytes,
                text = text,
                hex = hex,
            ),
        )
    }

    private fun appendWireLogEntry(entry: WireLogEntry) {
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
            postLog(msg, isError = true)
            _uiState.update { it.copy(connectionHint = msg) }
            return
        }
        if (!usbMonitor.hasPermission(dev)) {
            pendingUsbConnectDevice = dev
            appendWireLog(WireLogDir.SYS, 0, "Requesting USB permission for ${dev.deviceName}")
            usbMonitor.requestPermission(dev)
            return
        }
        openUsbDevice(dev)
    }

    private fun openUsbDevice(device: UsbDevice) {
        viewModelScope.launch {
            disconnectInternal()
            val usbTr = UsbOtgFtdiTransport(usbMonitor.usbManager, device)
            attachTransportLogs(usbTr)
            try {
                usbTr.connect()
                transport = usbTr
                client = MiniVnaTinyClient(usbTr)
                _uiState.update { it.copy(connectionKind = ConnectionKind.USB, connectionHint = null) }
                purgeNonUsbCalibration()
                refreshDeviceInfo()
                startTemperaturePolling()
            } catch (t: Throwable) {
                runCatching { usbTr.disconnect() }
                transport = null
                client = null
                val msg = "USB connect failed: ${t.message}"
                _uiState.update { it.copy(connectionKind = ConnectionKind.NONE, connectionHint = msg) }
                appendWireLog(WireLogDir.ERR, 0, msg)
            }
        }
    }

    fun connectSimulator() {
        viewModelScope.launch {
            disconnectInternal()
            val currentRaw = _uiState.value.rawCal
            val currentSimOnly = currentRaw.filterSource("sim")
            val simTr = SimulatedVnaTransport().apply {
                virtualDut = _uiState.value.selectedVirtualDut
            }
            attachTransportLogs(simTr)
            try {
                simTr.connect()
                transport = simTr
                client = MiniVnaTinyClient(simTr)
                stashedNonSimRawCal = currentRaw
                if (!simRawCal.hasAny() && currentSimOnly.hasAny()) {
                    simRawCal = currentSimOnly
                }
                val activeSimRaw = simRawCal
                val cfg = _uiState.value.dspConfig
                val simS11Cal = buildS11CalOrNull(activeSimRaw, cfg)
                val simS21Cal = buildS21CalOrNull(activeSimRaw, cfg)
                _uiState.update {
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
                    appendWireLog(
                        WireLogDir.SYS,
                        0,
                        "Paused saved USB calibration in Simulator mode (use Auto-Cal Sim to calibrate Simulator).",
                    )
                }
                refreshDeviceInfo()
                startTemperaturePolling()
            } catch (t: Throwable) {
                stashedNonSimRawCal = null
                val msg = "Simulator error: ${t.message}"
                _uiState.update { it.copy(connectionHint = msg) }
                appendWireLog(WireLogDir.ERR, 0, msg)
            }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            disconnectInternal()
        }
    }

    private suspend fun disconnectInternal() {
        val wasSim = _uiState.value.connectionKind == ConnectionKind.SIM
        activeSweepJob?.cancel()
        activeSweepJob = null
        resetTemperatureTracking()
        val activeClient = client
        val activeTr = transport
        if (_uiState.value.genActive && activeClient != null && activeTr?.isConnected == true) {
            runCatching { activeClient.stopGenerator() }
        }
        runCatching { activeTr?.disconnect() }
        logCollectorJob?.cancel()
        logCollectorJob = null
        client = null
        transport = null
        val restoredRaw = if (wasSim) {
            simRawCal = _uiState.value.rawCal
            val r = stashedNonSimRawCal ?: RawCalSet()
            stashedNonSimRawCal = null
            r
        } else {
            null
        }
        val cfg = _uiState.value.dspConfig
        val restoredS11Cal = restoredRaw?.let { buildS11CalOrNull(it, cfg) }
        val restoredS21Cal = restoredRaw?.let { buildS21CalOrNull(it, cfg) }
        _uiState.update {
            it.copy(
                connectionKind = ConnectionKind.NONE,
                connectionHint = null,
                rawCal = restoredRaw ?: it.rawCal,
                s11Cal = if (wasSim) restoredS11Cal else it.s11Cal,
                s21Cal = if (wasSim) restoredS21Cal else it.s21Cal,
                s11CalPendingApply = if (wasSim) false else it.s11CalPendingApply,
                s21CalPendingApply = if (wasSim) false else it.s21CalPendingApply,
                firmware = "—",
                supplyV = null,
                tempC = null,
                thermalStatus = ThermalStatus(),
                thermalHistory = emptyList(),
                isScanning = false,
                continuousMode = null,
                continuousTarget = null,
                isMultiBandRunning = false,
                multiBandScanningBandId = null,
                genActive = false,
                genActiveFreqHz = null,
                sweepProgressPct = 0f,
                sweepProgressLabel = "Idle",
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

    private fun recordTemperatureSample(tempC: Double?, nowMs: Long = System.currentTimeMillis()) {
        if (tempC == null || !tempC.isFinite()) return
        val updated = ThermalStability.appendSample(tempHistory, nowMs, tempC)
        tempHistory.clear()
        tempHistory.addAll(updated)
        if (thermalSessionStartMs == null) {
            thermalSessionStartMs = tempHistory.firstOrNull()?.timestampMs
        }
        val status = evaluateThermalStatus(_uiState.value.s11Cal, _uiState.value.s21Cal, updated)
        val elapsedSec = ((nowMs - (thermalSessionStartMs ?: nowMs)).coerceAtLeast(0L)) / 1000.0
        val logLine = ThermalStability.formatConsoleLogLine(elapsedSec, status)
        Log.i("MiniVnaThermal", logLine)
        _uiState.update {
            it.copy(
                tempC = tempC,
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
                    runCatching { c.getTemperature() }.getOrNull()?.let { reading ->
                        recordTemperatureSample(reading.tempC)
                    }
                }
            }
        }
    }

    fun refreshDeviceInfo(showFeedback: Boolean = false) {
        val c = client
        if (c == null) {
            if (showFeedback) {
                postLog("Connect device or simulator first.")
            }
            return
        }
        viewModelScope.launch {
            try {
                val status = c.getDeviceStatus()
                _uiState.update {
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
            } catch (t: Throwable) {
                appendWireLog(WireLogDir.ERR, 0, "Status check failed: ${t.message}")
            }
        }
    }

    fun setVirtualDut(dut: VirtualDut) {
        _uiState.update { it.copy(selectedVirtualDut = dut) }
        val tr = transport
        if (tr is SimulatedVnaTransport) {
            tr.virtualDut = dut
            appendWireLog(WireLogDir.SYS, 0, "Simulator Virtual DUT -> ${dut.id}")
        }
    }

    private fun purgeNonUsbCalibration() {
        val st = _uiState.value
        val dropped = mutableListOf<String>()
        val open = st.rawCal.open?.takeIf { it.source == "usb" } ?: run {
            if (st.rawCal.open != null) dropped.add("open")
            null
        }
        val short = st.rawCal.short?.takeIf { it.source == "usb" } ?: run {
            if (st.rawCal.short != null) dropped.add("short")
            null
        }
        val load = st.rawCal.load?.takeIf { it.source == "usb" } ?: run {
            if (st.rawCal.load != null) dropped.add("load")
            null
        }
        val topen = st.rawCal.topen?.takeIf { it.source == "usb" } ?: run {
            if (st.rawCal.topen != null) dropped.add("topen")
            null
        }
        val loop = st.rawCal.loop?.takeIf { it.source == "usb" } ?: run {
            if (st.rawCal.loop != null) dropped.add("loop")
            null
        }
        val s11Cal = st.s11Cal?.takeIf { it.source == "usb" } ?: run {
            if (st.s11Cal != null) dropped.add("S11 cal")
            null
        }
        val s21Cal = st.s21Cal?.takeIf { it.source == "usb" } ?: run {
            if (st.s21Cal != null) dropped.add("S21 cal")
            null
        }
        if (dropped.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    rawCal = RawCalSet(open, short, load, topen, loop),
                    s11Cal = s11Cal,
                    s21Cal = s21Cal,
                    thermalStatus = evaluateThermalStatus(s11Cal, s21Cal, it.thermalHistory),
                    s11CalPendingApply = false,
                    s21CalPendingApply = false,
                )
            }
            appendWireLog(
                WireLogDir.SYS,
                0,
                "Discarded simulator/untagged calibration data for real device: ${dropped.joinToString(", ")}. Re-run calibration.",
            )
            saveProfileAsync()
        }
    }

    private fun buildS11CalOrNull(rawCal: RawCalSet, cfg: DspConfig): S11Calibration? {
        val o = rawCal.open ?: return null
        val s = rawCal.short ?: return null
        val l = rawCal.load ?: return null
        return TinyDsp.buildS11CalibrationPoints(o, s, l, cfg)
    }

    private fun buildS21CalOrNull(rawCal: RawCalSet, cfg: DspConfig): S21Calibration? {
        val to = rawCal.topen ?: return null
        val lp = rawCal.loop ?: return null
        return TinyDsp.buildS21CalibrationPoints(to, lp, cfg)
    }

    private fun rebuildCalibrationsAndRecompute(
        forceApplyS11: Boolean = false,
        forceApplyS21: Boolean = false,
    ) {
        val st = _uiState.value
        val shouldApplyS11 = forceApplyS11 || (!st.s11CalPendingApply && st.s11Cal != null)
        val shouldApplyS21 = forceApplyS21 || (!st.s21CalPendingApply && st.s21Cal != null)
        val s11Cal = if (shouldApplyS11) buildS11CalOrNull(st.rawCal, st.dspConfig) else st.s11Cal
        val s21Cal = if (shouldApplyS21) buildS21CalOrNull(st.rawCal, st.dspConfig) else st.s21Cal
        _uiState.update {
            it.copy(
                s11Cal = s11Cal,
                s21Cal = s21Cal,
                thermalStatus = evaluateThermalStatus(s11Cal, s21Cal, it.thermalHistory),
                s11CalPendingApply = if (shouldApplyS11) false else it.s11CalPendingApply,
                s21CalPendingApply = if (shouldApplyS21) false else it.s21CalPendingApply,
            )
        }
        recomputeCachedSweeps()
        saveProfileAsync()
    }

    private fun recomputeCachedSweeps() {
        val st = _uiState.value
        val s11Base = lastS11Raw?.let { TinyDsp.computeS11Sweep(it, st.s11Cal, st.dspConfig) }
        val s11Sweep = s11Base?.let { applyZizlToSweep(it, st) }
        val s11M1Idx = (st.s11Markers[st.s11ActiveMarkerId] ?: st.s11Markers.values.firstOrNull())
            ?.takeIf { s11Sweep != null && it in s11Sweep.samples.indices }
        val zS11MeasM1 = s11M1Idx?.let { idx -> s11Base?.samples?.get(idx)?.let { Complex(it.r, it.x) } }
        val zS11DeembM1 = s11M1Idx?.let { idx -> s11Sweep?.samples?.get(idx)?.let { Complex(it.r, it.x) } }

        val s21Sweep = lastS21Raw?.let { TinyDsp.computeS21Sweep(it, st.s21Cal, st.dspConfig) }
        val s21Filter = s21Sweep?.let { TinyDsp.analyzeS21Filter(it.samples) }

        val rlcBase = lastRlcRaw?.let { TinyDsp.computeS11Sweep(it, st.s11Cal, st.dspConfig) }
        val rlcProcessed = rlcBase?.let { applyZizlToSweep(it, st) }
        val rlcRes = rlcProcessed?.let { TinyDsp.analyzeComponentAndResonance(it.samples) }
        val m1Idx = (st.rlcMarkers[st.rlcActiveMarkerId] ?: st.rlcMarkers.values.firstOrNull())
            ?.takeIf { rlcProcessed != null && it in rlcProcessed.samples.indices }
        val rlcPt = m1Idx?.let { idx -> rlcProcessed?.samples?.get(idx)?.let { TinyDsp.analyzeRlcAtPoint(it) } }
        val zMeasM1 = m1Idx?.let { idx -> rlcBase?.samples?.get(idx)?.let { Complex(it.r, it.x) } }
        val zDeembM1 = m1Idx?.let { idx -> rlcProcessed?.samples?.get(idx)?.let { Complex(it.r, it.x) } }

        val cableSweep = lastCableRaw?.let { TinyDsp.computeS11Sweep(it, st.s11Cal, st.dspConfig) }
        val cableRes = cableSweep?.let {
            val isLen = st.cableMode == CableMeasureMode.LENGTH
            TinyDsp.analyzeCable(
                samples = it.samples,
                velocityFactor = st.cableVf.toDoubleOrNull() ?: 0.66,
                knownLengthM = if (isLen) null else (st.cableKnownLenM.toDoubleOrNull() ?: 1.0),
                smoothLoss = st.cableSmoothLoss,
            )
        }

        val s11Resonances = s11Sweep?.let { TinyDsp.detectS11Resonances(it.samples) }

        val antBase = lastAntennaRaw?.let { TinyDsp.computeS11Sweep(it, st.s11Cal, st.dspConfig) }
        val antSweep = antBase?.let { applyZizlToSweep(it, st) }
        val antAnalysis = antSweep?.let { TinyDsp.analyzeAntennaCheck(it.samples, 2.0) }

        _uiState.update {
            val nextS11Markers = if (s11Sweep != null) {
                applyMinSwrTracking(it.s11Markers, it.s11ActiveMarkerId, s11Sweep.samples, it.s11TrackMinSwr)
            } else {
                it.s11Markers
            }
            val nextAntMarkers = if (antSweep != null) {
                applyMinSwrTracking(it.antennaMarkers, it.antennaActiveMarkerId, antSweep.samples, it.antennaTrackMinSwr)
            } else {
                it.antennaMarkers
            }
            it.copy(
                s11Sweep = s11Sweep ?: it.s11Sweep,
                s11Resonances = s11Resonances ?: it.s11Resonances,
                s11Markers = nextS11Markers,
                zizlS11M1Measured = if (s11Base != null) zS11MeasM1 else it.zizlS11M1Measured,
                zizlS11M1Deembedded = if (s11Sweep != null) zS11DeembM1 else it.zizlS11M1Deembedded,
                s21Sweep = s21Sweep ?: it.s21Sweep,
                s21FilterAnalysis = s21Filter ?: it.s21FilterAnalysis,
                rlcSweep = rlcProcessed ?: it.rlcSweep,
                rlcPointAnalysis = rlcPt ?: it.rlcPointAnalysis,
                rlcResonanceAnalysis = rlcRes ?: it.rlcResonanceAnalysis,
                zizlM1Measured = if (rlcBase != null) zMeasM1 else it.zizlM1Measured,
                zizlM1Deembedded = if (rlcProcessed != null) zDeembM1 else it.zizlM1Deembedded,
                cableSweep = cableSweep ?: it.cableSweep,
                cableResult = cableRes ?: it.cableResult,
                antennaSweep = antSweep ?: it.antennaSweep,
                antennaAnalysis = antAnalysis ?: it.antennaAnalysis,
                antennaMarkers = nextAntMarkers,
            )
        }
    }

    private fun applyZizlToSweep(sweep: S11SweepResult, st: VnaUiState): S11SweepResult {
        if (!st.zizlEnabled) return sweep
        val lenM = st.zizlLenM.toDoubleOrNull() ?: 0.0
        if (kotlin.math.abs(lenM) < 1e-12) return sweep
        val lenFt = lenM * TransmissionLineZizl.FEET_PER_METER
        val k0Ft = TransmissionLineZizl.kPer100MTo100Ft(st.zizlK0.toDoubleOrNull() ?: 0.0)
        val k1Ft = TransmissionLineZizl.kPer100MTo100Ft(st.zizlK1.toDoubleOrNull() ?: 0.0)
        val k2Ft = TransmissionLineZizl.kPer100MTo100Ft(st.zizlK2.toDoubleOrNull() ?: 0.0)
        return TransmissionLineZizl.deembedS11Sweep(
            sweep = sweep,
            lenFt = lenFt,
            z0Hf = st.zizlZ0Hf.toDoubleOrNull() ?: 50.0,
            vfHf = st.zizlVfHf.toDoubleOrNull() ?: 0.66,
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
            postLog("Connect to miniVNA Tiny via USB OTG or Connect Simulator first.", isError = true)
            return null
        }
        return c
    }

    private suspend fun executeSingleScan(
        c: MiniVnaTinyClient,
        mode: ScanMode,
        startMhzStr: String,
        stopMhzStr: String,
        stepsStr: String,
        overscansStr: String,
    ): RawScanBlock? {
        val startMhz = startMhzStr.toDoubleOrNull()
        val stopMhz = stopMhzStr.toDoubleOrNull()
        val numSamples = stepsStr.toIntOrNull()
        val overscans = (overscansStr.toIntOrNull() ?: 1).coerceIn(1, 16)
        if (startMhz == null || stopMhz == null || numSamples == null) {
            postLog("Invalid numeric sweep parameters", isError = true)
            return null
        }
        val startHz = TinyProtocol.clampFrequencyHz(startMhz * 1e6)
        val stopHz = TinyProtocol.clampFrequencyHz(stopMhz * 1e6)
        if (stopHz <= startHz) {
            postLog("Stop frequency must be greater than Start frequency.", isError = true)
            return null
        }
        val clampedSteps = numSamples.coerceIn(2, TinyProtocol.SAFE_MAX_SAMPLES)

        _uiState.update {
            it.copy(
                isScanning = true,
                sweepProgressPct = 0f,
                sweepProgressLabel = "Scanning ${mode.name}...",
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
            ) { pct, pass, total ->
                _uiState.update {
                    it.copy(
                        sweepProgressPct = (pct / 100.0).toFloat().coerceIn(0f, 1f),
                        sweepProgressLabel = "${mode.name} $pass/$total (${pct.roundToInt()}%)",
                    )
                }
            }

            if (raw.tempC.isFinite()) {
                recordTemperatureSample(raw.tempC)
            }
            _uiState.update {
                it.copy(
                    supplyV = raw.supplyV ?: it.supplyV,
                    sweepProgressPct = 1f,
                    sweepProgressLabel = "Done",
                    isScanning = false,
                )
            }
            if (raw.samples.isNotEmpty()) {
                val n = raw.samples.size
                val mid = n / 2
                fun fmtPt(idx: Int): String {
                    val s = raw.samples[idx]
                    return "#$idx(I=${s.i.roundToInt()},Q=${s.q.roundToInt()},|.|=${hypot(s.i, s.q).roundToInt()})"
                }
                appendWireLog(
                    WireLogDir.SYS,
                    0,
                    "${mode.name} $n pts: ${fmtPt(0)} ${fmtPt(mid)} ${fmtPt(n - 1)}",
                )
            }
            raw
        } catch (ce: CancellationException) {
            _uiState.update {
                it.copy(isScanning = false, sweepProgressPct = 0f, sweepProgressLabel = "Stopped")
            }
            throw ce
        } catch (t: Throwable) {
            _uiState.update {
                it.copy(isScanning = false, sweepProgressPct = 0f, sweepProgressLabel = "Error")
            }
            appendWireLog(WireLogDir.ERR, 0, t.message ?: "Scan error")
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
        _uiState.update {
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
        _uiState.update { st ->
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

    private fun nextMarkerEntry(existing: Map<Int, Int>, sampleCount: Int): Pair<Int, Int>? {
        val nextId = (1..4).firstOrNull { it !in existing } ?: return null
        val idx = findBestNewMarkerIndex(existing.values, sampleCount)
        return nextId to idx
    }

    fun cycleS11SwrScale() {
        val next = _uiState.value.s11SwrScaleMode.next()
        _uiState.update { it.copy(s11SwrScaleMode = next) }
        appPrefs.saveS11SwrScaleName(next.name)
    }

    fun cycleS11DbScale() {
        val next = _uiState.value.s11DbScaleMode.next()
        _uiState.update { it.copy(s11DbScaleMode = next) }
        appPrefs.saveS11DbScaleName(next.name)
    }

    fun cycleS21DbScale() {
        val next = _uiState.value.s21DbScaleMode.next()
        _uiState.update { it.copy(s21DbScaleMode = next) }
        appPrefs.saveS21DbScaleName(next.name)
    }

    fun cycleS11OhmScale() {
        val next = _uiState.value.s11OhmScaleMode.next()
        _uiState.update { it.copy(s11OhmScaleMode = next) }
        appPrefs.saveS11OhmScaleName(next.name)
    }

    fun cycleS21OhmScale() {
        val next = _uiState.value.s21OhmScaleMode.next()
        _uiState.update { it.copy(s21OhmScaleMode = next) }
        appPrefs.saveS21OhmScaleName(next.name)
    }

    fun toggleShowResonanceMarkers() {
        val next = !_uiState.value.showResonanceMarkers
        _uiState.update { it.copy(showResonanceMarkers = next) }
        appPrefs.saveShowResonanceMarkers(next)
    }

    fun moveS11Marker(markerId: Int, index: Int) {
        _uiState.update { st ->
            val maxIdx = ((st.s11Sweep?.samples?.size ?: 1) - 1).coerceAtLeast(0)
            val clamped = index.coerceIn(0, maxIdx)
            val id = markerId.coerceIn(1, 4)
            st.copy(
                s11Markers = st.s11Markers + (id to clamped),
                s11ActiveMarkerId = id,
            )
        }
    }

    fun selectS11ActiveMarker(markerId: Int) {
        _uiState.update { st ->
            val id = markerId.coerceIn(1, 4)
            if (id in st.s11Markers) {
                st.copy(s11ActiveMarkerId = id)
            } else {
                val maxIdx = ((st.s11Sweep?.samples?.size ?: 1) - 1).coerceAtLeast(0)
                st.copy(
                    s11Markers = st.s11Markers + (id to maxIdx / 2),
                    s11ActiveMarkerId = id,
                )
            }
        }
    }

    fun addS11Marker() {
        _uiState.update { st ->
            val count = st.s11Sweep?.samples?.size ?: 0
            val entry = nextMarkerEntry(st.s11Markers, count) ?: return@update st
            st.copy(
                s11Markers = st.s11Markers + entry,
                s11ActiveMarkerId = entry.first,
            )
        }
    }

    fun removeS11Marker(markerId: Int) {
        _uiState.update { st ->
            if (st.s11Markers.size <= 1) return@update st
            val remaining = st.s11Markers - markerId
            val nextActive = if (st.s11ActiveMarkerId == markerId) {
                remaining.keys.minOrNull() ?: 1
            } else {
                st.s11ActiveMarkerId
            }
            st.copy(s11Markers = remaining, s11ActiveMarkerId = nextActive)
        }
    }

    fun toggleS11TrackMinSwr() {
        val next = !_uiState.value.s11TrackMinSwr
        appPrefs.saveS11TrackMinSwr(next)
        _uiState.update { st ->
            val samples = st.s11Sweep?.samples.orEmpty()
            val updatedMarkers = if (next && samples.isNotEmpty()) {
                applyMinSwrTracking(st.s11Markers, st.s11ActiveMarkerId, samples, true)
            } else {
                st.s11Markers
            }
            st.copy(
                s11TrackMinSwr = next,
                s11Markers = updatedMarkers,
            )
        }
    }

    fun toggleS11Compare() {
        _uiState.update { st ->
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
        activeSweepJob?.cancel()
        activeSweepJob = viewModelScope.launch {
            val st = _uiState.value
            val raw = executeSingleScan(
                c = c,
                mode = ScanMode.S11,
                startMhzStr = st.s11StartMhz,
                stopMhzStr = st.s11StopMhz,
                stepsStr = st.s11Steps,
                overscansStr = st.s11Overscans,
            ) ?: return@launch
            lastS11Raw = raw
            val curState = _uiState.value
            val baseSweep = TinyDsp.computeS11Sweep(raw, curState.s11Cal, curState.dspConfig)
            val sweep = applyZizlToSweep(baseSweep, curState)
            val resonances = TinyDsp.detectS11Resonances(sweep.samples)
            _uiState.update { cur ->
                val markers = applyMinSwrTracking(cur.s11Markers, cur.s11ActiveMarkerId, sweep.samples, cur.s11TrackMinSwr)
                val activeIdx = (markers[cur.s11ActiveMarkerId] ?: markers.values.firstOrNull())
                    ?.takeIf { it in sweep.samples.indices }
                cur.copy(
                    s11PreviousSweep = cur.s11Sweep ?: cur.s11PreviousSweep,
                    s11Sweep = sweep,
                    s11Resonances = resonances,
                    s11Markers = markers,
                    zizlS11M1Measured = activeIdx?.let { baseSweep.samples[it].let { p -> Complex(p.r, p.x) } },
                    zizlS11M1Deembedded = activeIdx?.let { sweep.samples[it].let { p -> Complex(p.r, p.x) } },
                )
            }
        }
    }

    fun startContinuousS11() {
        val c = requireConnectedClient() ?: return
        if (_uiState.value.continuousMode != null) return
        activeSweepJob?.cancel()
        _uiState.update { cur ->
            cur.copy(
                continuousMode = ScanMode.S11,
                continuousTarget = VnaTab.S11,
                s11PreviousSweep = cur.s11Sweep ?: cur.s11PreviousSweep,
            )
        }
        activeSweepJob = viewModelScope.launch {
            try {
                while (isActive && _uiState.value.continuousMode == ScanMode.S11 && transport?.isConnected == true) {
                    val st = _uiState.value
                    val raw = executeSingleScan(
                        c = c,
                        mode = ScanMode.S11,
                        startMhzStr = st.s11StartMhz,
                        stopMhzStr = st.s11StopMhz,
                        stepsStr = st.s11Steps,
                        overscansStr = st.s11Overscans,
                    ) ?: break
                    lastS11Raw = raw
                    val curState = _uiState.value
                    val baseSweep = TinyDsp.computeS11Sweep(raw, curState.s11Cal, curState.dspConfig)
                    val sweep = applyZizlToSweep(baseSweep, curState)
                    val resonances = TinyDsp.detectS11Resonances(sweep.samples)
                    _uiState.update { cur ->
                        val markers = applyMinSwrTracking(cur.s11Markers, cur.s11ActiveMarkerId, sweep.samples, cur.s11TrackMinSwr)
                        val activeIdx = (markers[cur.s11ActiveMarkerId] ?: markers.values.firstOrNull())
                            ?.takeIf { it in sweep.samples.indices }
                        cur.copy(
                            s11PreviousSweep = cur.s11PreviousSweep ?: cur.s11Sweep,
                            s11Sweep = sweep,
                            s11Resonances = resonances,
                            s11Markers = markers,
                            zizlS11M1Measured = activeIdx?.let { baseSweep.samples[it].let { p -> Complex(p.r, p.x) } },
                            zizlS11M1Deembedded = activeIdx?.let { sweep.samples[it].let { p -> Complex(p.r, p.x) } },
                        )
                    }
                    delay(80L)
                }
            } finally {
                _uiState.update { it.copy(continuousMode = null, continuousTarget = null, isScanning = false) }
            }
        }
    }

    fun stopSweep() {
        activeSweepJob?.cancel()
        activeSweepJob = null
        _uiState.update {
            it.copy(
                continuousMode = null,
                continuousTarget = null,
                isMultiBandRunning = false,
                multiBandScanningBandId = null,
                isScanning = false,
                sweepProgressPct = 0f,
                sweepProgressLabel = "Stopped",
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
        _uiState.update {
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
        _uiState.update { st ->
            val next = if (key in st.s21ActiveTraces) st.s21ActiveTraces - key else st.s21ActiveTraces + key
            updatedNames = next.map { it.name }.toSet()
            st.copy(s21ActiveTraces = next)
        }
        appPrefs.saveS21TraceNames(updatedNames)
    }

    fun moveS21Marker(markerId: Int, index: Int) {
        _uiState.update { st ->
            val maxIdx = ((st.s21Sweep?.samples?.size ?: 1) - 1).coerceAtLeast(0)
            val clamped = index.coerceIn(0, maxIdx)
            val id = markerId.coerceIn(1, 4)
            st.copy(
                s21Markers = st.s21Markers + (id to clamped),
                s21ActiveMarkerId = id,
            )
        }
    }

    fun selectS21ActiveMarker(markerId: Int) {
        _uiState.update { st ->
            val id = markerId.coerceIn(1, 4)
            if (id in st.s21Markers) {
                st.copy(s21ActiveMarkerId = id)
            } else {
                val maxIdx = ((st.s21Sweep?.samples?.size ?: 1) - 1).coerceAtLeast(0)
                st.copy(
                    s21Markers = st.s21Markers + (id to maxIdx / 2),
                    s21ActiveMarkerId = id,
                )
            }
        }
    }

    fun addS21Marker() {
        _uiState.update { st ->
            val count = st.s21Sweep?.samples?.size ?: 0
            val entry = nextMarkerEntry(st.s21Markers, count) ?: return@update st
            st.copy(
                s21Markers = st.s21Markers + entry,
                s21ActiveMarkerId = entry.first,
            )
        }
    }

    fun removeS21Marker(markerId: Int) {
        _uiState.update { st ->
            if (st.s21Markers.size <= 1) return@update st
            val remaining = st.s21Markers - markerId
            val nextActive = if (st.s21ActiveMarkerId == markerId) {
                remaining.keys.minOrNull() ?: 1
            } else {
                st.s21ActiveMarkerId
            }
            st.copy(s21Markers = remaining, s21ActiveMarkerId = nextActive)
        }
    }

    fun toggleS21Compare() {
        _uiState.update { st ->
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
        activeSweepJob?.cancel()
        activeSweepJob = viewModelScope.launch {
            val st = _uiState.value
            val raw = executeSingleScan(
                c = c,
                mode = ScanMode.S21,
                startMhzStr = st.s21StartMhz,
                stopMhzStr = st.s21StopMhz,
                stepsStr = st.s21Steps,
                overscansStr = st.s21Overscans,
            ) ?: return@launch
            lastS21Raw = raw
            val sweep = TinyDsp.computeS21Sweep(raw, _uiState.value.s21Cal, _uiState.value.dspConfig)
            val flt = TinyDsp.analyzeS21Filter(sweep.samples)
            _uiState.update { cur ->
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
        activeSweepJob?.cancel()
        _uiState.update { cur ->
            cur.copy(
                continuousMode = ScanMode.S21,
                continuousTarget = VnaTab.S21,
                s21PreviousSweep = cur.s21Sweep ?: cur.s21PreviousSweep,
            )
        }
        activeSweepJob = viewModelScope.launch {
            try {
                while (isActive && _uiState.value.continuousMode == ScanMode.S21 && transport?.isConnected == true) {
                    val st = _uiState.value
                    val raw = executeSingleScan(
                        c = c,
                        mode = ScanMode.S21,
                        startMhzStr = st.s21StartMhz,
                        stopMhzStr = st.s21StopMhz,
                        stepsStr = st.s21Steps,
                        overscansStr = st.s21Overscans,
                    ) ?: break
                    lastS21Raw = raw
                    val sweep = TinyDsp.computeS21Sweep(raw, _uiState.value.s21Cal, _uiState.value.dspConfig)
                    val flt = TinyDsp.analyzeS21Filter(sweep.samples)
                    _uiState.update { cur ->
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
                _uiState.update { it.copy(continuousMode = null, continuousTarget = null, isScanning = false) }
            }
        }
    }

    // --- Antenna Check Controls ---

    fun selectAntennaBand(band: AmateurBandDef) {
        _uiState.update {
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
        _uiState.update { cur ->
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

    fun setAntennaSwrDisplayMode(mode: AntennaSwrDisplayMode) {
        _uiState.update { it.copy(antennaSwrDisplayMode = mode) }
    }

    fun toggleAntennaShowRl() {
        _uiState.update { it.copy(antennaShowRl = !it.antennaShowRl) }
    }

    fun cycleAntennaSwrScale() {
        _uiState.update { it.copy(antennaSwrScaleMode = it.antennaSwrScaleMode.next()) }
    }

    fun toggleAntennaCompare() {
        _uiState.update { st ->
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
        _uiState.update { st ->
            val next = !st.antennaTrackMinSwr
            val samples = st.antennaSweep?.samples.orEmpty()
            val updatedMarkers = if (next && samples.isNotEmpty()) {
                applyMinSwrTracking(st.antennaMarkers, st.antennaActiveMarkerId, samples, true)
            } else {
                st.antennaMarkers
            }
            st.copy(antennaTrackMinSwr = next, antennaMarkers = updatedMarkers)
        }
    }

    fun selectAntennaActiveMarker(markerId: Int) {
        _uiState.update { st ->
            val id = markerId.coerceIn(1, 4)
            if (id in st.antennaMarkers) {
                st.copy(antennaActiveMarkerId = id)
            } else {
                val maxIdx = ((st.antennaSweep?.samples?.size ?: 1) - 1).coerceAtLeast(0)
                st.copy(
                    antennaMarkers = st.antennaMarkers + (id to maxIdx / 2),
                    antennaActiveMarkerId = id,
                )
            }
        }
    }

    fun moveAntennaMarker(markerId: Int, index: Int) {
        _uiState.update { st ->
            val maxIdx = ((st.antennaSweep?.samples?.size ?: 1) - 1).coerceAtLeast(0)
            val clamped = index.coerceIn(0, maxIdx)
            val id = markerId.coerceIn(1, 4)
            st.copy(
                antennaMarkers = st.antennaMarkers + (id to clamped),
                antennaActiveMarkerId = id,
            )
        }
    }

    fun addAntennaMarker() {
        _uiState.update { st ->
            val count = st.antennaSweep?.samples?.size ?: 0
            val entry = nextMarkerEntry(st.antennaMarkers, count) ?: return@update st
            st.copy(
                antennaMarkers = st.antennaMarkers + entry,
                antennaActiveMarkerId = entry.first,
            )
        }
    }

    fun removeAntennaMarker(markerId: Int) {
        _uiState.update { st ->
            if (st.antennaMarkers.size <= 1) return@update st
            val remaining = st.antennaMarkers - markerId
            val nextActive = if (st.antennaActiveMarkerId == markerId) {
                remaining.keys.minOrNull() ?: 1
            } else {
                st.antennaActiveMarkerId
            }
            st.copy(antennaMarkers = remaining, antennaActiveMarkerId = nextActive)
        }
    }

    fun runAntennaCheckSweep() {
        val c = requireConnectedClient() ?: return
        activeSweepJob?.cancel()
        activeSweepJob = viewModelScope.launch {
            val st = _uiState.value
            val raw = executeSingleScan(
                c = c,
                mode = ScanMode.S11,
                startMhzStr = st.antennaStartMhz,
                stopMhzStr = st.antennaStopMhz,
                stepsStr = st.antennaSteps,
                overscansStr = st.antennaOverscans,
            ) ?: return@launch
            lastAntennaRaw = raw
            val curState = _uiState.value
            val baseSweep = TinyDsp.computeS11Sweep(raw, curState.s11Cal, curState.dspConfig)
            val sweep = applyZizlToSweep(baseSweep, curState)
            val analysis = TinyDsp.analyzeAntennaCheck(sweep.samples, 2.0)
            _uiState.update { cur ->
                val markers = applyMinSwrTracking(
                    cur.antennaMarkers,
                    cur.antennaActiveMarkerId,
                    sweep.samples,
                    cur.antennaTrackMinSwr,
                )
                cur.copy(
                    antennaPreviousSweep = cur.antennaSweep ?: cur.antennaPreviousSweep,
                    antennaSweep = sweep,
                    antennaAnalysis = analysis,
                    antennaMarkers = markers,
                )
            }
        }
    }

    fun startContinuousAntennaCheck() {
        val c = requireConnectedClient() ?: return
        if (_uiState.value.continuousMode != null) return
        activeSweepJob?.cancel()
        _uiState.update { cur ->
            cur.copy(
                continuousMode = ScanMode.S11,
                continuousTarget = VnaTab.ANTENNA_CHECK,
                antennaPreviousSweep = cur.antennaSweep ?: cur.antennaPreviousSweep,
            )
        }
        activeSweepJob = viewModelScope.launch {
            try {
                while (isActive && _uiState.value.continuousTarget == VnaTab.ANTENNA_CHECK && transport?.isConnected == true) {
                    val st = _uiState.value
                    val raw = executeSingleScan(
                        c = c,
                        mode = ScanMode.S11,
                        startMhzStr = st.antennaStartMhz,
                        stopMhzStr = st.antennaStopMhz,
                        stepsStr = st.antennaSteps,
                        overscansStr = st.antennaOverscans,
                    ) ?: break
                    lastAntennaRaw = raw
                    val curState = _uiState.value
                    val baseSweep = TinyDsp.computeS11Sweep(raw, curState.s11Cal, curState.dspConfig)
                    val sweep = applyZizlToSweep(baseSweep, curState)
                    val analysis = TinyDsp.analyzeAntennaCheck(sweep.samples, 2.0)
                    _uiState.update { cur ->
                        val markers = applyMinSwrTracking(
                            cur.antennaMarkers,
                            cur.antennaActiveMarkerId,
                            sweep.samples,
                            cur.antennaTrackMinSwr,
                        )
                        cur.copy(
                            antennaPreviousSweep = cur.antennaPreviousSweep ?: cur.antennaSweep,
                            antennaSweep = sweep,
                            antennaAnalysis = analysis,
                            antennaMarkers = markers,
                        )
                    }
                    delay(80L)
                }
            } finally {
                _uiState.update { it.copy(continuousMode = null, continuousTarget = null, isScanning = false) }
            }
        }
    }

    // --- Multi-Band SWR Controls ---

    fun toggleMultiBandSelection(bandId: String) {
        if (AmateurBands.findById(bandId) == null) return
        var updatedIds: Set<String> = emptySet()
        _uiState.update { st ->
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
        _uiState.update { it.copy(multiBandSelectedIds = valid) }
        appPrefs.saveMultiBandIds(valid)
    }

    fun updateMultiBandConfig(steps: String? = null, okThreshold: String? = null) {
        _uiState.update { cur ->
            val nextSteps = steps ?: cur.multiBandSteps
            val nextThresholdText = okThreshold ?: cur.multiBandOkThreshold
            val parsedThreshold = (nextThresholdText.toDoubleOrNull() ?: 2.0).coerceAtLeast(1.0)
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
            postLog("Select at least one band in Multi-Band setup.", isError = true)
            return
        }
        val threshold = (stSnapshot.multiBandOkThreshold.toDoubleOrNull() ?: 2.0).coerceAtLeast(1.0)
        activeSweepJob?.cancel()
        _uiState.update {
            it.copy(
                isMultiBandRunning = true,
                multiBandScanningBandId = bands.first().id,
                sweepProgressPct = 0f,
                sweepProgressLabel = "Multi-Band 0/${bands.size}",
            )
        }
        activeSweepJob = viewModelScope.launch {
            try {
                for ((index, band) in bands.withIndex()) {
                    _uiState.update {
                        it.copy(
                            multiBandScanningBandId = band.id,
                            sweepProgressLabel = "${band.label} (${index + 1}/${bands.size})",
                        )
                    }
                    val raw = executeSingleScan(
                        c = c,
                        mode = ScanMode.S11,
                        startMhzStr = band.startMhzText,
                        stopMhzStr = band.stopMhzText,
                        stepsStr = _uiState.value.multiBandSteps,
                        overscansStr = "1",
                    ) ?: break
                    val curState = _uiState.value
                    val baseSweep = TinyDsp.computeS11Sweep(raw, curState.s11Cal, curState.dspConfig)
                    val sweep = applyZizlToSweep(baseSweep, curState)
                    val analysis = TinyDsp.analyzeAntennaCheck(sweep.samples, threshold) ?: continue
                    val entry = MultiBandEntryResult(
                        band = band,
                        sweep = sweep,
                        analysis = analysis,
                        okThresholdSwr = threshold,
                    )
                    _uiState.update { cur ->
                        cur.copy(
                            multiBandResults = cur.multiBandResults + (band.id to entry),
                            sweepProgressPct = (index + 1).toFloat() / bands.size.toFloat(),
                        )
                    }
                }
            } finally {
                _uiState.update {
                    it.copy(
                        isMultiBandRunning = false,
                        multiBandScanningBandId = null,
                        isScanning = false,
                        sweepProgressLabel = if (it.multiBandResults.isNotEmpty()) "Done" else "Idle",
                    )
                }
            }
        }
    }

    fun openBandInAntennaCheck(band: AmateurBandDef) {
        val result = _uiState.value.multiBandResults[band.id]
        lastAntennaRaw = null
        _uiState.update { cur ->
            if (result != null) {
                val markers = applyMinSwrTracking(
                    markers = mapOf(1 to result.analysis.minSwrIndex),
                    activeMarkerId = 1,
                    samples = result.sweep.samples,
                    trackMinSwr = cur.antennaTrackMinSwr,
                )
                cur.copy(
                    antennaBandId = band.id,
                    antennaStartMhz = band.startMhzText,
                    antennaStopMhz = band.stopMhzText,
                    antennaSweep = result.sweep,
                    antennaAnalysis = result.analysis,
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

    // --- Calibration & DSP Controls ---

    fun updateCalS11Params(
        startMhz: String? = null,
        stopMhz: String? = null,
        steps: String? = null,
        overscans: String? = null,
    ) {
        _uiState.update {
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
        _uiState.update {
            it.copy(
                calS21StartMhz = startMhz ?: it.calS21StartMhz,
                calS21StopMhz = stopMhz ?: it.calS21StopMhz,
                calS21Steps = steps ?: it.calS21Steps,
                calS21Overscans = overscans ?: it.calS21Overscans,
            )
        }
    }

    fun matchCalS11ToSweepTab() {
        _uiState.update {
            it.copy(
                calS11StartMhz = it.s11StartMhz,
                calS11StopMhz = it.s11StopMhz,
                calS11Steps = it.s11Steps,
            )
        }
    }

    fun matchCalS21ToSweepTab() {
        _uiState.update {
            it.copy(
                calS21StartMhz = it.s21StartMhz,
                calS21StopMhz = it.s21StopMhz,
                calS21Steps = it.s21Steps,
            )
        }
    }

    fun captureS11Standard(kind: String) {
        val c = requireConnectedClient() ?: return
        activeSweepJob?.cancel()
        activeSweepJob = viewModelScope.launch {
            val st = _uiState.value
            val sim = transport as? SimulatedVnaTransport
            val raw = try {
                sim?.calStandardOverride = when (kind) {
                    "open" -> SimCalStandard.OPEN
                    "short" -> SimCalStandard.SHORT
                    "load" -> SimCalStandard.LOAD
                    else -> null
                }
                executeSingleScan(
                    c = c,
                    mode = ScanMode.S11,
                    startMhzStr = st.calS11StartMhz,
                    stopMhzStr = st.calS11StopMhz,
                    stepsStr = st.calS11Steps,
                    overscansStr = st.calS11Overscans,
                )
            } finally {
                sim?.calStandardOverride = null
            } ?: return@launch
            _uiState.update { cur ->
                val updated = when (kind) {
                    "open" -> cur.rawCal.copy(open = raw)
                    "short" -> cur.rawCal.copy(short = raw)
                    "load" -> cur.rawCal.copy(load = raw)
                    else -> cur.rawCal
                }
                cur.copy(rawCal = updated, s11CalPendingApply = true)
            }
            saveProfileAsync()
            val label = when (kind) {
                "open" -> "Open"
                "short" -> "Short"
                "load" -> "50Ω Load"
                else -> kind
            }
            postLog("Captured S11 $label standard")
        }
    }

    fun captureS21Standard(kind: String) {
        val c = requireConnectedClient() ?: return
        activeSweepJob?.cancel()
        activeSweepJob = viewModelScope.launch {
            val st = _uiState.value
            val sim = transport as? SimulatedVnaTransport
            val raw = try {
                sim?.calStandardOverride = when (kind) {
                    "topen" -> SimCalStandard.ISO
                    "loop" -> SimCalStandard.THRU
                    else -> null
                }
                executeSingleScan(
                    c = c,
                    mode = ScanMode.S21,
                    startMhzStr = st.calS21StartMhz,
                    stopMhzStr = st.calS21StopMhz,
                    stepsStr = st.calS21Steps,
                    overscansStr = st.calS21Overscans,
                )
            } finally {
                sim?.calStandardOverride = null
            } ?: return@launch
            _uiState.update { cur ->
                val updated = when (kind) {
                    "topen" -> cur.rawCal.copy(topen = raw)
                    "loop" -> cur.rawCal.copy(loop = raw)
                    else -> cur.rawCal
                }
                cur.copy(rawCal = updated, s21CalPendingApply = true)
            }
            saveProfileAsync()
            val label = when (kind) {
                "topen" -> "Open (Iso)"
                "loop" -> "Loop (Thru)"
                else -> kind
            }
            postLog("Captured S21 $label standard")
        }
    }

    fun autoCalibrateSimulator() {
        val tr = transport as? SimulatedVnaTransport ?: return
        val c = client ?: return
        activeSweepJob?.cancel()
        activeSweepJob = viewModelScope.launch {
            try {
                val st = _uiState.value
                tr.calStandardOverride = SimCalStandard.OPEN
                val open = executeSingleScan(c, ScanMode.S11, st.calS11StartMhz, st.calS11StopMhz, st.calS11Steps, "1")
                    ?: return@launch
                tr.calStandardOverride = SimCalStandard.SHORT
                val short = executeSingleScan(c, ScanMode.S11, st.calS11StartMhz, st.calS11StopMhz, st.calS11Steps, "1")
                    ?: return@launch
                tr.calStandardOverride = SimCalStandard.LOAD
                val load = executeSingleScan(c, ScanMode.S11, st.calS11StartMhz, st.calS11StopMhz, st.calS11Steps, "1")
                    ?: return@launch

                tr.calStandardOverride = SimCalStandard.ISO
                val topen = executeSingleScan(c, ScanMode.S21, st.calS21StartMhz, st.calS21StopMhz, st.calS21Steps, "1")
                    ?: return@launch
                tr.calStandardOverride = SimCalStandard.THRU
                val loop = executeSingleScan(c, ScanMode.S21, st.calS21StartMhz, st.calS21StopMhz, st.calS21Steps, "1")
                    ?: return@launch

                _uiState.update {
                    it.copy(
                        rawCal = RawCalSet(open = open, short = short, load = load, topen = topen, loop = loop),
                    )
                }
                rebuildCalibrationsAndRecompute(forceApplyS11 = true, forceApplyS21 = true)
                postLog("Simulator S11 + S21 calibrated")
            } finally {
                tr.calStandardOverride = null
            }
        }
    }

    fun applyS11Calibration() {
        val raw = _uiState.value.rawCal
        if (raw.open == null || raw.short == null || raw.load == null) {
            postLog("Capture Open, Short, and Load first.", isError = true)
            return
        }
        rebuildCalibrationsAndRecompute(forceApplyS11 = true)
        postLog("S11 SOL calibration applied")
    }

    fun clearS11Calibration() {
        _uiState.update {
            it.copy(
                rawCal = it.rawCal.copy(open = null, short = null, load = null),
                s11Cal = null,
                thermalStatus = evaluateThermalStatus(null, it.s21Cal, it.thermalHistory),
                s11CalPendingApply = false,
            )
        }
        recomputeCachedSweeps()
        saveProfileAsync()
        postLog("S11 calibration cleared")
    }

    fun applyS21Calibration() {
        val raw = _uiState.value.rawCal
        if (raw.topen == null || raw.loop == null) {
            postLog("Capture Open (Isolation) and Loop (Thru) first.", isError = true)
            return
        }
        rebuildCalibrationsAndRecompute(forceApplyS21 = true)
        postLog("S21 Thru-Isolation calibration applied")
    }

    fun clearS21Calibration() {
        _uiState.update {
            it.copy(
                rawCal = it.rawCal.copy(topen = null, loop = null),
                s21Cal = null,
                thermalStatus = evaluateThermalStatus(it.s11Cal, null, it.thermalHistory),
                s21CalPendingApply = false,
            )
        }
        recomputeCachedSweeps()
        saveProfileAsync()
        postLog("S21 calibration cleared")
    }

    fun runIqAutoCalibration() {
        val c = requireConnectedClient() ?: return
        val raw = _uiState.value.rawCal
        val open = raw.open
        val short = raw.short
        val load = raw.load
        if (open == null || short == null || load == null) {
            postLog("Capture S11 Open, Short, and Load calibration first.", isError = true)
            return
        }
        activeSweepJob?.cancel()
        activeSweepJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAutoCalRunning = true,
                    autoCalStatus = "Scanning 100–200 MHz (800 pts × 4 overscans)...",
                )
            }
            try {
                val rawScan = executeSingleScan(c, ScanMode.S11, "100", "200", "800", "4")
                    ?: return@launch
                _uiState.update { it.copy(autoCalStatus = "Running I/Q grid optimization...") }
                val baseCfg = _uiState.value.dspConfig
                val res = withContext(Dispatchers.Default) {
                    TinyDsp.runIqAutoCalibration(rawScan, open, short, load, baseCfg)
                }
                _uiState.update { cur ->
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
            } finally {
                _uiState.update { it.copy(isAutoCalRunning = false) }
            }
        }
    }

    fun updateDspConfig(transform: (DspConfig) -> DspConfig) {
        _uiState.update { it.copy(dspConfig = transform(it.dspConfig)) }
        rebuildCalibrationsAndRecompute()
    }

    fun setFilterMode(mode: FilterMode) {
        updateDspConfig { it.copy(filterMode = mode) }
    }

    fun resetDspDefaults() {
        _uiState.update { it.copy(dspConfig = DspConfig()) }
        rebuildCalibrationsAndRecompute()
    }

    fun exportCalibrationJsonString(): String {
        val st = _uiState.value
        return CalibrationStorage.serializeCalibrationJson(
            CalibrationProfile(
                dspConfig = st.dspConfig,
                rawCal = st.rawCal,
                genPresetsMhz = st.genPresetsMhz,
            ),
            pretty = true,
        )
    }

    fun importCalibrationJsonString(json: String) {
        try {
            val profile = CalibrationStorage.deserializeCalibrationJson(json)
            _uiState.update {
                it.copy(
                    dspConfig = profile.dspConfig,
                    rawCal = profile.rawCal,
                    genPresetsMhz = mergeWithDefaultGenPresets(profile.genPresetsMhz),
                )
            }
            rebuildCalibrationsAndRecompute(forceApplyS11 = true, forceApplyS21 = true)
            postLog("Imported calibration JSON")
        } catch (t: Throwable) {
            postLog("Invalid calibration JSON: ${t.message}", isError = true)
        }
    }

    // --- RLC & ZIZL Controls ---

    fun updateRlcParams(
        startMhz: String? = null,
        stopMhz: String? = null,
        steps: String? = null,
        overscans: String? = null,
    ) {
        _uiState.update {
            it.copy(
                rlcStartMhz = startMhz ?: it.rlcStartMhz,
                rlcStopMhz = stopMhz ?: it.rlcStopMhz,
                rlcSteps = steps ?: it.rlcSteps,
                rlcOverscans = overscans ?: it.rlcOverscans,
            )
        }
    }

    fun applyRlcPreset(startMhz: String, stopMhz: String, steps: String) {
        _uiState.update {
            it.copy(rlcStartMhz = startMhz, rlcStopMhz = stopMhz, rlcSteps = steps)
        }
    }

    fun moveRlcMarker(markerId: Int, index: Int) {
        _uiState.update { st ->
            val maxIdx = ((st.rlcSweep?.samples?.size ?: 1) - 1).coerceAtLeast(0)
            val clamped = index.coerceIn(0, maxIdx)
            val id = markerId.coerceIn(1, 4)
            st.copy(
                rlcMarkers = st.rlcMarkers + (id to clamped),
                rlcActiveMarkerId = id,
            )
        }
        recomputeCachedSweeps()
    }

    fun selectRlcActiveMarker(markerId: Int) {
        _uiState.update { st ->
            val id = markerId.coerceIn(1, 4)
            if (id in st.rlcMarkers) {
                st.copy(rlcActiveMarkerId = id)
            } else {
                val maxIdx = ((st.rlcSweep?.samples?.size ?: 1) - 1).coerceAtLeast(0)
                st.copy(
                    rlcMarkers = st.rlcMarkers + (id to maxIdx / 2),
                    rlcActiveMarkerId = id,
                )
            }
        }
        recomputeCachedSweeps()
    }

    fun addRlcMarker() {
        _uiState.update { st ->
            val count = st.rlcSweep?.samples?.size ?: 0
            val entry = nextMarkerEntry(st.rlcMarkers, count) ?: return@update st
            st.copy(
                rlcMarkers = st.rlcMarkers + entry,
                rlcActiveMarkerId = entry.first,
            )
        }
        recomputeCachedSweeps()
    }

    fun removeRlcMarker(markerId: Int) {
        _uiState.update { st ->
            if (st.rlcMarkers.size <= 1) return@update st
            val remaining = st.rlcMarkers - markerId
            val nextActive = if (st.rlcActiveMarkerId == markerId) {
                remaining.keys.minOrNull() ?: 1
            } else {
                st.rlcActiveMarkerId
            }
            st.copy(rlcMarkers = remaining, rlcActiveMarkerId = nextActive)
        }
        recomputeCachedSweeps()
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
        _uiState.update { st ->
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
        recomputeCachedSweeps()
    }

    fun runRlcSweep() {
        val c = requireConnectedClient() ?: return
        activeSweepJob?.cancel()
        activeSweepJob = viewModelScope.launch {
            val st = _uiState.value
            val raw = executeSingleScan(
                c = c,
                mode = ScanMode.S11,
                startMhzStr = st.rlcStartMhz,
                stopMhzStr = st.rlcStopMhz,
                stepsStr = st.rlcSteps,
                overscansStr = st.rlcOverscans,
            ) ?: return@launch
            lastRlcRaw = raw
            val mid = (raw.samples.size / 2).coerceAtLeast(0)
            _uiState.update { cur ->
                val clamped = clampMarkers(cur.rlcMarkers, raw.samples.size)
                val updated = if (cur.rlcMarkers.size == 1 && cur.rlcMarkers[1] == 0) {
                    mapOf(1 to mid)
                } else {
                    clamped
                }
                cur.copy(rlcMarkers = updated)
            }
            recomputeCachedSweeps()
        }
    }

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
        _uiState.update {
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
        if (lastCableRaw != null) {
            recomputeCachedSweeps()
        }
    }

    fun runCableMeasure() {
        val c = requireConnectedClient() ?: return
        activeSweepJob?.cancel()
        activeSweepJob = viewModelScope.launch {
            val st = _uiState.value
            val raw = executeSingleScan(
                c = c,
                mode = ScanMode.S11,
                startMhzStr = st.cableStartMhz,
                stopMhzStr = st.cableStopMhz,
                stepsStr = st.cableSteps,
                overscansStr = "1",
            ) ?: return@launch
            lastCableRaw = raw
            recomputeCachedSweeps()
        }
    }

    // --- CW Generator Controls ---

    fun updateGenFreqMhz(text: String) {
        _uiState.update { it.copy(genFreqMhz = text) }
    }

    fun tuneGenerator() {
        val c = requireConnectedClient() ?: return
        val mhz = _uiState.value.genFreqMhz.toDoubleOrNull() ?: 1.0
        val freqHz = TinyProtocol.clampFrequencyHz(mhz * 1e6)
        val formattedMhz = RfFormatters.formatGenFreqInput(freqHz)
        _uiState.update { it.copy(genFreqMhz = formattedMhz) }
        viewModelScope.launch {
            try {
                c.startGenerator(freqHz, _uiState.value.dspConfig.freqCorrection)
                _uiState.update { it.copy(genActive = true, genActiveFreqHz = freqHz) }
            } catch (t: Throwable) {
                appendWireLog(WireLogDir.ERR, 0, "Generator start failed: ${t.message}")
            }
        }
    }

    fun stopGenerator() {
        val c = requireConnectedClient() ?: return
        viewModelScope.launch {
            try {
                c.stopGenerator()
                _uiState.update { it.copy(genActive = false, genActiveFreqHz = null) }
            } catch (t: Throwable) {
                appendWireLog(WireLogDir.ERR, 0, "Generator stop failed: ${t.message}")
            }
        }
    }

    fun nudgeGenerator(deltaHz: Long) {
        val curMhz = _uiState.value.genFreqMhz.toDoubleOrNull() ?: 100.0
        val nextHz = TinyProtocol.clampFrequencyHz(curMhz * 1e6 + deltaHz.toDouble())
        val formattedMhz = RfFormatters.formatGenFreqInput(nextHz)
        _uiState.update { it.copy(genFreqMhz = formattedMhz) }
        if (_uiState.value.genActive) {
            tuneGenerator()
        }
    }

    fun selectGeneratorPreset(freqMhz: Double) {
        val freqHz = TinyProtocol.clampFrequencyHz(freqMhz * 1e6)
        val formatted = RfFormatters.formatGenFreqInput(freqHz)
        _uiState.update { it.copy(genFreqMhz = formatted) }
        if (_uiState.value.genActive) {
            tuneGenerator()
        }
    }

    fun addCurrentGeneratorPreset() {
        val rawMhz = _uiState.value.genFreqMhz.toDoubleOrNull() ?: return
        val rounded = String.format(Locale.US, "%.6f", rawMhz).toDouble()
        if (rounded !in 1.0..3000.0) return
        _uiState.update { st ->
            if (rounded in st.genPresetsMhz) st
            else st.copy(genPresetsMhz = (st.genPresetsMhz + rounded).sorted())
        }
        saveProfileAsync()
    }

    fun removeGeneratorPreset(freqMhz: Double) {
        if (isDefaultGenPreset(freqMhz)) return
        _uiState.update { st ->
            st.copy(genPresetsMhz = st.genPresetsMhz.filterNot { it == freqMhz })
        }
        saveProfileAsync()
    }

    fun exportS11CsvOrNull(): String? = _uiState.value.s11Sweep?.let { TinyDsp.exportS11Csv(it) }

    fun exportS11TouchstoneOrNull(): String? = _uiState.value.s11Sweep?.let { TinyDsp.exportTouchstoneS1p(it) }

    fun exportS21CsvOrNull(): String? = _uiState.value.s21Sweep?.let { TinyDsp.exportS21Csv(it) }

    fun reportStatusMessage(message: String) {
        postLog(message, isError = true)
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
                        val resonances = withContext(Dispatchers.Default) {
                            TinyDsp.detectS11Resonances(sweep.samples)
                        }
                        val mid = (sweep.samples.size / 2).coerceAtLeast(0)
                        _uiState.update { cur ->
                            val markers = applyMinSwrTracking(
                                markers = mapOf(1 to mid),
                                activeMarkerId = 1,
                                samples = sweep.samples,
                                trackMinSwr = cur.s11TrackMinSwr,
                            )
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
                            )
                        }
                        postLog("Loaded ${fileName ?: "file"} (${imported.formatLabel}, ${sweep.samples.size} pts)")
                    }

                    is ImportedSweep.S21 -> {
                        lastS21Raw = null
                        val sweep = imported.sweep
                        val flt = withContext(Dispatchers.Default) {
                            TinyDsp.analyzeS21Filter(sweep.samples)
                        }
                        val mid = (sweep.samples.size / 2).coerceAtLeast(0)
                        _uiState.update {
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
                        postLog("Loaded ${fileName ?: "file"} (${imported.formatLabel}, ${sweep.samples.size} pts)")
                    }
                }
            } catch (t: Throwable) {
                postLog("Load failed: ${t.message ?: "unsupported file"}", isError = true)
            }
        }
    }

    private fun formatSweepMhzParam(hz: Long): String {
        val raw = String.format(Locale.US, "%.4f", hz / 1e6)
        return raw.trimEnd('0').trimEnd('.')
    }

    fun formatZizlPreviewDisplay(): String {
        val st = _uiState.value
        val active = st.isZizlActive
        val lines = buildList {
            formatImpedancePair(
                label = "S11 M${st.s11ActiveMarkerId}",
                measured = st.zizlS11M1Measured,
                deembedded = st.zizlS11M1Deembedded,
                active = active,
            )?.let(::add)
            formatImpedancePair(
                label = "RLC M${st.rlcActiveMarkerId}",
                measured = st.zizlM1Measured,
                deembedded = st.zizlM1Deembedded,
                active = active,
            )?.let(::add)
        }
        return if (lines.isEmpty()) {
            "Run an S11 or RLC sweep to preview impedance shift."
        } else {
            lines.joinToString("\n")
        }
    }

    private fun formatImpedancePair(
        label: String,
        measured: Complex?,
        deembedded: Complex?,
        active: Boolean,
    ): String? {
        if (measured == null) return null
        val mStr = "${RfFormatters.formatFixed(measured.re, 2)}${RfFormatters.formatSigned(measured.im, 2)}j Ω"
        if (deembedded == null || !active) return "$label: $mStr"
        val dStr = "${RfFormatters.formatFixed(deembedded.re, 2)}${RfFormatters.formatSigned(deembedded.im, 2)}j Ω"
        return "$label: $mStr → $dStr"
    }

    override fun onCleared() {
        super.onCleared()
        activeSweepJob?.cancel()
        resetTemperatureTracking()
        logCollectorJob?.cancel()
        runBlocking {
            runCatching { transport?.disconnect() }
        }
        usbMonitor.unregister()
    }
}
