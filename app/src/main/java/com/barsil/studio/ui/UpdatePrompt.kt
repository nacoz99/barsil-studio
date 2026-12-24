package com.barsil.studio.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.*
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

private fun installed(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0)

private suspend fun latestCode() = withContext(Dispatchers.IO) {
    runCatching { open("$LATEST/version.txt").inputStream.bufferedReader().use { it.readText().trim().toLong() } }
        .getOrNull()
}

/** Baris versi + tombol cek pembaruan. Juga memeriksa otomatis setiap aplikasi dibuka. */
@Composable
fun UpdateBar(showRow: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var available by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var dismissed by rememberSaveable { mutableLongStateOf(0L) }
    var latest by remember { mutableLongStateOf(0L) }
    var progress by remember { mutableStateOf<Int?>(null) }

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    fun check(manual: Boolean) {
        if (checking || progress != null) return
        checking = true
        scope.launch {
            val code = latestCode()
            checking = false
            if (code == null) {
                if (manual) toast("Tidak bisa memeriksa pembaruan. Cek koneksi internet.")
                return@launch
            }
            latest = code
            val newer = code > installed(context).longVersionCode
            available = newer && (manual || code != dismissed)
            if (manual && !newer) toast("Sudah versi terbaru")
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { check(manual = false) }

    if (showRow) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Versi ${installed(context).versionName}", Modifier.weight(1f), fontSize = 12.sp, color = Color.Gray)
        TextButton({ check(manual = true) }, enabled = !checking) {
            Text(if (checking) "Memeriksa..." else "Cek pembaruan")
        }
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

    fun later() { dismissed = latest; available = false }
    if (available) AlertDialog(
        onDismissRequest = { if (progress == null) later() },
        title = { Text("Versi baru tersedia") },
        text = { Text(progress?.let { "Mengunduh $it%" } ?: "Perbarui sekarang? Proyek Anda tetap tersimpan.") },
        confirmButton = { TextButton({ update() }, enabled = progress == null) { Text("Perbarui") } },
        dismissButton = { TextButton({ later() }, enabled = progress == null) { Text("Nanti") } })
}
