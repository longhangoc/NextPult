package io.github.longhangoc.nextpult

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class Receiver : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val store = Store(this)
        val key = store.key
        if (store.role != "recv" || key == null) return
        val note = message.data["payload"]?.let { open(it, key) }
        if (note == null) {
            store.error("Nhận tin không giải mã được. Hãy ghép đôi lại")
            return
        }
        show(note.id, note.title, note.text, note.app)
        store.error(null)
        store.event("Nhận")
    }
}
