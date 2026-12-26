package com.barsil.studio.media

import android.content.ContentValues
import android.graphics.BitmapFactory
import android.content.Context
import android.graphics.Matrix
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SpeedChangingAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.barsil.studio.project.Clip
import com.barsil.studio.project.Pose
import com.barsil.studio.project.Transition
import com.barsil.studio.project.poseAt
import com.barsil.studio.project.Project
import com.barsil.studio.project.TextLayer
import com.barsil.studio.project.VideoLayer
import java.io.File
import kotlin.concurrent.thread

/** Ekspor MP4 (H.264 + AAC) ke Movies/BarsilStudio. Panggil dari main thread. */
class VideoExport(
    private val context: Context,
    private val clips: List<Clip>,
    private val project: Project,
    private val onDone: (String) -> Unit
) {
    private val output = File(context.cacheDir, "ekspor-${System.currentTimeMillis()}.mp4")
    private var cancelled = false

    private val transformer = Transformer.Builder(context)
        .setVideoMimeType(MimeTypes.VIDEO_H264)
        .setAudioMimeType(MimeTypes.AUDIO_AAC)
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) = publish()
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                output.delete()
                onDone("Ekspor gagal: ${exportException.errorCodeName}")
            }
        })
        .build()

    fun start() {
        // Sisi pendek maksimal 1080, ukuran harus genap
        val w = project.width.takeIf { it > 0 } ?: 1080
        val h = project.height.takeIf { it > 0 } ?: 1920
        val scale = minOf(1f, 1080f / minOf(w, h))
        val outWidth = (w * scale).toInt() / 2 * 2
        val frame = Presentation.createForWidthAndHeight(
            outWidth, (h * scale).toInt() / 2 * 2, Presentation.LAYOUT_SCALE_TO_FIT)
        var clipStart = 0L
        // Foto overlay dirender di atas setiap klip; bitmap dibaca sekali untuk seluruh proses ekspor.
        val imageOverlays = project.imageOverlays.mapNotNull { layer ->
            runCatching {
                context.contentResolver.openInputStream(android.net.Uri.parse(layer.uri))?.use { BitmapFactory.decodeStream(it) }
                    ?.let { bitmap ->
                        BitmapOverlay.createStaticBitmapOverlay(bitmap, OverlaySettings.Builder()
                            .setOverlayFrameAnchor(0f, 0f)
                            .setBackgroundFrameAnchor(layer.x.coerceIn(-1f, 1f), layer.y.coerceIn(-1f, 1f))
                            .setScale(layer.scale.coerceIn(0.08f, 0.9f), layer.scale.coerceIn(0.08f, 0.9f))
                            .setAlphaScale(layer.alpha.coerceIn(0f, 1f))
                            .build())
                    }
            }.getOrNull()
        }

        val items = clips.mapIndexed { index, c ->
            val media = MediaItem.Builder().setUri(c.uri).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(c.startMs).setEndPositionMs(c.endMs).build()
            ).build()
            val audio = mutableListOf<AudioProcessor>()
            if (c.volume != 1f) audio += ChannelMixingAudioProcessor().apply {
                for (n in 1..8) putChannelMixingMatrix(ChannelMixingMatrix.create(n, n).scaleBy(c.volume))
            }
            if (c.speed != 1f) audio += SpeedChangingAudioProcessor(object : SpeedProvider {
                override fun getSpeed(timeUs: Long) = c.speed
                override fun getNextSpeedChangeTimeUs(timeUs: Long) = C.TIME_UNSET
            })
            val video = mutableListOf<Effect>(frame)
            val start = clipStart
            val end = start + c.lengthMs
            clipStart = end
            val next = clips.getOrNull(index + 1)?.transition ?: Transition.NONE
            if ((index > 0 && c.transition != Transition.NONE) || next != Transition.NONE) {
                val aspect = outWidth.toFloat() / ((h * scale).toInt() / 2 * 2)
                video += motion(index, c.speed, aspect)
                video += fade(index, c.speed)
            }
            val textOverlays: List<TextureOverlay> = project.texts
                .filter { it.startMs < end && it.endMs > start }
                .map { overlay(it, start, c.speed, outWidth) }
            val overlays: List<TextureOverlay> = textOverlays + imageOverlays
            if (overlays.isNotEmpty()) video += OverlayEffect(overlays)
            if (c.speed != 1f) video += SpeedChangeEffect(c.speed)
            EditedMediaItem.Builder(media).setEffects(Effects(audio, video)).build()
        }
        val sequences = mutableListOf(EditedMediaItemSequence.Builder(items).build())
        // Setiap video PiP menjadi sequence video terpisah yang ditumpuk di atas sequence utama.
        // Overlay dimulai dari awal timeline dan berjalan sampai durasi sumbernya habis.
        project.videoOverlays.forEach { layer ->
            val overlayMedia = MediaItem.Builder().setUri(layer.uri).apply {
                if (layer.sourceEndMs > layer.sourceStartMs) {
                    setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(layer.sourceStartMs)
                        .setEndPositionMs(layer.sourceEndMs).build())
                }
            }.build()
            val overlayItem = EditedMediaItem.Builder(overlayMedia)
                .setRemoveAudio(true)
                .setEffects(Effects(emptyList(), listOf(
                    Presentation.createForWidthAndHeight(
                        (outWidth * layer.scale.coerceIn(0.08f, 0.9f)).toInt().coerceAtLeast(2) / 2 * 2,
                        (((h * scale).toInt() / 2 * 2) * layer.scale.coerceIn(0.08f, 0.9f)).toInt().coerceAtLeast(2) / 2 * 2,
                        Presentation.LAYOUT_SCALE_TO_FIT
                    ),
                    RgbMatrix { _, _ ->
                        floatArrayOf(
                            1f, 0f, 0f, 0f,
                            0f, 1f, 0f, 0f,
                            0f, 0f, 1f, 0f,
                            0f, 0f, 0f, layer.alpha.coerceIn(0f, 1f)
                        )
                    },
                    MatrixTransformation { _ ->
                        Matrix().apply {
                            postScale(if (layer.flipHorizontal) -1f else 1f,
                                if (layer.flipVertical) -1f else 1f)
                            postRotate(layer.rotation)
                            postTranslate(2f * layer.x.coerceIn(-1f, 1f), -2f * layer.y.coerceIn(-1f, 1f))
                        }
                    }
                )))
                .build()
            sequences += EditedMediaItemSequence(listOf(overlayItem))
        }
        project.music?.let { uri ->
            val music = EditedMediaItem.Builder(MediaItem.fromUri(uri)).setRemoveVideo(true).build()
            sequences += EditedMediaItemSequence(listOf(music), /* isLooping= */ true)
        }
        project.audioTracks.forEach { track ->
            val processors = mutableListOf<AudioProcessor>()
            if (track.volume != 1f) processors += ChannelMixingAudioProcessor().apply {
                for (channels in 1..8) putChannelMixingMatrix(
                    ChannelMixingMatrix.create(channels, channels).scaleBy(track.volume.coerceIn(0f, 2f))
                )
            }
            val audio = EditedMediaItem.Builder(MediaItem.fromUri(track.uri))
                .setRemoveVideo(true)
                .setEffects(Effects(processors, emptyList()))
                .build()
            sequences += EditedMediaItemSequence(listOf(audio), /* isLooping= */ true)
        }
        val composition = Composition.Builder(sequences)
            .experimentalSetForceAudioTrack(true)
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()
        transformer.start(composition, output.absolutePath)
    }

    /** Mengubah waktu frame menjadi pose transisi, dihitung dari frame pertama klip. */
    private fun poses(index: Int, speed: Float): (Long) -> Pose {
        var firstUs = C.TIME_UNSET
        return { timeUs ->
            if (firstUs == C.TIME_UNSET) firstUs = timeUs
            clips.poseAt(index, ((timeUs - firstUs) / 1000 / speed).toLong())
        }
    }

    private fun motion(index: Int, speed: Float, aspect: Float): MatrixTransformation {
        val pose = poses(index, speed)
        return MatrixTransformation { timeUs ->
            val p = pose(timeUs)
            Matrix().apply {
                // Koordinat -1..1 dengan sumbu y ke atas
                postScale(p.sx.coerceAtLeast(0.02f) * aspect, p.sy.coerceAtLeast(0.02f))
                postRotate(-p.rotation)
                postScale(1f / aspect, 1f)
                postTranslate(2 * p.dx, -2 * p.dy)
            }
        }
    }

    private fun fade(index: Int, speed: Float): RgbMatrix {
        val pose = poses(index, speed)
        return RgbMatrix { timeUs, _ ->
            val p = pose(timeUs)
            val rest = 1 - p.light
            // Matriks 4x4 (column-major): kalikan terang, lalu tambahkan warna transisi
            floatArrayOf(
                p.light, 0f, 0f, 0f,
                0f, p.light, 0f, 0f,
                0f, 0f, p.light, 0f,
                rest * (p.color shr 16 and 255) / 255f, rest * (p.color shr 8 and 255) / 255f,
                rest * (p.color and 255) / 255f, 1f)
        }
    }

    private fun overlay(layer: TextLayer, clipStartMs: Long, speed: Float, width: Int) = object : TextOverlay() {
        private val content = SpannableString(layer.text).apply {
            setSpan(AbsoluteSizeSpan((width * 0.07f).toInt()), 0, length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            setSpan(TypefaceSpan(typeface(context, layer.font)), 0, length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(android.graphics.Color.WHITE), 0, length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
        }
        private var firstUs = C.TIME_UNSET

        override fun getText(presentationTimeUs: Long) = content

        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
            // Waktu dihitung dari frame pertama klip, lalu disesuaikan dengan kecepatan
            if (firstUs == C.TIME_UNSET) firstUs = presentationTimeUs
            val at = clipStartMs + ((presentationTimeUs - firstUs) / 1000 / speed).toLong()
            return OverlaySettings.Builder()
                .setBackgroundFrameAnchor(layer.x, layer.y)
                .setAlphaScale(if (at >= layer.startMs && at < layer.endMs) 1f else 0f)
                .build()
        }
    }

    fun progress(): Int {
        val holder = ProgressHolder()
        return if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) holder.progress else 0
    }

    fun cancel() {
        cancelled = true
        transformer.cancel()
        output.delete()
    }

    private fun publish() {
        thread {
            val ok = runCatching {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "${project.name}-${System.currentTimeMillis()}.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/BarsilStudio")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = requireNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
                try {
                    requireNotNull(resolver.openOutputStream(uri)).use { out -> output.inputStream().use { it.copyTo(out) } }
                    resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                } catch (e: Exception) {
                    resolver.delete(uri, null, null); throw e
                }
            }.isSuccess
            output.delete()
            Handler(Looper.getMainLooper()).post {
                if (!cancelled) onDone(if (ok) "Tersimpan di Movies/BarsilStudio" else "Gagal menyimpan ke galeri")
            }
        }
    }
}
