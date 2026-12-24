package com.barsil.studio.ui

import android.net.Uri
import android.util.Size
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barsil.studio.project.Project
import com.barsil.studio.project.Transition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

val Navy = Color(0xFF0C0D0F)
val NavyCard = Color(0xFF1C1E22)
val Gold = Color(0xFFFFD60A)

private val tabs = listOf("✂" to "Edit", "▦" to "Template", "⚒" to "Alat", "▤" to "Pustaka", "☺" to "Saya")

/** Ikon, nama, dan petunjuk yang muncul setelah video dipilih. */
private val tools = listOf(
    Triple("✂", "Potong", "Geser garis putih lalu tekan Split"),
    Triple("T", "Teks", "Tekan Teks di bilah bawah"),
    Triple("♪", "Musik", "Tekan Audio di bilah bawah"),
    Triple("◇", "Transisi", "Split dulu, lalu tekan Transisi"),
    Triple("»", "Kecepatan", "Tekan tombol 1.0x di bilah bawah"),
    Triple("🔊", "Volume", "Tekan tombol 100% di bilah bawah"),
    Triple("⇥", "Pangkas", "Gunakan tombol Mulai dan Akhiri")
)

private class Template(val name: String, val note: String, val transition: Transition)
private val templates = listOf(
    Template("Sinematik", "Fade hitam yang tenang", Transition.FADE_BLACK),
    Template("Energik", "Zoom kilat untuk video cepat", Transition.ZOOM_FLASH),
    Template("Perjalanan", "Geser ke kiri antar momen", Transition.SLIDE_LEFT),
    Template("Pusaran", "Putaran yang dramatis", Transition.VORTEX),
    Template("Emas BARSiL", "Kilau emas antar klip", Transition.FADE_GOLD)
)

@Composable
fun HomeScreen(
    projects: List<Project>,
    onNew: (hint: String?) -> Unit,
    onPhoto: () -> Unit,
    onTemplate: (Transition) -> Unit,
    onOpen: (Project) -> Unit,
    onDelete: (Project) -> Unit
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var deleting by remember { mutableStateOf<Project?>(null) }

    Column(Modifier.fillMaxSize().background(Navy)) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (tab) {
                0 -> {
                    item { Hero() }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            BigCard("＋", "Video baru", true, Modifier.weight(2f)) { onNew(null) }
                            BigCard("▣", "Lihat foto", false, Modifier.weight(1f), onPhoto)
                        }
                    }
                    item {
                        ToolGrid(tools.take(3) + Triple("⋯", "Semua alat", "")) {
                            if (it.third.isEmpty()) tab = 2 else onNew(it.third)
                        }
                    }
                    item { Title("Proyek terbaru") }
                    if (projects.isEmpty()) item { Note("Belum ada proyek. Tekan Video baru untuk memulai.") }
                    items(projects.take(3), key = { it.id }) { p -> ProjectRow(p, { onOpen(p) }) { deleting = p } }
                }
                1 -> {
                    item { Title("Template") }
                    item { Note("Pilih beberapa video sekaligus, transisinya dipasang otomatis.") }
                    items(templates) { t ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(NavyCard)
                            .clickable { onTemplate(t.transition) }.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.name, fontWeight = FontWeight.Bold)
                                Note(t.note)
                            }
                            Text("Pakai", color = Gold)
                        }
                    }
                }
                2 -> {
                    item { Title("Semua alat") }
                    item { ToolGrid(tools) { onNew(it.third) } }
                }
                3 -> {
                    item { Title("Pustaka proyek") }
                    if (projects.isEmpty()) item { Note("Pustaka masih kosong.") }
                    items(projects, key = { it.id }) { p -> ProjectRow(p, { onOpen(p) }) { deleting = p } }
                }
                else -> {
                    item { Hero() }
                    item { Note("${projects.size} proyek tersimpan di perangkat ini.") }
                    item { Note("Hasil ekspor ada di folder Movies/BarsilStudio.") }
                }
            }
        }
        // Selalu aktif agar pembaruan otomatis tetap diperiksa; barisnya hanya tampil di tab Saya
        UpdateBar(showRow = tab == 4)
        Row(Modifier.fillMaxWidth().background(NavyCard).padding(vertical = 8.dp)) {
            tabs.forEachIndexed { i, (icon, label) ->
                val color = if (tab == i) Gold else Color.Gray
                Column(Modifier.weight(1f).clickable { tab = i }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(icon, fontSize = 22.sp, color = color)
                    Text(label, fontSize = 11.sp, color = color)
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
private fun Hero() {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(Brush.verticalGradient(listOf(Color(0xFF17454A), Navy))).padding(start = 20.dp, top = 56.dp, bottom = 8.dp, end = 20.dp)) {
        Text("BARSiL STUDIO", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Gold)
        Text("Ayo mulai", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

@Composable
private fun BigCard(icon: String, label: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color = if (primary) Color(0xFF101208) else Color.White
    val fill = if (primary) listOf(Color(0xFFC8F08F), Color(0xFFFFE072), Color(0xFFFFB25C)) else listOf(NavyCard, NavyCard)
    Column(modifier.height(112.dp).clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(fill))
        .clickable(onClick = onClick), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(icon, fontSize = 30.sp, color = color)
        Text(label, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun ToolGrid(list: List<Triple<String, String, String>>, onClick: (Triple<String, String, String>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        list.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { tool ->
                    Column(Modifier.weight(1f).clickable { onClick(tool) },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(16.dp)).background(NavyCard),
                            contentAlignment = Alignment.Center) { Text(tool.first, fontSize = 24.sp, color = Gold) }
                        Text(tool.second, fontSize = 12.sp, textAlign = TextAlign.Center)
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold)

@Composable
private fun Note(text: String) = Text(text, fontSize = 13.sp, color = Color(0xFF9FB0C8))

@Composable
private fun ProjectRow(p: Project, onOpen: () -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
        Thumbnail(p.uri)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Note(p.resolution)
            Note(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(p.editedAt)))
        }
        TextButton(onDelete) { Text("Hapus") }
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
    Box(Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)).background(NavyCard)) {
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
