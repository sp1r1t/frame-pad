package com.marvinformatics.frameremote.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.marvinformatics.frameremote.Shared
import com.marvinformatics.frameremote.TvViewModel
import com.marvinformatics.frameremote.tv.YouTubeVideo

/** Asks what to do with something shared from another app. */
@Composable
fun ShareDialog(vm: TvViewModel, item: Shared, onCast: () -> Unit, onArt: () -> Unit) {
    var uploading by remember(item) { mutableStateOf<Uri?>(null) }
    fun done(action: () -> Unit) {
        vm.share(null)
        action()
    }
    uploading?.let { uri ->
        UploadDialog(
            onDismiss = { vm.share(null) },
            onUpload = { fill -> done { vm.art.upload(uri, fill); onArt() } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = { vm.share(null) },
        title = { Text("Send to the TV") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (item) {
                    is Shared.Link -> {
                        Text(item.url, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (YouTubeVideo.parse(item.url) != null) {
                            Choice("Play in YouTube on the TV") { done { vm.cast.castLink(item.url); onCast() } }
                        } else {
                            Choice("Play as video, music or picture") { done { vm.cast.castLink(item.url); onCast() } }
                        }
                    }
                    is Shared.Media -> {
                        Choice("Play on TV") { done { vm.cast.castFile(item.uri); onCast() } }
                        if (item.mime.startsWith("image/")) Choice("Upload to the Frame") { uploading = item.uri }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.share(null) }) { Text("Cancel") } },
    )
}

@Composable
private fun Choice(label: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(label) }
}

@Composable
fun UploadDialog(onDismiss: () -> Unit, onUpload: (fill: Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Upload to the Frame") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Fill the screen (crops to 16:9)") { onUpload(true) }
                Choice("Whole picture, with a mat") { onUpload(false) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
