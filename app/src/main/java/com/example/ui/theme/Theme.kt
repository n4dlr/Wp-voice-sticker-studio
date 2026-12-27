package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class ThemeMode { SYSTEM, DARK, LIGHT }

enum class ThemePalette(
    val id: String,
    val label: String,
    val swatchArgb: Int
) {
    MINT_STUDIO("mint_studio", "Mint", 0xFF10D9A0.toInt()),
    SUNSET_CORAL("sunset_coral", "Coral", 0xFFFF6B4A.toInt()),
    NEON_VIOLET("neon_violet", "Violet", 0xFF9B7BFF.toInt()),
    OCEAN_WAVE("ocean_wave", "Ocean", 0xFF29B6F6.toInt()),
    AMBER_GOLD("amber_gold", "Amber", 0xFFFFB703.toInt());

    companion object {
        fun fromId(id: String): ThemePalette =
            entries.firstOrNull { it.id == id } ?: MINT_STUDIO
    }
}

private fun buildDarkScheme(palette: ThemePalette): ColorScheme = when (palette) {
    ThemePalette.MINT_STUDIO -> darkColorScheme(
        primary = MintPrimary,
        onPrimary = OnMintDark,
        primaryContainer = MintContainerDark,
        onPrimaryContainer = MintPrimary,
        secondary = CoralSecondary,
        onSecondary = Color(0xFF2B0A04),
        secondaryContainer = CoralContainerDark,
        onSecondaryContainer = Color(0xFFFFB6A5),
        tertiary = LavenderTertiary,
        onTertiary = Color(0xFF140D3A),
        tertiaryContainer = LavenderContainerDark,
        onTertiaryContainer = Color(0xFFD5CEFF),
        background = DarkBackground,
        onBackground = DarkOnSurface,
        surface = DarkSurface,
        onSurface = DarkOnSurface,
        surfaceVariant = DarkSurfaceVariant,
        onSurfaceVariant = DarkOnSurfaceVariant,
        surfaceContainerLowest = DarkSurfaceContainerLowest,
        surfaceContainerLow = DarkSurfaceContainerLow,
        surfaceContainer = DarkSurfaceContainer,
        surfaceContainerHigh = DarkSurfaceContainerHigh,
        surfaceContainerHighest = DarkSurfaceContainerHighest,
        outline = DarkOutline,
        outlineVariant = DarkOutlineVariant,
        error = StatusError,
        onError = Color(0xFF2E0404)
    )
    ThemePalette.SUNSET_CORAL -> darkColorScheme(
        primary = Color(0xFFFF7A59),
        onPrimary = Color(0xFF2D0B04),
        primaryContainer = Color(0xFF4B1C12),
        onPrimaryContainer = Color(0xFFFFB8A6),
        secondary = Color(0xFFFFD166),
        onSecondary = Color(0xFF2E2100),
        secondaryContainer = Color(0xFF47360A),
        onSecondaryContainer = Color(0xFFFFE5A0),
        tertiary = Color(0xFFFF8FAB),
        onTertiary = Color(0xFF330A18),
        tertiaryContainer = Color(0xFF4A1829),
        onTertiaryContainer = Color(0xFFFFC5D5),
        background = Color(0xFF141010),
        onBackground = Color(0xFFF6ECE9),
        surface = Color(0xFF1A1414),
        onSurface = Color(0xFFF6ECE9),
        surfaceVariant = Color(0xFF261D1C),
        onSurfaceVariant = Color(0xFFC2ADA8),
        surfaceContainerLowest = Color(0xFF0E0B0B),
        surfaceContainerLow = Color(0xFF1C1616),
        surfaceContainer = Color(0xFF231B1A),
        surfaceContainerHigh = Color(0xFF2D2322),
        surfaceContainerHighest = Color(0xFF382C2A),
        outline = Color(0xFF5A4643),
        outlineVariant = Color(0xFF3B2D2B),
        error = StatusError,
        onError = Color(0xFF2E0404)
    )
    ThemePalette.NEON_VIOLET -> darkColorScheme(
        primary = Color(0xFF9B7BFF),
        onPrimary = Color(0xFF180A42),
        primaryContainer = Color(0xFF2A1E5A),
        onPrimaryContainer = Color(0xFFD8CEFF),
        secondary = Color(0xFF2CE6C5),
        onSecondary = Color(0xFF002921),
        secondaryContainer = Color(0xFF0C3D34),
        onSecondaryContainer = Color(0xFF96F7E4),
        tertiary = Color(0xFFFF66B2),
        onTertiary = Color(0xFF38001D),
        tertiaryContainer = Color(0xFF4F1231),
        onTertiaryContainer = Color(0xFFFFC0DF),
        background = Color(0xFF0D0E1A),
        onBackground = Color(0xFFECECFF),
        surface = Color(0xFF131526),
        onSurface = Color(0xFFECECFF),
        surfaceVariant = Color(0xFF1E213A),
        onSurfaceVariant = Color(0xFFA8ADD1),
        surfaceContainerLowest = Color(0xFF080912),
        surfaceContainerLow = Color(0xFF14162A),
        surfaceContainer = Color(0xFF1A1D33),
        surfaceContainerHigh = Color(0xFF232742),
        surfaceContainerHighest = Color(0xFF2D3254),
        outline = Color(0xFF444A75),
        outlineVariant = Color(0xFF2B2F4D),
        error = StatusError,
        onError = Color(0xFF2E0404)
    )
    ThemePalette.OCEAN_WAVE -> darkColorScheme(
        primary = Color(0xFF38BDF8),
        onPrimary = Color(0xFF002133),
        primaryContainer = Color(0xFF0B354D),
        onPrimaryContainer = Color(0xFFB5E7FF),
        secondary = Color(0xFF2DD4BF),
        onSecondary = Color(0xFF002924),
        secondaryContainer = Color(0xFF0C3E38),
        onSecondaryContainer = Color(0xFF99F6E4),
        tertiary = Color(0xFF818CF8),
        onTertiary = Color(0xFF12154A),
        tertiaryContainer = Color(0xFF242861),
        onTertiaryContainer = Color(0xFFD4D8FF),
        background = Color(0xFF09131C),
        onBackground = Color(0xFFE6F2FA),
        surface = Color(0xFF0E1B26),
        onSurface = Color(0xFFE6F2FA),
        surfaceVariant = Color(0xFF162736),
        onSurfaceVariant = Color(0xFF98B5CC),
        surfaceContainerLowest = Color(0xFF060D14),
        surfaceContainerLow = Color(0xFF101F2C),
        surfaceContainer = Color(0xFF152635),
        surfaceContainerHigh = Color(0xFF1C3144),
        surfaceContainerHighest = Color(0xFF243D54),
        outline = Color(0xFF385773),
        outlineVariant = Color(0xFF223647),
        error = StatusError,
        onError = Color(0xFF2E0404)
    )
    ThemePalette.AMBER_GOLD -> darkColorScheme(
        primary = Color(0xFFFFC13B),
        onPrimary = Color(0xFF291B00),
        primaryContainer = Color(0xFF473205),
        onPrimaryContainer = Color(0xFFFFE29A),
        secondary = Color(0xFFFB7185),
        onSecondary = Color(0xFF330610),
        secondaryContainer = Color(0xFF4A1320),
        onSecondaryContainer = Color(0xFFFFCBD3),
        tertiary = Color(0xFF34D399),
        onTertiary = Color(0xFF002A1B),
        tertiaryContainer = Color(0xFF0A3D2A),
        onTertiaryContainer = Color(0xFFA7F3D0),
        background = Color(0xFF12110E),
        onBackground = Color(0xFFF5F1E6),
        surface = Color(0xFF181611),
        onSurface = Color(0xFFF5F1E6),
        surfaceVariant = Color(0xFF242018),
        onSurfaceVariant = Color(0xFFBDB39F),
        surfaceContainerLowest = Color(0xFF0C0B08),
        surfaceContainerLow = Color(0xFF1B1914),
        surfaceContainer = Color(0xFF221F18),
        surfaceContainerHigh = Color(0xFF2C281F),
        surfaceContainerHighest = Color(0xFF383226),
        outline = Color(0xFF574E3B),
        outlineVariant = Color(0xFF383225),
        error = StatusError,
        onError = Color(0xFF2E0404)
    )
}

