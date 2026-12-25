package com.widgetshub.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Shows or hides the WidgetsHub icon in the app drawer by toggling the launcher alias.
 * The app itself stays reachable from every widget's settings sheet and from App info.
 */
object LauncherIcon {

    private const val ALIAS_CLASS = "com.widgetshub.app.ui.LauncherAlias"

    private fun alias(context: Context) = ComponentName(context.packageName, ALIAS_CLASS)

    fun isVisible(context: Context): Boolean {
        val state = context.packageManager.getComponentEnabledSetting(alias(context))
        return state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }

    /** Returns true when the launcher alias now matches [visible]. */
    fun setVisible(context: Context, visible: Boolean): Boolean {
        val pm = context.packageManager
        runCatching {
            pm.setComponentEnabledSetting(
                alias(context),
                if (visible) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                },
                PackageManager.DONT_KILL_APP,
            )
        }
        return isVisible(context) == visible
    }
}
