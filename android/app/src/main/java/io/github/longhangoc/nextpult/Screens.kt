package io.github.longhangoc.nextpult

import android.app.NotificationManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color.Companion.Transparent
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Surface
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Clear
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.SecureRandom
import kotlin.concurrent.thread

enum class Page(val title: Int, val depth: Int) {
    HOME(R.string.app_name, 0), SETTINGS(R.string.settings, 1), APP(R.string.app_settings, 2),
    ABOUT(R.string.about, 2), LIBRARIES(R.string.libraries, 2), GUIDE(R.string.guide, 1)
}

/** [tick] changes whenever something in [MainActivity.store] may have changed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(activity: MainActivity, tick: Int) = Theme(activity, tick) {
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    fun back() {
        page = if (page.depth == 2) Page.SETTINGS else Page.HOME
    }
    BackHandler(page != Page.HOME) { back() }

    // Held here, outside the list, so a new message cannot close the dialog or wipe the draft.
    var replyId by rememberSaveable { mutableStateOf<String?>(null) }
    var replyTitle by rememberSaveable { mutableStateOf("") }
    var draft by rememberSaveable { mutableStateOf("") }

    val historyVersion = remember(tick) { activity.store.prefs.getLong("history", 0) }
    val entries by produceState(emptyList<Pair<String, JSONObject>>(), historyVersion) {
        value = withContext(Dispatchers.IO) {
            val list = History.read(activity)
            val rows = (list.length() - 1 downTo 0).map { list.getJSONObject(it) }
            rowKeys(rows).zip(rows)
        }
    }

    // The large title folds away while scrolling; each page starts unfolded.
    val scroll = key(page) { TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState()) }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            MediumTopAppBar(
                scrollBehavior = scroll,
                title = {
                    AnimatedContent(page.title, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "title") { Text(stringResource(it)) }
                },
                navigationIcon = {
                    if (page != Page.HOME) {
                        IconButton({ back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                    }
                },
                actions = {
                    if (page == Page.HOME) {
                        IconButton({ page = Page.SETTINGS }) { Icon(Icons.Filled.Settings, stringResource(R.string.settings)) }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (activity.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            AnimatedContent(
                page,
                transitionSpec = {
                    // Deeper pages slide in from the right, going back slides the other way.
                    val way = if (targetState.depth > initialState.depth) 1 else -1
                    (slideInHorizontally { way * it / 4 } + fadeIn()) togetherWith
                        (slideOutHorizontally { -way * it / 4 } + fadeOut())
                },
                label = "page",
            ) { shown ->
                when (shown) {
                    Page.HOME -> Home(activity, tick, entries, { page = Page.GUIDE }) { item ->
                        replyId = item.getString("id")
                        replyTitle = item.optString("title")
                        draft = ""
                    }
                    Page.SETTINGS -> SettingsMenu(activity) { page = it }
                    Page.APP -> AppSettings(activity, tick) { page = Page.GUIDE }
                    Page.ABOUT -> About(activity)
                    Page.LIBRARIES -> Libraries(activity)
                    Page.GUIDE -> Guide(activity) { page = Page.HOME }
                }
            }
        }
    }

    replyId?.let { id ->
        AlertDialog(
            onDismissRequest = { replyId = null },
            icon = { Icon(Icons.AutoMirrored.Filled.Send, null) },
            title = { Text(stringResource(R.string.reply_to, replyTitle), maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) },
            confirmButton = {
                TextButton({
                    val text = draft
                    val title = replyTitle
                    thread { sendReply(activity.applicationContext, id, title, text) }
                    replyId = null
                }, enabled = draft.isNotBlank()) { Text(stringResource(R.string.send)) }
            },
            dismissButton = { TextButton({ replyId = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    UpdatePopup(activity)

    activity.message?.let {
        AlertDialog(
            onDismissRequest = { activity.message = null },
            icon = { Icon(Icons.Filled.Info, null) },
            text = { Text(it) },
            confirmButton = { TextButton({ activity.message = null }) { Text(stringResource(R.string.close)) } },
        )
    }
    activity.question?.let { (text, action) ->
        AlertDialog(
            onDismissRequest = { activity.question = null },
            icon = { Icon(Icons.Filled.Warning, null) },
            text = { Text(text) },
            confirmButton = { TextButton({ activity.question = null; action() }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton({ activity.question = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun UpdatePopup(activity: MainActivity) {
    val release = Updater.available ?: return
    val downloading = Updater.downloading
    val failure = Updater.failure
    val close = {
        Updater.available = null
        Updater.failure = null
    }
    AlertDialog(
        onDismissRequest = { if (!downloading) close() },
        icon = { Icon(Icons.Filled.Refresh, null) },
        title = { Text(if (downloading) stringResource(R.string.downloading_v, release.version) else stringResource(R.string.new_version)) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (downloading) {
                    val progress = Updater.progress
                    if (progress == null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth())
                        Text("$progress%", Modifier.align(Alignment.End))
                    }
                } else {
                    Text(stringResource(R.string.ready_to_install, release.version))
                    failure?.let { Text(stringResource(R.string.download_failed, it), color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            if (!downloading) {
                TextButton({ Updater.download(activity, release) }) { Text(stringResource(if (failure == null) R.string.update else R.string.retry)) }
            }
        },
        dismissButton = { if (!downloading) TextButton(close) { Text(stringResource(R.string.later)) } },
    )
}

@Composable
private fun Home(
    activity: MainActivity,
    tick: Int,
    entries: List<Pair<String, JSONObject>>,
    onGuide: () -> Unit,
    onReply: (JSONObject) -> Unit,
) {
    val role = remember(tick) { activity.store.role }
    var query by rememberSaveable { mutableStateOf("") }
    var app by rememberSaveable { mutableStateOf<String?>(null) }
    val apps = remember(entries) { entries.map { it.second.optString("app") }.filter { it.isNotEmpty() }.distinct() }
    if (app != null && app !in apps) app = null
    val shown = remember(entries, query, app) {
        val keep = searchHistory(entries.map { it.second }, query, app).toHashSet()
        entries.filter { it.second in keep }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (role) {
            "recv" -> item(key = "receive") { Receive(activity, tick, onGuide) }
            "send" -> item(key = "send") { Send(activity, tick) }
            else -> item(key = "welcome") { Welcome(activity) }
        }
        if (role == "recv") {
            if (entries.isNotEmpty()) {
                item(key = "search") { Search(query, { query = it }, apps, app) { app = it } }
            }
            if (shown.isEmpty()) {
                item(key = "empty") { Empty(stringResource(if (entries.isEmpty()) R.string.no_notifications else R.string.nothing_found)) }
            }
            var day = ""
            shown.forEach { (rowKey, item) ->
                val label = dayLabel(activity, item.optLong("at"))
                if (label != day) {
                    day = label
                    item(key = "day:$rowKey") { DayHeader(label, Modifier.animateItem()) }
                }
                item(key = rowKey) {
                    Box(Modifier.animateItem()) { Entry(activity, tick, item) { onReply(item) } }
                }
            }
        }
    }
}

private fun dayLabel(context: Context, at: Long) = when {
    DateUtils.isToday(at) -> context.getString(R.string.today)
    DateUtils.isToday(at + DateUtils.DAY_IN_MILLIS) -> context.getString(R.string.yesterday)
    else -> SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date(at))
}

@Composable
private fun DayHeader(label: String, modifier: Modifier) {
    Box(modifier.fillMaxWidth(), Alignment.Center) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text(label, Modifier.padding(horizontal = 14.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun Search(query: String, onQuery: (String) -> Unit, apps: List<String>, app: String?, onApp: (String?) -> Unit) {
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
private fun Empty(text: String) {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Filled.Notifications, null, Modifier.size(64.dp), MaterialTheme.colorScheme.outlineVariant)
        Text(text, color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
fun Section(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth().animateContentSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/** The status card: a soft gradient so it reads as the header of the page. */
@Composable
private fun Hero(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val gradient = Brush.linearGradient(listOf(colors.primaryContainer, colors.tertiaryContainer))
    CompositionLocalProvider(LocalContentColor provides colors.onPrimaryContainer) {
        Column(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(gradient).animateContentSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/** A ring pulses around the tick while all is well. */
@Composable
private fun Health(ok: Boolean) {
    val colour = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    val pulse by rememberInfiniteTransition(label = "pulse")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(1800)), label = "ring")
    Box(Modifier.size(52.dp), Alignment.Center) {
        if (ok) {
            // graphicsLayer: the animation redraws this layer only, nothing is recomposed.
            Box(
                Modifier.size(40.dp).graphicsLayer {
                    scaleX = 1f + pulse * 0.35f
                    scaleY = scaleX
                    alpha = 0.35f * (1f - pulse)
                }.background(colour, CircleShape),
            )
        }
        AnimatedContent(ok, label = "health") { good ->
            Icon(
                if (good) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                stringResource(if (good) R.string.healthy else R.string.has_error),
                Modifier.size(40.dp),
                colour,
            )
        }
    }
}

@Composable
private fun Welcome(activity: MainActivity) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AppMark(96.dp)
        Text(stringResource(R.string.choose_role), style = MaterialTheme.typography.headlineSmall)
        Choice(Icons.AutoMirrored.Filled.Send, stringResource(R.string.role_send), stringResource(R.string.role_send_detail)) {
            activity.store.role = "send"
            sendHello(activity)
        }
        Choice(Icons.Filled.Notifications, stringResource(R.string.role_recv), stringResource(R.string.role_recv_detail)) { activity.store.role = "recv" }
    }
}

