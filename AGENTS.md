# AGENTS.md — miniVNA Tiny GUI (Android)

Android Jetpack Compose controller for the **mini Radio Solutions miniVNA Tiny** (`1 MHz – 3 GHz` Vector Network Analyzer, SMA TX/RX ports, USB bus-powered FTDI FT231X bridge) over **USB OTG**, plus a built-in wire-level virtual DUT simulator for offline/emulator development.

## Project Goals
- **Capabilities**: S11 reflection sweeps (RL, SWR, phase, impedance, Smith chart), S21 transmission sweeps (insertion loss, phase, series-thru impedance, `-3 dB` filter BW/Q), S11 SOL & S21 Thru-Isolation calibration + detector I/Q auto-calibration, live warm-up thermal chart with Console/Logcat recording, RLC / resonance / crystal analysis + `ZIZL` coax feedline de-embedding, 1-port cable length / velocity factor / one-way loss (`-RL / 2`), CW RF signal generator, raw allow-listed protocol console, and CSV / Touchstone `.s1p` / calibration JSON import & export.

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
- **SDK & Stack**: Kotlin (`2.2.10`), AGP `9.5.3` (built-in Kotlin—do **not** add `kotlin-android` plugin), Jetpack Compose + Material 3 (BOM `2026.02.01`), `minSdk = 24`, `compileSdk = 37`, `targetSdk = 37`, `com.github.mik3y:usb-serial-for-android:3.8.1` (from JitPack; backticked as ``libs.usb.serial.`for`.android`` in Kotlin DSL), Coroutines, `org.json` (`testImplementation(libs.org.json)` for JVM unit tests).
- **Packages**: `com.byteneumann.minivnatinygui` (`MainActivity.kt`, Gradle namespace & `applicationId`) and `com.minivna.tiny` (all app, UI, DSP, protocol, transport, and storage code).
- **Unit tests**: `./gradlew :app:testDebugUnitTest` (or `studio_gradle_build(":app:testDebugUnitTest")`).
- **Debug APK**: `./gradlew :app:assembleDebug` (or `studio_gradle_build(":app:assembleDebug")`).
- **Compose previews**: Render via `studio_render_compose_preview` on previews in `MiniVnaTinyApp.kt`, `S11Screen.kt`, `CalibrationScreen.kt`, `DeviceScreen.kt`, `GeneratorScreen.kt`, `RlcZizlScreen.kt`, and `VnaCommonComponents.kt`.

