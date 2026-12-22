package com.minivna.tiny.storage

import android.content.Context
import com.minivna.tiny.dsp.CalScopeMode
import com.minivna.tiny.dsp.CalibrationBlocks
import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.dsp.DspConfig
import com.minivna.tiny.dsp.FilterMode
import com.minivna.tiny.protocol.RawSample
import com.minivna.tiny.protocol.RawScanBlock
import com.minivna.tiny.protocol.ScanMode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class S11BlockRawCal(
    val open: RawScanBlock? = null,
    val short: RawScanBlock? = null,
    val load: RawScanBlock? = null,
) {
    fun isComplete(): Boolean = open != null && short != null && load != null

    fun hasAny(): Boolean = open != null || short != null || load != null

    fun filterSource(allowedSource: String): S11BlockRawCal = S11BlockRawCal(
        open = open?.takeIf { it.source == allowedSource },
        short = short?.takeIf { it.source == allowedSource },
        load = load?.takeIf { it.source == allowedSource },
    )

    fun coversRange(startHz: Long, stopHz: Long): Boolean {
        val o = open ?: return false
        val s = short ?: return false
        val l = load ?: return false
        return o.startHz <= startHz && o.stopHz >= stopHz &&
            s.startHz <= startHz && s.stopHz >= stopHz &&
            l.startHz <= startHz && l.stopHz >= stopHz
    }
}

data class S21BlockRawCal(
    val topen: RawScanBlock? = null,
    val loop: RawScanBlock? = null,
) {
    fun isComplete(): Boolean = topen != null && loop != null

    fun hasAny(): Boolean = topen != null || loop != null

    fun filterSource(allowedSource: String): S21BlockRawCal = S21BlockRawCal(
        topen = topen?.takeIf { it.source == allowedSource },
        loop = loop?.takeIf { it.source == allowedSource },
    )
}

