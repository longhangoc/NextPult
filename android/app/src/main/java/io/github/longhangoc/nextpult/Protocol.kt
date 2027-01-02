package io.github.longhangoc.nextpult

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

sealed interface Msg {
    data class Note(val id: String, val pkg: String, val app: String, val title: String, val text: String, val canReply: Boolean, val call: Boolean = false) : Msg
    data class Gone(val id: String, val call: Boolean = false) : Msg // [call]: it was ringing
    data class Ping(val battery: Int, val charging: Boolean) : Msg // the sender is alive
    data class Check(val id: String) : Msg // from a phone to itself
    data class Icon(val pkg: String, val data: String) : Msg
    data class Hello(val token: String, val name: String = "") : Msg
    data class Welcome(val name: String) : Msg // the receiver confirms the pairing
    data class Reply(val id: String, val title: String, val rid: String, val text: String, val at: Long) : Msg
    /** [confirmed]: the messaging app visibly reacted, rather than only being handed the text. */
    data class Result(val rid: String, val ok: Boolean, val reason: String = "", val confirmed: Boolean = true) : Msg
}

class Pairing(val url: String, val token: String, val key: ByteArray)

private const val NONCE = 12
private const val TAG = 16
private const val MAX_PLAIN = 2500 - NONCE - TAG // FCM data messages cap out around 4 KB after base64

/** [battery]: the sender's level at this moment, carried by whatever it sends anyway. */
fun seal(msg: Msg, key: ByteArray, battery: Msg.Ping? = null): String {
    val nonce = ByteArray(NONCE).also { SecureRandom().nextBytes(it) }
    return Base64.getEncoder().encodeToString(nonce + cipher(Cipher.ENCRYPT_MODE, key, nonce).doFinal(encode(msg, battery)))
}

private fun read(payload: String, key: ByteArray): JSONObject {
    val bytes = Base64.getDecoder().decode(payload)
    val plain = cipher(Cipher.DECRYPT_MODE, key, bytes.copyOf(NONCE)).doFinal(bytes, NONCE, bytes.size - NONCE)
    return JSONObject(String(plain, Charsets.UTF_8))
}

/** The battery that came with a message; null if the sender does not know it, or is older than 1.1.4. */
fun batteryOf(payload: String, key: ByteArray): Msg.Ping? = runCatching {
    read(payload, key).run { Msg.Ping(getInt("battery"), getBoolean("charging")) }.takeIf { it.battery in 0..100 }
}.getOrNull()

/** When the sender was last heard from. Never in the future, even after this phone's clock was set back. */
fun lastContact(seen: Long, sent: Long, now: Long) = minOf(now, maxOf(minOf(seen, now), sent))

fun open(payload: String, key: ByteArray): Msg? = runCatching {
    val j = read(payload, key)
    when (j.getString("type")) {
        "note" -> Msg.Note(
            j.getString("id"), j.getString("pkg"), j.getString("app"), j.getString("title"), j.getString("text"),
            j.getBoolean("canReply"), j.optBoolean("call"),
        )
        "gone" -> Msg.Gone(j.getString("id"), j.optBoolean("call"))
        "ping" -> Msg.Ping(j.getInt("battery"), j.getBoolean("charging"))
        "check" -> Msg.Check(j.getString("id"))
        "icon" -> Msg.Icon(j.getString("pkg"), j.getString("data"))
        "hello" -> Msg.Hello(j.getString("token"), j.optString("name"))
        "welcome" -> Msg.Welcome(j.getString("name"))
        "reply" -> Msg.Reply(j.getString("id"), j.getString("title"), j.getString("rid"), j.getString("text"), j.getLong("at"))
        "result" -> Msg.Result(j.getString("rid"), j.getBoolean("ok"), j.optString("reason"), j.optBoolean("confirmed", true))
        else -> null
    }
}.getOrNull()

private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply {
    init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG * 8, nonce))
}

private fun toJson(msg: Msg) = JSONObject().apply {
    when (msg) {
        is Msg.Note -> put("type", "note").put("id", msg.id).put("pkg", msg.pkg).put("app", msg.app)
            .put("title", msg.title).put("text", msg.text).put("canReply", msg.canReply).put("call", msg.call)
        is Msg.Gone -> put("type", "gone").put("id", msg.id).put("call", msg.call)
        is Msg.Ping -> put("type", "ping").put("battery", msg.battery).put("charging", msg.charging)
        is Msg.Check -> put("type", "check").put("id", msg.id)
        is Msg.Icon -> put("type", "icon").put("pkg", msg.pkg).put("data", msg.data)
        is Msg.Hello -> put("type", "hello").put("token", msg.token).put("name", msg.name)
        is Msg.Welcome -> put("type", "welcome").put("name", msg.name)
        is Msg.Reply -> put("type", "reply").put("id", msg.id).put("title", msg.title).put("rid", msg.rid).put("text", msg.text).put("at", msg.at)
        is Msg.Result -> put("type", "result").put("rid", msg.rid).put("ok", msg.ok).put("reason", msg.reason).put("confirmed", msg.confirmed)
    }
}

