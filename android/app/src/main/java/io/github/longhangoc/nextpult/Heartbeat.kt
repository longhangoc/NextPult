package io.github.longhangoc.nextpult

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.SystemClock
import kotlin.concurrent.thread

// Alarms that may fire in Doze; ordinary background jobs are held back for hours there.
private fun alarm(context: Context, target: Class<out BroadcastReceiver>, delay: Long) {
    val pending = PendingIntent.getBroadcast(
        context, 0, Intent(context, target), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    context.getSystemService(AlarmManager::class.java)
        .setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delay, pending)
}

/** Null when Android does not know the level; it then answers with a meaningless number. */
fun battery(context: Context): Msg.Ping? {
    val manager = context.getSystemService(BatteryManager::class.java)
    val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    return if (level in 0..100) Msg.Ping(level, manager.isCharging) else null
}

/** On the sending phone: says "still here" with the battery level. */
class Heartbeat : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store(context)
        if (store.role != "send" || store.pairing == null) return // stops by not rescheduling
        schedule(context)
        val done = goAsync()
        thread {
            try {
                sendNow(context, "ping", battery(context) ?: Msg.Ping(-1, false))
            } finally {
                done.finish()
            }
        }
    }

    companion object {
        fun schedule(context: Context, delay: Long = SIGNAL_EVERY) = alarm(context, Heartbeat::class.java, delay)
    }
}

/** On the receiving phone: when Google has been silent for a while, looks in the inbox on the server. */
class Watchdog : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store(context)
        if (store.role != "recv" || store.peerToken == null || store.senderSeen == 0L) return
        schedule(context, if (store.bypass) FETCH_EVERY else SIGNAL_EVERY)
        val done = goAsync()
        thread {
            try {
                val status = fetchInbox(context)
                // Nothing late in the inbox: Google is fine, so there is nothing to wake.
                if (status != 200 || store.bypass) nudgeGoogle(context)
                val lost = System.currentTimeMillis() - store.senderSeen
                // Without a network this phone cannot tell.
                if (status != null && lost >= LOST_AFTER && store.toldLost != store.senderSeen) {
                    store.toldLost = store.senderSeen
                    context.show(
                        "lost", context.getString(R.string.lost_title),
                        context.getString(R.string.lost_text, store.peerName ?: context.getString(R.string.the_sender), lost / 60_000),
                    )
                }
            } finally {
                done.finish()
            }
        }
    }

    companion object {
        fun schedule(context: Context, delay: Long) = alarm(context, Watchdog::class.java, delay)
    }
}

/** [warn]: only a signal of its own warns, or every message would bring the warning back. */
fun onBattery(context: Context, ping: Msg.Ping, warn: Boolean) {
    val store = Store(context)
    store.senderBattery = ping.battery
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.cancel("lost", 0)
    if (isLow(ping)) {
        if (!warn) return
        val name = store.peerName ?: context.getString(R.string.sender)
        context.show("battery", context.getString(R.string.battery_low, name), context.getString(R.string.battery_left, ping.battery), quiet = true)
    } else {
        manager.cancel("battery", 0)
    }
}

/** A restart or an app update drops every alarm, so the receiver's watchdog has to be set again. */
class Restart : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // Gives Google time to bring what waited while the phone was off.
        if (Store(context).role == "recv") Watchdog.schedule(context, 5 * 60_000L)
    }
}
