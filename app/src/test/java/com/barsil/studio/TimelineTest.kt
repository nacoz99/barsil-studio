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
}
