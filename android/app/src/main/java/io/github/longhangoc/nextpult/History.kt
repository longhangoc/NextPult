package io.github.longhangoc.nextpult

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import java.io.File

// shortcut: one JSON file rewritten per message; move to SQLite if the limit grows past a few thousand.
object History {
    private const val MAX = 500

    private fun file(context: Context) = AtomicFile(File(context.filesDir, "history.json"))

    @Synchronized
    fun read(context: Context): JSONArray =
        runCatching { JSONArray(String(file(context).readFully())) }.getOrDefault(JSONArray())

    @Synchronized
    private fun write(context: Context, list: JSONArray) {
        val target = file(context)
        runCatching {
            val out = target.startWrite() // throws when storage is full
            runCatching { out.write(list.toString().toByteArray()) }
                .onSuccess { target.finishWrite(out) }
                .onFailure { target.failWrite(out) }
        }
        Store(context).changed()
    }

    @Synchronized
    fun add(context: Context, item: org.json.JSONObject) = write(context, addEntry(read(context), item, MAX))

    @Synchronized
    fun status(context: Context, rid: String, status: String, reason: String = "") =
        write(context, setStatus(read(context), rid, status, reason))

    @Synchronized
    fun delete(context: Context, chat: String) = write(context, withoutChat(read(context), chat))

    @Synchronized
    fun clear(context: Context) {
        file(context).delete()
        Store(context).changed()
    }

    fun icon(context: Context, pkg: String): File? =
        if (isPackageName(pkg)) File(context.filesDir, "icon-$pkg") else null
}
