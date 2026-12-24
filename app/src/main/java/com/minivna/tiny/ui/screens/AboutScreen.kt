package com.minivna.tiny.ui.screens

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import com.minivna.tiny.ui.components.VnaAppIcon
import com.minivna.tiny.ui.components.VnaConfigDialog
import com.minivna.tiny.ui.components.VnaSectionCard
import com.minivna.tiny.ui.theme.VnaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val AUTHOR_NAME = "Christian Neumann"
private const val GITHUB_PROFILE_DISPLAY = "github.com/byteneumann"
private const val GITHUB_PROFILE_URL = "https://github.com/byteneumann"
private const val GITHUB_REPO_DISPLAY = "github.com/byteneumann/miniVNA-Tiny-GUI"
private const val GITHUB_REPO_URL = "https://github.com/byteneumann/miniVNA-Tiny-GUI"
private const val USB_SERIAL_REPO_DISPLAY = "github.com/mik3y/usb-serial-for-android"
private const val USB_SERIAL_REPO_URL = "https://github.com/mik3y/usb-serial-for-android"

private data class LegalDocSpec(
    val title: String,
    val assetName: String,
)

data class AboutAppInfo(
    val versionName: String,
    val versionCode: Long,
    val applicationId: String,
) {
    fun formatVersionLabel(): String = "$versionName ($versionCode)"
}

@Composable
fun AboutScreen(
    modifier: Modifier = Modifier,
    isLandscape: Boolean = false,
    appInfo: AboutAppInfo? = null,
) {
    val context = LocalContext.current
    val resolvedInfo = appInfo ?: remember(context) { readAppInfo(context) }
    var activeLegalDoc by remember { mutableStateOf<LegalDocSpec?>(null) }

    val openUrl: (String) -> Unit = { url ->
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(10.dp),
    ) {
        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppIdentityCard(appInfo = resolvedInfo)
                    ProjectCard(onOpenUrl = openUrl)
                    LicenseCard(
                        onViewLicense = { activeLegalDoc = LegalDocSpec("Apache License, Version 2.0", "LICENSE") },
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrivacyCard()
                    DisclaimerCard()
                    ThirdPartyCard(
                        onOpenUrl = openUrl,
                        onViewNotices = {
                            activeLegalDoc = LegalDocSpec("Third-Party Notices", "THIRD_PARTY_NOTICES.txt")
                        },
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AppIdentityCard(appInfo = resolvedInfo)
                ProjectCard(onOpenUrl = openUrl)
                LicenseCard(
                    onViewLicense = { activeLegalDoc = LegalDocSpec("Apache License, Version 2.0", "LICENSE") },
                )
                PrivacyCard()
                DisclaimerCard()
                ThirdPartyCard(
                    onOpenUrl = openUrl,
                    onViewNotices = {
                        activeLegalDoc = LegalDocSpec("Third-Party Notices", "THIRD_PARTY_NOTICES.txt")
                    },
                )
                Spacer(Modifier.weight(1f))
            }
        }
    }

    activeLegalDoc?.let { spec ->
        LegalAssetDialog(
            title = spec.title,
            assetName = spec.assetName,
            onDismiss = { activeLegalDoc = null },
        )
    }
}

@Composable
private fun LegalAssetDialog(
    title: String,
    assetName: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var text by remember(assetName) { mutableStateOf<String?>(null) }

    LaunchedEffect(assetName) {
        text = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open(assetName).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrElse { "Could not load $assetName." }
        }
    }

    VnaConfigDialog(
        title = title,
        onDismiss = onDismiss,
        confirmLabel = "Close",
        onConfirm = onDismiss,
        dismissLabel = "",
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            Text(
                text = text ?: "Loading…",
                fontSize = 10.5.sp,
                lineHeight = 15.sp,
                fontFamily = FontFamily.Monospace,
                softWrap = false,
                color = VnaTheme.colors.textPrimary,
            )
        }
    }
}

@Composable
private fun AppIdentityCard(appInfo: AboutAppInfo) {
    val colors = VnaTheme.colors

    VnaSectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            VnaAppIcon(
                size = 48.dp,
                cornerRadius = 11.dp,
                contentDescription = "miniVNA Tiny GUI icon",
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "miniVNA Tiny GUI",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.primaryAccent,
                )
                Text(
                    text = "USB OTG controller for the mini Radio Solutions miniVNA Tiny (1 MHz – 3 GHz).",
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = colors.textMuted,
                )
            }
        }

        HorizontalDivider(color = colors.surfaceBorder)

        AboutKeyValueRow(label = "Version", value = appInfo.formatVersionLabel(), monospace = true)
        AboutKeyValueRow(label = "App ID", value = appInfo.applicationId, monospace = true)
        AboutKeyValueRow(label = "Hardware", value = "miniVNA Tiny (USB OTG)")
    }
}

