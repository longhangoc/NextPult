package io.github.longhangoc.nextpult

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.firebase.messaging.FirebaseMessaging
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

// Spike screen: proves runtime Firebase init before the real UI is built.
class MainActivity : Activity() {
    private lateinit var output: TextView
    private lateinit var status: TextView
    // Held in a field: SharedPreferences keeps only a weak reference.
    private val onReceived = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> showStatus() }

    private fun showStatus() {
        val allowed = getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        status.text = "Máy: ${Build.MODEL}\n" +
            "Quyền thông báo: ${if (allowed) "đã bật" else "ĐANG TẮT"}\n" +
            (prefs().getString("last", null) ?: "Chưa nhận được tin nào")
    }

    override fun onResume() {
        super.onResume()
        prefs().registerOnSharedPreferenceChangeListener(onReceived)
        showStatus()
    }

    override fun onPause() {
        prefs().unregisterOnSharedPreferenceChangeListener(onReceived)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)

        val url = EditText(this).apply {
            hint = "https://nextpult.ten-cua-ban.workers.dev"
            setText(prefs().getString("url", ""))
        }
        output = TextView(this).apply { setTextIsSelectable(true) }
        status = TextView(this)
        val connect = Button(this).apply {
            text = "Kết nối"
            setOnClickListener { connect(url.text.toString().trim().trimEnd('/')) }
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
            addView(status)
            addView(url)
            addView(connect)
            addView(output)
        }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(column) })
        if (prefs().contains("firebase")) showToken(url.text.toString(), column)
    }

    private fun connect(url: String) {
        if (!url.startsWith("https://")) {
            output.text = "Địa chỉ phải bắt đầu bằng https://"
            return
        }
        output.text = "Đang kết nối..."
        thread {
            val result = runCatching { JSONObject(URL("$url/config").readText()) }
            runOnUiThread {
                result.onFailure { output.text = "Lỗi: ${it.message}" }
                result.onSuccess { config ->
                    val old = prefs().getString("firebase", null)
                    prefs().edit().putString("url", url).putString("firebase", config.toString()).commit()
                    if (old != null && old != config.toString()) {
                        output.text = "Đã đổi máy chủ. Đóng hẳn app rồi mở lại."
                    } else {
                        runCatching { (application as App).initFirebase(config) }
                            .onSuccess { showToken(url, output.parent as LinearLayout) }
                            .onFailure { output.text = "Lỗi: ${it.message}" }
                    }
                }
            }
        }
    }

    private fun showToken(url: String, column: LinearLayout) {
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (!task.isSuccessful) {
                output.text = "Lỗi lấy token: ${task.exception?.message}"
                return@addOnCompleteListener
            }
            val command = "curl -X POST $url/send -H 'content-type: application/json' " +
                "-d '{\"token\":\"${task.result}\",\"payload\":\"hi\"}'"
            output.text = command
            if (column.findViewWithTag<View>("share") != null) return@addOnCompleteListener
            val result = TextView(this)
            column.addView(Button(this).apply {
                text = "Gửi thử cho máy này"
                setOnClickListener { sendToSelf(url, task.result, result) }
            }, 3) // below "Kết nối", above the long curl command
            column.addView(result, 4)
            column.addView(Button(this).apply {
                tag = "share"
                text = "Chia sẻ lệnh gửi thử"
                setOnClickListener {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, command)
                    startActivity(Intent.createChooser(send, null))
                }
            })
        }
    }

    private fun sendToSelf(url: String, token: String, result: TextView) {
        result.text = "Đang gửi..."
        thread {
            val code = runCatching {
                val http = URL("$url/send").openConnection() as HttpURLConnection
                http.requestMethod = "POST"
                http.doOutput = true
                http.setRequestProperty("content-type", "application/json")
                val body = JSONObject().put("token", token).put("payload", "tự gửi thử")
                http.outputStream.use { it.write(body.toString().toByteArray()) }
                http.responseCode.also { http.disconnect() }
            }
            runOnUiThread {
                result.text = code.fold(
                    { if (it == 200) "Máy chủ đã nhận (200). Chờ vài giây xem dòng 'Nhận lúc' ở trên." else "Máy chủ báo lỗi $it" },
                    { "Không gửi được: ${it.message}" },
                )
            }
        }
    }
}
