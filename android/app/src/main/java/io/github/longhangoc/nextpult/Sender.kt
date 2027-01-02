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
import android.os.SystemClock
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class Listener : NotificationListenerService() {
    private val sent = LinkedHashMap<String, String>()

    private val ringing = HashSet<String>()

    // shortcut: in memory only (a PendingIntent cannot be saved), so a restart of the app forgets them.
    val replies = ReplyCache<Reply>(100)

    private fun remember(sbn: StatusBarNotification) {
        if (sbn.packageName !in Store(this).allowedApps) return
        val buttons = replyButtons(sbn).ifEmpty { return }
        val store = Store(this)
        if (sbn.packageName !in store.replyApps) store.replyApps += sbn.packageName
        replies.put(sbn.key, titleOf(sbn.notification), buttons)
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

    /** When each notification last changed or went away: an app that took a reply does one or the other. */
    val touched = ConcurrentHashMap<String, Long>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        touch(sbn)
        val store = Store(this)
        if (store.role != "send") return
        val pairing = store.pairing ?: return
        remember(sbn)
        val n = sbn.notification
        val (title, text) = textOf(n)
        if (title.isEmpty() && text.isEmpty()) return
        val fingerprint = "$title\u0000$text"
        val call = isRinging(n.category, n.fullScreenIntent != null, n.extras.getInt("android.callType", 0))
        // Answered: the notification stays but the other phone must stop ringing.
        if (!call && ringing.remove(sbn.key)) sendSoon(this, "gone:${sbn.key}", Msg.Gone(sbn.key, call = true))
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
        sendSoon(this, sbn.key, Msg.Note(sbn.key, sbn.packageName, app, title, text, replyButtons(sbn).isNotEmpty(), call))
    }

    private fun touch(sbn: StatusBarNotification) {
        if (touched.size > 200) touched.clear()
        touched[sbn.key] = SystemClock.elapsedRealtime()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        touch(sbn)
        sent.remove(sbn.key)
        val rang = ringing.remove(sbn.key)
        // Music players and other ongoing notifications were never forwarded.
        if (!rang && sbn.notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        val store = Store(this)
        // Not only what is in [sent]: that is lost when the process restarts.
        if (store.role != "send" || sbn.packageName !in store.allowedApps) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        // Its own queue name, so it cannot replace a message that is still waiting to be sent.
        sendSoon(this, "gone:${sbn.key}", Msg.Gone(sbn.key, rang))
    }
}

/** What it takes to answer a chat. Equal when it is the same button, which [ReplyCache] relies on. */
data class Reply(val pkg: String, val intent: PendingIntent, val inputs: Array<RemoteInput>) {
    override fun equals(other: Any?) = other is Reply && other.intent == intent
    override fun hashCode() = intent.hashCode()
}

private fun textOf(n: Notification): ChatText {
    fun extra(name: String) = n.extras.getCharSequence(name)?.toString()
    return chatText(
        extra("android.conversationTitle"), // Notification.EXTRA_CONVERSATION_TITLE
        extra(Notification.EXTRA_TITLE).orEmpty(),
        (extra(Notification.EXTRA_BIG_TEXT) ?: extra(Notification.EXTRA_TEXT)).orEmpty(),
    )
}

private fun titleOf(n: Notification) = textOf(n).title

/**
 * Every way to answer, best first: the button on the phone, then the ones for a watch and a car.
 * Apps such as Messenger cancel the first one early; the others often still work.
 */
private fun replyButtons(sbn: StatusBarNotification): List<Reply> {
    val n = sbn.notification
    fun pick(actions: List<Notification.Action>): Reply? {
        val found = actions.filter { action -> action.actionIntent != null && action.remoteInputs?.any { it.allowFreeFormInput } == true }
        val best = found.firstOrNull { Build.VERSION.SDK_INT >= 28 && it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY } ?: found.firstOrNull()
        return best?.let { Reply(sbn.packageName, it.actionIntent, it.remoteInputs) }
    }
    val car = runCatching { Notification.CarExtender(n).unreadConversation }.getOrNull()
    val carReply = car?.replyPendingIntent?.let { intent -> car.remoteInput?.let { Reply(sbn.packageName, intent, arrayOf(it)) } }
    return listOfNotNull(pick(n.actions.orEmpty().toList()), pick(Notification.WearableExtender(n).actions), carReply)
        // A button that opens a screen does nothing from the background, and Android reports no error.
        .filterNot { Build.VERSION.SDK_INT >= 31 && it.intent.isActivity }
        .distinct()
}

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
        .acquire(40_000)
    val started = SystemClock.elapsedRealtime()
    val problem = if (!acceptReply(reply, now, seen)) {
        context.getString(R.string.reply_old)
    } else {
        wakeScreen(context, store)
        runCatching { deliver(context, store, reply) }.getOrElse { context.getString(R.string.app_refused, it.javaClass.simpleName) }
    }
    if (problem == null) store.event(context.getString(R.string.event_replied)) else store.error(context.getString(R.string.reply_error, problem))
    // On its own thread, so the next reply does not wait for this one to be confirmed.
    thread {
        val confirmed = problem == null && appReacted(reply.id, started)
        showReplied(context, reply, problem, confirmed)
        sendNow(context, "result:${reply.rid}", Msg.Result(reply.rid, problem == null, problem?.let { "$it ($delay)" } ?: delay, confirmed))
    }
}

