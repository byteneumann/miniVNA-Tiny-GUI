package com.minivna.tiny.storage

import android.content.Context
import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.dsp.DspConfig
import com.minivna.tiny.dsp.FilterMode
import com.minivna.tiny.protocol.RawSample
import com.minivna.tiny.protocol.RawScanBlock
import com.minivna.tiny.protocol.ScanMode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class RawCalSet(
    val open: RawScanBlock? = null,
    val short: RawScanBlock? = null,
    val load: RawScanBlock? = null,
    val topen: RawScanBlock? = null,
    val loop: RawScanBlock? = null,
) {
    fun filterSource(allowedSource: String): RawCalSet = RawCalSet(
        open = open?.takeIf { it.source == allowedSource },
        short = short?.takeIf { it.source == allowedSource },
        load = load?.takeIf { it.source == allowedSource },
        topen = topen?.takeIf { it.source == allowedSource },
        loop = loop?.takeIf { it.source == allowedSource },
    )

    fun hasAny(): Boolean = open != null || short != null || load != null || topen != null || loop != null
}

data class CalibrationProfile(
    val dspConfig: DspConfig = DspConfig(),
    val rawCal: RawCalSet = RawCalSet(),
    val genPresetsMhz: List<Double> = DEFAULT_GEN_PRESETS,
)

data class HamBandPreset(
    val bandLabel: String,
    val freqMhz: Double,
)

val DEFAULT_HAM_BAND_PRESETS: List<HamBandPreset> = listOf(
    HamBandPreset("160m", 1.85),
    HamBandPreset("80m", 3.6),
    HamBandPreset("40m", 7.1),
    HamBandPreset("30m", 10.125),
    HamBandPreset("20m", 14.15),
    HamBandPreset("17m", 18.11),
    HamBandPreset("15m", 21.2),
    HamBandPreset("12m", 24.94),
    HamBandPreset("10m", 28.5),
    HamBandPreset("6m VHF", 50.15),
    HamBandPreset("2m VHF", 145.5),
    HamBandPreset("70cm UHF", 433.5),
    HamBandPreset("23cm UHF", 1296.0),
    HamBandPreset("13cm UHF", 2400.0),
)

val DEFAULT_GEN_PRESETS: List<Double> = DEFAULT_HAM_BAND_PRESETS.map { it.freqMhz }

private val LEGACY_DEFAULT_GEN_PRESETS: List<Double> =
    listOf(7.05, 14.1, 28.4, 50.1, 145.5, 433.5, 1296.0)

fun findHamBandPreset(freqMhz: Double): HamBandPreset? =
    DEFAULT_HAM_BAND_PRESETS.firstOrNull { kotlin.math.abs(it.freqMhz - freqMhz) < 1e-6 }

fun isDefaultGenPreset(freqMhz: Double): Boolean = findHamBandPreset(freqMhz) != null

fun mergeWithDefaultGenPresets(presets: List<Double>): List<Double> {
    if (presets.isNotEmpty() && presets.all { p -> LEGACY_DEFAULT_GEN_PRESETS.any { kotlin.math.abs(it - p) < 1e-6 } }) {
        return DEFAULT_GEN_PRESETS
    }
    val merged = DEFAULT_GEN_PRESETS.toMutableList()
    for (p in presets) {
        if (p.isFinite() && p in 1.0..3000.0 && merged.none { kotlin.math.abs(it - p) < 1e-6 }) {
            merged.add(p)
        }
    }
    return merged.sorted()
}

/**
 * File-backed JSON calibration and DSP configuration storage in `context.filesDir`
 * using the `{ dspConfig, rawCal }` JSON export/import schema.
 */
object CalibrationStorage {
    private const val FILE_NAME = "minivna_calibration_v1.json"

    fun defaultCalibrationFile(context: Context): File = File(context.filesDir, FILE_NAME)

    fun loadFromFile(file: File): CalibrationProfile {
        if (!file.exists()) return CalibrationProfile()
        return try {
            deserializeCalibrationJson(file.readText(Charsets.UTF_8))
        } catch (_: Throwable) {
            CalibrationProfile()
        }
    }

