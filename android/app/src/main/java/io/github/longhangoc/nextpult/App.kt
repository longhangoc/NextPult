package io.github.longhangoc.nextpult

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import org.json.JSONObject

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // Must happen here: FCM can start the process without any activity.
        val store = Store(this)
        store.firebaseConfig?.let { saved ->
            runCatching { initFirebase(JSONObject(saved)) }.onFailure { store.error("Cấu hình máy chủ hỏng") }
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

/** [replyTo] adds an inline reply button for that source notification. */
fun Context.show(
    tag: String, title: String, text: String, app: String? = null, pkg: String? = null,
    replyTo: String? = null, quiet: Boolean = false,
) {
    val manager = getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel("mirror", "Thông báo nhận", NotificationManager.IMPORTANCE_HIGH))
    val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    val builder = Notification.Builder(this, "mirror")
        .setSmallIcon(R.drawable.ic_stat)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))
        .setSubText(app)
        .setContentIntent(open)
        .setAutoCancel(true)
        .setOnlyAlertOnce(quiet)
    pkg?.let { History.icon(this, it) }?.takeIf { it.exists() }?.let { builder.setLargeIcon(BitmapFactory.decodeFile(it.path)) }
    // Below Android 12 a notification action cannot require unlocking, so replying happens in the app.
    if (replyTo != null && Build.VERSION.SDK_INT >= 31) {
        val intent = Intent(this, ReplyReceiver::class.java)
            .setData(Uri.fromParts("nextpult-reply", replyTo, null))
            .putExtra("id", replyTo).putExtra("pkg", pkg).putExtra("app", app).putExtra("title", title)
        val pending = PendingIntent.getBroadcast(
            this, 0, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        builder.addAction(
            Notification.Action.Builder(null, "Trả lời", pending)
                .addRemoteInput(RemoteInput.Builder(REPLY_KEY).setLabel("Nhập câu trả lời").build())
                .setAuthenticationRequired(true)
                .build(),
        )
    }
    // Android silently drops new notifications once an app has about 50 on screen.
    val active = manager.activeNotifications.map { (it.tag ?: "") to it.postTime }
    toCancel(active, tag, 40).forEach { manager.cancel(it, 0) }
    manager.notify(tag, 0, builder.build())
}