/** The receiving phone's inbox on the server. Only the two phones can work it out, and it does not reveal the key. */
fun boxOf(key: ByteArray): String = Base64.getUrlEncoder().withoutPadding()
    .encodeToString(MessageDigest.getInstance("SHA-256").digest("nextpult-inbox".toByteArray() + key))

/** [seen] with the message [payload] added, or null when it is already there. Its nonce identifies it. */
fun withSeen(seen: String, payload: String, max: Int): String? {
    val id = payload.take(16)
    val ids = seen.split(' ').filter { it.isNotEmpty() }
    return if (id in ids) null else (ids + id).takeLast(max).joinToString(" ")
}

data class Mail(val n: Long, val payload: String, val age: Long)

fun parseMail(body: String): List<Mail>? = runCatching {
    val list = JSONObject(body).getJSONArray("mail")
    List(list.length()) { i -> list.getJSONObject(i).run { Mail(getLong("n"), getString("payload"), getLong("age")) } }
}.getOrNull()

/** The message at [i] was read or dismissed on the sender by the time the whole batch was fetched. */
fun goneLater(batch: List<Msg>, i: Int): Boolean {
    val id = (batch[i] as? Msg.Note)?.id ?: return false
    return batch.drop(i + 1).any { it is Msg.Gone && it.id == id }
}

/** False if [seal] would have to cut something out of [msg]. */
fun fits(msg: Msg) = toJson(msg).toString().toByteArray().size <= MAX_PLAIN

private fun encode(msg: Msg, battery: Msg.Ping?): ByteArray {
    val json = toJson(msg)
    // An icon already fills the message, and a signal has its own.
    if (battery != null && msg !is Msg.Icon && msg !is Msg.Ping) json.put("battery", battery.battery).put("charging", battery.charging)
    while (true) {
        val bytes = json.toString().toByteArray()
        val over = bytes.size - MAX_PLAIN
        if (over <= 0) return bytes
        // Cut order: text, title, app, id, pkg.
        val name = listOf("text", "title", "app", "id", "pkg").firstOrNull { json.optString(it).isNotEmpty() } ?: return bytes
        val value = json.getString(name)
        // A code point is at most 6 bytes in JSON, so this never cuts more than needed.
        val keep = (value.codePointCount(0, value.length) - maxOf(1, over / 6)).coerceAtLeast(0)
        json.put(name, value.substring(0, value.offsetByCodePoints(0, keep)))
    }
}

fun Pairing.toQr(): String = JSONObject()
    .put("v", 1).put("url", url).put("token", token).put("key", Base64.getEncoder().encodeToString(key))
    .toString()

fun parsePairing(qr: String): Pairing? = runCatching {
    val json = JSONObject(qr)
    require(json.getInt("v") == 1)
    val token = json.getString("token")
    val key = Base64.getDecoder().decode(json.getString("key"))
    require(token.isNotEmpty() && key.size == 32)
    Pairing(parseWorkerUrl(json.getString("url"))!!, token, key)
}.getOrNull()

/** Returns the https origin, or null if [s] is anything else. */
fun parseWorkerUrl(s: String): String? = runCatching {
    val uri = URI(s.trim())
    require(uri.scheme == "https" && uri.host != null && uri.userInfo == null)
    require(uri.path.orEmpty() in listOf("", "/") && uri.query == null && uri.fragment == null)
    "https://${uri.authority}"
}.getOrNull()

const val OWN_PACKAGE = "io.github.longhangoc.nextpult"

fun shouldForward(
    pkg: String,
    allowed: Set<String>,
    ongoing: Boolean,
    groupSummary: Boolean,
    fingerprint: String,
    last: String?,
): Boolean = pkg != OWN_PACKAGE && pkg in allowed && !ongoing && !groupSummary && fingerprint != last

data class ChatText(val title: String, val text: String)

/** For a group Android writes "group: sender" as the title, which would make every member a chat of their own. */
fun chatText(group: String?, title: String, text: String): ChatText {
    if (group.isNullOrEmpty()) return ChatText(title, text)
    val sender = if (title.startsWith("$group: ")) title.removePrefix("$group: ") else ""
    return ChatText(group, if (sender.isEmpty()) text else "$sender: $text")
}

