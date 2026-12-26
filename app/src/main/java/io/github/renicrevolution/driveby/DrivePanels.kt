package io.github.renicrevolution.driveby

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun LazyListScope.drivePage(
    state: DriveState,
    drive: DriveModel,
    useFolder: () -> Unit,
) {
    item {
        ConnectionPanel(state, drive)
    }
    if (!state.connected) return

    item {
        var create by rememberSaveable { mutableStateOf(false) }
        if (create) FolderNameDialog(onClose = { create = false }) {
            create = false
            drive.createFolder(it)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.path.size > 1) IconButton(drive::up, enabled = !state.busy) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.drive_up))
            }
            Text(pathLabel(state.path), Modifier.weight(1f).padding(start = 8.dp),
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            IconButton(drive::refresh, enabled = !state.busy) {
                Icon(Icons.Outlined.Refresh, stringResource(R.string.drive_refresh))
            }
            IconButton(onClick = { create = true }, enabled = !state.busy && state.path.isNotEmpty()) {
                Icon(Icons.Outlined.Add, stringResource(R.string.drive_new_folder))
            }
        }
        if (state.path.isNotEmpty()) {
            OutlinedButton(onClick = useFolder, enabled = !state.busy,
                modifier = Modifier.padding(start = 20.dp, bottom = 8.dp)) {
                Text(stringResource(R.string.drive_use_folder))
            }
        }
    }
    if (state.path.isNotEmpty() && state.files.isEmpty() && !state.busy && state.error == null) {
        item { Info(R.string.drive_empty) }
    }
    items(state.files, key = { it.id }) { file ->
        val context = LocalContext.current
        CloudRow(file, enabled = !state.busy) {
            if (file.isFolder) drive.open(file)
            else {
                val uri = Uri.Builder().scheme("https").authority("drive.google.com").path("open")
                    .appendQueryParameter("id", file.id).build()
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.no_viewer, Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

@Composable
private fun ConnectionPanel(state: DriveState, drive: DriveModel,
    modifier: Modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
) {
    Column(modifier) {
        if (state.connected) {
            AccountLabel(state.account)
            TextButton(drive::disconnect, enabled = !state.busy && state.batch == null) {
                Text(stringResource(R.string.drive_disconnect))
            }
        } else {
            Text(stringResource(R.string.drive_connect_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Button(drive::connect, enabled = !state.busy && state.batch?.running != true) {
                Text(stringResource(if (state.account == null) R.string.drive_connect else R.string.drive_reconnect_button))
            }
        }
        DriveError(state.error)
    }
}

@Composable
private fun FolderNameDialog(onClose: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.drive_new_folder)) },
        text = {
            OutlinedTextField(name, { name = it }, singleLine = true,
                label = { Text(stringResource(R.string.drive_folder_name)) })
        },
        confirmButton = {
            TextButton({ onCreate(name.trim()) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.drive_create))
            }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun CloudRow(file: DriveFile, enabled: Boolean, open: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val icon = when {
        file.isFolder -> Symbols.folder
        file.mimeType.startsWith("image/") -> Symbols.photo
        file.mimeType.startsWith("video/") -> Symbols.video
        else -> Symbols.document
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(enabled = enabled, onClick = open)
        .padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(24.dp), tint = colors.primary)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(file.name, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            file.size?.let {
                Text(Formatter.formatFileSize(context, it), fontSize = 13.sp, color = colors.onSurfaceVariant)
            }
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
    }
    HorizontalDivider(Modifier.padding(start = 60.dp, end = 20.dp))
}

@Composable
internal fun DrivePreview(state: DriveState, selection: List<Entry>, drive: DriveModel, chooseFolder: () -> Unit) {
    val context = LocalContext.current
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (selection.isEmpty()) {
            Text(stringResource(R.string.drive_preview_empty), color = color)
            return
        }
        val count = pluralStringResource(R.plurals.drive_files_count, selection.size, selection.size)
        val total = if (selection.all { it.size != null }) {
            Formatter.formatFileSize(context, selection.sumOf { it.size ?: 0 })
        } else stringResource(R.string.unknown)
        Text("$count · $total", color = color)
        if (!state.connected || state.destination.isEmpty()) {
            ConnectionPanel(state, drive, Modifier)
            if (state.connected) {
                OutlinedButton(drive::refresh, enabled = !state.busy) {
                    Text(stringResource(R.string.drive_refresh))
                }
            }
            return
        }
        AccountLabel(state.account)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Symbols.folder, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(pathLabel(state.destination), Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton(chooseFolder, enabled = !state.busy) { Text(stringResource(R.string.drive_change_folder)) }
        }
        Text(stringResource(R.string.drive_copy_note), style = MaterialTheme.typography.bodySmall, color = color)
        DriveError(state.error)
    }
}

@Composable
internal fun DriveBatchHeader(state: DriveState, batch: UploadBatch, drive: DriveModel) {
    val complete = batch.items.all { it.stage == UploadStage.Complete }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(pathLabel(batch.destination), style = MaterialTheme.typography.titleMedium)
        if (batch.running) {
            Text(stringResource(R.string.drive_keep_open), color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(drive::stop) { Text(stringResource(R.string.drive_stop)) }
        } else {
            if (!complete && !state.connected) ConnectionPanel(state, drive, Modifier)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!complete && state.connected) {
                    Button(drive::retry, enabled = !state.busy) { Text(stringResource(R.string.drive_retry)) }
                }
                OutlinedButton(drive::dismissBatch) { Text(stringResource(R.string.done)) }
            }
            if (!complete) {
                Text(stringResource(R.string.drive_retry_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun DriveUploadRow(item: UploadItem) {
    val context = LocalContext.current
    val status = when (item.stage) {
        UploadStage.Waiting -> R.string.upload_waiting
        UploadStage.Preparing -> R.string.upload_preparing
        UploadStage.Uploading -> R.string.upload_sending
        UploadStage.Complete -> R.string.upload_done
        UploadStage.Stopped -> R.string.upload_stopped
        UploadStage.Failed -> R.string.upload_failed
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(item.source.name, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(stringResource(status), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (item.stage == UploadStage.Uploading) {
            val size = item.size
            if (size != null && size > 0) {
                val sent = Formatter.formatFileSize(context, item.bytesSent)
                val total = Formatter.formatFileSize(context, size)
                val fraction = (item.bytesSent.toDouble() / size).coerceIn(0.0, 1.0).toFloat()
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                Text("$sent / $total", style = MaterialTheme.typography.bodySmall)
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        DriveError(item.error)
    }
    HorizontalDivider(Modifier.padding(horizontal = 20.dp))
}

@Composable
internal fun HomeUploadPanel(batch: UploadBatch, open: () -> Unit) {
    val index = batch.items.indexOfFirst { it.stage == UploadStage.Preparing || it.stage == UploadStage.Uploading }
    val focus = batch.items.getOrNull(index) ?: return
    Surface(onClick = open, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer) {
        DriveUploadRow(focus)
    }
}

@Composable
private fun AccountLabel(account: DriveAccount?) {
    Text(account?.email ?: account?.name ?: stringResource(R.string.drive_connected),
        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun DriveError(error: Int?) {
    if (error != null) {
        Text(stringResource(error), Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.error)
    }
}

private fun pathLabel(path: List<DriveFile>) =
    if (path.isEmpty()) "Google Drive" else path.joinToString(" / ") { it.name }
