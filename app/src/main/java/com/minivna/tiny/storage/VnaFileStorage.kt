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
import java.io.File
import java.io.FileOutputStream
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
    SWEEP_EXPORTS("S11 / S21 Exports", ".csv, .s1p"),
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

    fun pathFor(type: StorageMediaType): String {
        val uri = treeUriFor(type)
        if (!uri.isNullOrBlank()) {
            val savedDisplay = when (type) {
                StorageMediaType.SCREENSHOTS -> screenshotsFolderDisplay
                StorageMediaType.SWEEP_EXPORTS -> sweepExportsFolderDisplay
                StorageMediaType.CALIBRATION_EXPORTS -> calibrationFolderDisplay
            }
            return savedDisplay?.takeIf { it.isNotBlank() } ?: VnaFileStorage.describeTreeUri(uri)
        }
        return when (type) {
            StorageMediaType.SCREENSHOTS -> "Pictures / miniVNA-Tiny (Default)"
            StorageMediaType.SWEEP_EXPORTS -> "Downloads / miniVNA-Tiny (Default)"
            StorageMediaType.CALIBRATION_EXPORTS -> "Downloads / miniVNA-Tiny (Default)"
        }
    }

    fun screenshotsPathText(): String = pathFor(StorageMediaType.SCREENSHOTS)

    fun sweepExportsPathText(): String = pathFor(StorageMediaType.SWEEP_EXPORTS)

    fun calibrationExportPathText(): String = pathFor(StorageMediaType.CALIBRATION_EXPORTS)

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
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun loadStorageSettings(): StorageSettings {
        val hasNewKey = prefs.contains(KEY_SCREENSHOTS_TREE_URI) ||
            prefs.contains(KEY_SWEEP_TREE_URI) ||
            prefs.contains(KEY_CAL_TREE_URI)

        if (!hasNewKey) {
            val legacyMode = prefs.getString(KEY_STORAGE_MODE, null)
            val legacyUri = prefs.getString(KEY_CUSTOM_TREE_URI, null)?.takeIf { it.isNotBlank() }
            if (legacyMode == "CUSTOM_FOLDER" && legacyUri != null) {
                val legacyDisplay = prefs.getString(KEY_CUSTOM_FOLDER_DISPLAY, null)
                    ?.takeIf { it.isNotBlank() }
                    ?: VnaFileStorage.describeTreeUri(legacyUri)
                return StorageSettings(
                    screenshotsTreeUri = legacyUri,
                    screenshotsFolderDisplay = legacyDisplay,
                    sweepExportsTreeUri = legacyUri,
                    sweepExportsFolderDisplay = legacyDisplay,
                    calibrationTreeUri = legacyUri,
                    calibrationFolderDisplay = legacyDisplay,
                )
            }
            return StorageSettings()
        }

        return StorageSettings(
            screenshotsTreeUri = prefs.getString(KEY_SCREENSHOTS_TREE_URI, null)?.takeIf { it.isNotBlank() },
            screenshotsFolderDisplay = prefs.getString(KEY_SCREENSHOTS_DISPLAY, null)?.takeIf { it.isNotBlank() },
            sweepExportsTreeUri = prefs.getString(KEY_SWEEP_TREE_URI, null)?.takeIf { it.isNotBlank() },
            sweepExportsFolderDisplay = prefs.getString(KEY_SWEEP_DISPLAY, null)?.takeIf { it.isNotBlank() },
            calibrationTreeUri = prefs.getString(KEY_CAL_TREE_URI, null)?.takeIf { it.isNotBlank() },
            calibrationFolderDisplay = prefs.getString(KEY_CAL_DISPLAY, null)?.takeIf { it.isNotBlank() },
        )
    }

    fun saveStorageSettings(settings: StorageSettings) {
        prefs.edit()
            .putString(KEY_SCREENSHOTS_TREE_URI, settings.screenshotsTreeUri)
            .putString(KEY_SCREENSHOTS_DISPLAY, settings.screenshotsFolderDisplay)
            .putString(KEY_SWEEP_TREE_URI, settings.sweepExportsTreeUri)
            .putString(KEY_SWEEP_DISPLAY, settings.sweepExportsFolderDisplay)
            .putString(KEY_CAL_TREE_URI, settings.calibrationTreeUri)
            .putString(KEY_CAL_DISPLAY, settings.calibrationFolderDisplay)
            .remove(KEY_STORAGE_MODE)
            .remove(KEY_CUSTOM_TREE_URI)
            .remove(KEY_CUSTOM_FOLDER_DISPLAY)
            .remove(KEY_MIRROR_GALLERY)
            .apply()
    }

    fun loadS11TraceNames(): Set<String>? =
        if (prefs.contains(KEY_S11_TRACES)) {
            decodeEnumNames(prefs.getString(KEY_S11_TRACES, "") ?: "")
        } else {
            null
        }

    fun saveS11TraceNames(names: Set<String>) {
        prefs.edit().putString(KEY_S11_TRACES, encodeEnumNames(names)).apply()
    }

    fun loadS21TraceNames(): Set<String>? =
        if (prefs.contains(KEY_S21_TRACES)) {
            decodeEnumNames(prefs.getString(KEY_S21_TRACES, "") ?: "")
        } else {
            null
        }

    fun saveS21TraceNames(names: Set<String>) {
        prefs.edit().putString(KEY_S21_TRACES, encodeEnumNames(names)).apply()
    }

    fun loadS11SwrScaleName(): String? = prefs.getString(KEY_S11_SWR_SCALE, null)

    fun saveS11SwrScaleName(name: String) {
        prefs.edit().putString(KEY_S11_SWR_SCALE, name).apply()
    }

    fun loadS11DbScaleName(): String? = prefs.getString(KEY_S11_DB_SCALE, null)

    fun saveS11DbScaleName(name: String) {
        prefs.edit().putString(KEY_S11_DB_SCALE, name).apply()
    }

    fun loadS21DbScaleName(): String? = prefs.getString(KEY_S21_DB_SCALE, null)

    fun saveS21DbScaleName(name: String) {
        prefs.edit().putString(KEY_S21_DB_SCALE, name).apply()
    }

    fun loadS11OhmScaleName(): String? = prefs.getString(KEY_S11_OHM_SCALE, null)

    fun saveS11OhmScaleName(name: String) {
        prefs.edit().putString(KEY_S11_OHM_SCALE, name).apply()
    }

    fun loadS21OhmScaleName(): String? = prefs.getString(KEY_S21_OHM_SCALE, null)

    fun saveS21OhmScaleName(name: String) {
        prefs.edit().putString(KEY_S21_OHM_SCALE, name).apply()
    }

    fun loadShowResonanceMarkers(): Boolean? =
        if (prefs.contains(KEY_SHOW_RESONANCES)) prefs.getBoolean(KEY_SHOW_RESONANCES, true) else null

    fun saveShowResonanceMarkers(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_RESONANCES, enabled).apply()
    }

    fun loadS11TrackMinSwr(): Boolean? =
        if (prefs.contains(KEY_S11_TRACK_MIN_SWR)) prefs.getBoolean(KEY_S11_TRACK_MIN_SWR, false) else null

    fun saveS11TrackMinSwr(track: Boolean) {
        prefs.edit().putBoolean(KEY_S11_TRACK_MIN_SWR, track).apply()
    }

    fun loadMultiBandIds(): Set<String>? =
        if (prefs.contains(KEY_MULTIBAND_IDS)) {
            decodeEnumNames(prefs.getString(KEY_MULTIBAND_IDS, "") ?: "")
        } else {
            null
        }

    fun saveMultiBandIds(ids: Set<String>) {
        prefs.edit().putString(KEY_MULTIBAND_IDS, encodeEnumNames(ids)).apply()
    }

    fun loadCableModeName(): String? = prefs.getString(KEY_CABLE_MODE, null)

    fun saveCableModeName(name: String) {
        prefs.edit().putString(KEY_CABLE_MODE, name).apply()
    }

    fun loadCableVf(): String? = prefs.getString(KEY_CABLE_VF, null)?.takeIf { it.isNotBlank() }

    fun saveCableVf(vf: String) {
        prefs.edit().putString(KEY_CABLE_VF, vf).apply()
    }

    companion object {
        private const val PREFS_NAME = "minivna_ui_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_STORAGE_MODE = "storage_mode"
        private const val KEY_SUBFOLDER = "storage_subfolder"
        private const val KEY_CUSTOM_TREE_URI = "storage_custom_tree_uri"
        private const val KEY_CUSTOM_FOLDER_DISPLAY = "storage_custom_display"
        private const val KEY_MIRROR_GALLERY = "storage_mirror_gallery"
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
    private val ILLEGAL_CHARS = Regex("[\\\\/:*?\"<>|]+")

    fun sanitizeSubfolder(raw: String): String {
        val cleaned = raw
            .trim()
            .replace("..", "_")
            .replace(ILLEGAL_CHARS, "_")
            .trim('_', ' ', '.')
        return cleaned.ifEmpty { DEFAULT_SUBFOLDER }
    }

    fun buildTimestampedFileName(
        prefix: String,
        extension: String,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val safePrefix = prefix.trim().replace(ILLEGAL_CHARS, "_").ifEmpty { "miniVNA" }
        val ext = extension.trim().trimStart('.').lowercase(Locale.US).ifEmpty { "txt" }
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
        val lastSeg = docPart.trimEnd('/').substringAfterLast('/').ifBlank { decoded }
        return lastSeg
    }

    fun isLikelyGalleryFolder(treeUriString: String?): Boolean {
        if (treeUriString.isNullOrBlank()) return false
        val decoded = decodePercentEncoded(treeUriString)
        val treePart = decoded.substringAfter("/tree/", missingDelimiterValue = decoded)
        val docPart = treePart.substringBefore("/document/")
        val colonIdx = docPart.indexOf(':')
        if (colonIdx <= 0) return false
        val volume = docPart.substring(0, colonIdx)
        if (!volume.equals("primary", ignoreCase = true)) return false
        val rel = docPart.substring(colonIdx + 1).trimStart('/')
        return rel.equals("Pictures", ignoreCase = true) ||
            rel.startsWith("Pictures/", ignoreCase = true) ||
            rel.equals("DCIM", ignoreCase = true) ||
            rel.startsWith("DCIM/", ignoreCase = true)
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

        val customUriStr = settings.screenshotsTreeUri
        if (!customUriStr.isNullOrBlank()) {
            val treeUri = Uri.parse(customUriStr)
            val customRes = writePngToDocumentTree(context, treeUri, fileName, softwareBitmap)
            if (customRes.success) {
                return customRes.copy(message = "Saved screenshot: ${customRes.displayPath}")
            }
            // Fall through to shared storage if SAF permission was revoked or unavailable
        }

        return writePngToMediaStoreOrLegacy(context, fileName, DEFAULT_SUBFOLDER, softwareBitmap)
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

        val customUriStr = settings.treeUriFor(mediaType)
        if (!customUriStr.isNullOrBlank()) {
            val treeUri = Uri.parse(customUriStr)
            val customRes = writeBytesToDocumentTree(context, treeUri, fileName, mimeType, bytes)
            if (customRes.success) {
                return customRes.copy(message = "Exported: ${customRes.displayPath}")
            }
        }

        return writeBytesToDownloadsOrLegacy(context, fileName, DEFAULT_SUBFOLDER, mimeType, bytes)
    }

    private fun writePngToDocumentTree(
        context: Context,
        treeUri: Uri,
        fileName: String,
        bitmap: Bitmap,
    ): StorageSaveResult {
        return try {
            val cr = context.contentResolver
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            val docUri = DocumentsContract.createDocument(cr, parentDocUri, "image/png", fileName)
                ?: return StorageSaveResult(false, "", "Could not create PNG in selected folder")
            cr.openOutputStream(docUri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    return StorageSaveResult(false, "", "PNG compression failed")
                }
            } ?: return StorageSaveResult(false, "", "Could not open output stream")

            scanPrimaryTreeFileIfPossible(context, treeDocId, fileName, "image/png")
            val display = "${describeTreeUri(treeUri.toString())}/$fileName"
            StorageSaveResult(true, display, "Saved screenshot: $display")
        } catch (t: Throwable) {
            StorageSaveResult(false, "", "Folder save error: ${t.message}")
        }
    }

    private fun writeBytesToDocumentTree(
        context: Context,
        treeUri: Uri,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
    ): StorageSaveResult {
        return try {
            val cr = context.contentResolver
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            val docUri = DocumentsContract.createDocument(cr, parentDocUri, mimeType, fileName)
                ?: return StorageSaveResult(false, "", "Could not create file in selected folder")
            cr.openOutputStream(docUri)?.use { out ->
                out.write(bytes)
            } ?: return StorageSaveResult(false, "", "Could not open output stream")

            scanPrimaryTreeFileIfPossible(context, treeDocId, fileName, mimeType)
            val display = "${describeTreeUri(treeUri.toString())}/$fileName"
            StorageSaveResult(true, display, "Exported: $display")
        } catch (t: Throwable) {
            StorageSaveResult(false, "", "Folder save error: ${t.message}")
        }
    }

    private fun writePngToMediaStoreOrLegacy(
        context: Context,
        fileName: String,
        subfolder: String,
        bitmap: Bitmap,
    ): StorageSaveResult {
        val relPath = "${Environment.DIRECTORY_PICTURES}/$subfolder"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val cr = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, relPath)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return StorageSaveResult(false, "", "MediaStore insert failed")
                try {
                    cr.openOutputStream(uri)?.use { out ->
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                            throw IllegalStateException("Bitmap.compress returned false")
                        }
                    } ?: throw IllegalStateException("Unable to open MediaStore stream")
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    cr.update(uri, values, null, null)
                } catch (t: Throwable) {
                    runCatching { cr.delete(uri, null, null) }
                    throw t
                }
                val display = "$relPath/$fileName"
                StorageSaveResult(true, display, "Saved screenshot: $display")
            } catch (t: Throwable) {
                StorageSaveResult(false, "", "Screenshot failed: ${t.message}")
            }
        } else {
            return writePngLegacy(context, fileName, subfolder, bitmap)
        }
    }

    @Suppress("DEPRECATION")
    private fun writePngLegacy(
        context: Context,
        fileName: String,
        subfolder: String,
        bitmap: Bitmap,
    ): StorageSaveResult {
        val publicDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            subfolder,
        )
        val targetDir = try {
            publicDir.mkdirs()
            if (publicDir.exists() && publicDir.canWrite()) publicDir else null
        } catch (_: SecurityException) {
            null
        } ?: File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), subfolder).apply { mkdirs() }

        return try {
            val outFile = File(targetDir, fileName)
            FileOutputStream(outFile).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    return StorageSaveResult(false, "", "PNG compression failed")
                }
            }
            MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf("image/png"), null)
            val display = "${targetDir.name}/$fileName"
            StorageSaveResult(true, display, "Saved screenshot: $display")
        } catch (t: Throwable) {
            StorageSaveResult(false, "", "Screenshot failed: ${t.message}")
        }
    }

    private fun writeBytesToDownloadsOrLegacy(
        context: Context,
        fileName: String,
        subfolder: String,
        mimeType: String,
        bytes: ByteArray,
    ): StorageSaveResult {
        val relPath = "${Environment.DIRECTORY_DOWNLOADS}/$subfolder"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val cr = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, relPath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return StorageSaveResult(false, "", "MediaStore Downloads insert failed")
                try {
                    cr.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                    } ?: throw IllegalStateException("Unable to open MediaStore stream")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    cr.update(uri, values, null, null)
                } catch (t: Throwable) {
                    runCatching { cr.delete(uri, null, null) }
                    throw t
                }
                val display = "$relPath/$fileName"
                StorageSaveResult(true, display, "Exported: $display")
            } catch (t: Throwable) {
                StorageSaveResult(false, "", "Export failed: ${t.message}")
            }
        } else {
            return writeBytesLegacy(context, fileName, subfolder, mimeType, bytes)
        }
    }

    @Suppress("DEPRECATION")
    private fun writeBytesLegacy(
        context: Context,
        fileName: String,
        subfolder: String,
        mimeType: String,
        bytes: ByteArray,
    ): StorageSaveResult {
        val publicDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            subfolder,
        )
        val targetDir = try {
            publicDir.mkdirs()
            if (publicDir.exists() && publicDir.canWrite()) publicDir else null
        } catch (_: SecurityException) {
            null
        } ?: File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), subfolder).apply { mkdirs() }

        return try {
            val outFile = File(targetDir, fileName)
            FileOutputStream(outFile).use { out ->
                out.write(bytes)
            }
            MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mimeType), null)
            val display = "${targetDir.name}/$fileName"
            StorageSaveResult(true, display, "Exported: $display")
        } catch (t: Throwable) {
            StorageSaveResult(false, "", "Export failed: ${t.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun scanPrimaryTreeFileIfPossible(
        context: Context,
        treeDocId: String,
        fileName: String,
        mimeType: String,
    ) {
        if (!treeDocId.startsWith("primary:", ignoreCase = true)) return
        val rel = treeDocId.substringAfter(':').trim('/')
        val root = Environment.getExternalStorageDirectory()
        val file = if (rel.isEmpty()) File(root, fileName) else File(File(root, rel), fileName)
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mimeType), null)
    }
}
