package io.github.longhangoc.nextpult

import android.content.Context
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Color.Companion.Transparent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import org.json.JSONObject

private fun dayLabel(context: Context, at: Long) = when {
    DateUtils.isToday(at) -> context.getString(R.string.today)
    DateUtils.isToday(at + DateUtils.DAY_IN_MILLIS) -> context.getString(R.string.yesterday)
    else -> SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date(at))
}

private fun clock(at: Long) = SimpleDateFormat("HH:mm", Locale.US).format(Date(at))

// Dark enough for white letters in both themes.
private val AVATARS = listOf(0xFF1A66C9, 0xFF0F7B6C, 0xFF9A4D00, 0xFFB3365B, 0xFF6B4FB8, 0xFF4B6472).map { Color(it) }

/** People get their initials with the app in the corner; anything else is shown as the app itself. */
/** [version] changes with the history, and when an app icon arrives. */
@Composable
private fun Avatar(activity: MainActivity, version: Long, chat: Conversation, size: Dp) {
    val icon = remember(version, chat.pkg) {
        History.icon(activity, chat.pkg)?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
    }
    val letters = remember(chat) { if (chat.rows.any { it.optBoolean("canReply") || it.optBoolean("mine") }) initials(chat.title) else "" }
    Box(Modifier.size(size)) {
        if (letters.isEmpty()) {
            if (icon != null) {
                Image(icon, null, Modifier.fillMaxSize().clip(CircleShape))
            } else {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer, CircleShape), Alignment.Center) {
                    Icon(Icons.Filled.Notifications, null, Modifier.size(size / 2), MaterialTheme.colorScheme.primary)
                }
            }
            return@Box
        }
        val colour = AVATARS[chat.title.hashCode().mod(AVATARS.size)]
        Box(Modifier.fillMaxSize().background(colour, CircleShape), Alignment.Center) {
            Text(letters, color = Color.White, fontSize = (size.value * 0.36f).sp, fontWeight = FontWeight.SemiBold)
        }
        if (icon != null) {
            val edge = MaterialTheme.colorScheme.surfaceContainerLow
            Image(icon, null, Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).size(size * 0.42f).background(edge, CircleShape).padding(2.dp).clip(CircleShape))
        }
    }
}

