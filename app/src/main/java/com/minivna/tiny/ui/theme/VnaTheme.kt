package com.minivna.tiny.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minivna.tiny.viewmodel.ThermalState

val VnaButtonShape = RoundedCornerShape(8.dp)
val VnaBadgeShape = RoundedCornerShape(6.dp)

@Immutable
data class BadgePalette(
    val bg: Color,
    val fg: Color,
    val border: Color,
)

@Immutable
data class VnaColorPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val surfaceBorder: Color,
    val primaryAccent: Color,
    val onPrimaryAccent: Color,
    val secondaryAccent: Color,
    val tertiaryAccent: Color,
    val errorRed: Color,
    val onErrorRed: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val textSubtle: Color,
    // Cartesian chart
    val chartBg: Color,
    val chartBorder: Color,
    val chartGrid: Color,
    val chartZeroAxis: Color,
    val chartResonanceText: Color,
    val chartRightAxisText: Color,
    val chartLegendText: Color,
    // Smith chart
    val smithOuterBg: Color,
    val smithInnerBg: Color,
    val smithRealAxis: Color,
    val smithR1Circle: Color,
    val smithRCircle: Color,
    val smithX1Circle: Color,
    val smithXCircle: Color,
    val smithSwr2: Color,
    val smithTrace: Color,
    val smithStartDot: Color,
    val smithOuterBorder: Color,
    val smithLabel: Color,
    // Trace colors
    val traceRl: Color,
    val traceSwr: Color,
    val tracePhase: Color,
    val traceZMag: Color,
    val traceR: Color,
    val traceX: Color,
    val traceRaw: Color,
    val traceCompare: Color,
    // Marker colors (M1..M4)
    val marker1: Color,
    val marker2: Color,
    val marker3: Color,
    val marker4: Color,
    // Action / contrast tokens
    val actionPositive: Color,
    val onActionPositive: Color,
    val onLightBadge: Color,
    val onDarkBadge: Color,
    // Badge tones
    val badgeOk: BadgePalette,
    val badgeWarn: BadgePalette,
    val badgeErr: BadgePalette,
    val badgeOff: BadgePalette,
    // Thermal usability colormap (orange=warming, lime=ready, emerald=stable, red=cal drift warning)
    val thermalWarming: Color,
    val thermalReady: Color,
    val thermalStable: Color,
    val thermalCalWarn: Color,
) {
    fun markerColor(id: Int): Color = when (id) {
        1 -> marker1
        2 -> marker2
        3 -> marker3
        else -> marker4
    }

    fun thermalColor(state: ThermalState): Color = when (state) {
        ThermalState.UNKNOWN -> textSubtle
        ThermalState.WARMING -> thermalWarming
        ThermalState.READY -> thermalReady
        ThermalState.STABLE -> thermalStable
    }
}

