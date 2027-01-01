package io.github.longhangoc.nextpult

import org.json.JSONObject
import java.net.URI
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class Note(val id: String, val app: String, val title: String, val text: String)

class Pairing(val url: String, val token: String, val key: ByteArray)

private const val NONCE = 12
private const val TAG = 16
private const val MAX_PLAIN = 2500 - NONCE - TAG // FCM data messages cap out around 4 KB after base64

fun seal(note: Note, key: ByteArray): String {
    val nonce = ByteArray(NONCE).also { SecureRandom().nextBytes(it) }
    return Base64.getEncoder().encodeToString(nonce + cipher(Cipher.ENCRYPT_MODE, key, nonce).doFinal(encode(note)))
}

fun open(payload: String, key: ByteArray): Note? = runCatching {
    val bytes = Base64.getDecoder().decode(payload)
    val plain = cipher(Cipher.DECRYPT_MODE, key, bytes.copyOf(NONCE)).doFinal(bytes, NONCE, bytes.size - NONCE)
    val json = JSONObject(String(plain, Charsets.UTF_8))
    Note(json.getString("id"), json.getString("app"), json.getString("title"), json.getString("text"))
}.getOrNull()

private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply {
    init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG * 8, nonce))
}

private fun encode(note: Note): ByteArray {
    // Cut order: text, title, app, id.
    val fields = arrayOf(note.text, note.title, note.app, note.id)
    while (true) {
        val bytes = JSONObject().put("text", fields[0]).put("title", fields[1]).put("app", fields[2]).put("id", fields[3])
            .toString().toByteArray()
        val over = bytes.size - MAX_PLAIN
        if (over <= 0) return bytes
        val i = fields.indexOfFirst { it.isNotEmpty() }
        val points = fields[i].codePointCount(0, fields[i].length)
        // A code point is at most 6 bytes in JSON, so this never cuts more than needed.
        val keep = (points - maxOf(1, over / 6)).coerceAtLeast(0)
        fields[i] = fields[i].substring(0, fields[i].offsetByCodePoints(0, keep))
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
