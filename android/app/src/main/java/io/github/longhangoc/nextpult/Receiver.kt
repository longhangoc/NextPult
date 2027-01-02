package io.github.longhangoc.nextpult

import android.app.NotificationManager
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.Base64
import java.util.UUID
import kotlin.concurrent.thread

class Receiver : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val store = Store(this)
        val sending = store.role == "send"
        if (!sending && store.role != "recv") return
        val key = (if (sending) store.pairing?.key else store.key) ?: return
        val payload = message.data["payload"]
        val msg = payload?.let { open(it, key) }
        if (msg == null) {
            store.error(getString(R.string.undecryptable))
            return
        }
        if (!sending) googleWorks(this, store)
        if (msg is Msg.Check) { // our own, so it says nothing about the other phone
            checks[msg.id]?.countDown()
            return
        }
        if (sending) {
            if (msg is Msg.Welcome) store.peerName = msg.name
            if (msg is Msg.Reply) {
                val lowered = message.originalPriority == RemoteMessage.PRIORITY_HIGH &&
                    message.priority != RemoteMessage.PRIORITY_HIGH
                handleReply(this, msg, lowered)
            }
            return
        }
        store.pushSeen = System.currentTimeMillis()
        // Counted from the last message, so a busy phone is not woken for it.
        Watchdog.schedule(this, if (msg is Msg.Hello) 20_000 else SIGNAL_EVERY)
        if (store.claim(payload)) receive(this, msg, message.sentTime.takeIf { it > 0 } ?: store.pushSeen, battery = batteryOf(payload, key))
    }

    override fun onNewToken(token: String) {
        if (Store(this).role == "send") sendHello(this)
    }
}

/** Handles a message from the sender, sent at [at], on the receiving phone. [read]: seen over there meanwhile. */
fun receive(context: Context, msg: Msg, at: Long, read: Boolean = false, battery: Msg.Ping? = null) {
    val store = Store(context)
    val now = System.currentTimeMillis()
    val sent = minOf(at, now)
    // A message fetched late must not bring back an older battery level.
    if (battery != null && (sent >= store.senderSeen || store.senderSeen > now)) onBattery(context, battery, warn = msg is Msg.Ping)
    store.senderSeen = lastContact(store.senderSeen, sent, now)
    when (msg) {
        is Msg.Note -> {
            if (read) {
                // Only the history needs it.
            } else if (msg.call && now - sent < LATE) { // an old call must not ring
                context.showCall("${msg.id}#call", msg.title, msg.text, msg.app, msg.pkg, sent)
            } else {
                context.show(
                    "${msg.id}#${System.nanoTime()}", // one notification per message
                    msg.title, msg.text, msg.app, msg.pkg,
                    replyTo = msg.id.takeIf { msg.canReply && store.peerToken != null }, chat = msg.canReply, at = sent,
                )
            }
            History.add(context, entry(msg, sent))
            store.error(null)
            store.event(context.getString(R.string.event_received))
        }
        is Msg.Gone -> {
            val manager = context.getSystemService(NotificationManager::class.java)
            // It may arrive late, after the same chat got a newer message; that one stays.
            val older = manager.activeNotifications.filter { it.notification.`when` <= sent }
            goneTags(older.mapNotNull { it.tag }, msg.id).forEach { manager.cancel(it, 0) }
        }
        is Msg.Icon -> History.icon(context, msg.pkg)?.let { file ->
            runCatching { file.writeBytes(Base64.getDecoder().decode(msg.data)) }
            store.changed()
        }
        is Msg.Hello -> {
            store.peerToken = msg.token
            store.peerName = msg.name.ifEmpty { null }
            sendNow(context, "welcome", Msg.Welcome(deviceName(context))) // tells the sender it worked
        }
        is Msg.Result -> if (msg.ok) {
            History.status(context, msg.rid, if (msg.confirmed) "sent" else "passed", msg.reason)
        } else {
            replyFailed(context, msg.rid, msg.reason)
        }
        is Msg.Ping -> Unit // its battery level is all it brings
        is Msg.Reply, is Msg.Welcome, is Msg.Check -> Unit // not for the receiving phone
    }
}

/** Queues a reply from the receiving phone and records it in the history. */
fun sendReply(context: Context, id: String, title: String, text: String) {
    val reply = Msg.Reply(id, title, UUID.randomUUID().toString(), text, System.currentTimeMillis())
    History.add(context, replyEntry(id, reply.rid, text, reply.at, title))
    // A reply is never cut short: better to fail than to send half a sentence.
    if (Store(context).target() == null || !fits(reply)) {
        replyFailed(context, reply.rid)
        return
    }
    sendNow(context, "reply:${reply.rid}", reply, rid = reply.rid)
    if (Store(context).bypass) Watchdog.schedule(context, 20_000) // the result will not come through Google
}

fun replyFailed(context: Context, rid: String, reason: String = "") {
    History.status(context, rid, "failed", reason)
    context.show("reply-failed", context.getString(R.string.reply_failed), reason.ifEmpty { context.getString(R.string.check_network) })
}

class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY_KEY)?.toString()
        val id = intent.getStringExtra("id")
        if (text.isNullOrBlank() || id == null) return
        val title = intent.getStringExtra("title").orEmpty()
        val tag = intent.getStringExtra("tag") ?: id
        // Reposting stops the spinner on the notification.
        context.show(
            tag, title, text, intent.getStringExtra("app"), intent.getStringExtra("pkg"),
            replyTo = id, quiet = true, chat = true, mine = true,
        )
        val done = goAsync() // the history write is file I/O
        thread {
            try {
                sendReply(context, id, title, text)
            } finally {
                done.finish()
            }
        }
    }
}