@Composable
private fun ProjectCard(onOpenUrl: (String) -> Unit) {
    val colors = VnaTheme.colors

    VnaSectionCard(title = "Project") {
        AboutKeyValueRow(label = "Author", value = AUTHOR_NAME)
        HorizontalDivider(color = colors.surfaceBorder)
        AboutLinkRow(
            label = "GitHub",
            displayText = GITHUB_PROFILE_DISPLAY,
            onClick = { onOpenUrl(GITHUB_PROFILE_URL) },
        )
        HorizontalDivider(color = colors.surfaceBorder)
        AboutLinkRow(
            label = "Repository",
            displayText = GITHUB_REPO_DISPLAY,
            onClick = { onOpenUrl(GITHUB_REPO_URL) },
        )
        HorizontalDivider(color = colors.surfaceBorder)
        AboutKeyValueRow(label = "Development", value = "Built with Gemini")
    }
}

@Composable
private fun PrivacyCard() {
    val colors = VnaTheme.colors

    VnaSectionCard(title = "Privacy") {
        Text(
            text = "This app operates completely offline. It collects no analytics or telemetry, requires no account, and declares no network permissions. Cloud backup and device transfer are disabled. USB access is used solely to communicate with a connected miniVNA Tiny. Settings and the active calibration profile are stored locally on your device, and export files are written only when you save or export data (defaulting to app-private storage on Android 7–9 unless you select a custom folder).",
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            color = colors.textPrimary,
        )
    }
}

@Composable
private fun LicenseCard(
    onViewLicense: () -> Unit,
) {
    val colors = VnaTheme.colors

    VnaSectionCard(title = "License") {
        Text(
            text = "Licensed under the Apache License, Version 2.0.",
            fontSize = 12.5.sp,
            color = colors.textPrimary,
        )
        Text(
            text = "Copyright 2026 Christian Neumann (@byteneumann).",
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = colors.textMuted,
        )
        HorizontalDivider(color = colors.surfaceBorder)
        AboutActionRow(label = "View Apache 2.0 License", onClick = onViewLicense)
    }
}

@Composable
private fun DisclaimerCard() {
    val colors = VnaTheme.colors

    VnaSectionCard(title = "Disclaimer") {
        Text(
            text = "Unofficial project. Not affiliated with, endorsed by, or sponsored by mini Radio Solutions.",
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            color = colors.textPrimary,
        )
        Text(
            text = "This software is provided \"AS IS\" without warranty of any kind, express or implied. The author assumes no liability for any damage to your miniVNA Tiny, mobile device, antennas, RF circuits, or other connected equipment, or for measurement inaccuracies. Use at your own risk.",
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            color = colors.textPrimary,
        )
    }
}

@Composable
private fun ThirdPartyCard(
    onOpenUrl: (String) -> Unit,
    onViewNotices: () -> Unit,
) {
    val colors = VnaTheme.colors

    VnaSectionCard(title = "Third-Party Libraries") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable { onOpenUrl(USB_SERIAL_REPO_URL) }
                .padding(vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "usb-serial-for-android",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = colors.primaryAccent,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = "MIT License · $USB_SERIAL_REPO_DISPLAY",
                fontSize = 12.sp,
                color = colors.primaryAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HorizontalDivider(color = colors.surfaceBorder)
        AboutKeyValueRow(label = "AndroidX / Compose / Material 3", value = "Apache 2.0")
        AboutKeyValueRow(label = "Kotlin / Coroutines", value = "Apache 2.0")
        HorizontalDivider(color = colors.surfaceBorder)
        AboutActionRow(label = "View Third-Party Notices", onClick = onViewNotices)
    }
}

@Composable
private fun AboutActionRow(
    label: String,
    onClick: () -> Unit,
) {
    val colors = VnaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = colors.primaryAccent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AboutKeyValueRow(
    label: String,
    value: String,
    monospace: Boolean = false,
) {
    val colors = VnaTheme.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            color = colors.textMuted,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            fontSize = 12.5.sp,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AboutLinkRow(
    label: String,
    displayText: String,
    onClick: () -> Unit,
) {
    val colors = VnaTheme.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            color = colors.textMuted,
            modifier = Modifier.padding(end = 12.dp),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            Text(
                text = displayText,
                fontSize = 12.5.sp,
                color = colors.primaryAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                tint = colors.primaryAccent,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

private fun readAppInfo(context: Context): AboutAppInfo {
    val pkgInfo = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
    }.getOrNull()
    val versionName = pkgInfo?.versionName ?: "—"
    val versionCode = pkgInfo?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L
    return AboutAppInfo(
        versionName = versionName,
        versionCode = versionCode,
        applicationId = context.packageName,
    )
}

private val PREVIEW_APP_INFO = AboutAppInfo(
    versionName = "1.1.0",
    versionCode = 2L,
    applicationId = "io.github.byteneumann.minivnatinygui",
)

@Preview(name = "About Screen — Light", device = Devices.PHONE)
@Composable
private fun AboutScreenLightPreview() {
    VnaTheme(darkTheme = false) {
        Surface(color = VnaTheme.colors.background) {
            AboutScreen(appInfo = PREVIEW_APP_INFO)
        }
    }
}

@Preview(name = "About Screen — Dark", device = Devices.PHONE)
@Composable
private fun AboutScreenDarkPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            AboutScreen(appInfo = PREVIEW_APP_INFO)
        }
    }
}

@Preview(name = "About Screen — Landscape Dark", device = "spec:width=840dp,height=390dp,dpi=320")
@Composable
private fun AboutScreenLandscapePreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            AboutScreen(isLandscape = true, appInfo = PREVIEW_APP_INFO)
        }
    }
}
