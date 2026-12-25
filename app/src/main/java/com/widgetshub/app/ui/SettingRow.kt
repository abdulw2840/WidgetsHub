package com.widgetshub.app.ui

import android.view.View
import android.widget.ImageView
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.widgetshub.app.R

/** One row of item_setting_row: icon, title, summary and an optional switch, value chip or button. */
class SettingRow(val root: View) {
    val icon: ImageView = root.findViewById(R.id.row_icon)
    val title: TextView = root.findViewById(R.id.row_title)
    val summary: TextView = root.findViewById(R.id.row_summary)
    val switch: MaterialSwitch = root.findViewById(R.id.row_switch)
    val value: TextView = root.findViewById(R.id.row_value)
    val action: MaterialButton = root.findViewById(R.id.row_action)

    fun set(iconRes: Int, titleRes: Int, summary: CharSequence?): SettingRow {
        icon.setImageResource(iconRes)
        title.setText(titleRes)
        setSummary(summary)
        return this
    }

    fun setSummary(text: CharSequence?) {
        summary.text = text
        summary.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    /** Rows without a tap action shouldn't ripple. */
    fun static(): SettingRow {
        root.background = null
        root.isClickable = false
        return this
    }

    fun onClick(block: () -> Unit): SettingRow {
        root.setOnClickListener { block() }
        return this
    }
}
