package io.github.longhangoc.nextpult

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class Listener : NotificationListenerService() {
    private val sent = LinkedHashMap<String, String>()

    private val ringing = HashSet<String>()

    // shortcut: in memory only (a PendingIntent cannot be saved), so a restart of the app forgets them.
    val replies = ReplyCache<Reply>(100)

    private fun remember(sbn: StatusBarNotification) {
        if (sbn.packageName !in Store(this).allowedApps) return
        val action = replyAction(sbn.notification) ?: return
        replies.put(sbn.key, titleOf(sbn.notification), Reply(sbn.packageName, action.actionIntent, action.remoteInputs))
    }

    override fun onListenerConnected() {
        instance = this
        Heartbeat.schedule(this) // also restarts it after a reboot
        runCatching { activeNotifications?.forEach(::remember) }
    }

    override fun onListenerDisconnected() {
        instance = null
    }

    companion object {
        @Volatile var instance: Listener? = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val store = Store(this)
        if (store.role != "send") return
        val pairing = store.pairing ?: return
        remember(sbn)
        val n = sbn.notification
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: n.extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return
        val fingerprint = "$title\u0000$text"
        val call = isRinging(n.category, n.fullScreenIntent != null, n.extras.getInt("android.callType", 0))
        // Answered: the notification stays but the other phone must stop ringing.
        if (!call && ringing.remove(sbn.key)) enqueue(this, "gone:${sbn.key}", Msg.Gone(sbn.key))
        val forward = shouldForward(
            sbn.packageName,
            store.allowedApps,
            !call && n.flags and Notification.FLAG_ONGOING_EVENT != 0, // ringing calls are ongoing
            n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            fingerprint,
            sent[sbn.key],
        )
        if (!forward) return
        sent[sbn.key] = fingerprint
        if (sent.size > 200) sent.remove(sent.keys.first())
        val app = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        }.getOrDefault(sbn.packageName)
        val context = applicationContext
        thread { sendIcon(context, sbn.packageName, pairing) } // drawing and compressing is not main-thread work
        if (call) ringing.add(sbn.key)
        // Some apps remove and repost: a "gone" still waiting must not delete the new one.
        WorkManager.getInstance(this).cancelUniqueWork("gone:${sbn.key}")
        enqueue(this, sbn.key, Msg.Note(sbn.key, sbn.packageName, app, title, text, replyAction(n) != null, call))
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        sent.remove(sbn.key)
        val rang = ringing.remove(sbn.key)
        // Music players and other ongoing notifications were never forwarded.
        if (!rang && sbn.notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        val store = Store(this)
        // Not only what is in [sent]: that is lost when the process restarts.
        if (store.role != "send" || sbn.packageName !in store.allowedApps) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        // Its own queue name, so it cannot replace a message that is still waiting to be sent.
        enqueue(this, "gone:${sbn.key}", Msg.Gone(sbn.key))
    }
}

/** What it takes to answer a chat. Equal when it is the same button, which [ReplyCache] relies on. */
data class Reply(val pkg: String, val intent: PendingIntent, val inputs: Array<RemoteInput>) {
    override fun equals(other: Any?) = other is Reply && other.intent == intent
    override fun hashCode() = intent.hashCode()
}

private fun titleOf(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()

private fun replyAction(n: Notification): Notification.Action? = n.actions
    ?.filter { action -> action.remoteInputs?.any { it.allowFreeFormInput } == true }
    ?.let { found -> found.firstOrNull { Build.VERSION.SDK_INT >= 28 && it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY } ?: found.firstOrNull() }

/** Once per app and pairing; marked as sent only after the server accepted it. */
private fun sendIcon(context: Context, pkg: String, pairing: Pairing) {
    val mark = "${pairId(pairing)}:$pkg"
    if (mark in Store(context).sentIcons) return
    val drawable = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull() ?: return
    for ((size, quality) in listOf(72 to 80, 56 to 70, 48 to 60, 32 to 50)) {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(bitmap))
        val bytes = ByteArrayOutputStream()
        @Suppress("DEPRECATION") // WEBP_LOSSY needs API 30
        bitmap.compress(Bitmap.CompressFormat.WEBP, quality, bytes)
        val icon = Msg.Icon(pkg, Base64.getEncoder().encodeToString(bytes.toByteArray()))
        if (fits(icon)) return enqueue(context, "icon:$pkg", icon, iconMark = mark)
    }
}