private fun buildLightScheme(palette: ThemePalette): ColorScheme = when (palette) {
    ThemePalette.MINT_STUDIO -> lightColorScheme(
        primary = MintPrimaryDark,
        onPrimary = Color.White,
        primaryContainer = MintContainerLight,
        onPrimaryContainer = Color(0xFF003B2A),
        secondary = CoralSecondaryDark,
        onSecondary = Color.White,
        secondaryContainer = CoralContainerLight,
        onSecondaryContainer = Color(0xFF561507),
        tertiary = LavenderTertiaryDark,
        onTertiary = Color.White,
        tertiaryContainer = LavenderContainerLight,
        onTertiaryContainer = Color(0xFF201366),
        background = LightBackground,
        onBackground = LightOnSurface,
        surface = LightSurface,
        onSurface = LightOnSurface,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = LightOnSurfaceVariant,
        surfaceContainerLowest = LightSurfaceContainerLowest,
        surfaceContainerLow = LightSurfaceContainerLow,
        surfaceContainer = LightSurfaceContainer,
        surfaceContainerHigh = LightSurfaceContainerHigh,
        surfaceContainerHighest = LightSurfaceContainerHighest,
        outline = LightOutline,
        outlineVariant = LightOutlineVariant,
        error = Color(0xFFD32F2F),
        onError = Color.White
    )
    ThemePalette.SUNSET_CORAL -> lightColorScheme(
        primary = Color(0xFFC84323),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFE2DA),
        onPrimaryContainer = Color(0xFF531305),
        secondary = Color(0xFFB57A00),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFFF0C7),
        onSecondaryContainer = Color(0xFF422A00),
        tertiary = Color(0xFFB52B5A),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFDCE8),
        onTertiaryContainer = Color(0xFF4A071E),
        background = Color(0xFFFDF8F6),
        onBackground = Color(0xFF241715),
        surface = Color.White,
        onSurface = Color(0xFF241715),
        surfaceVariant = Color(0xFFF5E9E5),
        onSurfaceVariant = Color(0xFF6A534E),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFFBF5F3),
        surfaceContainer = Color(0xFFF5ECE9),
        surfaceContainerHigh = Color(0xFFEEE2DE),
        surfaceContainerHighest = Color(0xFFE6D6D1),
        outline = Color(0xFFD1BDB7),
        outlineVariant = Color(0xFFE7D6D0),
        error = Color(0xFFD32F2F),
        onError = Color.White
    )
    ThemePalette.NEON_VIOLET -> lightColorScheme(
        primary = Color(0xFF5D3FD3),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFEAE4FF),
        onPrimaryContainer = Color(0xFF211066),
        secondary = Color(0xFF007D6A),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFCFF8EF),
        onSecondaryContainer = Color(0xFF00362D),
        tertiary = Color(0xFFBE2372),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFDCF0),
        onTertiaryContainer = Color(0xFF4A0328),
        background = Color(0xFFF7F6FC),
        onBackground = Color(0xFF17162B),
        surface = Color.White,
        onSurface = Color(0xFF17162B),
        surfaceVariant = Color(0xFFECEAF6),
        onSurfaceVariant = Color(0xFF575678),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF6F5FC),
        surfaceContainer = Color(0xFFEFEDF8),
        surfaceContainerHigh = Color(0xFFE6E3F4),
        surfaceContainerHighest = Color(0xFFDCD8ED),
        outline = Color(0xFFC4BFE0),
        outlineVariant = Color(0xFFDDDAEE),
        error = Color(0xFFD32F2F),
        onError = Color.White
    )
    ThemePalette.OCEAN_WAVE -> lightColorScheme(
        primary = Color(0xFF026AA2),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD2F0FF),
        onPrimaryContainer = Color(0xFF00334F),
        secondary = Color(0xFF0F766E),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFCCFBF1),
        onSecondaryContainer = Color(0xFF042F2E),
        tertiary = Color(0xFF4338CA),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFE0E7FF),
        onTertiaryContainer = Color(0xFF1E1B4B),
        background = Color(0xFFF4F9FC),
        onBackground = Color(0xFF0D2030),
        surface = Color.White,
        onSurface = Color(0xFF0D2030),
        surfaceVariant = Color(0xFFE4EFF6),
        onSurfaceVariant = Color(0xFF4B6478),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF2F8FB),
        surfaceContainer = Color(0xFFEAF3F8),
        surfaceContainerHigh = Color(0xFFE0ECF3),
        surfaceContainerHighest = Color(0xFFD4E4EE),
        outline = Color(0xFFB7CCDA),
        outlineVariant = Color(0xFFD6E4EE),
        error = Color(0xFFD32F2F),
        onError = Color.White
    )
    ThemePalette.AMBER_GOLD -> lightColorScheme(
        primary = Color(0xFF9F6A00),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFEDC2),
        onPrimaryContainer = Color(0xFF3E2600),
        secondary = Color(0xFFBE123C),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFFE4E6),
        onSecondaryContainer = Color(0xFF4C0519),
        tertiary = Color(0xFF047857),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFD1FAE5),
        onTertiaryContainer = Color(0xFF064E3B),
        background = Color(0xFFFBF9F3),
        onBackground = Color(0xFF211C12),
        surface = Color.White,
        onSurface = Color(0xFF211C12),
        surfaceVariant = Color(0xFFF2ECE0),
        onSurfaceVariant = Color(0xFF665E4D),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF9F6EE),
        surfaceContainer = Color(0xFFF2EDE2),
        surfaceContainerHigh = Color(0xFFE9E2D4),
        surfaceContainerHighest = Color(0xFFE0D7C5),
        outline = Color(0xFFC9BEA8),
        outlineVariant = Color(0xFFE3DAC6),
        error = Color(0xFFD32F2F),
        onError = Color.White
    )
}

@Composable
fun VoiceStickerStudioTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    themePalette: ThemePalette = ThemePalette.MINT_STUDIO,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val colorScheme = if (darkTheme) buildDarkScheme(themePalette) else buildLightScheme(themePalette)
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
