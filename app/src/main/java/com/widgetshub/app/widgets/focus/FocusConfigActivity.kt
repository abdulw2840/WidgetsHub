package com.widgetshub.app.widgets.focus

import android.appwidget.AppWidgetManager
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.ui.ConfigChrome
import com.widgetshub.app.widgets.WidgetAppearanceHelper

/** Focus Timer settings sheet: Pomodoro plan, shape, theme and look. */
class FocusConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = ConfigChrome.widgetId(this)
        setContentView(R.layout.activity_focus_config)
        ConfigChrome.install(this, R.string.focus_config_title, R.drawable.ic_focus_play)

        val focusLen = Choice(
            findViewById(R.id.rg_focus_len),
            listOf(R.id.rb_focus_len_15 to 15, R.id.rb_focus_len_25 to 25, R.id.rb_focus_len_45 to 45, R.id.rb_focus_len_60 to 60),
        )
        val shortBreak = Choice(
            findViewById(R.id.rg_focus_short),
            listOf(R.id.rb_focus_short_3 to 3, R.id.rb_focus_short_5 to 5, R.id.rb_focus_short_10 to 10),
        )
        val longBreak = Choice(
            findViewById(R.id.rg_focus_long),
            listOf(R.id.rb_focus_long_15 to 15, R.id.rb_focus_long_20 to 20, R.id.rb_focus_long_30 to 30),
        )
        val rounds = Choice(
            findViewById(R.id.rg_focus_rounds),
            listOf(R.id.rb_focus_rounds_2 to 2, R.id.rb_focus_rounds_3 to 3, R.id.rb_focus_rounds_4 to 4),
        )
        focusLen.select(WidgetPrefs.getFocusLengthMin(this))
        shortBreak.select(WidgetPrefs.getFocusShortBreakMin(this))
        longBreak.select(WidgetPrefs.getFocusLongBreakMin(this))
        rounds.select(WidgetPrefs.getFocusRounds(this))

        val switchAuto = findViewById<MaterialSwitch>(R.id.switch_focus_autostart)
        switchAuto.isChecked = WidgetPrefs.isFocusAutoStart(this)

        val rgShape = findViewById<MaterialButtonToggleGroup>(R.id.rg_focus_shape)
        rgShape.check(
            if (WidgetPrefs.getFocusShape(this, appWidgetId) == WidgetPrefs.SHAPE_CIRCLE) {
                R.id.rb_focus_circle
            } else {
                R.id.rb_focus_auto
            },
        )

        val rgTheme = findViewById<MaterialButtonToggleGroup>(R.id.rg_focus_theme)
        ConfigChrome.bindTheme(rgTheme, R.id.rb_focus_theme_auto, R.id.rb_focus_theme_light, R.id.rb_focus_theme_dark)
        val switchHaptics = findViewById<MaterialSwitch>(R.id.switch_focus_haptics)
        switchHaptics.isChecked = WidgetPrefs.isRingerHapticsEnabled(this)
        val appearance = WidgetAppearanceHelper.bind(this, appWidgetId)

        findViewById<MaterialButton>(R.id.config_save).setOnClickListener {
            val planChanged = focusLen.value() != WidgetPrefs.getFocusLengthMin(this) ||
                shortBreak.value() != WidgetPrefs.getFocusShortBreakMin(this) ||
                longBreak.value() != WidgetPrefs.getFocusLongBreakMin(this) ||
                rounds.value() != WidgetPrefs.getFocusRounds(this)
            WidgetPrefs.saveFocusPlan(
                context = this,
                focusMin = focusLen.value(),
                shortBreakMin = shortBreak.value(),
                longBreakMin = longBreak.value(),
                rounds = rounds.value(),
                autoStart = switchAuto.isChecked,
            )
            if (planChanged) FocusTimerController.onPlanChanged(this)

            WidgetPrefs.setFocusShape(
                this,
                if (rgShape.checkedButtonId == R.id.rb_focus_circle) WidgetPrefs.SHAPE_CIRCLE else WidgetPrefs.SHAPE_AUTO,
                appWidgetId,
            )
            WidgetPrefs.setRingerHapticsEnabled(this, switchHaptics.isChecked)
            val themeChanged = ConfigChrome.saveTheme(rgTheme, R.id.rb_focus_theme_light, R.id.rb_focus_theme_dark)
            WidgetAppearanceHelper.save(this, appearance)
            WidgetAppearanceHelper.refreshAfterSave(this, appearance, themeChanged) {
                BaseFocusTimerWidgetProvider.updateAllActive(it)
            }
            ConfigChrome.finishSaved(this, appWidgetId)
        }
    }

    /** Segmented choice mapped to plain numbers; unknown stored values pick the closest option. */
    private class Choice(
        private val group: MaterialButtonToggleGroup,
        private val options: List<Pair<Int, Int>>,
    ) {
        fun select(value: Int) {
            val best = options.minByOrNull { kotlin.math.abs(it.second - value) } ?: return
            group.check(best.first)
        }

        fun value(): Int = options.firstOrNull { it.first == group.checkedButtonId }?.second
            ?: options.first().second
    }
}