/** The name the owner gave this phone, or its model. */
fun deviceName(context: Context): String =
    Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL

/** Tells the receiver where to send replies. */
fun sendHello(context: Context) {
    if (FirebaseApp.getApps(context).isEmpty() || Store(context).pairing == null) return
    Heartbeat.schedule(context, 5_000) // so the receiver sees the battery right away
    FirebaseMessaging.getInstance().token.addOnSuccessListener { enqueue(context, "hello", Msg.Hello(it, deviceName(context))) }
}

@Synchronized
fun handleReply(context: Context, reply: Msg.Reply, lowered: Boolean) {
    val store = Store(context)
    val now = System.currentTimeMillis()
    // Tells a slow delivery from a slow app, and whether FCM downgraded the message.
    val delay = context.getString(if (lowered) R.string.delay_lowered else R.string.delay_kept, (now - reply.at) / 1000)
    val recent = store.seenReplies.filter { now - it.substringAfter(' ').toLong() < 20 * 60_000 }.toSet()
    val seen = recent.map { it.substringBefore(' ') }.toSet()
    if (reply.rid in seen) return
    store.seenReplies = recent + "${reply.rid} $now"
    // Keeps the phone awake long enough for the messaging app to send, even with the screen off.
    context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nextpult:reply")
        .acquire(30_000)
    val problem = if (!acceptReply(reply, now, seen)) {
        context.getString(R.string.reply_old)
    } else {
        runCatching { deliver(context, store, reply) }.getOrElse { context.getString(R.string.app_refused, it.javaClass.simpleName) }
    }
    if (problem == null) store.event(context.getString(R.string.event_replied)) else store.error(context.getString(R.string.reply_error, problem))
    showReplied(context, reply, problem)
    sendNow(context, "result:${reply.rid}", Msg.Result(reply.rid, problem == null, problem?.let { "$it ($delay)" } ?: delay))
}

/**
 * Tells the owner what was sent in their name. It also matters for delivery: FCM lowers the
 * priority of an app whose high-priority messages never show anything.
 */
private fun showReplied(context: Context, reply: Msg.Reply, problem: String?) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel("replied", context.getString(R.string.channel_replied), NotificationManager.IMPORTANCE_LOW))
    val title = context.getString(if (problem == null) R.string.replied_to else R.string.not_replied_to, reply.title)
    manager.notify(
        reply.rid, 0,
        Notification.Builder(context, "replied")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(problem ?: reply.text)
            .setGroup(reply.rid)
            .setTimeoutAfter(10 * 60_000L)
            .build(),
    )
}

/** Returns why the reply could not be delivered, or null once it was. */
private fun deliver(context: Context, store: Store, reply: Msg.Reply): String? {
    // The process may have just been started by FCM, before the system rebound the listener.
    if (Listener.instance == null) {
        NotificationListenerService.requestRebind(ComponentName(context, Listener::class.java))
        repeat(50) { if (Listener.instance == null) Thread.sleep(100) }
    }
    val listener = Listener.instance ?: return context.getString(R.string.no_listener)
    val sbn = listener.activeNotifications?.firstOrNull { it.key == reply.id }
    val button = if (sbn != null) {
        // Some apps reuse one notification for different chats: never answer a different person.
        if (titleOf(sbn.notification) != reply.title) return context.getString(R.string.title_changed)
        replyAction(sbn.notification)?.let { Reply(sbn.packageName, it.actionIntent, it.remoteInputs) }
            ?: return context.getString(R.string.no_reply_action)
    } else {
        // Read or dismissed on this phone: the button seen earlier usually still works.
        listener.replies.get(reply.id, reply.title) ?: return context.getString(R.string.original_gone)
    }
    // Only apps the user chose to forward can be replied to.
    if (button.pkg !in store.allowedApps) return context.getString(R.string.original_gone)
    val inputs = button.inputs.filter { it.allowFreeFormInput }.toTypedArray()
    val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, reply.text) } }
    val fill = Intent()
    RemoteInput.addResultsToIntent(inputs, fill, results)
    button.intent.send(context, 0, fill)
    return null
}

