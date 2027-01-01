package io.github.longhangoc.nextpult

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.Base64
import java.util.UUID

class Receiver : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val store = Store(this)
        val sending = store.role == "send"
        val key = (if (sending) store.pairing?.key else store.key) ?: return
        val msg = message.data["payload"]?.let { open(it, key) }
        if (msg == null) {
            store.error("Nhận tin không giải mã được. Hãy ghép đôi lại")
            return
        }
        if (sending) {
            if (msg is Msg.Reply) handleReply(this, msg)
            return
        }
        when (msg) {
            is Msg.Note -> {
                History.add(this, entry(msg, System.currentTimeMillis()))
                show(msg.id, msg.title, msg.text, msg.app, msg.pkg, msg.id.takeIf { msg.canReply && store.peerToken != null })
                store.error(null)
                store.event("Nhận")
            }
            is Msg.Icon -> History.icon(this, msg.pkg)?.let { file ->
                runCatching { file.writeBytes(Base64.getDecoder().decode(msg.data)) }
                store.changed()
            }
            is Msg.Hello -> store.peerToken = msg.token
            is Msg.Result -> {
                History.status(this, msg.rid, if (msg.ok) "sent" else "failed")
                if (!msg.ok) show("reply-failed", "Không gửi được câu trả lời", "Mở app trên máy gửi để kiểm tra.")
            }
            is Msg.Reply -> Unit // only the sending phone acts on replies
        }
    }

    override fun onNewToken(token: String) {
        if (Store(this).role == "send") sendHello(this)
    }
}

/** Queues a reply from the receiving phone and records it in the history. */
fun sendReply(context: Context, id: String, text: String) {
    val reply = Msg.Reply(id, UUID.randomUUID().toString(), text, System.currentTimeMillis())
    History.add(context, replyEntry(id, reply.rid, text, reply.at))
    // A reply is never cut short: better to fail than to send half a sentence.
    if (Store(context).target() == null || !fits(reply)) {
        History.status(context, reply.rid, "failed")
        return
    }
    enqueue(context, "reply:${reply.rid}", reply, rid = reply.rid)
}

class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY_KEY)?.toString()
        val id = intent.getStringExtra("id")
        if (text.isNullOrBlank() || id == null) return
        sendReply(context, id, text)
        // Reposting stops the spinner on the notification.
        context.show(
            id, intent.getStringExtra("title").orEmpty(), "Bạn: $text",
            intent.getStringExtra("app"), intent.getStringExtra("pkg"),
        )
    }
}
