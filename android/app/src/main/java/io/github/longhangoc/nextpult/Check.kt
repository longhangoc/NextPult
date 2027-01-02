package io.github.longhangoc.nextpult

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.firebase.messaging.FirebaseMessaging
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Checks on their way, by id; [Receiver] counts them down when they come back. */
val checks = ConcurrentHashMap<String, CountDownLatch>()

/** Sends a message from this phone to itself, over the whole way a real one takes. Null when it came back. */
fun probe(self: Pairing, seconds: Long): Fault? {
    val id = UUID.randomUUID().toString()
    val back = CountDownLatch(1)
    checks[id] = back
    try {
        val status = try {
            post(self, seal(Msg.Check(id), self.key), 10_000)
        } catch (_: IOException) {
            null
        }
        return fault(status, back = status == 200 && back.await(seconds, TimeUnit.SECONDS))
    } finally {
        checks.remove(id)
    }
}

/** Blocks for up to about a minute; the answer is ready to show. */
fun checkConnection(context: Context): String {
    val store = Store(context)
    val target = store.target() ?: return context.getString(R.string.not_paired)
    val token = runCatching { Tasks.await(FirebaseMessaging.getInstance().token, 15, TimeUnit.SECONDS) }.getOrNull()
    fun test(seconds: Long) = if (token == null) Fault.PHONE else probe(Pairing(target.url, token, target.key), seconds)
    val first = test(10)
    val fault = if (first == Fault.PHONE) {
        nudgeGoogle(context)
        test(15)
    } else {
        first
    }
    if (fault == Fault.PHONE && store.role == "recv") googleFails(context, store)
    val inboxStatus = if (fault == Fault.SERVER) null else fetchInbox(context) // also brings the sender's last signal
    val answer = context.getString(
        when {
            fault == Fault.SERVER -> R.string.check_server
            fault == Fault.GOOGLE -> R.string.check_google
            fault == Fault.PHONE -> R.string.check_phone
            first != null -> R.string.check_fixed
            store.senderQuiet() -> R.string.check_sender
            else -> R.string.check_ok
        },
        store.peerName ?: context.getString(R.string.the_sender),
    )
    val inbox = when (inboxStatus) {
        200 -> R.string.inbox_on.takeIf { fault == Fault.PHONE }
        404 -> R.string.inbox_missing
        else -> null
    }
    val frozen = R.string.google_frozen.takeIf { first == Fault.PHONE && neverFrozen(context)?.contains(GOOGLE) == false }
    return listOfNotNull(answer, inbox?.let(context::getString), frozen?.let(context::getString)).joinToString("\n\n")
}
