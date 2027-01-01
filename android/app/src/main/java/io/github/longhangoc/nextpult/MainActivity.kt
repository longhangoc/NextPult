package io.github.longhangoc.nextpult

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.FirebaseApp
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    val store by lazy { Store(this) }

    // Bumped whenever stored state or a permission may have changed.
    var tick by mutableIntStateOf(0)
        private set
    var busy by mutableStateOf(false)
        private set
    var connected by mutableIntStateOf(0) // bumped after each successful connection
        private set
    var message by mutableStateOf<String?>(null)
    var question by mutableStateOf<Pair<String, () -> Unit>?>(null)

    // Held in a field: SharedPreferences keeps only a weak reference.
    private val onChange = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> tick++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Screen(this, tick) }
        if (savedInstanceState == null) {
            handleLink(intent)
            if (store.role == "send") sendHello(this)
            checkForUpdateQuietly(this)
        }
        askNotificationPermission()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    override fun onResume() {
        super.onResume()
        store.prefs.registerOnSharedPreferenceChangeListener(onChange)
        tick++
    }

    override fun onPause() {
        store.prefs.unregisterOnSharedPreferenceChangeListener(onChange)
        super.onPause()
    }

    // Any web page can open this link, so nothing happens without a confirmation.
    private fun handleLink(intent: Intent) {
        val link = intent.data?.takeIf { it.isHierarchical } ?: return
        val url = link.getQueryParameter("url")?.let(::parseWorkerUrl) ?: return
        if (store.role == "send") return
        question = "Dùng máy chủ này để NHẬN thông báo?\n\n$url" to {
            store.role = "recv"
            connect(url)
        }
    }

    /** Fetches the server's Firebase values; [pairing] is set when this is the sending phone. */
    fun connect(address: String, pairing: Pairing? = null) {
        val url = parseWorkerUrl(address) ?: run {
            message = "Địa chỉ phải có dạng https://..."
            return
        }
        if (busy) return
        busy = true
        thread {
            val result = runCatching {
                val http = URL("$url/config").openConnection() as HttpURLConnection
                http.connectTimeout = 15_000
                http.readTimeout = 15_000
                if (http.responseCode != 200) {
                    error(http.errorStream?.bufferedReader()?.readText() ?: "mã ${http.responseCode}")
                }
                parseConfig(http.inputStream.bufferedReader().readText()) ?: error("máy chủ trả cấu hình thiếu")
            }
            runOnUiThread {
                busy = false
                result.onFailure { message = "Không kết nối được: ${it.message}" }
                result.onSuccess { useServer(url, it, pairing) }
            }
        }
    }

    private fun useServer(url: String, config: String, pairing: Pairing?) {
        val changed = store.firebaseConfig != null && store.firebaseConfig != config
        if (pairing == null && (changed || url != store.workerUrl)) store.key = null // must pair again
        if (pairing != null) {
            store.error(null)
            store.peerName = null
            store.pairing = pairing
        }
        store.prefs.edit().putString("url", url).putString("firebase", config).commit()
        if (changed && FirebaseApp.getApps(this).isNotEmpty()) {
            // Firebase cannot be reconfigured in a running process.
            startActivity(Intent.makeRestartActivityTask(componentName))
            Runtime.getRuntime().exit(0)
        }
        runCatching { (application as App).initFirebase(JSONObject(config)) }
            .onFailure { message = "Cấu hình máy chủ không hợp lệ: ${it.message}" }
        if (pairing != null) sendHello(this)
        connected++
        tick++
    }

    /** Runs [work] off the main thread with the progress bar up, and reports a failure. */
    fun runBusy(work: () -> Unit) {
        if (busy) return
        busy = true
        thread {
            val result = runCatching(work)
            runOnUiThread {
                busy = false
                result.onFailure { message = "Không cập nhật được: ${it.message}" }
            }
        }
    }

    fun scan(onCode: (String) -> Unit) {
        GmsBarcodeScanning.getClient(this).startScan()
            .addOnSuccessListener { code -> code.rawValue?.let(onCode) }
            .addOnFailureListener { message = "Không mở được máy quét: ${it.message}" }
    }

    fun pair() = scan { code ->
        val pairing = parsePairing(code)
        if (pairing == null) {
            message = "Đây không phải mã ghép đôi NextPult"
        } else {
            question = "Gửi thông báo của máy này qua máy chủ sau?\n\n${pairing.url}" to { connect(pairing.url, pairing) }
        }
    }

    fun canReadNotifications() =
        Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.split(':')?.any { it.startsWith("$packageName/") } == true

    fun ignoresBatteryLimits() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    fun openListenerSettings() = startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    fun openBatteryRequest() =
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))

    fun openNotificationSettings() =
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
    }
}
