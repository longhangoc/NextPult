package io.github.longhangoc.nextpult

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.firebase.messaging.FirebaseMessaging
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val store by lazy { Store(this) }
    private lateinit var column: LinearLayout
    private var status: TextView? = null
    // Held in a field: SharedPreferences keeps only a weak reference.
    private val onChange = SharedPreferences.OnSharedPreferenceChangeListener { _, name ->
        if (name == "pairing" || name == "role") render() else status?.text = statusText()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(column) })
        if (savedInstanceState == null) handleLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    override fun onResume() {
        super.onResume()
        store.prefs.registerOnSharedPreferenceChangeListener(onChange)
        render() // permissions may have changed in Settings
    }

    override fun onPause() {
        store.prefs.unregisterOnSharedPreferenceChangeListener(onChange)
        super.onPause()
    }

    // Any web page can open this link, so nothing happens without a confirmation.
    private fun handleLink(intent: Intent) {
        val link = intent.data ?: return
        val url = link.getQueryParameter("url")?.let(::parseWorkerUrl) ?: return
        if (store.role == "send") return
        confirm("Dùng máy chủ này để NHẬN thông báo?\n\n$url") {
            store.role = "recv"
            connect(url)
        }
    }

    private fun render() {
        column.removeAllViews()
        status = null
        when (store.role) {
            "recv" -> receiver()
            "send" -> sender()
            else -> {
                text("Máy này dùng để làm gì?")
                button("Gửi thông báo đi") { store.role = "send" }
                button("Nhận thông báo") { store.role = "recv" }
            }
        }
    }

    private fun receiver() {
        askNotificationPermission()
        status = text(statusText())
        val url = store.workerUrl
        if (url == null || store.firebaseConfig == null) {
            serverForm("")
        } else {
            val qr = ImageView(this).apply {
                adjustViewBounds = true
                contentDescription = "Mã QR ghép đôi"
            }
            val hint = text("Đang lấy mã ghép đôi...")
            column.addView(qr)
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (!task.isSuccessful) {
                    hint.text = "Không lấy được mã: ${task.exception?.message}"
                    return@addOnCompleteListener
                }
                val key = store.key ?: ByteArray(32).also { SecureRandom().nextBytes(it); store.key = it }
                qr.setImageBitmap(bitmap(Pairing(url, task.result, key).toQr()))
                hint.text = "Trên máy gửi, quét mã này. Không chia sẻ ảnh chụp mã cho người khác."
            }
            text("Máy chủ: $url")
            button("Đổi máy chủ") {
                column.removeAllViews()
                status = null
                serverForm(url)
                button("Huỷ") { render() }
            }
        }
        button("Đổi vai trò") { store.role = null }
    }

    private fun serverForm(current: String) {
        val input = EditText(this).apply {
            hint = "https://nextpult.ten-cua-ban.workers.dev"
            setText(current)
        }
        button("Quét mã trên trang máy chủ") { scan { connect(it) } }
        text("hoặc gõ địa chỉ:")
        column.addView(input)
        button("Kết nối") { connect(input.text.toString()) }
    }

    private fun connect(address: String) {
        val url = parseWorkerUrl(address) ?: return alert("Địa chỉ phải có dạng https://...")
        thread {
            val result = runCatching {
                val http = URL("$url/config").openConnection() as HttpURLConnection
                http.connectTimeout = 15_000
                http.readTimeout = 15_000
                if (http.responseCode != 200) {
                    error(http.errorStream?.bufferedReader()?.readText() ?: "mã ${http.responseCode}")
                }
                val json = JSONObject(http.inputStream.bufferedReader().readText())
                // Rebuilt in a fixed order so the same server always compares equal.
                JSONObject().apply {
                    for (name in listOf("projectId", "appId", "apiKey", "senderId")) put(name, json.getString(name))
                }.toString()
            }
            runOnUiThread {
                result.onFailure { alert("Không kết nối được: ${it.message}") }
                result.onSuccess { useServer(url, it) }
            }
        }
    }

    private fun useServer(url: String, config: String) {
        val changed = store.firebaseConfig != null && store.firebaseConfig != config
        if (changed || url != store.workerUrl) store.key = null // must pair again
        store.prefs.edit().putString("url", url).putString("firebase", config).commit()
        if (changed) {
            // Firebase cannot be reconfigured in a running process.
            startActivity(Intent.makeRestartActivityTask(componentName))
            Runtime.getRuntime().exit(0)
        }
        runCatching { (application as App).initFirebase(JSONObject(config)) }
            .onFailure { alert("Cấu hình máy chủ không hợp lệ: ${it.message}") }
        render()
    }

    private fun sender() {
        askNotificationPermission()
        status = text(statusText())
        val pairing = store.pairing
        if (pairing == null) {
            button("Quét mã trên máy nhận") { pair() }
        } else {
            text("Đã ghép đôi qua ${pairing.url}")
            if (!canReadNotifications()) {
                text("Thiếu quyền đọc thông báo. Nếu bị chặn: Thông tin ứng dụng → ⋮ → Cho phép cài đặt bị hạn chế.")
                button("Cấp quyền đọc thông báo") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            }
            if (!getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) {
                button("Cho phép chạy nền (bỏ tối ưu pin)") {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                }
            }
            button("Chọn ứng dụng được chuyển (${store.allowedApps.size})") { pickApps() }
            button("Gửi thử") {
                val key = store.pairing?.key ?: return@button
                enqueue(this, "test", seal(Note("test", "NextPult", "Gửi thử", "Hai máy đã kết nối."), key))
            }
            button("Ghép với máy khác") { pair() }
        }
        button("Đổi vai trò") { store.role = null }
    }

    private fun pair() = scan { code ->
        val pairing = parsePairing(code) ?: return@scan alert("Đây không phải mã ghép đôi NextPult")
        confirm("Gửi thông báo của máy này qua máy chủ sau?\n\n${pairing.url}") {
            store.error(null)
            store.pairing = pairing
        }
    }

    private fun pickApps() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        val chosen = store.allowedApps.toMutableSet()
        AlertDialog.Builder(this)
            .setTitle("Chuyển thông báo của")
            .setMultiChoiceItems(
                apps.map { it.second }.toTypedArray(),
                apps.map { it.first in chosen }.toBooleanArray(),
            ) { _, i, on -> if (on) chosen.add(apps[i].first) else chosen.remove(apps[i].first) }
            .setPositiveButton("Lưu") { _, _ ->
                store.allowedApps = chosen
                render()
            }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    private fun statusText(): String {
        val lines = mutableListOf(store.lastEvent ?: if (store.role == "send") "Chưa gửi tin nào" else "Chưa nhận tin nào")
        store.lastError?.let { lines += "Lỗi: $it" }
        if (!getSystemService(NotificationManager::class.java).areNotificationsEnabled()) lines += "Quyền hiện thông báo đang TẮT"
        return lines.joinToString("\n")
    }

    private fun canReadNotifications() =
        Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.split(':')?.any { it.startsWith("$packageName/") } == true

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !asked
        ) {
            asked = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
    }

    private var asked = false

    private fun scan(onCode: (String) -> Unit) {
        GmsBarcodeScanning.getClient(this).startScan()
            .addOnSuccessListener { code -> code.rawValue?.let(onCode) }
            .addOnFailureListener { alert("Không mở được máy quét: ${it.message}") }
    }

    private fun bitmap(content: String): Bitmap {
        val size = 720
        val bits = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
        val pixels = IntArray(size * size) { if (bits.get(it % size, it / size)) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.RGB_565)
    }

    private fun text(value: String) = TextView(this).apply { text = value }.also { column.addView(it) }

    private fun button(label: String, action: () -> Unit) {
        column.addView(Button(this).apply {
            text = label
            setOnClickListener { action() }
        })
    }

    private fun alert(message: String) {
        AlertDialog.Builder(this).setMessage(message).setPositiveButton("Đóng", null).show()
    }

    private fun confirm(message: String, action: () -> Unit) {
        AlertDialog.Builder(this).setMessage(message)
            .setPositiveButton("Đồng ý") { _, _ -> action() }
            .setNegativeButton("Huỷ", null)
            .show()
    }
}
