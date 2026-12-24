<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="120" alt="miniVNA Tiny GUI Logo" />
</p>

<h1 align="center">miniVNA Tiny GUI</h1>

<p align="center">
  Android application for controlling the mini Radio Solutions miniVNA Tiny (1&nbsp;MHz&nbsp;–&nbsp;3&nbsp;GHz) over USB OTG.<br />
  Runs offline on Android 7.0+ phones and tablets and includes a built-in simulator for testing without hardware.
</p>

<div align="center">

[![GitHub Release](https://img.shields.io/github/v/release/byteneumann/miniVNA-Tiny-GUI)](https://github.com/byteneumann/miniVNA-Tiny-GUI/releases/latest)
[![Proudly Vibe Coded - Neon Flame](https://vibecoded.fyi/badges/flat/main/proudly-vibe-coded-neon-flame.svg)](https://vibecoded.fyi/)
[![Built with Gemini](https://vibecoded.fyi/badges/flat/llms/gemini.svg)](https://vibecoded.fyi/)
[![Coded with Antigravity](https://vibecoded.fyi/badges/flat/agents/antigravity.svg)](https://vibecoded.fyi/)
[![GitHub License](https://img.shields.io/github/license/byteneumann/miniVNA-Tiny-GUI)](LICENSE)

</div>

## Features

- S11 reflection sweeps: RL, SWR, R, X, |Z|, phase, Smith chart and Cartesian views, resonance markers, multi-marker deltas, Min SWR tracking, continuous sweeps, and previous-sweep comparison overlay.
- S21 transmission sweeps: insertion loss, phase, series impedance, peak, -3 dB bandwidth, and Q factor.
- Antenna Check and Multi-Band views: single-band SWR, reactance, and SWR <= 2.0 bandwidth; multi-band summaries across 160m – 13cm with tap-to-inspect drill-down.
- Calibration and thermal monitoring: 6-block or custom-range S11 SOL and S21 Thru calibration, I/Q auto-calibration, ZIZL coax feedline de-embedding, JSON import/export, and a live warm-up temperature chart.
- Cable length and loss measurement: 1-port coax length in m, velocity factor, one-way loss in dB / 100 m, and coax presets.
- Component / RLC analysis: automatic component type detection, resonance analysis, and series/parallel equivalent values.
- CW signal generator: 1 – 3000 MHz, 1 kHz to 10 MHz steps, and amateur band presets.
- Display and files: light and dark themes, portrait and landscape layouts, PNG screenshots, CSV and Touchstone .s1p export/import, configurable folders, and a built-in simulator.

## Screenshots

### S11 Reflection

<div align="center">
  <table>
    <tr>
      <td align="center"><img src="screenshots/S11-1.png" width="240" alt="S11 split view, light theme" /><br /><sub>Split view (light theme)</sub></td>
      <td align="center"><img src="screenshots/S11-2.png" width="240" alt="S11 split view, dark theme" /><br /><sub>Split view (dark theme)</sub></td>
      <td align="center"><img src="screenshots/S11-3.png" width="240" alt="S11 sweep setup dialog" /><br /><sub>Sweep setup dialog</sub></td>
    </tr>
  </table>
</div>
<p align="center">
  <img src="screenshots/S11-4.png" width="680" alt="S11 landscape plot with SWR, reactance, and Min SWR tracking" /><br />
  <sub>Landscape S11 plot with SWR, reactance, and Min SWR tracking</sub>
</p>

### Antenna Check & Multi-Band

<div align="center">
  <table>
    <tr>
      <td align="center"><img src="screenshots/Ant.png" width="240" alt="2m Antenna Check with SWR and reactance" /><br /><sub>2m Antenna Check with SWR and reactance</sub></td>
      <td align="center"><img src="screenshots/Bands-1.png" width="240" alt="Multi-Band SWR overview" /><br /><sub>Multi-Band SWR overview</sub></td>
      <td align="center"><img src="screenshots/Bands-2.png" width="240" alt="Multi-Band setup dialog" /><br /><sub>Band and SWR limit setup</sub></td>
    </tr>
  </table>
</div>

### S21, Cable Length & RLC Analysis

<div align="center">
  <table>
    <tr>
      <td align="center"><img src="screenshots/S21.png" width="240" alt="S21 transmission sweep with peak, BW, and Q" /><br /><sub>S21 sweep with peak, BW, and Q</sub></td>
      <td align="center"><img src="screenshots/Cable.png" width="240" alt="Cable length, velocity factor, and loss" /><br /><sub>Coax length, velocity factor, and loss</sub></td>
      <td align="center"><img src="screenshots/RLC.png" width="240" alt="RLC component analysis view" /><br /><sub>RLC component analysis</sub></td>
    </tr>
  </table>
</div>

### Device, Calibration & CW Generator

<div align="center">
  <table>
    <tr>
      <td align="center"><img src="screenshots/Device.png" width="240" alt="Device status and thermal warm-up chart" /><br /><sub>Device status and thermal warm-up chart</sub></td>
      <td align="center"><img src="screenshots/Cal.png" width="240" alt="6-block S11 SOL calibration" /><br /><sub>6-block S11 SOL calibration</sub></td>
      <td align="center"><img src="screenshots/Gen.png" width="240" alt="CW signal generator and amateur band presets" /><br /><sub>CW signal generator and band presets</sub></td>
    </tr>
  </table>
</div>

## Requirements

- mini Radio Solutions miniVNA Tiny (1 MHz – 3 GHz)
- Android 7.0+ (API 24+) phone or tablet with USB Host (OTG) support
- USB OTG cable or adapter

## Installation

Download the latest APK from [GitHub Releases](https://github.com/byteneumann/miniVNA-Tiny-GUI/releases/latest) and install it on your Android device (enable **Install unknown apps** for your browser or file manager when prompted).

## Usage

Connect the miniVNA Tiny over USB OTG, grant USB permission when prompted, and tap Connect. Alternatively, tap Simulator on the Device screen to test without hardware.

To build and run unit tests from source (JDK 25, auto-provisioned via Foojay in Gradle):

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

## Privacy

This app runs completely offline with no network permissions, analytics, telemetry, or accounts. Cloud backup and device transfer are disabled. USB access is used only to communicate with a connected miniVNA Tiny. Settings and the active calibration profile are stored locally on the device; export files (PNG, CSV, `.s1p`, calibration JSON) are written only when requested, defaulting to app-private storage on Android 7–9 unless you select a custom folder.

## Scope & Disclaimer

Only the miniVNA Tiny over USB OTG is supported. Other miniVNA models, Bluetooth connections, and firmware/bootloader flashing are not included.

This is an unofficial project and is not affiliated with or endorsed by mini Radio Solutions. The software is provided as-is without warranty of any kind, with no liability for damage to hardware, antennas, or connected equipment. Use at your own risk.

## License

Apache License Version 2.0 — see [NOTICE](NOTICE) and [LICENSE](LICENSE).
