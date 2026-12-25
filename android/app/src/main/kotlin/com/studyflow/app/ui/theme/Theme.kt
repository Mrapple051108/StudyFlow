package com.studyflow.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class StudyFlowColors(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val subtle: Color,
    val hover: Color,
    val borderHairline: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentBorder: Color,
    val accentContrast: Color,
    val correct: Color,
    val correctSoft: Color,
    val correctBorder: Color,
    val partial: Color,
    val partialSoft: Color,
    val partialBorder: Color,
    val wrong: Color,
    val wrongSoft: Color,
    val wrongBorder: Color,
    val heatGreen: List<Color>,
    val heatBlue: List<Color>,
    val heatBorder: Color,
)

fun parseHexColor(hex: String?, fallback: Color = Color(0xFF2563EB)): Color {
    val clean = hex?.trim()?.removePrefix("#") ?: return fallback
    return try {
        when (clean.length) {
            6 -> Color(("FF$clean").toLong(16))
            8 -> Color(clean.toLong(16))
            else -> fallback
        }
    } catch (_: Exception) {
        fallback
    }
}

fun Color.toHexString(): String {
    val r = (red * 255).toInt().coerceIn(0, 255)
    val g = (green * 255).toInt().coerceIn(0, 255)
    val b = (blue * 255).toInt().coerceIn(0, 255)
    return String.format("#%02X%02X%02X", r, g, b)
}

fun studyFlowLightColors(accent: Color = Color(0xFF2563EB)): StudyFlowColors = StudyFlowColors(
    isDark = false,
    canvas = Color(0xFFF7F8FA),
    surface = Color(0xFFFFFFFF),
    subtle = Color(0xFFF1F3F6),
    hover = Color(0xFFEBEEF3),
    borderHairline = Color(0xFFE5E7EB),
    borderStrong = Color(0xFFD1D5DB),
    textPrimary = Color(0xFF111827),
    textSecondary = Color(0xFF4B5563),
    textMuted = Color(0xFF6B7280),
    accent = accent,
    accentSoft = accent.copy(alpha = 0.10f),
    accentBorder = accent.copy(alpha = 0.32f),
    accentContrast = Color.White,
    correct = Color(0xFF10B981),
    correctSoft = Color(0xFF10B981).copy(alpha = 0.11f),
    correctBorder = Color(0xFF10B981).copy(alpha = 0.36f),
    partial = Color(0xFFF59E0B),
    partialSoft = Color(0xFFF59E0B).copy(alpha = 0.12f),
    partialBorder = Color(0xFFF59E0B).copy(alpha = 0.38f),
    wrong = Color(0xFFEF4444),
    wrongSoft = Color(0xFFEF4444).copy(alpha = 0.10f),
    wrongBorder = Color(0xFFEF4444).copy(alpha = 0.36f),
    heatGreen = listOf(
        Color(0xFFEBEDF0),
        Color(0xFF9BE9A8),
        Color(0xFF40C463),
        Color(0xFF30A14E),
        Color(0xFF216E39),
    ),
    heatBlue = listOf(
        Color(0xFFEBEDF0),
        Color(0xFFBFDBFE),
        Color(0xFF60A5FA),
        Color(0xFF2563EB),
        Color(0xFF1D4ED8),
    ),
    heatBorder = Color(0x0F1B1F23),
)

fun studyFlowDarkColors(accent: Color = Color(0xFF3B82F6)): StudyFlowColors = StudyFlowColors(
    isDark = true,
    canvas = Color(0xFF0F1117),
    surface = Color(0xFF171A23),
    subtle = Color(0xFF1F2430),
    hover = Color(0xFF262C3B),
    borderHairline = Color(0xFF262B38),
    borderStrong = Color(0xFF373E50),
    textPrimary = Color(0xFFF3F4F6),
    textSecondary = Color(0xFF9CA3AF),
    textMuted = Color(0xFF6B7280),
    accent = accent,
    accentSoft = accent.copy(alpha = 0.16f),
    accentBorder = accent.copy(alpha = 0.44f),
    accentContrast = Color.White,
    correct = Color(0xFF10B981),
    correctSoft = Color(0xFF10B981).copy(alpha = 0.15f),
    correctBorder = Color(0xFF10B981).copy(alpha = 0.42f),
    partial = Color(0xFFF59E0B),
    partialSoft = Color(0xFFF59E0B).copy(alpha = 0.16f),
    partialBorder = Color(0xFFF59E0B).copy(alpha = 0.44f),
    wrong = Color(0xFFEF4444),
    wrongSoft = Color(0xFFEF4444).copy(alpha = 0.15f),
    wrongBorder = Color(0xFFEF4444).copy(alpha = 0.42f),
    heatGreen = listOf(
        Color(0xFF161B22),
        Color(0xFF0E4429),
        Color(0xFF006D32),
        Color(0xFF26A641),
        Color(0xFF39D353),
    ),
    heatBlue = listOf(
        Color(0xFF161B22),
        Color(0xFF0C2D6B),
        Color(0xFF1D4ED8),
        Color(0xFF3B82F6),
        Color(0xFF60A5FA),
    ),
    heatBorder = Color(0x0FFFFFFF),
)

val LocalStudyFlowColors = staticCompositionLocalOf { studyFlowLightColors() }

object StudyFlowTheme {
    val colors: StudyFlowColors
        @Composable get() = LocalStudyFlowColors.current
}

private val StudyFlowTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 29.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 25.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 23.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

private val StudyFlowShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp),
)

@Composable
fun StudyFlowAppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    accentHex: String? = null,
    content: @Composable () -> Unit,
) {
    val accent = parseHexColor(accentHex, if (darkTheme) Color(0xFF3B82F6) else Color(0xFF2563EB))
    val sfColors = if (darkTheme) studyFlowDarkColors(accent) else studyFlowLightColors(accent)

    val m3Scheme = if (darkTheme) {
        darkColorScheme(
            primary = sfColors.accent,
            onPrimary = sfColors.accentContrast,
            primaryContainer = sfColors.accentSoft,
            onPrimaryContainer = sfColors.accent,
            background = sfColors.canvas,
            onBackground = sfColors.textPrimary,
            surface = sfColors.surface,
            onSurface = sfColors.textPrimary,
            surfaceVariant = sfColors.subtle,
            onSurfaceVariant = sfColors.textSecondary,
            outline = sfColors.borderHairline,
            outlineVariant = sfColors.borderStrong,
            error = sfColors.wrong,
            onError = Color.White,
        )
    } else {
        lightColorScheme(
            primary = sfColors.accent,
            onPrimary = sfColors.accentContrast,
            primaryContainer = sfColors.accentSoft,
            onPrimaryContainer = sfColors.accent,
            background = sfColors.canvas,
            onBackground = sfColors.textPrimary,
            surface = sfColors.surface,
            onSurface = sfColors.textPrimary,
            surfaceVariant = sfColors.subtle,
            onSurfaceVariant = sfColors.textSecondary,
            outline = sfColors.borderHairline,
            outlineVariant = sfColors.borderStrong,
            error = sfColors.wrong,
            onError = Color.White,
        )
    }

    CompositionLocalProvider(LocalStudyFlowColors provides sfColors) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = StudyFlowTypography,
            shapes = StudyFlowShapes,
            content = content,
        )
    }
}