    fun saveToFile(file: File, profile: CalibrationProfile) {
        file.parentFile?.mkdirs()
        val json = serializeCalibrationJson(profile, pretty = false)
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(json, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(json, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun detectCalType(rawCal: RawCalSet): String {
        val hasS11 = rawCal.open != null || rawCal.short != null || rawCal.load != null
        val hasS21 = rawCal.topen != null || rawCal.loop != null
        return when {
            hasS11 && hasS21 -> "S11+S21"
            hasS11 -> "S11"
            hasS21 -> "S21"
            else -> "NONE"
        }
    }

    fun buildExportFilenamePrefix(rawCal: RawCalSet): String = when (detectCalType(rawCal)) {
        "S11+S21" -> "miniVNA_cal_S11_S21"
        "S11" -> "miniVNA_cal_S11"
        "S21" -> "miniVNA_cal_S21"
        else -> "miniVNA_cal"
    }

    fun serializeCalibrationJson(profile: CalibrationProfile, pretty: Boolean = false): String {
        val root = JSONObject()
        root.put("calType", detectCalType(profile.rawCal))
        root.put("dspConfig", dspConfigToJson(profile.dspConfig))

        val rawObj = JSONObject()
        rawObj.put("open", profile.rawCal.open?.let(::rawBlockToJson) ?: JSONObject.NULL)
        rawObj.put("short", profile.rawCal.short?.let(::rawBlockToJson) ?: JSONObject.NULL)
        rawObj.put("load", profile.rawCal.load?.let(::rawBlockToJson) ?: JSONObject.NULL)
        rawObj.put("topen", profile.rawCal.topen?.let(::rawBlockToJson) ?: JSONObject.NULL)
        rawObj.put("loop", profile.rawCal.loop?.let(::rawBlockToJson) ?: JSONObject.NULL)
        root.put("rawCal", rawObj)

        val presetsArr = JSONArray()
        for (p in profile.genPresetsMhz) {
            if (p.isFinite()) presetsArr.put(p)
        }
        root.put("genPresetsMhz", presetsArr)

        return if (pretty) root.toString(2) else root.toString()
    }

    fun deserializeCalibrationJson(json: String): CalibrationProfile {
        val root = JSONObject(json)
        val defaults = DspConfig()

        val dspObj = root.optJSONObject("dspConfig")
        val dspConfig = if (dspObj != null) jsonToDspConfig(dspObj, defaults) else defaults

        val rawObj = root.optJSONObject("rawCal")
        val rawCal = if (rawObj != null) {
            RawCalSet(
                open = rawObj.optJSONObject("open")?.let(::jsonToRawBlock),
                short = rawObj.optJSONObject("short")?.let(::jsonToRawBlock),
                load = rawObj.optJSONObject("load")?.let(::jsonToRawBlock),
                topen = rawObj.optJSONObject("topen")?.let(::jsonToRawBlock),
                loop = rawObj.optJSONObject("loop")?.let(::jsonToRawBlock),
            )
        } else {
            RawCalSet()
        }

        val presetsArr = root.optJSONArray("genPresetsMhz")
        val presets = if (presetsArr != null && presetsArr.length() > 0) {
            buildList {
                for (i in 0 until presetsArr.length()) {
                    val v = presetsArr.optDouble(i, Double.NaN)
                    if (v.isFinite() && v in 1.0..3000.0) add(v)
                }
            }.ifEmpty { DEFAULT_GEN_PRESETS }
        } else {
            DEFAULT_GEN_PRESETS
        }

        return CalibrationProfile(
            dspConfig = dspConfig,
            rawCal = rawCal,
            genPresetsMhz = presets,
        )
    }

    private fun dspConfigToJson(c: DspConfig): JSONObject = JSONObject().apply {
        put("enableTempIqComp", c.enableTempIqComp)
        put("tempRefC", c.tempRefC)
        put("tempCorrection", c.tempCorrection)
        put("gainCorrection", c.gainCorrection)
        put("phaseCorrectionDeg", c.phaseCorrectionDeg)
        put("ifPhaseCorrectionDegPerC", c.ifPhaseCorrectionDegPerC)
        put("peakSuppression", c.peakSuppression)
        put("filterMode", c.filterMode.id)
        put("freqCorrection", c.freqCorrection)
        put("z0", JSONObject().apply {
            put("re", c.z0.re)
            put("im", c.z0.im)
        })
        put("maxLossDb", c.maxLossDb)
    }

    private fun jsonToDspConfig(obj: JSONObject, d: DspConfig): DspConfig {
        val z0Obj = obj.optJSONObject("z0")
        val z0 = if (z0Obj != null) {
            Complex(
                re = z0Obj.optDouble("re", d.z0.re),
                im = z0Obj.optDouble("im", d.z0.im),
            )
        } else {
            d.z0
        }
        return DspConfig(
            enableTempIqComp = obj.optBoolean("enableTempIqComp", d.enableTempIqComp),
            tempRefC = obj.optDouble("tempRefC", d.tempRefC),
            tempCorrection = obj.optDouble("tempCorrection", d.tempCorrection),
            gainCorrection = obj.optDouble("gainCorrection", d.gainCorrection),
            phaseCorrectionDeg = obj.optDouble("phaseCorrectionDeg", d.phaseCorrectionDeg),
            ifPhaseCorrectionDegPerC = obj.optDouble("ifPhaseCorrectionDegPerC", d.ifPhaseCorrectionDegPerC),
            peakSuppression = obj.optBoolean("peakSuppression", d.peakSuppression),
            filterMode = FilterMode.fromId(obj.optString("filterMode", d.filterMode.id)),
            freqCorrection = obj.optDouble("freqCorrection", d.freqCorrection),
            z0 = z0,
            maxLossDb = obj.optDouble("maxLossDb", d.maxLossDb),
        )
    }

    private fun rawBlockToJson(b: RawScanBlock): JSONObject = JSONObject().apply {
        put("mode", b.mode.name)
        put("startHz", b.startHz)
        put("stopHz", b.stopHz)
        put("numSamples", b.numSamples)
        put("overscans", b.overscans)
        put("tempC", if (b.tempC.isFinite()) b.tempC else 40.0)
        put("supplyV", b.supplyV?.takeIf { it.isFinite() } ?: JSONObject.NULL)
        put("source", b.source)
        val arr = JSONArray()
        for (s in b.samples) {
            arr.put(
                JSONObject().apply {
                    put("frequencyHz", s.frequencyHz)
                    put("p1", s.p1)
                    put("p2", s.p2)
                    put("p3", s.p3)
                    put("p4", s.p4)
                    put("i", s.i)
                    put("q", s.q)
                },
            )
        }
        put("samples", arr)
    }

    private fun jsonToRawBlock(obj: JSONObject): RawScanBlock? {
        val samplesArr = obj.optJSONArray("samples") ?: return null
        val samples = ArrayList<RawSample>(samplesArr.length())
        for (idx in 0 until samplesArr.length()) {
            val sObj = samplesArr.optJSONObject(idx) ?: continue
            samples.add(
                RawSample(
                    frequencyHz = sObj.optLong("frequencyHz", 0L),
                    p1 = sObj.optDouble("p1", 0.0),
                    p2 = sObj.optDouble("p2", 0.0),
                    p3 = sObj.optDouble("p3", 0.0),
                    p4 = sObj.optDouble("p4", 0.0),
                    i = sObj.optDouble("i", 0.0),
                    q = sObj.optDouble("q", 0.0),
                ),
            )
        }
        if (samples.isEmpty()) return null
        val mode = if (obj.optString("mode") == "S21") ScanMode.S21 else ScanMode.S11
        val supplyV = if (obj.isNull("supplyV")) null else obj.optDouble("supplyV").takeIf { it.isFinite() }
        return RawScanBlock(
            mode = mode,
            startHz = obj.optLong("startHz", samples.first().frequencyHz),
            stopHz = obj.optLong("stopHz", samples.last().frequencyHz),
            numSamples = obj.optInt("numSamples", samples.size),
            overscans = obj.optInt("overscans", 1),
            tempC = obj.optDouble("tempC", 40.0),
            supplyV = supplyV,
            samples = samples,
            source = obj.optString("source", "unknown"),
        )
    }
}
