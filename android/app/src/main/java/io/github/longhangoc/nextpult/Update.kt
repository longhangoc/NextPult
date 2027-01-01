package io.github.longhangoc.nextpult

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

private const val LATEST = "https://api.github.com/repos/longhangoc/NextPult/releases/latest"

private fun connect(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
    connectTimeout = 15_000
    readTimeout = 30_000
    setRequestProperty("User-Agent", "NextPult")
}

fun checkForUpdate(activity: MainActivity) {
    val current = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName.orEmpty()
    activity.runBusy {
        val http = connect(LATEST)
        // 404 covers both "no release yet" and a private repository.
        if (http.responseCode != 200) error("chưa có bản phát hành công khai (mã ${http.responseCode})")
        val release = parseRelease(http.inputStream.bufferedReader().readText()) ?: error("bản phát hành không có file APK")
        activity.runOnUiThread {
            if (!isNewer(release.version, current)) {
                activity.message = "Bạn đang dùng bản mới nhất ($current)."
            } else {
                activity.question = "Có bản ${release.version}. Tải và cài đặt?" to { download(activity, release) }
            }
        }
    }
}

// Android itself refuses an APK that is not signed with the installed app's key.
private fun download(activity: MainActivity, release: Release) = activity.runBusy {
    val context = activity.applicationContext
    val installer = context.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
    params.setAppPackageName(context.packageName)
    val id = installer.createSession(params)
    try {
        installer.openSession(id).use { session ->
            val http = connect(release.apkUrl)
            if (http.responseCode != 200) error("tải thất bại (mã ${http.responseCode})")
            session.openWrite("nextpult.apk", 0, -1).use { out ->
                http.inputStream.use { it.copyTo(out) }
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
                "update", "Không cài được bản cập nhật",
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "mã $status",
            )
        }
    }
}
