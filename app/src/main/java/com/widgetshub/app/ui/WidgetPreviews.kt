package com.widgetshub.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.widget.RemoteViews
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetThemeStyle
import com.widgetshub.app.widgets.boost.BoostRenderer
import com.widgetshub.app.widgets.clock.ClockWidgetProvider
import com.widgetshub.app.widgets.focus.FocusTimerController
import com.widgetshub.app.widgets.focus.FocusTimerRenderer
import com.widgetshub.app.widgets.mclock.mclockFace
import com.widgetshub.app.widgets.mclock.mclockOn
import com.widgetshub.app.widgets.ringer.RingerModeController
import com.widgetshub.app.widgets.ringer.RingerModePillRenderer
import com.widgetshub.app.widgets.toggles.QuickTogglesController
import com.widgetshub.app.widgets.toggles.QuickTogglesRenderer
import com.widgetshub.app.widgets.vitals.VitalsRenderer
import com.widgetshub.app.widgets.weather.WeatherData
import com.widgetshub.app.widgets.weather.WeatherPillRenderer
import com.widgetshub.app.widgets.weather.WeatherSquareRenderer

/** Live previews for the gallery, drawn by the very same renderers the widgets use. */
object WidgetPreviews {

    sealed interface Preview {
        class Image(val bitmap: Bitmap) : Preview
        class Views(val views: RemoteViews) : Preview
    }

    /** Runs off the main thread. Returns null if a renderer fails (the card shows its icon). */
    fun render(
        context: Context,
        family: WidgetFamily,
        style: WidgetThemeStyle?,
        w: Float = family.previewWidthDp,
        h: Float = family.previewHeightDp,
    ): Preview? = runCatching {
        val s = style ?: WidgetThemeStyle.COLOR
        val weather = WeatherData.fromPrefs(context).takeIf { it.hasData }
            ?: WeatherData.sample(WidgetPrefs.isWeatherFahrenheit(context))
        when (family.id) {
            FamilyId.CLOCK -> Preview.Views(ClockWidgetProvider.renderForBox(context, -1, w, h, null))
            FamilyId.ANALOG -> Preview.Views(mclockFace(context, w, h) { mclockOn(context, -1, it) })
            FamilyId.WEATHER -> Preview.Image(
                WeatherPillRenderer.render(context, s, -1, w, h, data = weather, maxDimPx = 720),
            )
            FamilyId.FORECAST -> Preview.Image(
                WeatherSquareRenderer.render(context, s, -1, w, h, data = weather, maxDimPx = 900),
            )
            FamilyId.RINGER -> Preview.Image(
                RingerModePillRenderer.render(
                    context, s, -1, RingerModeController.getCurrentIndex(context), w, h, maxDimPx = 720,
                ).bitmap,
            )
            FamilyId.TOGGLES -> Preview.Image(
                QuickTogglesRenderer.render(
                    context, s, -1, QuickTogglesController.readState(context), w, h, maxDimPx = 720,
                ).bitmap,
            )
            FamilyId.FOCUS -> Preview.Image(
                FocusTimerRenderer.render(context, s, -1, FocusTimerController.readState(context), w, h, maxDimPx = 720, drawLiveDigits = true).bitmap,
            )
            FamilyId.VITALS -> Preview.Image(VitalsRenderer.render(context, s, -1, w, h, maxDimPx = 720))
            FamilyId.BOOST -> Preview.Image(BoostRenderer.render(context, s, -1, w, h, maxDimPx = 720))
        }
    }.getOrNull()
}
