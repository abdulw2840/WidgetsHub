package com.widgetshub.app.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.coroutineScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.widgetshub.app.R
import com.widgetshub.app.root.RootRingerManager
import com.widgetshub.app.update.Updates
import kotlinx.coroutines.launch

/** WidgetsHub home: every widget, grouped from Basic to Advanced, with live previews. */
class MainActivity : AppCompatActivity() {

    private lateinit var adapter: CatalogAdapter
    private lateinit var list: RecyclerView
    private var refreshPreviewsOnResume = false
    private var pendingPinTitle: Int = 0
    private var updateShownThisRun = false

    private val pinnedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val title = pendingPinTitle
            if (title != 0) {
                Snackbar.make(list, getString(R.string.pin_added, getString(title)), Snackbar.LENGTH_LONG).show()
            }
            list.postDelayed({ refreshStatus(probeRoot = false) }, 600L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<MaterialToolbar>(R.id.toolbar).setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_settings -> {
                    startActivity(Intent(this, SettingsActivity::class.java))
                    true
                }
                R.id.action_about -> {
                    startActivity(Intent(this, AboutActivity::class.java))
                    true
                }
                else -> false
            }
        }

        list = findViewById(R.id.catalog_list)
        adapter = CatalogAdapter(
            context = this,
            scope = lifecycle.coroutineScope,
            onAdd = ::pinWidget,
            onSettings = { family ->
                family.settings?.let {
                    refreshPreviewsOnResume = true
                    startActivity(Intent(this, it))
                }
            },
        )
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        list.setHasFixedSize(false)

        if (savedInstanceState == null && !OnboardingActivity.isDone(this)) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }

        val basePad = list.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(list) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(bottom = basePad + bars.bottom)
            insets
        }
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            pinnedReceiver,
            IntentFilter(ACTION_PINNED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onStop() {
        runCatching { unregisterReceiver(pinnedReceiver) }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (refreshPreviewsOnResume) {
            refreshPreviewsOnResume = false
            adapter.invalidatePreviews()
        }
        refreshStatus(probeRoot = true)
        if (OnboardingActivity.isDone(this)) checkForUpdate()
    }

    /** Once a day at most (and only if reminders are on), then offers the update once per version. */
    private fun checkForUpdate() {
        lifecycle.coroutineScope.launch {
            Updates.checkIfDue(this@MainActivity)
            val release = Updates.available.value ?: return@launch
            if (updateShownThisRun || Updates.postponed(this@MainActivity) == release.version) return@launch
            updateShownThisRun = true
            UpdateDialog.show(this@MainActivity, release)
        }
    }

    private fun refreshStatus(probeRoot: Boolean) {
        val manager = RootRingerManager.get(this)
        adapter.updateStatus(manager.isRootActive(), WidgetCatalog.totalPlaced(this))
        if (!probeRoot) return
        lifecycle.coroutineScope.launch {
            val root = manager.refreshRootState()
            adapter.updateStatus(root, WidgetCatalog.totalPlaced(this@MainActivity))
        }
    }

    private fun pinWidget(family: WidgetFamily, variant: WidgetVariant) {
        val mgr = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, variant.provider)
        pendingPinTitle = family.titleRes
        val supported = runCatching { mgr.isRequestPinAppWidgetSupported }.getOrDefault(false)
        val accepted = supported && runCatching {
            val callback = PendingIntent.getBroadcast(
                this,
                family.id.ordinal,
                Intent(ACTION_PINNED).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            mgr.requestPinAppWidget(provider, null, callback)
        }.getOrDefault(false)
        if (!accepted) {
            MaterialAlertDialogBuilder(this)
                .setIcon(R.drawable.ic_ui_widgets)
                .setTitle(R.string.pin_manual_title)
                .setMessage(getString(R.string.pin_manual_body, getString(family.titleRes)))
                .setPositiveButton(R.string.ok, null)
                .show()
        }
    }

    companion object {
        private const val ACTION_PINNED = "com.widgetshub.app.ACTION_WIDGET_PINNED"
    }
}
