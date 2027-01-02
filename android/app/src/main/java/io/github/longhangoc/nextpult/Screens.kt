package io.github.longhangoc.nextpult

import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.Color
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color.Companion.Transparent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class Page(val title: Int, val depth: Int) {
    HOME(R.string.app_name, 0), SETTINGS(R.string.settings, 1), APP(R.string.app_settings, 2),
    ABOUT(R.string.about, 2), LIBRARIES(R.string.libraries, 3), GUIDE(R.string.guide, 3), CHAT(R.string.app_name, 1)
}

/** [tick] changes whenever something in [MainActivity.store] may have changed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(activity: MainActivity, tick: Int) = Theme(activity, tick) {
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var guideFrom by rememberSaveable { mutableStateOf(Page.HOME) } // where the guide was opened
    fun back() {
        page = when (page) {
            Page.APP, Page.ABOUT -> Page.SETTINGS
            Page.LIBRARIES -> Page.ABOUT
            Page.GUIDE -> guideFrom
            else -> Page.HOME
        }
    }
    BackHandler(page != Page.HOME) { back() }

    var chatKey by rememberSaveable { mutableStateOf("") }
    val kept = rememberSaveableStateHolder() // search, scroll position and drafts survive leaving the page

    val historyVersion = remember(tick) { activity.store.prefs.getLong("history", 0) }
    val rows by produceState(emptyList<JSONObject>(), historyVersion) {
        value = withContext(Dispatchers.IO) {
            val list = History.read(activity)
            (list.length() - 1 downTo 0).map { list.getJSONObject(it) }
        }
    }
    val chats = remember(rows) { conversations(rows) }
    val chat = chats.firstOrNull { it.key == chatKey }

    Scaffold(
        topBar = {
            val navigation: @Composable () -> Unit = {
                if (page != Page.HOME) {
                    IconButton({ back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                }
            }
            TopAppBar(
                title = {
                    if (page == Page.CHAT) {
                        ChatTitle(activity, historyVersion, chat)
                    } else {
                        AnimatedContent(page.title, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "title") {
                            Text(stringResource(it), fontWeight = FontWeight.SemiBold)
                        }
                    }
                },
                navigationIcon = navigation,
                actions = {
                    if (page == Page.HOME) {
                        IconButton({ page = Page.SETTINGS }) { Icon(Icons.Filled.Settings, stringResource(R.string.settings)) }
                    }
                },
            )
        },
    ) { padding ->
        // imePadding lifts the reply box above the keyboard.
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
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
                    Page.HOME -> kept.SaveableStateProvider("home") {
                        Home(activity, tick, historyVersion, rows, {
                            guideFrom = Page.HOME
                            page = Page.GUIDE
                        }) {
                            chatKey = it
                            page = Page.CHAT
                        }
                    }
                    Page.CHAT -> kept.SaveableStateProvider("chat:$chatKey") { Chat(activity, tick, chat) }
                    Page.SETTINGS -> SettingsMenu(activity) { page = it }
                    Page.APP -> AppSettings(activity, tick) {
                        guideFrom = Page.APP
                        page = Page.GUIDE
                    }
                    Page.ABOUT -> About(activity) { page = Page.LIBRARIES }
                    Page.LIBRARIES -> Libraries(activity)
                    Page.GUIDE -> Guide(activity) { page = Page.HOME }
                }
            }
        }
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
private fun Home(activity: MainActivity, tick: Int, historyVersion: Long, rows: List<JSONObject>, onGuide: () -> Unit, open: (String) -> Unit) {
    val role = remember(tick) { activity.store.role }
    var query by rememberSaveable { mutableStateOf("") }
    var app by rememberSaveable { mutableStateOf<String?>(null) }
    val apps = remember(rows) { rows.map { it.optString("app") }.filter { it.isNotEmpty() }.distinct() }
    if (app != null && app !in apps) app = null
    val shown = remember(rows, query, app) {
        // A conversation is listed when any of its messages matches.
        val found = searchHistory(rows, query, app).toHashSet()
        conversations(rows).filter { chat -> chat.rows.any { it in found } }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
    ) {
        when (role) {
            "recv" -> item(key = "receive") { Receive(activity, tick, onGuide) }
            "send" -> item(key = "send") { Send(activity, tick) }
            else -> item(key = "welcome") { Welcome(activity) }
        }
        if (role == "recv") {
            if (rows.isNotEmpty()) {
                item(key = "search") { Search(query, { query = it }, apps, app) { app = it } }
            }
            if (shown.isEmpty()) {
                item(key = "empty") { Empty(stringResource(if (rows.isEmpty()) R.string.no_notifications else R.string.nothing_found)) }
            }
            itemsIndexed(shown, key = { _, chat -> chat.key }) { i, chat ->
                ConversationRow(activity, historyVersion, chat, i == 0, i == shown.lastIndex, Modifier.animateItem()) { open(chat.key) }
            }
        }
    }
}

/** The one kind of card used on every page. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.large, MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.animateContentSize(), content = content)
    }
}

@Composable
fun Section(content: @Composable ColumnScope.() -> Unit) = Panel {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

/** An icon on a soft square, so rows line up and read at a glance. */
@Composable
fun IconTile(icon: ImageVector, colour: Color = MaterialTheme.colorScheme.primaryContainer, tint: Color = MaterialTheme.colorScheme.primary) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(colour), Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint)
    }
}