val DarkVnaPalette = VnaColorPalette(
    isDark = true,
    background = Color(0xFF0B1017),
    surface = Color(0xFF131B26),
    surfaceVariant = Color(0xFF1A2332),
    surfaceBorder = Color(0xFF263244),
    primaryAccent = Color(0xFF38BDF8),
    onPrimaryAccent = Color(0xFF06131F),
    secondaryAccent = Color(0xFF34D399),
    tertiaryAccent = Color(0xFFFACC15),
    errorRed = Color(0xFFF87171),
    onErrorRed = Color(0xFF280808),
    textPrimary = Color(0xFFE2E8F0),
    textMuted = Color(0xFF94A3B8),
    textSubtle = Color(0xFF64748B),
    chartBg = Color(0xFF0E131B),
    chartBorder = Color(0xFF243042),
    chartGrid = Color(0xFF1A2332),
    chartZeroAxis = Color(0xFF475569),
    chartResonanceText = Color(0xFFCBD5E1),
    chartRightAxisText = Color(0xFFA5B4FC),
    chartLegendText = Color(0xFFE2E8F0),
    smithOuterBg = Color(0xFF0E131B),
    smithInnerBg = Color(0xFF0B1017),
    smithRealAxis = Color(0xFF2E3D52),
    smithR1Circle = Color(0xFF3B4C66),
    smithRCircle = Color(0xFF1F2B3D),
    smithX1Circle = Color(0xFF33445C),
    smithXCircle = Color(0xFF1B2536),
    smithSwr2 = Color(0xFF38BDF8).copy(alpha = 0.30f),
    smithTrace = Color(0xFF34D399),
    smithStartDot = Color(0xFF60A5FA),
    smithOuterBorder = Color(0xFF475569),
    smithLabel = Color(0xFF94A3B8),
    traceRl = Color(0xFFFF3232),
    traceSwr = Color(0xFFFFFF00),
    tracePhase = Color(0xFF19FF19),
    traceZMag = Color(0xFF64FAFA),
    traceR = Color(0xFFFFA500),
    traceX = Color(0xFF6464FF),
    traceRaw = Color(0xFFCBD5E1),
    traceCompare = Color(0xFF8A94A6),
    marker1 = Color(0xFFFACC15),
    marker2 = Color(0xFF38BDF8),
    marker3 = Color(0xFFF472B6),
    marker4 = Color(0xFF34D399),
    actionPositive = Color(0xFF10B981),
    onActionPositive = Color.White,
    onLightBadge = Color(0xFF0F172A),
    onDarkBadge = Color.White,
    badgeOk = BadgePalette(
        bg = Color(0xFF064E3B),
        fg = Color(0xFF6EE7B7),
        border = Color(0xFF10B981),
    ),
    badgeWarn = BadgePalette(
        bg = Color(0xFF422006),
        fg = Color(0xFFFDE047),
        border = Color(0xFFEAB308),
    ),
    badgeErr = BadgePalette(
        bg = Color(0xFF450A0A),
        fg = Color(0xFFFCA5A5),
        border = Color(0xFFEF4444),
    ),
    badgeOff = BadgePalette(
        bg = Color(0xFF1E293B),
        fg = Color(0xFF94A3B8),
        border = Color(0xFF334155),
    ),
    thermalWarming = Color(0xFFFB923C),
    thermalReady = Color(0xFFA3E635),
    thermalStable = Color(0xFF34D399),
    thermalCalWarn = Color(0xFFF87171),
)

val LightVnaPalette = VnaColorPalette(
    isDark = false,
    background = Color(0xFFF8FAFC),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE2E8F0),
    surfaceBorder = Color(0xFFCBD5E1),
    primaryAccent = Color(0xFF0284C7),
    onPrimaryAccent = Color(0xFFFFFFFF),
    secondaryAccent = Color(0xFF047857),
    tertiaryAccent = Color(0xFFB45309),
    errorRed = Color(0xFFDC2626),
    onErrorRed = Color(0xFFFFFFFF),
    textPrimary = Color(0xFF0F172A),
    textMuted = Color(0xFF334155),
    textSubtle = Color(0xFF64748B),
    chartBg = Color(0xFFFFFFFF),
    chartBorder = Color(0xFF94A3B8),
    chartGrid = Color(0xFFE2E8F0),
    chartZeroAxis = Color(0xFF64748B),
    chartResonanceText = Color(0xFF334155),
    chartRightAxisText = Color(0xFF4338CA),
    chartLegendText = Color(0xFF0F172A),
    smithOuterBg = Color(0xFFFFFFFF),
    smithInnerBg = Color(0xFFF8FAFC),
    smithRealAxis = Color(0xFF94A3B8),
    smithR1Circle = Color(0xFF64748B),
    smithRCircle = Color(0xFFCBD5E1),
    smithX1Circle = Color(0xFF94A3B8),
    smithXCircle = Color(0xFFE2E8F0),
    smithSwr2 = Color(0xFF0284C7).copy(alpha = 0.40f),
    smithTrace = Color(0xFF047857),
    smithStartDot = Color(0xFF1D4ED8),
    smithOuterBorder = Color(0xFF475569),
    smithLabel = Color(0xFF334155),
    traceRl = Color(0xFFDC2626),
    traceSwr = Color(0xFFB45309),
    tracePhase = Color(0xFF15803D),
    traceZMag = Color(0xFF0891B2),
    traceR = Color(0xFFEA580C),
    traceX = Color(0xFF2563EB),
    traceRaw = Color(0xFF475569),
    traceCompare = Color(0xFF94A3B8),
    marker1 = Color(0xFFD97706),
    marker2 = Color(0xFF0284C7),
    marker3 = Color(0xFFDB2777),
    marker4 = Color(0xFF059669),
    actionPositive = Color(0xFF059669),
    onActionPositive = Color.White,
    onLightBadge = Color(0xFF0F172A),
    onDarkBadge = Color.White,
    badgeOk = BadgePalette(
        bg = Color(0xFFD1FAE5),
        fg = Color(0xFF065F46),
        border = Color(0xFF059669),
    ),
    badgeWarn = BadgePalette(
        bg = Color(0xFFFEF3C7),
        fg = Color(0xFF92400E),
        border = Color(0xFFD97706),
    ),
    badgeErr = BadgePalette(
        bg = Color(0xFFFEE2E2),
        fg = Color(0xFF991B1B),
        border = Color(0xFFDC2626),
    ),
    badgeOff = BadgePalette(
        bg = Color(0xFFE2E8F0),
        fg = Color(0xFF334155),
        border = Color(0xFF94A3B8),
    ),
    thermalWarming = Color(0xFFEA580C),
    thermalReady = Color(0xFF4D7C0F),
    thermalStable = Color(0xFF047857),
    thermalCalWarn = Color(0xFFDC2626),
)

