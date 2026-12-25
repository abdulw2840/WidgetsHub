package com.widgetshub.app.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import com.widgetshub.app.R
import com.widgetshub.app.widgets.WidgetThemeStyle
import com.widgetshub.app.widgets.boost.BoostConfigActivity
import com.widgetshub.app.widgets.boost.BoostLiquidGlassWidgetProvider
import com.widgetshub.app.widgets.boost.BoostMaterialYouWidgetProvider
import com.widgetshub.app.widgets.boost.BoostMonochromeWidgetProvider
import com.widgetshub.app.widgets.boost.BoostWidgetProvider
import com.widgetshub.app.widgets.clock.ClockConfigActivity
import com.widgetshub.app.widgets.clock.ClockWidgetProvider
import com.widgetshub.app.widgets.focus.FocusConfigActivity
import com.widgetshub.app.widgets.focus.FocusTimerLiquidGlassWidgetProvider
import com.widgetshub.app.widgets.focus.FocusTimerMaterialYouWidgetProvider
import com.widgetshub.app.widgets.focus.FocusTimerMonochromeWidgetProvider
import com.widgetshub.app.widgets.focus.FocusTimerWidgetProvider
import com.widgetshub.app.widgets.mclock.AnalogMClockProvider
import com.widgetshub.app.widgets.ringer.RingerModeConfigActivity
import com.widgetshub.app.widgets.ringer.RingerModeLiquidGlassWidgetProvider
import com.widgetshub.app.widgets.ringer.RingerModeMaterialYouWidgetProvider
import com.widgetshub.app.widgets.ringer.RingerModeMonochromeWidgetProvider
import com.widgetshub.app.widgets.ringer.RingerModeWidgetProvider
import com.widgetshub.app.widgets.toggles.QuickTogglesConfigActivity
import com.widgetshub.app.widgets.toggles.QuickTogglesLiquidGlassWidgetProvider
import com.widgetshub.app.widgets.toggles.QuickTogglesMaterialYouWidgetProvider
import com.widgetshub.app.widgets.toggles.QuickTogglesMonochromeWidgetProvider
import com.widgetshub.app.widgets.toggles.QuickTogglesWidgetProvider
import com.widgetshub.app.widgets.vitals.VitalsConfigActivity
import com.widgetshub.app.widgets.vitals.VitalsLiquidGlassWidgetProvider
import com.widgetshub.app.widgets.vitals.VitalsMaterialYouWidgetProvider
import com.widgetshub.app.widgets.vitals.VitalsMonochromeWidgetProvider
import com.widgetshub.app.widgets.vitals.VitalsWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherConfigActivity
import com.widgetshub.app.widgets.weather.WeatherPillLiquidGlassWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherPillMaterialYouWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherPillMonochromeWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherPillWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherSquareLiquidGlassWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherSquareMaterialYouWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherSquareMonochromeWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherSquareWidgetProvider

/** Widget levels shown in the app, from simplest to most powerful. */
enum class WidgetLevel(val titleRes: Int, val blurbRes: Int) {
    BASIC(R.string.level_basic, R.string.level_basic_blurb),
    INTERMEDIATE(R.string.level_intermediate, R.string.level_intermediate_blurb),
    ADVANCED(R.string.level_advanced, R.string.level_advanced_blurb),
}

/** One look of a widget family and the provider that draws it. */
data class WidgetVariant(
    val style: WidgetThemeStyle?,
    val provider: Class<out AppWidgetProvider>,
)

enum class FamilyId { CLOCK, ANALOG, WEATHER, RINGER, TOGGLES, FOCUS, FORECAST, VITALS, BOOST }

data class WidgetFamily(
    val id: FamilyId,
    val level: WidgetLevel,
    val titleRes: Int,
    val blurbRes: Int,
    val sizeRes: Int,
    val iconRes: Int,
    val variants: List<WidgetVariant>,
    val settings: Class<out Activity>?,
    val previewWidthDp: Float,
    val previewHeightDp: Float,
    val rootBoosted: Boolean = false,
) {
    fun placedCount(context: Context): Int {
        val mgr = AppWidgetManager.getInstance(context) ?: return 0
        return variants.sumOf { runCatching { mgr.getAppWidgetIds(ComponentName(context, it.provider)).size }.getOrDefault(0) }
    }
}

object WidgetCatalog {

    /** Short labels for the style picker, in [WidgetThemeStyle] order. */
    val STYLE_LABELS = mapOf(
        WidgetThemeStyle.COLOR to R.string.style_classic,
        WidgetThemeStyle.MONOCHROME to R.string.style_mono,
        WidgetThemeStyle.MATERIAL_YOU to R.string.style_you,
        WidgetThemeStyle.LIQUID_GLASS to R.string.style_glass,
    )

    private fun four(
        color: Class<out AppWidgetProvider>,
        mono: Class<out AppWidgetProvider>,
        you: Class<out AppWidgetProvider>,
        glass: Class<out AppWidgetProvider>,
    ) = listOf(
        WidgetVariant(WidgetThemeStyle.MATERIAL_YOU, you),
        WidgetVariant(WidgetThemeStyle.COLOR, color),
        WidgetVariant(WidgetThemeStyle.MONOCHROME, mono),
        WidgetVariant(WidgetThemeStyle.LIQUID_GLASS, glass),
    )

