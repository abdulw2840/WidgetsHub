package com.widgetshub.app.ui

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.coroutineScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar
import com.widgetshub.app.R
import com.widgetshub.app.root.RootRingerManager
import com.widgetshub.app.update.Updates
import com.widgetshub.app.widgets.PermissionPromptActivity
import kotlinx.coroutines.launch

/** First-start flow: what each permission is for (all optional), then the channel and update reminders. */
class OnboardingActivity : AppCompatActivity() {

    private class PermCard(val root: View) {
        val icon: ImageView = root.findViewById(R.id.perm_icon)
        val title: TextView = root.findViewById(R.id.perm_title)
        val forWhat: TextView = root.findViewById(R.id.perm_for)
        val reason: TextView = root.findViewById(R.id.perm_reason)
        val state: TextView = root.findViewById(R.id.perm_state)
        val action: MaterialButton = root.findViewById(R.id.perm_action)

        fun set(iconRes: Int, titleRes: Int, forRes: Int, reasonRes: Int) {
            icon.setImageResource(iconRes)
            title.setText(titleRes)
            forWhat.setText(forRes)
            reason.setText(reasonRes)
        }

        fun bind(granted: Boolean, grantedText: Int, missingText: Int, showAction: Boolean) {
            state.setText(if (granted) grantedText else missingText)
            val iconRes = if (granted) R.drawable.ic_ui_check else R.drawable.ic_ui_info
            val ic = ContextCompat.getDrawable(state.context, iconRes)?.mutate()
            ic?.setTint(MaterialColors.getColor(state, com.google.android.material.R.attr.colorOnSecondaryContainer))
            val size = (18 * state.resources.displayMetrics.density).toInt()
            ic?.setBounds(0, 0, size, size)
            state.setCompoundDrawablesRelative(ic, null, null, null)
            action.visibility = if (!granted && showAction) View.VISIBLE else View.GONE
            state.visibility = if (!granted && showAction) View.GONE else View.VISIBLE
        }
    }

    private lateinit var dnd: PermCard
    private lateinit var usage: PermCard
    private lateinit var write: PermCard
    private lateinit var root: PermCard
    private lateinit var stepPerms: View
    private lateinit var stepDone: View
    private lateinit var next: MaterialButton
    private lateinit var back: MaterialButton
    private var onDoneStep = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding)

        val scroll = findViewById<View>(R.id.onboarding_scroll)
        val bar = findViewById<View>(R.id.onboarding_bar)
        val barPad = bar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.onboarding_root)) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            scroll.updatePadding(top = sys.top)
            bar.updatePadding(bottom = barPad + sys.bottom)
            insets
        }

        stepPerms = findViewById(R.id.step_permissions)
        stepDone = findViewById(R.id.step_done)
        next = findViewById(R.id.onb_next)
        back = findViewById(R.id.onb_back)

        dnd = PermCard(findViewById(R.id.perm_dnd))
        usage = PermCard(findViewById(R.id.perm_usage))
        write = PermCard(findViewById(R.id.perm_write))
        root = PermCard(findViewById(R.id.perm_root))
        dnd.set(R.drawable.ic_ui_dnd, R.string.settings_dnd_title, R.string.onb_for_ringer, R.string.onb_reason_dnd)
        usage.set(R.drawable.ic_ui_chart, R.string.settings_usage_title, R.string.onb_for_boost, R.string.onb_reason_usage)
        write.set(R.drawable.ic_ui_rotate, R.string.settings_write_title, R.string.onb_for_toggles, R.string.onb_reason_write)
        root.set(R.drawable.ic_ui_shield, R.string.onb_root_title, R.string.onb_for_root, R.string.onb_reason_root)
        dnd.action.setOnClickListener { open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
        usage.action.setOnClickListener { open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        write.action.setOnClickListener {
            open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        }

        findViewById<MaterialButton>(R.id.onb_join).setOnClickListener {
            if (!Links.open(this, Links.TELEGRAM)) {
                Snackbar.make(stepDone, R.string.link_no_app, Snackbar.LENGTH_LONG).show()
            }
        }
        val updates = findViewById<MaterialSwitch>(R.id.onb_updates)
        updates.isChecked = Updates.autoCheck(this)

        next.setOnClickListener {
            if (!onDoneStep) {
                showStep(done = true)
            } else {
                Updates.setAutoCheck(this, updates.isChecked)
                Updates.markChoiceShown(this)
                markDone(this)
                finish()
            }
        }
        back.setOnClickListener { showStep(done = false) }
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (onDoneStep) showStep(done = false) else finish()
                }
            },
        )
    }

    private fun showStep(done: Boolean) {
        onDoneStep = done
        val (show, hide) = if (done) stepDone to stepPerms else stepPerms to stepDone
        hide.visibility = View.GONE
        show.alpha = 0f
        show.translationX = (if (done) 48f else -48f) * resources.displayMetrics.density
        show.visibility = View.VISIBLE
        show.animate().alpha(1f).translationX(0f).setDuration(280L).start()
        findViewById<View>(R.id.onboarding_scroll).scrollTo(0, 0)
        next.setText(if (done) R.string.onb_start else R.string.onb_continue)
        back.visibility = if (done) View.VISIBLE else View.INVISIBLE
    }

    override fun onResume() {
        super.onResume()
        bindStates(RootRingerManager.get(this).isRootActive())
        lifecycle.coroutineScope.launch { bindStates(RootRingerManager.get(this@OnboardingActivity).refreshRootState()) }
    }

    private fun bindStates(rootActive: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        dnd.bind(nm?.isNotificationPolicyAccessGranted == true, R.string.state_allowed, R.string.state_not_allowed, true)
        usage.bind(PermissionPromptActivity.hasUsageStatsPermission(this), R.string.state_allowed, R.string.state_not_allowed, true)
        write.bind(Settings.System.canWrite(this), R.string.state_allowed, R.string.state_not_allowed, true)
        root.bind(rootActive, R.string.state_active, R.string.onb_root_not_detected, false)
    }

    private fun open(intent: Intent) {
        if (runCatching { startActivity(intent) }.isFailure) {
            Snackbar.make(stepPerms, R.string.perm_settings_unavailable, Snackbar.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val KEY_DONE = "onboarding_done_v1"

        fun isDone(context: Context): Boolean =
            context.getSharedPreferences("app_ui", Context.MODE_PRIVATE).getBoolean(KEY_DONE, false)

        fun markDone(context: Context) {
            context.getSharedPreferences("app_ui", Context.MODE_PRIVATE).edit().putBoolean(KEY_DONE, true).apply()
        }
    }
}
