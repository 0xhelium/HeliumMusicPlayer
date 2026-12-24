package com.helium.musicplayer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.helium.musicplayer.core.model.AppColorTheme
import com.helium.musicplayer.core.model.ThemeMode
import com.moriafly.salt.ui.SaltConfigs
import com.moriafly.salt.ui.SaltDynamicColors
import com.moriafly.salt.ui.SaltShapes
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

    // Memoize SaltTheme providers to prevent staticCompositionLocalOf recomposition churn.
    val saltConfigs = remember(isDark) {
        SaltConfigs.default(isDarkTheme = isDark)
    }

    // Crisp, architectural subtle corners across all Salt UI cards and buttons.
    val saltShapes = remember {
        SaltShapes(
            small = RoundedCornerShape(4.dp),
            medium = RoundedCornerShape(8.dp),
            large = RoundedCornerShape(10.dp)
        )
    }

    val dynamicColors = remember(themeMode, colorTheme) {
        val lightAccent = Color(colorTheme.lightAccentHex)
        val darkAccent = Color(colorTheme.darkAccentHex)

        val lightColors = if (colorTheme == AppColorTheme.WARM_SAND_OLIVE) {
            lightSaltColors(
                highlight = lightAccent,
                background = Color(0xFFF5F2EA),
                subBackground = Color(0xFFFFFFFF),
                stroke = Color(0xFFE5DFD0)
            )
        } else {
            lightSaltColors(highlight = lightAccent)
        }

        val darkColors = when {
            themeMode == ThemeMode.AMOLED -> darkSaltColors(
                highlight = darkAccent,
                background = Color(0xFF000000),
                subBackground = Color(0xFF101014)
            )

            colorTheme == AppColorTheme.WARM_SAND_OLIVE -> darkSaltColors(
                highlight = darkAccent,
                background = Color(0xFF171612),
                subBackground = Color(0xFF22201A),
                stroke = Color(0xFF333027)
            )

            else -> darkSaltColors(highlight = darkAccent)
        }

        SaltDynamicColors(
            light = lightColors,
            dark = darkColors
        )
    }

    SaltTheme(
        configs = saltConfigs,
        dynamicColors = dynamicColors,
        shapes = saltShapes,
        content = content
    )
}
