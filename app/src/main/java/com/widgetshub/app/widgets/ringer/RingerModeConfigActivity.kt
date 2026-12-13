package com.widgetshub.app.widgets.ringer

import android.app.NotificationManager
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
import com.widgetshub.app.widgets.WidgetAppearanceHelper
import com.widgetshub.app.widgets.WidgetRenderExecutor
import com.widgetshub.app.widgets.boost.BaseBoostWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherWidgetUpdater
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.launch

/** Widget configuration screen reachable via launcher Widget Settings (not App Drawer). */
class RingerModeConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var tvRootStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setContentView(R.layout.activity_ringer_config)

        val rgTheme = findViewById<RadioGroup>(R.id.rg_ringer_theme)
        when (WidgetPrefs.getRingerTheme(this)) {
            WidgetPrefs.THEME_LIGHT -> rgTheme.check(R.id.rb_theme_light)
            WidgetPrefs.THEME_DARK -> rgTheme.check(R.id.rb_theme_dark)
            else -> rgTheme.check(R.id.rb_theme_auto)
        }

        val switchHaptics = findViewById<MaterialSwitch>(R.id.switch_ringer_haptics)
        switchHaptics.isChecked = WidgetPrefs.isRingerHapticsEnabled(this)
        val appearance = WidgetAppearanceHelper.bind(this, appWidgetId)

        tvRootStatus = findViewById(R.id.tv_root_status)
        updateStatusLabel()

        findViewById<MaterialButton>(R.id.btn_verify_root).setOnClickListener {
            lifecycle.coroutineScope.launch {
                RootRingerManager.get(this@RingerModeConfigActivity)
                    .requestOrCheckRoot(explicitUserProbe = true)
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    updateStatusLabel()
                    WidgetRenderExecutor.runRender {
                        BaseRingerModeWidgetProvider.updateAllActive(this@RingerModeConfigActivity)
                    }
                }
            }
        }

        findViewById<MaterialButton>(R.id.btn_dnd_access).setOnClickListener {
            runCatching {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
        }

        findViewById<MaterialButton>(R.id.btn_save_ringer).setOnClickListener {
            val mode = when (rgTheme.checkedRadioButtonId) {
                R.id.rb_theme_light -> WidgetPrefs.THEME_LIGHT
                R.id.rb_theme_dark -> WidgetPrefs.THEME_DARK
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

    private fun updateStatusLabel() {
        val nm = getSystemService(NotificationManager::class.java)
        val dndGranted = nm?.isNotificationPolicyAccessGranted == true
        val rootKnown = WidgetPrefs.wasRootKnownGranted(this) ||
            RootRingerManager.get(this).getCachedRootState() == true
        val statusText = when {
            rootKnown -> getString(R.string.ringer_root_granted)
            dndGranted -> getString(R.string.ringer_dnd_granted_status)
            else -> getString(R.string.ringer_root_unavailable)
        }
        tvRootStatus.text = getString(R.string.ringer_config_root_status, statusText)
    }

    override fun onResume() {
        super.onResume()
        updateStatusLabel()
        WidgetRenderExecutor.launchRender {
            BaseRingerModeWidgetProvider.updateAllActive(applicationContext)
        }
    }
}