@Composable
private fun Choice(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Card(onClick, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(detail) },
            leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
            colors = ListItemDefaults.colors(containerColor = Transparent),
        )
    }
}

/** The launcher icon: its two layers cannot be loaded as one image by Compose. */
@Composable
fun AppMark(size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(colorResource(R.color.ic_background))) {
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize().scale(1.4f))
    }
}

@Composable
private fun Status(activity: MainActivity, tick: Int) {
    val store = activity.store
    val event = remember(tick) { store.lastEvent }
    val error = remember(tick) { store.lastError }
    val blocked = remember(tick) {
        !activity.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }
    val peer = remember(tick) { store.peerName }
    val connection = remember(tick) {
        when {
            peer != null -> activity.getString(R.string.connected_to, peer)
            store.role == "send" && store.pairing != null -> activity.getString(R.string.waiting_receiver)
            store.peerToken != null -> activity.getString(R.string.connected_sender)
            else -> activity.getString(R.string.not_paired)
        }
    }
    val healthy = error == null && !blocked
    val seen = remember(tick) { store.senderSeen }
    val battery = remember(tick) { store.senderBattery }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Health(healthy)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(
                connection,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                event ?: stringResource(if (store.role == "send") R.string.nothing_sent else R.string.nothing_received),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (store.role == "recv" && seen > 0 && battery >= 0) {
                Text(
                    stringResource(R.string.sender_line, battery, DateUtils.getRelativeTimeSpanString(seen).toString()),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    error?.let { Text(stringResource(R.string.error_line, it), color = MaterialTheme.colorScheme.error) }
    if (blocked) {
        Text(stringResource(R.string.notifications_off), color = MaterialTheme.colorScheme.error)
        OutlinedButton({ activity.openNotificationSettings() }) { Text(stringResource(R.string.open_notification_settings)) }
    }
}

@Composable
private fun Receive(activity: MainActivity, tick: Int, onGuide: () -> Unit) {
    val store = activity.store
    val url = remember(tick) { store.workerUrl }
    val ready = remember(tick) { url != null && FirebaseApp.getApps(activity).isNotEmpty() }
    val paired = remember(tick) { store.peerToken != null }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Hero { Status(activity, tick) }
        if (!ready) {
            ServerChoice(activity, url.orEmpty().takeIf { it != NEXTPULT_SERVER }.orEmpty(), onGuide)
        } else if (!paired) {
            PairingCode(activity, tick, url!!)
        }
    }
}

/** The two ways to connect: the ready-made server, or a notification server of one's own. */
@Composable
fun ServerChoice(activity: MainActivity, current: String, onGuide: () -> Unit) {
    var own by rememberSaveable { mutableStateOf(current.isNotEmpty()) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Choice(Icons.Filled.CheckCircle, stringResource(R.string.server_nextpult), stringResource(R.string.server_nextpult_detail)) {
            activity.connect(NEXTPULT_SERVER)
        }
        Choice(Icons.Filled.Build, stringResource(R.string.server_own), stringResource(R.string.server_own_detail)) { own = !own }
        if (own) {
            FilledTonalButton(onGuide, Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Info, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.guide_offer))
            }
            ServerForm(activity, current)
        }
    }
}

