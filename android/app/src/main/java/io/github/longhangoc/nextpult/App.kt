package io.github.longhangoc.nextpult

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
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

fun Context.show(tag: String, title: String, text: String, app: String? = null) {
    val manager = getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel("mirror", "Thông báo nhận", NotificationManager.IMPORTANCE_HIGH))
    manager.notify(
        tag,
        0,
        Notification.Builder(this, "mirror")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSubText(app)
            .setAutoCancel(true)
            .build(),
    )
}
