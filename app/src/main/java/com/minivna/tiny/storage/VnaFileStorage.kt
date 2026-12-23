package com.minivna.tiny.storage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.edit
import androidx.core.net.toUri
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class VnaThemeMode {
    DARK,
    LIGHT,
}

enum class StorageMediaType(
    val label: String,
    val extensionsHint: String,
) {
    SCREENSHOTS("Screenshots", ".png"),
    SWEEP_EXPORTS("Sweep Exports", ".csv, .s1p"),
    CALIBRATION_EXPORTS("Calibration Exports", ".json"),
}

data class StorageSettings(
    val screenshotsTreeUri: String? = null,
    val screenshotsFolderDisplay: String? = null,
    val sweepExportsTreeUri: String? = null,
    val sweepExportsFolderDisplay: String? = null,
    val calibrationTreeUri: String? = null,
    val calibrationFolderDisplay: String? = null,
) {
    fun treeUriFor(type: StorageMediaType): String? = when (type) {
        StorageMediaType.SCREENSHOTS -> screenshotsTreeUri
        StorageMediaType.SWEEP_EXPORTS -> sweepExportsTreeUri
        StorageMediaType.CALIBRATION_EXPORTS -> calibrationTreeUri
    }

    fun isCustom(type: StorageMediaType): Boolean = !treeUriFor(type).isNullOrBlank()

    fun hasAnyCustom(): Boolean = StorageMediaType.entries.any(::isCustom)

    fun pathFor(type: StorageMediaType, isScopedStorage: Boolean = true): String {
        val uri = treeUriFor(type)
        if (!uri.isNullOrBlank()) {
            val savedDisplay = when (type) {
                StorageMediaType.SCREENSHOTS -> screenshotsFolderDisplay
                StorageMediaType.SWEEP_EXPORTS -> sweepExportsFolderDisplay
                StorageMediaType.CALIBRATION_EXPORTS -> calibrationFolderDisplay
            }
            return savedDisplay?.takeIf { it.isNotBlank() } ?: VnaFileStorage.describeTreeUri(uri)
        }
        if (!isScopedStorage) {
            return "App Storage / miniVNA-Tiny (Default — select custom folder for shared access)"
        }
        return when (type) {
            StorageMediaType.SCREENSHOTS -> "Pictures / miniVNA-Tiny (Default)"
            StorageMediaType.SWEEP_EXPORTS -> "Downloads / miniVNA-Tiny (Default)"
            StorageMediaType.CALIBRATION_EXPORTS -> "Downloads / miniVNA-Tiny (Default)"
        }
    }

    fun withFolder(
        type: StorageMediaType,
        treeUri: String?,
        display: String?,
    ): StorageSettings = when (type) {
        StorageMediaType.SCREENSHOTS -> copy(
            screenshotsTreeUri = treeUri?.takeIf { it.isNotBlank() },
            screenshotsFolderDisplay = display?.takeIf { it.isNotBlank() },
        )
        StorageMediaType.SWEEP_EXPORTS -> copy(
            sweepExportsTreeUri = treeUri?.takeIf { it.isNotBlank() },
            sweepExportsFolderDisplay = display?.takeIf { it.isNotBlank() },
        )
        StorageMediaType.CALIBRATION_EXPORTS -> copy(
            calibrationTreeUri = treeUri?.takeIf { it.isNotBlank() },
            calibrationFolderDisplay = display?.takeIf { it.isNotBlank() },
        )
    }
}