@Composable
fun ServerForm(activity: MainActivity, current: String) = Section {
    var address by rememberSaveable { mutableStateOf(current) }
    Button({ activity.scan { activity.connect(it) } }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.scan_server)) }
    OutlinedTextField(
        address, { address = it },
        label = { Text(stringResource(R.string.worker_address)) }, placeholder = { Text("https://...workers.dev") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    FilledTonalButton({ activity.connect(address) }, enabled = !activity.busy) { Text(stringResource(R.string.connect)) }
}

@Composable
fun PairingCode(activity: MainActivity, tick: Int, url: String) = Section {
    var failure by remember { mutableStateOf<String?>(null) }
    var token by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(url) {
        FirebaseMessaging.getInstance().token.addOnCompleteListener {
            if (it.isSuccessful) token = it.result else failure = it.exception?.message
        }
    }
    val key = remember(tick) { activity.store.key }
    val current = token
    if (current == null) {
        Text(failure?.let { stringResource(R.string.code_failed, it) } ?: stringResource(R.string.getting_code))
    } else {
        LaunchedEffect(key == null) {
            if (activity.store.key == null) activity.store.key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        }
        if (key != null) {
            val code = remember(current, activity.store.key?.contentHashCode()) { qr(Pairing(url, current, key).toQr()) }
            Image(code.asImageBitmap(), stringResource(R.string.pairing_qr), Modifier.fillMaxWidth().size(280.dp))
            Text(stringResource(R.string.scan_this))
        }
    }
}

private fun qr(content: String): Bitmap {
    val size = 720
    val bits = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
    val pixels = IntArray(size * size) { if (bits.get(it % size, it / size)) Color.BLACK else Color.WHITE }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.RGB_565)
}

