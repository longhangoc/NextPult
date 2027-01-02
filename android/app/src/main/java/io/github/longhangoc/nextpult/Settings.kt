package io.github.longhangoc.nextpult

import android.app.LocaleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val SOURCE = "https://github.com/longhangoc/NextPult"

@Composable
private fun PageColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) { content() }
}

@Composable
private fun Item(icon: ImageVector, title: String, detail: String? = null, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
        leadingContent = { IconTile(icon) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.padding(start = 16.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
        Panel { content() }
    }
}

/** The whole row is the switch, so it is easy to hit and read aloud as one. */
@Composable
private fun Toggle(icon: ImageVector, title: String, detail: String?, on: Boolean, change: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
        leadingContent = { IconTile(icon) },
        trailingContent = { Switch(on, null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(on, role = Role.Switch, onValueChange = change),
    )
}

fun MainActivity.browse(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { message = url }
}

@Composable
fun SettingsMenu(activity: MainActivity, go: (Page) -> Unit) = PageColumn {
    Panel {
        if (activity.store.role == "recv") {
            Item(ImageVector.vectorResource(R.drawable.ic_server), stringResource(R.string.guide), stringResource(R.string.guide_detail)) { go(Page.GUIDE) }
        }
        Item(Icons.Filled.Settings, stringResource(R.string.app_settings), stringResource(R.string.app_settings_detail)) { go(Page.APP) }
        Item(Icons.Filled.Info, stringResource(R.string.about), stringResource(R.string.about_detail)) { go(Page.ABOUT) }
        Item(ImageVector.vectorResource(R.drawable.ic_download), stringResource(R.string.update_app), stringResource(R.string.update_detail)) { checkForUpdate(activity) }
        Item(ImageVector.vectorResource(R.drawable.ic_code), stringResource(R.string.source_code), "longhangoc/NextPult") { activity.browse(SOURCE) }
        Item(Icons.AutoMirrored.Filled.List, stringResource(R.string.libraries), stringResource(R.string.libraries_detail)) { go(Page.LIBRARIES) }
    }
}

@Composable
fun AppSettings(activity: MainActivity, tick: Int) = PageColumn {
    val store = activity.store
    val role = remember(tick) { store.role }
    val theme = remember(tick) { store.theme }
    val wallpaper = remember(tick) { store.dynamicColor }
    val url = remember(tick) { store.workerUrl }
    val paired = remember(tick) { store.target() != null }
    var changing by rememberSaveable { mutableStateOf(false) }
    var showCode by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(activity.connected) { changing = false }

    Group(stringResource(R.string.appearance)) {
        val choices = listOf("system" to stringResource(R.string.theme_system), "light" to stringResource(R.string.theme_light), "dark" to stringResource(R.string.theme_dark))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp)) {
            choices.forEachIndexed { i, (value, label) ->
                SegmentedButton(
                    selected = theme == value,
                    onClick = { store.theme = value },
                    shape = SegmentedButtonDefaults.itemShape(i, choices.size),
                ) { Text(label) }
            }
        }
        if (Build.VERSION.SDK_INT >= 31) {
            Toggle(ImageVector.vectorResource(R.drawable.ic_palette), stringResource(R.string.wallpaper_colors), null, wallpaper) { store.dynamicColor = it }
        }
    }

    if (Build.VERSION.SDK_INT >= 33) {
        Group(stringResource(R.string.language)) {
            val locales = activity.getSystemService(LocaleManager::class.java)
            val current = locales.applicationLocales.toLanguageTags().substringBefore('-')
            // Each language is written in itself, so it can be found from either one.
            val choices = listOf("" to stringResource(R.string.theme_system), "en" to "English", "vi" to "Tiếng Việt")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp)) {
                choices.forEachIndexed { i, (tag, label) ->
                    SegmentedButton(
                        selected = current == tag,
                        onClick = { locales.applicationLocales = LocaleList.forLanguageTags(tag) },
                        shape = SegmentedButtonDefaults.itemShape(i, choices.size),
                    ) { Text(label) }
                }
            }
        }
    }

    if (role == "recv") {
        Group(stringResource(R.string.connection)) {
            Item(ImageVector.vectorResource(R.drawable.ic_qr), stringResource(R.string.pairing_code), stringResource(if (showCode) R.string.tap_to_hide else R.string.show_qr)) { showCode = !showCode }
            if (paired) Item(Icons.Filled.Check, stringResource(R.string.check_connection), stringResource(if (activity.busy) R.string.checking else R.string.check_detail)) { activity.checkConnection() }
            url?.let { WorkerLink(stringResource(R.string.server), it, Modifier.padding(horizontal = 16.dp)) }
            Item(ImageVector.vectorResource(R.drawable.ic_server), stringResource(R.string.change_server)) { changing = !changing }
        }
        if (showCode && url != null) PairingCode(activity, tick, url)
        if (changing) ServerForm(activity, "") // empty, or the field would reveal the hidden address
    }
    if (role == "send") {
        Group(stringResource(R.string.connection)) {
            Item(ImageVector.vectorResource(R.drawable.ic_qr), stringResource(R.string.pair_other)) { activity.pair() }
            if (paired) Item(Icons.Filled.Check, stringResource(R.string.check_connection), stringResource(if (activity.busy) R.string.checking else R.string.check_detail)) { activity.checkConnection() }
            val wake = remember(tick) { store.wakeForReply }
            Toggle(ImageVector.vectorResource(R.drawable.ic_screen), stringResource(R.string.wake_reply), stringResource(R.string.wake_reply_detail), wake) { store.wakeForReply = it }
        }
    }

    Group(stringResource(R.string.permissions)) {
        Item(Icons.Filled.Notifications, stringResource(R.string.notifications), stringResource(R.string.notifications_detail)) { activity.openNotificationSettings() }
        if (role == "send") {
            Item(Icons.Filled.Lock, stringResource(R.string.notification_access)) { activity.openListenerSettings() }
        }
        val unrestricted = remember(tick) { activity.ignoresBatteryLimits() }
        Item(ImageVector.vectorResource(R.drawable.ic_battery), stringResource(R.string.background), stringResource(if (unrestricted) R.string.allowed else R.string.not_allowed)) {
            if (!unrestricted) activity.openBatteryRequest()
        }
    }

    if (role != null) {
        Group(stringResource(R.string.data)) {
            if (role == "recv") {
                Item(Icons.Filled.Delete, stringResource(R.string.clear_history)) {
                    activity.question = activity.getString(R.string.confirm_clear) to { History.clear(activity) }
                }
            }
            Item(Icons.Filled.Person, stringResource(R.string.change_role), stringResource(if (role == "send") R.string.is_sender else R.string.is_receiver)) {
                activity.question = activity.getString(R.string.confirm_role) to { store.role = null }
            }
        }
    }
}

