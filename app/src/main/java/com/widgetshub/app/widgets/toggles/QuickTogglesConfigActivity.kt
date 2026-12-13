package com.widgetshub.app.widgets.toggles

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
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
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.launch

/** Configuration dialog for Quick Toggles Capsule widgets. */
class QuickTogglesConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var tvStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setContentView(R.layout.activity_toggles_config)

        val rgTheme = findViewById<RadioGroup>(R.id.rg_toggles_theme)
        when (WidgetPrefs.getRingerTheme(this)) {
            WidgetPrefs.THEME_LIGHT -> rgTheme.check(R.id.rb_toggles_light)
            WidgetPrefs.THEME_DARK -> rgTheme.check(R.id.rb_toggles_dark)
            else -> rgTheme.check(R.id.rb_toggles_auto)
        }

        val switchHaptics = findViewById<MaterialSwitch>(R.id.switch_toggles_haptics)
        switchHaptics.isChecked = WidgetPrefs.isRingerHapticsEnabled(this)
        val appearance = WidgetAppearanceHelper.bind(this, appWidgetId)

        tvStatus = findViewById(R.id.tv_toggles_status)
        updateStatus()

        findViewById<MaterialButton>(R.id.btn_toggles_verify_root).setOnClickListener {
            lifecycle.coroutineScope.launch {
                RootRingerManager.get(this@QuickTogglesConfigActivity)
                    .requestOrCheckRoot(explicitUserProbe = true)
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    updateStatus()
                    WidgetRenderExecutor.launchRender {
                        BaseQuickTogglesWidgetProvider.updateAllActive(applicationContext)
                    }
                }
            }
        }

        findViewById<MaterialButton>(R.id.btn_toggles_write_access).setOnClickListener {
            runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_WRITE_SETTINGS,
                        Uri.parse("package:$packageName"),
                    ),
                )
            }
        }

        findViewById<MaterialButton>(R.id.btn_toggles_save).setOnClickListener {
            val mode = when (rgTheme.checkedRadioButtonId) {
                R.id.rb_toggles_light -> WidgetPrefs.THEME_LIGHT
                R.id.rb_toggles_dark -> WidgetPrefs.THEME_DARK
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
        val canWrite = Settings.System.canWrite(this)
        tvStatus.text = when {
            rootKnown -> getString(R.string.toggles_status_root)
            canWrite -> getString(R.string.toggles_status_write)
            else -> getString(R.string.toggles_status_torch_only)
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }
}
