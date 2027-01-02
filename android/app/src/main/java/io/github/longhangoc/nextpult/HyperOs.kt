package io.github.longhangoc.nextpult

import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings

const val GOOGLE = "com.google.android.gms"
const val PLAY_STORE = "com.android.vending"

private const val OP_AUTOSTART = 10008 // Xiaomi's own, in no public list

fun isXiaomi() = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)

/** The apps HyperOS does not freeze while the screen is off. Null when this phone does not tell. */
fun neverFrozen(context: Context): Set<String>? {
    if (!isXiaomi()) return null
    return runCatching { Settings.System.getString(context.contentResolver, "MILLET_NO_RESTRICT_APP") }.getOrNull()?.let(::parseApps)
}

fun parseApps(list: String): Set<String> = list.split(',').map { it.trim() }.filterTo(mutableSetOf()) { it.isNotEmpty() }

/** True only when the phone clearly says so; unknown counts as fine. */
fun autostartOff(context: Context): Boolean = isXiaomi() && runCatching {
    AppOpsManager::class.java.getMethod("checkOpNoThrow", Int::class.java, Int::class.java, String::class.java)
        .invoke(context.getSystemService(AppOpsManager::class.java), OP_AUTOSTART, Process.myUid(), context.packageName) == AppOpsManager.MODE_IGNORED
}.getOrDefault(false)

fun autostartPage() = listOf(
    Intent("miui.intent.action.OP_AUTO_START"),
    Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
)

/** HyperOS's own battery page of an app, with the choice "No restrictions". */
fun batteryPage(pkg: String, name: String) = listOf(
    Intent("miui.intent.action.HIDDEN_APPS_CONFIG_ACTIVITY"),
    Intent().setComponent(ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")),
).onEach { it.putExtra("package_name", pkg).putExtra("package_label", name) }

/** Opens the first of these pages that this phone has. */
fun Context.openAny(pages: List<Intent>): Boolean = pages.any {
    try {
        startActivity(it)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

/**
 * Makes Google Play services test its connection now, notice a dead one and reconnect.
 * None of this is documented, so it may do nothing. HyperOS freezes Play services, which kills that connection;
 * its receiver for the first message below thaws the named app, and option -1 changes nothing else.
 */
fun nudgeGoogle(context: Context) {
    fun send(intent: Intent, to: String) = runCatching {
        context.sendBroadcast(intent.setPackage(to).addFlags(Intent.FLAG_RECEIVER_FOREGROUND))
    }
    if (isXiaomi()) {
        send(Intent("com.xiaomi.mipush.REFRESH_WHITE_LIST_ACTION").putExtra("pkgName", GOOGLE).putExtra("option", -1), "android")
    }
    for (name in listOf("GCM_RECONNECT", "GTALK_HEARTBEAT", "MCS_HEARTBEAT")) {
        send(Intent("com.google.android.intent.action.$name"), GOOGLE)
    }
}
