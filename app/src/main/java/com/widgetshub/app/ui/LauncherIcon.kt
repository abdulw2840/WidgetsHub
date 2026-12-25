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

    /**
     * Shows or hides the drawer icon. The change is applied WITHOUT DONT_KILL_APP on purpose:
     * Android then restarts the app and tells the launcher about the change right away. With
     * DONT_KILL_APP the notification is deferred and many launchers keep showing a dead icon
     * that opens App info. The app process ends as soon as this call succeeds.
     */
    fun setVisible(context: Context, visible: Boolean): Boolean {
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                alias(context),
                if (visible) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                },
                0,
            )
        }
        return isVisible(context) == visible
    }
}