enum class Outcome { DONE, RETRY, UNPAIR, DROP }

fun outcome(status: Int) = when {
    status == 200 -> Outcome.DONE
    status == 410 -> Outcome.UNPAIR
    status == 429 || status >= 500 -> Outcome.RETRY
    else -> Outcome.DROP
}

/** Changes with the token or the key, so a message queued for an old pairing can be recognised. */
fun pairId(p: Pairing): Int = 31 * p.token.hashCode() + p.key.contentHashCode()

/** The four Firebase values in a fixed order, or null if any is missing or blank. */
fun parseConfig(body: String): String? = runCatching {
    val json = JSONObject(body)
    val out = JSONObject()
    for (name in listOf("projectId", "appId", "apiKey", "senderId")) {
        out.put(name, json.getString(name).also { require(it.isNotBlank()) })
    }
    out.toString()
}.getOrNull()

/** Tags to cancel, oldest first, so that showing [incoming] keeps at most [limit] on screen. */
fun toCancel(active: List<Pair<String, Long>>, incoming: String, limit: Int): List<String> {
    val others = active.filter { it.first != incoming }
    return others.sortedBy { it.second }.take((others.size - limit + 1).coerceAtLeast(0)).map { it.first }
}

private const val REPLY_WINDOW = 10 * 60_000L

/** A late or repeated reply must not be sent in the user's name. */
fun acceptReply(reply: Msg.Reply, now: Long, seen: Set<String>) =
    reply.rid !in seen && kotlin.math.abs(now - reply.at) <= REPLY_WINDOW

// The package name becomes a file name, so it must not be able to name anything else.
fun isPackageName(s: String) = s.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*"))

fun entry(note: Msg.Note, at: Long): JSONObject = JSONObject()
    .put("id", note.id).put("pkg", note.pkg).put("app", note.app).put("title", note.title)
    .put("text", note.text).put("canReply", note.canReply).put("call", note.call).put("at", at)

fun replyEntry(id: String, rid: String, text: String, at: Long, title: String = ""): JSONObject = JSONObject()
    .put("id", id).put("title", title).put("rid", rid).put("text", text).put("at", at).put("mine", true).put("status", "sending")

private fun JSONArray.items() = (0 until length()).map { getJSONObject(it) }

fun addEntry(list: JSONArray, new: JSONObject, max: Int): JSONArray {
    val old = list.items()
    val previous = old.lastOrNull { it.getString("id") == new.getString("id") && !it.optBoolean("mine") }
    val repeat = !new.optBoolean("mine") && !new.optBoolean("call") && previous != null &&
        previous.getString("title") == new.getString("title") && previous.getString("text") == new.getString("text") &&
        new.getLong("at") - previous.getLong("at") < 60_000 // delivered twice; later it is a new message
    return if (repeat) list else JSONArray((old + new).takeLast(max))
}

fun setStatus(list: JSONArray, rid: String, status: String, reason: String = ""): JSONArray =
    JSONArray(
        list.items().onEach {
            // "server" is only a step on the way: it never replaces a final answer.
            if (it.optString("rid") == rid && (status != "server" || it.optString("status") == "sending")) {
                it.put("status", status).put("reason", reason)
            }
        },
    )

enum class ReplyState { SENDING, NOT_LEFT, WAITING, NO_ANSWER, SENT, UNCONFIRMED, FAILED }

/** A reply whose result never came back may or may not have been delivered, so it is not called failed. */
fun replyState(status: String, at: Long, now: Long): ReplyState {
    val late = now - at > REPLY_WINDOW + 60_000
    return when (status) {
        "sent" -> ReplyState.SENT
        "passed" -> ReplyState.UNCONFIRMED
        "failed" -> ReplyState.FAILED
        "server" -> if (late) ReplyState.NO_ANSWER else ReplyState.WAITING
        else -> if (late) ReplyState.NOT_LEFT else ReplyState.SENDING
    }
}

/** Not while a reply is under way: it may still arrive, and would then be sent twice. */
fun canResend(status: String) = status == "failed" || status == "passed"

/** List keys for history rows given newest first; a repeated key would crash the list. */
fun rowKeys(newestFirst: List<JSONObject>): List<String> {
    val seen = HashMap<String, Int>()
    // Counted from the oldest, so rows keep their key when newer ones are added.
    return newestFirst.asReversed().map { row ->
        val base = row.optString("rid").ifEmpty { "${row.optString("id")}@${row.optLong("at")}" }
        val n = seen.merge(base, 1, Int::plus)!!
        "$base/$n"
    }.asReversed()
}

