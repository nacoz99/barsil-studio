package com.barsil.studio.project

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Audio tambahan yang berjalan bersamaan dengan video utama. */
data class AudioLayer(val uri: String, val volume: Float = 1f)

/** Gambar overlay yang ditampilkan di atas video utama. Koordinat x/y -1..1. */
data class ImageLayer(
    val uri: String,
    val x: Float = 0f,
    val y: Float = 0f,
    val scale: Float = 0.35f,
    val alpha: Float = 1f
)

/** Video PiP yang ditumpuk di atas video utama. Posisi x/y -1..1, skala relatif. */
data class VideoLayer(
    val uri: String,
    val x: Float = 0.55f,
    val y: Float = -0.55f,
    val scale: Float = 0.32f,
    val alpha: Float = 1f,
    val sourceStartMs: Long = 0L,
    val sourceEndMs: Long = -1L,
    val rotation: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false
)

/** Teks di atas video. x/y = titik tengah, -1..1 (x ke kanan, y ke atas). */
data class TextLayer(val text: String, val startMs: Long, val endMs: Long, val x: Float = 0f, val y: Float = -0.7f,
    val font: String = "")

data class Project(
    val id: String, val name: String, val uri: String, val isVideo: Boolean,
    val width: Int, val height: Int, val editedAt: Long,
    val clips: List<Clip> = emptyList(),
    val texts: List<TextLayer> = emptyList(),
    val music: String? = null,
    val audioTracks: List<AudioLayer> = emptyList(),
    val imageOverlays: List<ImageLayer> = emptyList(),
    val videoOverlays: List<VideoLayer> = emptyList()
) {
    val resolution get() = if (width > 0 && height > 0) "${width}×$height" else "Resolusi tidak diketahui"
}

class ProjectStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "projects.json"))

    private fun readClips(a: JSONArray?): List<Clip> = List(a?.length() ?: 0) { i ->
        a!!.getJSONObject(i).run { Clip(getString("uri"), getLong("source"), getLong("start"), getLong("end"),
            optDouble("speed", 1.0).toFloat(), optDouble("volume", 1.0).toFloat(),
            Transition.entries.find { it.name == optString("transition") } ?: Transition.NONE) }
    }

    private fun readTexts(a: JSONArray?): List<TextLayer> = List(a?.length() ?: 0) { i ->
        a!!.getJSONObject(i).run { TextLayer(getString("text"), getLong("start"), getLong("end"),
            optDouble("x", 0.0).toFloat(), optDouble("y", 0.7 * (1 - optInt("pos", 2))).toFloat(), optString("font")) }
    }

    private fun readAudioTracks(a: JSONArray?): List<AudioLayer> = List(a?.length() ?: 0) { i ->
        a!!.getJSONObject(i).run { AudioLayer(getString("uri"), optDouble("volume", 1.0).toFloat()) }
    }

    private fun readImageOverlays(a: JSONArray?): List<ImageLayer> = List(a?.length() ?: 0) { i ->
        a!!.getJSONObject(i).run {
            ImageLayer(getString("uri"), optDouble("x", 0.0).toFloat(),
                optDouble("y", 0.0).toFloat(), optDouble("scale", 0.35).toFloat(),
                optDouble("alpha", 1.0).toFloat())
        }
    }

    private fun readVideoOverlays(a: JSONArray?): List<VideoLayer> = List(a?.length() ?: 0) { i ->
        a!!.getJSONObject(i).run {
            VideoLayer(getString("uri"), optDouble("x", 0.55).toFloat(),
                optDouble("y", -0.55).toFloat(), optDouble("scale", 0.32).toFloat(),
                optDouble("alpha", 1.0).toFloat(),
                optLong("sourceStartMs", 0L), optLong("sourceEndMs", -1L),
                optDouble("rotation", 0.0).toFloat(),
                optBoolean("flipHorizontal", false), optBoolean("flipVertical", false))
        }
    }

    fun load(): List<Project> {
        if (!file.baseFile.exists()) return emptyList()
        return runCatching {
            val a = JSONArray(String(file.readFully()))
            List(a.length()) { i ->
                a.getJSONObject(i).run {
                    Project(getString("id"), getString("name"), getString("uri"), getBoolean("video"),
                        getInt("w"), getInt("h"), getLong("editedAt"), readClips(optJSONArray("clips")),
                        readTexts(optJSONArray("texts")), optString("music").ifEmpty { null },
                        readAudioTracks(optJSONArray("audioTracks")), readImageOverlays(optJSONArray("imageOverlays")),
                        readVideoOverlays(optJSONArray("videoOverlays")))
                }
            }
        }.getOrElse {
            // Simpan salinan file rusak supaya tidak tertimpa
            file.baseFile.copyTo(File(file.baseFile.path + ".rusak"), overwrite = true)
            emptyList()
        }
    }

    fun save(projects: List<Project>) {
        val a = JSONArray()
        projects.forEach {
            val texts = JSONArray(it.texts.map { t -> JSONObject().put("text", t.text)
                .put("start", t.startMs).put("end", t.endMs).put("x", t.x.toDouble()).put("y", t.y.toDouble()).put("font", t.font) })
            val audioTracks = JSONArray(it.audioTracks.map { track -> JSONObject().put("uri", track.uri).put("volume", track.volume.toDouble()) })
            val imageOverlays = JSONArray(it.imageOverlays.map { layer -> JSONObject().put("uri", layer.uri)
                .put("x", layer.x.toDouble()).put("y", layer.y.toDouble())
                .put("scale", layer.scale.toDouble()).put("alpha", layer.alpha.toDouble()) })
            val videoOverlays = JSONArray(it.videoOverlays.map { layer -> JSONObject().put("uri", layer.uri)
                .put("x", layer.x.toDouble()).put("y", layer.y.toDouble())
                .put("scale", layer.scale.toDouble()).put("alpha", layer.alpha.toDouble())
                .put("sourceStartMs", layer.sourceStartMs).put("sourceEndMs", layer.sourceEndMs)
                .put("rotation", layer.rotation.toDouble())
                .put("flipHorizontal", layer.flipHorizontal).put("flipVertical", layer.flipVertical) })
            a.put(JSONObject().put("videoOverlays", videoOverlays).put("imageOverlays", imageOverlays).put("audioTracks", audioTracks).put("texts", texts).putOpt("music", it.music).put("id", it.id).put("name", it.name).put("uri", it.uri)
                .put("video", it.isVideo).put("w", it.width).put("h", it.height).put("editedAt", it.editedAt)
                .put("clips", JSONArray(it.clips.map { c -> JSONObject().put("uri", c.uri)
                    .put("source", c.sourceMs).put("start", c.startMs).put("end", c.endMs)
                    .put("speed", c.speed.toDouble()).put("volume", c.volume.toDouble()).put("transition", c.transition.name) })))
        }
        val out = file.startWrite()
        try {
            out.write(a.toString().toByteArray()); file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out); throw e
        }
    }
}
