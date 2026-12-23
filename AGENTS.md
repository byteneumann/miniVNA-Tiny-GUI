# AGENTS.md — miniVNA Tiny GUI (Android)

Android Jetpack Compose controller for the **mini Radio Solutions miniVNA Tiny** (`1 MHz – 3 GHz` Vector Network Analyzer, SMA TX/RX ports, USB bus-powered FTDI FT231X bridge) over **USB OTG**, plus a built-in wire-level virtual DUT simulator for offline/emulator development.

## Project Goals
- **Capabilities**: S11 reflection sweeps (RL, SWR, phase, impedance, Smith chart, gray previous-run compare overlay, toggleable Min SWR tracking), S21 transmission sweeps (insertion loss, phase, series-thru impedance, `-3 dB` filter BW/Q, previous-run compare overlay), single-band Antenna Check (worst/marker SWR & `SWR ≤ 2.0` bandwidth), condensed Multi-Band SWR summary across amateur bands, S11 SOL & S21 Thru-Isolation calibration + detector I/Q auto-calibration, live warm-up thermal chart with Logcat recording (`MiniVnaThermal`), RLC / resonance / crystal analysis + `ZIZL` coax feedline de-embedding, 1-port cable length / velocity factor / one-way loss (`-RL / 2`), CW RF signal generator, and CSV / Touchstone `.s1p` / calibration JSON import & export.

## Strict Scope & Safety Guardrails (Mandatory)
- **miniVNA Tiny ONLY**: Never implement or reference non-Tiny hardware variants or legacy serial drivers.
- **No Bootloader / Firmware Flashing**: Never implement firmware flashing, bootloader commands (`"99\r"`), or 230400-baud flashing modes.
- **USB OTG Serial + Simulator Only**: No Bluetooth, no TCP/network transports, and no `/dev/ttyUSB*` access.
- **Two-Layer TX Safety Allow-List**: Enforced both at command-builder time (`TinyProtocol.buildAsciiCommand`) and inside `VnaTransport.write(bytes)` (`UsbOtgFtdiTransport` and `SimulatedVnaTransport` via `TinyProtocol.assertPayloadSafe`) immediately before bytes reach the wire:
  - Allowed ONLY:
    - `9\r` — firmware info (expect `"FW Tiny ..."`)
    - `8\r` — supply voltage (2-byte uint16 LE: `raw * 6.0 / 1024.0`)
    - `10\r` — temperature (2-byte uint16 LE: `raw / 10.0` °C)
    - `7\r<start10>\r<stop10>\r<n>\r0\r` (S11) and `6\r<start10>\r<stop10>\r<n>\r0\r` (S21), with `98_000 <= start10 <= stop10 <= 306_000_000`, `1 <= n <= 25000`, and 5th line `"0"` or `""`
    - `7\r0\r0\r1\r0\r` — generator stop / post-scan RF park (drains 12 dummy bytes)
    - `21\r<f10>\r<f10>\r1\r0\r` — CW generator start (drains 12 dummy bytes)
  - Reject empty or `> 64`-byte payloads, missing trailing `\r` (`0x0D`), any byte outside `'0'..'9'` and `0x0D`, and any unapproved opcode (especially `"99"` and `"2\r..."`).

## Project Overview & Build/Test Commands
- **Module**: Single `:app` module (`app/build.gradle.kts`, `settings.gradle.kts`).
- **SDK & Stack**: Kotlin (`2.2.10`), AGP `9.5.3` (built-in Kotlin—do **not** add `kotlin-android` plugin), Jetpack Compose + Material 3 (BOM `2026.02.01`), `minSdk = 24`, `compileSdk = 37`, `targetSdk = 37`, `com.github.mik3y:usb-serial-for-android:3.8.1` (from JitPack scoped via `includeModule`), Coroutines, `org.json` (`testImplementation(libs.org.json)` for JVM unit tests). JDK 25 via Foojay in Gradle.
- **Packages**: `io.github.byteneumann.minivnatinygui` (`MainActivity.kt`, Gradle `namespace` & `applicationId`) and `com.minivna.tiny` (all app, UI, DSP, protocol, transport, and storage code).
- **Unit tests**: `./gradlew :app:testDebugUnitTest` (or `studio_gradle_build(":app:testDebugUnitTest")`).
- **Debug APK**: `./gradlew :app:assembleDebug` (or `studio_gradle_build(":app:assembleDebug")`).
- **Assets & Binaries**: All tracked binaries (`gradle/wrapper/gradle-wrapper.jar`, `app/src/main/res/mipmap-*/*.png`, and `screenshots/*.png`) are stored as regular git blobs (no Git LFS).
- **Compose previews**: Render via `studio_render_compose_preview` on previews in `MiniVnaTinyApp.kt`, `S11Screen.kt`, `AntennaCheckScreen.kt`, `MultiBandScreen.kt`, `CalibrationScreen.kt`, `DeviceScreen.kt`, `GeneratorScreen.kt`, `RlcZizlScreen.kt`, `AboutScreen.kt`, and `VnaCommonComponents.kt`.

