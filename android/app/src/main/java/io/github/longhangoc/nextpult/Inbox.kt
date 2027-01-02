package io.github.longhangoc.nextpult

import android.app.NotificationManager
import android.content.Context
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
        val messages = new.mapNotNull { item -> open(item.payload, key)?.let { Triple(it, item.age, batteryOf(item.payload, key)) } }
        val batch = messages.map { it.first }
        messages.forEachIndexed { i, (msg, age, battery) -> receive(context, msg, now - age, goneLater(batch, i), battery) }
        // Only these are sent for immediate delivery every time.
        if (messages.any { (msg, age) -> msg is Msg.Note && age > LATE }) googleFails(context, store)
        store.inboxAt = mail.lastOrNull()?.n ?: maxOf(store.inboxAt, 0)
        if (mail.size < 100) return status
    }
}

fun googleFails(context: Context, store: Store) {
    if (store.bypass) return
    store.bypass = true
    Watchdog.schedule(context, FETCH_EVERY)
    context.show("google", context.getString(R.string.bypass_title), context.getString(R.string.bypass_text), quiet = true)
}

fun googleWorks(context: Context, store: Store) {
    if (!store.bypass) return
    store.bypass = false
    context.getSystemService(NotificationManager::class.java).cancel("google", 0)
}