## USB OTG, Wire Protocol & RF DSP Invariants
- **Android USB Host + FTDI**: Uses `UsbManager` + `usb-serial-for-android` `FtdiSerialDriver` with an explicit `ProbeTable` for FT231X (`0x0403:0x6015`) and FT232R (`0x0403:0x6001`) at **921600 baud, 8N1, no flow control**, no DTR/RTS required, **200 ms** post-open settle delay, and RX drain before every command (`FtdiSerialDriver` strips FTDI's 2-byte modem-status header internally; `port.write(bytes, timeout)` returns `Unit`).
- **USB Permission & Broadcasts (API 31–37)**: Request permission via `PendingIntent.FLAG_MUTABLE` with an explicit `Intent` (`setPackage(context.packageName)`) to satisfy Android 14+. Register `ACTION_USB_PERMISSION`, `ACTION_USB_DEVICE_ATTACHED`, and `ACTION_USB_DEVICE_DETACHED` with `ContextCompat.RECEIVER_NOT_EXPORTED`, and extract devices via `IntentCompat.getParcelableExtra`.
- **`purgeHwBuffers` Parameter Order**: In `usb-serial-for-android:3.8.1`, `purgeHwBuffers(purgeWriteBuffers, purgeReadBuffers)` takes TX first and RX second—call `purgeHwBuffers(true, true)` plus a short-timeout read loop before every command since binary responses have no framing or checksum.
- **Wire Encoding & Sample Layout**:
  - Always represent frequencies in Hz as `Long` (`3_000_000_000L > Int.MAX_VALUE`); wire frequency unit is **10 Hz** (`round(freqHz * freqCorrection / 10.0)`).
  - 12-byte samples are interleaved unsigned 24-bit little-endian `[p1, p3, p2, p4]` -> `I = (p1 - p2) / 2.0`, `Q = (p3 - p4) / 2.0`.
  - Scan timeout heuristic: `max(5000L, (1L + remainingBytes / 307L) * 1000L)`, refreshed on forward progress.
  - `MiniVnaTinyClient` serializes all I/O with a `Mutex` on `Dispatchers.IO` and sends post-scan RF park (`"7\r0\r0\r1\r0\r"` + 12-byte drain) to minimize thermal drift.
  - `SimulatedVnaTransport` guards `f <= 0.0` (RF park dummy sample) before `Double.roundToInt()` to prevent `NaN` exceptions.
- **Calibration & DSP Rules**:
  - **Single-grid calibration (default)**: Uniform grid (default `1000` steps, `2` overscans) with linear interpolation of raw complex standards (`m_open`, `m_short`, `m_load`) onto the DUT grid before solving 3-term SOL error terms (standard signs: `Open = +1`, `Short = -1`, `Load = 0`).
  - **Temp & I/Q compensation**: `tcf`, `gainCorrection`, `phaseCorrectionDeg`, `ifPhaseCorrectionDegPerC`, and 100–200 MHz I/Q auto-cal are implemented, with `DspConfig.enableTempIqComp` defaulting to **`false`** until calibrated after warm-up.
  - **Switch-point suppression & filters**: Suppress oscillator switch spikes at `1_045_000_000L` Hz and `1_525_000_000L` Hz on both cal and DUT scans. Support `none`, `ma4`, `ma10`, and all 5 centered zero-phase 45/77-tap FIR presets.
  - **Scaling & Phase Wrap**: Uncalibrated S11/S21 dBFS uses `ADC_FULL_SCALE = 8388608.0` (`2^23`); uncalibrated S11 Smith/SWR uses a 95th-percentile bounded proxy (`normMag <= 0.90`, proxy SWR `<= 19.0`). Calibrated S11 SWR caps at `999.9` (`mag >= 0.998`). Wrap S21 phase into `(-180.0, 180.0]` via `±360.0` and normalize `-0.0` to `0.0`.
  - **Persistence & Locale**: Persist calibration profiles atomically as JSON in `context.filesDir` (`minivna_calibration_v1.json`, `{ dspConfig, rawCal }` schema—never `SharedPreferences`). Always format CSV, Touchstone `.s1p`, and numeric strings with `Locale.US`.

## Where to Find What

All Kotlin paths below are relative to `app/src/main/java/com/minivna/tiny/` unless noted otherwise.

### Entry, Manifest & Navigation
- `app/src/main/AndroidManifest.xml` — USB host feature (`android.hardware.usb.host`), `USB_DEVICE_ATTACHED` filter, `singleTop` activity with `configChanges` for smooth lock/unlock orientation restoration.
- `app/src/main/res/xml/device_filter.xml` — FTDI USB VID/PID hardware filter.
- `app/src/main/java/com/byteneumann/minivnatinygui/MainActivity.kt` — Edge-to-edge host, `FLAG_KEEP_SCREEN_ON`, theme switching, USB intent forwarding, and screen lock/unlock landscape orientation restoration via `OrientationRestoreTracker`.
- `ui/MiniVnaTinyApp.kt` — Adaptive navigation (`52.dp` `PortraitNavStrip` top bar / `64.dp` `LandscapeNavRail` left rail) with tinted usability-colored temperature pill stacked beneath the status dot + USB icon inside `DeviceNavButton`, persistent `•••` / `More` menu beside one pinned secondary tab, screenshot capture, save/load menu wiring, SAF document & per-media-type folder (`OpenDocumentTree`) launchers.

### State & Presets
- `viewmodel/VnaViewModel.kt` — Central `VnaViewModel` & `VnaUiState`: USB/Sim connection (`connectionHint` inline errors, saved-file-only snackbars), `10 s` idle background temperature polling, 45-min `thermalHistory` + `ThermalStatus` convergence tracking, `MiniVnaThermal` Logcat & Console logging, `clearThermalHistory`, S11/S21/Cable/RLC/Gen sweeps, `s11OhmScaleMode` / `s21OhmScaleMode`, `OrientationRestoreTracker`, `RlcDisplayMode` state, global ZIZL application to S11 & RLC sweeps (never S21/Cable), linear calibration state (`s11CalPendingApply`, `s21CalPendingApply`), property persistence, per-media-type storage folder selection/reset, and CSV/S1P file import (`importSweepFile`).
- `viewmodel/VnaBandPresets.kt` — `VnaBandPresets` (`HF`, `VHF`, `UHF`, `FULL`), `PlotViewMode`, `RlcDisplayMode` (`SPLIT`, `PLOT`, `SMITH`, `INFO`), `SwrScaleMode`, `DbScaleMode`, `ImpedanceScaleMode` (`Auto`, `±10Ω`, `±100Ω`, `±1000Ω`), `findBestNewMarkerIndex`.
- `viewmodel/OrientationRestorePolicy.kt` — Pure-Kotlin `LandscapeSide` & `OrientationRestoreTracker` (grace-period + sustained-portrait release after unlocking into landscape).
- `viewmodel/ThermalStability.kt` — Pure-Kotlin `ThermalState` (`UNKNOWN`, `COLD`, `WARMING`, `READY`, `STABLE`), `TempSample`, `ThermalStatus` (with orthogonal `CALIBRATION_WARNING` flags `s11CalTempWarning` / `s21CalTempWarning` for `|T - T_cal| > 2.0 °C`), `ThermalPlotPoint`, and `ThermalStability` tuned to the fitted 0–30 min two-exponential warm-up model (`T(t) = 20.3000 + 10.0510·(1 - exp(-t/94.3707)) + 17.2447·(1 - exp(-t/469.0488))`, `T∞ ≈ 47.5957 °C`; rate-based OLS `|dT/dt|` thresholds: `< 0.2 °C/min` Stable/emerald, `< 0.5 °C/min` Ready/lime, `< 2.0 °C/min` Warming/orange, else Cold/blue, `45 min` rolling history, `fittedModelTempC`, `fittedModelRateCPerMin`, `computeTempAxisRange`, `computeRateAxisRange`, `buildPlotSeries`, `computePlotDurationSec`, `computeTimeTickStepMin`, `formatConsoleLogLine`, `formatCalWarningSummary`).

### Screens (`ui/screens/`)
- `DeviceScreen.kt` — App icon header (`ic_launcher_background` + scaled `ic_launcher_foreground`), USB OTG / Simulator connection, Virtual DUT selector, calibration/telemetry status (`S11/S21: Not calibrated`, with red drift warning when `|T - T_cal| > 2.0 °C`), `ThermalWarmupCard` (compact readout + `°C`/`K/min` legend above dual-axis `ThermalHistoryChart`, direct state-colored pill, cal drift warning row, and clear button), and per-media-type `Storage Folders` (`Select…` / reset) card.
- `S11Screen.kt` — Reflection sweeps, trace toggles (`RL`, `SWR`, `R`, `X`, `|Z|`, `φ`, `Raw`), resonance markers, ZIZL active badge/de-embedding, color-matched marker footer segments, `SweepConfigDialog` with expert-gated `Raw |I+jQ|` & `Overscans`, and Portrait (`SmithChart` top / `CartesianChart` bottom) & Landscape split/single views.
- `S21Screen.kt` — Transmission loss/phase/series-Z sweeps, color-matched marker footer segments, peak/BW/Q filter readout, and `SweepConfigDialog` with expert-gated `Raw |I+jQ|` & `Overscans`.
- `CalibrationScreen.kt` — `CalSubTab`, explicit `S11/S21: Calibrated / Apply ready / Not calibrated` status badges (`formatCalStatusBadge`) in both Portrait and Landscape headers, linear step-by-step `S11 SOL` and `S21 Thru` capture flows, guided 4-step `DSP / IQ` auto-calibration with live thermal readiness indicator and collapsible `Expert: Correction Factors`, `ZIZL` coax de-embedding tab (metric `m` & `dB / 100 m`) with collapsible `Expert: Cable Parameters`, and JSON import/export.
- `CableScreen.kt` — Coax length / velocity factor sweeps with metric length (`m`) & loss (`dB / 100 m`), `COAX_VF_PRESETS` (`CoaxVfPreset`, `findMatchingCoaxVfPreset`), `VnaConfigDialog` with collapsible `Expert settings` (`4-pt Loss Smoothing`), and `rememberSaveable` Phase/Loss/Table view tabs.
- `RlcZizlScreen.kt` — Component RLC sweeps, XLCR resonance analysis, rotation-safe `RlcDisplayMode` (`SPLIT`/`PLOT`/`SMITH`/`INFO`), one-item-per-line `RlcInfoPanel`, and read-only ZIZL active banner linking to `Cal → ZIZL`.
- `GeneratorScreen.kt` — CW RF signal generator (1–3000 MHz) with unified editable frequency field + aligned single `RF ON`/`RF OFF` toggle, aligned `+` over `-` nudge rows (`GEN_NUDGE_ROWS`: `GEN_PLUS_STEPS` above `GEN_MINUS_STEPS`), non-deletable ham radio band presets (`160m`–`13cm`) + custom saved presets, and swapped landscape layout (presets left, controls right).
- `ConsoleScreen.kt` — Raw ASCII/binary protocol command sender and live wire traffic log (including `THERMAL` warm-up samples).

### Charts, Shared UI & Theme
- `ui/charts/ThermalHistoryChart.kt` — Dual-axis Compose `Canvas` warm-up chart showing Temperature (`°C`, left axis) and Heating Rate (`dT/dt`, `°C/min`, right axis) vs elapsed time (`min`), with subtle rate-stability bands (`|dT/dt| < 0.2` Stable, `< 0.5` Ready), optional dashed `T_calibration` hairline, and no text inside the plot area.
- `ui/charts/CartesianChart.kt` — Dual-axis plot (`AxisSide.LEFT`/`RIGHT`), round `ChartMath.computeGridTicks` X/Y grid intervals, explicit `Auto` vs locked scale badges with expanded tap target, silent Y-axis tap-to-cycle scale, touch-down marker selection using `ChartMath.MARKER_HIT_RADIUS_DP` (`48.dp`), and drag-only speed-reduced marker scrubbing (`ChartMarker`).
- `ui/charts/SmithChart.kt` — Normalized unit-circle Smith trajectory with non-overlapping resonance frequency mini badges (`ChartMath.placeNonOverlappingBadge`), touch-down marker selection (`ChartMath.MARKER_HIT_RADIUS_DP` `48.dp`, `onMarkerSelect`), and drag-only marker movement.
- `ui/charts/ChartMath.kt` — Axis auto-ranging (`computeAxisRange`, `niceStep`, `computeGridTicks`, `niceSymmetricLimit`), badge collision solver (`BadgeRect`, `PlacedBadge`, `placeNonOverlappingBadge`), and marker drag helpers (`MARKER_HIT_RADIUS_DP = 48f`, `MARKER_DRAG_SPEED_FACTOR = 0.35f`, `hasExceededDragThreshold`, `stepReducedDragX`).
- `ui/components/VnaCommonComponents.kt` — `VnaConfigDialog` (landscape-aware scrollable dialog shell), `CollapsibleExpertSection`, `CompactCheckboxRow`, above-label `CompactNumericField`, `MultiMarkerBar`, `StatusBadge`, `PresetDropdownButton`, `SweepConfigDialog` (with expert-gated `Overscans` and optional `expertContent`), `NavQuickAccessButtons`, `StorageLocationDialog`, `VnaSectionCard`.
- `ui/format/RfFormatters.kt` — `HALF_SPACE`, `formatFreq`, `formatFreqCompact`, `formatFreqShort`, `formatEng`, `formatGenFreqDisplay`, `formatGenFreqInput`.
- `ui/theme/VnaTheme.kt` — `VnaColorPalette` (`DarkVnaPalette`, `LightVnaPalette`, dedicated `thermalCold` blue / `thermalWarming` orange / `thermalReady` lime / `thermalStable` emerald / `thermalCalWarn` red tokens, and `thermalColor(ThermalState)`).

### RF DSP (`dsp/`)
- `dsp/TinyDsp.kt` — SOL/Thru error-term math, S11/S21 sweep computation, I/Q auto-calibration, resonance detection, S21 filter BW/Q, cable length/loss, RLC analysis, CSV/Touchstone `.s1p` exporters.
- `dsp/Complex.kt` — `Complex` arithmetic/polar helpers and `wrapPhase180`.
- `dsp/FirPresets.kt` — FIR filter presets (`FilterMode`).
- `dsp/TransmissionLineZizl.kt` — Coax cable presets (`COAX_TL_PRESETS`), feet-based `getTransmissionLineParams` transmission-line de-embedding core, and metric UI conversion helpers (`kPer100FtTo100M`, `kPer100MTo100Ft`, `formatMetricK`).

### Protocol, Client & Transport
- `protocol/TinyProtocol.kt` — miniVNA Tiny wire commands, frequency clamping, ADC/temp/supply decoders.
- `client/MiniVnaTinyClient.kt` — High-level async scan, generator, and device status client.
- `transport/VnaTransport.kt` — Transport interface & wire logging types (`WireLogEntry`).
- `transport/UsbOtgFtdiTransport.kt` — FTDI USB OTG serial driver.
- `transport/UsbOtgMonitor.kt` — USB attach/detach & permission broadcast receiver.
- `transport/SimulatedVnaTransport.kt` — Virtual DUT simulator (`VirtualDut`: antennas, filters, coax, cal standards).

### Storage & Parsers (`storage/`)
- `storage/VnaFileStorage.kt` — `StorageMediaType` (`SCREENSHOTS`, `SWEEP_EXPORTS`, `CALIBRATION_EXPORTS`), per-media-type `StorageSettings` (independent SAF tree URIs with default MediaStore fallbacks + legacy `CUSTOM_FOLDER` migration), `AppPreferences` (theme, storage folders, persisted trace/scale/resonance/cable selections via `encodeEnumNames`/`decodeEnumNames`), and MediaStore/SAF PNG/CSV/S1P writers.
- `storage/CalibrationStorage.kt` — `CalibrationProfile` & `RawCalSet` JSON persistence (`minivna_calibration_v1.json`) with `calType` / `detectCalType` / `buildExportFilenamePrefix` (`S11`, `S21`, `S11+S21`, `NONE`), plus `DEFAULT_HAM_BAND_PRESETS`, `DEFAULT_GEN_PRESETS`, `findHamBandPreset`, and `mergeWithDefaultGenPresets`.
- `storage/SweepFileParser.kt` — `SweepFileParser` (`ImportedSweep.S11` / `ImportedSweep.S21`) for `.s1p` (`RI`/`MA`/`DB`, `HZ`–`GHZ`) and `.csv` import.

### Unit Tests (`app/src/test/java/com/minivna/tiny/`)
- `TinyProtocolAndSafetyTest.kt` — Protocol framing, clamping, decoders, safety checks.
- `TinyDspAndCalibrationTest.kt` — SOL/Thru calibration, S11/S21 math, filters, cable, RLC, ZIZL.
- `CalibrationStorageAndChartMathTest.kt` — JSON calibration storage & axis range math.
- `FieldUiAndStorageTest.kt` — Band presets, storage URI/filename helpers, marker spacing, resonance detection, scale enums.
- `SweepFileParserAndUiLogicTest.kt` — Drag threshold/speed reduction, compact freq formatting, enum pref codec, coax preset lookup, `ThermalStability` (thresholds, 45-min history, plot series, tick steps, fitted model, Console log, usability colors), `formatCalStatusBadge`, ham band presets, CW generator step alignment, metric ZIZL conversion, colored marker segments, `RlcDisplayMode`, per-media-type `StorageSettings`, and `.s1p`/`.csv` parser round-trips.

## Architecture Conventions & Pitfalls
- **Pure-Kotlin core**: Keep DSP (`dsp/`), chart math (`ChartMath`), formatters (`RfFormatters`), file parsers (`SweepFileParser`), and `ThermalStability` free of Android framework dependencies so `:app:testDebugUnitTest` runs on the JVM without Robolectric.
- **Dual-theme colors**: Always use `VnaTheme.colors` instead of hardcoded colors so both Night Dark and Sunlight Light modes remain legible.
- **Thermal usability colormap**: Rate-based `|dT/dt|` states map emerald (`thermalStable`, `< 0.2 °C/min`), lime (`thermalReady`, `< 0.5 °C/min`), orange (`thermalWarming`, `< 2.0 °C/min`), and blue (`thermalCold`, else or insufficient span). Red (`thermalCalWarn`) signals the orthogonal `CALIBRATION_WARNING` (`|T - T_cal| > 2.0 °C`). Keep `ThermalHistoryChart`'s rate-stability bands tied directly to `ThermalStability.STABLE_MAX_RATE_C_PER_MIN` / `READY_MAX_RATE_C_PER_MIN` with no text inside the plot area.
- **App icon in Compose**: Never pass adaptive icon `R.mipmap.ic_launcher` to `painterResource` (crashes on API 26+). Layer `R.drawable.ic_launcher_background` + scaled `R.mipmap.ic_launcher_foreground` instead.
- **Split layout orientation**: Portrait `SPLIT` mode in `S11Screen` and `RlcZizlScreen` puts `SmithChart` on top and `CartesianChart` on the bottom near the marker bar for one-handed thumb access; landscape `SPLIT` puts `SmithChart` left and `CartesianChart` right.
- **Drag-only move & tap-to-select markers**: Do not re-introduce tap-to-place, obstructing floating drag callout popups, or Y-scale snackbar pop-ups on plots; touch-down selects a marker within `48.dp` via `onMarkerSelect` without moving it, `CartesianChart` scrubs with `ChartMath.stepReducedDragX` only after exceeding drag threshold, and color-matched values live in `MultiMarkerBar`.
- **Metric UI units**: Display coax length in `m` and attenuation in `dB / 100 m` across `CableScreen` and `Cal → ZIZL`, converting only at the boundary to `TransmissionLineZizl`'s internal feet-based formulas and backward-compatible JSON fields.
- **Idle thermal polling**: Poll temperature every `10 s` only while connected and idle; pause polling during active scans, continuous mode, auto-cal, and CW RF generator output. Log each sample to Logcat (`MiniVnaThermal`) and the in-app Console.
- **Linear calibration gating & Simulator isolation**: `captureS11Standard`/`captureS21Standard` mark `s11CalPendingApply`/`s21CalPendingApply = true` without auto-applying; `Apply Calibration` stays disabled until all SOL (or Thru-Iso) standards exist. Connecting real USB hardware triggers `purgeNonUsbCalibration()`. Connecting Simulator stashes saved non-sim calibration (`stashedNonSimRawCal`) and uses `simRawCal` in memory only (via `RawCalSet.filterSource`) so incompatible USB calibration is never applied to Simulator sweeps or overwritten on disk.
- **Landscape-safe dialogs**: Build config dialogs with `VnaConfigDialog` (scrollable content, pinned buttons), above-label `CompactNumericField`, `CompactCheckboxRow`, and collapsed `CollapsibleExpertSection` for advanced parameters.
- **Compact portrait footer**: Keep `StatusBadge` outside scrollable/weighted rows in `MultiMarkerBar` so it cannot collapse on narrow screens, and render one full-width row per marker when `< 560.dp`.
- **File import quirks**: `ActivityResultContracts.OpenDocument()` for `.s1p`/`.csv` must launch with `arrayOf("*/*")` because Android does not map `.s1p` to a standard MIME type. Clear `lastS11Raw`/`lastS21Raw` on sweep import so `recomputeCachedSweeps()` does not overwrite loaded files.
- **Preference set encoding**: `AppPreferences` uses `prefs.contains(key)` plus comma-separated `encodeEnumNames`/`decodeEnumNames` instead of `getStringSet` so an explicitly empty selection persists cleanly across restarts.