/**
 * With the screen off Android cuts the network of most apps, so the messaging app takes the text
 * but cannot send it. A short, dim wake-up gives it the network back.
 */
private fun wakeScreen(context: Context, store: Store) {
    val power = context.getSystemService(PowerManager::class.java)
    if (!store.wakeForReply || power.isInteractive) return
    @Suppress("DEPRECATION") // the replacement needs a visible activity
    val flags = PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP
    runCatching { power.newWakeLock(flags, "nextpult:screen").acquire(12_000) }
    Thread.sleep(1_500) // the network needs a moment to come back
}

/** Waits a little for the messaging app to update or remove the notification it was answered from. */
private fun appReacted(id: String, since: Long): Boolean {
    repeat(75) { // 15 seconds
        if ((Listener.instance?.touched?.get(id) ?: 0) > since) return true
        Thread.sleep(200)
    }
    return false
}

/**
 * Tells the owner what was sent in their name. It also matters for delivery: FCM lowers the
 * priority of an app whose high-priority messages never show anything.
 */
private fun showReplied(context: Context, reply: Msg.Reply, problem: String?, confirmed: Boolean) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel("replied", context.getString(R.string.channel_replied), NotificationManager.IMPORTANCE_LOW))
    val title = context.getString(
        when {
            problem != null -> R.string.not_replied_to
            confirmed -> R.string.replied_to
            else -> R.string.unconfirmed_to
        },
        reply.title,
    )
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
    val active = listener.activeNotifications.orEmpty()
    val sbn = active.firstOrNull { it.key == reply.id }
    // Some apps reuse one notification for different chats: never answer a different person.
    val same = sbn != null && titleOf(sbn.notification) == reply.title
    // The same chat under a newer notification, unless two people share the name.
    val newer = active.filter {
        it.key != reply.id && it.packageName == reply.id.split('|').getOrNull(1) && // a key is "user|package|id|tag|uid"
            it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 && titleOf(it.notification) == reply.title
    }.singleOrNull()
    val buttons = (if (same) replyButtons(sbn!!) else emptyList()) +
        listener.replies.get(reply.id, reply.title) + // read or dismissed on this phone: often still works
        (newer?.let(::replyButtons).orEmpty())
    // Only apps the user chose to forward can be replied to.
    val usable = buttons.distinct().filter { it.pkg in store.allowedApps }
    if (usable.isEmpty()) {
        return context.getString(
            when {
                sbn == null -> R.string.original_gone
                same -> R.string.no_reply_action
                else -> R.string.title_changed
            },
        )
    }
    for (button in usable) {
        // Cancelled means nothing was sent, so trying the next one cannot send twice.
        try {
            press(context, button, reply.text)
            return null
        } catch (_: PendingIntent.CanceledException) {
        }
    }
    return context.getString(R.string.reply_cancelled)
}

private fun press(context: Context, button: Reply, text: String) {
    val inputs = button.inputs.filter { it.allowFreeFormInput }.toTypedArray()
    val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } }
    // As the system's own reply box does. Without it the app runs at low priority, and while it is
    // frozen in the background Android may hold the reply back for two minutes.
    val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
    RemoteInput.addResultsToIntent(inputs, fill, results)
    if (Build.VERSION.SDK_INT >= 28) RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
    button.intent.send(context, 0, fill)
}

