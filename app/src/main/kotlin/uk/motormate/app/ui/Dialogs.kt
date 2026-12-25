package uk.motormate.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun Confirm(title: String, text: String, action: String, onClose: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(title) }, text = { Text(text) },
    confirmButton = { TextButton(onConfirm, Modifier.heightIn(min = TOUCH)) { Text(action, color = LocalPalette.current.stop) } },
    dismissButton = { TextButton(onClose, Modifier.heightIn(min = TOUCH)) { Text("Cancel") } },
)

/** Shown after a file has been read, before anything is changed. */
@Composable
fun ImportQuestion(model: AppViewModel, hasCars: Boolean) {
    val loaded by model.pendingImport.collectAsStateWithLifecycle()
    val l = loaded ?: return
    val close = { model.pendingImport.value = null }
    val s = l.snapshot
    val cars = s.vehicles.joinToString(", ") { it.name }.ifBlank { "no cars" }
    val photos = if (s.attachments.isEmpty()) "" else ", ${s.attachments.size} photos" + if (l.missingPhotos > 0) " (${l.missingPhotos} missing from the file)" else ""
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Import this file?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("It holds $cars, with ${s.entries.size} timeline entries$photos.")
                if (hasCars) {
                    Text("Add keeps what you have, and updates anything that's in both. Replace swaps everything for this file, after keeping a copy inside the app.")
                    QuietButton("Replace everything", Modifier.fillMaxWidth(), danger = true) { model.applyImport(replace = true) }
                }
            }
        },
        confirmButton = { TextButton({ model.applyImport(replace = false) }, Modifier.heightIn(min = TOUCH)) { Text(if (hasCars) "Add" else "Import") } },
        dismissButton = { TextButton(close, Modifier.heightIn(min = TOUCH)) { Text("Cancel") } },
    )
}
