package com.widgetshub.app.widgets.vitals

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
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

/** System Info widget configuration reachable via Launcher Widget Settings. */
class VitalsConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var tvStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setContentView(R.layout.activity_vitals_config)

        val switchBattery = findViewById<MaterialSwitch>(R.id.switch_vitals_battery)
        val switchCpu = findViewById<MaterialSwitch>(R.id.switch_vitals_cpu)
        val switchRam = findViewById<MaterialSwitch>(R.id.switch_vitals_ram)
        val switchStorage = findViewById<MaterialSwitch>(R.id.switch_vitals_storage)

        switchBattery.isChecked = WidgetPrefs.isVitalsShowBattery(this)
        switchCpu.isChecked = WidgetPrefs.isVitalsShowCpu(this)
        switchRam.isChecked = WidgetPrefs.isVitalsShowRam(this)
        switchStorage.isChecked = WidgetPrefs.isVitalsShowStorage(this)

        val rgUnit = findViewById<RadioGroup>(R.id.rg_vitals_unit)
        rgUnit.check(if (WidgetPrefs.isVitalsFahrenheit(this)) R.id.rb_vitals_f else R.id.rb_vitals_c)

        val switchPower = findViewById<MaterialSwitch>(R.id.switch_vitals_power)
        switchPower.isChecked = WidgetPrefs.isVitalsShowPower(this)

        val switchHaptics = findViewById<MaterialSwitch>(R.id.switch_vitals_haptics)
        switchHaptics.isChecked = WidgetPrefs.isRingerHapticsEnabled(this)

        val rgTheme = findViewById<RadioGroup>(R.id.rg_vitals_theme)
        when (WidgetPrefs.getRingerTheme(this)) {
            WidgetPrefs.THEME_LIGHT -> rgTheme.check(R.id.rb_vitals_theme_light)
            WidgetPrefs.THEME_DARK -> rgTheme.check(R.id.rb_vitals_theme_dark)
            else -> rgTheme.check(R.id.rb_vitals_theme_auto)
        }
        val appearance = WidgetAppearanceHelper.bind(this, appWidgetId)

        tvStatus = findViewById(R.id.tv_vitals_root_status)
        updateStatus()

        findViewById<MaterialButton>(R.id.btn_vitals_verify_root).setOnClickListener {
            lifecycle.coroutineScope.launch {
                RootRingerManager.get(this@VitalsConfigActivity)
                    .requestOrCheckRoot(explicitUserProbe = true)
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    updateStatus()
                    VitalsController.refreshWithAnimation(this@VitalsConfigActivity)
                }
            }
        }

        findViewById<MaterialButton>(R.id.btn_vitals_save).setOnClickListener {
            val batt = switchBattery.isChecked
            val cpu = switchCpu.isChecked
            val ram = switchRam.isChecked
            val storage = switchStorage.isChecked
            if (!batt && !cpu && !ram && !storage) {
                Toast.makeText(this, R.string.vitals_min_one_kept, Toast.LENGTH_SHORT).show()
            }
            WidgetPrefs.setVitalsVisibleItems(this, batt, cpu, ram, storage)
            WidgetPrefs.setVitalsFahrenheit(this, rgUnit.checkedRadioButtonId == R.id.rb_vitals_f)
            WidgetPrefs.setVitalsShowPower(this, switchPower.isChecked)
            WidgetPrefs.setRingerHapticsEnabled(this, switchHaptics.isChecked)

            val themeMode = when (rgTheme.checkedRadioButtonId) {
                R.id.rb_vitals_theme_light -> WidgetPrefs.THEME_LIGHT
                R.id.rb_vitals_theme_dark -> WidgetPrefs.THEME_DARK
                else -> WidgetPrefs.THEME_AUTO
            }
            WidgetPrefs.setRingerTheme(this, themeMode)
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
        tvStatus.text = getString(
            if (rootKnown) R.string.vitals_status_root else R.string.vitals_status_standard,
        )
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }
}
