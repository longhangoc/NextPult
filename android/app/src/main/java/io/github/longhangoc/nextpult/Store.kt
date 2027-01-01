package io.github.longhangoc.nextpult

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale

class Store(context: Context) {
    val prefs: SharedPreferences = context.getSharedPreferences("nextpult", Context.MODE_PRIVATE)

    private fun string(name: String) = prefs.getString(name, null)
    private fun put(name: String, value: String?) = prefs.edit().putString(name, value).apply()

    var role: String? // "send" or "recv"
        get() = string("role")
        set(v) = put("role", v)
    var workerUrl: String?
        get() = string("url")
        set(v) = put("url", v)
    var firebaseConfig: String?
        get() = string("firebase")
        set(v) = put("firebase", v)
    var key: ByteArray?
        get() = string("key")?.let { Base64.getDecoder().decode(it) }
        set(v) = put("key", v?.let { Base64.getEncoder().encodeToString(it) })
    var pairing: Pairing?
        get() = string("pairing")?.let(::parsePairing)
        set(v) = put("pairing", v?.toQr())
    var allowedApps: Set<String>
        get() = prefs.getStringSet("apps", null).orEmpty()
        set(v) = prefs.edit().putStringSet("apps", v).apply()
    val lastEvent: String? get() = string("last")
    val lastError: String? get() = string("error")

    fun event(text: String) = put("last", "$text lúc ${now()}")
    fun error(text: String?) = put("error", text?.let { "$it (${now()})" })

    private fun now() = SimpleDateFormat("HH:mm:ss dd/MM", Locale.US).format(Date())
}