val LocalVnaColors = staticCompositionLocalOf { DarkVnaPalette }

private val VnaDarkColorScheme = darkColorScheme(
    primary = DarkVnaPalette.primaryAccent,
    onPrimary = DarkVnaPalette.onPrimaryAccent,
    primaryContainer = Color(0xFF0F3A52),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = DarkVnaPalette.secondaryAccent,
    onSecondary = Color(0xFF052016),
    secondaryContainer = Color(0xFF0D3D2E),
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = DarkVnaPalette.tertiaryAccent,
    onTertiary = Color(0xFF1F1902),
    background = DarkVnaPalette.background,
    onBackground = DarkVnaPalette.textPrimary,
    surface = DarkVnaPalette.surface,
    onSurface = DarkVnaPalette.textPrimary,
    surfaceVariant = DarkVnaPalette.surfaceVariant,
    onSurfaceVariant = DarkVnaPalette.textMuted,
    outline = DarkVnaPalette.surfaceBorder,
    error = DarkVnaPalette.errorRed,
    onError = DarkVnaPalette.onErrorRed,
)

private val VnaLightColorScheme = lightColorScheme(
    primary = LightVnaPalette.primaryAccent,
    onPrimary = LightVnaPalette.onPrimaryAccent,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = LightVnaPalette.secondaryAccent,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD1FAE5),
    onSecondaryContainer = Color(0xFF064E3B),
    tertiary = LightVnaPalette.tertiaryAccent,
    onTertiary = Color(0xFFFFFFFF),
    background = LightVnaPalette.background,
    onBackground = LightVnaPalette.textPrimary,
    surface = LightVnaPalette.surface,
    onSurface = LightVnaPalette.textPrimary,
    surfaceVariant = LightVnaPalette.surfaceVariant,
    onSurfaceVariant = LightVnaPalette.textMuted,
    outline = LightVnaPalette.surfaceBorder,
    error = LightVnaPalette.errorRed,
    onError = LightVnaPalette.onErrorRed,
)

private val VnaTypography = Typography(
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        letterSpacing = 0.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
    ),
    bodySmall = TextStyle(
        fontSize = 13.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
    ),
)

object VnaTheme {
    val colors: VnaColorPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalVnaColors.current
}

@Composable
fun VnaTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkVnaPalette else LightVnaPalette
    val colorScheme = if (darkTheme) VnaDarkColorScheme else VnaLightColorScheme
    CompositionLocalProvider(LocalVnaColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VnaTypography,
            content = content,
        )
    }
}
