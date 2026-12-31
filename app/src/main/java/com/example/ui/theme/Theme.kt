package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

@Immutable
data class ExifSemanticColors(
    val keepAccent: Color,
    val keepContainer: Color,
    val removeAccent: Color,
    val removeContainer: Color,
    val aiCardBackground: Color,
    val aiCardSurface: Color,
    val aiCardContent: Color,
    val aiCardMuted: Color,
    val aiAccent: Color,
    val subtleDivider: Color
)

private val LightSemanticColors = ExifSemanticColors(
    keepAccent = EmeraldKeep,
    keepContainer = EmeraldKeepSoft,
    removeAccent = CoralRemove,
    removeContainer = CoralRemoveSoft,
    aiCardBackground = AiCardObsidian,
    aiCardSurface = AiCardObsidianElevated,
    aiCardContent = AiCardText,
    aiCardMuted = AiCardMuted,
    aiAccent = AiCardAccent,
    subtleDivider = LabOutlineSubtle
)

private val DarkSemanticColors = ExifSemanticColors(
    keepAccent = DarkEmeraldKeep,
    keepContainer = DarkEmeraldKeepSoft,
    removeAccent = DarkCoralRemove,
    removeContainer = DarkCoralRemoveSoft,
    aiCardBackground = Color(0xFF1E2938),
    aiCardSurface = Color(0xFF283548),
    aiCardContent = DarkPaperText,
    aiCardMuted = DarkPaperMuted,
    aiAccent = DarkVermilion,
    subtleDivider = DarkroomOutline
)

val LocalExifSemanticColors = staticCompositionLocalOf { LightSemanticColors }

private val DarkColorScheme = darkColorScheme(
    primary = DarkVermilion,
    onPrimary = Color(0xFF1A0904),
    primaryContainer = DarkVermilionContainer,
    onPrimaryContainer = Color(0xFFFFDBD2),
    secondary = DarkPaperText,
    onSecondary = DarkroomBg,
    secondaryContainer = DarkroomSurfaceVariant,
    onSecondaryContainer = DarkPaperText,
    tertiary = DarkEmeraldKeep,
    onTertiary = Color(0xFF062115),
    background = DarkroomBg,
    onBackground = DarkPaperText,
    surface = DarkroomSurface,
    onSurface = DarkPaperText,
    surfaceVariant = DarkroomSurfaceVariant,
    onSurfaceVariant = DarkPaperMuted,
    surfaceContainerLowest = DarkroomBg,
    surfaceContainerLow = DarkroomSurface,
    surfaceContainer = DarkroomSurfaceVariant,
    surfaceContainerHigh = DarkroomSurfaceHigh,
    outline = DarkroomOutline,
    outlineVariant = Color(0xFF26313E),
    error = DarkCoralRemove,
    onError = Color(0xFF290905),
    errorContainer = DarkCoralRemoveSoft,
    onErrorContainer = DarkCoralRemove
)

private val LightColorScheme = lightColorScheme(
    primary = SignalVermilion,
    onPrimary = Color.White,
    primaryContainer = SignalVermilionSoft,
    onPrimaryContainer = SignalVermilionDark,
    secondary = SlateInk,
    onSecondary = LabPaper,
    secondaryContainer = LabSurfaceVariant,
    onSecondaryContainer = SlateInk,
    tertiary = EmeraldKeep,
    onTertiary = Color.White,
    tertiaryContainer = EmeraldKeepSoft,
    onTertiaryContainer = EmeraldKeep,
    background = LabPaper,
    onBackground = SlateInk,
    surface = LabSurface,
    onSurface = SlateInk,
    surfaceVariant = LabSurfaceVariant,
    onSurfaceVariant = SlateSecondary,
    surfaceContainerLowest = LabSurface,
    surfaceContainerLow = Color(0xFFFAF9F6),
    surfaceContainer = LabSurfaceVariant,
    surfaceContainerHigh = LabSurfaceHigh,
    outline = LabOutline,
    outlineVariant = LabOutlineSubtle,
    error = CoralRemove,
    onError = Color.White,
    errorContainer = CoralRemoveSoft,
    onErrorContainer = CoralRemove
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(LocalExifSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
