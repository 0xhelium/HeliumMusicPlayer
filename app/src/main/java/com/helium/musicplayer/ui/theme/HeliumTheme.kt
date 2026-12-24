package com.helium.musicplayer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.helium.musicplayer.core.model.AppColorTheme
import com.helium.musicplayer.core.model.ThemeMode
import com.moriafly.salt.ui.SaltConfigs
import com.moriafly.salt.ui.SaltDynamicColors
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.darkSaltColors
import com.moriafly.salt.ui.lightSaltColors

@Composable
fun HeliumTheme(
    themeMode: ThemeMode,
    colorTheme: AppColorTheme,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }

    // Memoize SaltConfigs & SaltDynamicColors because SaltTheme stores them in staticCompositionLocalOf
    // using reference equality. Recreating them on every recomposition tears down the entire UI tree.
    val saltConfigs = remember(isDark) {
        SaltConfigs.default(isDarkTheme = isDark)
    }

    val dynamicColors = remember(themeMode, colorTheme) {
        val lightAccent = Color(colorTheme.lightAccentHex)
        val darkAccent = Color(colorTheme.darkAccentHex)
        val lightColors = lightSaltColors(highlight = lightAccent)
        val darkColors = if (themeMode == ThemeMode.AMOLED) {
            darkSaltColors(
                highlight = darkAccent,
                background = Color(0xFF000000),
                subBackground = Color(0xFF101014)
            )
        } else {
            darkSaltColors(highlight = darkAccent)
        }
        SaltDynamicColors(
            light = lightColors,
            dark = darkColors
        )
    }

    SaltTheme(
        configs = saltConfigs,
        dynamicColors = dynamicColors,
        content = content
    )
}
