package com.barsil.studio.ui

import androidx.compose.ui.draw.clip
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.channels.Channel
import com.barsil.studio.project.poseAt
import com.barsil.studio.project.Transition
import com.barsil.studio.R
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import android.view.LayoutInflater
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.BiasAlignment
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.barsil.studio.media.VideoExport
import com.barsil.studio.media.videoClip
import com.barsil.studio.project.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun EditorScreen(project: Project, onChange: (Project) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val latestProject = rememberUpdatedState(project)
    var clips by remember {
        mutableStateOf(project.clips.ifEmpty {
            runCatching { listOf(videoClip(context, Uri.parse(project.uri))) }.getOrDefault(emptyList())
        })
    }
    var undo by remember { mutableStateOf(listOf<List<Clip>>()) }
    var redo by remember { mutableStateOf(listOf<List<Clip>>()) }
    var position by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var userScroll by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(60f) } // dp per detik
    val player = remember { ExoPlayer.Builder(context).build() }
    val total = clips.sumOf { it.lengthMs }

    var exporting by remember { mutableStateOf<VideoExport?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { exporting?.cancel() } }
    LaunchedEffect(exporting) {
        while (true) { val e = exporting ?: break; progress = e.progress(); delay(250) }
    }
    fun export() {
        player.pause(); progress = 0
        runCatching {
            VideoExport(context, clips, project) { message ->
                exporting = null
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }.also { it.start() }
        }.onSuccess { exporting = it }
            .onFailure { Toast.makeText(context, "Ekspor gagal: ${it.message}", Toast.LENGTH_LONG).show() }
    }
    /** Samakan kecepatan dan volume preview dengan klip yang sedang diputar. */
    fun applyClip(index: Int) {
        val c = clips.getOrNull(index) ?: return
        if (player.playbackParameters.speed != c.speed) player.setPlaybackSpeed(c.speed)
        player.volume = c.volume
    }

    fun change(new: Project) = onChange(new.copy(clips = clips, editedAt = System.currentTimeMillis()))
    fun save(new: List<Clip>) {
        clips = new
        onChange(project.copy(clips = new, editedAt = System.currentTimeMillis()))
    }
    fun replaceText(index: Int, new: TextLayer) =
        change(project.copy(texts = project.texts.mapIndexed { i, old -> if (i == index) new else old }))
    var addingText by remember { mutableStateOf(false) }
    var choosingTransition by remember { mutableStateOf(false) }
    var removingText by remember { mutableStateOf<TextLayer?>(null) }
    var editingAudioTrack by remember { mutableIntStateOf(-1) }
    var editingImageOverlay by remember { mutableIntStateOf(-1) }
    var editingVideoOverlay by remember { mutableIntStateOf(-1) }

    // Musik latar untuk preview, mengikuti posisi video
    val music = remember { ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_ONE } }
    DisposableEffect(music) { onDispose { music.release() } }
    val extraAudioPlayers = remember(project.audioTracks) {
        project.audioTracks.map { ExoPlayer.Builder(context).build() }
    }
    // Pemutar terpisah untuk setiap video PiP agar preview dapat tampil bersamaan
    // dengan video utama tanpa mengambil alih surface PlayerView utama.
    val videoOverlayPlayers = remember(project.videoOverlays) {
        project.videoOverlays.map { ExoPlayer.Builder(context).build() }
    }
    DisposableEffect(videoOverlayPlayers) {
        onDispose { videoOverlayPlayers.forEach { it.release() } }
    }
    LaunchedEffect(project.videoOverlays, videoOverlayPlayers) {
        project.videoOverlays.forEachIndexed { index, layer ->
            val overlayPlayer = videoOverlayPlayers.getOrNull(index) ?: return@forEachIndexed
            val clipping = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(layer.sourceStartMs.coerceAtLeast(0L))
                .apply { if (layer.sourceEndMs > layer.sourceStartMs) setEndPositionMs(layer.sourceEndMs) }
                .build()
            overlayPlayer.setMediaItem(MediaItem.Builder().setUri(layer.uri)
                .setClippingConfiguration(clipping).build())
            overlayPlayer.repeatMode = Player.REPEAT_MODE_OFF
            overlayPlayer.volume = 0f
            overlayPlayer.prepare()
        }
    }
    LaunchedEffect(playing, videoOverlayPlayers) {
        videoOverlayPlayers.forEach { overlayPlayer ->
            if (playing) overlayPlayer.play() else overlayPlayer.pause()
        }
    }
    LaunchedEffect(position, playing, project.videoOverlays, videoOverlayPlayers) {
        if (!playing) {
            project.videoOverlays.forEachIndexed { index, layer ->
                val overlayPlayer = videoOverlayPlayers.getOrNull(index) ?: return@forEachIndexed
                // Posisi ExoPlayer pada MediaItem yang sudah di-clip dimulai dari 0.
                val clipLength = if (layer.sourceEndMs > layer.sourceStartMs)
                    layer.sourceEndMs - layer.sourceStartMs else Long.MAX_VALUE
                val target = position.coerceIn(0L, (clipLength - 1L).coerceAtLeast(0L))
                overlayPlayer.seekTo(target)
            }
        }
    }
    DisposableEffect(extraAudioPlayers) {
        onDispose { extraAudioPlayers.forEach { it.release() } }
    }
    LaunchedEffect(project.audioTracks, extraAudioPlayers) {
        extraAudioPlayers.forEachIndexed { index, audioPlayer ->
            audioPlayer.setMediaItem(MediaItem.fromUri(project.audioTracks[index].uri))
            audioPlayer.volume = project.audioTracks[index].volume.coerceIn(0f, 2f)
            audioPlayer.prepare()
        }
    }
    LaunchedEffect(playing, extraAudioPlayers) {
        if (playing) extraAudioPlayers.forEach { it.seekTo(position); it.play() }
        else extraAudioPlayers.forEach { it.pause() }
    }
    LaunchedEffect(project.music) {
        music.clearMediaItems()
        project.music?.let { music.setMediaItem(MediaItem.fromUri(it)); music.prepare() }
    }
    LaunchedEffect(playing) {
        if (playing) {
            val length = music.duration
            music.seekTo(if (length > 0) position % length else position)
            music.play()
        } else music.pause()
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.onSuccess { change(project.copy(music = uri.toString())) }
            .onFailure { Toast.makeText(context, "Audio gagal ditambahkan", Toast.LENGTH_LONG).show() }
    }
    val audioTrackPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.onSuccess { change(project.copy(audioTracks = project.audioTracks + AudioLayer(uri.toString()))) }
            .onFailure { Toast.makeText(context, "Audio gagal ditambahkan", Toast.LENGTH_LONG).show() }
    }
    val imageOverlayPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.onSuccess {
            change(project.copy(imageOverlays = project.imageOverlays + ImageLayer(uri.toString())))
        }.onFailure { Toast.makeText(context, "Foto overlay gagal ditambahkan", Toast.LENGTH_LONG).show() }
    }
    val videoOverlayPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.onSuccess {
            val retriever = MediaMetadataRetriever()
            val duration = runCatching {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: -1L
            }.getOrDefault(-1L)
            runCatching { retriever.release() }
            change(project.copy(videoOverlays = project.videoOverlays + VideoLayer(
                uri.toString(), sourceStartMs = 0L, sourceEndMs = duration
            )))
        }.onFailure { Toast.makeText(context, "Video overlay gagal ditambahkan", Toast.LENGTH_LONG).show() }
    }
    val overlayBitmaps by produceState(initialValue = emptyMap<String, Bitmap>(), project.imageOverlays) {
        value = withContext(Dispatchers.IO) {
            project.imageOverlays.mapNotNull { layer ->
                runCatching {
                    context.contentResolver.openInputStream(Uri.parse(layer.uri))?.use { stream -> BitmapFactory.decodeStream(stream) }
                }.getOrNull()?.let { layer.uri to it }
            }.toMap()
        }
    }
    fun edit(new: List<Clip>) {
        if (new == clips) {
            Toast.makeText(context, "Geser garis putih ke posisi lain di klip", Toast.LENGTH_SHORT).show()
            return
        }
        player.pause(); undo = (undo + listOf(clips)).takeLast(50); redo = emptyList(); save(new)
    }
    val seeks = remember(player) { Channel<Pair<Int, Long>>(Channel.CONFLATED) }
    LaunchedEffect(player) {
        for ((index, at) in seeks) {
            player.seekTo(index, at)
            // Tunggu frame-nya tampil sebelum seek berikutnya
            withTimeoutOrNull(700) { while (player.playbackState == Player.STATE_BUFFERING) delay(8) }
            delay(16)
        }
    }

    fun seek(ms: Long) {
        position = ms.coerceIn(0, clips.sumOf { it.lengthMs })
        extraAudioPlayers.forEach { it.seekTo(position) }
        val (i, at) = clips.locate(position)
        applyClip(i)
        seeks.trySend(i to (clips.getOrNull(i)?.toSource(at) ?: 0L))
    }

    DisposableEffect(player) { onDispose { player.release() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        player.pause(); music.pause(); extraAudioPlayers.forEach { it.pause() }
    }
    LaunchedEffect(clips) {
        player.setMediaItems(clips.map {
            MediaItem.Builder().setUri(it.uri).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(it.startMs).setEndPositionMs(it.endMs).build()
            ).build()
        })
        player.prepare()
        seek(position)
    }
    LaunchedEffect(player) {
        while (true) {
            playing = player.isPlaying
            val i = player.currentMediaItemIndex
            val c = clips.getOrNull(i)
            if (playing && c != null) {
                applyClip(i)
                if (!userScroll) position = clips.startOf(i) + (player.currentPosition / c.speed).toLong()
            }
            delay(30)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { videoClip(context, uri) }
            .onSuccess { edit(clips + it) }
            .onFailure { Toast.makeText(context, "Video gagal ditambahkan", Toast.LENGTH_LONG).show() }
    }

    Column(Modifier.fillMaxSize().background(Panel)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onBack) { Text("✕", fontSize = 22.sp) }
            Spacer(Modifier.weight(1f))
            Button({ export() }, enabled = clips.isNotEmpty(),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) { Text("Ekspor") }
        }

        val ratio = if (project.width > 0 && project.height > 0) project.width.toFloat() / project.height else 9f / 16f
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            BoxWithConstraints(Modifier.aspectRatio(ratio).clipToBounds()) {
                val (index, local) = clips.locate(position)
                val pose = clips.poseAt(index, local)
                AndroidView({ context ->
                    (LayoutInflater.from(context).inflate(R.layout.preview, null) as PlayerView)
                        .apply { this.player = player }
                }, Modifier.fillMaxSize().graphicsLayer {
                    translationX = pose.dx * size.width
                    translationY = pose.dy * size.height
                    scaleX = pose.sx
                    scaleY = pose.sy
                    rotationZ = pose.rotation
                })
                project.imageOverlays.forEachIndexed { overlayIndex, layer ->
                    val bitmap = overlayBitmaps[layer.uri]
                    if (bitmap != null) key(layer.uri) {
                        Box(Modifier.fillMaxSize(), contentAlignment = BiasAlignment(layer.x.coerceIn(-1f, 1f), layer.y.coerceIn(-1f, 1f))) {
                            Image(bitmap.asImageBitmap(), contentDescription = "Overlay foto ${overlayIndex + 1}",
                                modifier = Modifier.fillMaxWidth(layer.scale.coerceIn(0.08f, 0.9f))
                                    .graphicsLayer { alpha = layer.alpha.coerceIn(0f, 1f) }
                                    .clickable { player.pause(); editingImageOverlay = overlayIndex },
                                contentScale = ContentScale.Fit)
                        }
                    }
                }
                project.videoOverlays.forEachIndexed { overlayIndex, layer ->
                    val overlayPlayer = videoOverlayPlayers.getOrNull(overlayIndex)
                    if (overlayPlayer != null) key(layer.uri) {
                        Box(
                            Modifier.fillMaxSize().pointerInput(overlayIndex) {
                                detectTransformGestures { _, pan, zoomChange, _ ->
                                    val currentProject = latestProject.value
                                    val currentLayer = currentProject.videoOverlays.getOrNull(overlayIndex)
                                        ?: return@detectTransformGestures
                                    val nextX = (currentLayer.x + pan.x / size.width.coerceAtLeast(1) * 2f)
                                        .coerceIn(-1f, 1f)
                                    val nextY = (currentLayer.y + pan.y / size.height.coerceAtLeast(1) * 2f)
                                        .coerceIn(-1f, 1f)
                                    val nextScale = (currentLayer.scale * zoomChange).coerceIn(0.08f, 0.9f)
                                    change(currentProject.copy(videoOverlays = currentProject.videoOverlays.mapIndexed { i, item ->
                                        if (i == overlayIndex) item.copy(x = nextX, y = nextY, scale = nextScale) else item
                                    }))
                                }
                            },
                            contentAlignment = BiasAlignment(
                                layer.x.coerceIn(-1f, 1f), layer.y.coerceIn(-1f, 1f)
                            )
                        ) {
                            AndroidView(
                                factory = { viewContext ->
                                    PlayerView(viewContext).apply {
                                        setPlayer(overlayPlayer)
                                        useController = false
                                        resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                                        setKeepContentOnPlayerReset(true)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(layer.scale.coerceIn(0.08f, 0.9f))
                                    .aspectRatio(16f / 9f)
                                    .graphicsLayer {
                                        alpha = layer.alpha.coerceIn(0f, 1f)
                                        rotationZ = layer.rotation
                                        scaleX = if (layer.flipHorizontal) -1f else 1f
                                        scaleY = if (layer.flipVertical) -1f else 1f
                                    }
                                    .clickable { player.pause(); editingVideoOverlay = overlayIndex }
                            )
                        }
                    }
                }
                if (pose.light < 1f) Box(Modifier.fillMaxSize()
                    .background(Color(0xFF000000 or pose.color.toLong()).copy(alpha = 1 - pose.light)))
                val textSize = with(LocalDensity.current) { (maxWidth * 0.07f).toSp() }
                val w = constraints.maxWidth.toFloat()
                val h = constraints.maxHeight.toFloat()
                project.texts.forEachIndexed { i, t ->
                    if (position >= t.startMs && position < t.endMs) key(i) {
                        PreviewText(t, w, h, textSize, onGrab = { player.pause() }) { replaceText(i, it) }
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${time(position)} / ${time(total)}", Modifier.weight(1f), fontSize = 12.sp)
            TextButton({
                if (playing) player.pause() else {
                    if (player.playbackState == Player.STATE_ENDED) seek(0)
                    player.play()
                }
            }) { Text(if (playing) "❚❚" else "▶", fontSize = 22.sp) }
            Row(Modifier.weight(1f), Arrangement.End) {
                TextButton({ player.pause(); redo = redo + listOf(clips); save(undo.last()); undo = undo.dropLast(1) },
                    enabled = undo.isNotEmpty()) { Text("↶", fontSize = 22.sp) }
                TextButton({ player.pause(); undo = undo + listOf(clips); save(redo.last()); redo = redo.dropLast(1) },
                    enabled = redo.isNotEmpty()) { Text("↷", fontSize = 22.sp) }
            }
        }

        val scroll = rememberScrollState()
        val dragged by scroll.interactionSource.collectIsDraggedAsState()
        val pxPerMs = LocalDensity.current.density * zoom / 1000f
        LaunchedEffect(dragged) { if (dragged) { userScroll = true; player.pause() } }
        LaunchedEffect(scroll.value, userScroll) { if (userScroll) seek((scroll.value / pxPerMs).toLong()) }
        LaunchedEffect(userScroll, dragged, scroll.isScrollInProgress) {
            if (userScroll && !dragged && !scroll.isScrollInProgress) { delay(100); userScroll = false }
        }
        LaunchedEffect(position, zoom, userScroll, scroll.maxValue) {
            if (!userScroll) scroll.scrollTo((position * pxPerMs).toInt())
        }
        val active = clips.locate(position).first
        fun width(ms: Long) = (ms / 1000f * zoom).dp
        BoxWithConstraints(Modifier.fillMaxWidth().height(160.dp)) {
            val half = maxWidth / 2
            Row(Modifier.horizontalScroll(scroll).padding(vertical = 8.dp)) {
                Spacer(Modifier.width(half))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.height(56.dp)) {
                        clips.forEachIndexed { i, c ->
                            ClipStrip(c, width(c.lengthMs), i == active,
                                onDragStart = { player.pause() },
                                onDrop = { deltaPx ->
                                    val originCenter = clips.startOf(i) * pxPerMs + c.lengthMs * pxPerMs / 2f
                                    val targetCenter = (originCenter + deltaPx).coerceIn(0f, total * pxPerMs)
                                    val target = clips.indices.minByOrNull { index ->
                                        val center = clips.startOf(index) * pxPerMs + clips[index].lengthMs * pxPerMs / 2f
                                        kotlin.math.abs(center - targetCenter)
                                    } ?: i
                                    if (target != i) edit(clips.move(i, target))
                                })
                        }
                    }
                    if (project.music == null) {
                        Track("+ Musik latar", width(total)) { player.pause(); musicPicker.launch(arrayOf("audio/*")) }
                    } else {
                        Track("♪ Musik latar (ketuk untuk hapus)", width(total)) {
                            player.pause(); change(project.copy(music = null))
                        }
                    }
                    project.audioTracks.forEachIndexed { index, track ->
                        Track("♫ Audio ${index + 1} · ${(track.volume * 100).toInt()}% (ketuk untuk atur)", width(total)) {
                            player.pause(); editingAudioTrack = index
                        }
                    }
                    Track("+ Tambahkan track audio", width(total)) { player.pause(); audioTrackPicker.launch(arrayOf("audio/*")) }
                    project.imageOverlays.forEachIndexed { index, layer ->
                        Track("▧ Overlay foto ${index + 1} · ${(layer.scale * 100).toInt()}% (ketuk untuk atur)", width(total)) {
                            player.pause(); editingImageOverlay = index
                        }
                    }
                    Track("+ Tambahkan overlay foto", width(total)) { player.pause(); imageOverlayPicker.launch(arrayOf("image/*")) }
                    project.videoOverlays.forEachIndexed { index, layer ->
                        Track("▶ Video PiP ${index + 1} · ${(layer.scale * 100).toInt()}% (ketuk untuk atur)", width(total)) {
                            player.pause(); editingVideoOverlay = index
                        }
                    }
                    Track("+ Tambahkan video overlay / PiP", width(total)) { player.pause(); videoOverlayPicker.launch(arrayOf("video/*")) }
                    if (project.texts.isEmpty()) Track("+ Tambahkan teks", width(total)) { addingText = true }
                    Column(Modifier.width(width(maxOf(total, project.texts.maxOfOrNull { it.endMs } ?: 0L))).heightIn(max = 80.dp)
                        .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        project.texts.forEachIndexed { i, t ->
                            key(i) {
                                TextBlock(t, total, pxPerMs, zoom,
                                    onClick = { player.pause(); removingText = t },
                                    onGrab = { player.pause() }) { replaceText(i, it) }
                            }
                        }
                    }
                }
                Spacer(Modifier.width(half))
            }
            Box(Modifier.align(Alignment.Center).width(2.dp).fillMaxHeight().background(Color.White))
            Button({ picker.launch(arrayOf("video/*")) },
                Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 8.dp).size(48.dp),
                shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(0.dp)) { Text("+", fontSize = 24.sp) }
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
            val some = clips.isNotEmpty()
            Tool("✂", "Split", some) { edit(clips.split(position)) }
            Tool("T", "Teks", some) { player.pause(); addingText = true }
            Tool("♪", "Audio", some) { player.pause(); musicPicker.launch(arrayOf("audio/*")) }
            Tool("▧", "Overlay", some) { player.pause(); imageOverlayPicker.launch(arrayOf("image/*")) }
            Tool("⇥", "Mulai", some) {
                val start = clips.startOf(active)
                edit(clips.trimStart(position)); position = start
            }
            Tool("⇤", "Akhiri", some) { edit(clips.trimEnd(position)) }
            clips.getOrNull(active)?.let { c ->
                fun replace(new: Clip) = edit(clips.mapIndexed { i, old -> if (i == active) new else old })
                val speeds = listOf(0.5f, 1f, 1.5f, 2f, 4f)
                val volumes = listOf(1f, 0.5f, 0f)
                Tool("»", "${c.speed}x", true) { replace(c.copy(speed = speeds[(speeds.indexOf(c.speed) + 1) % speeds.size])) }
                Tool("🔊", "${(c.volume * 100).toInt()}%", true) {
                    replace(c.copy(volume = volumes[(volumes.indexOf(c.volume) + 1) % volumes.size]))
                }
            }
            Tool("◇", "Transisi", clips.size > 1) { player.pause(); choosingTransition = true }
            Tool("⧉", "Duplikat", some) { edit(clips.take(active + 1) + clips.drop(active)) }
            Tool("🗑", "Hapus", clips.size > 1) { edit(clips.filterIndexed { i, _ -> i != active }) }
            Tool("＋", "Zoom", true) { zoom = (zoom * 1.5f).coerceAtMost(300f) }
            Tool("－", "Zoom", true) { zoom = (zoom / 1.5f).coerceAtLeast(8f) }
        }
    }

    if (editingImageOverlay in project.imageOverlays.indices) {
        val index = editingImageOverlay
        val layer = project.imageOverlays[index]
        var x by remember(index, layer.x) { mutableFloatStateOf(layer.x) }
        var y by remember(index, layer.y) { mutableFloatStateOf(layer.y) }
        var scale by remember(index, layer.scale) { mutableFloatStateOf(layer.scale) }
        var alpha by remember(index, layer.alpha) { mutableFloatStateOf(layer.alpha) }
        AlertDialog(
            onDismissRequest = { editingImageOverlay = -1 },
            title = { Text("Atur overlay foto ${index + 1}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Posisi horizontal")
                    Slider(x, { x = it }, valueRange = -1f..1f)
                    Text("Posisi vertikal")
                    Slider(y, { y = it }, valueRange = -1f..1f)
                    Text("Ukuran · ${(scale * 100).toInt()}%")
                    Slider(scale, { scale = it }, valueRange = 0.08f..0.9f)
                    Text("Transparansi · ${(alpha * 100).toInt()}%")
                    Slider(alpha, { alpha = it }, valueRange = 0f..1f)
                }
            },
            confirmButton = {
                TextButton({
                    change(project.copy(imageOverlays = project.imageOverlays.mapIndexed { i, old ->
                        if (i == index) old.copy(x = x, y = y, scale = scale, alpha = alpha) else old
                    }))
                    editingImageOverlay = -1
                }) { Text("Simpan") }
            },
            dismissButton = {
                Row {
                    TextButton({
                        change(project.copy(imageOverlays = project.imageOverlays.filterIndexed { i, _ -> i != index }))
                        editingImageOverlay = -1
                    }) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
                    TextButton({ editingImageOverlay = -1 }) { Text("Batal") }
                }
            }
        )
    }

    if (editingVideoOverlay in project.videoOverlays.indices) {
        val index = editingVideoOverlay
        val layer = project.videoOverlays[index]
        var x by remember(index, layer.x) { mutableFloatStateOf(layer.x) }
        var y by remember(index, layer.y) { mutableFloatStateOf(layer.y) }
        var scale by remember(index, layer.scale) { mutableFloatStateOf(layer.scale) }
        var rotation by remember(index, layer.rotation) { mutableFloatStateOf(layer.rotation) }
        var alpha by remember(index, layer.alpha) { mutableFloatStateOf(layer.alpha) }
        var flipHorizontal by remember(index, layer.flipHorizontal) { mutableStateOf(layer.flipHorizontal) }
        var flipVertical by remember(index, layer.flipVertical) { mutableStateOf(layer.flipVertical) }
        val sourceDuration = remember(index, layer.uri) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(context, Uri.parse(layer.uri))
                val value = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                retriever.release()
                value
            }.getOrDefault(0L).coerceAtLeast(0L)
        }
        var trimStart by remember(index, layer.sourceStartMs) { mutableFloatStateOf(layer.sourceStartMs.toFloat()) }
        var trimEnd by remember(index, layer.sourceEndMs, sourceDuration) {
            mutableFloatStateOf((if (layer.sourceEndMs > 0) layer.sourceEndMs else sourceDuration).toFloat())
        }
        AlertDialog(
            onDismissRequest = { editingVideoOverlay = -1 },
            title = { Text("Atur video PiP ${index + 1}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Posisi horizontal")
                    Slider(x, { x = it }, valueRange = -1f..1f)
                    Text("Posisi vertikal")
                    Slider(y, { y = it }, valueRange = -1f..1f)
                    Text("Ukuran · ${(scale * 100).toInt()}%")
                    Slider(scale, { scale = it }, valueRange = 0.08f..0.9f)
                    Text("Rotasi · ${rotation.toInt()}°")
                    Slider(rotation, { rotation = it }, valueRange = -180f..180f)
                    Text("Transparansi · ${(alpha * 100).toInt()}%")
                    Slider(alpha, { alpha = it }, valueRange = 0f..1f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Balik horizontal", Modifier.weight(1f))
                        Switch(checked = flipHorizontal, onCheckedChange = { flipHorizontal = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Balik vertikal", Modifier.weight(1f))
                        Switch(checked = flipVertical, onCheckedChange = { flipVertical = it })
                    }
                    if (sourceDuration > 0L) {
                        Text("Potong awal sumber: ${time(trimStart.toLong())}")
                        Slider(value = trimStart.coerceIn(0f, (sourceDuration - 1).coerceAtLeast(0L).toFloat()),
                            onValueChange = { trimStart = it; if (trimEnd <= it) trimEnd = (it + 1).coerceAtMost(sourceDuration.toFloat()) },
                            valueRange = 0f..(sourceDuration - 1).coerceAtLeast(0L).toFloat())
                        Text("Potong akhir sumber: ${time(trimEnd.toLong())}")
                        Slider(value = trimEnd.coerceIn((trimStart + 1).coerceAtMost(sourceDuration.toFloat()), sourceDuration.toFloat()),
                            onValueChange = { trimEnd = it; if (trimStart >= it) trimStart = (it - 1).coerceAtLeast(0f) },
                            valueRange = (trimStart + 1).coerceAtMost(sourceDuration.toFloat())..sourceDuration.toFloat())
                    } else {
                        Text("Durasi sumber tidak dapat dibaca; pemotongan tidak tersedia.", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Trim diterapkan saat ekspor. Video tetap dimulai dari awal timeline.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton({
                    change(project.copy(videoOverlays = project.videoOverlays.mapIndexed { i, old ->
                        if (i == index) old.copy(x = x, y = y, scale = scale, rotation = rotation, alpha = alpha,
                            flipHorizontal = flipHorizontal, flipVertical = flipVertical,
                            sourceStartMs = trimStart.toLong(),
                            sourceEndMs = if (sourceDuration > 0L) trimEnd.toLong() else -1L) else old
                    }))
                    editingVideoOverlay = -1
                }) { Text("Simpan") }
            },
            dismissButton = {
                Row {
                    TextButton({
                        change(project.copy(videoOverlays = project.videoOverlays.filterIndexed { i, _ -> i != index }))
                        editingVideoOverlay = -1
                    }) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
                    TextButton({ editingVideoOverlay = -1 }) { Text("Batal") }
                }
            }
        )
    }

    if (editingAudioTrack in project.audioTracks.indices) {
        val index = editingAudioTrack
        val track = project.audioTracks[index]
        var volume by remember(index, track.volume) { mutableFloatStateOf(track.volume) }
        AlertDialog(
            onDismissRequest = { editingAudioTrack = -1 },
            title = { Text("Audio ${index + 1}") },
            text = {
                Column {
                    Text("Volume ${(volume * 100).toInt()}%")
                    Slider(value = volume, onValueChange = { volume = it }, valueRange = 0f..2f)
                    Text("0% = senyap · 100% = normal · 200% = diperkuat")
                }
            },
            confirmButton = {
                TextButton({
                    change(project.copy(audioTracks = project.audioTracks.mapIndexed { i, old ->
                        if (i == index) old.copy(volume = volume) else old
                    }))
                    editingAudioTrack = -1
                }) { Text("Simpan") }
            },
            dismissButton = {
                Row {
                    TextButton({
                        change(project.copy(audioTracks = project.audioTracks.filterIndexed { i, _ -> i != index }))
                        editingAudioTrack = -1
                    }) { Text("Hapus") }
                    TextButton({ editingAudioTrack = -1 }) { Text("Batal") }
                }
            }
        )
    }

    if (addingText) {
        var input by remember { mutableStateOf("") }
        var place by remember { mutableIntStateOf(2) }
        var font by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { addingText = false },
            title = { Text("Tambah teks") },
            text = {
                Column {
                    OutlinedTextField(input, { input = it })
                    Row {
                        listOf("Atas", "Tengah", "Bawah").forEachIndexed { i, label ->
                            TextButton({ place = i }) { Text(if (place == i) "● $label" else label) }
                        }
                    }
                    FontPicker(font, input) { font = it }
                }
            },
            confirmButton = {
                TextButton({
                    change(project.copy(texts = project.texts + TextLayer(input.trim(), position, position + 3000, y = 0.7f * (1 - place), font = font)))
                    addingText = false
                }, enabled = input.isNotBlank()) { Text("Tambah") }
            },
            dismissButton = { TextButton({ addingText = false }) { Text("Batal") } })
    }
    if (choosingTransition && clips.size > 1) {
        // Sambungan antar klip yang paling dekat dengan garis putih
        val joint = (1 until clips.size).minBy { kotlin.math.abs(clips.startOf(it) - position) }
        fun apply(new: List<Clip>) {
            edit(new); choosingTransition = false
            // Putar mulai sedikit sebelum sambungan agar langsung terlihat
            position = (new.startOf(joint) - 700).coerceAtLeast(0)
        }
        var all by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { choosingTransition = false },
            title = { Text("Transisi klip $joint → ${joint + 1}") },
            text = {
                Column {
                    Row(Modifier.clickable { all = !all }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(all, { all = it })
                        Text("Terapkan ke semua sambungan")
                    }
                    LazyColumn(Modifier.height(320.dp)) {
                        items(Transition.entries) { t ->
                            Text((if (clips[joint].transition == t) "● " else "") + t.label,
                                Modifier.fillMaxWidth().clickable {
                                    apply(clips.mapIndexed { i, c ->
                                        if (i == joint || (all && i > 0)) c.copy(transition = t) else c
                                    })
                                }.padding(vertical = 12.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton({ choosingTransition = false }) { Text("Tutup") } })
    }
    removingText?.let { t ->
        var input by remember(t) { mutableStateOf(t.text) }
        var font by remember(t) { mutableStateOf(t.font) }
        AlertDialog(onDismissRequest = { removingText = null },
            title = { Text("Ubah teks") },
            text = {
                Column {
                    OutlinedTextField(input, { input = it })
                    FontPicker(font, input) { font = it }
                }
            },
            confirmButton = {
                TextButton({
                    change(project.copy(texts = project.texts.map {
                        if (it == t) t.copy(text = input.trim(), font = font) else it
                    }))
                    removingText = null
                }, enabled = input.isNotBlank()) { Text("Simpan") }
            },
            dismissButton = {
                Row {
                    TextButton({ change(project.copy(texts = project.texts - t)); removingText = null }) { Text("Hapus") }
                    TextButton({ removingText = null }) { Text("Batal") }
                }
            })
    }
    exporting?.let { e ->
        AlertDialog(onDismissRequest = {},
            title = { Text("Mengekspor video") },
            text = { Text("$progress% — jangan tutup aplikasi") },
            confirmButton = { TextButton({ e.cancel(); exporting = null }) { Text("Batalkan") } })
    }
}

private val Accent = Color(0xFFFFD60A)
private val Panel = Color(0xFF0C0D0F)

/** Teks di pratinjau; bisa digeser ke mana saja. */
@Composable
private fun BoxScope.PreviewText(layer: TextLayer, width: Float, height: Float, size: TextUnit,
    onGrab: () -> Unit, onMove: (TextLayer) -> Unit) {
    var draft by remember(layer) { mutableStateOf(layer) }
    val grab by rememberUpdatedState(onGrab)
    val move by rememberUpdatedState(onMove)
    Text(draft.text, Modifier.align(Alignment.Center)
        .offset { IntOffset((draft.x * width / 2).toInt(), (-draft.y * height / 2).toInt()) }
        .pointerInput(layer, width, height) {
            detectDragGestures(onDragStart = { grab() }, onDragEnd = { move(draft) },
                onDragCancel = { draft = layer }) { change, amount ->
                change.consume()
                draft = draft.copy(x = (draft.x + amount.x * 2 / width).coerceIn(-1f, 1f),
                    y = (draft.y - amount.y * 2 / height).coerceIn(-1f, 1f))
            }
        }, color = Color.White, fontSize = size, textAlign = TextAlign.Center,
        fontFamily = fontFamily(draft.font))
}

/** Blok teks di timeline: geser tengahnya untuk pindah waktu, tarik ujungnya untuk ubah durasi. */
@Composable
private fun TextBlock(layer: TextLayer, total: Long, pxPerMs: Float, zoom: Float,
    onClick: () -> Unit, onGrab: () -> Unit, onChange: (TextLayer) -> Unit) {
    var draft by remember(layer) { mutableStateOf(layer) }
    val grab by rememberUpdatedState(onGrab)
    val commit by rememberUpdatedState(onChange)
    val limit = maxOf(total, layer.endMs)

    // edge: -1 ujung kiri, 0 seluruh blok, 1 ujung kanan
    fun Modifier.drag(edge: Int) = pointerInput(layer, pxPerMs, limit, edge) {
        var moved = 0f
        detectHorizontalDragGestures(onDragStart = { moved = 0f; grab() }, onDragEnd = { commit(draft) },
            onDragCancel = { draft = layer }) { change, amount ->
            change.consume()
            moved += amount
            val delta = (moved / pxPerMs).toLong()
            draft = when (edge) {
                -1 -> layer.copy(startMs = (layer.startMs + delta).coerceIn(0, maxOf(0, layer.endMs - 500)))
                1 -> layer.copy(endMs = (layer.endMs + delta).coerceIn(minOf(limit, layer.startMs + 500), limit))
                else -> {
                    val shift = delta.coerceIn(-layer.startMs, limit - layer.endMs)
                    layer.copy(startMs = layer.startMs + shift, endMs = layer.endMs + shift)
                }
            }
        }
    }

    Box(Modifier.offset(x = (draft.startMs / 1000f * zoom).dp)
        .width(((draft.endMs - draft.startMs) / 1000f * zoom).dp).height(36.dp)
        .clip(RoundedCornerShape(8.dp)).background(Color(0xFFA855F7)).drag(0).clickable(onClick = onClick)) {
        Text(draft.text, Modifier.align(Alignment.CenterStart).padding(horizontal = 18.dp), fontSize = 12.sp, maxLines = 1)
        Box(Modifier.align(Alignment.CenterStart).width(14.dp).fillMaxHeight().background(Accent).drag(-1))
        Box(Modifier.align(Alignment.CenterEnd).width(14.dp).fillMaxHeight().background(Accent).drag(1))
    }
}

@Composable
private fun Tool(icon: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(72.dp).clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        val color = if (enabled) Color.White else Color.Gray
        Text(icon, fontSize = 22.sp, color = color)
        Text(label, fontSize = 12.sp, color = color)
    }
}

@Composable
private fun Track(label: String, width: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Box(Modifier.width(width.coerceAtLeast(240.dp)).height(32.dp).padding(vertical = 2.dp).clip(RoundedCornerShape(8.dp))
        .background(if ("♪" in label) Color(0xFFEF4650) else Color(0xFF232529)).clickable(onClick = onClick),
        contentAlignment = Alignment.CenterStart) {
        Text(label, Modifier.padding(horizontal = 8.dp), fontSize = 12.sp, color = if ("♪" in label) Color.White else Color.Gray)
    }
}

@Composable
private fun ClipStrip(
    clip: Clip,
    width: androidx.compose.ui.unit.Dp,
    active: Boolean,
    onDragStart: () -> Unit,
    onDrop: (Float) -> Unit
) {
    val context = LocalContext.current
    var dragOffset by remember(clip) { mutableFloatStateOf(0f) }
    val count = (width.value / 56).toInt().coerceIn(1, 20)
    val frames by produceState(emptyList<Bitmap?>(), clip, count) {
        value = withContext(Dispatchers.IO) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, Uri.parse(clip.uri))
                List(count) { i ->
                    val at = clip.startMs + clip.lengthMs * i / count
                    r.getScaledFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 112, 112)
                }
            } catch (e: Exception) { emptyList() } finally { r.release() }
        }
    }
    Row(Modifier.width(width).fillMaxHeight()
        .graphicsLayer { translationX = dragOffset; scaleY = if (dragOffset != 0f) 1.06f else 1f }
        .pointerInput(clip) {
            detectDragGestures(
                onDragStart = { dragOffset = 0f; onDragStart() },
                onDragEnd = {
                    val delta = dragOffset
                    dragOffset = 0f
                    if (kotlin.math.abs(delta) > 12f) onDrop(delta)
                },
                onDragCancel = { dragOffset = 0f }
            ) { change, amount ->
                change.consume()
                dragOffset += amount.x
            }
        }
        .background(Color(0xFF2C2C2E))
        .border(if (active) 2.dp else 1.dp, if (active) Color.White else Color.Black)) {
        frames.forEach { f ->
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (f != null) Image(f.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}

private fun time(ms: Long) = String.format(Locale.US, "%02d:%04.1f", ms / 60000, ms % 60000 / 1000f)