data class RawCalSet(
    val s11Mode: CalScopeMode = CalScopeMode.BLOCKS,
    val s21Mode: CalScopeMode = CalScopeMode.BLOCKS,
    val s11Blocks: Map<String, S11BlockRawCal> = emptyMap(),
    val s21Blocks: Map<String, S21BlockRawCal> = emptyMap(),
    val s11Custom: S11BlockRawCal = S11BlockRawCal(),
    val s21Custom: S21BlockRawCal = S21BlockRawCal(),
) {
    fun filterSource(allowedSource: String): RawCalSet = RawCalSet(
        s11Mode = s11Mode,
        s21Mode = s21Mode,
        s11Blocks = s11Blocks.mapValues { (_, v) -> v.filterSource(allowedSource) }.filterValues { it.hasAny() },
        s21Blocks = s21Blocks.mapValues { (_, v) -> v.filterSource(allowedSource) }.filterValues { it.hasAny() },
        s11Custom = s11Custom.filterSource(allowedSource),
        s21Custom = s21Custom.filterSource(allowedSource),
    )

    fun hasAnyS11(): Boolean = s11Custom.hasAny() || s11Blocks.values.any { it.hasAny() }

    fun hasAnyS21(): Boolean = s21Custom.hasAny() || s21Blocks.values.any { it.hasAny() }

    fun hasAny(): Boolean = hasAnyS11() || hasAnyS21()

    fun completeS11BlockIds(): List<String> =
        CalibrationBlocks.ALL.map { it.id }.filter { s11Blocks[it]?.isComplete() == true }

    fun completeS21BlockIds(): List<String> =
        CalibrationBlocks.ALL.map { it.id }.filter { s21Blocks[it]?.isComplete() == true }

    fun canApplyS11(): Boolean = when (s11Mode) {
        CalScopeMode.BLOCKS -> completeS11BlockIds().isNotEmpty()
        CalScopeMode.CUSTOM -> s11Custom.isComplete()
    }

    fun canApplyS21(): Boolean = when (s21Mode) {
        CalScopeMode.BLOCKS -> completeS21BlockIds().isNotEmpty()
        CalScopeMode.CUSTOM -> s21Custom.isComplete()
    }

    fun findIqAutoCalStandards(): S11BlockRawCal? {
        val iqStart = CalibrationBlocks.IQ_AUTOCAL_START_HZ
        val iqStop = CalibrationBlocks.IQ_AUTOCAL_STOP_HZ
        val vhfBlock = s11Blocks[CalibrationBlocks.IQ_AUTOCAL_BLOCK_ID]
        val preferred = if (s11Mode == CalScopeMode.BLOCKS) vhfBlock else s11Custom
        val fallback = if (s11Mode == CalScopeMode.BLOCKS) s11Custom else vhfBlock
        if (preferred?.coversRange(iqStart, iqStop) == true) return preferred
        if (fallback?.coversRange(iqStart, iqStop) == true) return fallback
        if (preferred?.isComplete() == true) return preferred
        if (fallback?.isComplete() == true) return fallback
        return CalibrationBlocks.ALL.firstNotNullOfOrNull { def ->
            s11Blocks[def.id]?.takeIf { it.isComplete() }
        }
    }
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
 * using the v2 `{ schemaVersion: 2, calType, dspConfig, rawCal, genPresetsMhz }` schema.
 */
object CalibrationStorage {
    private const val FILE_NAME = "minivna_calibration_v2.json"
    const val SCHEMA_VERSION = 2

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
        val hasS11 = rawCal.hasAnyS11()
        val hasS21 = rawCal.hasAnyS21()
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
        root.put("schemaVersion", SCHEMA_VERSION)
        root.put("calType", detectCalType(profile.rawCal))
        root.put("dspConfig", dspConfigToJson(profile.dspConfig))

        val s11BlocksObj = JSONObject()
        profile.rawCal.s11Blocks.forEach { (id, block) ->
            if (block.hasAny()) s11BlocksObj.put(id, s11BlockCalToJson(block))
        }
        val s21BlocksObj = JSONObject()
        profile.rawCal.s21Blocks.forEach { (id, block) ->
            if (block.hasAny()) s21BlocksObj.put(id, s21BlockCalToJson(block))
        }

        val rawObj = JSONObject().apply {
            put("s11Mode", profile.rawCal.s11Mode.name)
            put("s21Mode", profile.rawCal.s21Mode.name)
            put("s11Blocks", s11BlocksObj)
            put("s21Blocks", s21BlocksObj)
            put("s11Custom", s11BlockCalToJson(profile.rawCal.s11Custom))
            put("s21Custom", s21BlockCalToJson(profile.rawCal.s21Custom))
        }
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
        val version = root.optInt("schemaVersion", 0)
        if (version != SCHEMA_VERSION) {
            throw IllegalArgumentException(
                "Unsupported calibration JSON schema (expected v$SCHEMA_VERSION). Generate a new calibration.",
            )
        }
        val defaults = DspConfig()

        val dspObj = root.optJSONObject("dspConfig")
        val dspConfig = if (dspObj != null) jsonToDspConfig(dspObj, defaults) else defaults

        val rawObj = root.optJSONObject("rawCal")
        val rawCal = if (rawObj != null) {
            val s11Mode = runCatching { CalScopeMode.valueOf(rawObj.optString("s11Mode", CalScopeMode.BLOCKS.name)) }
                .getOrDefault(CalScopeMode.BLOCKS)
            val s21Mode = runCatching { CalScopeMode.valueOf(rawObj.optString("s21Mode", CalScopeMode.BLOCKS.name)) }
                .getOrDefault(CalScopeMode.BLOCKS)

            val s11Blocks = mutableMapOf<String, S11BlockRawCal>()
            rawObj.optJSONObject("s11Blocks")?.let { mapObj ->
                val keys = mapObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val entry = mapObj.optJSONObject(key)?.let(::jsonToS11BlockCal)
                    if (entry != null && entry.hasAny()) s11Blocks[key] = entry
                }
            }

            val s21Blocks = mutableMapOf<String, S21BlockRawCal>()
            rawObj.optJSONObject("s21Blocks")?.let { mapObj ->
                val keys = mapObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val entry = mapObj.optJSONObject(key)?.let(::jsonToS21BlockCal)
                    if (entry != null && entry.hasAny()) s21Blocks[key] = entry
                }
            }

            val s11Custom = rawObj.optJSONObject("s11Custom")?.let(::jsonToS11BlockCal) ?: S11BlockRawCal()
            val s21Custom = rawObj.optJSONObject("s21Custom")?.let(::jsonToS21BlockCal) ?: S21BlockRawCal()

            RawCalSet(
                s11Mode = s11Mode,
                s21Mode = s21Mode,
                s11Blocks = s11Blocks,
                s21Blocks = s21Blocks,
                s11Custom = s11Custom,
                s21Custom = s21Custom,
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

    private fun s11BlockCalToJson(b: S11BlockRawCal): JSONObject = JSONObject().apply {
        put("open", b.open?.let(::rawBlockToJson) ?: JSONObject.NULL)
        put("short", b.short?.let(::rawBlockToJson) ?: JSONObject.NULL)
        put("load", b.load?.let(::rawBlockToJson) ?: JSONObject.NULL)
    }

    private fun jsonToS11BlockCal(obj: JSONObject): S11BlockRawCal = S11BlockRawCal(
        open = obj.optJSONObject("open")?.let(::jsonToRawBlock),
        short = obj.optJSONObject("short")?.let(::jsonToRawBlock),
        load = obj.optJSONObject("load")?.let(::jsonToRawBlock),
    )

    private fun s21BlockCalToJson(b: S21BlockRawCal): JSONObject = JSONObject().apply {
        put("topen", b.topen?.let(::rawBlockToJson) ?: JSONObject.NULL)
        put("loop", b.loop?.let(::rawBlockToJson) ?: JSONObject.NULL)
    }

    private fun jsonToS21BlockCal(obj: JSONObject): S21BlockRawCal = S21BlockRawCal(
        topen = obj.optJSONObject("topen")?.let(::jsonToRawBlock),
        loop = obj.optJSONObject("loop")?.let(::jsonToRawBlock),
    )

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
