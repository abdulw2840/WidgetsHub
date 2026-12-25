package com.widgetshub.app.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.lifecycle.coroutineScope
import com.google.android.material.button.MaterialButtonToggleGroup
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.root.RootRingerManager
import kotlinx.coroutines.launch

/**
 * Shared Material 3 Expressive chrome for every widget settings sheet (opened by long-pressing a
 * widget → Settings, or from the app): scrim, slide-up sheet, header, "Open app" link, insets.
 */
object ConfigChrome {

    private val EMPHASIZED_DECELERATE = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)

    fun install(activity: AppCompatActivity, titleRes: Int, iconRes: Int) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        val root = activity.findViewById<View>(R.id.config_root)
        val sheet = activity.findViewById<View>(R.id.config_sheet)
        val density = activity.resources.displayMetrics.density

        activity.findViewById<TextView>(R.id.config_title)?.setText(titleRes)
        activity.findViewById<ImageView>(R.id.config_icon)?.setImageResource(iconRes)
        activity.findViewById<View>(R.id.config_open_app)?.setOnClickListener {
            activity.startActivity(
                Intent(activity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
            activity.finish()
        }

        // Tap on the scrim closes the sheet; taps inside the sheet stay inside.
        root.setOnClickListener { activity.finish() }
        sheet.isClickable = true

        // Comfortable width on tablets and in landscape.
        val screenWdp = activity.resources.configuration.screenWidthDp
        if (screenWdp > 600) {
            sheet.updateLayoutParams { width = (560 * density).toInt() }
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime(),
            )
            v.updatePadding(
                left = bars.left,
                top = bars.top + (24 * density).toInt(),
                right = bars.right,
                bottom = bars.bottom,
            )
            insets
        }

        root.alpha = 0f
        root.animate().alpha(1f).setDuration(180L).start()
        sheet.translationY = 96f * density
        sheet.animate()
            .translationY(0f)
            .setInterpolator(EMPHASIZED_DECELERATE)
            .setDuration(420L)
            .start()
    }

    fun widgetId(activity: Activity): Int = activity.intent?.extras?.getInt(
        AppWidgetManager.EXTRA_APPWIDGET_ID,
        AppWidgetManager.INVALID_APPWIDGET_ID,
    ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

    fun finishSaved(activity: Activity, appWidgetId: Int) {
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            activity.setResult(
                Activity.RESULT_OK,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
            )
        }
        activity.finish()
    }

    fun bindTheme(group: MaterialButtonToggleGroup, autoId: Int, lightId: Int, darkId: Int) {
        group.check(
            when (WidgetPrefs.getRingerTheme(group.context)) {
                WidgetPrefs.THEME_LIGHT -> lightId
                WidgetPrefs.THEME_DARK -> darkId
                else -> autoId
            },
        )
    }

    /** Saves the shared light/dark choice. Returns true if it changed (all widgets need a redraw). */
    fun saveTheme(group: MaterialButtonToggleGroup, lightId: Int, darkId: Int): Boolean {
        val mode = when (group.checkedButtonId) {
            lightId -> WidgetPrefs.THEME_LIGHT
            darkId -> WidgetPrefs.THEME_DARK
            else -> WidgetPrefs.THEME_AUTO
        }
        val changed = WidgetPrefs.getRingerTheme(group.context) != mode
        WidgetPrefs.setRingerTheme(group.context, mode)
        return changed
    }

    /** Shows a status line with a leading check (ready) or info (needs something) icon. */
    fun showStatus(view: TextView, ready: Boolean, text: CharSequence) {
        view.text = text
        val icon = androidx.core.content.ContextCompat.getDrawable(
            view.context,
            if (ready) R.drawable.ic_ui_check else R.drawable.ic_ui_info,
        )?.mutate()
        val color = com.google.android.material.color.MaterialColors.getColor(
            view,
            if (ready) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOnSurfaceVariant,
        )
        icon?.setTint(color)
        val size = (20 * view.resources.displayMetrics.density).toInt()
        icon?.setBounds(0, 0, size, size)
        view.setCompoundDrawablesRelative(icon, null, null, null)
    }

    /** Checks root on its own (no button) and reports the result to [onState]. */
    fun watchRoot(activity: AppCompatActivity, onState: (Boolean) -> Unit) {
        val manager = RootRingerManager.get(activity)
        onState(manager.isRootActive())
        activity.lifecycle.coroutineScope.launch {
            val active = manager.refreshRootState()
            if (!activity.isFinishing) onState(active)
        }
    }
}
