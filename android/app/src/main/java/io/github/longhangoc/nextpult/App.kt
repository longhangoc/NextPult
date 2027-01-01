package io.github.longhangoc.nextpult

import android.app.Application
import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import org.json.JSONObject

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // Must happen here: FCM can start the process without any activity.
        prefs().getString("firebase", null)?.let { initFirebase(JSONObject(it)) }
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

fun Context.prefs() = getSharedPreferences("nextpult", Context.MODE_PRIVATE)
