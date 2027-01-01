package io.github.longhangoc.nextpult

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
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
import androidx.compose.ui.unit.dp

private const val SOURCE = "https://github.com/longhangoc/NextPult"

@Composable
private fun PageColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
private fun Item(icon: ImageVector, title: String, detail: String? = null, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.padding(start = 12.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
        Card(Modifier.fillMaxWidth()) { Column { content() } }
    }
}

private fun MainActivity.browse(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { message = url }
}

@Composable
fun SettingsMenu(activity: MainActivity, go: (Page) -> Unit) = PageColumn {
    Card(Modifier.fillMaxWidth()) {
        Item(Icons.Filled.Settings, "Cài đặt ứng dụng", "Giao diện, kết nối, quyền, dữ liệu") { go(Page.APP) }
        Item(Icons.Filled.Info, "Giới thiệu", "NextPult làm gì và bảo vệ dữ liệu ra sao") { go(Page.ABOUT) }
        Item(Icons.Filled.Refresh, "Cập nhật ứng dụng", "Tải bản mới từ GitHub") { checkForUpdate(activity) }
        Item(Icons.Filled.Share, "Mã nguồn trên GitHub", "longhangoc/NextPult") { activity.browse(SOURCE) }
        Item(Icons.AutoMirrored.Filled.List, "Thư viện đi kèm", "Mã nguồn mở và dịch vụ đang dùng") { go(Page.LIBRARIES) }
    }
}

@Composable
fun AppSettings(activity: MainActivity, tick: Int) = PageColumn {
    val store = activity.store
    val role = remember(tick) { store.role }
    val theme = remember(tick) { store.theme }
    val wallpaper = remember(tick) { store.dynamicColor }
    val url = remember(tick) { store.workerUrl }
    var changing by rememberSaveable { mutableStateOf(false) }
    var showCode by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(activity.connected) { changing = false }

    Group("Giao diện") {
        val choices = listOf("system" to "Hệ thống", "light" to "Sáng", "dark" to "Tối")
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                ListItem(
                    headlineContent = { Text("Màu theo hình nền") },
                    trailingContent = { Switch(wallpaper, { store.dynamicColor = it }) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }

    if (role == "recv") {
        Group("Kết nối") {
            Item(Icons.Filled.Search, "Mã ghép đôi", if (showCode) "Bấm để ẩn" else "Hiện mã QR cho máy gửi") { showCode = !showCode }
            url?.let { WorkerLink("Máy chủ", it, Modifier.padding(horizontal = 16.dp)) }
            Item(Icons.Filled.Refresh, "Đổi máy chủ") { changing = !changing }
        }
        if (showCode && url != null) PairingCode(activity, tick, url)
        if (changing) ServerForm(activity, "") // empty, or the field would reveal the hidden address
    }
    if (role == "send") {
        Group("Kết nối") {
            Item(Icons.Filled.Search, "Ghép với máy khác") { activity.pair() }
        }
    }

    Group("Quyền") {
        Item(Icons.Filled.Notifications, "Thông báo", "Âm thanh, màn hình khoá") { activity.openNotificationSettings() }
        if (role == "send") {
            Item(Icons.Filled.Settings, "Đọc thông báo") { activity.openListenerSettings() }
        }
        val unrestricted = remember(tick) { activity.ignoresBatteryLimits() }
        Item(Icons.Filled.Build, "Chạy nền", if (unrestricted) "Đã cho phép" else "Chưa cho phép") {
            if (!unrestricted) activity.openBatteryRequest()
        }
    }

    if (role != null) {
        Group("Dữ liệu") {
            if (role == "recv") {
                Item(Icons.Filled.Delete, "Xoá lịch sử thông báo") {
                    activity.question = "Xoá toàn bộ lịch sử thông báo?" to { History.clear(activity) }
                }
            }
            Item(Icons.Filled.Person, "Đổi vai trò", if (role == "send") "Đang là máy gửi" else "Đang là máy nhận") {
                activity.question = "Đổi vai trò của máy này?" to { store.role = null }
            }
        }
    }
}

@Composable
fun About(activity: MainActivity) = PageColumn {
    val version = remember { activity.packageManager.getPackageInfo(activity.packageName, 0).versionName }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        AppMark(96.dp)
        Text("NextPult", style = MaterialTheme.typography.headlineMedium)
        Text("Phiên bản $version", color = MaterialTheme.colorScheme.outline)
    }
    Section {
        Text("Chuyển thông báo từ máy Android này sang máy khác, và trả lời tin nhắn từ xa.")
    }
    Section {
        Text("Quyền riêng tư", style = MaterialTheme.typography.titleMedium)
        Text("Nội dung được mã hoá đầu cuối bằng khoá chỉ hai máy có. Tin đi qua máy chủ của chính bạn (Cloudflare Worker và Firebase).")
        Text("Lịch sử chỉ nằm trên máy nhận, không được sao lưu.")
    }
}

private class Library(val name: String, val licence: String, val url: String)

private val LIBRARIES = listOf(
    Library("Jetpack Compose, Material 3, Material Icons", "Apache 2.0", "https://developer.android.com/jetpack/compose"),
    Library("AndroidX Activity", "Apache 2.0", "https://developer.android.com/jetpack/androidx/releases/activity"),
    Library("AndroidX WorkManager", "Apache 2.0", "https://developer.android.com/jetpack/androidx/releases/work"),
    Library("Kotlin và Coroutines", "Apache 2.0", "https://github.com/Kotlin/kotlinx.coroutines"),
    Library("Firebase Cloud Messaging", "Apache 2.0, theo điều khoản Firebase", "https://github.com/firebase/firebase-android-sdk"),
    Library("Google code scanner", "Điều khoản Google Play services", "https://developers.google.com/ml-kit/vision/barcode-scanning/code-scanner"),
    Library("ZXing core", "Apache 2.0", "https://github.com/zxing/zxing"),
    Library("qrcode-generator (trên Worker)", "MIT", "https://github.com/kazuhikoarase/qrcode-generator"),
)

@Composable
fun Libraries(activity: MainActivity) = PageColumn {
    Card(Modifier.fillMaxWidth()) {
        LIBRARIES.forEach { library ->
            Item(Icons.AutoMirrored.Filled.List, library.name, library.licence) { activity.browse(library.url) }
        }
    }
}
