package io.github.longhangoc.nextpult

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Receiver : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        prefs().edit().putString("last", "Nhận lúc $time: ${message.data["payload"]}").apply()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("mirror", "Thông báo nhận", NotificationManager.IMPORTANCE_HIGH))
        manager.notify(
            message.messageId.hashCode(),
            Notification.Builder(this, "mirror")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("NextPult")
                .setContentText(message.data["payload"])
                .build(),
        )
    }
}