data class StorageSaveResult(
    val success: Boolean,
    val displayPath: String,
    val message: String,
)

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadThemeMode(): VnaThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, VnaThemeMode.DARK.name)
        return runCatching { VnaThemeMode.valueOf(raw ?: VnaThemeMode.DARK.name) }
            .getOrDefault(VnaThemeMode.DARK)
    }

    fun saveThemeMode(mode: VnaThemeMode) {
        prefs.edit { putString(KEY_THEME_MODE, mode.name) }
    }

    fun loadStorageSettings(): StorageSettings = StorageSettings(
        screenshotsTreeUri = prefs.getString(KEY_SCREENSHOTS_TREE_URI, null)?.takeIf { it.isNotBlank() },
        screenshotsFolderDisplay = prefs.getString(KEY_SCREENSHOTS_DISPLAY, null)?.takeIf { it.isNotBlank() },
        sweepExportsTreeUri = prefs.getString(KEY_SWEEP_TREE_URI, null)?.takeIf { it.isNotBlank() },
        sweepExportsFolderDisplay = prefs.getString(KEY_SWEEP_DISPLAY, null)?.takeIf { it.isNotBlank() },
        calibrationTreeUri = prefs.getString(KEY_CAL_TREE_URI, null)?.takeIf { it.isNotBlank() },
        calibrationFolderDisplay = prefs.getString(KEY_CAL_DISPLAY, null)?.takeIf { it.isNotBlank() },
    )

    fun saveStorageSettings(settings: StorageSettings) {
        prefs.edit {
            putString(KEY_SCREENSHOTS_TREE_URI, settings.screenshotsTreeUri)
            putString(KEY_SCREENSHOTS_DISPLAY, settings.screenshotsFolderDisplay)
            putString(KEY_SWEEP_TREE_URI, settings.sweepExportsTreeUri)
            putString(KEY_SWEEP_DISPLAY, settings.sweepExportsFolderDisplay)
            putString(KEY_CAL_TREE_URI, settings.calibrationTreeUri)
            putString(KEY_CAL_DISPLAY, settings.calibrationFolderDisplay)
        }
    }

    fun loadS11TraceNames(): Set<String>? = loadStringSet(KEY_S11_TRACES)

    fun saveS11TraceNames(names: Set<String>) = saveStringSet(KEY_S11_TRACES, names)

    fun loadS21TraceNames(): Set<String>? = loadStringSet(KEY_S21_TRACES)

    fun saveS21TraceNames(names: Set<String>) = saveStringSet(KEY_S21_TRACES, names)

    fun loadS11SwrScaleName(): String? = prefs.getString(KEY_S11_SWR_SCALE, null)

    fun saveS11SwrScaleName(name: String) = prefs.edit { putString(KEY_S11_SWR_SCALE, name) }

    fun loadS11DbScaleName(): String? = prefs.getString(KEY_S11_DB_SCALE, null)

    fun saveS11DbScaleName(name: String) = prefs.edit { putString(KEY_S11_DB_SCALE, name) }

    fun loadS21DbScaleName(): String? = prefs.getString(KEY_S21_DB_SCALE, null)

    fun saveS21DbScaleName(name: String) = prefs.edit { putString(KEY_S21_DB_SCALE, name) }

    fun loadS11OhmScaleName(): String? = prefs.getString(KEY_S11_OHM_SCALE, null)

    fun saveS11OhmScaleName(name: String) = prefs.edit { putString(KEY_S11_OHM_SCALE, name) }

    fun loadS21OhmScaleName(): String? = prefs.getString(KEY_S21_OHM_SCALE, null)

    fun saveS21OhmScaleName(name: String) = prefs.edit { putString(KEY_S21_OHM_SCALE, name) }

    fun loadAntennaSwrScaleName(): String? = prefs.getString(KEY_ANTENNA_SWR_SCALE, null)

    fun saveAntennaSwrScaleName(name: String) = prefs.edit { putString(KEY_ANTENNA_SWR_SCALE, name) }

    fun loadAntennaDbScaleName(): String? = prefs.getString(KEY_ANTENNA_DB_SCALE, null)

    fun saveAntennaDbScaleName(name: String) = prefs.edit { putString(KEY_ANTENNA_DB_SCALE, name) }

    fun loadAntennaOhmScaleName(): String? = prefs.getString(KEY_ANTENNA_OHM_SCALE, null)

    fun saveAntennaOhmScaleName(name: String) = prefs.edit { putString(KEY_ANTENNA_OHM_SCALE, name) }

    fun loadAntennaTrackMinSwr(): Boolean? =
        if (prefs.contains(KEY_ANTENNA_TRACK_MIN_SWR)) prefs.getBoolean(KEY_ANTENNA_TRACK_MIN_SWR, false) else null

    fun saveAntennaTrackMinSwr(track: Boolean) = prefs.edit { putBoolean(KEY_ANTENNA_TRACK_MIN_SWR, track) }

    fun loadShowResonanceMarkers(): Boolean? =
        if (prefs.contains(KEY_SHOW_RESONANCES)) prefs.getBoolean(KEY_SHOW_RESONANCES, true) else null

    fun saveShowResonanceMarkers(enabled: Boolean) = prefs.edit { putBoolean(KEY_SHOW_RESONANCES, enabled) }

    fun loadS11TrackMinSwr(): Boolean? =
        if (prefs.contains(KEY_S11_TRACK_MIN_SWR)) prefs.getBoolean(KEY_S11_TRACK_MIN_SWR, false) else null

    fun saveS11TrackMinSwr(track: Boolean) = prefs.edit { putBoolean(KEY_S11_TRACK_MIN_SWR, track) }

    fun loadMultiBandIds(): Set<String>? = loadStringSet(KEY_MULTIBAND_IDS)

    fun saveMultiBandIds(ids: Set<String>) = saveStringSet(KEY_MULTIBAND_IDS, ids)

    fun loadCableModeName(): String? = prefs.getString(KEY_CABLE_MODE, null)

    fun saveCableModeName(name: String) = prefs.edit { putString(KEY_CABLE_MODE, name) }

    fun loadCableVf(): String? = prefs.getString(KEY_CABLE_VF, null)?.takeIf { it.isNotBlank() }

    fun saveCableVf(vf: String) = prefs.edit { putString(KEY_CABLE_VF, vf) }

    private fun loadStringSet(key: String): Set<String>? =
        if (prefs.contains(key)) {
            decodeEnumNames(prefs.getString(key, "") ?: "")
        } else {
            null
        }

    private fun saveStringSet(key: String, names: Set<String>) {
        prefs.edit { putString(key, encodeEnumNames(names)) }
    }

    companion object {
        private const val PREFS_NAME = "minivna_ui_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_SCREENSHOTS_TREE_URI = "storage_screenshots_tree_uri"
        private const val KEY_SCREENSHOTS_DISPLAY = "storage_screenshots_display"
        private const val KEY_SWEEP_TREE_URI = "storage_sweep_tree_uri"
        private const val KEY_SWEEP_DISPLAY = "storage_sweep_display"
        private const val KEY_CAL_TREE_URI = "storage_cal_tree_uri"
        private const val KEY_CAL_DISPLAY = "storage_cal_display"
        private const val KEY_S11_TRACES = "s11_active_traces"
        private const val KEY_S21_TRACES = "s21_active_traces"
        private const val KEY_S11_SWR_SCALE = "s11_swr_scale"
        private const val KEY_S11_DB_SCALE = "s11_db_scale"
        private const val KEY_S21_DB_SCALE = "s21_db_scale"
        private const val KEY_S11_OHM_SCALE = "s11_ohm_scale"
        private const val KEY_S21_OHM_SCALE = "s21_ohm_scale"
        private const val KEY_ANTENNA_SWR_SCALE = "antenna_swr_scale"
        private const val KEY_ANTENNA_DB_SCALE = "antenna_db_scale"
        private const val KEY_ANTENNA_OHM_SCALE = "antenna_ohm_scale"
        private const val KEY_ANTENNA_TRACK_MIN_SWR = "antenna_track_min_swr"
        private const val KEY_SHOW_RESONANCES = "show_resonances"
        private const val KEY_S11_TRACK_MIN_SWR = "s11_track_min_swr"
        private const val KEY_MULTIBAND_IDS = "multiband_selected_ids"
        private const val KEY_CABLE_MODE = "cable_mode"
        private const val KEY_CABLE_VF = "cable_vf"

        fun encodeEnumNames(names: Collection<String>): String = names.joinToString(",")

        fun decodeEnumNames(raw: String): Set<String> =
            raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }
}