data class Release(val version: String, val apkUrl: String)

/** The latest release as the GitHub API describes it, if it carries an APK served by GitHub over https. */
fun parseRelease(body: String): Release? = runCatching {
    val json = JSONObject(body)
    val assets = json.getJSONArray("assets")
    val url = (0 until assets.length()).map { assets.getJSONObject(it) }
        .first { it.getString("name").endsWith(".apk") }
        .getString("browser_download_url")
    val uri = URI(url)
    require(uri.scheme == "https" && uri.host == "github.com")
    Release(json.getString("tag_name"), url)
}.getOrNull()

/** "v0.100" is newer than "0.99": parts are compared as numbers. Anything unreadable is not newer. */
fun isNewer(tag: String, current: String): Boolean {
    fun parts(v: String) = v.removePrefix("v").split('.').map { it.toIntOrNull() }
    val new = parts(tag)
    val old = parts(current)
    if (null in new || null in old) return false
    for (i in 0 until maxOf(new.size, old.size)) {
        val diff = (new.getOrNull(i) ?: 0) - (old.getOrNull(i) ?: 0)
        if (diff != 0) return diff > 0
    }
    return false
}

/** Whole percent downloaded, or null when the total size is unknown. */
fun percent(done: Long, total: Long): Int? = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else null

private const val CALL_INCOMING = 1 // Notification.CallStyle.CALL_TYPE_INCOMING

/** True while a call notification is still ringing, as opposed to answered or missed. */
fun isRinging(category: String?, fullScreen: Boolean, callType: Int) =
    category == "call" && if (callType != 0) callType == CALL_INCOMING else fullScreen

/** The receiver's notifications that mirror source notification [id]; their tags are "id#suffix". */
fun goneTags(tags: List<String>, id: String) = tags.filter { it.substringBeforeLast('#', "") == id }

// So "do ha" finds "Đỗ Hà": Vietnamese is often typed without accents.
private fun plain(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "").replace('đ', 'd')

fun searchHistory(rows: List<JSONObject>, query: String, app: String?): List<JSONObject> {
    val needle = plain(query.trim())
    return rows.filter { row ->
        (app == null || row.optString("app") == app) &&
            listOf("app", "title", "text").any { plain(row.optString(it)).contains(needle) }
    }
}

private val CODE_WORDS = Regex(
    """(?<!\p{L})(otp|mã|ma xac|code|passcode|pin|verification|xác nhận|xác thực)(?!\p{L})""",
    RegexOption.IGNORE_CASE,
)

// 4 to 8 digits, or two groups of 3; not part of a longer or punctuated number, and not an amount of money.
private val CODE = Regex(
    """(?<![\d.,/:])(\d{3}[ -]\d{3}|\d{4,8})(?![.,/:]?\d)(?!\s?(?:vnd|vnđ|đ|usd|k)(?!\p{L}))""",
    RegexOption.IGNORE_CASE,
)

/** The one-time code in a notification, or null. Takes the first number after a keyword, else the first one. */
fun otpCode(title: String, text: String): String? {
    val all = "$title\n$text"
    val keyword = CODE_WORDS.find(all) ?: return null
    val found = CODE.find(all, keyword.range.last + 1) ?: CODE.find(all) ?: return null
    return found.value.filter { it.isDigit() }
}

/** Where a message from this phone to itself got stuck. */
enum class Fault { SERVER, GOOGLE, PHONE }

/** [status] is the server's answer, null when it could not be reached. */
fun fault(status: Int?, back: Boolean): Fault? = when {
    back -> null
    status == null -> Fault.SERVER
    status == 200 || status == 410 -> Fault.PHONE // Google took it, or no longer knows this phone
    else -> Fault.GOOGLE
}

const val SIGNAL_EVERY = 30 * 60_000L // how often the sender leaves a signal, and a silent receiver looks for it
const val FETCH_EVERY = 15 * 60_000L // while Google does not deliver
const val LATE = 2 * 60_000L // Google normally takes seconds
const val LOST_AFTER = 90 * 60_000L // three missed signals from the sender
const val LOW_BATTERY = 15

/**
 * What the server asks of Google: null is at once, "normal" when the other phone is awake anyway,
 * "none" nothing at all, the message waits in the inbox. Waking a phone costs battery, and FCM slows
 * down an app that is woken without showing anything.
 */
fun priority(msg: Msg): String? = when (msg) {
    is Msg.Ping -> if (isLow(msg)) null else "none"
    is Msg.Gone -> if (msg.call) null else "normal"
    else -> null
}