private fun sealFor(context: Context, msg: Msg, target: Pairing) =
    seal(msg, target.key, if (Store(context).role == "send") battery(context) else null)

/**
 * Messages are sent straight away, because phones hold background jobs back while locked;
 * the queue is only the fallback. Must not run on the main thread.
 */
fun sendNow(context: Context, name: String, msg: Msg, rid: String? = null) {
    val target = Store(context).target() ?: return
    val sealed = sealFor(context, msg, target)
    // Replies come from a broadcast, which Android ends after 10 seconds; a repeat is recognised by its id.
    val status = runCatching { post(target, sealed, if (msg is Msg.Reply) 4_000 else 8_000, Store(context).box(), priority(msg)) }.getOrNull()
    if (status == 200) {
        rid?.let { History.status(context, it, "server") }
        if (msg is Msg.Note) {
            Store(context).error(null)
            Store(context).event(context.getString(R.string.event_sent))
        }
    } else {
        enqueue(context, name, msg, rid = rid, sealed = sealed) // the queue handles retries, unpairing and errors
    }
}

// One thread, so a message and its "gone" leave in the order they happened.
private val outbox = Executors.newSingleThreadExecutor()

/** [sendNow] from the main thread, keeping the phone awake until it is done. */
private fun sendSoon(context: Context, name: String, msg: Msg) {
    val app = context.applicationContext
    val awake = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nextpult:send")
    awake.acquire(60_000)
    outbox.execute {
        try {
            sendNow(app, name, msg)
        } finally {
            if (awake.isHeld) awake.release()
        }
    }
}

/** [box]: the inbox that keeps a copy, for when Google does not deliver. [priority]: see the function of that name. */
fun post(pairing: Pairing, payload: String, timeout: Int, box: String? = null, priority: String? = null): Int {
    val body = JSONObject().put("token", pairing.token).put("payload", payload).put("box", box).put("priority", priority)
    return request("${pairing.url}/send", body, timeout).first
}

/** The status and, when it is a good one, the body. */
fun request(url: String, body: JSONObject, timeout: Int): Pair<Int, String> {
    val http = URL(url).openConnection() as HttpURLConnection
    try {
        http.requestMethod = "POST"
        http.doOutput = true
        http.connectTimeout = timeout
        http.readTimeout = timeout
        http.instanceFollowRedirects = false
        http.setRequestProperty("content-type", "application/json")
        http.outputStream.use { it.write(body.toString().toByteArray()) }
        val status = http.responseCode
        // Read to the end and not disconnected, so the next message reuses the connection.
        val answer = (if (status < 400) http.inputStream else http.errorStream)?.use { it.readBytes() }
        return status to if (status == 200) String(answer ?: ByteArray(0)) else ""
    } catch (e: IOException) {
        http.disconnect()
        throw e
    }
}

/**
 * Notes of the same [name] wait in line, so none is lost while offline. Anything else is a state,
 * such as the battery level, where a newer one replaces the one still waiting.
 * [sealed]: what was already tried, so a message that did arrive is recognised as the same.
 */
fun enqueue(context: Context, name: String, msg: Msg, iconMark: String? = null, rid: String? = null, sealed: String? = null) {
    val target = Store(context).target() ?: return
    val data = workDataOf(
        "payload" to (sealed ?: sealFor(context, msg, target)), "pair" to pairId(target), "at" to System.currentTimeMillis(),
        "icon" to iconMark, "rid" to rid, "note" to (msg is Msg.Note), "priority" to priority(msg),
    )
    // Ordinary jobs wait out Doze until the screen comes on; expedited ones run at once.
    val request = OneTimeWorkRequestBuilder<SendWorker>()
        .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        .setInputData(data)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
        .build()
    val policy = if (msg is Msg.Note) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE
    WorkManager.getInstance(context).enqueueUniqueWork(name, policy, request)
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
            post(pairing, payload, 15_000, store.box(), inputData.getString("priority"))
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
        return Result.success() // a failure would also drop the notes waiting in line behind this one
    }
}
