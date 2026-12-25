package com.widgetshub.app.ui

import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.coroutineScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.snackbar.Snackbar
import com.widgetshub.app.BuildConfig
import com.widgetshub.app.R
import com.widgetshub.app.update.Updates
import kotlinx.coroutines.launch

/** About: version and updates, the Telegram channel, source, privacy and credits. */
class AboutActivity : AppCompatActivity() {

    private lateinit var scroll: View
    private lateinit var rowCheck: SettingRow
    private var checking = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)
        findViewById<MaterialToolbar>(R.id.about_toolbar).setNavigationOnClickListener { finish() }
        scroll = findViewById(R.id.about_scroll)
        val basePad = scroll.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            v.updatePadding(bottom = basePad + insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom)
            insets
        }
        findViewById<TextView>(R.id.about_version).text = getString(R.string.settings_version_summary, BuildConfig.VERSION_NAME)

        // Updates
        rowCheck = SettingRow(findViewById(R.id.row_check)).set(R.drawable.ic_ui_update, R.string.about_check, null)
        rowCheck.onClick { checkNow() }
        val rowReminders = SettingRow(findViewById(R.id.row_reminders))
            .set(R.drawable.ic_ui_bell, R.string.onb_updates, getString(R.string.about_reminders_summary))
        rowReminders.switch.visibility = View.VISIBLE
        rowReminders.switch.isChecked = Updates.autoCheck(this)
        rowReminders.onClick { rowReminders.switch.toggle() }
        rowReminders.switch.setOnCheckedChangeListener { _, on ->
            Updates.setAutoCheck(this, on)
            Updates.markChoiceShown(this)
        }

        // Community
        SettingRow(findViewById(R.id.row_telegram))
            .set(R.drawable.ic_ui_send, R.string.about_telegram, getString(R.string.about_telegram_summary, Links.TELEGRAM_HANDLE))
            .onClick { openLink(Links.TELEGRAM) }
        SettingRow(findViewById(R.id.row_github))
            .set(R.drawable.ic_ui_code, R.string.settings_source_title, getString(R.string.settings_source_summary))
            .onClick { openLink(Links.REPO) }
        SettingRow(findViewById(R.id.row_issue))
            .set(R.drawable.ic_ui_bug, R.string.about_issue, getString(R.string.about_issue_summary))
            .onClick { openLink(Links.ISSUES) }

        // Privacy and credits
        SettingRow(findViewById(R.id.row_privacy))
            .set(R.drawable.ic_ui_shield, R.string.settings_privacy_title, getString(R.string.settings_privacy_summary))
            .static()
        SettingRow(findViewById(R.id.row_weather))
            .set(R.drawable.ic_ui_cloud, R.string.about_weather_credit, getString(R.string.about_weather_credit_summary))
            .onClick { openLink(Links.OPEN_METEO) }
        SettingRow(findViewById(R.id.row_fonts))
            .set(R.drawable.ic_ui_font, R.string.about_fonts, getString(R.string.about_fonts_summary))
            .static()
        SettingRow(findViewById(R.id.row_libs))
            .set(R.drawable.ic_ui_heart, R.string.about_libraries, getString(R.string.about_libraries_summary))
            .static()
    }

    override fun onResume() {
        super.onResume()
        Updates.load(this)
        bindCheckRow(null)
    }

    private fun bindCheckRow(message: String?) {
        val available = Updates.available.value
        val summary = when {
            checking -> getString(R.string.about_checking)
            message != null -> message
            available != null -> getString(R.string.about_update_ready, available.version)
            Updates.lastCheck(this) > 0 -> getString(
                R.string.about_last_checked,
                DateUtils.getRelativeTimeSpanString(Updates.lastCheck(this)).toString(),
            )
            else -> getString(R.string.about_never_checked)
        }
        rowCheck.setSummary(summary)
        rowCheck.value.visibility = if (available != null && !checking) View.VISIBLE else View.GONE
        rowCheck.value.setText(R.string.about_new)
    }

    private fun checkNow() {
        val ready = Updates.available.value
        if (ready != null && !checking) {
            UpdateDialog.show(this, ready)
            return
        }
        if (checking) return
        checking = true
        bindCheckRow(null)
        lifecycle.coroutineScope.launch {
            val result = Updates.check(this@AboutActivity)
            checking = false
            when (result) {
                is Updates.Result.Newer -> {
                    bindCheckRow(null)
                    UpdateDialog.show(this@AboutActivity, result.release)
                }
                is Updates.Result.UpToDate -> bindCheckRow(getString(R.string.about_up_to_date, BuildConfig.VERSION_NAME))
                is Updates.Result.Failed -> bindCheckRow(result.reason)
            }
        }
    }

    private fun openLink(url: String) {
        if (!Links.open(this, url)) Snackbar.make(scroll, R.string.link_no_app, Snackbar.LENGTH_LONG).show()
    }
}
