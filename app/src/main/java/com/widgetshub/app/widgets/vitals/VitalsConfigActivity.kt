package com.widgetshub.app.widgets.vitals

import android.appwidget.AppWidgetManager
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.ui.ConfigChrome
import com.widgetshub.app.widgets.WidgetAppearanceHelper

/** System Info settings sheet (long-press the widget → Settings, or open from the app). */
class VitalsConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var tvStatus: TextView
    private var lastRootState: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = ConfigChrome.widgetId(this)
        setContentView(R.layout.activity_vitals_config)
        ConfigChrome.install(this, R.string.vitals_config_title, R.drawable.ic_vitals_pulse)

        val switchBattery = findViewById<MaterialSwitch>(R.id.switch_vitals_battery)
        val switchCpu = findViewById<MaterialSwitch>(R.id.switch_vitals_cpu)
        val switchRam = findViewById<MaterialSwitch>(R.id.switch_vitals_ram)
        val switchStorage = findViewById<MaterialSwitch>(R.id.switch_vitals_storage)
        switchBattery.isChecked = WidgetPrefs.isVitalsShowBattery(this)
        switchCpu.isChecked = WidgetPrefs.isVitalsShowCpu(this)
        switchRam.isChecked = WidgetPrefs.isVitalsShowRam(this)
        switchStorage.isChecked = WidgetPrefs.isVitalsShowStorage(this)

        val rgUnit = findViewById<MaterialButtonToggleGroup>(R.id.rg_vitals_unit)
        rgUnit.check(if (WidgetPrefs.isVitalsFahrenheit(this)) R.id.rb_vitals_f else R.id.rb_vitals_c)

        val switchPower = findViewById<MaterialSwitch>(R.id.switch_vitals_power)
        switchPower.isChecked = WidgetPrefs.isVitalsShowPower(this)
        val switchHaptics = findViewById<MaterialSwitch>(R.id.switch_vitals_haptics)
        switchHaptics.isChecked = WidgetPrefs.isRingerHapticsEnabled(this)

        val rgTheme = findViewById<MaterialButtonToggleGroup>(R.id.rg_vitals_theme)
        ConfigChrome.bindTheme(
            rgTheme,
            R.id.rb_vitals_theme_auto,
            R.id.rb_vitals_theme_light,
            R.id.rb_vitals_theme_dark,
        )
        val appearance = WidgetAppearanceHelper.bind(this, appWidgetId)
        tvStatus = findViewById(R.id.tv_vitals_root_status)

        findViewById<MaterialButton>(R.id.config_save).setOnClickListener {
            val batt = switchBattery.isChecked
            val cpu = switchCpu.isChecked
            val ram = switchRam.isChecked
            val storage = switchStorage.isChecked
            if (!batt && !cpu && !ram && !storage) {
                Toast.makeText(this, R.string.vitals_min_one_kept, Toast.LENGTH_SHORT).show()
            }
            WidgetPrefs.setVitalsVisibleItems(this, batt, cpu, ram, storage)
            WidgetPrefs.setVitalsFahrenheit(this, rgUnit.checkedButtonId == R.id.rb_vitals_f)
            WidgetPrefs.setVitalsShowPower(this, switchPower.isChecked)
            WidgetPrefs.setRingerHapticsEnabled(this, switchHaptics.isChecked)
            val themeChanged = ConfigChrome.saveTheme(
                rgTheme,
                R.id.rb_vitals_theme_light,
                R.id.rb_vitals_theme_dark,
            )
            WidgetAppearanceHelper.save(this, appearance)
            WidgetAppearanceHelper.refreshAfterSave(this, appearance, themeChanged) {
                BaseVitalsWidgetProvider.updateAllActive(it)
            }
            ConfigChrome.finishSaved(this, appWidgetId)
        }
    }

    override fun onResume() {
        super.onResume()
        ConfigChrome.watchRoot(this) { root ->
            ConfigChrome.showStatus(
                tvStatus,
                root,
                getString(if (root) R.string.vitals_status_root else R.string.vitals_status_standard),
            )
            if (lastRootState != null && lastRootState != root) {
                VitalsController.refreshWithAnimation(applicationContext)
            }
            lastRootState = root
        }
    }
}
