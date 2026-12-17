@file:android.annotation.SuppressLint("NewApi")

package com.justagallery.app.ui

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.justagallery.app.data.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** One item gets exactly [base]; several get base_001, base_002 … oldest first. Extensions are kept. */
private fun newNames(items: List<Media>, base: String): List<Pair<Media, String>> {
    val width = maxOf(3, items.size.toString().length)
    return items.sortedBy { it.dateTaken }.mapIndexed { i, m ->
        val extension = m.name.substringAfterLast('.', "")
        val stem = if (items.size == 1) base else base + "_" + (i + 1).toString().padStart(width, '0')
        m to if (extension.isEmpty()) stem else "$stem.$extension"
    }
}

/** Null when it failed. On Android 10 and older it returns the new path; on 11+ the address does not change. */
private fun renameOne(context: Context, m: Media, name: String): String? = runCatching {
    if (Build.VERSION.SDK_INT >= 30) {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }
        if (context.contentResolver.update(Uri.parse(m.uri), values, null, null) > 0) "" else null
    } else {
        val old = File(m.path)
        val new = File(old.parentFile, name)
        // renameTo would silently replace an existing file, so that case is refused
        if (new.exists() || !old.renameTo(new)) null else {
            MediaScannerConnection.scanFile(context, arrayOf(old.path, new.path), arrayOf(m.mimeType, m.mimeType), null)
            new.path
        }
    }
}.getOrNull()

/** Returns a function that asks for a name and renames. [onDone] receives each renamed item with its new path. */
@Composable
fun rememberRenamer(onDone: (List<Pair<Media, String>>) -> Unit): (List<Media>) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(emptyList<Media>()) }
    var plan by remember { mutableStateOf(emptyList<Pair<Media, String>>()) }
    var text by remember { mutableStateOf("") }
    fun say(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    fun applyPlan() {
        val work = plan
        scope.launch {
            val done = withContext(Dispatchers.IO) {
                work.mapNotNull { (m, name) -> renameOne(context, m, name)?.let { m to it } }
            }
            say(if (done.size == work.size) "Renamed ${done.size}" else "Renamed ${done.size} of ${work.size}. A name may already be taken.")
            onDone(done)
        }
    }
    val write = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) applyPlan()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) applyPlan() else say("Storage permission is needed to rename")
    }
    if (asking.isNotEmpty()) {
        val base = text.trim().replace(Regex("[\\\\/:*?\"<>|]"), "").trimStart('.')
        GlassDialog({ asking = emptyList() },
            title = { Text(if (asking.size == 1) "Rename" else "Rename ${asking.size} items") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Name") })
                    if (base.isNotEmpty()) Text("Result: " + newNames(asking, base).first().second +
                        if (asking.size > 1) " …" else "", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton({
                    plan = newNames(asking, base).filter { (m, name) -> m.name != name }
                    asking = emptyList()
                    if (plan.isNotEmpty()) {
                        if (Build.VERSION.SDK_INT >= 30) write.launch(IntentSenderRequest.Builder(MediaStore.createWriteRequest(
                            context.contentResolver, plan.map { Uri.parse(it.first.uri) }).intentSender).build())
                        else permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    }
                }, enabled = base.isNotEmpty()) { Text("Rename") }
            },
            dismissButton = { TextButton({ asking = emptyList() }) { Text("Cancel") } })
    }
    return { items ->
        text = if (items.size == 1) items[0].name.substringBeforeLast('.') else ""
        asking = items
    }
}
