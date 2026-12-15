package com.brahmadeo.supertonic.tts.orpheus

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object OrpheusDownloads {
    data class Asset(val name: String, val url: String, val sha256: String)
    val assets = listOf(
        Asset("orpheus.gguf", "https://huggingface.co/lex-au/Orpheus-3b-FT-Q2_K.gguf/resolve/d09ab03/Orpheus-3b-FT-Q2_K.gguf",
            "4e9c3e43c64eab2837f782b90be071bb58f36a193c797941e4e61749f10f6ced"),
        Asset("snac.onnx", "https://huggingface.co/onnx-community/snac_24khz-ONNX/resolve/d76d77e/onnx/decoder_model.onnx",
            "9e2991fce96c3b49c508304e656052f4f6b860fe8432164fcd976eee195fd4f0")
    )

    private suspend fun digest(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    private fun connection(asset: Asset, range: String): HttpURLConnection =
        (URL(asset.url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15000
            readTimeout = 30000
            setRequestProperty("Range", range)
            setRequestProperty("Accept-Encoding", "identity")
        }

    private fun totalSize(asset: Asset): Long {
        val conn = connection(asset, "bytes=0-0")
        try {
            return when (conn.responseCode) {
                206 -> conn.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                200 -> conn.contentLengthLong
                else -> null
            }?.takeIf { it > 0 } ?: error("Cannot determine size of ${asset.name} (HTTP ${conn.responseCode})")
        } finally { conn.disconnect() }
    }

    suspend fun install(dir: File, progress: suspend (String, Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val sizes = assets.associateWith { totalSize(it) }
        val total = sizes.values.sum()
        var completed = 0L
        for (asset in assets) {
            currentCoroutineContext().ensureActive()
            val size = sizes.getValue(asset)
            val target = File(dir, asset.name)
            val part = File(dir, asset.name + ".download")
            if (target.length() == size) {
                progress("Verifying ${asset.name}", completed, total)
                if (digest(target) == asset.sha256) {
                    completed += size
                    progress("Verified ${asset.name}", completed, total)
                    continue
                }
            }
            if (part.length() > size) part.delete()
            var offset = part.length()
            if (dir.usableSpace < size - offset + 64L * 1024 * 1024) error("Not enough storage for ${asset.name}")
            if (offset < size) {
                val conn = connection(asset, "bytes=$offset-")
                try {
                    val code = conn.responseCode
                    if (code == 206) {
                        val range = conn.getHeaderField("Content-Range") ?: error("Missing Content-Range")
                        require(range.startsWith("bytes $offset-") && range.substringAfterLast('/').toLongOrNull() == size) { "Unexpected download range" }
                    } else if (code == 200) {
                        offset = 0L
                        if (dir.usableSpace + part.length() < size + 64L * 1024 * 1024) error("Not enough storage")
                    } else error("Download failed (HTTP $code)")
                    var written = offset
                    var lastUpdate = 0L
                    conn.inputStream.buffered().use { input ->
                        java.io.FileOutputStream(part, offset > 0).buffered().use { output ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                require(written + n <= size) { "Download exceeds expected size" }
                                output.write(buffer, 0, n)
                                written += n
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (now - lastUpdate >= 250) {
                                    progress("Downloading ${asset.name}", completed + written, total)
                                    lastUpdate = now
                                }
                            }
                        }
                    }
                } finally { conn.disconnect() }
            }
            require(part.length() == size) { "Incomplete download; retry to resume" }
            progress("Verifying ${asset.name}", completed + size, total)
            if (digest(part) != asset.sha256) {
                part.delete()
                error("SHA-256 mismatch for ${asset.name}; retry download")
            }
            check(part.renameTo(target)) { "Cannot install ${asset.name}" }
            completed += size
            progress("Installed ${asset.name}", completed, total)
        }
    }
}