@Composable
fun About(activity: MainActivity) = PageColumn {
    val version = remember { activity.packageManager.getPackageInfo(activity.packageName, 0).versionName }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AppMark(88.dp)
        Spacer(Modifier.height(12.dp))
        Text("NextPult", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.version_n, version.orEmpty()), color = MaterialTheme.colorScheme.outline)
    }
    Section {
        Text(stringResource(R.string.about_text))
    }
    Section {
        Text(stringResource(R.string.privacy), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.privacy_e2e))
        Text(stringResource(R.string.privacy_history))
    }
}

private class Library(val name: String, val licence: String, val url: String)

@Composable
private fun libraries() = listOf(
    Library("Jetpack Compose, Material 3, Material Icons", "Apache 2.0", "https://developer.android.com/jetpack/compose"),
    Library("AndroidX Activity", "Apache 2.0", "https://developer.android.com/jetpack/androidx/releases/activity"),
    Library("AndroidX WorkManager", "Apache 2.0", "https://developer.android.com/jetpack/androidx/releases/work"),
    Library(stringResource(R.string.lib_kotlin), "Apache 2.0", "https://github.com/Kotlin/kotlinx.coroutines"),
    Library("Firebase Cloud Messaging", stringResource(R.string.lib_firebase), "https://github.com/firebase/firebase-android-sdk"),
    Library("Google code scanner", stringResource(R.string.lib_scanner), "https://developers.google.com/ml-kit/vision/barcode-scanning/code-scanner"),
    Library("ZXing core", "Apache 2.0", "https://github.com/zxing/zxing"),
    Library(stringResource(R.string.lib_qr), "MIT", "https://github.com/kazuhikoarase/qrcode-generator"),
)

@Composable
fun Libraries(activity: MainActivity) = PageColumn {
    Panel {
        libraries().forEach { library ->
            Item(Icons.AutoMirrored.Filled.List, library.name, library.licence) { activity.browse(library.url) }
        }
    }
}
