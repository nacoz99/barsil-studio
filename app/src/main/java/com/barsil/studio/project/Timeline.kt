package com.barsil.studio.project

const val MIN_CLIP_MS = 100L

data class Clip(val uri: String, val sourceMs: Long, val startMs: Long = 0, val endMs: Long = sourceMs,
    val speed: Float = 1f, val volume: Float = 1f,
    /** Transisi masuk dari klip sebelumnya. */
    val transition: Transition = Transition.NONE) {
    val lengthMs get() = ((endMs - startMs) / speed).toLong()
    /** Posisi di timeline (relatif klip) menjadi durasi di media sumber. */
    fun toSource(timelineMs: Long) = (timelineMs * speed).toLong()
}

fun List<Clip>.startOf(index: Int) = take(index).sumOf { it.lengthMs }

/** Posisi timeline menjadi (indeks klip, posisi di dalam klip). */
fun List<Clip>.locate(positionMs: Long): Pair<Int, Long> {
    var rest = positionMs.coerceAtLeast(0)
    forEachIndexed { i, c ->
        if (rest < c.lengthMs || i == lastIndex) return i to rest.coerceAtMost(c.lengthMs)
        rest -= c.lengthMs
    }
    return 0 to 0L
}

private fun List<Clip>.replace(index: Int, vararg new: Clip) = take(index) + new + drop(index + 1)

fun List<Clip>.split(positionMs: Long): List<Clip> {
    val (i, at) = locate(positionMs)
    val c = getOrNull(i) ?: return this
    if (at < MIN_CLIP_MS || c.lengthMs - at < MIN_CLIP_MS) return this
    return replace(i, c.copy(endMs = c.startMs + c.toSource(at)), c.copy(startMs = c.startMs + c.toSource(at), transition = Transition.NONE))
}

fun List<Clip>.trimStart(positionMs: Long): List<Clip> {
    val (i, at) = locate(positionMs)
    val c = getOrNull(i) ?: return this
    if (at <= 0 || c.lengthMs - at < MIN_CLIP_MS) return this
    return replace(i, c.copy(startMs = c.startMs + c.toSource(at)))
}

fun List<Clip>.trimEnd(positionMs: Long): List<Clip> {
    val (i, at) = locate(positionMs)
    val c = getOrNull(i) ?: return this
    if (at < MIN_CLIP_MS || at >= c.lengthMs) return this
    return replace(i, c.copy(endMs = c.startMs + c.toSource(at)))
}

/** Pindahkan satu klip ke indeks tujuan tanpa mengubah data trim/kecepatan klip. */
fun List<Clip>.move(from: Int, to: Int): List<Clip> {
    if (from !in indices || to !in indices || from == to) return this
    val result = toMutableList()
    val item = result.removeAt(from)
    result.add(to, item)
    return result
}
