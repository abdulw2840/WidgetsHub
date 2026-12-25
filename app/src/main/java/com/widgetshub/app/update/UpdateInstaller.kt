package com.widgetshub.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Downloads a release APK and hands it to Android's installer. Before that it checks the file is
 * WidgetsHub, newer than this copy, and signed with the same key, so a swapped download can never
 * be installed. Widgets and settings stay, because it is a normal in-place update.
 */
object UpdateInstaller {
    sealed interface State {
        data object Idle : State
        data class Downloading(val done: Long, val total: Long) : State
        data object Installing : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    fun start(context: Context, release: Updates.Release, scope: CoroutineScope) {
        val url = release.apkUrl ?: run {
            _state.value = State.Failed("This release has no APK to download")
            return
        }
        if (job?.isActive == true) return
        val app = context.applicationContext
        job = scope.launch(Dispatchers.IO) {
            try {
                val file = download(app, url, release.apkSize)
                verify(app, file)
                _state.value = State.Installing
                install(app, file)
            } catch (e: CancellationException) {
                _state.value = State.Idle
                throw e
            } catch (e: Exception) {
                _state.value = State.Failed(e.message ?: "The update couldn't be installed")
            }
        }
    }

    fun cancel() {
        job?.cancel()
        _state.value = State.Idle
    }

    /** Forget an earlier failure so a fresh dialog starts clean (a running download is kept). */
    fun clearFailure() {
        if (_state.value is State.Failed) _state.value = State.Idle
    }

    internal fun report(state: State) {
        _state.value = state
    }

    private suspend fun download(context: Context, url: String, expected: Long): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "widgetshub-update.apk")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "WidgetsHub")
        }
        try {
            if (conn.responseCode !in 200..299) throw IOException("Download failed (error ${conn.responseCode})")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: expected
            _state.value = State.Downloading(0, total)
            conn.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var shown = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done - shown > 128 * 1024) {
                            shown = done
                            _state.value = State.Downloading(done, total)
                        }
                    }
                    if (total > 0 && done != total) throw IOException("The download was cut short. Try again.")
                }
            }
        } finally {
            conn.disconnect()
        }
        return file
    }

    @Suppress("DEPRECATION")
    private fun verify(context: Context, file: File) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(file.path, flags)
            ?: throw IOException("The downloaded file isn't a valid app")
        if (archive.packageName != context.packageName) throw IOException("The download isn't WidgetsHub")
        val installed = pm.getPackageInfo(context.packageName, flags)
        if (versionOf(archive) <= versionOf(installed)) throw IOException("The download isn't newer than this version")
        val theirs = signers(archive)
        val ours = signers(installed)
        if (theirs.isEmpty() || ours.isEmpty() || theirs != ours) {
            throw IOException("The download isn't signed by the WidgetsHub developer, so it wasn't installed")
        }
    }

    @Suppress("DEPRECATION")
    private fun versionOf(p: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun signers(p: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else p.signatures
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.orEmpty().map { s -> md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    private fun install(context: Context, file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        val session = installer.openSession(id)
        var committed = false
        try {
            session.openWrite("widgetshub.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out, 256 * 1024) }
                session.fsync(out)
            }
            val intent = Intent(context, UpdateResultReceiver::class.java).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
            committed = true
        } finally {
            if (!committed) runCatching { session.abandon() }
            session.close()
        }
    }
}

/** Receives the installer's answer; opens Android's confirm screen when it needs the user. */
class UpdateResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { runCatching { context.startActivity(it) } }
            }
            PackageInstaller.STATUS_SUCCESS -> UpdateInstaller.report(UpdateInstaller.State.Idle)
            PackageInstaller.STATUS_FAILURE_ABORTED -> UpdateInstaller.report(UpdateInstaller.State.Idle)
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "error $status"
                UpdateInstaller.report(
                    UpdateInstaller.State.Failed(
                        if (msg.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") || msg.contains("signatures do not match", true)) {
                            "The installed copy is signed differently. Uninstall it, then install the new version."
                        } else {
                            "Install failed: $msg"
                        },
                    ),
                )
            }
        }
    }
}