/**
 * Replies and their results are sent straight away, because some phones hold background jobs back;
 * the queue is only the fallback. Must not run on the main thread.
 */
fun sendNow(context: Context, name: String, msg: Msg, rid: String? = null) {
    val target = Store(context).target() ?: return
    val status = runCatching { post(target, seal(msg, target.key), 8_000) }.getOrNull()
    if (status == 200) {
        rid?.let { History.status(context, it, "server") }
    } else {
        enqueue(context, name, msg, rid = rid) // the queue handles retries, unpairing and errors
    }
}

private fun post(pairing: Pairing, payload: String, timeout: Int): Int {
    val http = URL("${pairing.url}/send").openConnection() as HttpURLConnection
    try {
        http.requestMethod = "POST"
        http.doOutput = true
        http.connectTimeout = timeout
        http.readTimeout = timeout
        http.instanceFollowRedirects = false
        http.setRequestProperty("content-type", "application/json")
        val body = JSONObject().put("token", pairing.token).put("payload", payload)
        http.outputStream.use { it.write(body.toString().toByteArray()) }
        return http.responseCode
    } finally {
        http.disconnect()
    }
}

/** A newer message of the same [name] replaces one still waiting, so retries cannot reorder them. */
fun enqueue(context: Context, name: String, msg: Msg, iconMark: String? = null, rid: String? = null) {
    val target = Store(context).target() ?: return
    val data = workDataOf(
        "payload" to seal(msg, target.key), "pair" to pairId(target), "at" to System.currentTimeMillis(),
        "icon" to iconMark, "rid" to rid, "note" to (msg is Msg.Note),
    )
    // Ordinary jobs wait out Doze until the screen comes on; expedited ones run at once.
    val request = OneTimeWorkRequestBuilder<SendWorker>()
        .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        .setInputData(data)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, request)
}

class SendWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    // Android 11 and older run expedited work as a foreground service, which must show something.
    override fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("sending", applicationContext.getString(R.string.channel_sending), NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(applicationContext, "sending")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(applicationContext.getString(R.string.sending_title))
            .build()
        return ForegroundInfo(1, notification)
    }

    override fun doWork(): Result {
        val store = Store(applicationContext)
        val pairing = store.target() ?: return fail(store)
        val payload = inputData.getString("payload") ?: return fail(store)
        // Sealed with an older key: the receiver could not read it.
        if (inputData.getInt("pair", 0) != pairId(pairing)) return fail(store)
        if (System.currentTimeMillis() - inputData.getLong("at", 0) > TimeUnit.HOURS.toMillis(24)) {
            store.error(applicationContext.getString(R.string.dropped_old))
            return fail(store)
        }
        val status = try {
            post(pairing, payload, 15_000)
        } catch (e: IOException) {
            store.error(applicationContext.getString(R.string.will_retry))
            return Result.retry()
        }
        return when (outcome(status)) {
            Outcome.DONE -> {
                inputData.getString("rid")?.let { History.status(applicationContext, it, "server") }
                inputData.getString("icon")?.let { store.sentIcons += it }
                store.error(null)
                if (inputData.getBoolean("note", false)) store.event(applicationContext.getString(R.string.event_sent))
                Result.success()
            }
            Outcome.RETRY -> {
                store.error(applicationContext.getString(R.string.server_retry, status))
                Result.retry()
            }
            Outcome.UNPAIR -> {
                // A re-pair may have happened while this request was in flight.
                if (store.target()?.token == pairing.token) {
                    if (store.role == "send") {
                        store.pairing = null
                        store.peerName = null
                        store.error(applicationContext.getString(R.string.receiver_changed))
                        applicationContext.show("unpaired", applicationContext.getString(R.string.stopped_title), applicationContext.getString(R.string.stopped_text))
                    } else {
                        store.peerToken = null
                    }
                }
                fail(store)
            }
            Outcome.DROP -> {
                store.error(applicationContext.getString(R.string.server_refused, status))
                fail(store)
            }
        }
    }

    private fun fail(store: Store): Result {
        inputData.getString("rid")?.let { replyFailed(applicationContext, it) }
        return Result.failure()
    }
}