object VnaFileStorage {

    private const val DEFAULT_SUBFOLDER = "miniVNA-Tiny"
    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    private val ILLEGAL_CHARS = Regex("[\\\\/:*?\"<>|]+")

    fun defaultCalibrationFile(context: Context): File = File(context.filesDir, CalibrationStorage.FILE_NAME)

    fun buildTimestampedFileName(
        prefix: String,
        extension: String,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val safePrefix = prefix.trim()
            .replace("..", "_")
            .replace(ILLEGAL_CHARS, "_")
            .trim('.', '_')
            .ifEmpty { "miniVNA" }
        val ext = extension.trim()
            .trimStart('.')
            .replace("..", "")
            .replace(ILLEGAL_CHARS, "")
            .lowercase(Locale.US)
            .ifEmpty { "txt" }
        val fmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        val ts = fmt.format(Date(nowMs))
        return "${safePrefix}_$ts.$ext"
    }

    private fun decodePercentEncoded(raw: String): String =
        URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")

    fun describeTreeUri(uriString: String): String {
        val decoded = decodePercentEncoded(uriString)
        val treePart = decoded.substringAfter("/tree/", missingDelimiterValue = decoded)
        val docPart = treePart.substringBefore("/document/")
        val colonIdx = docPart.indexOf(':')
        if (colonIdx > 0) {
            val volume = docPart.substring(0, colonIdx)
            val formattedRel = docPart.substring(colonIdx + 1).trim('/').split('/').filter { it.isNotEmpty() }.joinToString(" / ")
            return if (volume.equals("primary", ignoreCase = true)) {
                if (formattedRel.isEmpty()) "Internal Storage" else "Internal Storage / $formattedRel"
            } else {
                if (formattedRel.isEmpty()) "Storage ($volume)" else "Storage ($volume) / $formattedRel"
            }
        }
        return docPart.trimEnd('/').substringAfterLast('/').ifBlank { decoded }
    }

