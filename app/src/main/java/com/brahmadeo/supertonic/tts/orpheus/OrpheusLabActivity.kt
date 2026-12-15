package com.brahmadeo.supertonic.tts.orpheus

import android.os.Bundle
import android.media.MediaPlayer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.brahmadeo.supertonic.tts.ui.theme.SupertonicTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.DataOutputStream

class OrpheusLabActivity : ComponentActivity() {
    private val modelDir by lazy { File(filesDir, "orpheus").apply { mkdirs() } }
    private val gguf by lazy { File(modelDir, "orpheus.gguf") }
    private val snac by lazy { File(modelDir, "snac.onnx") }
    private val wav by lazy { File(cacheDir, "orpheus-test.wav") }
    private var busy by mutableStateOf(false)
    private var status by mutableStateOf("Download models to begin.")
    private var downloadJob: kotlinx.coroutines.Job? = null
    private var downloadProgress by mutableFloatStateOf(0f)
    private var downloading by mutableStateOf(false)
    private var confirmDownload by mutableStateOf(false)
    private var installed by mutableIntStateOf(0)
    private var hasAudio by mutableStateOf(false)
    private var player: MediaPlayer? = null
    private val pickGguf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { importModel(it, gguf) } }
    private val pickSnac = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { importModel(it, snac) } }

    private fun importModel(uri: android.net.Uri, target: File) {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val part = File(target.parentFile, target.name + ".part")
                    try {
                        contentResolver.openInputStream(uri)!!.use { input -> part.outputStream().use { input.copyTo(it) } }
                        require(part.length() > 1_000_000) { "Invalid model file" }
                        if (target == gguf) require(part.inputStream().use { String(ByteArray(4).also { bytes -> require(it.read(bytes) == 4) }, Charsets.US_ASCII) } == "GGUF")
                        check(part.renameTo(target)) { "Cannot install model" }
                    } finally { part.delete() }
                }
                installed++
                status = "Imported ${target.name}"
            } catch (e: Exception) { status = e.message ?: "Import failed" }
            finally { busy = false }
        }
    }

    private fun downloadModels() {
        if (busy) return
        busy = true
        downloading = true
        downloadProgress = 0f
        status = "Checking model files..."
        downloadJob = lifecycleScope.launch {
            try {
                OrpheusDownloads.install(modelDir) { message, bytes, total ->
                    withContext(Dispatchers.Main) {
                        downloadProgress = (bytes.toDouble() / total).toFloat().coerceIn(0f, 1f)
                        status = "$message · ${bytes / 1_000_000} / ${total / 1_000_000} MB"
                    }
                }
                installed++
                status = "Models installed and verified. Ready for offline synthesis."
            } catch (e: kotlinx.coroutines.CancellationException) {
                status = "Download paused. Tap download to resume."
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Download failed. Tap download to resume."
            } finally {
                downloading = false
                busy = false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SupertonicTheme {
                var text by remember { mutableStateOf("Hello! This is an experimental voice from Aborgue TTS.") }
                val voices = listOf("tara","leah","jess","leo","dan","mia","zac","zoe")
                var voice by remember { mutableStateOf("tara") }
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Orpheus Lab", style = MaterialTheme.typography.headlineMedium)
                        Text("Experimental · English · GGUF + SNAC ONNX · 24 kHz")
                        Text("Download both models from Hugging Face (about 1.65 GB). No inference server is used.")
                        if (confirmDownload) {
                            AlertDialog(onDismissRequest = { confirmDownload = false },
                                title = { Text("Download Orpheus models?") },
                                text = { Text("About 1.65 GB. Wi-Fi recommended. Interrupted downloads can be resumed.") },
                                confirmButton = { TextButton(onClick = { confirmDownload = false; downloadModels() }) { Text("Download") } },
                                dismissButton = { TextButton(onClick = { confirmDownload = false }) { Text("Cancel") } })
                        }
                        Button(onClick = { confirmDownload = true }, enabled = !busy && OrpheusNative.available,
                            modifier = Modifier.fillMaxWidth()) {
                            Text(if (gguf.exists() && snac.exists()) "Verify / repair models" else "Download models")
                        }
                        val revision = installed
                        @Suppress("UNUSED_VARIABLE") val refresh = revision
                        Text(if (gguf.exists()) "GGUF installed" else "GGUF missing")
                        Button(onClick = { pickGguf.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Import GGUF") }
                        Text(if (snac.exists()) "SNAC installed" else "SNAC missing")
                        Button(onClick = { pickSnac.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Import SNAC ONNX") }
                        OutlinedTextField(text, { text = it.take(400) }, label = { Text("English sample (max 400 characters)") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
                        Text("Voice")
                        voices.chunked(4).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                row.forEach { name -> FilterChip(selected = voice == name, onClick = { voice = name }, label = { Text(name) }, enabled = !busy) }
                            }
                        }
                        Button(enabled = !busy && gguf.exists() && snac.exists() && text.isNotBlank() && OrpheusNative.available,
                            onClick = { synthesize(text, voice) }) { Text("Generate sample") }
                        if (busy) {
                            if (downloading) {
                                LinearProgressIndicator(progress = { downloadProgress }, modifier = Modifier.fillMaxWidth())
                                TextButton(onClick = { downloadJob?.cancel() }) { Text("Pause download") }
                            } else {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                                TextButton(onClick = { if (OrpheusNative.available) OrpheusNative.cancel() }) { Text("Cancel inference") }
                            }
                        }
                        Button(enabled = !busy && hasAudio, onClick = { playSample() }) { Text("Play sample") }
                        Text(if (OrpheusNative.available) status else "Experimental native backend is not included in this build.")
                        TextButton(onClick = { finish() }, enabled = !busy) { Text("Back") }
                    }
                }
            }
        }
    }

    private fun synthesize(text: String, voice: String) {
        busy = true
        hasAudio = false
        player?.release()
        player = null
        status = "Loading GGUF / generating audio tokens on CPU..."
        lifecycleScope.launch {
            try {
                val start = android.os.SystemClock.elapsedRealtime()
                val tokens = withContext(Dispatchers.IO) { OrpheusNative.generate(gguf.absolutePath, "$voice: $text", 1400) }
                val tokenMs = android.os.SystemClock.elapsedRealtime() - start
                status = "Decoding SNAC (${tokens.size} tokens)..."
                val samples = withContext(Dispatchers.IO) {
                    SnacDecoder.decode(snac, tokens).also { writeWav(it) }
                }
                val elapsed = android.os.SystemClock.elapsedRealtime() - start
                val seconds = samples.size / 24000.0
                status = "Audio: %.2f s | Tokens: %d ms | Total: %d ms | RTF: %.2f".format(seconds, tokenMs, elapsed, elapsed / 1000.0 / seconds)
                hasAudio = true
            } catch (e: Exception) {
                android.util.Log.e("OrpheusLab", "Synthesis failed at: $status", e)
                status = "$status\nError: ${e.javaClass.simpleName}: ${e.message ?: "Unknown error"}"
            } catch (e: LinkageError) {
                android.util.Log.e("OrpheusLab", "Native library failure", e)
                status = "Native library error: ${e.message}"
            }
            finally { busy = false }
        }
    }

    private fun writeWav(samples: ShortArray) {
        DataOutputStream(wav.outputStream().buffered()).use { out ->
            fun i(v: Int) = out.writeInt(Integer.reverseBytes(v))
            fun s(v: Int) = out.writeShort(java.lang.Short.reverseBytes(v.toShort()).toInt())
            out.writeBytes("RIFF"); i(36 + samples.size * 2); out.writeBytes("WAVEfmt "); i(16)
            s(1); s(1); i(24000); i(48000); s(2); s(16)
            out.writeBytes("data"); i(samples.size * 2)
            samples.forEach { s(it.toInt()) }
        }
    }

    private fun playSample() {
        player?.release()
        try {
            player = MediaPlayer().apply { setDataSource(wav.absolutePath); prepare(); start() }
        } catch (e: Exception) { status = e.message ?: "Playback failed" }
    }

    override fun onDestroy() {
        if (OrpheusNative.available) OrpheusNative.cancel()
        player?.release()
        super.onDestroy()
    }
}
