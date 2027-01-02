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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.firebase.FirebaseApp
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
        lifecycleScope.launch(Dispatchers.IO) {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                fetchInbox(applicationContext)
                if (store.role == "recv") Watchdog.schedule(applicationContext, if (store.bypass) FETCH_EVERY else SIGNAL_EVERY)
                if (store.bypass) nudgeGoogle(applicationContext)
                while (true) {
                    delay(15_000)
                    if (store.bypass) fetchInbox(applicationContext)
                    runOnUiThread { tick++ } // "3 minutes ago" goes on counting
                }
            }
        }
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
        question = getString(R.string.confirm_server, url) to {
            store.role = "recv"
            connect(url)
        }
    }

    /** Fetches the server's Firebase values; [pairing] is set when this is the sending phone. */
    fun connect(address: String, pairing: Pairing? = null) {
        val url = parseWorkerUrl(address) ?: run {
            message = getString(R.string.bad_address)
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
                    error(http.errorStream?.bufferedReader()?.readText() ?: getString(R.string.code_n, http.responseCode))
                }
                parseConfig(http.inputStream.bufferedReader().readText()) ?: error(getString(R.string.config_incomplete))
            }
            runOnUiThread {
                busy = false
                result.onFailure { message = getString(R.string.connect_failed, it.message) }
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
            .onFailure { message = getString(R.string.config_invalid, it.message) }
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
                result.onFailure { message = getString(R.string.update_failed, it.message) }
            }
        }
    }

    fun checkConnection() = runBusy {
        val answer = checkConnection(applicationContext)
        runOnUiThread { message = answer }
    }

    fun scan(onCode: (String) -> Unit) {
        GmsBarcodeScanning.getClient(this).startScan()
            .addOnSuccessListener { code -> code.rawValue?.let(onCode) }
            .addOnFailureListener { message = getString(R.string.scanner_failed, it.message) }
    }

    fun pair() = scan { code ->
        val pairing = parsePairing(code)
        if (pairing == null) {
            message = getString(R.string.not_pairing_code)
        } else {
            question = getString(R.string.confirm_pair, pairing.url) to { connect(pairing.url, pairing) }
        }
    }

    fun canReadNotifications() =
        Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.split(':')?.any { it.startsWith("$packageName/") } == true

    fun ignoresBatteryLimits(pkg: String = packageName) = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(pkg)

    /** Android lets no app change this for another one, so the owner has to. */
    fun openAppInfo(pkg: String) =
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))

    fun hasApp(pkg: String) = runCatching { packageManager.getApplicationInfo(pkg, 0) }.isSuccess

    fun appName(pkg: String) =
        runCatching { packageManager.getApplicationInfo(pkg, 0).loadLabel(packageManager).toString() }.getOrDefault(pkg)

    fun openListenerSettings() = startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    fun openBatteryRequest() =
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))

    fun openAutostart() {
        if (!openAny(autostartPage())) openAppInfo(packageName)
    }

    /** Where HyperOS has "No restrictions" for an app. */
    fun openHyperBattery(pkg: String) {
        if (!openAny(batteryPage(pkg, appName(pkg)))) openAppInfo(pkg)
    }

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
