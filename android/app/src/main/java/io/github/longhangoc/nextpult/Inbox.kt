package io.github.longhangoc.nextpult

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.io.IOException

private val fetching = Any()

/**
 * Gets what the server kept for this receiving phone and Google has not delivered.
 * Returns the server's status (404: it has no inbox yet), or null when it was not reached.
 */
fun fetchInbox(context: Context): Int? = synchronized(fetching) { fetch(context) }

private fun fetch(context: Context): Int? {
    val store = Store(context)
    if (store.role != "recv") return null
    val url = store.workerUrl ?: return null
    val key = store.key ?: return null
    // Paired before there was an inbox: what is in it came, or still comes, through Google.
    val skip = store.inboxAt < 0
    while (true) {
        val (status, body) = try {
            request("$url/inbox", JSONObject().put("box", boxOf(key)).put("after", maxOf(store.inboxAt, 0)), 8_000)
        } catch (_: IOException) {
            return null
        }
        if (status != 200) return status
        val mail = parseMail(body) ?: return null
        if (store.key?.contentEquals(key) != true) return status // paired again meanwhile
        val now = System.currentTimeMillis()
        val new = if (skip) emptyList() else mail.filter { store.claim(it.payload) }
        val messages = new.mapNotNull { item -> open(item.payload, key)?.let { it to item.age } }
        val batch = messages.map { it.first }
        messages.forEachIndexed { i, (msg, age) -> receive(context, msg, now - age, goneLater(batch, i)) }
        if (messages.any { it.second > LATE }) googleFails(context, store)
        store.inboxAt = mail.lastOrNull()?.n ?: maxOf(store.inboxAt, 0)
        if (mail.size < 100) return status
    }
}

fun googleFails(context: Context, store: Store) {
    if (store.bypass) return
    store.bypass = true
    context.show("google", context.getString(R.string.bypass_title), context.getString(R.string.bypass_text), quiet = true)
}

/**
 * Asks Google Play services to test its connection now, which makes it notice a dead one and reconnect.
 * Not a documented way, so it may do nothing. HyperOS in particular lets that connection die unnoticed.
 */
fun nudgeGoogle(context: Context) {
    for (name in listOf("GTALK_HEARTBEAT", "MCS_HEARTBEAT")) {
        runCatching {
            context.sendBroadcast(Intent("com.google.android.intent.action.$name").setPackage("com.google.android.gms"))
        }
    }
}

fun googleWorks(context: Context, store: Store) {
    if (!store.bypass) return
    store.bypass = false
    context.getSystemService(NotificationManager::class.java).cancel("google", 0)
}
