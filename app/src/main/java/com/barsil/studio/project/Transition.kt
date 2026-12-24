package com.barsil.studio.project

private const val HALF_MS = 300L
private const val WHITE = 0xFFFFFF
private const val RED = 0xE53935
private const val BLUE = 0x1E88E5
private const val GOLD = 0xFFB300

/** Keadaan gambar pada satu saat. dx/dy dalam satuan lebar/tinggi frame, positif = kanan/bawah. */
data class Pose(val dx: Float = 0f, val dy: Float = 0f, val sx: Float = 1f, val sy: Float = 1f,
    val rotation: Float = 0f, val light: Float = 1f, val color: Int = 0)

/**
 * v = 1 gambar utuh, v = 0 tepat di titik potong. side = 1 klip masuk, -1 klip keluar.
 * Dipakai bersama oleh pratinjau dan ekspor.
 */
enum class Transition(val label: String, private val pose: (v: Float, side: Float) -> Pose) {
    NONE("Tanpa transisi", { _, _ -> Pose() }),
    FADE_BLACK("Fade hitam", { v, _ -> Pose(light = v) }),
    FADE_WHITE("Fade putih", { v, _ -> Pose(light = v, color = WHITE) }),
    FADE_RED("Fade merah", { v, _ -> Pose(light = v, color = RED) }),
    FADE_BLUE("Fade biru", { v, _ -> Pose(light = v, color = BLUE) }),
    FADE_GOLD("Fade emas", { v, _ -> Pose(light = v, color = GOLD) }),
    SLIDE_LEFT("Geser kiri", { v, s -> Pose(dx = s * (1 - v)) }),
    SLIDE_RIGHT("Geser kanan", { v, s -> Pose(dx = -s * (1 - v)) }),
    SLIDE_UP("Geser atas", { v, s -> Pose(dy = s * (1 - v)) }),
    SLIDE_DOWN("Geser bawah", { v, s -> Pose(dy = -s * (1 - v)) }),
    SLIDE_UP_LEFT("Diagonal kiri atas", { v, s -> Pose(dx = s * (1 - v), dy = s * (1 - v)) }),
    SLIDE_UP_RIGHT("Diagonal kanan atas", { v, s -> Pose(dx = -s * (1 - v), dy = s * (1 - v)) }),
    ZOOM_IN("Zoom masuk", { v, _ -> Pose(sx = 2 - v, sy = 2 - v) }),
    ZOOM_OUT("Zoom keluar", { v, _ -> Pose(sx = 0.3f + 0.7f * v, sy = 0.3f + 0.7f * v, light = v) }),
    ZOOM_FLASH("Zoom kilat", { v, _ -> Pose(sx = 2 - v, sy = 2 - v, light = v, color = WHITE) }),
    SPIN_RIGHT("Putar kanan", { v, s -> Pose(rotation = -s * 90 * (1 - v), light = v) }),
    SPIN_LEFT("Putar kiri", { v, s -> Pose(rotation = s * 90 * (1 - v), light = v) }),
    VORTEX("Pusaran", { v, s -> Pose(sx = 0.1f + 0.9f * v, sy = 0.1f + 0.9f * v, rotation = -s * 180 * (1 - v)) }),
    FLIP_H("Balik horizontal", { v, _ -> Pose(sx = v.coerceAtLeast(0.02f)) }),
    FLIP_V("Balik vertikal", { v, _ -> Pose(sy = v.coerceAtLeast(0.02f)) }),
    STRETCH("Melar", { v, _ -> Pose(sx = 1 + 2 * (1 - v), light = 0.5f + 0.5f * v) }),
    SHAKE("Goyang", { v, _ -> Pose(dx = 0.08f * (1 - v) * kotlin.math.sin(v * 25f), sx = 1.15f - 0.15f * v, sy = 1.15f - 0.15f * v) }),
    BLINK("Kedip", { v, _ -> Pose(sy = 1f, light = if (v < 1f && (v * 6).toInt() % 2 == 0) 0f else 1f) });

    fun at(v: Float, side: Float) = pose(v.coerceIn(0f, 1f), side)
}

/** Pose klip ke-index pada posisi lokal (ms) di dalam klip. */
fun List<Clip>.poseAt(index: Int, localMs: Long): Pose {
    val c = getOrNull(index) ?: return Pose()
    val half = minOf(HALF_MS, c.lengthMs / 2).coerceAtLeast(1)
    val next = getOrNull(index + 1)?.transition ?: Transition.NONE
    return when {
        index > 0 && c.transition != Transition.NONE && localMs < half -> c.transition.at(localMs / half.toFloat(), 1f)
        next != Transition.NONE && c.lengthMs - localMs < half -> next.at((c.lengthMs - localMs) / half.toFloat(), -1f)
        else -> Pose()
    }
}