@Composable
private fun Entry(activity: MainActivity, tick: Int, item: JSONObject, onReply: () -> Unit) {
    val mine = item.optBoolean("mine")
    val icon = remember(tick, item.optString("pkg")) {
        History.icon(activity, item.optString("pkg"))?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    }
    val colors = if (mine) CardDefaults.cardColors(MaterialTheme.colorScheme.secondaryContainer) else CardDefaults.cardColors()
    // Chat bubbles: the pointed corner tells who spoke.
    val shape = if (mine) RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp) else RoundedCornerShape(6.dp, 22.dp, 22.dp, 22.dp)
    Card(Modifier.fillMaxWidth().padding(start = if (mine) 48.dp else 0.dp).animateContentSize(), shape, colors) {
        Row(Modifier.padding(12.dp)) {
            if (!mine) {
                if (icon != null) {
                    Image(icon.asImageBitmap(), null, Modifier.size(40.dp).clip(CircleShape))
                } else {
                    Icon(Icons.Filled.Notifications, null, Modifier.size(40.dp), MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                val time = DateUtils.getRelativeTimeSpanString(item.optLong("at")).toString()
                val head = if (mine) {
                    val state = when (replyState(item.optString("status"), item.optLong("at"), System.currentTimeMillis())) {
                        ReplyState.SENDING -> R.string.state_sending
                        ReplyState.NOT_LEFT -> R.string.state_not_left
                        ReplyState.WAITING -> R.string.state_waiting
                        ReplyState.NO_ANSWER -> R.string.state_no_answer
                        ReplyState.SENT -> R.string.state_sent
                        ReplyState.FAILED -> R.string.state_failed
                    }
                    stringResource(R.string.you) + " · " + stringResource(state)
                } else {
                    item.optString("app") + if (item.optBoolean("call")) stringResource(R.string.call_tag) else ""
                }
                Text("$head · $time", style = MaterialTheme.typography.labelMedium)
                if (!mine) Text(item.optString("title"), style = MaterialTheme.typography.titleMedium)
                Text(item.optString("text"))
                item.optString("reason").takeIf { it.isNotEmpty() }?.let {
                    val failed = item.optString("status") == "failed"
                    Text(it, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline)
                }
                val code = remember(item) { if (mine) null else otpCode(item.optString("title"), item.optString("text")) }
                if (code != null) {
                    FilledTonalButton({ activity.copySecret(code) }, Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.copy_code, code))
                    }
                }
                // Only a definite failure: anything else may still arrive, and would then be sent twice.
                if (mine && item.optString("status") == "failed" && item.optString("title").isNotEmpty()) {
                    TextButton({
                        val context = activity.applicationContext
                        thread { sendReply(context, item.optString("id"), item.optString("title"), item.optString("text")) }
                    }, Modifier.align(Alignment.End)) {
                        Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.resend))
                    }
                }
                if (!mine && item.optBoolean("canReply") && activity.store.peerToken != null) {
                    FilledTonalButton(onReply, Modifier.align(Alignment.End)) {
                        Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.reply))
                    }
                }
            }
        }
    }
}

