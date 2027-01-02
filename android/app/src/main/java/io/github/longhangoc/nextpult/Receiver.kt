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
        val msg = message.data["payload"]?.let { open(it, key) }
        if (msg == null) {
            store.error(getString(R.string.undecryptable))
            return
        }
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
        store.senderSeen = System.currentTimeMillis()
        when (msg) {
            is Msg.Note -> {
                if (msg.call) showCall("${msg.id}#call", msg.title, msg.text, msg.app, msg.pkg) else show(
                    "${msg.id}#${System.currentTimeMillis()}", // one notification per message
                    msg.title, msg.text, msg.app, msg.pkg,
                    replyTo = msg.id.takeIf { msg.canReply && store.peerToken != null }, chat = msg.canReply,
                )
                History.add(this, entry(msg, System.currentTimeMillis()))
                store.error(null)
                store.event(getString(R.string.event_received))
            }
            // shortcut: shows nothing; if FCM ever lowers our priority, repost the status here.
            is Msg.Gone -> {
                val manager = getSystemService(NotificationManager::class.java)
                goneTags(manager.activeNotifications.mapNotNull { it.tag }, msg.id).forEach { manager.cancel(it, 0) }
            }
            is Msg.Ping -> onPing(this, msg)
            is Msg.Icon -> History.icon(this, msg.pkg)?.let { file ->
                runCatching { file.writeBytes(Base64.getDecoder().decode(msg.data)) }
                store.changed()
            }
            is Msg.Hello -> {
                store.peerToken = msg.token
                store.peerName = msg.name.ifEmpty { null }
                sendNow(this, "welcome", Msg.Welcome(deviceName(this))) // tells the sender it worked
            }
            is Msg.Result -> if (msg.ok) {
                History.status(this, msg.rid, if (msg.confirmed) "sent" else "passed", msg.reason)
            } else {
                replyFailed(this, msg.rid, msg.reason)
            }
            is Msg.Reply, is Msg.Welcome, is Msg.Check -> Unit // for the sending phone, or handled above
        }
    }

    override fun onNewToken(token: String) {
        if (Store(this).role == "send") sendHello(this)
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
