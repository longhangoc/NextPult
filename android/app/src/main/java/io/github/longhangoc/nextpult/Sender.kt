package io.github.longhangoc.nextpult

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

class Listener : NotificationListenerService() {
    private val sent = LinkedHashMap<String, String>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val store = Store(this)
        if (store.role != "send") return
        val pairing = store.pairing ?: return
        val n = sbn.notification
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: n.extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return
        val fingerprint = "$title\u0000$text"
        val forward = shouldForward(
            sbn.packageName,
            store.allowedApps,
            n.flags and Notification.FLAG_ONGOING_EVENT != 0,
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
        enqueue(this, sbn.key, pairing, seal(Note(sbn.key, app, title, text), pairing.key))
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        sent.remove(sbn.key)
    }
}

/** A newer version of the same notification replaces one still waiting, so retries cannot reorder them. */
fun enqueue(context: Context, id: String, pairing: Pairing, payload: String) {
    val request = OneTimeWorkRequestBuilder<SendWorker>()
        .setInputData(workDataOf("payload" to payload, "pair" to pairId(pairing), "at" to System.currentTimeMillis()))
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(id, ExistingWorkPolicy.REPLACE, request)
}

class SendWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val store = Store(applicationContext)
        val pairing = store.pairing ?: return Result.failure()
        val payload = inputData.getString("payload") ?: return Result.failure()
        // Sealed with an older key: the receiver could not read it.
        if (inputData.getInt("pair", 0) != pairId(pairing)) return Result.failure()
        if (System.currentTimeMillis() - inputData.getLong("at", 0) > TimeUnit.HOURS.toMillis(24)) {
            store.error("Bỏ một tin không gửi được trong 24 giờ")
            return Result.failure()
        }
        val status = try {
            post(pairing, payload)
        } catch (e: IOException) {
            store.error("Chưa gửi được, sẽ thử lại")
            return Result.retry()
        }
        return when (outcome(status)) {
            Outcome.DONE -> {
                store.error(null)
                store.event("Gửi")
                Result.success()
            }
            Outcome.RETRY -> {
                store.error("Máy chủ báo $status, sẽ thử lại")
                Result.retry()
            }
            Outcome.UNPAIR -> {
                // A re-pair may have happened while this request was in flight.
                if (store.pairing?.token == pairing.token) {
                    store.pairing = null
                    store.error("Máy nhận đã đổi mã. Hãy ghép đôi lại")
                    applicationContext.show("unpaired", "NextPult đã ngừng gửi", "Mở app và quét lại mã trên máy nhận.")
                }
                Result.failure()
            }
            Outcome.DROP -> {
                store.error("Máy chủ từ chối tin (mã $status)")
                Result.failure()
            }
        }
    }

    private fun post(pairing: Pairing, payload: String): Int {
        val http = URL("${pairing.url}/send").openConnection() as HttpURLConnection
        try {
            http.requestMethod = "POST"
            http.doOutput = true
            http.connectTimeout = 15_000
            http.readTimeout = 15_000
            http.instanceFollowRedirects = false
            http.setRequestProperty("content-type", "application/json")
            val body = JSONObject().put("token", pairing.token).put("payload", payload)
            http.outputStream.use { it.write(body.toString().toByteArray()) }
            return http.responseCode
        } finally {
            http.disconnect()
        }
    }
}
