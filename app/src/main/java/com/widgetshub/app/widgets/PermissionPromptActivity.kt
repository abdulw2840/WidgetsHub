package com.widgetshub.app.widgets

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.coroutineScope
import com.google.android.material.button.MaterialButton
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.root.RootRingerManager
import com.widgetshub.app.ui.ConfigChrome
import com.widgetshub.app.widgets.boost.BaseBoostWidgetProvider
import com.widgetshub.app.widgets.boost.BoostActionReceiver
import com.widgetshub.app.widgets.ringer.BaseRingerModeWidgetProvider
import com.widgetshub.app.widgets.ringer.RingerModeController
import com.widgetshub.app.widgets.toggles.BaseQuickTogglesWidgetProvider
import kotlinx.coroutines.launch

/**
 * Permission sheet shown when a widget action needs access the app doesn't have yet:
 * Do Not Disturb (Ringer Silent), Usage access (Boost), Modify system settings (Quick Toggles).
 * There is no root button: root is checked automatically when this opens and when you come back
 * from another app, so granting it in your root manager is enough.
 */
class PermissionPromptActivity : AppCompatActivity() {

    private var mode: String = MODE_RINGER_DND
    private var launchedSettings = false
    private var completed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = intent?.getStringExtra(EXTRA_MODE) ?: MODE_RINGER_DND
        setContentView(R.layout.activity_permission_prompt)
        ConfigChrome.install(this, R.string.app_name, R.drawable.ic_ui_shield)

        val tvTitle = findViewById<TextView>(R.id.tv_perm_title)
        val tvBody = findViewById<TextView>(R.id.tv_perm_body)
        val btnPrimary = findViewById<MaterialButton>(R.id.btn_perm_primary)
        val btnSecondary = findViewById<MaterialButton>(R.id.btn_perm_secondary)
        val btnDismiss = findViewById<MaterialButton>(R.id.btn_perm_dismiss)

