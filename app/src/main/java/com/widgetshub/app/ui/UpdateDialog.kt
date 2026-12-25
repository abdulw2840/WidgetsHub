package com.widgetshub.app.ui

import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.coroutineScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.widgetshub.app.BuildConfig
import com.widgetshub.app.R
import com.widgetshub.app.update.UpdateInstaller
import com.widgetshub.app.update.Updates
import kotlinx.coroutines.launch

/** "WidgetsHub X is out" dialog: release notes, download progress and the install step. */
object UpdateDialog {

    fun show(activity: AppCompatActivity, release: Updates.Release) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_update, null)
        val versions = view.findViewById<TextView>(R.id.update_versions)
        val notes = view.findViewById<TextView>(R.id.update_notes)
        val progress = view.findViewById<LinearProgressIndicator>(R.id.update_progress)
        val status = view.findViewById<TextView>(R.id.update_status)
        versions.text = activity.getString(R.string.update_versions, BuildConfig.VERSION_NAME, release.version)
        val lines = Updates.noteLines(release.notes)
        notes.text = if (lines.isEmpty()) activity.getString(R.string.update_no_notes) else lines.joinToString("\n")

        var collectorJob: kotlinx.coroutines.Job? = null
        val dialog = MaterialAlertDialogBuilder(activity)
            .setIcon(R.drawable.ic_ui_update)
            .setTitle(activity.getString(R.string.update_title, release.version))
            .setView(view)
            .setPositiveButton(R.string.update_install, null)
            .setNegativeButton(R.string.update_later) { _, _ -> Updates.postpone(activity, release.version) }
            .setNeutralButton(R.string.update_github) { _, _ -> Links.open(activity, release.page) }
            .create()
        dialog.setOnShowListener {
            val install = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            if (release.apkUrl == null) install.setText(R.string.update_github)
            install.setOnClickListener {
                if (release.apkUrl == null) {
                    Links.open(activity, release.page)
                    dialog.dismiss()
                } else {
                    UpdateInstaller.start(activity, release, activity.lifecycle.coroutineScope)
                }
            }
            val collector = activity.lifecycle.coroutineScope.launch {
                UpdateInstaller.state.collect { st ->
                    if (!dialog.isShowing) return@collect
                    when (st) {
                        UpdateInstaller.State.Idle -> {
                            progress.visibility = View.GONE
                            status.visibility = View.GONE
                            install.isEnabled = true
                        }
                        is UpdateInstaller.State.Downloading -> {
                            install.isEnabled = false
                            progress.visibility = View.VISIBLE
                            status.visibility = View.VISIBLE
                            if (st.total > 0) {
                                progress.isIndeterminate = false
                                progress.setProgressCompat(((st.done * 100) / st.total).toInt(), true)
                                status.text = activity.getString(R.string.update_downloading, mb(st.done), mb(st.total))
                            } else {
                                progress.isIndeterminate = true
                                status.text = activity.getString(R.string.update_downloading_unknown, mb(st.done))
                            }
                        }
                        UpdateInstaller.State.Installing -> {
                            install.isEnabled = false
                            progress.visibility = View.VISIBLE
                            progress.isIndeterminate = true
                            status.visibility = View.VISIBLE
                            status.setText(R.string.update_installing)
                        }
                        is UpdateInstaller.State.Failed -> {
                            install.isEnabled = true
                            install.setText(R.string.update_retry)
                            progress.visibility = View.GONE
                            status.visibility = View.VISIBLE
                            status.text = st.message
                        }
                    }
                }
            }
            collectorJob = collector
        }
        dialog.setOnDismissListener { collectorJob?.cancel() }
        UpdateInstaller.clearFailure()
        dialog.show()
    }

    private fun mb(bytes: Long): String = String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576.0)
}