@Composable
private fun Send(activity: MainActivity, tick: Int) {
    val store = activity.store
    val pairing = remember(tick) { store.pairing }
    var picking by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Hero { Status(activity, tick) }
        if (pairing == null) {
            ActionButton(Icons.Filled.Search, stringResource(R.string.scan_receiver)) { activity.pair() }
        } else {
            val reads = remember(tick) { activity.canReadNotifications() }
            val unrestricted = remember(tick) { activity.ignoresBatteryLimits() }
            if (!reads) {
                Section {
                    Text(stringResource(R.string.need_access))
                    ActionButton(Icons.Filled.Lock, stringResource(R.string.grant_access)) { activity.openListenerSettings() }
                }
            }
            if (!unrestricted) {
                Section {
                    Text(stringResource(R.string.need_background))
                    ActionButton(Icons.Filled.Build, stringResource(R.string.allow_background)) { activity.openBatteryRequest() }
                }
            }
            Section {
                WorkerLink(stringResource(R.string.paired_through), pairing.url)
                val allowed = remember(tick) { store.allowedApps }
                val count = allowed.size
                SelectedApps(activity, allowed) { picking = true }
                ActionButton(Icons.AutoMirrored.Filled.List, stringResource(R.string.choose_apps, count)) { picking = true }
                ActionButton(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send_test)) {
                    sendHello(activity)
                    enqueue(activity, "test", Msg.Note("test", activity.packageName, "NextPult", activity.getString(R.string.send_test), activity.getString(R.string.test_text), false))
                }
            }
        }
    }
    if (picking) AppPicker(activity) { picking = false }
}

private fun appIcon(activity: MainActivity, pkg: String): ImageBitmap? = runCatching {
    val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    activity.packageManager.getApplicationIcon(pkg).run {
        setBounds(0, 0, 96, 96)
        draw(Canvas(bitmap))
    }
    bitmap.asImageBitmap()
}.getOrNull()

@Composable
private fun SelectedApps(activity: MainActivity, allowed: Set<String>, onClick: () -> Unit) {
    val icons by produceState(emptyList<Pair<String, ImageBitmap>>(), allowed) {
        value = withContext(Dispatchers.IO) {
            allowed.sorted().mapNotNull { pkg -> appIcon(activity, pkg)?.let { pkg to it } }
        }
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(icons, key = { it.first }) { (pkg, icon) ->
            val name = remember(pkg) {
                runCatching {
                    activity.packageManager.getApplicationInfo(pkg, 0).loadLabel(activity.packageManager).toString()
                }.getOrDefault(pkg)
            }
            Image(icon, name, Modifier.animateItem().size(44.dp).clip(CircleShape).clickable(onClick = onClick))
        }
    }
}

/** The server address stays hidden until the eye is tapped, so screenshots do not leak it. */
@Composable
fun WorkerLink(label: String, url: String, modifier: Modifier = Modifier) {
    var shown by rememberSaveable { mutableStateOf(false) }
    // The built-in server's address is public, so there is a name to show and nothing to hide.
    if (url == NEXTPULT_SERVER) {
        Column(modifier.fillMaxWidth()) {
            Text(label)
            Text(stringResource(R.string.server_nextpult))
        }
        return
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label)
            Text(if (shown) url else "••••••••••••")
        }
        IconButton({ shown = !shown }) {
            Icon(painterResource(if (shown) R.drawable.ic_eye else R.drawable.ic_eye_off), stringResource(if (shown) R.string.hide_address else R.string.show_address))
        }
    }
}

@Composable
private fun ActionButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth()) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
private fun AppPicker(activity: MainActivity, close: () -> Unit) {
    val apps by produceState<List<Pair<String, String>>?>(null) {
        value = withContext(Dispatchers.IO) {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val manager = activity.packageManager
            manager.queryIntentActivities(launcher, 0)
                .map { it.activityInfo.packageName to it.loadLabel(manager).toString() }
                .filter { it.first != activity.packageName }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
        }
    }
    var chosen by remember { mutableStateOf(activity.store.allowedApps) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.forward_from)) },
        text = {
            val list = apps
            if (list == null) {
                Text(stringResource(R.string.loading))
            } else {
                LazyColumn {
                    items(list) { (pkg, name) ->
                        val on = pkg in chosen
                        Row(
                            Modifier.fillMaxWidth().clickable { chosen = if (on) chosen - pkg else chosen + pkg },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val icon by produceState<ImageBitmap?>(null, pkg) {
                                value = withContext(Dispatchers.IO) { appIcon(activity, pkg) }
                            }
                            Box(Modifier.size(40.dp)) { icon?.let { Image(it, null, Modifier.fillMaxSize()) } }
                            Spacer(Modifier.width(12.dp))
                            Text(name, Modifier.weight(1f))
                            Checkbox(on, { chosen = if (it) chosen + pkg else chosen - pkg })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ activity.store.allowedApps = chosen; close() }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
    )
}