        when (mode) {
            MODE_RINGER_DND -> setupRingerPrompt(tvTitle, tvBody, btnPrimary, btnSecondary, btnDismiss)
            MODE_TOGGLES_WRITE -> setupTogglesPrompt(tvTitle, tvBody, btnPrimary, btnSecondary, btnDismiss)
            else -> setupBoostPrompt(tvTitle, tvBody, btnPrimary, btnSecondary, btnDismiss)
        }
    }

    private fun setupRingerPrompt(
        tvTitle: TextView,
        tvBody: TextView,
        btnPrimary: MaterialButton,
        btnSecondary: MaterialButton,
        btnDismiss: MaterialButton,
    ) {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm?.isNotificationPolicyAccessGranted == true || RootRingerManager.get(this).isRootActive()) {
            applySilentAndFinish()
            return
        }
        tvTitle.setText(R.string.perm_ringer_title)
        tvBody.setText(R.string.perm_ringer_body)
        btnPrimary.setText(R.string.perm_ringer_allow_dnd)
        btnPrimary.setOnClickListener {
            launchedSettings = true
            openOrToast(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
        btnSecondary.visibility = View.GONE
        btnDismiss.setText(android.R.string.cancel)
        btnDismiss.setOnClickListener { finish() }
    }

    private fun setupBoostPrompt(
        tvTitle: TextView,
        tvBody: TextView,
        btnPrimary: MaterialButton,
        btnSecondary: MaterialButton,
        btnDismiss: MaterialButton,
    ) {
        tvTitle.setText(R.string.perm_boost_title)
        tvBody.setText(R.string.perm_boost_body)
        btnPrimary.setText(R.string.perm_boost_grant_usage)
        btnPrimary.setOnClickListener {
            launchedSettings = true
            openOrToast(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        btnSecondary.visibility = View.VISIBLE
        btnSecondary.setText(R.string.perm_boost_storage_cleaner)
        btnSecondary.setOnClickListener {
            val manageStorage = Intent(StorageManager.ACTION_MANAGE_STORAGE)
            val target = if (manageStorage.resolveActivity(packageManager) != null) {
                manageStorage
            } else {
                Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            }
            runCatching { startActivity(target) }
            finish()
        }
        btnDismiss.setText(R.string.perm_boost_basic_only)
        btnDismiss.setOnClickListener {
            WidgetPrefs.setBoostNonRootPromptDismissed(this, true)
            runBoostAndFinish()
        }
    }

    private fun setupTogglesPrompt(
        tvTitle: TextView,
        tvBody: TextView,
        btnPrimary: MaterialButton,
        btnSecondary: MaterialButton,
        btnDismiss: MaterialButton,
    ) {
        tvTitle.setText(R.string.perm_toggles_title)
        tvBody.setText(R.string.perm_toggles_body)
        btnPrimary.setText(R.string.perm_toggles_grant_write)
        btnPrimary.setOnClickListener {
            launchedSettings = true
            openOrToast(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        }
        btnSecondary.visibility = View.GONE
        btnDismiss.setText(android.R.string.cancel)
        btnDismiss.setOnClickListener {
            WidgetPrefs.setTogglesWritePromptDismissed(this, true)
            finish()
        }
    }

    private fun openOrToast(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, R.string.perm_settings_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        if (completed) return
        val cameBack = launchedSettings
        launchedSettings = false

        if (cameBack) {
            when (mode) {
                MODE_RINGER_DND -> {
                    if (getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true) {
                        applySilentAndFinish()
                        return
                    }
                }
                MODE_BOOST_ACCESS -> if (hasUsageStatsPermission(this)) {
                    runBoostAndFinish()
                    return
                }
                MODE_TOGGLES_WRITE -> if (Settings.System.canWrite(this)) {
                    refreshTogglesAndFinish()
                    return
                }
            }
        }

        // Root is picked up on its own: if it's granted now, finish the original action.
        lifecycle.coroutineScope.launch {
            if (!RootRingerManager.get(this@PermissionPromptActivity).refreshRootState()) return@launch
            if (completed || isFinishing) return@launch
            when (mode) {
                MODE_RINGER_DND -> applySilentAndFinish()
                MODE_BOOST_ACCESS -> {
                    WidgetPrefs.setBoostNonRootPromptDismissed(this@PermissionPromptActivity, false)
                    runBoostAndFinish()
                }
                MODE_TOGGLES_WRITE -> refreshTogglesAndFinish()
            }
        }
    }

    private fun runBoostAndFinish() {
        completed = true
        sendBroadcast(
            Intent(this, BoostActionReceiver::class.java).apply {
                action = BaseBoostWidgetProvider.ACTION_RUN_BOOST
            },
        )
        finish()
    }

    private fun refreshTogglesAndFinish() {
        completed = true
        WidgetRenderExecutor.launchRender {
            BaseQuickTogglesWidgetProvider.updateAllActive(applicationContext)
        }
        finish()
    }

    private fun applySilentAndFinish() {
        completed = true
        WidgetRenderExecutor.launchRender {
            BaseRingerModeWidgetProvider.updateAllActive(applicationContext)
        }
        RingerModeController.applyWithAnimation(
            context = this,
            targetIndex = RingerModeController.INDEX_SILENT,
        )
        finish()
    }

    companion object {
        const val EXTRA_MODE = "perm_mode"
        const val MODE_RINGER_DND = "ringer_dnd"
        const val MODE_BOOST_ACCESS = "boost_access"
        const val MODE_TOGGLES_WRITE = "toggles_write"

        fun createIntent(context: Context, mode: String): Intent {
            return Intent(context, PermissionPromptActivity::class.java).apply {
                putExtra(EXTRA_MODE, mode)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }

        fun hasUsageStatsPermission(context: Context): Boolean {
            val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
            val mode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            }
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
