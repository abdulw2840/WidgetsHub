package com.widgetshub.app.widgets.mclock

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.widgetshub.app.R

val MCLOCK_OPTIONS = listOf(
    "square" to "Square shape",
    "ampm" to "AM / PM",
    "day" to "Day",
    "date" to "Date",
    "zone" to "Time zone",
    "seconds" to "Seconds",
)

fun mclockPrefs(c: Context) = c.getSharedPreferences("mclock", Context.MODE_PRIVATE)
fun mclockOn(c: Context, id: Int, key: String) =
    mclockPrefs(c).getBoolean("$key$id", key != "seconds" && key != "square")

/** Builds an analog clock face for a w x h (dp) widget. Every size is a fraction of the face side. */
fun mclockFace(c: Context, w: Float, h: Float, on: (String) -> Boolean): RemoteViews {
    val d = c.resources.displayMetrics.density
    val s = (minOf(w, h) * 0.96f).coerceAtLeast(40f)
    val v = RemoteViews(c.packageName, R.layout.mclk_analog)
    val px = (((w - s) / 2).coerceAtLeast(0f) * d).toInt()
    val py = (((h - s) / 2).coerceAtLeast(0f) * d).toInt()
    v.setViewPadding(android.R.id.background, px, py, px, py)
    v.setImageViewResource(
        R.id.mclk_bg,
        if (on("square")) R.drawable.mclk_bg_square else R.drawable.mclk_bg_circle,
    )
    fun text(view: Int, show: Boolean, size: Float, f12: String, f24: String = f12) {
        v.setViewVisibility(view, if (show) View.VISIBLE else View.GONE)
        v.setTextViewTextSize(view, TypedValue.COMPLEX_UNIT_DIP, s * size)
        v.setCharSequence(view, "setFormat12Hour", f12)
        v.setCharSequence(view, "setFormat24Hour", f24)
    }
    val label = 0.072f
    // Small faces drop secondary labels so they stay readable without crowding the center pin
    text(R.id.mclk_day, on("day") && s >= 110, label, "EEE")
    text(R.id.mclk_date, on("date") && s >= 110, label, "d MMM")
    text(R.id.mclk_zone, on("zone") && s >= 125, 0.068f, "zzz")
    text(R.id.mclk_ampm, on("ampm") && !DateFormat.is24HourFormat(c), label, "a", "")

    val inset = (s * (if (s < 120f) 0.19f else 0.22f) * d).toInt()
    v.setViewPadding(R.id.mclk_top, 0, inset, 0, 0)
    v.setViewPadding(R.id.mclk_bottom, 0, 0, 0, inset)
    if (Build.VERSION.SDK_INT >= 31) {
        val hand = if (on("seconds")) Icon.createWithResource(c, R.drawable.mclk_second) else null
        v.setIcon(R.id.mclk_analog, "setSecondHand", hand)
    }
    return v
}

fun renderMClock(c: Context, m: AppWidgetManager, id: Int) {
    val o = m.getAppWidgetOptions(id)
    val alarmIntent = Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val click = PendingIntent.getActivity(
        c,
        id,
        alarmIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    fun face(w: Float, h: Float) = mclockFace(c, w, h) { mclockOn(c, id, it) }
        .also { it.setOnClickPendingIntent(android.R.id.background, click) }
    fun dim(key: String) = o.getInt(key).takeIf { it > 0 }?.toFloat() ?: 150f

    @Suppress("DEPRECATION")
    val sizes = if (Build.VERSION.SDK_INT >= 31) {
        o.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
    } else {
        null
    }

    val views = if (Build.VERSION.SDK_INT >= 31 && !sizes.isNullOrEmpty()) {
        RemoteViews(sizes.associateWith { face(it.width, it.height) })
    } else {
        RemoteViews(
            face(dim(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), dim(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)),
            face(dim(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), dim(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)),
        )
    }
    m.updateAppWidget(id, views)
}

class AnalogMClockProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val changed = listOf(
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
        )
        if (intent.action in changed) {
            val m = AppWidgetManager.getInstance(context)
            onUpdate(context, m, m.getAppWidgetIds(ComponentName(context, javaClass)))
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        appWidgetIds.forEach { renderMClock(context, appWidgetManager, it) }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        renderMClock(context, appWidgetManager, appWidgetId)

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val editor = mclockPrefs(context).edit()
        appWidgetIds.forEach { id -> MCLOCK_OPTIONS.forEach { editor.remove("${it.first}$id") } }
        editor.apply()
    }
}
