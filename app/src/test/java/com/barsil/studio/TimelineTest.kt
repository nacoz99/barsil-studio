package com.barsil.studio

import com.barsil.studio.project.*
import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineTest {
    private val clips = listOf(Clip("a", 4000), Clip("b", 2000))

    @Test fun split() {
        val r = clips.split(1000)
        assertEquals(listOf(1000L, 3000L, 2000L), r.map { it.lengthMs })
    }
    @Test fun trim() {
        assertEquals(3000L, clips.trimStart(1000)[0].lengthMs)
        assertEquals(500L, clips.trimEnd(4500)[1].lengthMs)
    }
    @Test fun kecepatan() {
        val r = listOf(Clip("a", 4000, speed = 2f)).split(500)
        assertEquals(listOf(500L, 1500L), r.map { it.lengthMs })
        assertEquals(1000L, r[0].endMs)
    }
    @Test fun transisi() {
        val c = Clip("a", 2000, transition = com.barsil.studio.project.Transition.FADE_BLACK)
        assertEquals(com.barsil.studio.project.Transition.NONE, listOf(c).split(1000)[1].transition)
    }
    @Test fun locate() = assertEquals(1 to 500L, clips.locate(4500))

    @Test fun pindahKlipMempertahankanProperti() {
        val original = listOf(Clip("a", 4000, startMs = 500, endMs = 3500, speed = 2f), Clip("b", 2000))
        val moved = original.move(0, 1)
        assertEquals(listOf("b", "a"), moved.map { it.uri })
        assertEquals(2f, moved[1].speed)
        assertEquals(500L, moved[1].startMs)
        assertEquals(original, moved.move(1, 0))
    }

    @Test fun pindahKlipDenganIndeksTidakValidTidakMengubahDaftar() {
        assertEquals(clips, clips.move(-1, 1))
        assertEquals(clips, clips.move(0, 5))
    }
}
