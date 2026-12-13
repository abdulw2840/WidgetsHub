package com.widgetshub.app.widgets.boost

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.coroutineScope
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.root.RootRingerManager
import com.widgetshub.app.widgets.PermissionPromptActivity
import com.widgetshub.app.widgets.WidgetAppearanceHelper
import com.widgetshub.app.widgets.WidgetRenderExecutor
import com.widgetshub.app.widgets.ringer.BaseRingerModeWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherWidgetUpdater
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.launch

/** Boost & Clean widget configuration reachable via Launcher Widget Settings. */
class BoostConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var tvStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setContentView(R.layout.activity_boost_config)

        val rgShape = findViewById<RadioGroup>(R.id.rg_boost_shape)
        rgShape.check(
            if (WidgetPrefs.getBoostShape(this, appWidgetId) == WidgetPrefs.BOOST_SHAPE_CIRCLE) {
                R.id.rb_shape_circle
            } else {
                R.id.rb_shape_auto
            },
        )

        val rgTheme = findViewById<RadioGroup>(R.id.rg_boost_theme)
        when (WidgetPrefs.getRingerTheme(this)) {
            WidgetPrefs.THEME_LIGHT -> rgTheme.check(R.id.rb_boost_light)
            WidgetPrefs.THEME_DARK -> rgTheme.check(R.id.rb_boost_dark)
            else -> rgTheme.check(R.id.rb_boost_auto)
        }

        val switchHaptics = findViewById<MaterialSwitch>(R.id.switch_boost_haptics)
        switchHaptics.isChecked = WidgetPrefs.isRingerHapticsEnabled(this)
        val appearance = WidgetAppearanceHelper.bind(this, appWidgetId)

        tvStatus = findViewById(R.id.tv_boost_mode_status)
        updateStatus()

        findViewById<MaterialButton>(R.id.btn_boost_verify_root).setOnClickListener {
            lifecycle.coroutineScope.launch {
                RootRingerManager.get(this@BoostConfigActivity)
                    .requestOrCheckRoot(explicitUserProbe = true)
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    updateStatus()
                    WidgetRenderExecutor.runRender {
                        BaseBoostWidgetProvider.updateAllActive(this@BoostConfigActivity)
                    }
                }
            }
        }

        findViewById<MaterialButton>(R.id.btn_boost_usage_access).setOnClickListener {
            runCatching {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        }

        findViewById<MaterialButton>(R.id.btn_boost_save).setOnClickListener {
            val shape = if (rgShape.checkedRadioButtonId == R.id.rb_shape_circle) {
                WidgetPrefs.BOOST_SHAPE_CIRCLE
            } else {
                WidgetPrefs.BOOST_SHAPE_AUTO
            }
            WidgetPrefs.setBoostShape(this, shape, appWidgetId)

            val mode = when (rgTheme.checkedRadioButtonId) {
                R.id.rb_boost_light -> WidgetPrefs.THEME_LIGHT
                R.id.rb_boost_dark -> WidgetPrefs.THEME_DARK
                else -> WidgetPrefs.THEME_AUTO
            }
            WidgetPrefs.setRingerTheme(this, mode)
            WidgetPrefs.setRingerHapticsEnabled(this, switchHaptics.isChecked)
            WidgetAppearanceHelper.save(this, appearance)

            WidgetRenderExecutor.launchRender {
                WidgetAppearanceHelper.refreshAllWidgets(applicationContext)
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

    private fun updateStatus() {
        val rootKnown = WidgetPrefs.wasRootKnownGranted(this) ||
            RootRingerManager.get(this).getCachedRootState() == true
        val usage = PermissionPromptActivity.hasUsageStatsPermission(this)
        tvStatus.text = when {
            rootKnown -> getString(R.string.boost_status_root)
            usage -> getString(R.string.boost_status_usage)
            else -> getString(R.string.boost_status_standard)
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
        lifecycle.coroutineScope.launch {
            WidgetRenderExecutor.runRender {
                BaseBoostWidgetProvider.updateAllActive(this@BoostConfigActivity)
            }
        }
    }
}
