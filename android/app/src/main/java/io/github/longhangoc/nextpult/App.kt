package io.github.longhangoc.nextpult

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import org.json.JSONObject

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // Must happen here: FCM can start the process without any activity.
        // Shown until version 1.1.1, with the sender's battery.
        getSystemService(NotificationManager::class.java).deleteNotificationChannel("status")
        val store = Store(this)
        store.firebaseConfig?.let { saved ->
            runCatching { initFirebase(JSONObject(saved)) }.onFailure { store.error(getString(R.string.config_broken)) }
        }
    }

    fun initFirebase(config: JSONObject) {
        if (FirebaseApp.getApps(this).isNotEmpty()) return
        FirebaseApp.initializeApp(
            this,
            FirebaseOptions.Builder()
                .setProjectId(config.getString("projectId"))
                .setApplicationId(config.getString("appId"))
                .setApiKey(config.getString("apiKey"))
                .setGcmSenderId(config.getString("senderId"))
                .build(),
        )
    }
}

const val REPLY_KEY = "reply"

/**
 * [chat] stacks messages like a messaging app ([mine] marks the user's own);
 * [replyTo] adds an inline reply button for that source notification; [at] is when it was sent.
 */
fun Context.show(
    tag: String, title: String, text: String, app: String? = null, pkg: String? = null,
    replyTo: String? = null, quiet: Boolean = false, chat: Boolean = false, mine: Boolean = false, at: Long? = null,
) {
    val manager = getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel("mirror", getString(R.string.channel_mirror), NotificationManager.IMPORTANCE_HIGH))
    val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    val shown = if (chat) manager.activeNotifications.firstOrNull { it.tag == tag }?.notification else null
    val builder = Notification.Builder(this, "mirror")
        .setSmallIcon(R.drawable.ic_stat)
        .setWhen(at ?: shown?.`when` ?: System.currentTimeMillis())
        .setContentTitle(title)
        .setContentText(text)
        .setSubText(app)
        .setContentIntent(open)
        .setAutoCancel(true)
        .setOnlyAlertOnce(quiet)
        .setGroup(tag) // its own group, so Android does not bundle ours together
    if (chat) {
        // Continue the conversation already on screen; once dismissed it starts over.
        @Suppress("DEPRECATION") // the Person overloads need API 28
        // Reading the style back needs Android 9; older phones show the latest message only.
        val previous = if (Build.VERSION.SDK_INT >= 28 && shown != null) {
            Notification.Builder.recoverBuilder(this, shown).style as? Notification.MessagingStyle
        } else {
            null
        }
        val style = previous ?: Notification.MessagingStyle(getString(R.string.you))
        val sender = if (mine) null else title
        val last = style.messages.lastOrNull()
        @Suppress("DEPRECATION")
        if (last?.text?.toString() != text || last.sender?.toString() != sender) {
            style.addMessage(text, System.currentTimeMillis(), sender)
        }
        builder.setStyle(style).setCategory(Notification.CATEGORY_MESSAGE)
    } else {
        builder.setStyle(Notification.BigTextStyle().bigText(text))
    }
    pkg?.let { History.icon(this, it) }?.takeIf { it.exists() }?.let { builder.setLargeIcon(BitmapFactory.decodeFile(it.path)) }
    // No unlock required, by the owner's choice: whoever holds this phone can reply.
    if (replyTo != null) {
        val intent = Intent(this, ReplyReceiver::class.java)
            .setData(Uri.fromParts("nextpult-reply", tag, null))
            .putExtra("id", replyTo).putExtra("tag", tag).putExtra("pkg", pkg).putExtra("app", app).putExtra("title", title)
        val pending = PendingIntent.getBroadcast(
            this, 0, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        builder.addAction(
            Notification.Action.Builder(null, getString(R.string.reply), pending)
                .addRemoteInput(RemoteInput.Builder(REPLY_KEY).setLabel(getString(R.string.reply_hint)).build())
                .build(),
        )
    }
    val code = if (pkg != null && !mine) otpCode(title, text) else null // pkg: only mirrored notifications
    if (code != null) {
        val copy = Intent(this, CopyReceiver::class.java)
            .setData(Uri.fromParts("nextpult-copy", tag, null)).putExtra("code", code)
        val pending = PendingIntent.getBroadcast(this, 0, copy, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        builder.addAction(Notification.Action.Builder(null, getString(R.string.copy_code, code), pending).build())
    }
    // Android silently drops new notifications once an app has about 50 on screen.
    val active = manager.activeNotifications.map { (it.tag ?: "") to it.postTime }
    toCancel(active, tag, 40).forEach { manager.cancel(it, 0) }
    manager.notify(tag, 0, builder.build())
}

/** Rings like a call until the sender's notification goes away, at most 45 seconds. */
fun Context.showCall(tag: String, title: String, text: String, app: String, pkg: String, at: Long) {
    val manager = getSystemService(NotificationManager::class.java)
    val channel = NotificationChannel("calls", getString(R.string.channel_calls), NotificationManager.IMPORTANCE_HIGH)
    channel.setSound(
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build(),
    )
    channel.enableVibration(true)
    channel.vibrationPattern = longArrayOf(0, 800, 600, 800, 600, 800)
    manager.createNotificationChannel(channel)
    val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    val builder = Notification.Builder(this, "calls")
        .setWhen(at)
        .setSmallIcon(R.drawable.ic_stat)
        .setContentTitle(title)
        .setContentText(text)
        .setSubText(app)
        .setContentIntent(open)
        .setAutoCancel(true)
        .setCategory(Notification.CATEGORY_CALL)
        .setGroup(tag)
        .setTimeoutAfter(45_000)
    History.icon(this, pkg)?.takeIf { it.exists() }?.let { builder.setLargeIcon(BitmapFactory.decodeFile(it.path)) }
    val notification = builder.build()
    notification.flags = notification.flags or Notification.FLAG_INSISTENT // keep ringing
    manager.notify(tag, 0, notification)
}

fun Context.copySecret(text: String) {
    val clip = ClipData.newPlainText("NextPult", text)
    // Keeps it out of the clipboard preview; the constant itself needs API 33.
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

class CopyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        intent.getStringExtra("code")?.let(context::copySecret)
    }
}
