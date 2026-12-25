package com.widgetshub.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Shows or hides the WidgetsHub icon in the app drawer.
 *
 * The launcher alias is declared disabled in the manifest. Shown = explicitly enabled, hidden =
 * back at its (disabled) default. That is the only way to hide an icon for real: if a launcher
 * activity is declared enabled and then disabled by code, Android keeps a "synthetic" icon that
 * opens App info. The app stays reachable from any widget's settings and from App info.
 */
object LauncherIcon {

    private const val ALIAS_CLASS = "com.widgetshub.app.ui.LauncherAlias"
    private const val PREFS = "app_ui"
    private const val KEY_CHOICE = "icon_choice"
    private const val UNDECIDED = 0
    private const val VISIBLE = 1
    private const val HIDDEN = 2

    private fun alias(context: Context) = ComponentName(context.packageName, ALIAS_CLASS)

    private fun state(context: Context): Int =
        context.packageManager.getComponentEnabledSetting(alias(context))

    private fun remember(context: Context, choice: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_CHOICE, choice).apply()
    }

    private fun choice(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_CHOICE, UNDECIDED)

    fun isVisible(context: Context): Boolean =
        state(context) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    /** Returns true when the icon now matches [visible]. */
    fun setVisible(context: Context, visible: Boolean): Boolean {
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                alias(context),
                if (visible) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                },
                PackageManager.DONT_KILL_APP,
            )
        }
        val ok = isVisible(context) == visible
        if (ok) remember(context, if (visible) VISIBLE else HIDDEN)
        return ok
    }

    /**
     * Runs at every app start. First run (or an update from a build whose alias was enabled by
     * default) shows the icon; an icon someone hid with the older mechanism becomes properly hidden.
     */
    fun reconcile(context: Context) {
        runCatching {
            val pm = context.packageManager
            when (state(context)) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> remember(context, VISIBLE)
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> {
                    // Hidden with the old method (which left a dead App info icon behind).
                    pm.setComponentEnabledSetting(
                        alias(context),
                        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                        PackageManager.DONT_KILL_APP,
                    )
                    remember(context, HIDDEN)
                }
                else -> if (choice(context) != HIDDEN) {
                    pm.setComponentEnabledSetting(
                        alias(context),
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP,
                    )
                    remember(context, VISIBLE)
                }
            }
        }
    }
}
