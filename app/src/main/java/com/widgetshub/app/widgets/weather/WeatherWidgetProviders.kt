package com.widgetshub.app.widgets.weather

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.animation.OvershootInterpolator
import android.widget.RemoteViews
import android.widget.Toast
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.sync.WidgetSyncJobService
import com.widgetshub.app.widgets.WidgetAnimators
import com.widgetshub.app.widgets.WidgetHaptics
import com.widgetshub.app.widgets.WidgetRenderExecutor
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Base AppWidgetProvider for the 6 Weather Pill & Square Forecast widget variants. */
abstract class BaseWeatherWidgetProvider(
    private val isSquare: Boolean,
    private val themeStyle: WidgetThemeStyle,
) : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetSyncJobService.syncWeatherSchedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetSyncJobService.syncWeatherSchedule(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetPrefs.clearWidgetIds(context, appWidgetIds)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        WidgetSyncJobService.syncWeatherSchedule(context)
        appWidgetIds.forEach { id ->
            val options = appWidgetManager.getAppWidgetOptions(id)
            appWidgetManager.updateAppWidget(
                id,
                WeatherWidgetUpdater.buildRemoteViews(context, id, isSquare, themeStyle, options),
            )
        }
        val pendingResult = goAsync()
        scope.launch {
            try {
                WeatherWidgetUpdater.refreshAll(context.applicationContext, forceFetch = false)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        appWidgetManager.updateAppWidget(
            appWidgetId,
            WeatherWidgetUpdater.buildRemoteViews(context, appWidgetId, isSquare, themeStyle, newOptions),
        )
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}

object WeatherWidgetUpdater {
    const val ACTION_REFRESH_WEATHER = "com.widgetshub.app.action.REFRESH_WEATHER_WIDGET"

    private data class ProviderSpec(
        val cls: Class<out AppWidgetProvider>,
        val isSquare: Boolean,
        val themeStyle: WidgetThemeStyle,
    )

    private val ALL_PROVIDERS = listOf(
        ProviderSpec(WeatherPillWidgetProvider::class.java, isSquare = false, WidgetThemeStyle.COLOR),
        ProviderSpec(WeatherPillMonochromeWidgetProvider::class.java, isSquare = false, WidgetThemeStyle.MONOCHROME),
        ProviderSpec(WeatherPillMaterialYouWidgetProvider::class.java, isSquare = false, WidgetThemeStyle.MATERIAL_YOU),
        ProviderSpec(WeatherPillLiquidGlassWidgetProvider::class.java, isSquare = false, WidgetThemeStyle.LIQUID_GLASS),
        ProviderSpec(WeatherSquareWidgetProvider::class.java, isSquare = true, WidgetThemeStyle.COLOR),
        ProviderSpec(WeatherSquareMonochromeWidgetProvider::class.java, isSquare = true, WidgetThemeStyle.MONOCHROME),
        ProviderSpec(WeatherSquareMaterialYouWidgetProvider::class.java, isSquare = true, WidgetThemeStyle.MATERIAL_YOU),
        ProviderSpec(WeatherSquareLiquidGlassWidgetProvider::class.java, isSquare = true, WidgetThemeStyle.LIQUID_GLASS),
    )

    private val refreshingFlag = AtomicBoolean(false)
    private val settleOvershoot = OvershootInterpolator(1.1f)

    fun hasAnyActiveWidgets(context: Context): Boolean {
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app) ?: return false
        return ALL_PROVIDERS.any { spec ->
            manager.getAppWidgetIds(ComponentName(app, spec.cls)).isNotEmpty()
        }
    }

    suspend fun refreshAll(
        context: Context,
        forceFetch: Boolean,
        showToastFeedback: Boolean = false,
    ) {
        val app = context.applicationContext
        val city = WidgetPrefs.getWeatherCity(app)
        WidgetRenderExecutor.runRender {
            renderAllCached(app, isRefreshing = false)
        }
        if (city.isEmpty()) return

        val interval = WidgetPrefs.getWeatherRefreshMinutes(app)
        val cachedTemp = WidgetPrefs.getCachedTemp(app)
        if (!forceFetch && interval <= 0 && cachedTemp.isNotEmpty()) return

        if (!refreshingFlag.compareAndSet(false, true)) return

        var success = false
        try {
            val useFahrenheit = WidgetPrefs.isWeatherFahrenheit(app)
            val result = coroutineScope {
                val fetchDeferred = async(Dispatchers.IO) {
                    withTimeoutOrNull(9000L) {
                        OpenMeteoClient.fetchWeather(city, useFahrenheit)
                    }
                }

                if (showToastFeedback) {
                    WidgetAnimators.animateWhileDeferred(
                        deferred = fetchDeferred,
                        maxWaitMs = 9000L,
                        minVisualMs = 300L,
                        frameIntervalMs = 42L,
                    ) { elapsedMs, step ->
                        val angle = ((elapsedMs * 0.55f) % 360f)
                        val animPhase = ((elapsedMs % 480L) / 480f)
                        val scale = if (step == 0) 0.962f else 1f
                        WidgetRenderExecutor.runRender {
                            renderAllCached(
                                context = app,
                                isRefreshing = true,
                                animT = animPhase,
                                refreshAngle = angle,
                                pressScale = scale,
                                maxDimPx = 680,
                            )
                        }
                    }
                } else {
                    WidgetRenderExecutor.runRender {
                        renderAllCached(app, isRefreshing = true)
                    }
                }

                fetchDeferred.await()
            }

            if (result != null) {
                WidgetPrefs.saveCachedWeather(
                    context = app,
                    temp = result.tempText,
                    condition = result.conditionLabel,
                    resolvedCity = result.resolvedCity,
                    code = result.code,
                    isDay = result.isDay,
                    highTemp = result.highTemp,
                    lowTemp = result.lowTemp,
                    feelsLike = result.feelsLike,
                    humidity = result.humidity,
                    forecastEncoded = result.forecastEncoded,
                )
                success = true
            }
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            refreshingFlag.set(false)
        }

        if (showToastFeedback && success) {
            WidgetHaptics.complete(app)
            WidgetAnimators.animateTimeline(
                durationMs = 300L,
                frameIntervalMs = 38L,
                interpolator = settleOvershoot,
            ) { rawT, _ ->
                WidgetRenderExecutor.runRender {
                    renderAllCached(
                        context = app,
                        isRefreshing = false,
                        animT = rawT,
                        refreshAngle = 0f,
                        pressScale = 1f,
                        maxDimPx = if (rawT < 1f) 680 else 960,
                    )
                }
            }
        } else {
            WidgetRenderExecutor.runRender {
                renderAllCached(app, isRefreshing = false)
            }
        }

        if (showToastFeedback) {
            Toast.makeText(
                app,
                if (success) R.string.weather_widget_updated else R.string.weather_widget_refresh_failed,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun renderAllCached(
        context: Context,
        isRefreshing: Boolean = false,
        animT: Float = 1f,
        refreshAngle: Float = 0f,
        pressScale: Float = 1f,
        maxDimPx: Int = 960,
    ) {
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app) ?: return
        ALL_PROVIDERS.forEach { spec ->
            val ids = manager.getAppWidgetIds(ComponentName(app, spec.cls))
            ids.forEach { id ->
                val options = manager.getAppWidgetOptions(id)
                manager.updateAppWidget(
                    id,
                    buildRemoteViews(
                        context = app,
                        widgetId = id,
                        isSquare = spec.isSquare,
                        themeStyle = spec.themeStyle,
                        options = options,
                        isRefreshing = isRefreshing,
                        animT = animT,
                        refreshAngle = refreshAngle,
                        pressScale = pressScale,
                        maxDimPx = maxDimPx,
                    ),
                )
            }
        }
    }

    fun buildRemoteViews(
        context: Context,
        widgetId: Int,
        isSquare: Boolean,
        themeStyle: WidgetThemeStyle,
        options: Bundle?,
        isRefreshing: Boolean = false,
        animT: Float = 1f,
        refreshAngle: Float = 0f,
        pressScale: Float = 1f,
        maxDimPx: Int = 960,
    ): RemoteViews {
        val citySet = WidgetPrefs.getWeatherCity(context).isNotEmpty()
        val (boxW, boxH) = WidgetSizeUtils.resolveBoxDp(
            context = context,
            options = options,
            defaultWidthDp = if (isSquare) 168f else 156f,
            defaultHeightDp = if (isSquare) 168f else 58f,
        )

        val configPi = PendingIntent.getActivity(
            context,
            widgetId + 700,
            Intent(context, WeatherConfigActivity::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val refreshPi = PendingIntent.getBroadcast(
            context,
            widgetId + 800,
            Intent(context, WeatherActionReceiver::class.java).apply {
                action = ACTION_REFRESH_WEATHER
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return if (isSquare) {
            val bitmap = WeatherSquareRenderer.render(
                context = context,
                themeStyle = themeStyle,
                widgetId = widgetId,
                boxWidthDp = boxW,
                boxHeightDp = boxH,
                isRefreshing = isRefreshing,
                animT = animT,
                refreshAngle = refreshAngle,
                pressScale = pressScale,
                maxDimPx = maxDimPx,
            )
            RemoteViews(context.packageName, R.layout.weather_square_canvas_widget).apply {
                setImageViewBitmap(R.id.weather_canvas_image, bitmap)
                setOnClickPendingIntent(R.id.btn_weather_city, configPi)
                val bodyPi = if (citySet) refreshPi else configPi
                setOnClickPendingIntent(R.id.btn_weather_refresh_top, bodyPi)
                setOnClickPendingIntent(R.id.btn_weather_body, bodyPi)
            }
        } else {
            val bitmap = WeatherPillRenderer.render(
                context = context,
                themeStyle = themeStyle,
                widgetId = widgetId,
                boxWidthDp = boxW,
                boxHeightDp = boxH,
                isRefreshing = isRefreshing,
                animT = animT,
                refreshSweep = refreshAngle,
                pressScale = pressScale,
                maxDimPx = maxDimPx,
            )
            RemoteViews(context.packageName, R.layout.weather_pill_canvas_widget).apply {
                setImageViewBitmap(R.id.weather_canvas_image, bitmap)
                setOnClickPendingIntent(R.id.weather_canvas_root, if (citySet) refreshPi else configPi)
            }
        }
    }
}

class WeatherPillWidgetProvider :
    BaseWeatherWidgetProvider(isSquare = false, themeStyle = WidgetThemeStyle.COLOR)

class WeatherPillMonochromeWidgetProvider :
    BaseWeatherWidgetProvider(isSquare = false, themeStyle = WidgetThemeStyle.MONOCHROME)

class WeatherPillMaterialYouWidgetProvider :
    BaseWeatherWidgetProvider(isSquare = false, themeStyle = WidgetThemeStyle.MATERIAL_YOU)

class WeatherPillLiquidGlassWidgetProvider :
    BaseWeatherWidgetProvider(isSquare = false, themeStyle = WidgetThemeStyle.LIQUID_GLASS)

class WeatherSquareWidgetProvider :
    BaseWeatherWidgetProvider(isSquare = true, themeStyle = WidgetThemeStyle.COLOR)

class WeatherSquareMonochromeWidgetProvider :
    BaseWeatherWidgetProvider(isSquare = true, themeStyle = WidgetThemeStyle.MONOCHROME)

class WeatherSquareMaterialYouWidgetProvider :
    BaseWeatherWidgetProvider(isSquare = true, themeStyle = WidgetThemeStyle.MATERIAL_YOU)

class WeatherSquareLiquidGlassWidgetProvider :
    BaseWeatherWidgetProvider(isSquare = true, themeStyle = WidgetThemeStyle.LIQUID_GLASS)
