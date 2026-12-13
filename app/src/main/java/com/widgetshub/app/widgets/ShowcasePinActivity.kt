package com.widgetshub.app.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * Internal non-exported helper activity (launchable via ADB/root shell) that iterates through
 * all installed WidgetsHub providers and invokes the official AppWidgetManager.requestPinAppWidget API.
 */
class ShowcasePinActivity : AppCompatActivity() {

    private val providers = mutableListOf<ComponentName>()
    private var cursor = 0
    private var filterProvider: String? = null

    private val pinnedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            cursor++
            requestNext()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        filterProvider = intent.getStringExtra(EXTRA_ONLY_CLASS)

        val mgr = AppWidgetManager.getInstance(this)
        val installed = mgr.getInstalledProvidersForPackage(packageName, null)
            .map { it.provider }
            .filter { cn -> filterProvider == null || cn.className.endsWith(filterProvider!!) }
        providers.addAll(installed)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !mgr.isRequestPinAppWidgetSupported || providers.isEmpty()) {
            finish()
            return
        }

        ContextCompat.registerReceiver(
            this,
            pinnedReceiver,
            IntentFilter(ACTION_PINNED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        requestNext()
    }

    private fun requestNext() {
        if (cursor >= providers.size) {
            finish()
            return
        }
        val mgr = AppWidgetManager.getInstance(this)
        val callbackIntent = Intent(ACTION_PINNED).setPackage(packageName)
        val pi = PendingIntent.getBroadcast(
            this,
            cursor,
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val accepted = mgr.requestPinAppWidget(providers[cursor], null, pi)
        if (!accepted) {
            cursor++
            requestNext()
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(pinnedReceiver) }
        super.onDestroy()
    }

    companion object {
        private const val ACTION_PINNED = "com.widgetshub.app.ACTION_SHOWCASE_PINNED"
        const val EXTRA_ONLY_CLASS = "only_class"
    }
}
