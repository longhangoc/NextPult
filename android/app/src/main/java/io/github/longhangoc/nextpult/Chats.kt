package io.github.longhangoc.nextpult

import android.content.Context
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color.Companion.Transparent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

private fun dayLabel(context: Context, at: Long) = when {
    DateUtils.isToday(at) -> context.getString(R.string.today)
    DateUtils.isToday(at + DateUtils.DAY_IN_MILLIS) -> context.getString(R.string.yesterday)
    else -> SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date(at))
}

private fun clock(at: Long) = SimpleDateFormat("HH:mm", Locale.US).format(Date(at))

@Composable
private fun Avatar(activity: MainActivity, tick: Int, pkg: String, size: Dp) {
    val icon = remember(tick, pkg) {
        History.icon(activity, pkg)?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    }
    if (icon != null) {
        Image(icon.asImageBitmap(), null, Modifier.size(size).clip(CircleShape))
    } else {
        Icon(Icons.Filled.Notifications, null, Modifier.size(size), MaterialTheme.colorScheme.primary)
    }
}

/** One line per conversation on the home page. */
@Composable
fun ConversationRow(activity: MainActivity, tick: Int, chat: Conversation, modifier: Modifier, open: () -> Unit) {
    val last = chat.rows.first()
    Card(open, modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(activity, tick, chat.pkg, 48.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        chat.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    val at = last.optLong("at")
                    Text(
                        if (DateUtils.isToday(at)) clock(at) else dayLabel(activity, at),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline,
                    )
                }
                val failed = last.optString("status") == "failed"
                val preview = (if (last.optBoolean("mine")) stringResource(R.string.you) + ": " else "") +
                    (if (last.optBoolean("call")) "📞 " else "") + last.optString("text")
                Text(
                    preview, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!last.optBoolean("mine")) CopyChip(activity, last)
            }
        }
    }
}

@Composable
private fun CopyChip(activity: MainActivity, row: JSONObject) {
    val code = remember(row) { otpCode(row.optString("title"), row.optString("text")) } ?: return
    AssistChip({ activity.copySecret(code) }, { Text(stringResource(R.string.copy_code, code)) })
}

/** The messages of one conversation, with the reply box at the bottom. */
@Composable
fun Chat(activity: MainActivity, tick: Int, chat: Conversation?) {
    if (chat == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Empty(stringResource(R.string.no_notifications)) }
        return
    }
    val keys = remember(chat) { rowKeys(chat.rows) }
    val list = rememberLazyListState()
    LaunchedEffect(keys.firstOrNull()) { list.animateScrollToItem(0) } // follow new messages
    Column(Modifier.fillMaxSize()) {
        // Reversed: item 0 is the newest and sits at the bottom, next to the reply box.
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), list, reverseLayout = true,
            contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            chat.rows.forEachIndexed { i, row ->
                item(key = keys[i]) { Box(Modifier.animateItem()) { Bubble(activity, row) } }
                val day = dayLabel(activity, row.optLong("at"))
                val older = chat.rows.getOrNull(i + 1)
                if (older == null || dayLabel(activity, older.optLong("at")) != day) {
                    item(key = "day:${keys[i]}") { DayHeader(day, Modifier.animateItem()) }
                }
            }
        }
        ReplyBar(activity, tick, chat)
    }
}

@Composable
private fun Bubble(activity: MainActivity, row: JSONObject) {
    val mine = row.optBoolean("mine")
    val colors = MaterialTheme.colorScheme
    // The pointed corner tells who spoke.
    val shape = if (mine) RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp) else RoundedCornerShape(20.dp, 20.dp, 20.dp, 4.dp)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        Surface(
            Modifier.widthIn(max = 300.dp).animateContentSize(), shape,
            color = if (mine) colors.primary else colors.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                if (row.optBoolean("call")) Text(stringResource(R.string.call_label), style = MaterialTheme.typography.labelMedium)
                Text(row.optString("text"), style = MaterialTheme.typography.bodyLarge)
            }
        }
        val state = if (!mine) {
            null
        } else {
            when (replyState(row.optString("status"), row.optLong("at"), System.currentTimeMillis())) {
                ReplyState.SENDING -> R.string.state_sending
                ReplyState.NOT_LEFT -> R.string.state_not_left
                ReplyState.WAITING -> R.string.state_waiting
                ReplyState.NO_ANSWER -> R.string.state_no_answer
                ReplyState.SENT -> R.string.state_sent
                ReplyState.FAILED -> R.string.state_failed
            }
        }
        val failed = row.optString("status") == "failed"
        Text(
            listOfNotNull(clock(row.optLong("at")), state?.let { stringResource(it) }).joinToString(" · "),
            Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.labelSmall,
            color = if (failed) colors.error else colors.outline,
        )
        row.optString("reason").takeIf { it.isNotEmpty() }?.let {
            Text(it, Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.labelSmall, color = if (failed) colors.error else colors.outline)
        }
        if (!mine) CopyChip(activity, row)
        // Only a definite failure: anything else may still arrive, and would then be sent twice.
        if (mine && failed && row.optString("title").isNotEmpty()) {
            TextButton({
                val context = activity.applicationContext
                thread { sendReply(context, row.optString("id"), row.optString("title"), row.optString("text")) }
            }) {
                Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.resend))
            }
        }
    }
}

@Composable
private fun ReplyBar(activity: MainActivity, tick: Int, chat: Conversation) {
    // Saved per conversation, so a new message cannot wipe what is being typed.
    var draft by rememberSaveable(chat.key) { mutableStateOf("") }
    val target = chat.replyTo.takeIf { remember(tick) { activity.store.peerToken != null } }
    if (target == null) {
        Text(
            stringResource(R.string.cannot_reply), Modifier.fillMaxWidth().padding(16.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline,
        )
        return
    }
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
        TextField(
            draft, { draft = it }, Modifier.weight(1f),
            placeholder = { Text(stringResource(R.string.reply_hint)) },
            shape = RoundedCornerShape(26.dp), maxLines = 5,
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Transparent, unfocusedIndicatorColor = Transparent),
        )
        Spacer(Modifier.width(8.dp))
        FilledIconButton(
            {
                val context = activity.applicationContext
                val text = draft
                thread { sendReply(context, target.optString("id"), target.optString("title"), text) }
                draft = ""
            },
            Modifier.size(52.dp), enabled = draft.isNotBlank(),
        ) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send)) }
    }
}

@Composable
fun DayHeader(label: String, modifier: Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 6.dp), Alignment.Center) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainer) {
            Text(label, Modifier.padding(horizontal = 14.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun Search(query: String, onQuery: (String) -> Unit, apps: List<String>, app: String?, onApp: (String?) -> Unit) {
    Column {
        TextField(
            query, onQuery, Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(Icons.Filled.Clear, stringResource(R.string.clear_search)) }
            },
            singleLine = true,
            shape = CircleShape,
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Transparent, unfocusedIndicatorColor = Transparent),
        )
        if (apps.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(apps) { name -> FilterChip(app == name, { onApp(if (app == name) null else name) }, { Text(name) }) }
            }
        }
    }
}

@Composable
fun Empty(text: String) {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Filled.Notifications, null, Modifier.size(64.dp), MaterialTheme.colorScheme.outlineVariant)
        Text(text, color = MaterialTheme.colorScheme.outline)
    }
}
