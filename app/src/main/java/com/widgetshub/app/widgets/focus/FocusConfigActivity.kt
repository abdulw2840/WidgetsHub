package com.widgetshub.app.widgets.focus

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.RadioGroup
import androidx.appcompat.app.AppCompatActivity
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetAppearanceHelper
import com.widgetshub.app.widgets.WidgetRenderExecutor
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch

/** Configuration screen for Focus Timer (preset duration, Circle vs Auto shape, theme, haptics). */
class FocusConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setContentView(R.layout.activity_focus_config)

        val rgShape = findViewById<RadioGroup>(R.id.rg_focus_shape)
        rgShape.check(
            if (WidgetPrefs.getFocusShape(this, appWidgetId) == WidgetPrefs.SHAPE_CIRCLE) {
                R.id.rb_focus_circle
            } else {
                R.id.rb_focus_auto
            },
        )

        val rgPreset = findViewById<RadioGroup>(R.id.rg_focus_preset)
        when (WidgetPrefs.getFocusPresetMinutes(this)) {
            5 -> rgPreset.check(R.id.rb_focus_5)
            15 -> rgPreset.check(R.id.rb_focus_15)
            else -> rgPreset.check(R.id.rb_focus_25)
        }

        val switchHaptics = findViewById<MaterialSwitch>(R.id.switch_focus_haptics)
        switchHaptics.isChecked = WidgetPrefs.isRingerHapticsEnabled(this)

        val rgTheme = findViewById<RadioGroup>(R.id.rg_focus_theme)
        when (WidgetPrefs.getRingerTheme(this)) {
            WidgetPrefs.THEME_LIGHT -> rgTheme.check(R.id.rb_focus_theme_light)
            WidgetPrefs.THEME_DARK -> rgTheme.check(R.id.rb_focus_theme_dark)
            else -> rgTheme.check(R.id.rb_focus_theme_auto)
        }
        val appearance = WidgetAppearanceHelper.bind(this, appWidgetId)

        findViewById<MaterialButton>(R.id.btn_focus_save).setOnClickListener {
            val shape = if (rgShape.checkedRadioButtonId == R.id.rb_focus_circle) {
                WidgetPrefs.SHAPE_CIRCLE
            } else {
                WidgetPrefs.SHAPE_AUTO
            }
            WidgetPrefs.setFocusShape(this, shape, appWidgetId)

            val minutes = when (rgPreset.checkedRadioButtonId) {
                R.id.rb_focus_5 -> 5
                R.id.rb_focus_15 -> 15
                else -> 25
            }
            val oldMinutes = WidgetPrefs.getFocusPresetMinutes(this)
            WidgetPrefs.setFocusPresetMinutes(this, minutes)
            if (minutes != oldMinutes || !WidgetPrefs.isFocusRunning(this)) {
                FocusTimerController.cancelCompletionAlarm(this)
                WidgetPrefs.saveFocusState(
                    this,
                    running = false,
                    endElapsedMs = 0L,
                    remainingMs = minutes * 60_000L,
                    isBreakPhase = minutes == 5,
                )
            }
            WidgetPrefs.setRingerHapticsEnabled(this, switchHaptics.isChecked)
            val themeMode = when (rgTheme.checkedRadioButtonId) {
                R.id.rb_focus_theme_light -> WidgetPrefs.THEME_LIGHT
                R.id.rb_focus_theme_dark -> WidgetPrefs.THEME_DARK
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
}
