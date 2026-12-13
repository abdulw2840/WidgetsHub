package com.widgetshub.app.widgets.toggles

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Unexported receiver executing Torch, Auto-Rotate, and Caffeine widget taps. */
class QuickTogglesActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val slot = when (intent.action) {
            BaseQuickTogglesWidgetProvider.ACTION_TOGGLE_TORCH -> QuickTogglesController.SLOT_TORCH
            BaseQuickTogglesWidgetProvider.ACTION_TOGGLE_ROTATE -> QuickTogglesController.SLOT_ROTATE
            BaseQuickTogglesWidgetProvider.ACTION_TOGGLE_CAFFEINE -> QuickTogglesController.SLOT_CAFFEINE
            else -> return
        }
        val pendingResult = goAsync()
        QuickTogglesController.toggleWithAnimation(context, slot) {
            pendingResult.finish()
        }
    }
}
