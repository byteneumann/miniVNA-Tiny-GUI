package com.minivna.tiny.storage

import com.minivna.tiny.dsp.CalScopeMode
import com.minivna.tiny.dsp.CalibrationBlocks
import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.dsp.DspConfig
import com.minivna.tiny.dsp.FilterMode
import com.minivna.tiny.protocol.RawSample
import com.minivna.tiny.protocol.RawScanBlock
import com.minivna.tiny.protocol.ScanMode
import com.minivna.tiny.protocol.TinyProtocol
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.Writer
import java.util.Locale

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

    fun allSourcesMatch(allowedSource: String): Boolean =
        (open == null || open.source == allowedSource) &&
            (short == null || short.source == allowedSource) &&
            (load == null || load.source == allowedSource)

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

    fun allSourcesMatch(allowedSource: String): Boolean =
        (topen == null || topen.source == allowedSource) &&
            (loop == null || loop.source == allowedSource)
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

    fun allSourcesMatch(allowedSource: String): Boolean =
        s11Blocks.values.all { it.allSourcesMatch(allowedSource) } &&
            s21Blocks.values.all { it.allSourcesMatch(allowedSource) } &&
            s11Custom.allSourcesMatch(allowedSource) &&
            s21Custom.allSourcesMatch(allowedSource)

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

fun findHamBandPreset(freqMhz: Double): HamBandPreset? =
    DEFAULT_HAM_BAND_PRESETS.firstOrNull { kotlin.math.abs(it.freqMhz - freqMhz) < 1e-6 }

fun isDefaultGenPreset(freqMhz: Double): Boolean = findHamBandPreset(freqMhz) != null

fun mergeWithDefaultGenPresets(presets: List<Double>): List<Double> {
    val merged = DEFAULT_GEN_PRESETS.toMutableList()
    for (p in presets) {
        if (p.isFinite() && p in 1.0..3000.0 && merged.none { kotlin.math.abs(it - p) < 1e-6 }) {
            merged.add(p)
        }
    }
    return merged.sorted()
}

/**
 * Pure-Kotlin JSON calibration and DSP configuration storage using the v2
 * `{ schemaVersion: 2, calType, dspConfig, rawCal, genPresetsMhz }` schema.
 * Writes stream directly to avoid allocating large `JSONObject` DOM trees.
 */
object CalibrationStorage {
    internal const val FILE_NAME = "minivna_calibration_v2.json"
    const val SCHEMA_VERSION = 2
    const val MAX_GEN_PRESETS = 128

