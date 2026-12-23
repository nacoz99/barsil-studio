package com.barsil.studio

import com.barsil.studio.project.Project
import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectTest {
    @Test fun resolusi() {
        assertEquals("1080×1920", Project("1", "a", "u", true, 1080, 1920, 0).resolution)
    }
}