fun isLow(ping: Msg.Ping) = ping.battery in 0..LOW_BATTERY && !ping.charging

enum class SetupFile { SERVICES, ACCOUNT } // google-services.json and the service account key

enum class FileProblem { WRONG_FILE, NO_APP, OTHER_PROJECT }

sealed interface FileCheck {
    class Ok(val json: String, val projectId: String) : FileCheck
    class Bad(val problem: FileProblem) : FileCheck
}

/** Catches a wrong file before it is pasted into Cloudflare, where the mistake shows up much later. */
fun checkSetupFile(kind: SetupFile, text: String, otherProject: String?): FileCheck = runCatching {
    val json = JSONObject(text)
    val project = if (kind == SetupFile.SERVICES) {
        val clients = json.getJSONArray("client")
        val found = (0 until clients.length()).any {
            clients.getJSONObject(it).getJSONObject("client_info").optJSONObject("android_client_info")
                ?.optString("package_name") == OWN_PACKAGE
        }
        if (!found) return@runCatching FileCheck.Bad(FileProblem.NO_APP)
        json.getJSONObject("project_info").getString("project_id")
    } else {
        require(json.getString("type") == "service_account")
        json.getString("private_key")
        json.getString("client_email")
        json.getString("project_id")
    }
    if (otherProject != null && otherProject != project) {
        FileCheck.Bad(FileProblem.OTHER_PROJECT)
    } else {
        FileCheck.Ok(json.toString(), project)
    }
}.getOrElse { FileCheck.Bad(FileProblem.WRONG_FILE) }

/** One person (or group) in one app; [rows] are newest first and include the owner's replies. */
class Conversation(val key: String, val rows: List<JSONObject>) {
    private val latest = rows.firstOrNull { !it.optBoolean("mine") }
    val title: String = (latest ?: rows.first()).optString("title")
    val app: String = latest?.optString("app").orEmpty()
    val pkg: String = latest?.optString("pkg").orEmpty()
    /** The message a new reply answers, or null when none offers it. */
    val replyTo: JSONObject? = rows.firstOrNull { !it.optBoolean("mine") && it.optBoolean("canReply") }
}

fun conversations(newestFirst: List<JSONObject>): List<Conversation> {
    fun key(pkg: String, title: String) = "$pkg\n$title"
    val received = newestFirst.filterNot { it.optBoolean("mine") }
    return newestFirst.groupBy { row ->
        if (!row.optBoolean("mine")) {
            key(row.optString("pkg"), row.optString("title"))
        } else {
            // A reply only knows the notification it answered, and since 0.18 its title.
            val title = row.optString("title")
            val answered = received.firstOrNull {
                it.optString("id") == row.optString("id") && (title.isEmpty() || it.optString("title") == title)
            }
            key(answered?.optString("pkg").orEmpty(), answered?.optString("title") ?: title)
        }
    }.map { (key, rows) -> Conversation(key, rows) } // groupBy keeps first-seen order: newest first
}

/** [list], oldest first as stored, without the conversation [key]. */
fun withoutChat(list: JSONArray, key: String): JSONArray {
    val rows = list.items()
    val gone = conversations(rows.asReversed()).firstOrNull { it.key == key }?.rows.orEmpty().toSet()
    return JSONArray(rows.filter { it !in gone })
}

/**
 * Reply buttons of the last [max] chats, so they still work once the notification is gone.
 * A button that reappears under another title has been reused by the app, so the old chat loses it.
 */
class ReplyCache<T>(private val max: Int) {
    private val entries = LinkedHashMap<Pair<String, String>, List<T>>()

    @Synchronized
    fun put(id: String, title: String, buttons: List<T>) {
        entries.remove(id to title) // re-inserting moves it to the newest end
        entries.entries.removeAll { old -> old.key.second != title && old.value.any { it in buttons } }
        entries[id to title] = buttons
        if (entries.size > max) entries.remove(entries.keys.first())
    }

    @Synchronized
    fun get(id: String, title: String): List<T> = entries[id to title].orEmpty()
}

/** One or two letters for an avatar; empty when the name has none, such as an emoji. */
fun initials(name: String): String {
    val letters = name.split(Regex("\\s+")).mapNotNull { word -> word.firstOrNull(Char::isLetterOrDigit)?.uppercase() }
    return if (letters.size < 2) letters.joinToString("") else letters.first() + letters.last()
}

/** Whether [row] is the last of a run by one side, so the time is written once per run. */
fun endsRun(row: JSONObject, newer: JSONObject?) = newer == null ||
    newer.optBoolean("mine") != row.optBoolean("mine") ||
    newer.optLong("at") - row.optLong("at") > 5 * 60_000
