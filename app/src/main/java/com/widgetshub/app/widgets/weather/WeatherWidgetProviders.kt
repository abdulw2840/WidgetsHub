package com.widgetshub.app.widgets.weather

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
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
                WeatherWidgetUpdater.buildResponsiveViews(context, id, isSquare, themeStyle, options),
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
            WeatherWidgetUpdater.buildResponsiveViews(context, appWidgetId, isSquare, themeStyle, newOptions),
        )
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}

object WeatherWidgetUpdater {
    const val ACTION_REFRESH_WEATHER = "com.widgetshub.app.action.REFRESH_WEATHER_WIDGET"
    const val EXTRA_WIDGET_ID = "extra_widget_id"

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
        targetWidgetId: Int? = null,
    ) {
        val app = context.applicationContext
        val city = WidgetPrefs.getWeatherCity(app)
        if (city.isEmpty()) {
            WidgetRenderExecutor.runRender {
                renderAllCached(app, isRefreshing = false)
            }
            return
        }

        val interval = WidgetPrefs.getWeatherRefreshMinutes(app)
        val cachedTemp = WidgetPrefs.getCachedTemp(app)
        if (!forceFetch && interval <= 0 && cachedTemp.isNotEmpty()) {
            WidgetRenderExecutor.runRender {
                renderAllCached(app, isRefreshing = false)
            }
            return
        }

        // Guard before rendering so concurrent triggers never stomp on an active refresh animation.
        if (!refreshingFlag.compareAndSet(false, true)) return

        var success = false
        try {
            val useFahrenheit = WidgetPrefs.isWeatherFahrenheit(app)
            val fetchTimeoutMs = if (showToastFeedback) 6_500L else 9_000L
            val result = coroutineScope {
                val fetchDeferred = async(Dispatchers.IO) {
                    withTimeoutOrNull(fetchTimeoutMs) {
                        OpenMeteoClient.fetchWeather(city, useFahrenheit)
                    }
                }

                if (showToastFeedback) {
                    WidgetAnimators.animateWhileDeferred(
                        deferred = fetchDeferred,
                        maxWaitMs = fetchTimeoutMs,
                        minVisualMs = 300L,
                        frameIntervalMs = 48L,
                    ) { elapsedMs, _ ->
                        val angle = ((elapsedMs * 0.50f) % 360f)
                        val animPhase = ((elapsedMs % 520L) / 520f)
                        val scale = WidgetAnimators.tactilePressScale(elapsedMs, durationMs = 200L, depth = 0.026f)
                        WidgetRenderExecutor.runRender {
                            renderAllCached(
                                context = app,
                                isRefreshing = true,
                                animT = animPhase,
                                refreshAngle = angle,
                                pressScale = scale,
                                onlyWidgetId = targetWidgetId,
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
                    hourlyEncoded = result.hourlyEncoded,
                    sunrise = result.sunrise,
                    sunset = result.sunset,
                    wind = result.wind,
                    precipToday = result.precipToday,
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
                durationMs = 280L,
                frameIntervalMs = 44L,
                interpolator = WidgetAnimators.EMPHASIZED_DECEL,
            ) { rawT, easedT ->
                WidgetRenderExecutor.runRender {
                    renderAllCached(
                        context = app,
                        isRefreshing = false,
                        animT = easedT.coerceIn(0f, 1f),
                        refreshAngle = 0f,
                        pressScale = 1f,
                        onlyWidgetId = if (rawT < 1f) targetWidgetId else null,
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
        onlyWidgetId: Int? = null,
    ) {
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app) ?: return
        ALL_PROVIDERS.forEach { spec ->
            val ids = manager.getAppWidgetIds(ComponentName(app, spec.cls))
            ids.forEach { id ->
                if (onlyWidgetId != null && id != onlyWidgetId) return@forEach
                val options = manager.getAppWidgetOptions(id)
                manager.updateAppWidget(
                    id,
                    buildResponsiveViews(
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

    fun buildResponsiveViews(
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
    ): RemoteViews = WidgetSizeUtils.buildResponsiveRemoteViews(
        options = options,
        defaultWidthDp = if (isSquare) 168f else 156f,
        defaultHeightDp = if (isSquare) 168f else 58f,
    ) { boxW, boxH ->
        val citySet = WidgetPrefs.getWeatherCity(context).isNotEmpty()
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
                putExtra(EXTRA_WIDGET_ID, widgetId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        if (isSquare) {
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
            val padPx = (4f * context.resources.displayMetrics.density).toInt()
            RemoteViews(context.packageName, R.layout.weather_square_canvas_widget).apply {
                setImageViewBitmap(R.id.weather_canvas_image, bitmap)
                setViewPadding(R.id.weather_touch_overlay, padPx, padPx, padPx, padPx)
                setOnClickPendingIntent(R.id.btn_weather_city, configPi)
                val bodyPi = if (citySet) refreshPi else configPi
                setOnClickPendingIntent(R.id.btn_weather_refresh_top, bodyPi)
                setOnClickPendingIntent(R.id.btn_weather_body, bodyPi)
            }
        } else {
            val rendered = WeatherPillRenderer.renderWithBounds(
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
                setImageViewBitmap(R.id.weather_canvas_image, rendered.bitmap)
                setViewPadding(
                    R.id.weather_touch_overlay,
                    rendered.padLeftPx,
                    rendered.padTopPx,
                    rendered.padRightPx,
                    rendered.padBottomPx,
                )
                setOnClickPendingIntent(R.id.weather_touch_overlay, if (citySet) refreshPi else configPi)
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
