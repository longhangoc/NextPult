package io.github.longhangoc.nextpult

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

private const val LATEST = "https://api.github.com/repos/longhangoc/NextPult/releases/latest"

private fun connect(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
    connectTimeout = 15_000
    readTimeout = 30_000
    setRequestProperty("User-Agent", "NextPult")
}

/** What the update popup shows. Kept outside the activity so rotating the screen does not lose a download. */
object Updater {
    var available by mutableStateOf<Release?>(null)
    var downloading by mutableStateOf(false)
        private set
    var progress by mutableStateOf<Int?>(null) // percent, null while the size is unknown
        private set
    var failure by mutableStateOf<String?>(null)

    // Android itself refuses an APK that is not signed with the installed app's key.
    fun download(context: Context, release: Release) {
        if (downloading) return
        downloading = true
        progress = null
        failure = null
        thread {
            runCatching { install(context.applicationContext, release) }
                .onSuccess { available = null }
                .onFailure { failure = it.message ?: it.toString() }
            downloading = false
        }
    }

    private fun install(context: Context, release: Release) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                val http = connect(release.apkUrl)
                if (http.responseCode != 200) error(context.getString(R.string.download_failed_code, http.responseCode))
                val total = http.contentLengthLong
                session.openWrite("nextpult.apk", 0, -1).use { out ->
                    http.inputStream.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            done += read
                            progress = percent(done, total)
                        }
                    }
                    session.fsync(out)
                }
                // Mutable so the installer can attach the result; the target is explicit and not exported.
                val status = PendingIntent.getBroadcast(
                    context, id, Intent(context, InstallReceiver::class.java),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                session.commit(status.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }
}

private fun latestRelease(context: Context): Release {
    val http = connect(LATEST)
    // 404 covers both "no release yet" and a private repository.
    if (http.responseCode != 200) error(context.getString(R.string.no_release, http.responseCode))
    return parseRelease(http.inputStream.bufferedReader().readText()) ?: error(context.getString(R.string.no_apk))
}

private fun Context.version() = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()

/** Run when the app opens: shows the popup for a newer version and stays silent otherwise, also offline. */
fun checkForUpdateQuietly(context: Context) {
    val current = context.version()
    thread {
        runCatching { latestRelease(context.applicationContext) }.onSuccess { if (isNewer(it.version, current)) Updater.available = it }
    }
}

fun checkForUpdate(activity: MainActivity) {
    val current = activity.version()
    activity.runBusy {
        val release = latestRelease(activity)
        activity.runOnUiThread {
            if (isNewer(release.version, current)) {
                Updater.available = release
            } else {
                activity.message = activity.getString(R.string.up_to_date, current)
            }
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") // the typed getter needs API 33
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> context.show(
                "update", context.getString(R.string.install_failed),
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: context.getString(R.string.code_n, status),
            )
        }
    }
}
