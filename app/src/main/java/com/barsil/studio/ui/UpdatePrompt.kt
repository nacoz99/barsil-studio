package com.barsil.studio.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val LATEST = "https://github.com/nacoz99/barsil-studio/releases/latest/download"

private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
    connectTimeout = 10_000; readTimeout = 30_000; useCaches = false
}

private fun installedCode(context: Context) =
    context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

/** Periksa rilis terbaru di GitHub, unduh, lalu buka pemasang Android. */
@Composable
fun UpdatePrompt(visible: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var available by rememberSaveable { mutableStateOf(false) }
    var checked by rememberSaveable { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        if (checked) return@LaunchedEffect
        val latest = withContext(Dispatchers.IO) {
            runCatching { open("$LATEST/version.txt").inputStream.bufferedReader().use { it.readText().trim().toLong() } }
                .getOrNull()
        }
        available = latest != null && latest > installedCode(context)
        checked = true
    }

    fun update() {
        progress = 0
        scope.launch {
            val apk = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(File(context.cacheDir, "update").apply { mkdirs() }, "barsil.apk")
                    val connection = open("$LATEST/barsil.apk")
                    val size = connection.contentLengthLong
                    var done = 0L
                    connection.inputStream.use { input ->
                        file.outputStream().use { out ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                                done += n
                                if (size > 0) progress = (done * 100 / size).toInt()
                            }
                        }
                    }
                    check(size <= 0 || done == size)
                    file
                }.getOrNull()
            }
            progress = null
            val started = apk != null && runCatching {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
                context.startActivity(Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (!started) Toast.makeText(context, "Pembaruan gagal diunduh", Toast.LENGTH_LONG).show()
        }
    }

    if (visible && available) AlertDialog(
        onDismissRequest = { if (progress == null) available = false },
        title = { Text("Versi baru tersedia") },
        text = { Text(progress?.let { "Mengunduh $it%" } ?: "Perbarui sekarang? Proyek Anda tetap tersimpan.") },
        confirmButton = { TextButton({ update() }, enabled = progress == null) { Text("Perbarui") } },
        dismissButton = { TextButton({ available = false }, enabled = progress == null) { Text("Nanti") } })
}
