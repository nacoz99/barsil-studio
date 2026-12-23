package com.barsil.studio.media

import android.content.ContentValues
import android.content.Context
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
import androidx.media3.effect.Presentation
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
import com.barsil.studio.project.Project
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
        val frame = Presentation.createForWidthAndHeight(
            (w * scale).toInt() / 2 * 2, (h * scale).toInt() / 2 * 2, Presentation.LAYOUT_SCALE_TO_FIT)

        val items = clips.map { c ->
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
            val video: List<Effect> = if (c.speed != 1f) listOf(frame, SpeedChangeEffect(c.speed)) else listOf(frame)
            EditedMediaItem.Builder(media).setEffects(Effects(audio, video)).build()
        }
        val composition = Composition.Builder(listOf(EditedMediaItemSequence.Builder(items).build()))
            .experimentalSetForceAudioTrack(true)
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()
        transformer.start(composition, output.absolutePath)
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
