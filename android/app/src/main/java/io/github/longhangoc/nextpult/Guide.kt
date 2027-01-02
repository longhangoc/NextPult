package io.github.longhangoc.nextpult

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val CONSOLE = "https://console.firebase.google.com"
private const val DEPLOY = "https://deploy.workers.cloudflare.com/?url=https://github.com/longhangoc/NextPult/tree/main/worker"
private const val MAX_FILE = 64 * 1024

private val TITLES = listOf(
    R.string.guide_start, R.string.guide_project, R.string.guide_app,
    R.string.guide_key, R.string.guide_deploy, R.string.guide_connect,
)

/** Walks the owner through their own Firebase project and Worker; [done] runs once the app is connected. */
@Composable
fun Guide(activity: MainActivity, done: () -> Unit) {
    val store = activity.store
    // Saved: the owner leaves for the browser at almost every step.
    var step by remember { mutableIntStateOf(store.guideStep.coerceIn(0, TITLES.lastIndex)) }
    fun go(to: Int) {
        step = to
        store.guideStep = to
    }
    BackHandler(step > 0) { go(step - 1) }
    val before = rememberSaveable { activity.connected }
    LaunchedEffect(activity.connected) {
        if (activity.connected != before) {
            store.guideStep = 0
            done()
        }
    }

    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TITLES.indices.forEach {
                val colour = if (it <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest
                Box(Modifier.weight(1f).height(4.dp).background(colour, CircleShape))
            }
        }
        Text(stringResource(R.string.guide_step, step + 1, TITLES.size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AnimatedContent(step, Modifier.weight(1f), { fadeIn() togetherWith fadeOut() }, label = "step") { shown ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(TITLES[shown]), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                // The last step brings its own card, the server form.
                if (shown == TITLES.lastIndex) Step(activity, shown) else Section { Step(activity, shown) }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            if (step > 0) TextButton({ go(step - 1) }) { Text(stringResource(R.string.back)) }
            Spacer(Modifier.weight(1f))
            if (step < TITLES.lastIndex) Button({ go(step + 1) }) { Text(stringResource(R.string.next)) }
        }
    }
}

@Composable
private fun Step(activity: MainActivity, step: Int) {
    @Composable
    fun Open(label: Int, url: String) =
        Button({ activity.browse(url) }, Modifier.fillMaxWidth()) { Text(stringResource(label)) }

    when (step) {
        0 -> Text(stringResource(R.string.guide_start_text))
        1 -> {
            Text(stringResource(R.string.guide_project_text))
            Picture(R.drawable.guide_project)
            Open(R.string.guide_open_firebase, CONSOLE)
        }
        2 -> {
            Text(stringResource(R.string.guide_app_text))
            Picture(R.drawable.guide_app)
            var copied by remember { mutableStateOf(false) }
            OutlinedButton({ activity.copySecret(OWN_PACKAGE); copied = true }, Modifier.fillMaxWidth()) {
                Text(stringResource(if (copied) R.string.guide_copied else R.string.guide_copy_package))
            }
            Open(R.string.guide_open_settings, "$CONSOLE/project/_/settings/general")
        }
        3 -> {
            Text(stringResource(R.string.guide_key_text))
            Picture(R.drawable.guide_key)
            Open(R.string.guide_open_keys, "$CONSOLE/project/_/settings/serviceaccounts/adminsdk")
        }
        4 -> {
            Text(stringResource(R.string.guide_deploy_text))
            Picture(R.drawable.guide_deploy)
            Open(R.string.guide_open_deploy, DEPLOY)
            CopyFile(activity, SetupFile.SERVICES, "GOOGLE_SERVICES", R.string.guide_pick_services)
            CopyFile(activity, SetupFile.ACCOUNT, "SERVICE_ACCOUNT", R.string.guide_pick_account)
        }
        else -> {
            Text(stringResource(R.string.guide_connect_text))
            Picture(R.drawable.guide_connect)
            ServerForm(activity, "")
        }
    }
}

/** The numbers in the picture match the numbered lines above it. */
@Composable
private fun Picture(image: Int) {
    // The text already says everything the picture shows, so a screen reader only needs the caption.
    Image(painterResource(image), null, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.FillWidth)
    Text(stringResource(R.string.guide_picture), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Picks a downloaded file, checks it and puts it on the clipboard, ready to paste into [field]. */
@Composable
private fun CopyFile(activity: MainActivity, kind: SetupFile, field: String, label: Int) {
    var result by rememberSaveable { mutableStateOf<String?>(null) }
    var failed by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            activity.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(MAX_FILE) // far larger than either file, so a wrong pick stays small
                var size = 0
                while (size < buffer.size) {
                    val read = input.read(buffer, size, buffer.size - size)
                    if (read < 0) break
                    size += read
                }
                String(buffer, 0, size)
            }
        }.getOrNull().orEmpty()
        // Only the project id is remembered, to notice two files from different projects.
        val other = activity.store.guideProject(if (kind == SetupFile.SERVICES) SetupFile.ACCOUNT else SetupFile.SERVICES)
        val check = checkSetupFile(kind, text, other)
        failed = check is FileCheck.Bad
        result = when (check) {
            is FileCheck.Ok -> {
                activity.store.setGuideProject(kind, check.projectId)
                activity.copySecret(check.json)
                activity.getString(R.string.guide_paste_into, field)
            }
            is FileCheck.Bad -> activity.getString(
                when (check.problem) {
                    FileProblem.WRONG_FILE -> R.string.guide_wrong_file
                    FileProblem.NO_APP -> R.string.guide_no_app
                    FileProblem.OTHER_PROJECT -> R.string.guide_other_project
                },
            )
        }
        if (check is FileCheck.Bad && check.problem == FileProblem.OTHER_PROJECT) {
            activity.store.setGuideProject(kind, null)
        }
    }
    FilledTonalButton({ picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth()) { Text(stringResource(label)) }
    result?.let { Text(it, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
}