    fun saveScreenshotPng(
        context: Context,
        bitmap: Bitmap,
        tag: String,
        settings: StorageSettings,
    ): StorageSaveResult {
        val softwareBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            bitmap.config == Bitmap.Config.HARDWARE
        ) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
                ?: return StorageSaveResult(false, "", "Failed to convert hardware bitmap")
        } else {
            bitmap
        }

        val cleanTag = tag.replace(Regex("[^A-Za-z0-9_-]"), "").ifEmpty { "Plot" }
        val fileName = buildTimestampedFileName("miniVNA_$cleanTag", "png")
        val writer: (OutputStream) -> Unit = { out ->
            if (!softwareBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IllegalStateException("PNG compression failed")
            }
        }

        val customUriStr = settings.screenshotsTreeUri
        if (!customUriStr.isNullOrBlank()) {
            val customRes = writeToDocumentTree(
                context = context,
                treeUri = customUriStr.toUri(),
                fileName = fileName,
                mimeType = "image/png",
                successPrefix = "Saved screenshot",
                writer = writer,
            )
            if (customRes.success) return customRes
        }

        return writeToMediaStoreOrLegacy(
            context = context,
            fileName = fileName,
            mimeType = "image/png",
            isImage = true,
            successPrefix = "Saved screenshot",
            failPrefix = "Screenshot failed",
            writer = writer,
        )
    }

    fun saveTextFile(
        context: Context,
        content: String,
        prefix: String,
        extension: String,
        mimeType: String,
        settings: StorageSettings,
        mediaType: StorageMediaType = StorageMediaType.SWEEP_EXPORTS,
    ): StorageSaveResult {
        val fileName = buildTimestampedFileName(prefix, extension)
        val bytes = content.toByteArray(Charsets.UTF_8)
        val writer: (OutputStream) -> Unit = { out -> out.write(bytes) }

        val customUriStr = settings.treeUriFor(mediaType)
        if (!customUriStr.isNullOrBlank()) {
            val customRes = writeToDocumentTree(
                context = context,
                treeUri = customUriStr.toUri(),
                fileName = fileName,
                mimeType = mimeType,
                successPrefix = "Exported",
                writer = writer,
            )
            if (customRes.success) return customRes
        }

        return writeToMediaStoreOrLegacy(
            context = context,
            fileName = fileName,
            mimeType = mimeType,
            isImage = false,
            successPrefix = "Exported",
            failPrefix = "Export failed",
            writer = writer,
        )
    }

    private fun writeToDocumentTree(
        context: Context,
        treeUri: Uri,
        fileName: String,
        mimeType: String,
        successPrefix: String,
        writer: (OutputStream) -> Unit,
    ): StorageSaveResult {
        val cr = context.contentResolver
        var docUri: Uri? = null
        return try {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            val created = DocumentsContract.createDocument(cr, parentDocUri, mimeType, fileName)
                ?: return StorageSaveResult(false, "", "Could not create file in selected folder")
            docUri = created
            cr.openOutputStream(created)?.use(writer)
                ?: throw IllegalStateException("Could not open output stream")

            scanPrimaryTreeFileIfPossible(context, treeUri, treeDocId, fileName, mimeType)
            val display = "${describeTreeUri(treeUri.toString())}/$fileName"
            StorageSaveResult(true, display, "$successPrefix: $display")
        } catch (t: Throwable) {
            if (docUri != null) {
                runCatching { DocumentsContract.deleteDocument(cr, docUri) }
            }
            StorageSaveResult(false, "", "Folder save error: ${t.message}")
        }
    }

    private fun writeToMediaStoreOrLegacy(
        context: Context,
        fileName: String,
        mimeType: String,
        isImage: Boolean,
        successPrefix: String,
        failPrefix: String,
        writer: (OutputStream) -> Unit,
    ): StorageSaveResult {
        val baseDir = if (isImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS
        val relPath = "$baseDir/$DEFAULT_SUBFOLDER"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val cr = context.contentResolver
                val collection = if (isImage) {
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                } else {
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = cr.insert(collection, values)
                    ?: return StorageSaveResult(false, "", "MediaStore insert failed")
                try {
                    cr.openOutputStream(uri)?.use(writer)
                        ?: throw IllegalStateException("Unable to open MediaStore stream")
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    cr.update(uri, values, null, null)
                } catch (t: Throwable) {
                    runCatching { cr.delete(uri, null, null) }
                    throw t
                }
                val display = "$relPath/$fileName"
                StorageSaveResult(true, display, "$successPrefix: $display")
            } catch (t: Throwable) {
                StorageSaveResult(false, "", "$failPrefix: ${t.message}")
            }
        }
        return writeLegacyAppStorage(context, fileName, mimeType, isImage, successPrefix, failPrefix, writer)
    }

    private fun writeLegacyAppStorage(
        context: Context,
        fileName: String,
        mimeType: String,
        isImage: Boolean,
        successPrefix: String,
        failPrefix: String,
        writer: (OutputStream) -> Unit,
    ): StorageSaveResult {
        // On API 24–28, WRITE_EXTERNAL_STORAGE is not declared; store in app-private external files unless user selects a SAF folder.
        val dirType = if (isImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOCUMENTS
        val appDir = context.getExternalFilesDir(dirType) ?: context.filesDir
        val targetDir = File(appDir, DEFAULT_SUBFOLDER).apply { mkdirs() }
        val outFile = File(targetDir, fileName)
        return try {
            FileOutputStream(outFile).use(writer)
            MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mimeType), null)
            val display = "App Storage / $dirType / $DEFAULT_SUBFOLDER / $fileName"
            StorageSaveResult(true, display, "$successPrefix: $display")
        } catch (t: Throwable) {
            outFile.delete()
            StorageSaveResult(false, "", "$failPrefix: ${t.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun scanPrimaryTreeFileIfPossible(
        context: Context,
        treeUri: Uri,
        treeDocId: String,
        fileName: String,
        mimeType: String,
    ) {
        if (treeUri.authority != EXTERNAL_STORAGE_AUTHORITY) return
        if (!treeDocId.startsWith("primary:", ignoreCase = true)) return
        if (fileName.contains("..") || fileName.contains('/') || fileName.contains('\\')) return
        val rel = treeDocId.substringAfter(':').trim('/')
        if (rel.split('/').any { it == ".." }) return
        val root = Environment.getExternalStorageDirectory()
        val file = if (rel.isEmpty()) File(root, fileName) else File(File(root, rel), fileName)
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mimeType), null)
    }
}
