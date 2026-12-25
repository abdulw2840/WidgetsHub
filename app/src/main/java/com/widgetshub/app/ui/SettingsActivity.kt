package com.widgetshub.app.ui

import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.coroutineScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.widgetshub.app.BuildConfig
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.root.RootRingerManager
import com.widgetshub.app.widgets.PermissionPromptActivity
import com.widgetshub.app.widgets.WidgetAppearanceHelper
import com.widgetshub.app.widgets.WidgetRenderExecutor
import kotlinx.coroutines.launch

/** App settings: icon visibility, shared widget options, access status, about. */
class SettingsActivity : AppCompatActivity() {

    private lateinit var rowRoot: SettingRow
    private lateinit var rowDnd: SettingRow
    private lateinit var rowUsage: SettingRow
    private lateinit var rowWrite: SettingRow
    private lateinit var scroll: View

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        findViewById<MaterialToolbar>(R.id.settings_toolbar).setNavigationOnClickListener { finish() }
        scroll = findViewById(R.id.settings_scroll)
        val basePad = scroll.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            v.updatePadding(bottom = basePad + insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom)
            insets
        }

        // App icon
        val rowIcon = SettingRow(findViewById(R.id.row_icon_visible))
        rowIcon.set(R.drawable.ic_ui_eye, R.string.settings_icon_title, getString(R.string.settings_icon_summary))
        rowIcon.switch.visibility = View.VISIBLE
        rowIcon.switch.isChecked = LauncherIcon.isVisible(this)
        rowIcon.root.setOnClickListener { rowIcon.switch.toggle() }
        var reverting = false
        rowIcon.switch.setOnCheckedChangeListener { button, checked ->
            if (reverting) return@setOnCheckedChangeListener
            fun revert() {
                reverting = true
                button.isChecked = !checked
                reverting = false
            }
            fun apply() {
                if (LauncherIcon.setVisible(this, checked)) {
                    Snackbar.make(
                        scroll,
                        if (checked) R.string.settings_icon_shown else R.string.settings_icon_hidden,
                        Snackbar.LENGTH_LONG,
                    ).show()
                } else {
                    revert()
                    Snackbar.make(scroll, R.string.settings_icon_failed, Snackbar.LENGTH_LONG).show()
                }
            }
            if (checked) {
                apply()
            } else {
                MaterialAlertDialogBuilder(this)
                    .setIcon(R.drawable.ic_ui_eye)
                    .setTitle(R.string.settings_icon_hide_title)
                    .setMessage(R.string.settings_icon_hide_body)
                    .setPositiveButton(R.string.settings_icon_hide_action) { _, _ -> apply() }
                    .setNegativeButton(android.R.string.cancel) { _, _ -> revert() }
                    .setOnCancelListener { revert() }
                    .show()
            }
        }

        // Shared widget options
        val rowHaptics = SettingRow(findViewById(R.id.row_haptics))
        rowHaptics.set(R.drawable.ic_ui_vibration, R.string.ringer_config_haptics, getString(R.string.settings_haptics_summary))
        rowHaptics.switch.visibility = View.VISIBLE
        rowHaptics.switch.isChecked = WidgetPrefs.isRingerHapticsEnabled(this)
        rowHaptics.root.setOnClickListener { rowHaptics.switch.toggle() }
        rowHaptics.switch.setOnCheckedChangeListener { _, checked ->
            WidgetPrefs.setRingerHapticsEnabled(this, checked)
        }

        val rowTheme = SettingRow(findViewById(R.id.row_theme))
        rowTheme.set(R.drawable.ic_ui_dark, R.string.config_theme_label, getString(R.string.settings_theme_summary))
        rowTheme.root.background = null
        val themeGroup = findViewById<MaterialButtonToggleGroup>(R.id.settings_theme_group)
        ConfigChrome.bindTheme(themeGroup, R.id.settings_theme_auto, R.id.settings_theme_light, R.id.settings_theme_dark)
        themeGroup.addOnButtonCheckedListener { group, _, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            if (ConfigChrome.saveTheme(group, R.id.settings_theme_light, R.id.settings_theme_dark)) {
                val app = applicationContext
                WidgetRenderExecutor.launchRender { WidgetAppearanceHelper.refreshAllWidgets(app) }
            }
        }

        // Access
        rowRoot = SettingRow(findViewById(R.id.row_root))
        rowDnd = SettingRow(findViewById(R.id.row_dnd))
        rowUsage = SettingRow(findViewById(R.id.row_usage))
        rowWrite = SettingRow(findViewById(R.id.row_write))
        rowDnd.set(R.drawable.ic_ringer_silent, R.string.settings_dnd_title, getString(R.string.settings_dnd_summary))
        rowUsage.set(R.drawable.ic_boost_bolt, R.string.settings_usage_title, getString(R.string.settings_usage_summary))
        rowWrite.set(R.drawable.ic_toggles_rotate, R.string.settings_write_title, getString(R.string.settings_write_summary))
        rowDnd.action.setOnClickListener { open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
        rowUsage.action.setOnClickListener { open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        rowWrite.action.setOnClickListener {
            open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        }

        // About
        SettingRow(findViewById(R.id.row_about))
            .set(R.drawable.ic_ui_info, R.string.about_title, getString(R.string.settings_about_summary, BuildConfig.VERSION_NAME))
            .onClick { startActivity(Intent(this, AboutActivity::class.java)) }
    }

    override fun onResume() {
        super.onResume()
        val manager = RootRingerManager.get(this)
        bindAccess(manager.isRootActive())
        lifecycle.coroutineScope.launch { bindAccess(manager.refreshRootState()) }
    }

    private fun bindAccess(root: Boolean) {
        rowRoot.set(
            R.drawable.ic_ui_shield,
            R.string.settings_root_title,
            getString(if (root) R.string.settings_root_on else R.string.settings_root_off),
        )
        rowRoot.root.background = null
        rowRoot.value.visibility = View.VISIBLE
        rowRoot.value.setText(if (root) R.string.state_active else R.string.state_not_granted)

        val dnd = getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true
        bindPermission(rowDnd, dnd)
        bindPermission(rowUsage, PermissionPromptActivity.hasUsageStatsPermission(this))
        bindPermission(rowWrite, Settings.System.canWrite(this))
    }

    private fun bindPermission(row: SettingRow, granted: Boolean) {
        row.value.visibility = if (granted) View.VISIBLE else View.GONE
        row.value.setText(R.string.state_allowed)
        row.action.visibility = if (granted) View.GONE else View.VISIBLE
        row.action.setText(R.string.action_allow)
        row.root.background = null
    }

    private fun open(intent: Intent) {
        val ok = runCatching { startActivity(intent) }.isSuccess
        if (!ok) Snackbar.make(scroll, R.string.perm_settings_unavailable, Snackbar.LENGTH_LONG).show()
    }

}
