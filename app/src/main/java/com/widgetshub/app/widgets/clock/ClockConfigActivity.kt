package com.widgetshub.app.widgets.clock

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetAppearanceHelper
import com.widgetshub.app.widgets.WidgetRenderExecutor
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

/** Widget configuration screen for Digital Clock reachable via launcher Widget Settings. */
class ClockConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var selectedFontId = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setContentView(R.layout.activity_clock_config)

        selectedFontId = WidgetPrefs.getClockFont(this, appWidgetId)
        val btnPickFont = findViewById<MaterialButton>(R.id.btn_clock_pick_font)
        fun refreshFontButton() {
            val font = ClockFontCatalog.ClockFont.fromId(selectedFontId)
            btnPickFont.text = getString(R.string.clock_font_summary, font.title, font.styleTag)
            btnPickFont.typeface = ClockFontCatalog.loadTypeface(this, font)
        }
        refreshFontButton()
        btnPickFont.setOnClickListener {
            showFontPickerDialog { fontId ->
                selectedFontId = fontId
                refreshFontButton()
            }
        }

        val switchDate = findViewById<MaterialSwitch>(R.id.switch_clock_date)
        switchDate.isChecked = WidgetPrefs.isClockShowDate(this)
        val appearance = WidgetAppearanceHelper.bind(this, appWidgetId)

        findViewById<MaterialButton>(R.id.btn_save_clock).setOnClickListener {
            WidgetPrefs.setClockFont(this, selectedFontId, appWidgetId)
            WidgetPrefs.setClockShowDate(this, switchDate.isChecked)
            WidgetAppearanceHelper.save(this, appearance)
            if (appearance.switchApplyAll.isChecked) {
                WidgetRenderExecutor.launchRender {
                    WidgetAppearanceHelper.refreshAllWidgets(applicationContext)
                }
            } else {
                ClockWidgetProvider.updateAll(this)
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

    private fun showFontPickerDialog(onPicked: (Int) -> Unit) {
        val fonts = ClockFontCatalog.ClockFont.entries
        val adapter = object : ArrayAdapter<ClockFontCatalog.ClockFont>(
            this,
            android.R.layout.simple_list_item_2,
            android.R.id.text1,
            fonts,
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = convertView ?: LayoutInflater.from(context)
                    .inflate(android.R.layout.simple_list_item_2, parent, false)
                val font = fonts[position]
                val tf = ClockFontCatalog.loadTypeface(context, font)
                val t1 = view.findViewById<TextView>(android.R.id.text1)
                val t2 = view.findViewById<TextView>(android.R.id.text2)
                t1.text = "10:42  •  ${font.title}"
                t1.typeface = tf
                t1.textSize = 18f
                t2.text = if (font.id == selectedFontId) "${font.styleTag}  (Selected)" else font.styleTag
                t2.textSize = 12f
                return view
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.clock_config_font)
            .setAdapter(adapter) { _, which ->
                onPicked(fonts[which].id)
            }
            .show()
    }
}
