package com.widgetshub.app.widgets

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.widgetshub.app.prefs.WidgetPrefs

/** Visual theme variants across custom widgets (Color, Monochrome, Material You, Liquid Glass). */
enum class WidgetThemeStyle {
    COLOR,
    MONOCHROME,
    MATERIAL_YOU,
    LIQUID_GLASS,
}

/**
 * Resolved dynamic Material You palette (system Monet tokens on API 31+, Material defaults on 26-30),
 * including full triadic accent containers (primaryContainer, secondaryContainer, tertiaryContainer)
 * and tonal surface containers for pure Material 3 / Expressive widget styling.
 */
data class WidgetMaterialYouPalette(
    val surface: Int,
    val surfaceContainer: Int,
    val surfaceVariant: Int,
    val cardElevated: Int,
    val outline: Int,
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondary: Int,
    val onSecondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiary: Int,
    val onTertiary: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
) {
    companion object {
        fun isNightMode(context: Context): Boolean {
            return when (WidgetPrefs.getRingerTheme(context)) {
                WidgetPrefs.THEME_LIGHT -> false
                WidgetPrefs.THEME_DARK -> true
                else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
            }
        }

        fun resolve(context: Context, isDark: Boolean = isNightMode(context)): WidgetMaterialYouPalette {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                fun c(resId: Int) = ContextCompat.getColor(context, resId)
                return if (isDark) {
                    val surf = c(android.R.color.system_neutral1_900)
                    val pCont = c(android.R.color.system_accent1_700)
                    WidgetMaterialYouPalette(
                        surface = surf,
                        surfaceContainer = ColorUtils.blendARGB(surf, pCont, 0.14f),
                        surfaceVariant = c(android.R.color.system_neutral2_800),
                        cardElevated = c(android.R.color.system_neutral2_700),
                        outline = c(android.R.color.system_neutral2_600),
                        primary = c(android.R.color.system_accent1_200),
                        onPrimary = c(android.R.color.system_accent1_900),
                        primaryContainer = pCont,
                        onPrimaryContainer = c(android.R.color.system_accent1_100),
                        secondary = c(android.R.color.system_accent2_200),
                        onSecondary = c(android.R.color.system_accent2_900),
                        secondaryContainer = c(android.R.color.system_accent2_700),
                        onSecondaryContainer = c(android.R.color.system_accent2_100),
                        tertiary = c(android.R.color.system_accent3_200),
                        onTertiary = c(android.R.color.system_accent3_900),
                        tertiaryContainer = c(android.R.color.system_accent3_700),
                        onTertiaryContainer = c(android.R.color.system_accent3_100),
                        onSurface = c(android.R.color.system_neutral1_50),
                        onSurfaceVariant = c(android.R.color.system_neutral2_200),
                    )
                } else {
                    val surf = c(android.R.color.system_neutral1_50)
                    val pCont = c(android.R.color.system_accent1_100)
                    WidgetMaterialYouPalette(
                        surface = surf,
                        surfaceContainer = ColorUtils.blendARGB(surf, pCont, 0.18f),
                        surfaceVariant = c(android.R.color.system_neutral2_100),
                        cardElevated = c(android.R.color.system_neutral2_50),
                        outline = c(android.R.color.system_neutral2_200),
                        primary = c(android.R.color.system_accent1_600),
                        onPrimary = c(android.R.color.system_neutral1_0),
                        primaryContainer = pCont,
                        onPrimaryContainer = c(android.R.color.system_accent1_900),
                        secondary = c(android.R.color.system_accent2_600),
                        onSecondary = c(android.R.color.system_neutral1_0),
                        secondaryContainer = c(android.R.color.system_accent2_100),
                        onSecondaryContainer = c(android.R.color.system_accent2_900),
                        tertiary = c(android.R.color.system_accent3_600),
                        onTertiary = c(android.R.color.system_neutral1_0),
                        tertiaryContainer = c(android.R.color.system_accent3_100),
                        onTertiaryContainer = c(android.R.color.system_accent3_900),
                        onSurface = c(android.R.color.system_neutral1_900),
                        onSurfaceVariant = c(android.R.color.system_neutral2_700),
                    )
                }
            }

            return if (isDark) {
                WidgetMaterialYouPalette(
                    surface = 0xFF1A1C1E.toInt(),
                    surfaceContainer = 0xFF1F241D.toInt(),
                    surfaceVariant = 0xFF2C2F34.toInt(),
                    cardElevated = 0xFF3A3E44.toInt(),
                    outline = 0xFF5D6169.toInt(),
                    primary = 0xFF9CD67D.toInt(),
                    onPrimary = 0xFF123800.toInt(),
                    primaryContainer = 0xFF205107.toInt(),
                    onPrimaryContainer = 0xFFB8F397.toInt(),
                    secondary = 0xFFBCCBB0.toInt(),
                    onSecondary = 0xFF273420.toInt(),
                    secondaryContainer = 0xFF3E4A36.toInt(),
                    onSecondaryContainer = 0xFFD9E7CB.toInt(),
                    tertiary = 0xFFA0CFD0.toInt(),
                    onTertiary = 0xFF003738.toInt(),
                    tertiaryContainer = 0xFF1E4E4E.toInt(),
                    onTertiaryContainer = 0xFFBBEBEC.toInt(),
                    onSurface = 0xFFE3E2E6.toInt(),
                    onSurfaceVariant = 0xFFC4C6D0.toInt(),
                )
            } else {
                WidgetMaterialYouPalette(
                    surface = 0xFFF3F3F5.toInt(),
                    surfaceContainer = 0xFFEEF3E8.toInt(),
                    surfaceVariant = 0xFFE5E6EA.toInt(),
                    cardElevated = 0xFFF7F7FA.toInt(),
                    outline = 0xFFC4C6D0.toInt(),
                    primary = 0xFF386A20.toInt(),
                    onPrimary = 0xFFFFFFFF.toInt(),
                    primaryContainer = 0xFFB8F397.toInt(),
                    onPrimaryContainer = 0xFF072100.toInt(),
                    secondary = 0xFF55624C.toInt(),
                    onSecondary = 0xFFFFFFFF.toInt(),
                    secondaryContainer = 0xFFD9E7CB.toInt(),
                    onSecondaryContainer = 0xFF131F0D.toInt(),
                    tertiary = 0xFF386666.toInt(),
                    onTertiary = 0xFFFFFFFF.toInt(),
                    tertiaryContainer = 0xFFBBEBEC.toInt(),
                    onTertiaryContainer = 0xFF002020.toInt(),
                    onSurface = 0xFF1A1C1E.toInt(),
                    onSurfaceVariant = 0xFF43474E.toInt(),
                )
            }
        }
    }
}
