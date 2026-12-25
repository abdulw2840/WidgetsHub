package com.widgetshub.app.widgets.mclock

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import com.widgetshub.app.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch

/** Configuration dialog for Analog Clock (Material You), matching the unified Material 3 sheet style. */
class MClockConfigActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)

        val appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        setContentView(R.layout.activity_mclock_config)
        com.widgetshub.app.ui.ConfigChrome.install(this, R.string.mclk_config_title, R.drawable.ic_ui_clock)

        val preview = findViewById<FrameLayout>(R.id.mclk_preview_container)
        val switchMap = linkedMapOf(
            "square" to findViewById<MaterialSwitch>(R.id.switch_mclk_square),
            "ampm" to findViewById<MaterialSwitch>(R.id.switch_mclk_ampm),
            "day" to findViewById<MaterialSwitch>(R.id.switch_mclk_day),
            "date" to findViewById<MaterialSwitch>(R.id.switch_mclk_date),
            "zone" to findViewById<MaterialSwitch>(R.id.switch_mclk_zone),
            "seconds" to findViewById<MaterialSwitch>(R.id.switch_mclk_seconds),
        )

        fun refreshPreview() {
            val face = mclockFace(applicationContext, 176f, 176f) { key ->
                switchMap[key]?.isChecked == true
            }
            preview.removeAllViews()
            val view = face.apply(applicationContext, preview)
            preview.addView(
                view,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        switchMap.forEach { (key, sw) ->
            sw.isChecked = mclockOn(this, appWidgetId, key)
            sw.setOnCheckedChangeListener { _, _ -> refreshPreview() }
        }
        refreshPreview()

        findViewById<MaterialButton>(R.id.config_save).setOnClickListener {
            val editor = mclockPrefs(this).edit()
            switchMap.forEach { (key, sw) -> editor.putBoolean("$key$appWidgetId", sw.isChecked) }
            editor.apply()

            renderMClock(this, AppWidgetManager.getInstance(this), appWidgetId)
            setResult(
                RESULT_OK,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
            )
            finish()
        }
    }
}