    val families: List<WidgetFamily> = listOf(
        // Basic
        WidgetFamily(
            FamilyId.CLOCK, WidgetLevel.BASIC, R.string.clock_widget_label, R.string.cat_clock_blurb,
            R.string.size_clock, R.drawable.ic_ui_clock,
            listOf(WidgetVariant(null, ClockWidgetProvider::class.java)),
            ClockConfigActivity::class.java, 300f, 120f,
        ),
        WidgetFamily(
            FamilyId.ANALOG, WidgetLevel.BASIC, R.string.analog_clock_label, R.string.cat_analog_blurb,
            R.string.size_2x2, R.drawable.ic_ui_clock,
            listOf(WidgetVariant(WidgetThemeStyle.MATERIAL_YOU, AnalogMClockProvider::class.java)),
            null, 150f, 150f,
        ),
        WidgetFamily(
            FamilyId.WEATHER, WidgetLevel.BASIC, R.string.weather_widget_label, R.string.cat_weather_blurb,
            R.string.size_2x1, R.drawable.ic_weather_partly_cloudy,
            four(
                WeatherPillWidgetProvider::class.java,
                WeatherPillMonochromeWidgetProvider::class.java,
                WeatherPillMaterialYouWidgetProvider::class.java,
                WeatherPillLiquidGlassWidgetProvider::class.java,
            ),
            WeatherConfigActivity::class.java, 190f, 64f,
        ),
        WidgetFamily(
            FamilyId.RINGER, WidgetLevel.BASIC, R.string.ringer_mode_widget_label, R.string.cat_ringer_blurb,
            R.string.size_2x1, R.drawable.ic_ringer_vibrate,
            four(
                RingerModeWidgetProvider::class.java,
                RingerModeMonochromeWidgetProvider::class.java,
                RingerModeMaterialYouWidgetProvider::class.java,
                RingerModeLiquidGlassWidgetProvider::class.java,
            ),
            RingerModeConfigActivity::class.java, 190f, 64f, rootBoosted = true,
        ),
        // Intermediate
        WidgetFamily(
            FamilyId.TOGGLES, WidgetLevel.INTERMEDIATE, R.string.toggles_widget_label, R.string.cat_toggles_blurb,
            R.string.size_toggles, R.drawable.ic_toggles_torch,
            four(
                QuickTogglesWidgetProvider::class.java,
                QuickTogglesMonochromeWidgetProvider::class.java,
                QuickTogglesMaterialYouWidgetProvider::class.java,
                QuickTogglesLiquidGlassWidgetProvider::class.java,
            ),
            QuickTogglesConfigActivity::class.java, 220f, 64f, rootBoosted = true,
        ),
        WidgetFamily(
            FamilyId.FOCUS, WidgetLevel.INTERMEDIATE, R.string.focus_widget_label, R.string.cat_focus_blurb,
            R.string.size_focus, R.drawable.ic_focus_play,
            four(
                FocusTimerWidgetProvider::class.java,
                FocusTimerMonochromeWidgetProvider::class.java,
                FocusTimerMaterialYouWidgetProvider::class.java,
                FocusTimerLiquidGlassWidgetProvider::class.java,
            ),
            FocusConfigActivity::class.java, 176f, 176f,
        ),
        WidgetFamily(
            FamilyId.FORECAST, WidgetLevel.INTERMEDIATE, R.string.weather_square_widget_label, R.string.cat_forecast_blurb,
            R.string.size_forecast, R.drawable.ic_weather_sun,
            four(
                WeatherSquareWidgetProvider::class.java,
                WeatherSquareMonochromeWidgetProvider::class.java,
                WeatherSquareMaterialYouWidgetProvider::class.java,
                WeatherSquareLiquidGlassWidgetProvider::class.java,
            ),
            WeatherConfigActivity::class.java, 320f, 176f,
        ),
        // Advanced
        WidgetFamily(
            FamilyId.VITALS, WidgetLevel.ADVANCED, R.string.vitals_widget_label, R.string.cat_vitals_blurb,
            R.string.size_vitals, R.drawable.ic_vitals_pulse,
            four(
                VitalsWidgetProvider::class.java,
                VitalsMonochromeWidgetProvider::class.java,
                VitalsMaterialYouWidgetProvider::class.java,
                VitalsLiquidGlassWidgetProvider::class.java,
            ),
            VitalsConfigActivity::class.java, 176f, 176f, rootBoosted = true,
        ),
        WidgetFamily(
            FamilyId.BOOST, WidgetLevel.ADVANCED, R.string.boost_widget_label, R.string.cat_boost_blurb,
            R.string.size_boost, R.drawable.ic_boost_bolt,
            four(
                BoostWidgetProvider::class.java,
                BoostMonochromeWidgetProvider::class.java,
                BoostMaterialYouWidgetProvider::class.java,
                BoostLiquidGlassWidgetProvider::class.java,
            ),
            BoostConfigActivity::class.java, 176f, 176f, rootBoosted = true,
        ),
    )

    fun totalPlaced(context: Context): Int = families.sumOf { it.placedCount(context) }
}
