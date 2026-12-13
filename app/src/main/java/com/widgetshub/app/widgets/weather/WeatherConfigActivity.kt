package com.widgetshub.app.widgets.weather

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.RadioGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.coroutineScope
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.sync.WidgetSyncJobService
import com.widgetshub.app.widgets.WidgetAppearanceHelper
import com.widgetshub.app.widgets.WidgetRenderExecutor
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Configuration dialog reachable via Launcher Widget Settings or tapping "Set city". */
class WeatherConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setContentView(R.layout.activity_weather_config)

        val etCity = findViewById<TextInputEditText>(R.id.et_weather_city)
        val rgUnit = findViewById<RadioGroup>(R.id.rg_weather_unit)
        val rgInterval = findViewById<RadioGroup>(R.id.rg_weather_interval)

        etCity.setText(WidgetPrefs.getWeatherCity(this))
        rgUnit.check(
            if (WidgetPrefs.isWeatherFahrenheit(this)) R.id.rb_unit_f else R.id.rb_unit_c,
        )
        when (WidgetPrefs.getWeatherRefreshMinutes(this)) {
            0 -> rgInterval.check(R.id.rb_int_manual)
            60 -> rgInterval.check(R.id.rb_int_60)
            180 -> rgInterval.check(R.id.rb_int_180)
            else -> rgInterval.check(R.id.rb_int_30)
        }
        val appearance = WidgetAppearanceHelper.bind(this, appWidgetId)

        fun persistInputs() {
            WidgetAppearanceHelper.save(this, appearance)
            val oldCity = WidgetPrefs.getWeatherCity(this)
            val newCity = etCity.text?.toString()?.trim().orEmpty()
            val oldUnit = WidgetPrefs.isWeatherFahrenheit(this)
            val newUnit = rgUnit.checkedRadioButtonId == R.id.rb_unit_f

            WidgetPrefs.setWeatherCity(this, newCity)
            WidgetPrefs.setWeatherFahrenheit(this, newUnit)
            val interval = when (rgInterval.checkedRadioButtonId) {
                R.id.rb_int_manual -> 0
                R.id.rb_int_60 -> 60
                R.id.rb_int_180 -> 180
                else -> 30
            }
            WidgetPrefs.setWeatherRefreshMinutes(this, interval)

            if (oldCity != newCity || oldUnit != newUnit) {
                WidgetPrefs.saveCachedWeather(
                    context = this,
                    temp = "",
                    condition = "",
                    resolvedCity = "",
                    code = 0,
                    isDay = true,
                    highTemp = "",
                    lowTemp = "",
                    feelsLike = "",
                    humidity = "",
                    forecastEncoded = "",
                )
            }
            WidgetSyncJobService.syncWeatherSchedule(this)
        }

        findViewById<MaterialButton>(R.id.btn_refresh_weather).setOnClickListener {
            persistInputs()
            Toast.makeText(this, R.string.weather_widget_updating, Toast.LENGTH_SHORT).show()
            lifecycle.coroutineScope.launch {
                WeatherWidgetUpdater.refreshAll(
                    context = applicationContext,
                    forceFetch = true,
                    showToastFeedback = true,
                )
            }
        }

        findViewById<MaterialButton>(R.id.btn_save_weather).setOnClickListener {
            persistInputs()
            val app = applicationContext
            val syncAll = appearance.switchApplyAll.isChecked
            if (syncAll) {
                WidgetRenderExecutor.launchRender {
                    WidgetAppearanceHelper.refreshAllWidgets(app)
                }
            }
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
                WeatherWidgetUpdater.refreshAll(app, forceFetch = true)
            }
            if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                setResult(
                    RESULT_OK,
                    Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
                )
            }
            finish()
        }
    }
}
