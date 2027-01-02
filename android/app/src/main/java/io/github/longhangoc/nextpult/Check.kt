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
fun probe(self: Pairing, seconds: Long = 20): Fault? {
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

/** Blocks for up to about 50 seconds; the answer is ready to show. */
fun checkConnection(context: Context): String {
    val store = Store(context)
    val target = store.target() ?: return context.getString(R.string.not_paired)
    val token = runCatching { Tasks.await(FirebaseMessaging.getInstance().token, 15, TimeUnit.SECONDS) }.getOrNull()
    val fault = if (token == null) Fault.PHONE else probe(Pairing(target.url, token, target.key))
    return when {
        fault == Fault.SERVER -> context.getString(R.string.check_server)
        fault == Fault.GOOGLE -> context.getString(R.string.check_google)
        fault == Fault.PHONE -> context.getString(R.string.check_phone)
        store.senderQuiet() -> context.getString(R.string.check_sender, store.peerName ?: context.getString(R.string.the_sender))
        else -> context.getString(R.string.check_ok)
    }
}