@Composable
fun ChatTitle(activity: MainActivity, version: Long, chat: Conversation?) {
    if (chat == null) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Avatar(activity, version, chat, 38.dp)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(chat.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(chat.app, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One line per conversation; the lines join into a single card, rounded at its [first] and [last]. */
@Composable
fun ConversationRow(activity: MainActivity, version: Long, chat: Conversation, first: Boolean, last: Boolean, modifier: Modifier, open: () -> Unit) {
    val row = chat.rows.first()
    val mine = row.optBoolean("mine")
    val failed = row.optString("status") == "failed"
    val colors = MaterialTheme.colorScheme
    val top = if (first) 20.dp else 0.dp
    val bottom = if (last) 20.dp else 0.dp
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    val press = Modifier.combinedClickable(
        onLongClickLabel = stringResource(R.string.delete_chat),
        onLongClick = {
            activity.question = activity.getString(R.string.confirm_delete_chat, chat.title) to {
                val context = activity.applicationContext
                thread { History.delete(context, chat.key) }
            }
        },
        onClick = open,
    )
    Surface(modifier.fillMaxWidth().clip(shape).then(press), shape, colors.surfaceContainerLow) {
        Column {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(activity, version, chat, 46.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            chat.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(8.dp))
                        val at = row.optLong("at")
                        Text(
                            if (DateUtils.isToday(at)) clock(at) else dayLabel(activity, at),
                            style = MaterialTheme.typography.labelMedium, color = colors.outline,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (row.optBoolean("call")) {
                            Icon(Icons.Filled.Call, null, Modifier.padding(end = 4.dp).size(16.dp), colors.onSurfaceVariant)
                        }
                        Text(
                            (if (mine) stringResource(R.string.you) + ": " else "") + row.optString("text"),
                            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (failed) colors.error else colors.onSurfaceVariant,
                        )
                    }
                    if (!mine) CopyChip(activity, row)
                }
            }
            if (!last) HorizontalDivider(Modifier.padding(start = 76.dp), color = colors.outlineVariant)
        }
    }
}

@Composable
private fun CopyChip(activity: MainActivity, row: JSONObject) {
    val code = remember(row) { otpCode(row.optString("title"), row.optString("text")) } ?: return
    AssistChip(
        { activity.copySecret(code) }, { Text(stringResource(R.string.copy_code, code)) },
        border = null, shape = CircleShape,
        colors = AssistChipDefaults.assistChipColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer),
    )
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
    LaunchedEffect(keys.firstOrNull()) {
        // Follow new messages, but leave someone reading older ones where they are.
        if (list.firstVisibleItemIndex <= 2 || chat.rows.first().optBoolean("mine")) list.animateScrollToItem(0)
    }
    Column(Modifier.fillMaxSize()) {
        // Reversed: item 0 is the newest and sits at the bottom, next to the reply box.
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), list, reverseLayout = true,
            contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.Bottom),
        ) {
            chat.rows.forEachIndexed { i, row ->
                item(key = keys[i]) { Box(Modifier.animateItem()) { Bubble(activity, row, endsRun(row, chat.rows.getOrNull(i - 1))) } }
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

/** [ends] marks the last bubble of a run: only that one is pointed and carries the time. */
@Composable
private fun Bubble(activity: MainActivity, row: JSONObject, ends: Boolean) {
    val mine = row.optBoolean("mine")
    val colors = MaterialTheme.colorScheme
    val point = if (ends) 5.dp else 18.dp
    var open by remember { mutableStateOf(false) }
    val shape = if (mine) RoundedCornerShape(18.dp, 18.dp, point, 18.dp) else RoundedCornerShape(18.dp, 18.dp, 18.dp, point)
    Column(Modifier.fillMaxWidth().padding(bottom = if (ends) 8.dp else 0.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        Surface(Modifier.widthIn(max = 300.dp).clip(shape).clickable { open = !open }, shape, color = if (mine) colors.primary else colors.surfaceContainerLow) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                if (row.optBoolean("call")) {
                    Icon(Icons.Filled.Call, stringResource(R.string.call_label), Modifier.padding(end = 8.dp).size(18.dp))
                }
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
                ReplyState.UNCONFIRMED -> R.string.state_unconfirmed
                ReplyState.FAILED -> R.string.state_failed
            }
        }
        val failed = row.optString("status") == "failed"
        // How long a delivered reply took is shown when its bubble is tapped.
        val sent = row.optString("status") == "sent"
        val detail = row.optString("reason").takeIf { it.isNotEmpty() && (!sent || open) }
        if (ends || open || (mine && !sent)) {
            Text(
                listOfNotNull(clock(row.optLong("at")), state?.let { stringResource(it) }, detail).joinToString(" · "),
                Modifier.widthIn(max = 300.dp).padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium,
                color = if (failed) colors.error else colors.outline, textAlign = if (mine) TextAlign.End else TextAlign.Start,
            )
        }
        if (!mine) CopyChip(activity, row)
        if (mine && canResend(row.optString("status")) && row.optString("title").isNotEmpty()) {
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
            colors = quietField(),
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
private fun quietField() = TextFieldDefaults.colors(
    focusedIndicatorColor = Transparent, unfocusedIndicatorColor = Transparent,
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
)

@Composable
fun DayHeader(label: String, modifier: Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 6.dp), Alignment.Center) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text(label, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun Search(query: String, onQuery: (String) -> Unit, apps: List<String>, app: String?, onApp: (String?) -> Unit) {
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextField(
            query, onQuery, Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(Icons.Filled.Clear, stringResource(R.string.clear_search)) }
            },
            singleLine = true,
            shape = CircleShape,
            colors = quietField(),
        )
        if (apps.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(apps) { name -> FilterChip(app == name, { onApp(if (app == name) null else name) }, { Text(name) }, shape = CircleShape) }
            }
        }
    }
}

@Composable
fun Empty(text: String) {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape), Alignment.Center) {
            Icon(Icons.Filled.Notifications, null, Modifier.size(32.dp), MaterialTheme.colorScheme.outline)
        }
        Spacer(Modifier.height(12.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
