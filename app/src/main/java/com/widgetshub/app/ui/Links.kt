package com.widgetshub.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Public links shown in the app. */
object Links {
    const val TELEGRAM = "https://t.me/filexFM"
    const val TELEGRAM_HANDLE = "@filexFM"
    const val REPO = "https://github.com/abdulw2840/WidgetsHub"
    const val ISSUES = "$REPO/issues/new"
    const val OPEN_METEO = "https://open-meteo.com/"

    /** Opens [url]; returns false when nothing on the phone can open it. */
    fun open(context: Context, url: String): Boolean =
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
}