@Composable
private fun Welcome(activity: MainActivity) {
    Column(
        Modifier.padding(top = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppMark(88.dp)
        Text(stringResource(R.string.choose_role), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(
            stringResource(R.string.about_text), Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Choice(Icons.AutoMirrored.Filled.Send, stringResource(R.string.role_send), stringResource(R.string.role_send_detail)) {
            activity.store.role = "send"
            sendHello(activity)
        }
        Choice(Icons.Filled.Notifications, stringResource(R.string.role_recv), stringResource(R.string.role_recv_detail)) { activity.store.role = "recv" }
    }
}

@Composable
private fun Choice(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Panel {
        ListItem(
            headlineContent = { Text(title, fontWeight = FontWeight.SemiBold) },
            supportingContent = { Text(detail) },
            leadingContent = { IconTile(icon) },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
            colors = ListItemDefaults.colors(containerColor = Transparent),
            modifier = Modifier.clickable(onClick = onClick).padding(vertical = 6.dp),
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
    val quiet = remember(tick) { store.senderQuiet() }
    val bypass = remember(tick) { store.role == "recv" && store.bypass }
    val connection = remember(tick) {
        when {
            bypass -> activity.getString(R.string.bypass_title)
            quiet -> activity.getString(R.string.sender_quiet, peer ?: activity.getString(R.string.the_sender))
            peer != null -> activity.getString(R.string.connected_to, peer)
            store.role == "send" && store.pairing != null -> activity.getString(R.string.waiting_receiver)
            store.peerToken != null -> activity.getString(R.string.connected_sender)
            else -> activity.getString(R.string.not_paired)
        }
    }
    val paired = remember(tick) { store.target() != null }
    val healthy = error == null && !blocked && !quiet && !bypass
    val seen = remember(tick) { store.senderSeen }
    val battery = remember(tick) { store.senderBattery }
    val colors = MaterialTheme.colorScheme
    Section {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                !healthy -> IconTile(Icons.Filled.Warning, colors.errorContainer, colors.onErrorContainer)
                peer == null && store.peerToken == null -> IconTile(Icons.Filled.Info, colors.surfaceContainerHigh, colors.onSurfaceVariant)
                else -> IconTile(Icons.Filled.Check)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(connection, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    if (store.role == "recv" && seen > 0 && battery >= 0) {
                        // Written out, because Android calls it "0 minutes ago", or "in 0 minutes" after the clock was set back.
                        val recent = System.currentTimeMillis() - seen < 60_000
                        stringResource(R.string.sender_line, battery, if (recent) stringResource(R.string.just_now) else DateUtils.getRelativeTimeSpanString(seen).toString())
                    } else {
                        event ?: stringResource(if (store.role == "send") R.string.nothing_sent else R.string.nothing_received)
                    },
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                )
            }
            if (paired && !quiet && !bypass) {
                IconButton({ activity.checkConnection() }, enabled = !activity.busy) {
                    if (activity.busy) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Refresh, stringResource(R.string.check_connection), tint = colors.primary)
                    }
                }
            }
        }
        if (bypass) Text(stringResource(R.string.bypass_text), style = MaterialTheme.typography.bodyMedium)
        if (quiet || bypass) {
            FilledTonalButton({ activity.checkConnection() }, Modifier.fillMaxWidth(), enabled = !activity.busy) {
                Text(stringResource(if (activity.busy) R.string.checking else R.string.check_connection))
            }
        }
        error?.let { Text(stringResource(R.string.error_line, it), style = MaterialTheme.typography.bodyMedium, color = colors.error) }
        if (blocked) {
            Text(stringResource(R.string.notifications_off), style = MaterialTheme.typography.bodyMedium, color = colors.error)
            FilledTonalButton({ activity.openNotificationSettings() }) { Text(stringResource(R.string.open_notification_settings)) }
        }
    }
}

@Composable
private fun Receive(activity: MainActivity, tick: Int, onGuide: () -> Unit) {
    val store = activity.store
    val url = remember(tick) { store.workerUrl }
    val ready = remember(tick) { url != null && FirebaseApp.getApps(activity).isNotEmpty() }
    val paired = remember(tick) { store.peerToken != null }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Status(activity, tick)
        if (!ready) {
            Section {
                Text(stringResource(R.string.server_needed), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                ActionButton(Icons.Filled.Info, stringResource(R.string.guide_offer), main = true, onClick = onGuide)
            }
            ServerForm(activity, url.orEmpty())
        } else if (!paired) {
            PairingCode(activity, tick, url!!)
        } else {
            Background(activity, tick)
        }
    }
}

/** What either phone still needs to keep working while the app is closed, in one card. */
@Composable
private fun Background(activity: MainActivity, tick: Int) {
    val battery = ImageVector.vectorResource(R.drawable.ic_battery)
    val limited = remember(tick) { !activity.ignoresBatteryLimits() }
    val free = remember(tick) { neverFrozen(activity) }
    val noAutostart = remember(tick) { autostartOff(activity) }
    // HyperOS may cut Google's network; its switch for that is the Play Store's battery setting.
    val netBlocked = remember(tick) { activity.store.bypass && free != null && PLAY_STORE !in free && activity.hasApp(PLAY_STORE) }
    val freezes = !limited && free != null && activity.packageName !in free
    if (!limited && !freezes && !noAutostart && !netBlocked) return
    Panel {
        Text(
            stringResource(R.string.need_title), Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp),
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
        )
        if (limited) Item(battery, stringResource(R.string.allow_background), stringResource(R.string.need_background)) { activity.openBatteryRequest() }
        if (freezes) Item(battery, stringResource(R.string.own_battery), stringResource(R.string.no_limits)) { activity.openHyperBattery(activity.packageName) }
        if (noAutostart) Item(Icons.Filled.Refresh, stringResource(R.string.autostart), stringResource(R.string.turn_on)) { activity.openAutostart() }
        if (netBlocked) Item(battery, stringResource(R.string.play_battery), stringResource(R.string.no_limits)) { activity.openHyperBattery(PLAY_STORE) }
    }
}

