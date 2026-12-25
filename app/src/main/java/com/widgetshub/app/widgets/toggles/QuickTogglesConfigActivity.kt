package com.widgetshub.app.widgets.toggles

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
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

/** Quick Toggles settings sheet (long-press the widget → Settings, or open from the app). */
class QuickTogglesConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var tvStatus: TextView
    private lateinit var btnWrite: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = ConfigChrome.widgetId(this)
        setContentView(R.layout.activity_toggles_config)
        ConfigChrome.install(this, R.string.toggles_config_title, R.drawable.ic_toggles_torch)

        val rgTheme = findViewById<MaterialButtonToggleGroup>(R.id.rg_toggles_theme)
        ConfigChrome.bindTheme(rgTheme, R.id.rb_toggles_auto, R.id.rb_toggles_light, R.id.rb_toggles_dark)

        val switchHaptics = findViewById<MaterialSwitch>(R.id.switch_toggles_haptics)
        switchHaptics.isChecked = WidgetPrefs.isRingerHapticsEnabled(this)
        val appearance = WidgetAppearanceHelper.bind(this, appWidgetId)

        tvStatus = findViewById(R.id.tv_toggles_status)
        btnWrite = findViewById(R.id.btn_toggles_write_access)
        btnWrite.setOnClickListener {
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")),
                )
            }
        }

        findViewById<MaterialButton>(R.id.config_save).setOnClickListener {
            val themeChanged = ConfigChrome.saveTheme(rgTheme, R.id.rb_toggles_light, R.id.rb_toggles_dark)
            WidgetPrefs.setRingerHapticsEnabled(this, switchHaptics.isChecked)
            WidgetAppearanceHelper.save(this, appearance)
            WidgetAppearanceHelper.refreshAfterSave(this, appearance, themeChanged) {
                BaseQuickTogglesWidgetProvider.updateAllActive(it)
            }
            ConfigChrome.finishSaved(this, appWidgetId)
        }
    }

    private fun updateStatus(rootActive: Boolean) {
        val canWrite = Settings.System.canWrite(this)
        val text = when {
            rootActive -> getString(R.string.toggles_status_root)
            canWrite -> getString(R.string.toggles_status_write)
            else -> getString(R.string.toggles_status_torch_only)
        }
        ConfigChrome.showStatus(tvStatus, rootActive || canWrite, text)
        btnWrite.visibility = if (rootActive || canWrite) View.GONE else View.VISIBLE
    }

    override fun onResume() {
        super.onResume()
        ConfigChrome.watchRoot(this) { root ->
            updateStatus(root)
            WidgetRenderExecutor.launchRender {
                BaseQuickTogglesWidgetProvider.updateAllActive(applicationContext)
            }
        }
    }
}