    fun loadFromFile(file: File): CalibrationProfile {
        if (!file.exists()) return CalibrationProfile()
        return try {
            deserializeCalibrationJson(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            CalibrationProfile()
        }
    }

    fun saveToFile(file: File, profile: CalibrationProfile) {
        val parent = file.parentFile ?: File(".")
        parent.mkdirs()
        val tmp = File.createTempFile("cal_", ".tmp", parent)
        try {
            tmp.bufferedWriter(Charsets.UTF_8).use { writer ->
                writeCalibrationJson(writer, profile, pretty = false)
            }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } catch (t: Throwable) {
            tmp.delete()
            throw t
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
        val sb = StringBuilder(if (profile.rawCal.hasAny()) 65_536 else 1_024)
        val writer = object : Writer() {
            override fun write(cbuf: CharArray, off: Int, len: Int) {
                sb.append(cbuf, off, len)
            }
            override fun write(str: String) {
                sb.append(str)
            }
            override fun write(c: Int) {
                sb.append(c.toChar())
            }
            override fun flush() = Unit
            override fun close() = Unit
        }
        writeCalibrationJson(writer, profile, pretty)
        return sb.toString()
    }

    fun writeCalibrationJson(writer: Writer, profile: CalibrationProfile, pretty: Boolean = false) {
        val nl = if (pretty) "\n" else ""
        val sp = if (pretty) " " else ""
        fun indent(level: Int) {
            if (pretty) repeat(level * 2) { writer.write(' '.code) }
        }
        fun writeNum(v: Double, fallback: Double = 0.0) {
            val safe = if (v.isFinite()) v else fallback
            writer.write(safe.toString())
        }
        fun writeEscapedString(s: String) {
            writer.write('"'.code)
            for (ch in s) {
                when (ch) {
                    '"' -> writer.write("\\\"")
                    '\\' -> writer.write("\\\\")
                    '\b' -> writer.write("\\b")
                    '\u000C' -> writer.write("\\f")
                    '\n' -> writer.write("\\n")
                    '\r' -> writer.write("\\r")
                    '\t' -> writer.write("\\t")
                    else -> if (ch.code < 0x20) {
                        writer.write(String.format(Locale.US, "\\u%04x", ch.code))
                    } else {
                        writer.write(ch.code)
                    }
                }
            }
            writer.write('"'.code)
        }
        fun writeRawBlock(b: RawScanBlock?, level: Int) {
            if (b == null) {
                writer.write("null")
                return
            }
            writer.write("{$nl")
            indent(level + 1); writer.write("\"mode\":$sp"); writeEscapedString(b.mode.name); writer.write(",$nl")
            indent(level + 1); writer.write("\"startHz\":$sp${b.startHz},$nl")
            indent(level + 1); writer.write("\"stopHz\":$sp${b.stopHz},$nl")
            indent(level + 1); writer.write("\"numSamples\":$sp${b.numSamples},$nl")
            indent(level + 1); writer.write("\"overscans\":$sp${b.overscans},$nl")
            indent(level + 1); writer.write("\"tempC\":$sp"); writeNum(b.tempC, 40.0); writer.write(",$nl")
            indent(level + 1); writer.write("\"supplyV\":$sp")
            val sup = b.supplyV?.takeIf { it.isFinite() }
            if (sup != null) writer.write(sup.toString()) else writer.write("null")
            writer.write(",$nl")
            indent(level + 1); writer.write("\"source\":$sp"); writeEscapedString(b.source); writer.write(",$nl")
            indent(level + 1); writer.write("\"samples\":$sp[")
            if (b.samples.isNotEmpty()) {
                writer.write(nl)
                for (i in b.samples.indices) {
                    val s = b.samples[i]
                    indent(level + 2)
                    writer.write("{\"frequencyHz\":$sp${s.frequencyHz},$sp\"p1\":$sp")
                    writeNum(s.p1); writer.write(",$sp\"p2\":$sp")
                    writeNum(s.p2); writer.write(",$sp\"p3\":$sp")
                    writeNum(s.p3); writer.write(",$sp\"p4\":$sp")
                    writeNum(s.p4); writer.write(",$sp\"i\":$sp")
                    writeNum(s.i); writer.write(",$sp\"q\":$sp")
                    writeNum(s.q); writer.write("}")
                    if (i < b.samples.lastIndex) writer.write(",")
                    writer.write(nl)
                }
                indent(level + 1)
            }
            writer.write("]$nl")
            indent(level); writer.write("}")
        }
        fun writeS11Block(b: S11BlockRawCal, level: Int) {
            writer.write("{$nl")
            indent(level + 1); writer.write("\"open\":$sp"); writeRawBlock(b.open, level + 1); writer.write(",$nl")
            indent(level + 1); writer.write("\"short\":$sp"); writeRawBlock(b.short, level + 1); writer.write(",$nl")
            indent(level + 1); writer.write("\"load\":$sp"); writeRawBlock(b.load, level + 1); writer.write(nl)
            indent(level); writer.write("}")
        }
        fun writeS21Block(b: S21BlockRawCal, level: Int) {
            writer.write("{$nl")
            indent(level + 1); writer.write("\"topen\":$sp"); writeRawBlock(b.topen, level + 1); writer.write(",$nl")
            indent(level + 1); writer.write("\"loop\":$sp"); writeRawBlock(b.loop, level + 1); writer.write(nl)
            indent(level); writer.write("}")
        }

        val c = profile.dspConfig
        writer.write("{$nl")
        indent(1); writer.write("\"schemaVersion\":$sp$SCHEMA_VERSION,$nl")
        indent(1); writer.write("\"calType\":$sp"); writeEscapedString(detectCalType(profile.rawCal)); writer.write(",$nl")

        indent(1); writer.write("\"dspConfig\":$sp{$nl")
        indent(2); writer.write("\"enableTempIqComp\":$sp${c.enableTempIqComp},$nl")
        indent(2); writer.write("\"tempRefC\":$sp"); writeNum(c.tempRefC, 40.0); writer.write(",$nl")
        indent(2); writer.write("\"tempCorrection\":$sp"); writeNum(c.tempCorrection); writer.write(",$nl")
        indent(2); writer.write("\"gainCorrection\":$sp"); writeNum(c.gainCorrection, 1.0); writer.write(",$nl")
        indent(2); writer.write("\"phaseCorrectionDeg\":$sp"); writeNum(c.phaseCorrectionDeg); writer.write(",$nl")
        indent(2); writer.write("\"ifPhaseCorrectionDegPerC\":$sp"); writeNum(c.ifPhaseCorrectionDegPerC); writer.write(",$nl")
        indent(2); writer.write("\"peakSuppression\":$sp${c.peakSuppression},$nl")
        indent(2); writer.write("\"filterMode\":$sp"); writeEscapedString(c.filterMode.id); writer.write(",$nl")
        indent(2); writer.write("\"freqCorrection\":$sp"); writeNum(c.freqCorrection, 1.0); writer.write(",$nl")
        indent(2); writer.write("\"z0\":$sp{$nl")
        indent(3); writer.write("\"re\":$sp"); writeNum(c.z0.re, 50.0); writer.write(",$nl")
        indent(3); writer.write("\"im\":$sp"); writeNum(c.z0.im); writer.write(nl)
        indent(2); writer.write("},$nl")
        indent(2); writer.write("\"maxLossDb\":$sp"); writeNum(c.maxLossDb, -120.0); writer.write(nl)
        indent(1); writer.write("},$nl")

        indent(1); writer.write("\"rawCal\":$sp{$nl")
        indent(2); writer.write("\"s11Mode\":$sp"); writeEscapedString(profile.rawCal.s11Mode.name); writer.write(",$nl")
        indent(2); writer.write("\"s21Mode\":$sp"); writeEscapedString(profile.rawCal.s21Mode.name); writer.write(",$nl")

        val s11Entries = profile.rawCal.s11Blocks.entries.filter { it.value.hasAny() }
        indent(2); writer.write("\"s11Blocks\":$sp{")
        if (s11Entries.isNotEmpty()) {
            writer.write(nl)
            s11Entries.forEachIndexed { idx, (id, block) ->
                indent(3); writeEscapedString(id); writer.write(":$sp")
                writeS11Block(block, 3)
                if (idx < s11Entries.lastIndex) writer.write(",")
                writer.write(nl)
            }
            indent(2)
        }
        writer.write("},$nl")

        val s21Entries = profile.rawCal.s21Blocks.entries.filter { it.value.hasAny() }
        indent(2); writer.write("\"s21Blocks\":$sp{")
        if (s21Entries.isNotEmpty()) {
            writer.write(nl)
            s21Entries.forEachIndexed { idx, (id, block) ->
                indent(3); writeEscapedString(id); writer.write(":$sp")
                writeS21Block(block, 3)
                if (idx < s21Entries.lastIndex) writer.write(",")
                writer.write(nl)
            }
            indent(2)
        }
        writer.write("},$nl")

        indent(2); writer.write("\"s11Custom\":$sp"); writeS11Block(profile.rawCal.s11Custom, 2); writer.write(",$nl")
        indent(2); writer.write("\"s21Custom\":$sp"); writeS21Block(profile.rawCal.s21Custom, 2); writer.write(nl)
        indent(1); writer.write("},$nl")

        val finitePresets = profile.genPresetsMhz.filter { it.isFinite() }
        indent(1); writer.write("\"genPresetsMhz\":$sp[")
        if (finitePresets.isNotEmpty()) {
            finitePresets.forEachIndexed { idx, p ->
                if (idx > 0) writer.write(",$sp")
                writer.write(p.toString())
            }
        }
        writer.write("]$nl")
        writer.write("}")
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
                    if (key !in CalibrationBlocks.ALL_IDS) continue
                    val entry = mapObj.optJSONObject(key)?.let(::jsonToS11BlockCal)
                    if (entry != null && entry.hasAny()) s11Blocks[key] = entry
                }
            }

            val s21Blocks = mutableMapOf<String, S21BlockRawCal>()
            rawObj.optJSONObject("s21Blocks")?.let { mapObj ->
                val keys = mapObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key !in CalibrationBlocks.ALL_IDS) continue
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
            val limit = minOf(presetsArr.length(), MAX_GEN_PRESETS)
            buildList {
                for (i in 0 until limit) {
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

    private fun JSONObject.optFiniteDouble(
        key: String,
        fallback: Double,
        range: ClosedFloatingPointRange<Double>? = null,
    ): Double {
        val raw = optDouble(key, Double.NaN)
        if (!raw.isFinite()) return fallback
        return if (range != null && raw !in range) fallback else raw
    }

    private fun jsonToS11BlockCal(obj: JSONObject): S11BlockRawCal = S11BlockRawCal(
        open = obj.optJSONObject("open")?.let(::jsonToRawBlock),
        short = obj.optJSONObject("short")?.let(::jsonToRawBlock),
        load = obj.optJSONObject("load")?.let(::jsonToRawBlock),
    )

    private fun jsonToS21BlockCal(obj: JSONObject): S21BlockRawCal = S21BlockRawCal(
        topen = obj.optJSONObject("topen")?.let(::jsonToRawBlock),
        loop = obj.optJSONObject("loop")?.let(::jsonToRawBlock),
    )

    private fun jsonToDspConfig(obj: JSONObject, d: DspConfig): DspConfig {
        val z0Obj = obj.optJSONObject("z0")
        val z0 = if (z0Obj != null) {
            val re = z0Obj.optFiniteDouble("re", d.z0.re).let { if (it > 0.0) it else d.z0.re }
            val im = z0Obj.optFiniteDouble("im", d.z0.im)
            Complex(re = re, im = im)
        } else {
            d.z0
        }
        return DspConfig(
            enableTempIqComp = obj.optBoolean("enableTempIqComp", d.enableTempIqComp),
            tempRefC = obj.optFiniteDouble("tempRefC", d.tempRefC, -40.0..120.0),
            tempCorrection = obj.optFiniteDouble("tempCorrection", d.tempCorrection, -1.0..1.0),
            gainCorrection = obj.optFiniteDouble("gainCorrection", d.gainCorrection, 0.1..10.0),
            phaseCorrectionDeg = obj.optFiniteDouble("phaseCorrectionDeg", d.phaseCorrectionDeg, -90.0..90.0),
            ifPhaseCorrectionDegPerC = obj.optFiniteDouble("ifPhaseCorrectionDegPerC", d.ifPhaseCorrectionDegPerC, -20.0..20.0),
            peakSuppression = obj.optBoolean("peakSuppression", d.peakSuppression),
            filterMode = FilterMode.fromId(obj.optString("filterMode", d.filterMode.id)),
            freqCorrection = obj.optFiniteDouble("freqCorrection", d.freqCorrection, 0.98..1.02),
            z0 = z0,
            maxLossDb = obj.optFiniteDouble("maxLossDb", d.maxLossDb, -200.0..-10.0),
        )
    }

    private fun jsonToRawBlock(obj: JSONObject): RawScanBlock? {
        val samplesArr = obj.optJSONArray("samples") ?: return null
        if (samplesArr.length() > TinyProtocol.SAFE_MAX_SAMPLES) {
            throw IllegalArgumentException(
                "Calibration block exceeds maximum of ${TinyProtocol.SAFE_MAX_SAMPLES} samples",
            )
        }
        val samples = ArrayList<RawSample>(samplesArr.length())
        var prevFreqHz = Long.MIN_VALUE
        var isSorted = true
        for (idx in 0 until samplesArr.length()) {
            val sObj = samplesArr.optJSONObject(idx) ?: continue
            val freqHz = sObj.optLong("frequencyHz", -1L)
            if (freqHz <= 0L) continue
            val p1 = sObj.optDouble("p1", Double.NaN)
            val p2 = sObj.optDouble("p2", Double.NaN)
            val p3 = sObj.optDouble("p3", Double.NaN)
            val p4 = sObj.optDouble("p4", Double.NaN)
            val i = sObj.optDouble("i", Double.NaN)
            val q = sObj.optDouble("q", Double.NaN)
            if (!p1.isFinite() || !p2.isFinite() || !p3.isFinite() || !p4.isFinite() ||
                !i.isFinite() || !q.isFinite()
            ) {
                continue
            }
            if (freqHz < prevFreqHz) isSorted = false
            prevFreqHz = freqHz
            samples.add(
                RawSample(
                    frequencyHz = freqHz,
                    p1 = p1,
                    p2 = p2,
                    p3 = p3,
                    p4 = p4,
                    i = i,
                    q = q,
                ),
            )
        }
        if (samples.isEmpty()) return null
        if (!isSorted) {
            samples.sortBy { it.frequencyHz }
        }
        val mode = if (obj.optString("mode") == "S21") ScanMode.S21 else ScanMode.S11
        val supplyV = if (obj.isNull("supplyV")) null else obj.optDouble("supplyV").takeIf { it.isFinite() }
        val firstFreq = samples.first().frequencyHz
        val lastFreq = samples.last().frequencyHz
        val rawStart = obj.optLong("startHz", firstFreq).takeIf { it > 0L } ?: firstFreq
        val rawStop = obj.optLong("stopHz", lastFreq).takeIf { it > 0L } ?: lastFreq
        val normStart = minOf(rawStart, rawStop, firstFreq)
        val normStop = maxOf(rawStart, rawStop, lastFreq)
        return RawScanBlock(
            mode = mode,
            startHz = normStart,
            stopHz = normStop,
            numSamples = samples.size,
            overscans = obj.optInt("overscans", 1).coerceIn(1, 16),
            tempC = obj.optFiniteDouble("tempC", 40.0, -40.0..120.0),
            supplyV = supplyV,
            samples = samples,
            source = obj.optString("source", "unknown"),
        )
    }
}