@Composable
fun ServerForm(activity: MainActivity, current: String) = Section {
    var address by rememberSaveable { mutableStateOf(current) }
    ActionButton(ImageVector.vectorResource(R.drawable.ic_qr), stringResource(R.string.scan_server)) { activity.scan { activity.connect(it) } }
    OutlinedTextField(
        address, { address = it },
        label = { Text(stringResource(R.string.worker_address)) }, placeholder = { Text("https://...workers.dev") },
        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { activity.connect(address) }),
    )
    Button({ activity.connect(address) }, Modifier.fillMaxWidth(), enabled = !activity.busy && address.isNotBlank()) {
        Text(stringResource(R.string.connect))
    }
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
            Image(code.asImageBitmap(), stringResource(R.string.pairing_qr), Modifier.align(Alignment.CenterHorizontally).size(260.dp).clip(MaterialTheme.shapes.medium))
            Text(stringResource(R.string.scan_this), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun qr(content: String): Bitmap {
    val size = 720
    val bits = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
    val pixels = IntArray(size * size) { if (bits.get(it % size, it / size)) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.RGB_565)
}

@Composable
private fun Send(activity: MainActivity, tick: Int) {
    val store = activity.store
    val pairing = remember(tick) { store.pairing }
    var picking by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Status(activity, tick)
        if (pairing == null) {
            ActionButton(ImageVector.vectorResource(R.drawable.ic_qr), stringResource(R.string.scan_receiver), main = true) { activity.pair() }
        } else {
            val reads = remember(tick) { activity.canReadNotifications() }
            if (!reads) {
                Needed(Icons.Filled.Lock, R.string.need_access, R.string.grant_access) { activity.openListenerSettings() }
            }
            Background(activity, tick)
            // Without this the messaging app has about 30 seconds of network per reply while the phone sleeps.
            val limited = remember(tick) { store.replyApps.filter { it in store.allowedApps && !activity.ignoresBatteryLimits(it) }.sorted() }
            if (limited.isNotEmpty()) {
                Section {
                    Row {
                        IconTile(ImageVector.vectorResource(R.drawable.ic_battery), MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                        Spacer(Modifier.width(14.dp))
                        Text(stringResource(R.string.need_app_battery), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    }
                    limited.forEach { pkg ->
                        FilledTonalButton({ activity.openAppInfo(pkg) }, Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.open_app_battery, remember(pkg) { activity.appName(pkg) }))
                        }
                    }
                }
            }
            Section {
                val allowed = remember(tick) { store.allowedApps }
                Text(stringResource(R.string.choose_apps, allowed.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                SelectedApps(activity, allowed) { picking = true }
                ActionButton(ImageVector.vectorResource(R.drawable.ic_apps), stringResource(R.string.edit_apps)) { picking = true }
            }
            Section {
                WorkerLink(stringResource(R.string.paired_through), pairing.url)
                ActionButton(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send_test)) {
                    sendHello(activity)
                    enqueue(activity, "test", Msg.Note("test", activity.packageName, "NextPult", activity.getString(R.string.send_test), activity.getString(R.string.test_text), false))
                }
            }
        }
    }
    if (picking) AppPicker(activity) { picking = false }
}

/** A permission the app cannot work without. */
@Composable
private fun Needed(icon: ImageVector, why: Int, label: Int, onClick: () -> Unit) = Section {
    Row {
        IconTile(icon, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        Spacer(Modifier.width(14.dp))
        Text(stringResource(why), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
    Button(onClick, Modifier.fillMaxWidth()) { Text(stringResource(label)) }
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
            val name = remember(pkg) { activity.appName(pkg) }
            Image(icon, name, Modifier.animateItem().size(44.dp).clip(CircleShape).clickable(onClick = onClick))
        }
    }
}

/** The server address stays hidden until the eye is tapped, so screenshots do not leak it. */
@Composable
fun WorkerLink(label: String, url: String, modifier: Modifier = Modifier) {
    var shown by rememberSaveable { mutableStateOf(false) }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(if (shown) url else "••••••••••••", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton({ shown = !shown }) {
            Icon(painterResource(if (shown) R.drawable.ic_eye else R.drawable.ic_eye_off), stringResource(if (shown) R.string.hide_address else R.string.show_address))
        }
    }
}

/** [main] is for the one thing to do next on a page; everything else stays quiet. */
@Composable
private fun ActionButton(icon: ImageVector, label: String, main: Boolean = false, onClick: () -> Unit) {
    val content: @Composable RowScope.() -> Unit = {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
    if (main) Button(onClick, Modifier.fillMaxWidth(), content = content) else FilledTonalButton(onClick, Modifier.fillMaxWidth(), content = content)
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
