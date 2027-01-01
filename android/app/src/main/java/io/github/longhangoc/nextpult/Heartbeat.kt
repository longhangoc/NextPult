package io.github.longhangoc.nextpult

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.SystemClock
import kotlin.concurrent.thread

private const val EVERY = 15 * 60_000L
private const val LOW_BATTERY = 15

// Alarms that may fire in Doze; ordinary background jobs are held back for hours there.
private fun alarm(context: Context, target: Class<out BroadcastReceiver>, delay: Long) {
    val pending = PendingIntent.getBroadcast(
        context, 0, Intent(context, target), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    context.getSystemService(AlarmManager::class.java)
        .setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delay, pending)
}

/** On the sending phone: says "still here" with the battery level. */
class Heartbeat : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store(context)
        if (store.role != "send" || store.pairing == null) return // stops by not rescheduling
        schedule(context)
        val battery = context.getSystemService(BatteryManager::class.java)
        val ping = Msg.Ping(battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY), battery.isCharging)
        val done = goAsync()
        thread {
            try {
                sendNow(context, "ping", ping)
            } finally {
                done.finish()
            }
        }
    }

    companion object {
        fun schedule(context: Context, delay: Long = EVERY) = alarm(context, Heartbeat::class.java, delay)
    }
}

/** On the receiving phone: fires when the sender has been silent for too long. */
class Watchdog : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store(context)
        if (store.role != "recv" || store.peerToken == null || store.senderSeen == 0L) return
        val silent = System.currentTimeMillis() - store.senderSeen
        if (silent < LOST_AFTER) {
            alarm(context, Watchdog::class.java, LOST_AFTER - silent) // other messages arrived meanwhile
        } else {
            context.show(
                "lost", context.getString(R.string.lost_title),
                context.getString(R.string.lost_text, store.peerName ?: context.getString(R.string.the_sender), silent / 60_000),
            )
        }
    }
}

/**
 * The receiver's answer to a ping. Keeping a visible, silent status also matters for delivery:
 * FCM lowers the priority of an app whose high-priority messages never show anything.
 */
fun onPing(context: Context, ping: Msg.Ping) {
    val store = Store(context)
    store.senderBattery = ping.battery
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.cancel("lost", 0)
    manager.createNotificationChannel(NotificationChannel("status", context.getString(R.string.channel_status), NotificationManager.IMPORTANCE_LOW))
    val name = store.peerName ?: context.getString(R.string.sender)
    manager.notify(
        "status", 0,
        Notification.Builder(context, "status")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(context.getString(if (ping.charging) R.string.status_charging else R.string.status_battery, name, ping.battery))
            .setGroup("status")
            .setOnlyAlertOnce(true)
            .build(),
    )
    if (ping.battery <= LOW_BATTERY && !ping.charging) {
        context.show("battery", context.getString(R.string.battery_low, name), context.getString(R.string.battery_left, ping.battery), quiet = true)
    } else {
        manager.cancel("battery", 0)
    }
    alarm(context, Watchdog::class.java, LOST_AFTER)
}

/** A restart or an app update drops every alarm, so the receiver's watchdog has to be set again. */
class Restart : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val store = Store(context)
        // A battery level means this sender does send signals.
        if (store.role != "recv" || store.peerToken == null || store.senderBattery < 0) return
        alarm(context, Watchdog::class.java, restartDelay(System.currentTimeMillis() - store.senderSeen))
    }
}
