package com.widgetshub.app.widgets.boost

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
import com.widgetshub.app.widgets.PermissionPromptActivity
import com.widgetshub.app.widgets.WidgetAppearanceHelper
import com.widgetshub.app.widgets.WidgetRenderExecutor

/** Boost & Clean settings sheet (long-press the widget → Settings, or open from the app). */
class BoostConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var tvStatus: TextView
    private lateinit var btnUsage: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = ConfigChrome.widgetId(this)
        setContentView(R.layout.activity_boost_config)
        ConfigChrome.install(this, R.string.boost_config_title, R.drawable.ic_boost_bolt)

        val rgShape = findViewById<MaterialButtonToggleGroup>(R.id.rg_boost_shape)
        rgShape.check(
            if (WidgetPrefs.getBoostShape(this, appWidgetId) == WidgetPrefs.BOOST_SHAPE_CIRCLE) {
                R.id.rb_shape_circle
            } else {
                R.id.rb_shape_auto
            },
        )

        val rgTheme = findViewById<MaterialButtonToggleGroup>(R.id.rg_boost_theme)
        ConfigChrome.bindTheme(rgTheme, R.id.rb_boost_auto, R.id.rb_boost_light, R.id.rb_boost_dark)

        val switchHaptics = findViewById<MaterialSwitch>(R.id.switch_boost_haptics)
        switchHaptics.isChecked = WidgetPrefs.isRingerHapticsEnabled(this)
        val appearance = WidgetAppearanceHelper.bind(this, appWidgetId)

        tvStatus = findViewById(R.id.tv_boost_mode_status)
        btnUsage = findViewById(R.id.btn_boost_usage_access)
        btnUsage.setOnClickListener {
            runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        }

        findViewById<MaterialButton>(R.id.config_save).setOnClickListener {
            val shape = if (rgShape.checkedButtonId == R.id.rb_shape_circle) {
                WidgetPrefs.BOOST_SHAPE_CIRCLE
            } else {
                WidgetPrefs.BOOST_SHAPE_AUTO
            }
            WidgetPrefs.setBoostShape(this, shape, appWidgetId)
            val themeChanged = ConfigChrome.saveTheme(rgTheme, R.id.rb_boost_light, R.id.rb_boost_dark)
            WidgetPrefs.setRingerHapticsEnabled(this, switchHaptics.isChecked)
            WidgetAppearanceHelper.save(this, appearance)
            WidgetAppearanceHelper.refreshAfterSave(this, appearance, themeChanged) {
                BaseBoostWidgetProvider.updateAllActive(it)
            }
            ConfigChrome.finishSaved(this, appWidgetId)
        }
    }

    private fun updateStatus(rootActive: Boolean) {
        val usage = PermissionPromptActivity.hasUsageStatsPermission(this)
        val text = when {
            rootActive -> getString(R.string.boost_status_root)
            usage -> getString(R.string.boost_status_usage)
            else -> getString(R.string.boost_status_standard)
        }
        ConfigChrome.showStatus(tvStatus, rootActive || usage, text)
        btnUsage.visibility = if (rootActive || usage) View.GONE else View.VISIBLE
    }

    override fun onResume() {
        super.onResume()
        ConfigChrome.watchRoot(this) { root ->
            updateStatus(root)
            WidgetRenderExecutor.launchRender {
                BaseBoostWidgetProvider.updateAllActive(applicationContext)
            }
        }
    }
}
