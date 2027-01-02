package io.github.longhangoc.nextpult

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale

class Store(private val context: Context) {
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
        set(v) {
            put("key", v?.let { Base64.getEncoder().encodeToString(it) })
            inboxAt = 0 // a new key means a new, empty inbox
            if (v == null) {
                peerToken = null
                peerName = null
                prefs.edit().remove("senderSeen").remove("senderBattery").apply()
            }
        }
    var peerName: String? // the other phone, once it has answered
        get() = string("peerName")
        set(v) = put("peerName", v)
    var senderSeen: Long // when the receiver last heard from the sender
        get() = prefs.getLong("senderSeen", 0)
        set(v) = prefs.edit().putLong("senderSeen", v).apply()
    var pushSeen: Long // the same, but only through Google
        get() = prefs.getLong("pushSeen", 0)
        set(v) = prefs.edit().putLong("pushSeen", v).apply()

    /** The last message fetched from the inbox; -1 when paired before there was one. */
    var inboxAt: Long
        get() = prefs.getLong("inboxAt", -1)
        set(v) = prefs.edit().putLong("inboxAt", v).apply()
    var bypass: Boolean // Google does not deliver to this phone, so messages are fetched from the server
        get() = prefs.getBoolean("bypass", false)
        set(v) = prefs.edit().putBoolean("bypass", v).apply()
    var toldLost: Long // the senderSeen for which the warning was shown
        get() = prefs.getLong("toldLost", 0)
        set(v) = prefs.edit().putLong("toldLost", v).apply()

    /** True the first time: a message can come both through Google and from the inbox. */
    fun claim(payload: String): Boolean = synchronized(Store::class.java) {
        val seen = withSeen(string("seenMail").orEmpty(), payload, 500) ?: return false
        put("seenMail", seen)
        true
    }

    /** The sender does send signals, but none has arrived for a while. */
    fun senderQuiet() = role == "recv" && peerToken != null && senderSeen > 0 && senderBattery >= 0 &&
        System.currentTimeMillis() - senderSeen > QUIET_AFTER
    var senderBattery: Int
        get() = prefs.getInt("senderBattery", -1)
        set(v) = prefs.edit().putInt("senderBattery", v).apply()
    var peerToken: String? // the sender's FCM token, learned by the receiver
        get() = string("peer")
        set(v) = put("peer", v)

    /** Where this phone sends to: the receiver when sending, the sender when replying. */
    fun target(): Pairing? = if (role == "send") {
        pairing
    } else {
        val url = workerUrl
        val token = peerToken
        val secret = key
        if (url == null || token == null || secret == null) null else Pairing(url, token, secret)
    }

    /** Only the receiving phone has an inbox. */
    fun box(): String? = if (role == "send") pairing?.key?.let(::boxOf) else null

    var sentIcons: Set<String>
        get() = prefs.getStringSet("icons", null).orEmpty()
        set(v) = prefs.edit().putStringSet("icons", v).apply()

    /** Reply ids seen recently, as "rid time". */
    var seenReplies: Set<String>
        get() = prefs.getStringSet("seen", null).orEmpty()
        set(v) = prefs.edit().putStringSet("seen", v).apply()

    var theme: String // "system", "light" or "dark"
        get() = string("theme") ?: "system"
        set(v) = put("theme", v)
    var dynamicColor: Boolean // colours taken from the wallpaper, Android 12+
        get() = prefs.getBoolean("dynamic", true)
        set(v) = prefs.edit().putBoolean("dynamic", v).apply()

    var guideStep: Int
        get() = prefs.getInt("guideStep", 0)
        set(v) = prefs.edit().putInt("guideStep", v).apply()

    /** The Firebase project each setup file belonged to, as chosen in the guide. */
    fun guideProject(kind: SetupFile) = string("guide${kind.name}")
    fun setGuideProject(kind: SetupFile, id: String?) = put("guide${kind.name}", id)

    var wakeForReply: Boolean // light the sender's screen briefly so the messaging app gets its network
        get() = prefs.getBoolean("wake", true)
        set(v) = prefs.edit().putBoolean("wake", v).apply()

    fun changed() = prefs.edit().putLong("history", System.nanoTime()).apply()
    var pairing: Pairing?
        get() = string("pairing")?.let(::parsePairing)
        set(v) = put("pairing", v?.toQr())
    var replyApps: Set<String> // apps seen offering a reply button
        get() = prefs.getStringSet("replyApps", null).orEmpty()
        set(v) = prefs.edit().putStringSet("replyApps", v).apply()
    var allowedApps: Set<String>
        get() = prefs.getStringSet("apps", null).orEmpty()
        set(v) = prefs.edit().putStringSet("apps", v).apply()
    val lastEvent: String? get() = string("last")
    val lastError: String? get() = string("error")

    fun event(text: String) = put("last", context.getString(R.string.at_time, text, now()))
    fun error(text: String?) = put("error", text?.let { "$it (${now()})" })

    private fun now() = SimpleDateFormat("HH:mm:ss dd/MM", Locale.US).format(Date())
}
