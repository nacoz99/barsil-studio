package com.barsil.studio.ui

import android.net.Uri
import android.util.Size
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barsil.studio.project.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
fun HomeScreen(projects: List<Project>, onNew: () -> Unit, onOpen: (Project) -> Unit, onDelete: (Project) -> Unit) {
    var deleting by remember { mutableStateOf<Project?>(null) }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text("BARSiL STUDIO", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(20.dp))
        Button(onNew, Modifier.fillMaxWidth().height(72.dp)) { Text("Proyek baru", fontSize = 18.sp) }
        Spacer(Modifier.height(24.dp))
        Text(if (projects.isEmpty()) "Belum ada proyek. Impor video atau foto untuk memulai." else "Proyek saya", color = Color.Gray)
        LazyColumn {
            items(projects, key = { it.id }) { p ->
                Row(Modifier.fillMaxWidth().clickable { onOpen(p) }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Thumbnail(p.uri)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(p.resolution, color = Color.Gray, fontSize = 12.sp)
                        Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(p.editedAt)),
                            color = Color.Gray, fontSize = 12.sp)
                    }
                    TextButton({ deleting = p }) { Text("Hapus") }
                }
            }
        }
    }
    deleting?.let { p ->
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text("Hapus proyek?") },
            text = { Text("Media asli di galeri tidak ikut terhapus.") },
            confirmButton = { TextButton({ onDelete(p); deleting = null }) { Text("Hapus") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Batal") } })
    }
}

@Composable
private fun Thumbnail(uri: String) {
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(Uri.parse(uri), Size(256, 256), null) }.getOrNull()
        }
    }
    Box(Modifier.size(72.dp).background(Color(0xFF1C1C1E))) {
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
