package com.widgetshub.app.ui

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import com.widgetshub.app.BuildConfig
import com.widgetshub.app.R

/**
 * Gives the launcher's widget picker previews that match the real widgets (Android 15+),
 * instead of the static layouts shipped in the APK. Runs once per app version, off the main thread.
 */
object WidgetPreviewPublisher {

    private const val KEY = "widget_previews_version"

    fun publishIfNeeded(context: Context) {
        if (Build.VERSION.SDK_INT < 35) return
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("app_ui", Context.MODE_PRIVATE)
        if (prefs.getInt(KEY, 0) == BuildConfig.VERSION_CODE) return
        if (publish(app)) prefs.edit().putInt(KEY, BuildConfig.VERSION_CODE).apply()
    }

    @RequiresApi(35)
    private fun publish(context: Context): Boolean {
        val mgr = AppWidgetManager.getInstance(context) ?: return false
        var allOk = true
        WidgetCatalog.families.forEach { family ->
            family.variants.forEach { variant ->
                val preview = WidgetPreviews.render(context, family, variant.style)
                val views = when (preview) {
                    is WidgetPreviews.Preview.Image ->
                        RemoteViews(context.packageName, R.layout.widget_preview_image).apply {
                            setImageViewBitmap(R.id.preview_bitmap, preview.bitmap)
                        }
                    is WidgetPreviews.Preview.Views -> preview.views
                    null -> null
                }
                if (views == null) {
                    allOk = false
                    return@forEach
                }
                val done = runCatching {
                    mgr.setWidgetPreview(
                        ComponentName(context, variant.provider),
                        AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                        views,
                    )
                }
                if (done.isFailure) allOk = false
            }
        }
        return allOk
    }
}
