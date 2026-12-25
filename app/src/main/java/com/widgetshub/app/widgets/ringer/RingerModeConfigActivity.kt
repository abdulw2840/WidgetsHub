package com.widgetshub.app.widgets.ringer

import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.ui.ConfigChrome
import com.widgetshub.app.widgets.WidgetAppearanceHelper
import com.widgetshub.app.widgets.WidgetRenderExecutor

/** Ringer widget settings sheet (long-press the widget → Settings, or open from the app). */
class RingerModeConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var tvRootStatus: TextView
    private lateinit var btnDnd: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = ConfigChrome.widgetId(this)
        setContentView(R.layout.activity_ringer_config)
        ConfigChrome.install(this, R.string.ringer_config_title, R.drawable.ic_ringer_vibrate)

        val rgTheme = findViewById<MaterialButtonToggleGroup>(R.id.rg_ringer_theme)
        ConfigChrome.bindTheme(rgTheme, R.id.rb_theme_auto, R.id.rb_theme_light, R.id.rb_theme_dark)

        val switchHaptics = findViewById<MaterialSwitch>(R.id.switch_ringer_haptics)
        switchHaptics.isChecked = WidgetPrefs.isRingerHapticsEnabled(this)
        val appearance = WidgetAppearanceHelper.bind(this, appWidgetId)

        tvRootStatus = findViewById(R.id.tv_root_status)
        btnDnd = findViewById(R.id.btn_dnd_access)
        btnDnd.setOnClickListener {
            runCatching {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
        }

        findViewById<MaterialButton>(R.id.config_save).setOnClickListener {
            val themeChanged = ConfigChrome.saveTheme(rgTheme, R.id.rb_theme_light, R.id.rb_theme_dark)
            WidgetPrefs.setRingerHapticsEnabled(this, switchHaptics.isChecked)
            WidgetAppearanceHelper.save(this, appearance)
            WidgetAppearanceHelper.refreshAfterSave(this, appearance, themeChanged) {
                BaseRingerModeWidgetProvider.updateAllActive(it)
            }
            ConfigChrome.finishSaved(this, appWidgetId)
        }
    }

    private fun updateStatus(rootActive: Boolean) {
        val dndGranted = getSystemService(NotificationManager::class.java)
            ?.isNotificationPolicyAccessGranted == true
        val text = when {
            rootActive -> getString(R.string.ringer_status_root)
            dndGranted -> getString(R.string.ringer_status_dnd)
            else -> getString(R.string.ringer_status_none)
        }
        ConfigChrome.showStatus(tvRootStatus, rootActive || dndGranted, text)
        btnDnd.visibility = if (rootActive || dndGranted) View.GONE else View.VISIBLE
    }

    override fun onResume() {
        super.onResume()
        ConfigChrome.watchRoot(this) { root ->
            updateStatus(root)
            WidgetRenderExecutor.launchRender {
                BaseRingerModeWidgetProvider.updateAllActive(applicationContext)
            }
        }
    }
}
