package io.github.longhangoc.nextpult

import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.SecureRandom
import kotlin.concurrent.thread

@Composable
private fun Theme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colors, content = content)
}

/** [tick] changes whenever something in [MainActivity.store] may have changed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(activity: MainActivity, tick: Int) = Theme {
    val role = remember(tick) { activity.store.role }
    var settings by rememberSaveable { mutableStateOf(false) }
    val inSettings = settings && role == "recv"
    BackHandler(inSettings) { settings = false }

    // Held here, outside the list, so a new message cannot close the dialog or wipe the draft.
    var replyId by rememberSaveable { mutableStateOf<String?>(null) }
    var replyTitle by rememberSaveable { mutableStateOf("") }
    var draft by rememberSaveable { mutableStateOf("") }

    val historyVersion = remember(tick) { activity.store.prefs.getLong("history", 0) }
    val entries by produceState(emptyList<JSONObject>(), historyVersion) {
        value = withContext(Dispatchers.IO) {
            val list = History.read(activity)
            (list.length() - 1 downTo 0).map { list.getJSONObject(it) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (inSettings) "Cài đặt" else "NextPult") },
                actions = {
                    if (role == "recv") TextButton({ settings = !settings }) { Text(if (inSettings) "Xong" else "Cài đặt") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (activity.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (role) {
                    "recv" -> item { Receive(activity, tick, inSettings) }
                    "send" -> item { Send(activity, tick) }
                    else -> item { Welcome(activity) }
                }
                if (role == "recv" && !inSettings) {
                    items(entries) { item ->
                        Entry(activity, tick, item) {
                            replyId = item.getString("id")
                            replyTitle = item.optString("title")
                            draft = ""
                        }
                    }
                }
            }
        }
    }

    replyId?.let { id ->
        AlertDialog(
            onDismissRequest = { replyId = null },
            title = { Text("Trả lời $replyTitle") },
            text = { OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton({
                    val text = draft
                    val title = replyTitle
                    thread { sendReply(activity.applicationContext, id, title, text) }
                    replyId = null
                }, enabled = draft.isNotBlank()) { Text("Gửi") }
            },
            dismissButton = { TextButton({ replyId = null }) { Text("Huỷ") } },
        )
    }

    activity.message?.let {
        AlertDialog(
            onDismissRequest = { activity.message = null },
            text = { Text(it) },
            confirmButton = { TextButton({ activity.message = null }) { Text("Đóng") } },
        )
    }
    activity.question?.let { (text, action) ->
        AlertDialog(
            onDismissRequest = { activity.question = null },
            text = { Text(text) },
            confirmButton = { TextButton({ activity.question = null; action() }) { Text("Đồng ý") } },
            dismissButton = { TextButton({ activity.question = null }) { Text("Huỷ") } },
        )
    }
}

@Composable
private fun Section(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun Welcome(activity: MainActivity) = Section {
    Text("Máy này dùng để làm gì?", style = MaterialTheme.typography.titleLarge)
    Button({ activity.store.role = "send"; sendHello(activity) }, Modifier.fillMaxWidth()) { Text("Gửi thông báo đi") }
    FilledTonalButton({ activity.store.role = "recv" }, Modifier.fillMaxWidth()) { Text("Nhận thông báo") }
}

@Composable
private fun Status(activity: MainActivity, tick: Int) {
    val store = activity.store
    val event = remember(tick) { store.lastEvent }
    val error = remember(tick) { store.lastError }
    val blocked = remember(tick) {
        !activity.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }
    val version = remember { activity.packageManager.getPackageInfo(activity.packageName, 0).versionName }
    Text("Phiên bản $version", style = MaterialTheme.typography.labelMedium)
    Text(event ?: if (store.role == "send") "Chưa gửi tin nào" else "Chưa nhận tin nào")
    error?.let { Text("Lỗi: $it", color = MaterialTheme.colorScheme.error) }
    if (blocked) {
        Text("Quyền hiện thông báo đang TẮT", color = MaterialTheme.colorScheme.error)
        OutlinedButton({ activity.openNotificationSettings() }) { Text("Mở cài đặt thông báo") }
    }
}

@Composable
private fun Receive(activity: MainActivity, tick: Int, settings: Boolean) {
    val store = activity.store
    val url = remember(tick) { store.workerUrl }
    val ready = remember(tick) { url != null && FirebaseApp.getApps(activity).isNotEmpty() }
    val paired = remember(tick) { store.peerToken != null }
    var changing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(activity.connected) { changing = false }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Section { Status(activity, tick) }
        if (!ready || changing) {
            ServerForm(activity, url.orEmpty())
            if (ready) TextButton({ changing = false }) { Text("Huỷ") }
        } else if (settings || !paired) {
            PairingCode(activity, tick, url!!)
        }
        if (settings) {
            Section {
                Text("Máy chủ: ${url ?: "chưa có"}")
                OutlinedButton({ changing = true }) { Text("Đổi máy chủ") }
                OutlinedButton({
                    activity.question = "Xoá toàn bộ lịch sử thông báo?" to { History.clear(activity) }
                }) { Text("Xoá lịch sử") }
                TextButton({ store.role = null }) { Text("Đổi vai trò") }
            }
        } else if (!ready) {
            TextButton({ store.role = null }) { Text("Đổi vai trò") }
        }
    }
}

@Composable
private fun ServerForm(activity: MainActivity, current: String) = Section {
    var address by rememberSaveable { mutableStateOf(current) }
    Button({ activity.scan { activity.connect(it) } }, Modifier.fillMaxWidth()) { Text("Quét mã trên trang máy chủ") }
    OutlinedTextField(
        address, { address = it },
        label = { Text("Địa chỉ Worker") }, placeholder = { Text("https://...workers.dev") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    FilledTonalButton({ activity.connect(address) }, enabled = !activity.busy) { Text("Kết nối") }
}

@Composable
private fun PairingCode(activity: MainActivity, tick: Int, url: String) = Section {
    var failure by remember { mutableStateOf<String?>(null) }
    var token by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(url) {
        FirebaseMessaging.getInstance().token.addOnCompleteListener {
            if (it.isSuccessful) token = it.result else failure = it.exception?.message
        }
    }
    val key = remember(tick) { activity.store.key }
    val current = token
    if (current == null) {
        Text(failure?.let { "Không lấy được mã: $it" } ?: "Đang lấy mã ghép đôi...")
    } else {
        LaunchedEffect(key == null) {
            if (activity.store.key == null) activity.store.key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        }
        if (key != null) {
            val code = remember(current, activity.store.key?.contentHashCode()) { qr(Pairing(url, current, key).toQr()) }
            Image(code.asImageBitmap(), "Mã QR ghép đôi", Modifier.fillMaxWidth().size(280.dp))
            Text("Trên máy gửi, quét mã này. Không chia sẻ ảnh chụp mã cho người khác.")
        }
    }
}

private fun qr(content: String): Bitmap {
    val size = 720
    val bits = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
    val pixels = IntArray(size * size) { if (bits.get(it % size, it / size)) Color.BLACK else Color.WHITE }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.RGB_565)
}

@Composable
private fun Entry(activity: MainActivity, tick: Int, item: JSONObject, onReply: () -> Unit) {
    val mine = item.optBoolean("mine")
    val icon = remember(tick, item.optString("pkg")) {
        History.icon(activity, item.optString("pkg"))?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    }
    val colors = if (mine) CardDefaults.cardColors(MaterialTheme.colorScheme.secondaryContainer) else CardDefaults.cardColors()
    Card(Modifier.fillMaxWidth().padding(start = if (mine) 48.dp else 0.dp), colors = colors) {
        Row(Modifier.padding(12.dp)) {
            if (!mine) {
                if (icon != null) Image(icon.asImageBitmap(), null, Modifier.size(40.dp)) else Spacer(Modifier.size(40.dp))
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                val time = DateUtils.getRelativeTimeSpanString(item.optLong("at")).toString()
                val head = if (mine) {
                    "Bạn · " + replyState(item.optString("status"), item.optLong("at"), System.currentTimeMillis())
                } else {
                    item.optString("app")
                }
                Text("$head · $time", style = MaterialTheme.typography.labelMedium)
                if (!mine) Text(item.optString("title"), style = MaterialTheme.typography.titleMedium)
                Text(item.optString("text"))
                item.optString("reason").takeIf { it.isNotEmpty() }?.let {
                    val failed = item.optString("status") == "failed"
                    Text(it, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline)
                }
                if (!mine && item.optBoolean("canReply") && activity.store.peerToken != null) {
                    TextButton(onReply, Modifier.align(Alignment.End)) { Text("Trả lời") }
                }
            }
        }
    }
}

@Composable
private fun Send(activity: MainActivity, tick: Int) {
    val store = activity.store
    val pairing = remember(tick) { store.pairing }
    var picking by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Section { Status(activity, tick) }
        if (pairing == null) {
            Button({ activity.pair() }, Modifier.fillMaxWidth()) { Text("Quét mã trên máy nhận") }
        } else {
            val reads = remember(tick) { activity.canReadNotifications() }
            val unrestricted = remember(tick) { activity.ignoresBatteryLimits() }
            if (!reads) {
                Section {
                    Text("Thiếu quyền đọc thông báo. Nếu bị chặn: Thông tin ứng dụng → ⋮ → Cho phép cài đặt bị hạn chế.")
                    Button({ activity.openListenerSettings() }) { Text("Cấp quyền đọc thông báo") }
                }
            }
            if (!unrestricted) {
                Section {
                    Text("Để gửi và nhận trả lời khi app đã đóng. Xiaomi, Oppo, Vivo cần bật thêm Tự khởi chạy.")
                    Button({ activity.openBatteryRequest() }) { Text("Cho phép chạy nền") }
                }
            }
            Section {
                Text("Đã ghép đôi qua ${pairing.url}")
                val count = remember(tick) { store.allowedApps.size }
                Button({ picking = true }, Modifier.fillMaxWidth()) { Text("Chọn ứng dụng được chuyển ($count)") }
                FilledTonalButton({
                    sendHello(activity)
                    enqueue(activity, "test", Msg.Note("test", activity.packageName, "NextPult", "Gửi thử", "Hai máy đã kết nối.", false))
                }, Modifier.fillMaxWidth()) { Text("Gửi thử") }
                OutlinedButton({ activity.pair() }, Modifier.fillMaxWidth()) { Text("Ghép với máy khác") }
            }
        }
        TextButton({ store.role = null }) { Text("Đổi vai trò") }
    }
    if (picking) AppPicker(activity) { picking = false }
}

@Composable
private fun AppPicker(activity: MainActivity, close: () -> Unit) {
    val apps by produceState<List<Pair<String, String>>?>(null) {
        value = withContext(Dispatchers.IO) {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val manager = activity.packageManager
            manager.queryIntentActivities(launcher, 0)
                .map { it.activityInfo.packageName to it.loadLabel(manager).toString() }
                .filter { it.first != activity.packageName }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
        }
    }
    var chosen by remember { mutableStateOf(activity.store.allowedApps) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Chuyển thông báo của") },
        text = {
            val list = apps
            if (list == null) {
                Text("Đang tải...")
            } else {
                LazyColumn {
                    items(list) { (pkg, name) ->
                        val on = pkg in chosen
                        Row(
                            Modifier.fillMaxWidth().clickable { chosen = if (on) chosen - pkg else chosen + pkg },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(on, { chosen = if (it) chosen + pkg else chosen - pkg })
                            Text(name)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ activity.store.allowedApps = chosen; close() }) { Text("Lưu") } },
        dismissButton = { TextButton(close) { Text("Huỷ") } },
    )
}