## USB OTG, Wire Protocol & RF DSP Invariants
- **Android USB Host + FTDI**: Uses `UsbManager` + `usb-serial-for-android` `FtdiSerialDriver` with an explicit `ProbeTable` for FT231X (`0x0403:0x6015`) and FT232R (`0x0403:0x6001`) at **921600 baud, 8N1, no flow control**, no DTR/RTS required, **200 ms** post-open settle delay, and RX drain before every command (`FtdiSerialDriver` strips FTDI's 2-byte modem-status header internally; `port.write(bytes, timeout)` returns `Unit`).
- **USB Permission & Broadcasts (API 31–37)**: Request permission via `PendingIntent.FLAG_MUTABLE` with an explicit `Intent` (`setPackage(context.packageName)`) to satisfy Android 14+. Register `ACTION_USB_PERMISSION`, `ACTION_USB_DEVICE_ATTACHED`, and `ACTION_USB_DEVICE_DETACHED` with `ContextCompat.RECEIVER_NOT_EXPORTED`, and extract devices via `IntentCompat.getParcelableExtra`.
- **`purgeHwBuffers` Parameter Order**: In `usb-serial-for-android:3.8.1`, `purgeHwBuffers(purgeWriteBuffers, purgeReadBuffers)` takes TX first and RX second—call `purgeHwBuffers(true, true)` plus a short-timeout read loop before every command since binary responses have no framing or checksum.
- **Wire Encoding & Sample Layout**:
  - Always represent frequencies in Hz as `Long` (`3_000_000_000L > Int.MAX_VALUE`); wire frequency unit is **10 Hz** (`round(freqHz * freqCorrection / 10.0)`).
  - 12-byte samples are interleaved unsigned 24-bit little-endian `[p1, p3, p2, p4]` -> `I = (p1 - p2) / 2.0`, `Q = (p3 - p4) / 2.0`.
  - Scan timeout heuristic: `max(5000L, (1L + remainingBytes / 307L) * 1000L)`, refreshed on forward progress.
  - `MiniVnaTinyClient` serializes all I/O with a `Mutex` on `Dispatchers.IO` and sends post-scan RF park (`"7\r0\r0\r1\r0\r"` + 12-byte drain) to minimize thermal drift (including under `NonCancellable` on cancellation).
  - `SimulatedVnaTransport` guards `f <= 0.0` (RF park dummy sample) before `Double.roundToInt()` to prevent `NaN` exceptions.
- **Calibration & DSP Rules**:
  - **Contiguous 6-block calibration (default)**: Gap-free blocks (`1–30M`, `30–100M`, `100–300M`, `300M–1G`, `1–2G`, `2–3G`; default `400` pts/block, `2` overscans; `S → O → L` batch capture with `Custom` range fallback toggle). Each block is filtered and switch-point-suppressed independently before solving 3-term SOL error terms (standard signs: `Open = +1`, `Short = -1`, `Load = 0`). Strict 100% coverage: sweeps not completely covered by a contiguous calibrated span run uncalibrated (`calibrated = false`).
  - **Temp & I/Q compensation**: `tempRefC`, `tempCorrection`, `gainCorrection`, `phaseCorrectionDeg`, `ifPhaseCorrectionDegPerC`, and 100–200 MHz I/Q auto-cal (using the `vhf` `100–300 MHz` block) are implemented, with `DspConfig.enableTempIqComp` defaulting to **`false`** until calibrated after warm-up.
  - **Switch-point suppression & filters**: Suppress oscillator switch spikes at `1_045_000_000L` Hz and `1_525_000_000L` Hz on both cal and DUT scans. Support `none`, `ma4`, `ma10`, and all 5 centered zero-phase 45/77-tap FIR presets.
  - **Scaling & Phase Wrap**: Uncalibrated S11/S21 dBFS uses `ADC_FULL_SCALE = 8388608.0` (`2^23`); uncalibrated S11 Smith/SWR uses a 95th-percentile bounded proxy (`normMag <= 0.90`, proxy SWR `<= 19.0`). Calibrated S11 SWR caps at `999.9` (`mag >= 0.998`). Wrap S21 phase into `(-180.0, 180.0]` via `±360.0` and normalize `-0.0` to `0.0`.
  - **Persistence & Locale**: Persist calibration profiles atomically as v2 JSON in `context.filesDir` (`minivna_calibration_v2.json` via `VnaFileStorage.defaultCalibrationFile(context)`, `{ schemaVersion: 2, calType, dspConfig, rawCal, genPresetsMhz }` schema—no v1 migration, never `SharedPreferences`). Always format CSV, Touchstone `.s1p`, and numeric strings with `Locale.US`.

## Where to Find What

All Kotlin paths below are relative to `app/src/main/java/com/minivna/tiny/` unless noted otherwise.

### Entry, Manifest, Assets & Navigation
- `app/src/main/AndroidManifest.xml` — USB host feature (`android.hardware.usb.host`), `USB_DEVICE_ATTACHED` filter, `android:allowBackup="false"`, `android:fullBackupContent="false"`, no `WRITE_EXTERNAL_STORAGE` or `INTERNET`, `singleTop` activity with `configChanges` for smooth lock/unlock orientation restoration.
- `app/src/main/res/xml/data_extraction_rules.xml` — Excludes all cloud-backup and device-transfer domains.
- `app/src/main/res/xml/device_filter.xml` — FTDI USB VID/PID hardware filter.
- `app/src/main/assets/` — Bundled `LICENSE` and `THIRD_PARTY_NOTICES.txt` viewable in-app from `AboutScreen`.
- `app/src/main/java/io/github/byteneumann/minivnatinygui/MainActivity.kt` — Edge-to-edge host, `FLAG_KEEP_SCREEN_ON`, narrow `themeMode` collection, USB intent forwarding, and screen lock/unlock landscape orientation restoration via `OrientationRestoreTracker`.
- `ui/MiniVnaTinyApp.kt` — Adaptive navigation (`52.dp` `PortraitNavStrip` top bar / `64.dp` `LandscapeNavRail` left rail) collecting narrow `scanProgress` and `thermalUiState` flows, single wide `ScreenSelectorDropdown` listing `Device Info` plus all measurement/tool screens, screenshot capture, contextual save/load menu wiring, `⋮` `OverflowMenuButton` (Light/Dark theme toggle, `Storage Folders…`, `About`), `BackHandler` from `About`, and SAF document & per-media-type folder (`OpenDocumentTree`) launchers.

### State & Presets
- `viewmodel/VnaViewModel.kt` — Central `VnaViewModel` & `VnaUiState`: USB/Sim connection (`connectionHint` inline errors, actionable error snackbars, saved-file snackbars, awaiting `getDeviceStatus()` to reject non-Tiny FTDI hardware), `10 s` idle background temperature polling, 45-min `thermalHistory` + `ThermalStatus` convergence tracking, unconditional `MiniVnaThermal` logs & debug-only `MiniVnaTiny` wire diagnostics, `clearThermalHistory`, S11/S21/Antenna Check/Multi-Band/Cable/RLC/Gen sweeps (`continuousTarget` + `isMultiBandRunning`), previous-run compare snapshots, per-marker Min SWR tracking, `antennaShowX` / `antennaShowRl` mutual exclusion, independent persisted Antenna Check scales (`antennaSwrScaleMode`, `antennaOhmScaleMode`, `antennaDbScaleMode`, `antennaMinSwrMarkerId`), `OrientationRestoreTracker`, `RlcDisplayMode`, global ZIZL application to S11/Antenna/Multi-Band/RLC sweeps (never S21/Cable), linear calibration state (`s11CalPendingApply`, `s21CalPendingApply`), property persistence, per-media-type storage folder selection/reset, and streaming URI import (`importCalibrationFromUri`, `importSweepFromUri`) with source isolation.
- `viewmodel/VnaBandPresets.kt` — `VnaBandPresets` (`HF`, `VHF`, `UHF`, `FULL`), `PlotViewMode`, `RlcDisplayMode` (`SPLIT`, `PLOT`, `SMITH`, `INFO`), `SwrScaleMode`, `DbScaleMode`, `ImpedanceScaleMode`, marker helpers (`findBestNewMarkerIndex`, `findMinSwrIndex`, `toggleMinSwrMarkerId`, `applyMinSwrTracking`, `moveMarkerIfAllowed`, `selectMarkerEntry`, `addMarkerEntry`, `removeMarkerEntry`).
- `viewmodel/AmateurBands.kt` — Pure-Kotlin IARU Region 1 amateur radio bands (`160m`–`13cm`), `HF_BAND_IDS`, `HF_CORE_BAND_IDS`, `VHF_UHF_BAND_IDS`, `DEFAULT_MULTIBAND_IDS`, `MultiBandStatus`, `MultiBandEntryResult`, `formatSwrCompact`, `formatMultiBandHeadline`, and `formatMultiBandSubline`.
- `viewmodel/OrientationRestorePolicy.kt` — Pure-Kotlin `LandscapeSide` & `OrientationRestoreTracker`.
- `viewmodel/ThermalStability.kt` — Pure-Kotlin `ThermalState` (`UNKNOWN`, `WARMING`, `READY`, `STABLE`), `TempSample`, `ThermalStatus` (orthogonal `CALIBRATION_WARNING` flags for `|T - T_cal| > 2.0 °C`), `ThermalPlotPoint`, and `ThermalStability` tuned to the fitted 0–30 min two-exponential warm-up model (`T(t) = 20.3000 + 10.0510·(1 - exp(-t/94.3707)) + 17.2447·(1 - exp(-t/469.0488))`, `T∞ ≈ 47.5957 °C`; `< 20 s` span stays `UNKNOWN` and displays `"%.1f °C · Unknown"`; OLS `|dT/dt|` thresholds: `< 0.2` Stable/emerald, `< 0.5` Ready/lime, `>= 0.5` Warming/orange; `45 min` rolling history).

### Screens (`ui/screens/`)
- `DeviceScreen.kt` — `VnaAppIcon` header, USB OTG / Simulator connection, Virtual DUT selector, calibration/telemetry status (red drift warning when `|T - T_cal| > 2.0 °C`), and `ThermalWarmupCard` (confirm dialog on Clear, `"Unknown"` pill for `UNKNOWN`).
- `S11Screen.kt` — Reflection sweeps with left-aligned Play/Continuous/(Stop)/Compare controls, gray previous-run overlay (`CartesianChart` + `SmithChart`), toggleable `Min SWR` marker tracking, trace toggles, resonance markers, ZIZL active badge/de-embedding, color-matched marker footer segments, `SweepConfigDialog` with expert-gated `Raw |I+jQ|` & `Overscans`.
- `S21Screen.kt` — Transmission loss/phase/series-Z sweeps with left-aligned Play/Continuous/(Stop)/Compare controls, gray previous-run overlay, color-matched marker footer segments, peak/BW/Q filter readout, and `SweepConfigDialog`.
- `CalibrationScreen.kt` — `CalSubTab`, shared `CalStandardTabContent` for contiguous 6-block (`Blocks` | `Custom`) `S → O → L` and `S21 Thru` batch capture flows, `VnaConfirmDialog` on Clear / Reset Defaults, guided 4-step `DSP / IQ` auto-calibration with draft + explicit `Apply Factors` in `Expert: Correction Factors`, `ZIZL` coax de-embedding tab (metric `m` & `dB / 100 m`, applies to S11/Antenna/Multi-Band/RLC) with validation & local preview, and JSON import/export.
- `CableScreen.kt` — Coax length / velocity factor sweeps with left-aligned Play/(Stop) controls (uses `SimulatedVnaTransport.dutOverride = VirtualDut.COAX_3M5_RG58` in simulator mode), metric length (`m`) & loss (`dB / 100 m`), `COAX_VF_PRESETS`, `VnaConfigDialog` with collapsible `Expert settings`, and `rememberSaveable` Phase/Loss/Table view tabs.
- `RlcZizlScreen.kt` — Component RLC sweeps with left-aligned Play/(Stop) controls, XLCR resonance analysis, rotation-safe `RlcDisplayMode` (`SPLIT`/`PLOT`/`SMITH`/`INFO`), one-item-per-line `RlcInfoPanel`, and clickable ZIZL active banner jumping to `Cal → ZIZL`.
- `GeneratorScreen.kt` — CW RF signal generator (1–3000 MHz) with unified editable frequency field + `RF ON`/`RF OFF` toggle, aligned `+` over `-` nudge rows, non-deletable ham radio band presets (`160m`–`13cm`) + custom saved presets with `36.dp` Close icon target.
- `AntennaCheckScreen.kt` — Single-band antenna SWR dip check with independent persisted SWR/X/RL scales, `Worst SWR` / `Min SWR` / interpolated `SWR ≤ 2.0` bandwidth KPIs, full-area SWR chart with dashed `SWR 2` and `X=0` ref lines, `X=0` resonance markers from `state.antennaResonances`, per-marker `Min SWR` tracking, and CSV/`.s1p` export.
- `MultiBandScreen.kt` — Condensed Multi-Band SWR summary across selected amateur bands (`LazyVerticalGrid`: 2-col portrait / 4-col landscape) with drill-down to `AntennaCheckScreen`.
- `AboutScreen.kt` — Adaptive portrait/landscape About screen: `VnaAppIcon`, dynamic `versionName (versionCode)` & `applicationId`, author/GitHub links, offline privacy statement, horizontally scrollable non-wrapping in-app viewers for bundled `LICENSE` and `THIRD_PARTY_NOTICES.txt`, disclaimer, and third-party library list.

### Charts, Shared UI, Formatters & Theme
- `ui/charts/ThermalHistoryChart.kt` — Dual-axis warm-up chart using `Modifier.drawWithCache` and `rememberTextMeasurer(cacheSize = 32)`, linear left `°C` axis and logarithmic right `|K/min|` (`|dT/dt|`) axis, rate-stability bands tied directly to `ThermalStability`, optional dashed `T_calibration` hairline, no text inside plot area.
- `ui/charts/CartesianChart.kt` — Dual-axis plot with static layer cached via `Modifier.drawWithCache` and separate dynamic marker overlay `Canvas`, `rememberTextMeasurer(cacheSize = 64)`, gray previous-run compare series, dashed ref lines, `48.dp` touch-down selection & speed-reduced drag-only marker scrubbing.
- `ui/charts/SmithChart.kt` — Normalized unit-circle Smith chart with static layer cached via `Modifier.drawWithCache` and separate dynamic marker overlay `Canvas`, `rememberTextMeasurer(cacheSize = 32)`, optional gray `referenceSamples`, non-overlapping resonance badges, and drag-only marker movement.
- `ui/charts/ChartMath.kt` — Axis auto-ranging (`computeAxisRange` with 8% bottom / 22% top marker headroom in Auto mode, `niceStep`, `computeGridTicks`), badge collision solver, and marker drag helpers.
- `ui/components/VnaCommonComponents.kt` — `VnaAppIcon`, `CompactIconActionButton`, `VnaConfigDialog` (using `LocalWindowInfo` + `LocalDensity`), `VnaConfirmDialog`, `CollapsibleExpertSection`, `CompactCheckboxRow`, `SelectAllFieldState` / `rememberSelectAllTextFieldState` (with `SideEffect` sync), `CompactNumericField`, `MultiMarkerBar` (`34.dp` min control heights), `StatusBadge`, `PresetDropdownButton`, `SweepConfigDialog`, `NavQuickAccessButtons`, `StorageLocationDialog`, `VnaSectionCard`.
- `format/RfFormatters.kt` — Pure-Kotlin `HALF_SPACE`, `parseDecimalOrNull`, `formatFreq`, `formatFreqCompact`, `formatFreqShort`, `formatSwr`, `formatEng`, `formatGenFreqInput`.
- `ui/theme/VnaTheme.kt` — `VnaColorPalette` (`DarkVnaPalette`, `LightVnaPalette`), action/contrast tokens (`actionPositive`, `onActionPositive`, `onLightBadge`, `onDarkBadge`), trace colors, and thermal usability tokens.

### RF DSP (`dsp/`)
- `dsp/CalibrationBlocks.kt` — Pure-Kotlin `CalScopeMode`, `CalBlockDef`, and `CalibrationBlocks`, contiguous interval merging, strict `coversRange`, and `formatCoverageSummary`.
- `dsp/TinyDsp.kt` — SOL/Thru error-term math, lazy cached ordered segment lookups, segmented multi-block calibration, strict 100% range coverage enforcement, S11/S21 sweep computation, I/Q auto-calibration, O(N) monotonic-deque resonance detection, `analyzeAntennaCheck`, S21 filter BW/Q, cable length/loss, RLC analysis, and CSV/Touchstone `.s1p` exporters.
- `dsp/Complex.kt` — `Complex` arithmetic/polar helpers and `wrapPhase180`.
- `dsp/FirPresets.kt` — FIR filter presets (`FilterMode`).
- `dsp/TransmissionLineZizl.kt` — Coax cable presets (`COAX_TL_PRESETS`), feet-based `getTransmissionLineParams` transmission-line de-embedding core, and metric UI conversion helpers.

### Protocol, Client & Transport
- `protocol/TinyProtocol.kt` — miniVNA Tiny wire commands, frequency clamping, ADC/temp/supply decoders.
- `client/MiniVnaTinyClient.kt` — High-level async scan, generator, and device status client.
- `transport/VnaTransport.kt` — Transport interface & wire logging types (`WireLogEntry`).
- `transport/UsbOtgFtdiTransport.kt` — FTDI USB OTG serial driver (monotonic `elapsedRealtime()` deadlines, `NonCancellable` disconnect).
- `transport/UsbOtgMonitor.kt` — USB attach/detach & permission broadcast receiver.
- `transport/SimulatedVnaTransport.kt` — Virtual DUT simulator (`VirtualDut` and separate `SimCalStandard` for calibration fixtures; synchronized chunked RX buffer; supports `dutOverride`).

### Storage & Parsers (`storage/`)
- `storage/VnaFileStorage.kt` — `StorageMediaType` (`SCREENSHOTS`, `SWEEP_EXPORTS`, `CALIBRATION_EXPORTS`), per-media-type `StorageSettings` (independent SAF tree URIs; app-private storage fallback on API 24–28), `defaultCalibrationFile(context)`, `AppPreferences` (`androidx.core.content.edit`, comma-separated `encodeEnumNames`/`decodeEnumNames`), and unified MediaStore/SAF/legacy PNG/CSV/S1P writers with orphan cleanup.
- `storage/CalibrationStorage.kt` — Pure-Kotlin `CalibrationProfile`, `S11BlockRawCal`, `S21BlockRawCal`, & v2 `RawCalSet` JSON persistence with streaming writer, atomic temp-file rename, input bounds validation, `allSourcesMatch`, `DEFAULT_HAM_BAND_PRESETS`, `DEFAULT_GEN_PRESETS`, and `mergeWithDefaultGenPresets`.
- `storage/SweepFileParser.kt` — Streaming `SweepFileParser` (`ImportedSweep.S11` / `ImportedSweep.S21`) for `.s1p` and `.csv` import with `MAX_IMPORT_SAMPLES = 50_000`.

### Unit Tests (`app/src/test/java/com/minivna/tiny/`)
- `TinyProtocolAndSafetyTest.kt` — Protocol framing, clamping, decoders, safety checks.
- `TinyDspAndCalibrationTest.kt` — SOL/Thru calibration, S11/S21 math, filters, cable, RLC, ZIZL, regression guards.
- `CalibrationStorageAndChartMathTest.kt` — JSON calibration storage hardening, streaming round-trip, & axis range math.
- `FieldUiAndStorageTest.kt` — Band presets, storage URI/filename helpers, `pathFor` API 24–28 fallback, marker spacing, resonance detection, scale enums.
- `SweepFileParserAndUiLogicTest.kt` — Drag helpers, formatting, `parseDecimalOrNull`, enum pref codec, coax presets, `ThermalStability` (`UNKNOWN` startup span, thresholds, 45-min history, plot series, fitted model, Console log formatter, usability colors), ham band presets, CW generator step alignment, metric ZIZL conversion, colored marker segments, `RlcDisplayMode`, per-media-type `StorageSettings`, trace color distinctness, select-all-on-focus input helpers, Min SWR tracking, gray compare overlay series, `AmateurBands` & `analyzeAntennaCheck`, `buildAntennaChartData`, `MultiBandEntryResult`, `CalibrationBlocks`, and `.s1p`/`.csv` parser round-trips.

## Architecture Conventions & Pitfalls
- **Pure-Kotlin core**: Keep DSP (`dsp/`), chart math (`ChartMath`), formatters (`format/RfFormatters`), `CalibrationStorage`, file parsers (`SweepFileParser`), `AmateurBands`, marker helpers, `SelectAllFieldState` helpers, and `ThermalStability` free of Android framework dependencies so `:app:testDebugUnitTest` runs on the JVM without Robolectric.
- **Dual-theme colors**: Always use `VnaTheme.colors` instead of hardcoded colors so both Night Dark and Sunlight Light modes remain legible.
- **Thermal usability colormap**: `UNKNOWN` (no reading or `< 20 s` span) uses neutral `textSubtle`/`textPrimary` (`"Unknown"` pill); rate-based `|dT/dt|` states map emerald (`thermalStable`, `< 0.2 °C/min`), lime (`thermalReady`, `< 0.5 °C/min`), and orange (`thermalWarming`, `>= 0.5 °C/min`). Red (`thermalCalWarn`) signals orthogonal `CALIBRATION_WARNING` (`|T - T_cal| > 2.0 °C`).
- **App icon in Compose**: Never pass adaptive icon `R.mipmap.ic_launcher` to `painterResource` (crashes on API 26+). Use `VnaAppIcon` (`R.drawable.ic_launcher_background` + scaled `R.mipmap.ic_launcher_foreground`).
- **Split layout orientation**: Portrait `SPLIT` mode in `S11Screen` and `RlcZizlScreen` puts `SmithChart` on top and `CartesianChart` on bottom; landscape `SPLIT` puts `SmithChart` left and `CartesianChart` right.
- **Drag-only move & tap-to-select markers**: Touch-down selects a marker within `48.dp` via `onMarkerSelect` without moving it; `CartesianChart` scrubs with `ChartMath.stepReducedDragX` after drag threshold; locked Min SWR markers (`draggable = false`) are selectable but not draggable.
- **Metric UI units**: Display coax length in `m` and attenuation in `dB / 100 m` across `CableScreen` and `Cal → ZIZL`, converting only at the boundary to `TransmissionLineZizl`'s internal feet-based formulas.
- **Graph trace color map & compare overlay**: Keep `RL`/`S21` red, `SWR` yellow, `Phase` green, `|Z|` cyan, `R` orange, `X` blue, `Raw` slate, and previous-run `traceCompare` gray. Previous-run reference traces are drawn behind live traces with independent `frequenciesHz`, do not skew Y-axis auto-ranging, and freeze at continuous-sweep start.
- **Left-side thumb controls & select-all inputs**: Keep Play/Continuous/(Stop)/Compare buttons on the left edge of sweep toolbars, and wire frequency/numeric text fields through `rememberSelectAllTextFieldState`.
- **Logging policy**: Only `MiniVnaThermal` logs unconditionally in release builds (thermal samples); all `MiniVnaTiny` wire/diagnostic logs are gated on `isDebugBuild` and must never emit user folder paths or filenames.
- **Linear calibration gating & Simulator isolation**: `captureS11Standard`/`captureS21Standard` mark `s11CalPendingApply`/`s21CalPendingApply = true` without auto-applying (parking TX RF in `finally` if interrupted). Connecting real USB hardware triggers `purgeNonUsbCalibration()`. Connecting Simulator stashes saved non-sim calibration and uses `simRawCal` in memory only (via `RawCalSet.filterSource`). Calibration JSON imports reject mismatched sources.
- **Landscape-safe dialogs**: Build config/confirmation dialogs with `VnaConfigDialog` / `VnaConfirmDialog` (`LocalWindowInfo` + `LocalDensity`), above-label `CompactNumericField`, `CompactCheckboxRow`, and collapsed `CollapsibleExpertSection`.
- **Compact portrait footer**: Keep `StatusBadge` outside scrollable/weighted rows in `MultiMarkerBar`, and render one full-width row per marker when `< 560.dp`.
- **File import quirks**: `ActivityResultContracts.OpenDocument()` for `.s1p`/`.csv` must launch with `arrayOf("*/*")` because Android does not map `.s1p` to a standard MIME type. Clear `lastS11Raw`/`lastS21Raw` on sweep import so `recomputeCachedSweeps()` does not overwrite loaded files.
- **Preference set encoding**: `AppPreferences` uses `prefs.contains(key)` plus comma-separated `encodeEnumNames`/`decodeEnumNames` instead of `getStringSet` so an explicitly empty selection persists cleanly across restarts.
