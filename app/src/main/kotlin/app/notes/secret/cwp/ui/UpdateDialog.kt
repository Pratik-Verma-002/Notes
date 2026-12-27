package app.notes.secret.cwp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import app.notes.secret.cwp.update.AppUpdater
import app.notes.secret.cwp.update.UpdateState

/** The update popup: offer, download progress, verification and installation. */
@Composable
fun UpdateDialog() {
    val context = LocalContext.current
    val state by AppUpdater.state.collectAsState()
    LaunchedEffect(Unit) { AppUpdater.check(context) }

    val info = when (val s = state) {
        UpdateState.None -> return
        is UpdateState.Available -> s.info
        is UpdateState.Downloading -> s.info
        is UpdateState.Verifying -> s.info
        is UpdateState.Ready -> s.info
        is UpdateState.Installing -> s.info
    }
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text("Update ${info.versionName}", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (info.description.isNotBlank()) Text(info.description)
                if (info.notes.isNotBlank()) Text(info.notes, fontSize = 13.sp)
                if (info.required) Text("This update is required to keep using the app.", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                when (val s = state) {
                    is UpdateState.Available -> s.message?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
                    is UpdateState.Downloading -> {
                        LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                        Text("Downloading ${(s.progress * 100).toInt()}%", fontSize = 13.sp)
                    }
                    is UpdateState.Verifying -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Checking the file\u2026", fontSize = 13.sp) }
                    is UpdateState.Ready -> s.message?.let { Text(it, fontSize = 13.sp) }
                    is UpdateState.Installing -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Confirm the installation when Android asks.", fontSize = 13.sp) }
                    UpdateState.None -> Unit
                }
            }
        },
        confirmButton = {
            when (val s = state) {
                is UpdateState.Available -> TextButton(onClick = { AppUpdater.download(context, info) }) { Text("Update now") }
                is UpdateState.Ready -> {
                    Row {
                        if (s.needsPermission) TextButton(onClick = { AppUpdater.openInstallPermission(context) }) { Text("Allow") }
                        TextButton(onClick = { AppUpdater.install(context, info) }) { Text("Install") }
                    }
                }
                is UpdateState.Downloading -> TextButton(onClick = { AppUpdater.cancelDownload(context) }) { Text("Cancel") }
                // If Android's confirm screen was swiped away, this opens it again.
                is UpdateState.Installing -> TextButton(onClick = { AppUpdater.install(context, info) }) { Text("Try again") }
                else -> Unit
            }
        },
        dismissButton = {
            if (!info.required && (state is UpdateState.Available || state is UpdateState.Ready || state is UpdateState.Installing)) {
                TextButton(onClick = { AppUpdater.dismiss() }) { Text("Later") }
            }
        },
    )
}
