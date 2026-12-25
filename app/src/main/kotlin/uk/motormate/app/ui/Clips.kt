package uk.motormate.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import uk.motormate.app.R
import uk.motormate.app.data.Attachment
import uk.motormate.app.data.isPicture
import uk.motormate.app.data.isVideo
import uk.motormate.app.domain.EntryForm
import java.io.File
import java.io.IOException

/** Long enough to catch a noise, short enough that backups stay a sensible size. */
private const val SOUND_SECONDS = 30
private const val VIDEO_SECONDS = 15

/** One recording at a time, and always let go of the microphone. */
private class SoundRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    var file: File? = null
        private set

    fun start(to: File) {
        val r = MediaRecorder(context)
        try {
            // UNPROCESSED would be truer but few phones support it. This source leaves out call-style noise removal.
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44_100)
            r.setAudioEncodingBitRate(128_000)
            r.setOutputFile(to)
            r.prepare()
            r.start()
        } catch (e: Exception) {
            r.release()
            throw IOException(e)
        }
        recorder = r
        file = to
    }

    /** The finished file, or null if it was stopped before anything was recorded. */
    fun stop(): File? {
        val r = recorder ?: return null
        recorder = null
        return try {
            r.stop()
            file
        } catch (_: RuntimeException) {
            file?.delete()
            null
        } finally {
            r.release()
        }
    }
}

@Composable
fun ClipsInput(model: AppViewModel, form: EntryForm, change: ((EntryForm) -> EntryForm) -> Unit) {
    val context = LocalContext.current
    val recorder = remember { SoundRecorder(context) }
    var recording by remember { mutableStateOf(false) }
    var seconds by remember { mutableStateOf(0) }
    var videoPath by rememberSaveable { mutableStateOf<String?>(null) }
    fun keep(file: File, type: String) = model.addClip(form.id, file, type) { a -> change { it.copy(photos = it.photos + a) } }

    fun start() = try {
        recorder.start(model.newCapture("m4a"))
        seconds = 0
        recording = true
    } catch (_: IOException) {
        model.say("The microphone couldn't be started. Another app may be using it.")
    }
    fun stop() {
        recording = false
        val file = recorder.stop()
        if (file == null) model.say("That was too short to keep.") else keep(file, "audio/mp4")
    }
    if (recording) LaunchedEffect(Unit) {
        while (seconds < SOUND_SECONDS) {
            delay(1000)
            seconds++
        }
        stop()
    }
    // Leaving the screen, or switching app, ends the recording. Android silences the microphone in the background anyway.
    DisposableEffect(Unit) { onDispose { recorder.stop()?.delete() } }

    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start() else model.say("MotorMate needs the microphone to record a noise. You can allow it in the phone's settings.")
    }
    val camera = rememberLauncherForActivityResult(ShortVideo) { taken ->
        val file = videoPath?.let(::File)
        if (taken && file != null) keep(file, "video/mp4") else file?.delete()
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        form.photos.filter { !it.isPicture }.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { ClipRow(model, a) }
                IconButton({ change { it.copy(photos = it.photos - a, removedPhotos = it.removedPhotos + a) } }) {
                    Icon(painterResource(R.drawable.ic_close), "Remove clip")
                }
            }
        }
        if (recording) BigButton("Stop recording ($seconds of $SOUND_SECONDS s)") { stop() }
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton("Record sound") {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
                else askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
            }
            QuietButton("Record video") {
                val file = model.newCapture("mp4")
                videoPath = file.path
                try {
                    camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", file))
                } catch (_: ActivityNotFoundException) {
                    model.say("There's no camera app to open.")
                }
            }
        }
        Faded("Record from the same spot each time, such as by the front wheel, so clips can be compared.")
    }
}

private object ShortVideo : ActivityResultContracts.CaptureVideo() {
    override fun createIntent(context: Context, input: Uri): Intent =
        super.createIntent(context, input).putExtra(MediaStore.EXTRA_DURATION_LIMIT, VIDEO_SECONDS).putExtra(MediaStore.EXTRA_SIZE_LIMIT, 30L * 1024 * 1024)
}

/** A sound plays right here. A video opens in the phone's own player. */
@Composable
fun ClipRow(model: AppViewModel, clip: Attachment) {
    val context = LocalContext.current
    val file = model.photos.file(clip.fileName)
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    fun stop() {
        player?.release()
        player = null
    }
    DisposableEffect(clip.id) { onDispose { stop() } }
    val label = when {
        clip.isVideo -> "Play video"
        player != null -> "Stop sound"
        else -> "Play sound"
    }
    QuietButton(label, Modifier.fillMaxWidth()) {
        when {
            !file.exists() -> model.say("This clip is missing. It may not have been in the file you restored.")
            clip.isVideo -> try {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, clip.mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (_: ActivityNotFoundException) {
                model.say("There's no app to play videos with.")
            }
            player != null -> stop()
            else -> {
                val p = MediaPlayer()
                try {
                    p.setDataSource(file.path)
                    p.setOnCompletionListener { stop() }
                    p.prepare()
                    p.start()
                    player = p
                } catch (_: Exception) {
                    p.release()
                    model.say("That sound can't be played.")
                }
            }
        }
    }
}
